package com.example.core.offline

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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import com.example.speech.SherpaVoiceDownloadWorker
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

enum class OfflineDownloadKind(val wire: String) {
    GGUF("gguf"),
    VOSK("vosk"),
    VISION("vision"),
    OCR("ocr"),
    TINYASR("tinyasr"),
}

enum class OfflineDownloadStatus {
    IDLE,
    QUEUED,
    DOWNLOADING,
    VERIFYING,
    EXTRACTING,
    PAUSED,
    FAILED,
    CANCELLED,
}

data class OfflineDownloadState(
    val itemId: String,
    val kind: OfflineDownloadKind,
    val status: OfflineDownloadStatus,
    val progressPercent: Int = 0,
    val bytesRead: Long = 0L,
    val totalBytes: Long = -1L,
    val errorMessage: String? = null,
)

/**
 * Resumable WorkManager downloader for offline GGUF brain models, Vosk speech models,
 * SmolVLM vision pair (GGUF + mmproj), and Tesseract OCR traineddata (`eng` + `hin`).
 */
class OfflineAssetDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val kindWire = inputData.getString(KEY_KIND).orEmpty()
        val itemId = inputData.getString(KEY_ITEM_ID).orEmpty()
        val kind = OfflineDownloadKind.entries.firstOrNull { it.wire == kindWire }
            ?: return@withContext failure(itemId, kindWire, "Unknown offline asset type.")

        when (kind) {
            OfflineDownloadKind.GGUF -> downloadGguf(itemId)
            OfflineDownloadKind.VOSK -> downloadVosk(itemId)
            OfflineDownloadKind.VISION -> downloadVision(itemId)
            OfflineDownloadKind.OCR -> downloadOcr(itemId)
            OfflineDownloadKind.TINYASR -> downloadTinyAsr(itemId)
        }
    }

    private suspend fun downloadGguf(modelId: String): Result {
        val hfOverrides = OfflineModeStore.current(applicationContext).hfMetadataOverrides
        val spec = OfflineModelCatalog.findSpec(modelId, hfOverrides)
            ?: return failure(modelId, OfflineDownloadKind.GGUF.wire, "Unknown GGUF model: $modelId")

        val root = OfflineModelCatalog.modelsRootDir(applicationContext)
        if (!root.exists() && !root.mkdirs()) {
            return failure(modelId, OfflineDownloadKind.GGUF.wire, "Cannot create model storage directory.")
        }

        val partFile = OfflineModelCatalog.partialFile(applicationContext, spec)
        val targetFile = OfflineModelCatalog.modelFile(applicationContext, spec)

        return try {
            downloadResumable(
                url = spec.downloadUrl,
                partFile = partFile,
                expectedSizeBytes = spec.exactSizeBytes,
                itemId = modelId,
                kind = OfflineDownloadKind.GGUF,
                maxProgressPct = 90,
            )

            setProgress(
                workDataOf(
                    KEY_ITEM_ID to modelId,
                    KEY_KIND to OfflineDownloadKind.GGUF.wire,
                    KEY_STAGE to STAGE_VERIFYING,
                    KEY_PROGRESS to 92,
                    KEY_BYTES_READ to partFile.length(),
                    KEY_TOTAL_BYTES to spec.exactSizeBytes,
                ),
            )

            if (!OfflineModelCatalog.hasGgufMagic(partFile)) {
                runCatching { partFile.delete() }
                throw IOException("Downloaded file is not a valid GGUF model.")
            }

            if (spec.isChecksumAvailable) {
                val actualSha = computeSha256(partFile) { isStopped }
                if (!actualSha.equals(spec.sha256Checksum, ignoreCase = true)) {
                    runCatching { partFile.delete() }
                    throw IOException("SHA-256 checksum mismatch. File removed for safety.")
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            OfflineModelCatalog.invalidateDownloadedCache()

            if (OfflineModeStore.current(applicationContext).selectedModelId == null) {
                OfflineModeStore.selectModel(applicationContext, modelId)
            }

            // Best-effort quick local benchmark right after download to rank models on this device.
            runCatching {
                val engine = OfflineLlmEngine(applicationContext)
                engine.benchmark(spec)
                engine.unload()
            }

            Result.success(
                workDataOf(
                    KEY_ITEM_ID to modelId,
                    KEY_KIND to OfflineDownloadKind.GGUF.wire,
                ),
            )
        } catch (ce: CancellationException) {
            // Preserve .part file so user can resume seamlessly later!
            throw ce
        } catch (t: Throwable) {
            failure(modelId, OfflineDownloadKind.GGUF.wire, t.localizedMessage ?: "GGUF download failed.")
        }
    }

    private suspend fun downloadVosk(modelId: String): Result {
        val spec = VoskCatalog.findSpec(modelId)
            ?: return failure(modelId, OfflineDownloadKind.VOSK.wire, "Unknown Vosk model: $modelId")

        val root = VoskCatalog.modelsRootDir(applicationContext)
        if (!root.exists() && !root.mkdirs()) {
            return failure(modelId, OfflineDownloadKind.VOSK.wire, "Cannot create Vosk storage directory.")
        }

        val partFile = VoskCatalog.partialZipFile(applicationContext, spec)
        val stagingDir = File(root, ".staging-${spec.id}")
        val targetDir = VoskCatalog.modelDir(applicationContext, spec.id)

        return try {
            runCatching { stagingDir.deleteRecursively() }
            downloadResumable(
                url = spec.downloadUrl,
                partFile = partFile,
                expectedSizeBytes = spec.exactSizeBytes,
                itemId = modelId,
                kind = OfflineDownloadKind.VOSK,
                maxProgressPct = 82,
            )

            setProgress(
                workDataOf(
                    KEY_ITEM_ID to modelId,
                    KEY_KIND to OfflineDownloadKind.VOSK.wire,
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 86,
                    KEY_BYTES_READ to partFile.length(),
                    KEY_TOTAL_BYTES to spec.exactSizeBytes,
                ),
            )

            extractZipSafely(
                zipFile = partFile,
                destDir = stagingDir,
                stripTopPrefix = spec.id,
                shouldAbort = { isStopped },
            )

            if (!VoskCatalog.isValidVoskDir(stagingDir)) {
                throw IOException("Extracted Vosk archive is missing required speech files.")
            }

            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            runCatching { partFile.delete() }

            if (OfflineModeStore.current(applicationContext).activeVoskModelId == null) {
                OfflineModeStore.selectVoskModel(applicationContext, modelId)
            }

            Result.success(
                workDataOf(
                    KEY_ITEM_ID to modelId,
                    KEY_KIND to OfflineDownloadKind.VOSK.wire,
                ),
            )
        } catch (ce: CancellationException) {
            runCatching { stagingDir.deleteRecursively() }
            // Keep .part file for resume!
            throw ce
        } catch (t: Throwable) {
            runCatching { stagingDir.deleteRecursively() }
            failure(modelId, OfflineDownloadKind.VOSK.wire, t.localizedMessage ?: "Vosk download failed.")
        }
    }

    private suspend fun downloadVision(visionId: String): Result {
        val spec = OfflineModelCatalog.VISION_MODEL_SPEC
        if (visionId != spec.id) {
            return failure(visionId, OfflineDownloadKind.VISION.wire, "Unknown vision model: $visionId")
        }
        val hw = OfflineModelCatalog.readDeviceSpecs(applicationContext)
        if (!OfflineModelCatalog.isVisionCompatible(hw)) {
            return failure(visionId, OfflineDownloadKind.VISION.wire, "Screen vision requires arm64-v8a and 6 GB+ RAM.")
        }
        val root = OfflineModelCatalog.visionRootDir(applicationContext)
        if (!root.exists() && !root.mkdirs()) {
            return failure(visionId, OfflineDownloadKind.VISION.wire, "Cannot create vision storage directory.")
        }
        val hfOverrides = OfflineModeStore.current(applicationContext).hfMetadataOverrides
        val totalRemaining = spec.files.sumOf { fileSpec ->
            val target = OfflineModelCatalog.visionFile(applicationContext, fileSpec)
            if (target.isFile && OfflineModelCatalog.hasGgufMagic(target)) 0L
            else {
                val liveSize = hfOverrides[fileSpec.metadataKey(spec.repoId)]?.sizeBytes ?: 0L
                val expected = if (liveSize > 0L) liveSize else fileSpec.fallbackSizeBytes
                val partial = OfflineModelCatalog.visionPartialFile(applicationContext, fileSpec).length().coerceAtLeast(0L)
                (expected - partial).coerceAtLeast(0L)
            }
        }
        val freeBytes = runCatching { StatFs(root.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (!OfflineModelCatalog.hasEnoughSpaceFor(freeBytes, totalRemaining)) {
            return failure(visionId, OfflineDownloadKind.VISION.wire, "Not enough free storage for SmolVLM Vision (+150 MB headroom).")
        }

        return try {
            val fileCount = spec.files.size
            spec.files.forEachIndexed { idx, fileSpec ->
                val targetFile = OfflineModelCatalog.visionFile(applicationContext, fileSpec)
                if (targetFile.isFile && OfflineModelCatalog.hasGgufMagic(targetFile)) return@forEachIndexed

                val meta = hfOverrides[fileSpec.metadataKey(spec.repoId)]
                val expectedSize = if (meta != null && meta.sizeBytes > 0L) meta.sizeBytes else fileSpec.fallbackSizeBytes
                val expectedSha = meta?.sha256?.takeIf { it.length == 64 } ?: fileSpec.fallbackSha256
                val partFile = OfflineModelCatalog.visionPartialFile(applicationContext, fileSpec)

                downloadResumable(
                    url = fileSpec.downloadUrl,
                    partFile = partFile,
                    expectedSizeBytes = expectedSize,
                    itemId = visionId,
                    kind = OfflineDownloadKind.VISION,
                    maxProgressPct = (((idx + 1) * 90) / fileCount).coerceIn(10, 90),
                )

                if (!OfflineModelCatalog.hasGgufMagic(partFile)) {
                    runCatching { partFile.delete() }
                    throw IOException("Downloaded vision file ${fileSpec.fileName} is invalid.")
                }
                if (expectedSha.length == 64) {
                    setProgress(
                        workDataOf(
                            KEY_ITEM_ID to visionId,
                            KEY_KIND to OfflineDownloadKind.VISION.wire,
                            KEY_STAGE to STAGE_VERIFYING,
                            KEY_PROGRESS to 94,
                            KEY_BYTES_READ to partFile.length(),
                            KEY_TOTAL_BYTES to expectedSize,
                        ),
                    )
                    val actual = computeSha256(partFile) { isStopped }
                    if (!actual.equals(expectedSha, ignoreCase = true)) {
                        runCatching { partFile.delete() }
                        throw IOException("SHA-256 mismatch on ${fileSpec.fileName}.")
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
            }

            Result.success(
                workDataOf(
                    KEY_ITEM_ID to visionId,
                    KEY_KIND to OfflineDownloadKind.VISION.wire,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            failure(visionId, OfflineDownloadKind.VISION.wire, t.localizedMessage ?: "Vision download failed.")
        }
    }

    private suspend fun downloadOcr(bundleId: String): Result {
        val tessDir = OfflineModelCatalog.ocrTessdataDir(applicationContext)
        if (!tessDir.exists() && !tessDir.mkdirs()) {
            return failure(bundleId, OfflineDownloadKind.OCR.wire, "Cannot create OCR tessdata directory.")
        }
        return try {
            val langs = OfflineModelCatalog.OCR_LANGUAGE_SPECS
            langs.forEachIndexed { idx, lang ->
                val target = OfflineModelCatalog.ocrFile(applicationContext, lang)
                if (target.isFile && target.length() > 100_000L) return@forEachIndexed
                val part = OfflineModelCatalog.ocrPartialFile(applicationContext, lang)
                downloadResumable(
                    url = lang.downloadUrl,
                    partFile = part,
                    expectedSizeBytes = lang.fallbackSizeBytes,
                    itemId = bundleId,
                    kind = OfflineDownloadKind.OCR,
                    maxProgressPct = (((idx + 1) * 95) / langs.size).coerceIn(20, 95),
                )
                if (part.length() < 100_000L) {
                    runCatching { part.delete() }
                    throw IOException("OCR file ${lang.fileName} is incomplete.")
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
            }
            Result.success(
                workDataOf(
                    KEY_ITEM_ID to bundleId,
                    KEY_KIND to OfflineDownloadKind.OCR.wire,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            failure(bundleId, OfflineDownloadKind.OCR.wire, t.localizedMessage ?: "OCR download failed.")
        }
    }

    private suspend fun downloadTinyAsr(modelId: String): Result {
        val spec = TinyAsrCatalog.findSpec(modelId)
            ?: return failure(modelId, OfflineDownloadKind.TINYASR.wire, "Unknown TinyASR pack: $modelId")

        val root = TinyAsrCatalog.rootDir(applicationContext)
        if (!root.exists() && !root.mkdirs()) {
            return failure(modelId, OfflineDownloadKind.TINYASR.wire, "Cannot create TinyASR storage directory.")
        }

        val partFile = TinyAsrCatalog.partialGzFile(applicationContext, spec)
        val stagingFile = File(root, ".staging-${spec.id}")
        val targetFile = TinyAsrCatalog.modelFile(applicationContext, spec)

        return try {
            // Also fetch Silero VAD when downloading any multilingual TinyASR pack
            if (!spec.isVadHelper && !TinyAsrCatalog.isSileroVadInstalled(applicationContext)) {
                val vadSpec = TinyAsrCatalog.SILERO_VAD_SPEC
                val vadPart = TinyAsrCatalog.partialGzFile(applicationContext, vadSpec)
                val vadStage = File(root, ".staging-silero_vad")
                val vadTarget = TinyAsrCatalog.sileroVadFile(applicationContext)
                downloadResumable(
                    url = vadSpec.downloadUrl,
                    partFile = vadPart,
                    expectedSizeBytes = vadSpec.estimatedCompressedBytes,
                    itemId = modelId,
                    kind = OfflineDownloadKind.TINYASR,
                    maxProgressPct = 15,
                )
                extractGzipSafely(vadPart, vadStage, maxOutBytes = 64L * 1024L * 1024L) { isStopped }
                if (vadTarget.exists()) vadTarget.delete()
                if (!vadStage.renameTo(vadTarget)) {
                    vadStage.copyTo(vadTarget, overwrite = true)
                    vadStage.delete()
                }
                runCatching { vadPart.delete() }
            }

            downloadResumable(
                url = spec.downloadUrl,
                partFile = partFile,
                expectedSizeBytes = spec.estimatedCompressedBytes,
                itemId = modelId,
                kind = OfflineDownloadKind.TINYASR,
                maxProgressPct = 84,
            )

            setProgress(
                workDataOf(
                    KEY_ITEM_ID to modelId,
                    KEY_KIND to OfflineDownloadKind.TINYASR.wire,
                    KEY_STAGE to STAGE_EXTRACTING,
                    KEY_PROGRESS to 90,
                    KEY_BYTES_READ to partFile.length(),
                    KEY_TOTAL_BYTES to spec.estimatedCompressedBytes,
                ),
            )

            extractGzipSafely(
                gzFile = partFile,
                destFile = stagingFile,
                maxOutBytes = 256L * 1024L * 1024L,
                shouldAbort = { isStopped },
            )
            if (stagingFile.length() < 80_000L) {
                runCatching { stagingFile.delete() }
                throw IOException("Extracted TinyASR file ${spec.id} is incomplete.")
            }
            if (targetFile.exists()) targetFile.delete()
            if (!stagingFile.renameTo(targetFile)) {
                stagingFile.copyTo(targetFile, overwrite = true)
                stagingFile.delete()
            }
            runCatching { partFile.delete() }

            if (!spec.isVadHelper) {
                OfflineModeStore.selectTinyAsrModel(applicationContext, modelId)
            } else {
                OfflineModeStore.setUseTinyAsrOffline(applicationContext, true)
            }

            Result.success(
                workDataOf(
                    KEY_ITEM_ID to modelId,
                    KEY_KIND to OfflineDownloadKind.TINYASR.wire,
                ),
            )
        } catch (ce: CancellationException) {
            runCatching { stagingFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { stagingFile.delete() }
            failure(modelId, OfflineDownloadKind.TINYASR.wire, t.localizedMessage ?: "TinyASR download failed.")
        }
    }

    private fun extractGzipSafely(
        gzFile: File,
        destFile: File,
        maxOutBytes: Long,
        shouldAbort: () -> Boolean = { false },
    ) {
        var total = 0L
        var completed = false
        try {
            GZIPInputStream(BufferedInputStream(FileInputStream(gzFile), 32 * 1024)).use { gzis ->
                FileOutputStream(destFile).use { out ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        if (shouldAbort()) throw CancellationException("Extraction cancelled")
                        val count = gzis.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxOutBytes) {
                            throw IOException("Decompressed TinyASR file exceeds safe limit.")
                        }
                        out.write(buffer, 0, count)
                    }
                }
            }
            completed = true
        } finally {
            if (!completed) runCatching { destFile.delete() }
        }
    }

    private suspend fun downloadResumable(
        url: String,
        partFile: File,
        expectedSizeBytes: Long,
        itemId: String,
        kind: OfflineDownloadKind,
        maxProgressPct: Int,
    ) {
        var existingBytes = if (partFile.isFile) partFile.length().coerceAtLeast(0L) else 0L
        if (expectedSizeBytes > 0L && existingBytes > expectedSizeBytes) {
            partFile.delete()
            existingBytes = 0L
        }

        // Pre-flight free-space check (remaining + 150 MB safety buffer)
        val remainingEstimate = if (expectedSizeBytes > 0L) (expectedSizeBytes - existingBytes).coerceAtLeast(0L) else 256L * 1024L * 1024L
        val freeBytes = runCatching { StatFs(partFile.parentFile!!.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (!OfflineModelCatalog.hasEnoughSpaceFor(freeBytes, remainingEstimate)) {
            throw IOException("Not enough free storage. Free up space and retry.")
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "Stardive-Android-Offline")
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 416 && expectedSizeBytes > 0L && existingBytes == expectedSizeBytes) {
                // Already fully downloaded
                return
            }
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("Download failed (HTTP ${response.code}).")
            }

            val body = response.body ?: throw IOException("Empty download response.")
            val isResumed = response.code == 206 && existingBytes > 0L
            val offset = if (isResumed) existingBytes else 0L
            val totalBytes = when {
                isResumed && body.contentLength() > 0L -> offset + body.contentLength()
                body.contentLength() > 0L -> body.contentLength()
                expectedSizeBytes > 0L -> expectedSizeBytes
                else -> -1L
            }

            // Re-check free space against authoritative Content-Length if server returned a larger size
            if (totalBytes > 0L) {
                val realRemaining = (totalBytes - offset).coerceAtLeast(0L)
                if (!OfflineModelCatalog.hasEnoughSpaceFor(freeBytes, realRemaining)) {
                    throw IOException("Not enough free storage for this download.")
                }
            }

            var bytesRead = offset
            var lastPct = -1
            RandomAccessFile(partFile, "rw").use { raf ->
                if (!isResumed) {
                    raf.setLength(0L)
                }
                raf.seek(offset)
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (isStopped) throw CancellationException("Download paused/cancelled")
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        raf.write(buffer, 0, count)
                        bytesRead += count

                        val pct = if (totalBytes > 0L) {
                            ((bytesRead.toDouble() / totalBytes.toDouble()) * maxProgressPct).toInt().coerceIn(0, maxProgressPct)
                        } else {
                            ((bytesRead / (2L * 1024L * 1024L)).toInt().coerceIn(1, maxProgressPct - 1))
                        }
                        if (pct != lastPct) {
                            lastPct = pct
                            setProgress(
                                workDataOf(
                                    KEY_ITEM_ID to itemId,
                                    KEY_KIND to kind.wire,
                                    KEY_STAGE to STAGE_DOWNLOADING,
                                    KEY_PROGRESS to pct,
                                    KEY_BYTES_READ to bytesRead,
                                    KEY_TOTAL_BYTES to totalBytes,
                                ),
                            )
                        }
                    }
                    raf.fd.sync()
                }
            }

            if (totalBytes > 0L && bytesRead < totalBytes) {
                throw IOException("Download incomplete ($bytesRead of $totalBytes bytes). Tap Resume to continue.")
            }
        }
    }

    private fun failure(itemId: String, kindWire: String, message: String): Result =
        Result.failure(
            workDataOf(
                KEY_ITEM_ID to itemId,
                KEY_KIND to kindWire,
                KEY_ERROR to message,
            ),
        )

    companion object {
        const val KEY_ITEM_ID = "item_id"
        const val KEY_KIND = "kind"
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        const val KEY_BYTES_READ = "bytes_read"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"

        const val STAGE_DOWNLOADING = "downloading"
        const val STAGE_VERIFYING = "verifying"
        const val STAGE_EXTRACTING = "extracting"
        const val TAG_OFFLINE_DOWNLOAD = "offline_asset_download"
        private const val MAX_ZIP_EXTRACTED_BYTES = 256L * 1024L * 1024L

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        fun computeSha256(file: File, shouldAbort: () -> Boolean = { false }): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (shouldAbort()) throw CancellationException("Checksum cancelled")
                    val read = fis.read(buffer)
                    if (read < 0) break
                    if (read > 0) digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { b -> "%02x".format(b) }
        }

        fun extractZipSafely(
            zipFile: File,
            destDir: File,
            stripTopPrefix: String? = null,
            shouldAbort: () -> Boolean = { false },
        ) {
            if (!destDir.exists() && !destDir.mkdirs()) {
                throw IOException("Unable to create extraction directory.")
            }
            val canonicalRoot = destDir.canonicalFile
            var totalExtracted = 0L
            var completed = false

            try {
                ZipInputStream(BufferedInputStream(FileInputStream(zipFile), 32 * 1024)).use { zis ->
                    val buffer = ByteArray(32 * 1024)
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (shouldAbort()) throw CancellationException("Extraction cancelled")
                        val relPath = SherpaVoiceDownloadWorker.sanitizeTarEntryPath(entry.name, stripTopPrefix)
                        if (relPath != null) {
                            val target = File(canonicalRoot, relPath).canonicalFile
                            val prefix = canonicalRoot.path + File.separator
                            if (target.path != canonicalRoot.path && !target.path.startsWith(prefix)) {
                                throw SecurityException("Blocked unsafe zip entry path: ${entry.name}")
                            }
                            if (entry.isDirectory) {
                                if (!target.exists() && !target.mkdirs()) {
                                    throw IOException("Failed to create folder: ${target.name}")
                                }
                            } else {
                                target.parentFile?.let { p ->
                                    if (!p.exists() && !p.mkdirs()) {
                                        throw IOException("Failed to create parent folder: ${p.name}")
                                    }
                                }
                                FileOutputStream(target).use { out ->
                                    while (true) {
                                        if (shouldAbort()) throw CancellationException("Extraction cancelled")
                                        val count = zis.read(buffer)
                                        if (count < 0) break
                                        totalExtracted += count
                                        if (totalExtracted > MAX_ZIP_EXTRACTED_BYTES) {
                                            throw IOException("Extracted archive exceeds safe size limit.")
                                        }
                                        out.write(buffer, 0, count)
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                completed = true
            } finally {
                if (!completed) {
                    runCatching { destDir.deleteRecursively() }
                }
            }
        }
    }
}

object OfflineDownloadManager {

    private const val TAG_ITEM_PREFIX = "offline_item_"

    fun uniqueWorkName(kind: OfflineDownloadKind, itemId: String): String =
        "offline_dl_${kind.wire}_$itemId"

    fun enqueue(context: Context, kind: OfflineDownloadKind, itemId: String) {
        val wifiOnly = OfflineModeStore.current(context).wifiOnlyDownloads
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<OfflineAssetDownloadWorker>()
            .setInputData(
                workDataOf(
                    OfflineAssetDownloadWorker.KEY_KIND to kind.wire,
                    OfflineAssetDownloadWorker.KEY_ITEM_ID to itemId,
                ),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build(),
            )
            .addTag(OfflineAssetDownloadWorker.TAG_OFFLINE_DOWNLOAD)
            .addTag("$TAG_ITEM_PREFIX${kind.wire}:$itemId")
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(kind, itemId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Pauses/cancels the active worker while keeping the `.part` file so Resume continues cleanly. */
    fun pauseOrCancel(context: Context, kind: OfflineDownloadKind, itemId: String) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(uniqueWorkName(kind, itemId))
    }

    /** Cancels AND deletes the partial `.part` file completely. */
    fun cancelAndDiscard(context: Context, kind: OfflineDownloadKind, itemId: String) {
        pauseOrCancel(context, kind, itemId)
        when (kind) {
            OfflineDownloadKind.GGUF -> OfflineModelCatalog.findSpec(itemId)?.let {
                runCatching { OfflineModelCatalog.partialFile(context, it).delete() }
            }
            OfflineDownloadKind.VOSK -> VoskCatalog.findSpec(itemId)?.let {
                runCatching { VoskCatalog.partialZipFile(context, it).delete() }
            }
            OfflineDownloadKind.VISION -> OfflineModelCatalog.VISION_MODEL_SPEC.files.forEach { f ->
                runCatching { OfflineModelCatalog.visionPartialFile(context, f).delete() }
            }
            OfflineDownloadKind.OCR -> OfflineModelCatalog.OCR_LANGUAGE_SPECS.forEach { lang ->
                runCatching { OfflineModelCatalog.ocrPartialFile(context, lang).delete() }
            }
            OfflineDownloadKind.TINYASR -> TinyAsrCatalog.findSpec(itemId)?.let {
                runCatching { TinyAsrCatalog.partialGzFile(context, it).delete() }
            }
        }
    }

    fun observeStates(context: Context): Flow<Map<String, OfflineDownloadState>> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTagFlow(OfflineAssetDownloadWorker.TAG_OFFLINE_DOWNLOAD)
            .map { infos ->
                val result = linkedMapOf<String, OfflineDownloadState>()
                for (info in infos) {
                    val tag = info.tags.firstOrNull { it.startsWith(TAG_ITEM_PREFIX) } ?: continue
                    val raw = tag.removePrefix(TAG_ITEM_PREFIX)
                    val kindWire = raw.substringBefore(':')
                    val itemId = raw.substringAfter(':', "")
                    val kind = OfflineDownloadKind.entries.firstOrNull { it.wire == kindWire } ?: continue
                    if (itemId.isBlank()) continue

                    val mapped = toState(itemId, kind, info)
                    val key = "${kind.wire}:$itemId"
                    val existing = result[key]
                    if (existing == null || priority(mapped.status) >= priority(existing.status)) {
                        result[key] = mapped
                    }
                }
                result
            }

    private fun priority(status: OfflineDownloadStatus): Int = when (status) {
        OfflineDownloadStatus.VERIFYING, OfflineDownloadStatus.EXTRACTING -> 6
        OfflineDownloadStatus.DOWNLOADING -> 5
        OfflineDownloadStatus.QUEUED -> 4
        OfflineDownloadStatus.PAUSED -> 3
        OfflineDownloadStatus.FAILED -> 2
        OfflineDownloadStatus.CANCELLED -> 1
        OfflineDownloadStatus.IDLE -> 0
    }

    private fun toState(itemId: String, kind: OfflineDownloadKind, info: WorkInfo): OfflineDownloadState =
        when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> OfflineDownloadState(
                itemId = itemId,
                kind = kind,
                status = OfflineDownloadStatus.QUEUED,
            )
            WorkInfo.State.RUNNING -> {
                val stage = info.progress.getString(OfflineAssetDownloadWorker.KEY_STAGE)
                val status = when (stage) {
                    OfflineAssetDownloadWorker.STAGE_VERIFYING -> OfflineDownloadStatus.VERIFYING
                    OfflineAssetDownloadWorker.STAGE_EXTRACTING -> OfflineDownloadStatus.EXTRACTING
                    else -> OfflineDownloadStatus.DOWNLOADING
                }
                OfflineDownloadState(
                    itemId = itemId,
                    kind = kind,
                    status = status,
                    progressPercent = info.progress.getInt(OfflineAssetDownloadWorker.KEY_PROGRESS, 0),
                    bytesRead = info.progress.getLong(OfflineAssetDownloadWorker.KEY_BYTES_READ, 0L),
                    totalBytes = info.progress.getLong(OfflineAssetDownloadWorker.KEY_TOTAL_BYTES, -1L),
                )
            }
            WorkInfo.State.FAILED -> OfflineDownloadState(
                itemId = itemId,
                kind = kind,
                status = OfflineDownloadStatus.FAILED,
                errorMessage = info.outputData.getString(OfflineAssetDownloadWorker.KEY_ERROR)
                    ?: "Download failed. Tap Retry to resume.",
            )
            WorkInfo.State.CANCELLED -> OfflineDownloadState(
                itemId = itemId,
                kind = kind,
                status = OfflineDownloadStatus.CANCELLED,
                errorMessage = "Paused / cancelled. Tap Resume to continue.",
            )
            WorkInfo.State.SUCCEEDED -> OfflineDownloadState(
                itemId = itemId,
                kind = kind,
                status = OfflineDownloadStatus.IDLE,
                progressPercent = 100,
            )
        }
}
