package com.example.speech

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class VoiceDownloadStatus {
    IDLE,
    QUEUED,
    DOWNLOADING,
    EXTRACTING,
    FAILED,
    CANCELLED,
}

data class VoiceDownloadState(
    val voiceId: String,
    val status: VoiceDownloadStatus,
    val progressPercent: Int = 0,
    val bytesRead: Long = 0L,
    val totalBytes: Long = -1L,
    val errorMessage: String? = null,
)

/**
 * Downloads a vits-piper-*.tar.bz2 archive via WorkManager and safely extracts it with
 * Apache commons-compress into filesDir/voices/<voiceId>/, blocking unsafe paths and
 * cleaning up any partial files on failure or cancellation.
 */
class SherpaVoiceDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val voiceId = inputData.getString(KEY_VOICE_ID)?.trim().orEmpty()
        val spec = SherpaVoiceCatalog.findSpec(voiceId)
            ?: return@withContext Result.failure(
                workDataOf(
                    KEY_VOICE_ID to voiceId,
                    KEY_ERROR to "Unknown offline voice: $voiceId",
                ),
            )

        val voicesRoot = SherpaVoiceCatalog.voicesRootDir(applicationContext)
        if (!voicesRoot.exists() && !voicesRoot.mkdirs()) {
            return@withContext Result.failure(
                workDataOf(
                    KEY_VOICE_ID to voiceId,
                    KEY_ERROR to "Unable to create voices storage directory.",
                ),
            )
        }

        val archiveFile = File(voicesRoot, ".download-$voiceId.tar.bz2")
        val stagingDir = File(voicesRoot, ".staging-$voiceId")
        val targetDir = SherpaVoiceCatalog.voiceDir(applicationContext, voiceId)

        var promotedTarget = false
        try {
            runCatching { archiveFile.delete() }
            runCatching { stagingDir.deleteRecursively() }

            setProgress(
                workDataOf(
                    KEY_VOICE_ID to voiceId,
                    KEY_STAGE to STAGE_DOWNLOADING,
                    KEY_PROGRESS to 0,
                    KEY_BYTES_READ to 0L,
                    KEY_TOTAL_BYTES to -1L,
                ),
            )

            downloadArchive(
                url = spec.downloadUrl,
                destFile = archiveFile,
                voiceId = voiceId,
            )

            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Download cancelled")

            setProgress(
                workDataOf(
                    KEY_VOICE_ID to voiceId,
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 82,
                    KEY_BYTES_READ to archiveFile.length(),
                    KEY_TOTAL_BYTES to archiveFile.length(),
                ),
            )

            extractTarBz2Safely(
                archiveFile = archiveFile,
                destDir = stagingDir,
                stripTopPrefix = "vits-piper-$voiceId",
                onProgress = { extractFraction ->
                    val pct = (82 + (extractFraction * 16f).toInt()).coerceIn(82, 98)
                    setProgressAsync(
                        workDataOf(
                            KEY_VOICE_ID to voiceId,
                            KEY_STAGE to STAGE_EXTRACTING,
                            KEY_PROGRESS to pct,
                            KEY_BYTES_READ to archiveFile.length(),
                            KEY_TOTAL_BYTES to archiveFile.length(),
                        ),
                    )
                },
                shouldAbort = { isStopped },
            )

            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Extraction cancelled")

            val resolved = SherpaVoiceCatalog.resolveModelFiles(stagingDir, voiceId)
                ?: throw IOException("Downloaded archive did not contain model .onnx, tokens.txt, and espeak-ng-data.")

            if (resolved.modelPath.isBlank()) {
                throw IOException("Invalid model file extracted.")
            }

            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            promotedTarget = true

            if (SherpaVoiceCatalog.resolveModelFiles(targetDir, voiceId) == null) {
                throw IOException("Voice verification failed after installation.")
            }
            SherpaVoiceCatalog.invalidateCache()

            setProgress(
                workDataOf(
                    KEY_VOICE_ID to voiceId,
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 100,
                    KEY_BYTES_READ to archiveFile.length(),
                    KEY_TOTAL_BYTES to archiveFile.length(),
                ),
            )

            Result.success(workDataOf(KEY_VOICE_ID to voiceId))
        } catch (ce: CancellationException) {
            if (!promotedTarget && targetDir.exists() && SherpaVoiceCatalog.resolveModelFiles(targetDir, voiceId) == null) {
                runCatching { targetDir.deleteRecursively() }
            }
            throw ce
        } catch (t: Throwable) {
            if (!promotedTarget || SherpaVoiceCatalog.resolveModelFiles(targetDir, voiceId) == null) {
                runCatching { targetDir.deleteRecursively() }
            }
            Result.failure(
                workDataOf(
                    KEY_VOICE_ID to voiceId,
                    KEY_ERROR to (t.localizedMessage ?: "Failed to install voice."),
                ),
            )
        } finally {
            runCatching { if (archiveFile.exists()) archiveFile.delete() }
            runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
        }
    }

    private suspend fun downloadArchive(
        url: String,
        destFile: File,
        voiceId: String,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Stardive-Android")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Download failed (HTTP ${response.code}).")
            }
            val body = response.body ?: throw IOException("Empty download response.")
            val totalBytes = body.contentLength()
            var bytesRead = 0L
            var lastReportedPct = -1

            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (isStopped) throw CancellationException("Download cancelled")

                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue

                        output.write(buffer, 0, read)
                        bytesRead += read

                        val pct = if (totalBytes > 0L) {
                            ((bytesRead.toDouble() / totalBytes.toDouble()) * 80.0).toInt().coerceIn(0, 80)
                        } else {
                            ((bytesRead / (1024L * 1024L)).toInt().coerceIn(1, 75))
                        }

                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            setProgress(
                                workDataOf(
                                    KEY_VOICE_ID to voiceId,
                                    KEY_STAGE to STAGE_DOWNLOADING,
                                    KEY_PROGRESS to pct,
                                    KEY_BYTES_READ to bytesRead,
                                    KEY_TOTAL_BYTES to totalBytes,
                                ),
                            )
                        }
                    }
                    output.fd.sync()
                }
            }

            if (totalBytes > 0L && bytesRead != totalBytes) {
                throw IOException("Incomplete download ($bytesRead of $totalBytes bytes).")
            }
        }
    }

    companion object {
        const val KEY_VOICE_ID = "voice_id"
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        const val KEY_BYTES_READ = "bytes_read"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"

        const val STAGE_DOWNLOADING = "downloading"
        const val STAGE_EXTRACTING = "extracting"

        const val TAG_DOWNLOAD = "sherpa_voice_download"
        private const val MAX_EXTRACTED_BYTES = 512L * 1024L * 1024L

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        /**
         * Safely extracts a `.tar.bz2` archive into [destDir] using Apache commons-compress,
         * blocking any path traversal, absolute paths, symlinks/hardlinks, or oversized output.
         * Deletes partial files in [destDir] if extraction fails or is aborted.
         */
        fun extractTarBz2Safely(
            archiveFile: File,
            destDir: File,
            stripTopPrefix: String? = null,
            onProgress: (Float) -> Unit = {},
            shouldAbort: () -> Boolean = { false },
        ) {
            if (!destDir.exists() && !destDir.mkdirs()) {
                throw IOException("Unable to create extraction directory.")
            }
            val canonicalRoot = destDir.canonicalFile
            val archiveSize = archiveFile.length().coerceAtLeast(1L)
            var totalExtracted = 0L
            var completedSuccessfully = false

            try {
                FileInputStream(archiveFile).use { fis ->
                    val countingIn = CountingInputStream(BufferedInputStream(fis, 32 * 1024))
                    BZip2CompressorInputStream(countingIn).use { bzIn ->
                        TarArchiveInputStream(bzIn).use { tarIn ->
                            val archiveIn: ArchiveInputStream<*> = tarIn
                            var entry: TarArchiveEntry? = archiveIn.nextEntry as? TarArchiveEntry
                            val buffer = ByteArray(32 * 1024)
                            var lastProgress = -1

                            while (entry != null) {
                                if (shouldAbort()) {
                                    throw CancellationException("Extraction cancelled")
                                }
                                if (entry.isSymbolicLink || entry.isLink ||
                                    entry.isBlockDevice || entry.isCharacterDevice || entry.isFIFO
                                ) {
                                    throw SecurityException("Blocked unsafe archive entry type: ${entry.name}")
                                }

                                val relPath = sanitizeTarEntryPath(entry.name, stripTopPrefix)
                                if (relPath != null) {
                                    val targetFile = File(canonicalRoot, relPath).canonicalFile
                                    val expectedPrefix = canonicalRoot.path + File.separator
                                    if (targetFile.path != canonicalRoot.path &&
                                        !targetFile.path.startsWith(expectedPrefix)
                                    ) {
                                        throw SecurityException("Blocked unsafe archive path: ${entry.name}")
                                    }

                                    if (entry.isDirectory) {
                                        if (!targetFile.exists() && !targetFile.mkdirs()) {
                                            throw IOException("Failed to create directory: ${targetFile.name}")
                                        }
                                    } else {
                                        val parent = targetFile.parentFile
                                        if (parent != null && !parent.exists() && !parent.mkdirs()) {
                                            throw IOException("Failed to create parent directory: ${parent.name}")
                                        }
                                        val declaredSize = entry.size
                                        if (declaredSize < 0L || totalExtracted + declaredSize > MAX_EXTRACTED_BYTES) {
                                            throw IOException("Archive entry exceeds safe size limit.")
                                        }
                                        FileOutputStream(targetFile).use { out ->
                                            while (true) {
                                                if (shouldAbort()) {
                                                    throw CancellationException("Extraction cancelled")
                                                }
                                                val count = tarIn.read(buffer)
                                                if (count < 0) break
                                                if (count == 0) continue
                                                totalExtracted += count
                                                if (totalExtracted > MAX_EXTRACTED_BYTES) {
                                                    throw IOException("Extracted voice exceeds maximum allowed size.")
                                                }
                                                out.write(buffer, 0, count)
                                            }
                                        }
                                    }
                                }

                                val fraction = (countingIn.bytesRead.toFloat() / archiveSize.toFloat()).coerceIn(0f, 1f)
                                val step = (fraction * 20).toInt()
                                if (step != lastProgress) {
                                    lastProgress = step
                                    onProgress(fraction)
                                }
                                entry = archiveIn.nextEntry as? TarArchiveEntry
                            }
                        }
                    }
                }
                completedSuccessfully = true
            } finally {
                if (!completedSuccessfully) {
                    runCatching { destDir.deleteRecursively() }
                }
            }
        }

        internal fun sanitizeTarEntryPath(rawName: String?, stripTopPrefix: String?): String? {
            if (rawName.isNullOrBlank()) return null
            if (rawName.indexOf('\u0000') >= 0) {
                throw SecurityException("Blocked unsafe NUL character in archive entry.")
            }
            if (rawName.startsWith("/") || rawName.startsWith("\\")) {
                throw SecurityException("Blocked absolute archive path: $rawName")
            }
            if (rawName.length >= 2 && rawName[1] == ':') {
                throw SecurityException("Blocked drive-prefixed archive path: $rawName")
            }

            val normalized = rawName.replace('\\', '/')
            val segments = normalized.split('/').filter { it.isNotEmpty() && it != "." }
            if (segments.isEmpty()) return null
            if (segments.any { it == ".." }) {
                throw SecurityException("Blocked path traversal entry: $rawName")
            }

            val stripped = if (!stripTopPrefix.isNullOrBlank() && segments.first() == stripTopPrefix) {
                segments.drop(1)
            } else {
                segments
            }
            if (stripped.isEmpty()) return null
            return stripped.joinToString(File.separator)
        }
    }

    private class CountingInputStream(private val delegate: BufferedInputStream) : BufferedInputStream(delegate) {
        @Volatile
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }

        override fun close() {
            delegate.close()
        }
    }
}

