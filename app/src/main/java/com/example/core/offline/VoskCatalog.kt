package com.example.core.offline

import android.content.Context
import java.io.File

data class VoskModelSpec(
    val id: String,
    val displayName: String,
    val languageLabel: String,
    val languageCode: String,
    val downloadUrl: String,
    val exactSizeBytes: Long,
    val approxSizeLabel: String,
    val license: String = "Apache 2.0",
)

/**
 * Catalog and local storage resolver for offline Vosk speech input models.
 * Models are stored under `noBackupFilesDir/offline_models/vosk/<id>/`.
 */
object VoskCatalog {

    const val MODEL_ID_HI = "vosk-model-small-hi-0.22"
    const val MODEL_ID_EN_IN = "vosk-model-small-en-in-0.4"

    private const val VOSK_BASE = "https://alphacephei.com/vosk/models"

    val SUPPORTED_MODELS: List<VoskModelSpec> = listOf(
        VoskModelSpec(
            id = MODEL_ID_HI,
            displayName = "Hindi (Small)",
            languageLabel = "हिन्दी · India",
            languageCode = "hi-IN",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_HI.zip",
            exactSizeBytes = 44_458_845L,
            approxSizeLabel = "~42 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_EN_IN,
            displayName = "English — India (Small)",
            languageLabel = "English · India",
            languageCode = "en-IN",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_EN_IN.zip",
            exactSizeBytes = 37_573_330L,
            approxSizeLabel = "~36 MB",
        ),
    )

    fun findSpec(modelId: String?): VoskModelSpec? =
        if (modelId.isNullOrBlank()) null else SUPPORTED_MODELS.firstOrNull { it.id == modelId }

    fun modelsRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_models/vosk")

    fun modelDir(context: Context, modelId: String): File =
        File(modelsRootDir(context), modelId)

    fun partialZipFile(context: Context, spec: VoskModelSpec): File =
        File(modelsRootDir(context), ".download-${spec.id}.zip.part")

    fun partialBytes(context: Context, modelId: String): Long {
        val spec = findSpec(modelId) ?: return 0L
        val part = partialZipFile(context, spec)
        return if (part.isFile) part.length().coerceAtLeast(0L) else 0L
    }

    fun isValidVoskDir(dir: File): Boolean {
        if (!dir.isDirectory) return false
        val root = resolveExtractedRoot(dir) ?: return false
        return File(root, "am").isDirectory &&
            File(root, "conf").isDirectory &&
            (File(root, "graph").isDirectory || File(root, "ivector").isDirectory)
    }

    fun resolveExtractedRoot(dir: File): File? {
        if (!dir.isDirectory) return null
        if (File(dir, "am").isDirectory && File(dir, "conf").isDirectory) return dir
        val nested = dir.listFiles().orEmpty().firstOrNull {
            it.isDirectory && File(it, "am").isDirectory && File(it, "conf").isDirectory
        }
        return nested
    }

    fun isModelInstalled(context: Context, modelId: String): Boolean =
        isValidVoskDir(modelDir(context, modelId))

    fun installedModelIds(context: Context): Set<String> =
        SUPPORTED_MODELS
            .filter { isModelInstalled(context, it.id) }
            .mapTo(linkedSetOf()) { it.id }

    fun deleteModel(context: Context, modelId: String): Boolean {
        val spec = findSpec(modelId) ?: return false
        runCatching { partialZipFile(context, spec).delete() }
        runCatching { File(modelsRootDir(context), ".staging-${spec.id}").deleteRecursively() }
        val dir = modelDir(context, modelId)
        val ok = if (dir.exists()) dir.deleteRecursively() else true
        if (OfflineModeStore.current(context).activeVoskModelId == modelId) {
            OfflineModeStore.selectVoskModel(context, installedModelIds(context).firstOrNull())
        }
        return ok
    }
}
