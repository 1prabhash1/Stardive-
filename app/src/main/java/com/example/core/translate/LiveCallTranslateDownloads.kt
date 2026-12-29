package com.example.core.translate

import android.content.Context
import android.os.StatFs
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.core.offline.OfflineAssetDownloadWorker
import com.example.core.offline.OfflineDownloadStatus
import com.example.core.offline.OfflineModeStore
import com.example.core.offline.VoskCatalog
import com.example.speech.SherpaVoiceDownloadWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

data class CallSttDownloadState(
    val packId: String,
    val status: OfflineDownloadStatus,
    val progressPercent: Int = 0,
    val bytesRead: Long = 0L,
    val totalBytes: Long = -1L,
    val errorMessage: String? = null,
)

class CallTranslateSttDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val packId = inputData.getString(KEY_PACK_ID).orEmpty()
        val spec = LiveCallTranslateCatalog.findSttPack(packId)
            ?: return@withContext failure(packId, "Unknown speech model: $packId")

        val freeBytes = availableBytes(applicationContext)
        if (freeBytes in 1 until (spec.approxSizeBytes * 2L + 200L * 1024L * 1024L)) {
            return@withContext failure(packId, "Not enough free storage for ${spec.title} (${spec.approxSizeLabel}).")
        }

        if (packId == LiveCallTranslateCatalog.WHISPER_SMALL_ID) {
            downloadWhisper(spec)
        } else {
            downloadVoskPack(spec)
        }
    }

    private suspend fun downloadVoskPack(spec: CallTranslateSttPackSpec): Result {
        val root = LiveCallTranslateCatalog.voskRootDir(applicationContext)
        if (!root.exists() && !root.mkdirs()) {
            return failure(spec.id, "Cannot create speech storage folder.")
        }
        val partFile = LiveCallTranslateCatalog.voskPartialFile(applicationContext, spec.id)
        val stagingDir = File(root, ".staging-${spec.id}")
        val targetDir = LiveCallTranslateCatalog.voskModelDir(applicationContext, spec.id)

        return try {
            runCatching { stagingDir.deleteRecursively() }
            downloadResumable(spec.downloadUrl, partFile, spec.approxSizeBytes, spec.id, maxPct = 82)

            setProgress(
                workDataOf(
                    KEY_PACK_ID to spec.id,
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 86,
                    KEY_BYTES_READ to partFile.length(),
                    KEY_TOTAL_BYTES to spec.approxSizeBytes,
                ),
            )

            OfflineAssetDownloadWorker.extractZipSafely(
                zipFile = partFile,
                destDir = stagingDir,
                stripTopPrefix = spec.id,
                shouldAbort = { isStopped },
            )
            if (!VoskCatalog.isValidVoskDir(stagingDir)) {
                throw IOException("Extracted speech archive is incomplete.")
            }
            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            runCatching { partFile.delete() }
            Result.success(workDataOf(KEY_PACK_ID to spec.id))
        } catch (ce: CancellationException) {
            runCatching { stagingDir.deleteRecursively() }
            throw ce
        } catch (t: Throwable) {
            runCatching { stagingDir.deleteRecursively() }
            failure(spec.id, t.localizedMessage ?: "Download failed.")
        }
    }

    private suspend fun downloadWhisper(spec: CallTranslateSttPackSpec): Result {
        val targetDir = LiveCallTranslateCatalog.whisperRootDir(applicationContext)
        val parent = targetDir.parentFile ?: return failure(spec.id, "Invalid Whisper storage directory.")
        if (!parent.exists() && !parent.mkdirs()) {
            return failure(spec.id, "Cannot create Whisper storage directory.")
        }
        val partFile = LiveCallTranslateCatalog.whisperPartialFile(applicationContext)
        val stagingDir = File(parent, ".staging-${spec.id}")

        return try {
            runCatching { stagingDir.deleteRecursively() }
            downloadResumable(spec.downloadUrl, partFile, spec.approxSizeBytes, spec.id, maxPct = 78)

            setProgress(
                workDataOf(
                    KEY_PACK_ID to spec.id,
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 84,
                    KEY_BYTES_READ to partFile.length(),
                    KEY_TOTAL_BYTES to spec.approxSizeBytes,
                ),
            )

            SherpaVoiceDownloadWorker.extractTarBz2Safely(
                archiveFile = partFile,
                destDir = stagingDir,
                stripTopPrefix = "${spec.id}/",
                shouldAbort = { isStopped },
            )
            if (LiveCallTranslateCatalog.resolveWhisperFiles(stagingDir) == null) {
                throw IOException("Whisper archive is missing encoder, decoder, or tokens.")
            }
            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            runCatching { partFile.delete() }
            Result.success(workDataOf(KEY_PACK_ID to spec.id))
        } catch (ce: CancellationException) {
            runCatching { stagingDir.deleteRecursively() }
            throw ce
        } catch (t: Throwable) {
            runCatching { stagingDir.deleteRecursively() }
            failure(spec.id, t.localizedMessage ?: "Whisper download failed.")
        }
    }

    private suspend fun downloadResumable(
        url: String,
        partFile: File,
        fallbackExpectedBytes: Long,
        packId: String,
        maxPct: Int,
    ) {
        val existingBytes = if (partFile.isFile) partFile.length().coerceAtLeast(0L) else 0L
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "Stardive-Android")
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 416 && existingBytes > 0L) {
                return
            }
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("Download failed (HTTP ${response.code}).")
            }
            val body = response.body ?: throw IOException("Empty server response.")
            val isResuming = response.code == 206 && existingBytes > 0L
            val contentLength = body.contentLength()
            val expectedTotal = when {
                isResuming && contentLength > 0L -> existingBytes + contentLength
                !isResuming && contentLength > 0L -> contentLength
                else -> fallbackExpectedBytes
            }

            if (!isResuming && existingBytes > 0L) {
                partFile.delete()
            }

            var bytesRead = if (isResuming) existingBytes else 0L
            var lastReportedPct = -1
            val buffer = ByteArray(64 * 1024)

            body.byteStream().use { input ->
                if (isResuming) {
                    RandomAccessFile(partFile, "rw").use { raf ->
                        raf.seek(existingBytes)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (isStopped) throw CancellationException("Paused")
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            raf.write(buffer, 0, read)
                            bytesRead += read
                            val pct = ((bytesRead.toDouble() / expectedTotal.coerceAtLeast(1L)) * maxPct)
                                .toInt().coerceIn(0, maxPct)
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                setProgress(
                                    workDataOf(
                                        KEY_PACK_ID to packId,
                                        KEY_STAGE to STAGE_DOWNLOADING,
                                        KEY_PROGRESS to pct,
                                        KEY_BYTES_READ to bytesRead,
                                        KEY_TOTAL_BYTES to expectedTotal,
                                    ),
                                )
                            }
                        }
                        raf.fd.sync()
                    }
                } else {
                    FileOutputStream(partFile).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (isStopped) throw CancellationException("Paused")
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            out.write(buffer, 0, read)
                            bytesRead += read
                            val pct = ((bytesRead.toDouble() / expectedTotal.coerceAtLeast(1L)) * maxPct)
                                .toInt().coerceIn(0, maxPct)
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                setProgress(
                                    workDataOf(
                                        KEY_PACK_ID to packId,
                                        KEY_STAGE to STAGE_DOWNLOADING,
                                        KEY_PROGRESS to pct,
                                        KEY_BYTES_READ to bytesRead,
                                        KEY_TOTAL_BYTES to expectedTotal,
                                    ),
                                )
                            }
                        }
                        out.fd.sync()
                    }
                }
            }
        }
    }

    private fun failure(packId: String, msg: String): Result =
        Result.failure(workDataOf(KEY_PACK_ID to packId, KEY_ERROR to msg))

    companion object {
        const val TAG = "live_call_translate_stt_dl"
        const val KEY_PACK_ID = "pack_id"
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        const val KEY_BYTES_READ = "bytes_read"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"
        const val STAGE_DOWNLOADING = "downloading"
        const val STAGE_EXTRACTING = "extracting"

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        private fun availableBytes(context: Context): Long = runCatching {
            val dir = context.noBackupFilesDir ?: context.filesDir
            val stat = StatFs(dir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(-1L)
    }
}

object LiveCallTranslateDownloads {

    private const val TAG_PACK_PREFIX = "call_stt_pack_"

    private val _downloadedMlKitLangs = MutableStateFlow<Set<String>>(emptySet())
    val downloadedMlKitLangs: StateFlow<Set<String>> = _downloadedMlKitLangs.asStateFlow()

    private val _activeMlKitDownloads = MutableStateFlow<Set<String>>(emptySet())
    val activeMlKitDownloads: StateFlow<Set<String>> = _activeMlKitDownloads.asStateFlow()

    private val _mlKitError = MutableStateFlow<String?>(null)
    val mlKitError: StateFlow<String?> = _mlKitError.asStateFlow()

    fun uniqueWorkName(packId: String): String = "call_translate_stt_$packId"

    fun enqueueStt(context: Context, packId: String, wifiOnly: Boolean = OfflineModeStore.current(context).wifiOnlyDownloads) {
        val network = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val req = OneTimeWorkRequestBuilder<CallTranslateSttDownloadWorker>()
            .setInputData(workDataOf(CallTranslateSttDownloadWorker.KEY_PACK_ID to packId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .addTag(CallTranslateSttDownloadWorker.TAG)
            .addTag("$TAG_PACK_PREFIX$packId")
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(packId),
            ExistingWorkPolicy.REPLACE,
            req,
        )
    }

    fun pauseStt(context: Context, packId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueWorkName(packId))
    }

    fun cancelAndDiscardStt(context: Context, packId: String) {
        pauseStt(context, packId)
        LiveCallTranslateCatalog.deleteSttPack(context, packId)
    }

    fun observeSttStates(context: Context): Flow<Map<String, CallSttDownloadState>> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTagFlow(CallTranslateSttDownloadWorker.TAG)
            .map { infos ->
                val out = linkedMapOf<String, CallSttDownloadState>()
                for (info in infos) {
                    val packId = info.tags.firstOrNull { it.startsWith(TAG_PACK_PREFIX) }
                        ?.removePrefix(TAG_PACK_PREFIX)
                        ?.takeIf { it.isNotBlank() }
                        ?: continue
                    val mapped = toState(packId, info)
                    val prev = out[packId]
                    if (prev == null || priority(mapped.status) >= priority(prev.status)) {
                        out[packId] = mapped
                    }
                }
                out
            }

    suspend fun refreshMlKitLanguages(): Set<String> {
        val codes = MlKitOnDeviceTranslator.getDownloadedLanguageCodes()
        _downloadedMlKitLangs.value = codes
        return codes
    }

    suspend fun downloadMlKitLanguage(language: CallTranslateLanguage, wifiOnly: Boolean = false): Boolean {
        _mlKitError.value = null
        _activeMlKitDownloads.value = _activeMlKitDownloads.value + language.mlKitCode
        return try {
            val res = MlKitOnDeviceTranslator.downloadLanguageModel(language, wifiOnly)
            refreshMlKitLanguages()
            if (res.isFailure) {
                _mlKitError.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to download ${language.displayName} pack."
                false
            } else {
                true
            }
        } finally {
            _activeMlKitDownloads.value = _activeMlKitDownloads.value - language.mlKitCode
        }
    }

    suspend fun deleteMlKitLanguage(language: CallTranslateLanguage): Boolean {
        val ok = MlKitOnDeviceTranslator.deleteLanguageModel(language)
        refreshMlKitLanguages()
        return ok
    }

    fun checkPairReadiness(
        context: Context,
        myLanguage: CallTranslateLanguage,
        theirLanguage: CallTranslateLanguage,
        preferWhisperForTelugu: Boolean,
        downloadedMlKitCodes: Set<String> = _downloadedMlKitLangs.value,
    ): CallTranslateReadiness {
        val missing = mutableListOf<String>()
        val myStt = LiveCallTranslateCatalog.isLanguageSttReady(context, myLanguage, preferWhisperForTelugu)
        if (!myStt) {
            val backend = LiveCallTranslateCatalog.preferredBackendFor(context, myLanguage, preferWhisperForTelugu)
            val label = if (backend == CallSttBackend.VOSK) "${myLanguage.displayName} Vosk speech" else "Whisper Small (Experimental)"
            missing.add("Speech model: $label")
        }
        val theirStt = LiveCallTranslateCatalog.isLanguageSttReady(context, theirLanguage, preferWhisperForTelugu)
        if (!theirStt && theirLanguage != myLanguage) {
            val backend = LiveCallTranslateCatalog.preferredBackendFor(context, theirLanguage, preferWhisperForTelugu)
            val label = if (backend == CallSttBackend.VOSK) "${theirLanguage.displayName} Vosk speech" else "Whisper Small (Experimental)"
            if ("Speech model: $label" !in missing) missing.add("Speech model: $label")
        }
        val myMl = myLanguage.mlKitCode in downloadedMlKitCodes
        if (!myMl) {
            missing.add("ML Kit pack: ${myLanguage.displayName}")
        }
        val theirMl = theirLanguage.mlKitCode in downloadedMlKitCodes
        if (!theirMl && theirLanguage != myLanguage) {
            missing.add("ML Kit pack: ${theirLanguage.displayName}")
        }
        return CallTranslateReadiness(
            mySttReady = myStt,
            theirSttReady = theirStt,
            myMlKitPackReady = myMl,
            theirMlKitPackReady = theirMl,
            missingItems = missing,
        )
    }

    private fun priority(status: OfflineDownloadStatus): Int = when (status) {
        OfflineDownloadStatus.EXTRACTING, OfflineDownloadStatus.VERIFYING -> 5
        OfflineDownloadStatus.DOWNLOADING -> 4
        OfflineDownloadStatus.QUEUED -> 3
        OfflineDownloadStatus.FAILED -> 2
        OfflineDownloadStatus.CANCELLED -> 1
        else -> 0
    }

    private fun toState(packId: String, info: WorkInfo): CallSttDownloadState = when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
            CallSttDownloadState(packId, OfflineDownloadStatus.QUEUED)
        WorkInfo.State.RUNNING -> {
            val stage = info.progress.getString(CallTranslateSttDownloadWorker.KEY_STAGE)
            CallSttDownloadState(
                packId = packId,
                status = if (stage == CallTranslateSttDownloadWorker.STAGE_EXTRACTING) {
                    OfflineDownloadStatus.EXTRACTING
                } else {
                    OfflineDownloadStatus.DOWNLOADING
                },
                progressPercent = info.progress.getInt(CallTranslateSttDownloadWorker.KEY_PROGRESS, 0),
                bytesRead = info.progress.getLong(CallTranslateSttDownloadWorker.KEY_BYTES_READ, 0L),
                totalBytes = info.progress.getLong(CallTranslateSttDownloadWorker.KEY_TOTAL_BYTES, -1L),
            )
        }
        WorkInfo.State.FAILED -> CallSttDownloadState(
            packId = packId,
            status = OfflineDownloadStatus.FAILED,
            errorMessage = info.outputData.getString(CallTranslateSttDownloadWorker.KEY_ERROR) ?: "Download failed.",
        )
        WorkInfo.State.CANCELLED -> CallSttDownloadState(
            packId = packId,
            status = OfflineDownloadStatus.CANCELLED,
            errorMessage = "Paused. Tap Resume to continue.",
        )
        WorkInfo.State.SUCCEEDED -> CallSttDownloadState(
            packId = packId,
            status = OfflineDownloadStatus.IDLE,
            progressPercent = 100,
        )
    }
}
