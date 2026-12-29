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
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig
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
 * Downloads `sherpa-onnx-zipvoice-distill-int8-zh-en-emilia.tar.bz2` and `vocos_24khz.onnx`
 * strictly on 8 GB+ RAM devices, verifies & extracts into `noBackupFilesDir/zipvoice_tts/`,
 * and runs a synthesis speed benchmark right after download.
 */
class ZipVoiceDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!MyVoiceCatalog.isZipVoiceSupported(applicationContext)) {
            return@withContext Result.failure(
                workDataOf(KEY_ERROR to "ZipVoice requires 8 GB RAM or more."),
            )
        }

        val rootDir = MyVoiceCatalog.zipVoiceRootDir(applicationContext)
        if (!rootDir.exists() && !rootDir.mkdirs()) {
            return@withContext Result.failure(
                workDataOf(KEY_ERROR to "Unable to create ZipVoice storage directory."),
            )
        }

        val archiveFile = File(rootDir, ".download-zipvoice.tar.bz2")
        val stagingDir = File(rootDir, ".staging-zipvoice")
        val vocoderPart = File(rootDir, ".download-vocos_24khz.onnx")
        val targetModelDir = MyVoiceCatalog.zipVoiceModelDir(applicationContext)
        val targetVocoder = MyVoiceCatalog.zipVoiceVocoderFile(applicationContext)
        var promotedTarget = false

        try {
            runCatching { archiveFile.delete() }
            runCatching { vocoderPart.delete() }
            runCatching { stagingDir.deleteRecursively() }

            setProgress(
                workDataOf(
                    KEY_STAGE to STAGE_DOWNLOADING,
                    KEY_PROGRESS to 0,
                    KEY_BYTES_READ to 0L,
                    KEY_TOTAL_BYTES to -1L,
                ),
            )

            downloadFile(
                url = MyVoiceCatalog.ZIPVOICE_DOWNLOAD_URL,
                destFile = archiveFile,
                minProgressPct = 0,
                maxProgressPct = 62,
            )

            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Download cancelled")

            downloadFile(
                url = MyVoiceCatalog.ZIPVOICE_VOCODER_URL,
                destFile = vocoderPart,
                minProgressPct = 62,
                maxProgressPct = 78,
            )

            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Download cancelled")

            val totalDownloaded = archiveFile.length() + vocoderPart.length()
            setProgress(
                workDataOf(
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 80,
                    KEY_BYTES_READ to totalDownloaded,
                    KEY_TOTAL_BYTES to totalDownloaded,
                ),
            )

            SherpaVoiceDownloadWorker.extractTarBz2Safely(
                archiveFile = archiveFile,
                destDir = stagingDir,
                stripTopPrefix = MyVoiceCatalog.ZIPVOICE_MODEL_ID,
                onProgress = { fraction ->
                    val pct = (80 + (fraction * 14f).toInt()).coerceIn(80, 94)
                    setProgressAsync(
                        workDataOf(
                            KEY_STAGE to STAGE_EXTRACTING,
                            KEY_PROGRESS to pct,
                            KEY_BYTES_READ to totalDownloaded,
                            KEY_TOTAL_BYTES to totalDownloaded,
                        ),
                    )
                },
                shouldAbort = { isStopped },
            )

            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Extraction cancelled")

            if (targetModelDir.exists()) targetModelDir.deleteRecursively()
            if (!stagingDir.renameTo(targetModelDir)) {
                stagingDir.copyRecursively(targetModelDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            if (targetVocoder.exists()) targetVocoder.delete()
            if (!vocoderPart.renameTo(targetVocoder)) {
                vocoderPart.copyTo(targetVocoder, overwrite = true)
                vocoderPart.delete()
            }
            promotedTarget = true

            val resolved = MyVoiceCatalog.resolveZipVoiceModelFiles(applicationContext)
                ?: throw IOException("ZipVoice archive is missing required model files.")

            // Post-download speed test right after verification.
            setProgress(
                workDataOf(
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 96,
                    KEY_BYTES_READ to totalDownloaded,
                    KEY_TOTAL_BYTES to totalDownloaded,
                ),
            )
            runSpeedBenchmark(resolved)?.let { seconds ->
                MyVoiceCatalog.saveZipVoiceSpeed(applicationContext, seconds)
            }

            Result.success()
        } catch (ce: CancellationException) {
            if (!promotedTarget && targetModelDir.exists() && MyVoiceCatalog.resolveZipVoiceModelFiles(applicationContext) == null) {
                runCatching { targetModelDir.deleteRecursively() }
                runCatching { targetVocoder.delete() }
            }
            throw ce
        } catch (t: Throwable) {
            if (!promotedTarget || MyVoiceCatalog.resolveZipVoiceModelFiles(applicationContext) == null) {
                runCatching { targetModelDir.deleteRecursively() }
                runCatching { targetVocoder.delete() }
            }
            Result.failure(
                workDataOf(KEY_ERROR to (t.localizedMessage ?: "Failed to install ZipVoice.")),
            )
        } finally {
            runCatching { if (archiveFile.exists()) archiveFile.delete() }
            runCatching { if (vocoderPart.exists()) vocoderPart.delete() }
            runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
        }
    }

    private fun runSpeedBenchmark(resolved: ResolvedZipVoiceModel): Double? =
        runCatching {
            val zipConfig = OfflineTtsZipVoiceModelConfig(
                tokens = resolved.tokensPath,
                encoder = resolved.encoderPath,
                decoder = resolved.decoderPath,
                vocoder = resolved.vocoderPath,
                dataDir = resolved.dataDirPath,
                lexicon = resolved.lexiconPath,
                featScale = 0.1f,
                tShift = 0.5f,
                targetRms = 0.1f,
                guidanceScale = 1.0f,
            )
            val modelConfig = OfflineTtsModelConfig(
                zipvoice = zipConfig,
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
            val tts = OfflineTts(
                assetManager = null,
                config = OfflineTtsConfig(model = modelConfig, maxNumSentences = 1),
            )
            try {
                // Short 1.5s synthetic neutral ref waveform solely to time inference overhead.
                val dummyRef = FloatArray(16_000 * 3 / 2) { 0.001f }
                val genCfg = GenerationConfig(
                    silenceScale = 0.2f,
                    speed = 1.0f,
                    sid = 0,
                    referenceAudio = dummyRef,
                    referenceSampleRate = 16_000,
                    referenceText = "Hello world.",
                    numSteps = 4,
                    extra = emptyMap(),
                )
                val t0 = System.nanoTime()
                tts.generateWithConfigAndCallback("Testing speed.", genCfg) { 1 }
                val elapsedSec = (System.nanoTime() - t0).coerceAtLeast(1L) / 1_000_000_000.0
                elapsedSec
            } finally {
                runCatching { tts.release() }
            }
        }.getOrNull()

    private suspend fun downloadFile(
        url: String,
        destFile: File,
        minProgressPct: Int,
        maxProgressPct: Int,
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
            val span = (maxProgressPct - minProgressPct).coerceAtLeast(1)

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
                            minProgressPct + ((bytesRead.toDouble() / totalBytes.toDouble()) * span).toInt().coerceIn(0, span)
                        } else {
                            (minProgressPct + (bytesRead / (4L * 1024L * 1024L)).toInt()).coerceIn(minProgressPct, maxProgressPct - 1)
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
        const val TAG_ZIPVOICE_DOWNLOAD = "zipvoice_tts_download"
        const val UNIQUE_WORK_NAME = "zipvoice_tts_model_download"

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

object ZipVoiceDownloadManager {

    fun enqueueDownload(context: Context) {
        val wifiOnly = com.example.core.offline.OfflineModeStore.current(context).wifiOnlyDownloads
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<ZipVoiceDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build(),
            )
            .addTag(ZipVoiceDownloadWorker.TAG_ZIPVOICE_DOWNLOAD)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            ZipVoiceDownloadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelDownload(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(ZipVoiceDownloadWorker.UNIQUE_WORK_NAME)
    }

    fun observeDownloadState(context: Context): Flow<VoiceDownloadState?> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTagFlow(ZipVoiceDownloadWorker.TAG_ZIPVOICE_DOWNLOAD)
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
            voiceId = MyVoiceCatalog.ZIPVOICE_MODEL_ID,
            status = VoiceDownloadStatus.QUEUED,
            progressPercent = 0,
        )
        WorkInfo.State.RUNNING -> {
            val stage = info.progress.getString(ZipVoiceDownloadWorker.KEY_STAGE)
            val pct = info.progress.getInt(ZipVoiceDownloadWorker.KEY_PROGRESS, 0)
            val bytes = info.progress.getLong(ZipVoiceDownloadWorker.KEY_BYTES_READ, 0L)
            val total = info.progress.getLong(ZipVoiceDownloadWorker.KEY_TOTAL_BYTES, -1L)
            VoiceDownloadState(
                voiceId = MyVoiceCatalog.ZIPVOICE_MODEL_ID,
                status = if (stage == ZipVoiceDownloadWorker.STAGE_EXTRACTING) {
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
            voiceId = MyVoiceCatalog.ZIPVOICE_MODEL_ID,
            status = VoiceDownloadStatus.FAILED,
            errorMessage = info.outputData.getString(ZipVoiceDownloadWorker.KEY_ERROR)
                ?: "ZipVoice download failed.",
        )
        WorkInfo.State.CANCELLED -> VoiceDownloadState(
            voiceId = MyVoiceCatalog.ZIPVOICE_MODEL_ID,
            status = VoiceDownloadStatus.CANCELLED,
            errorMessage = "Download cancelled.",
        )
        WorkInfo.State.SUCCEEDED -> VoiceDownloadState(
            voiceId = MyVoiceCatalog.ZIPVOICE_MODEL_ID,
            status = VoiceDownloadStatus.IDLE,
            progressPercent = 100,
        )
    }
}
