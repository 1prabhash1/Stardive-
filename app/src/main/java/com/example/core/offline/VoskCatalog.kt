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
    const val MODEL_ID_EN_US = "vosk-model-small-en-us-0.15"
    const val MODEL_ID_ES = "vosk-model-small-es-0.42"
    const val MODEL_ID_FR = "vosk-model-small-fr-0.22"
    const val MODEL_ID_DE = "vosk-model-small-de-0.15"
    const val MODEL_ID_IT = "vosk-model-small-it-0.22"
    const val MODEL_ID_PT = "vosk-model-small-pt-0.3"
    const val MODEL_ID_RU = "vosk-model-small-ru-0.22"
    const val MODEL_ID_CN = "vosk-model-small-cn-0.22"
    const val MODEL_ID_JA = "vosk-model-small-ja-0.22"
    const val MODEL_ID_KO = "vosk-model-small-ko-0.22"
    const val MODEL_ID_AR = "vosk-model-small-ar-0.22"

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
        VoskModelSpec(
            id = MODEL_ID_EN_US,
            displayName = "English — US (Small)",
            languageLabel = "English · United States",
            languageCode = "en-US",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_EN_US.zip",
            exactSizeBytes = 41_205_931L,
            approxSizeLabel = "~40 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_ES,
            displayName = "Spanish (Small)",
            languageLabel = "Español · Spain & LatAm",
            languageCode = "es-ES",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_ES.zip",
            exactSizeBytes = 39_600_000L,
            approxSizeLabel = "~39 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_FR,
            displayName = "French (Small)",
            languageLabel = "Français · France",
            languageCode = "fr-FR",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_FR.zip",
            exactSizeBytes = 42_000_000L,
            approxSizeLabel = "~41 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_DE,
            displayName = "German (Small)",
            languageLabel = "Deutsch · Germany",
            languageCode = "de-DE",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_DE.zip",
            exactSizeBytes = 45_500_000L,
            approxSizeLabel = "~45 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_IT,
            displayName = "Italian (Small)",
            languageLabel = "Italiano · Italy",
            languageCode = "it-IT",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_IT.zip",
            exactSizeBytes = 48_500_000L,
            approxSizeLabel = "~48 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_PT,
            displayName = "Portuguese (Small)",
            languageLabel = "Português · Brazil",
            languageCode = "pt-BR",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_PT.zip",
            exactSizeBytes = 32_500_000L,
            approxSizeLabel = "~31 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_RU,
            displayName = "Russian (Small)",
            languageLabel = "Русский · Russia",
            languageCode = "ru-RU",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_RU.zip",
            exactSizeBytes = 46_000_000L,
            approxSizeLabel = "~45 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_CN,
            displayName = "Chinese (Small)",
            languageLabel = "中文 · Mandarin",
            languageCode = "zh-CN",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_CN.zip",
            exactSizeBytes = 43_000_000L,
            approxSizeLabel = "~42 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_JA,
            displayName = "Japanese (Small)",
            languageLabel = "日本語 · Japan",
            languageCode = "ja-JP",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_JA.zip",
            exactSizeBytes = 49_000_000L,
            approxSizeLabel = "~48 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_KO,
            displayName = "Korean (Small)",
            languageLabel = "한국어 · Korea",
            languageCode = "ko-KR",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_KO.zip",
            exactSizeBytes = 84_000_000L,
            approxSizeLabel = "~82 MB",
        ),
        VoskModelSpec(
            id = MODEL_ID_AR,
            displayName = "Arabic (Small)",
            languageLabel = "العربية · Arabic",
            languageCode = "ar",
            downloadUrl = "$VOSK_BASE/$MODEL_ID_AR.zip",
            exactSizeBytes = 325_000_000L,
            approxSizeLabel = "~318 MB",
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