object SherpaVoiceDownloadManager {

    private const val TAG_VOICE_PREFIX = "sherpa_voice_"

    fun uniqueWorkName(voiceId: String): String = "sherpa_voice_download_$voiceId"

    fun enqueueDownload(context: Context, voiceId: String) {
        val wifiOnly = com.example.core.offline.OfflineModeStore.current(context).wifiOnlyDownloads
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<SherpaVoiceDownloadWorker>()
            .setInputData(workDataOf(SherpaVoiceDownloadWorker.KEY_VOICE_ID to voiceId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build(),
            )
            .addTag(SherpaVoiceDownloadWorker.TAG_DOWNLOAD)
            .addTag("$TAG_VOICE_PREFIX$voiceId")
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(voiceId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelDownload(context: Context, voiceId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueWorkName(voiceId))
    }

    fun observeDownloadStates(context: Context): Flow<Map<String, VoiceDownloadState>> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTagFlow(SherpaVoiceDownloadWorker.TAG_DOWNLOAD)
            .map { infos ->
                val result = linkedMapOf<String, VoiceDownloadState>()
                for (info in infos) {
                    val voiceId = info.tags
                        .firstOrNull { it.startsWith(TAG_VOICE_PREFIX) && it != SherpaVoiceDownloadWorker.TAG_DOWNLOAD }
                        ?.removePrefix(TAG_VOICE_PREFIX)
                        ?: info.progress.getString(SherpaVoiceDownloadWorker.KEY_VOICE_ID)
                        ?: info.outputData.getString(SherpaVoiceDownloadWorker.KEY_VOICE_ID)
                        ?: continue

                    val mapped = toDownloadState(voiceId, info)
                    val existing = result[voiceId]
                    if (existing == null || priority(mapped.status) >= priority(existing.status)) {
                        result[voiceId] = mapped
                    }
                }
                result
            }

    private fun priority(status: VoiceDownloadStatus): Int = when (status) {
        VoiceDownloadStatus.EXTRACTING -> 5
        VoiceDownloadStatus.DOWNLOADING -> 4
        VoiceDownloadStatus.QUEUED -> 3
        VoiceDownloadStatus.FAILED -> 2
        VoiceDownloadStatus.CANCELLED -> 1
        VoiceDownloadStatus.IDLE -> 0
    }

    private fun toDownloadState(voiceId: String, info: WorkInfo): VoiceDownloadState {
        return when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> VoiceDownloadState(
                voiceId = voiceId,
                status = VoiceDownloadStatus.QUEUED,
                progressPercent = 0,
            )
            WorkInfo.State.RUNNING -> {
                val stage = info.progress.getString(SherpaVoiceDownloadWorker.KEY_STAGE)
                val pct = info.progress.getInt(SherpaVoiceDownloadWorker.KEY_PROGRESS, 0)
                val bytes = info.progress.getLong(SherpaVoiceDownloadWorker.KEY_BYTES_READ, 0L)
                val total = info.progress.getLong(SherpaVoiceDownloadWorker.KEY_TOTAL_BYTES, -1L)
                VoiceDownloadState(
                    voiceId = voiceId,
                    status = if (stage == SherpaVoiceDownloadWorker.STAGE_EXTRACTING) {
                        VoiceDownloadStatus.EXTRACTING
                    } else {
                        VoiceDownloadStatus.DOWNLOADING
                    },
                    progressPercent = pct,
                    bytesRead = bytes,
                    totalBytes = total,
                )
            }
            WorkInfo.State.FAILED -> VoiceDownloadState(
                voiceId = voiceId,
                status = VoiceDownloadStatus.FAILED,
                errorMessage = info.outputData.getString(SherpaVoiceDownloadWorker.KEY_ERROR)
                    ?: "Voice download failed.",
            )
            WorkInfo.State.CANCELLED -> VoiceDownloadState(
                voiceId = voiceId,
                status = VoiceDownloadStatus.CANCELLED,
                errorMessage = "Download cancelled.",
            )
            WorkInfo.State.SUCCEEDED -> VoiceDownloadState(
                voiceId = voiceId,
                status = VoiceDownloadStatus.IDLE,
                progressPercent = 100,
            )
        }
    }
}
