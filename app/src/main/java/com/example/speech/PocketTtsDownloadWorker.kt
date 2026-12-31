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
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Downloads `sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2` via WorkManager and safely
 * extracts it with Apache commons-compress into `noBackupFilesDir/pocket_tts/<modelId>/`.
 * Reuses [SherpaVoiceDownloadWorker.extractTarBz2Safely] to block path traversal/links
 * and removes partial files on failure or cancellation.
 */
class PocketTtsDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val rootDir = MyVoiceCatalog.pocketRootDir(applicationContext)
        if (!rootDir.exists() && !rootDir.mkdirs()) {
            return@withContext Result.failure(
                workDataOf(KEY_ERROR to "Unable to create Pocket TTS storage directory."),
            )
        }

        val archiveFile = File(rootDir, ".download-pocket-tts.tar.bz2")
        val stagingDir = File(rootDir, ".staging-pocket-tts")
        val targetDir = MyVoiceCatalog.pocketModelDir(applicationContext)
        var promotedTarget = false

        try {
            runCatching { archiveFile.delete() }
            runCatching { stagingDir.deleteRecursively() }

            setProgress(
                workDataOf(
                    KEY_STAGE to STAGE_DOWNLOADING,
                    KEY_PROGRESS to 0,
                    KEY_BYTES_READ to 0L,
                    KEY_TOTAL_BYTES to -1L,
                ),
            )

            downloadArchive(
                url = MyVoiceCatalog.POCKET_TTS_DOWNLOAD_URL,
                destFile = archiveFile,
            )

            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Download cancelled")

            val downloadedSize = archiveFile.length()
            setProgress(
                workDataOf(
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 80,
                    KEY_BYTES_READ to downloadedSize,
                    KEY_TOTAL_BYTES to downloadedSize,
                ),
            )

            SherpaVoiceDownloadWorker.extractTarBz2Safely(
                archiveFile = archiveFile,
                destDir = stagingDir,
                stripTopPrefix = MyVoiceCatalog.POCKET_TTS_MODEL_ID,
                onProgress = { fraction ->
                    val pct = (80 + (fraction * 18f).toInt()).coerceIn(80, 98)
                    setProgressAsync(
                        workDataOf(
                            KEY_STAGE to STAGE_EXTRACTING,
                            KEY_PROGRESS to pct,
                            KEY_BYTES_READ to downloadedSize,
                            KEY_TOTAL_BYTES to downloadedSize,
                        ),
                    )
                },
                shouldAbort = { isStopped },
            )

            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Extraction cancelled")

            MyVoiceCatalog.resolvePocketModelFiles(stagingDir)
                ?: throw IOException("Pocket TTS archive is missing required model files.")

            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            promotedTarget = true

            if (MyVoiceCatalog.resolvePocketModelFiles(targetDir) == null) {
                throw IOException("Pocket TTS verification failed after installation.")
            }
            MyVoiceCatalog.invalidateCache()

            setProgress(
                workDataOf(
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 100,
                    KEY_BYTES_READ to downloadedSize,
                    KEY_TOTAL_BYTES to downloadedSize,
                ),
            )
            Result.success()
        } catch (ce: CancellationException) {
            if (!promotedTarget && targetDir.exists() && MyVoiceCatalog.resolvePocketModelFiles(targetDir) == null) {
                runCatching { targetDir.deleteRecursively() }
            }
            throw ce
        } catch (t: Throwable) {
            if (!promotedTarget || MyVoiceCatalog.resolvePocketModelFiles(targetDir) == null) {
                runCatching { targetDir.deleteRecursively() }
            }
            Result.failure(
                workDataOf(KEY_ERROR to (t.localizedMessage ?: "Failed to install Pocket TTS.")),
            )
        } finally {
            runCatching { if (archiveFile.exists()) archiveFile.delete() }
            runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
        }
    }

    private suspend fun downloadArchive(url: String, destFile: File) {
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
                            ((bytesRead.toDouble() / totalBytes.toDouble()) * 78.0).toInt().coerceIn(0, 78)
                        } else {
                            (bytesRead / (2L * 1024L * 1024L)).toInt().coerceIn(1, 75)
                        }
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            setProgress(
                                workDataOf(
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
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        const val KEY_BYTES_READ = "bytes_read"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"

        const val STAGE_DOWNLOADING = "downloading"
        const val STAGE_EXTRACTING = "extracting"
        const val TAG_POCKET_DOWNLOAD = "pocket_tts_download"
        const val UNIQUE_WORK_NAME = "pocket_tts_model_download"

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
    }
}

object PocketTtsDownloadManager {

    fun enqueueDownload(context: Context) {
        val wifiOnly = com.example.core.offline.OfflineModeStore.current(context).wifiOnlyDownloads
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<PocketTtsDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build(),
            )
            .addTag(PocketTtsDownloadWorker.TAG_POCKET_DOWNLOAD)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            PocketTtsDownloadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelDownload(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(PocketTtsDownloadWorker.UNIQUE_WORK_NAME)
    }

    fun observeDownloadState(context: Context): Flow<VoiceDownloadState?> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTagFlow(PocketTtsDownloadWorker.TAG_POCKET_DOWNLOAD)
            .map { infos ->
                infos
                    .map(::toDownloadState)
                    .maxByOrNull { priority(it.status) }
            }

    private fun priority(status: VoiceDownloadStatus): Int = when (status) {
        VoiceDownloadStatus.EXTRACTING -> 5
        VoiceDownloadStatus.DOWNLOADING -> 4
        VoiceDownloadStatus.QUEUED -> 3
        VoiceDownloadStatus.FAILED -> 2
        VoiceDownloadStatus.CANCELLED -> 1
        VoiceDownloadStatus.IDLE -> 0
    }

    private fun toDownloadState(info: WorkInfo): VoiceDownloadState = when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> VoiceDownloadState(
            voiceId = MyVoiceCatalog.POCKET_TTS_MODEL_ID,
            status = VoiceDownloadStatus.QUEUED,
            progressPercent = 0,
        )
        WorkInfo.State.RUNNING -> {
            val stage = info.progress.getString(PocketTtsDownloadWorker.KEY_STAGE)
            val pct = info.progress.getInt(PocketTtsDownloadWorker.KEY_PROGRESS, 0)
            val bytes = info.progress.getLong(PocketTtsDownloadWorker.KEY_BYTES_READ, 0L)
            val total = info.progress.getLong(PocketTtsDownloadWorker.KEY_TOTAL_BYTES, -1L)
            VoiceDownloadState(
                voiceId = MyVoiceCatalog.POCKET_TTS_MODEL_ID,
                status = if (stage == PocketTtsDownloadWorker.STAGE_EXTRACTING) {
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
            voiceId = MyVoiceCatalog.POCKET_TTS_MODEL_ID,
            status = VoiceDownloadStatus.FAILED,
            errorMessage = info.outputData.getString(PocketTtsDownloadWorker.KEY_ERROR)
                ?: "Pocket TTS download failed.",
        )
        WorkInfo.State.CANCELLED -> VoiceDownloadState(
            voiceId = MyVoiceCatalog.POCKET_TTS_MODEL_ID,
            status = VoiceDownloadStatus.CANCELLED,
            errorMessage = "Download cancelled.",
        )
        WorkInfo.State.SUCCEEDED -> VoiceDownloadState(
            voiceId = MyVoiceCatalog.POCKET_TTS_MODEL_ID,
            status = VoiceDownloadStatus.IDLE,
            progressPercent = 100,
        )
    }
}
