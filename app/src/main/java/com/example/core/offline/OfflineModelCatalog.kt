package com.example.core.offline

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.util.Locale

data class DeviceHardwareSpecs(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val freeStorageBytes: Long,
    val isArm64: Boolean,
    val primaryAbi: String,
) {
    val totalRamGb: Double
        get() = totalRamBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)

    val freeStorageGb: Double
        get() = freeStorageBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)

    fun ramLabel(): String = String.format(Locale.US, "%.1f GB RAM", totalRamGb)
    fun storageLabel(): String = String.format(Locale.US, "%.1f GB free", freeStorageGb)
}

enum class OfflineModelFamily {
    QWEN25,
    LLAMA32,
}

data class OfflineModelSpec(
    val id: String,
    val displayName: String,
    val shortName: String,
    val fileName: String,
    val downloadUrl: String,
    val exactSizeBytes: Long,
    val approxSizeLabel: String,
    val sha256Checksum: String,
    val license: String,
    val ramTierLabel: String,
    val expectedAbility: String,
    val disclaimer: String = OfflineModelCatalog.UNIVERSAL_DISCLAIMER,
    val family: OfflineModelFamily,
    val recommendedContextSize: Int,
) {
    val isChecksumAvailable: Boolean
        get() = sha256Checksum.length == 64
}

/**
 * Catalog and hardware-based recommendation engine for local `llama.cpp` GGUF models.
 * All downloaded GGUF files live under `noBackupFilesDir/offline_models/gguf/`.
 */
object OfflineModelCatalog {

    const val UNIVERSAL_DISCLAIMER = "Can make mistakes; no live information."
    const val SAFETY_STORAGE_BUFFER_BYTES = 150L * 1024L * 1024L // 150 MB headroom

    const val MODEL_ID_QWEN_05B = "qwen2_5_0_5b"
    const val MODEL_ID_LLAMA_1B = "llama_3_2_1b"
    const val MODEL_ID_LLAMA_3B = "llama_3_2_3b"

    private const val HF_BASE = "https://huggingface.co/bartowski"

    val SUPPORTED_MODELS: List<OfflineModelSpec> = listOf(
        OfflineModelSpec(
            id = MODEL_ID_QWEN_05B,
            displayName = "Qwen2.5 0.5B Instruct",
            shortName = "Qwen2.5 0.5B",
            fileName = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BASE/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 397_808_192L,
            approxSizeLabel = "~400 MB",
            sha256Checksum = "6eb923e7d26e9cea28811e1a8e852009b21242fb157b26149d3b188f3a8c8653",
            license = "Apache 2.0",
            ramTierLabel = "Under 5.5 GB RAM",
            expectedAbility = "Short English replies; weak Hindi",
            family = OfflineModelFamily.QWEN25,
            recommendedContextSize = 1024,
        ),
        OfflineModelSpec(
            id = MODEL_ID_LLAMA_1B,
            displayName = "Llama 3.2 1B Instruct",
            shortName = "Llama 3.2 1B",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BASE/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 807_694_464L,
            approxSizeLabel = "~808 MB",
            sha256Checksum = "6f85a640a97cf2bf5b8e764087b1e83da0fdb51d7c9fab7d0fece9385611df83",
            license = "Llama 3.2 Community",
            ramTierLabel = "5.5 to 7.5 GB RAM",
            expectedAbility = "Chat, short summaries, basic Hindi",
            family = OfflineModelFamily.LLAMA32,
            recommendedContextSize = 1536,
        ),
        OfflineModelSpec(
            id = MODEL_ID_LLAMA_3B,
            displayName = "Llama 3.2 3B Instruct",
            shortName = "Llama 3.2 3B",
            fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BASE/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 2_019_377_696L,
            approxSizeLabel = "~2 GB",
            sha256Checksum = "6c1a2b41161032677be168d354123594c0e6e67d2b9227c84f296ad037c728ff",
            license = "Llama 3.2 Community",
            ramTierLabel = "Over 7.5 GB RAM",
            expectedAbility = "Better drafts & short multi-step tasks",
            family = OfflineModelFamily.LLAMA32,
            recommendedContextSize = 2048,
        ),
    )

    fun findSpec(modelId: String?): OfflineModelSpec? =
        if (modelId.isNullOrBlank()) null else SUPPORTED_MODELS.firstOrNull { it.id == modelId }

    fun recommendModelId(totalRamGb: Double): String = when {
        totalRamGb < 5.5 -> MODEL_ID_QWEN_05B
        totalRamGb <= 7.5 -> MODEL_ID_LLAMA_1B
        else -> MODEL_ID_LLAMA_3B
    }

    fun readDeviceSpecs(context: Context): DeviceHardwareSpecs {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        if (am != null) {
            am.getMemoryInfo(memInfo)
        }
        val freeStorage = runCatching {
            val stat = StatFs(app.noBackupFilesDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
        val abis = Build.SUPPORTED_ABIS.orEmpty()
        val isArm64 = abis.any { it.equals("arm64-v8a", ignoreCase = true) }
        return DeviceHardwareSpecs(
            totalRamBytes = memInfo.totalMem.coerceAtLeast(0L),
            availableRamBytes = memInfo.availMem.coerceAtLeast(0L),
            freeStorageBytes = freeStorage.coerceAtLeast(0L),
            isArm64 = isArm64,
            primaryAbi = abis.firstOrNull().orEmpty().ifBlank { "unknown" },
        )
    }

    fun hasEnoughSpaceFor(freeBytes: Long, remainingBytes: Long): Boolean =
        freeBytes >= (remainingBytes.coerceAtLeast(0L) + SAFETY_STORAGE_BUFFER_BYTES)

    fun modelsRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_models/gguf")

    fun modelFile(context: Context, spec: OfflineModelSpec): File =
        File(modelsRootDir(context), spec.fileName)

    fun partialFile(context: Context, spec: OfflineModelSpec): File =
        File(modelsRootDir(context), "${spec.fileName}.part")

    fun isModelDownloaded(context: Context, modelId: String): Boolean {
        val spec = findSpec(modelId) ?: return false
        val file = modelFile(context, spec)
        return file.isFile && file.length() > 0L && hasGgufMagic(file)
    }

    fun partialBytes(context: Context, modelId: String): Long {
        val spec = findSpec(modelId) ?: return 0L
        val part = partialFile(context, spec)
        return if (part.isFile) part.length().coerceAtLeast(0L) else 0L
    }

    fun downloadedModelIds(context: Context): Set<String> =
        SUPPORTED_MODELS
            .filter { isModelDownloaded(context, it.id) }
            .mapTo(linkedSetOf()) { it.id }

    fun deleteModel(context: Context, modelId: String): Boolean {
        val spec = findSpec(modelId) ?: return false
        val file = modelFile(context, spec)
        val part = partialFile(context, spec)
        runCatching { part.delete() }
        val ok = if (file.exists()) file.delete() else true
        if (OfflineModeStore.current(context).selectedModelId == modelId) {
            OfflineModeStore.selectModel(context, downloadedModelIds(context).firstOrNull())
        }
        return ok
    }

    fun hasGgufMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val magic = ByteArray(4)
                val read = fis.read(magic)
                read == 4 &&
                    magic[0] == 'G'.code.toByte() &&
                    magic[1] == 'G'.code.toByte() &&
                    magic[2] == 'U'.code.toByte() &&
                    magic[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
    }
}
