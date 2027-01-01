package com.example.core.offline

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

data class TinyAsrModelSpec(
    val id: String,
    val displayName: String,
    val languageLabel: String,
    val languageCodes: List<String>,
    val downloadUrl: String,
    val approxSizeLabel: String,
    val estimatedCompressedBytes: Long,
    val voskFallbackIds: List<String> = emptyList(),
    val isVadHelper: Boolean = false,
)

/**
 * Catalog and local storage resolver for TelegramMessenger/TinyASR (`dkaraush/tinyasr` v10).
 *
 * Models come from `https://huggingface.co/TelegramMessenger/TinyASR/raw/main/models.json`
 * (`silero_vad.onnx.gz` + INT4 `.tzf.gz` multilingual packs) and are extracted cleanly into
 * `noBackupFilesDir/offline_models/tinyasr/`.
 */
object TinyAsrCatalog {

    const val MODELS_JSON_URL = "https://huggingface.co/TelegramMessenger/TinyASR/raw/main/models.json"
    const val REPO_BASE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main"
    const val MODEL_ID_SILERO_VAD = "silero_vad"
    const val MODEL_ID_EN_RU_UK = "en-ru-uk"
    const val MODEL_ID_HI_MR_UR = "hi-mr-ur"
    const val MODEL_ID_EN_ES_IT_PT = "en-es-it-pt"
    const val MODEL_ID_FR_DE = "fr-de"

    val SILERO_VAD_SPEC = TinyAsrModelSpec(
        id = MODEL_ID_SILERO_VAD,
        displayName = "Silero VAD (Speech Detector)",
        languageLabel = "Neural Voice Activity Detection (ONNX)",
        languageCodes = listOf("all"),
        downloadUrl = "$REPO_BASE_URL/silero_vad.onnx.gz",
        approxSizeLabel = "~1.1 MB",
        estimatedCompressedBytes = 1_150_000L,
        isVadHelper = true,
    )

    val BUILTIN_PACKS: List<TinyAsrModelSpec> = listOf(
        TinyAsrModelSpec(
            id = MODEL_ID_HI_MR_UR,
            displayName = "TinyASR · Hindi, Marathi & Urdu",
            languageLabel = "hi · mr · ur (INT4 .tzf)",
            languageCodes = listOf("hi", "mr", "ur", "en"),
            downloadUrl = "$REPO_BASE_URL/hi-mr-ur.tzf.gz",
            approxSizeLabel = "~42 MB",
            estimatedCompressedBytes = 44_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_HI, VoskCatalog.MODEL_ID_EN_IN),
        ),
        TinyAsrModelSpec(
            id = MODEL_ID_EN_RU_UK,
            displayName = "TinyASR · English, Russian & Ukrainian",
            languageLabel = "en · ru · uk (INT4 .tzf)",
            languageCodes = listOf("en", "ru", "uk"),
            downloadUrl = "$REPO_BASE_URL/en-ru-uk.tzf.gz",
            approxSizeLabel = "~48 MB",
            estimatedCompressedBytes = 50_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_EN_IN, VoskCatalog.MODEL_ID_EN_US, VoskCatalog.MODEL_ID_RU),
        ),
        TinyAsrModelSpec(
            id = MODEL_ID_EN_ES_IT_PT,
            displayName = "TinyASR · English, Spanish, Italian & Portuguese",
            languageLabel = "en · es · it · pt (INT4 .tzf)",
            languageCodes = listOf("en", "es", "it", "pt"),
            downloadUrl = "$REPO_BASE_URL/en-es-it-pt.tzf.gz",
            approxSizeLabel = "~50 MB",
            estimatedCompressedBytes = 52_000_000L,
            voskFallbackIds = listOf(
                VoskCatalog.MODEL_ID_EN_US,
                VoskCatalog.MODEL_ID_EN_IN,
                VoskCatalog.MODEL_ID_ES,
                VoskCatalog.MODEL_ID_IT,
                VoskCatalog.MODEL_ID_PT,
            ),
        ),
        TinyAsrModelSpec(
            id = MODEL_ID_FR_DE,
            displayName = "TinyASR · French & German",
            languageLabel = "fr · de (INT4 .tzf)",
            languageCodes = listOf("fr", "de"),
            downloadUrl = "$REPO_BASE_URL/fr-de.tzf.gz",
            approxSizeLabel = "~45 MB",
            estimatedCompressedBytes = 47_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_FR, VoskCatalog.MODEL_ID_DE, VoskCatalog.MODEL_ID_EN_US),
        ),
        TinyAsrModelSpec(
            id = "ta-te-kn-ml",
            displayName = "TinyASR · Tamil, Telugu, Kannada & Malayalam",
            languageLabel = "ta · te · kn · ml (INT4 .tzf)",
            languageCodes = listOf("ta", "te", "kn", "ml"),
            downloadUrl = "$REPO_BASE_URL/ta-te-kn-ml.tzf.gz",
            approxSizeLabel = "~44 MB",
            estimatedCompressedBytes = 46_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_EN_IN, VoskCatalog.MODEL_ID_HI),
        ),
        TinyAsrModelSpec(
            id = "gu-bn-pa-si-or-as",
            displayName = "TinyASR · Gujarati, Bengali & Punjabi",
            languageLabel = "gu · bn · pa · si · or · as (INT4 .tzf)",
            languageCodes = listOf("gu", "bn", "pa", "si", "or", "as"),
            downloadUrl = "$REPO_BASE_URL/gu-bn-pa-si-or-as.tzf.gz",
            approxSizeLabel = "~45 MB",
            estimatedCompressedBytes = 47_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_HI, VoskCatalog.MODEL_ID_EN_IN),
        ),
        TinyAsrModelSpec(
            id = "ar",
            displayName = "TinyASR · Arabic",
            languageLabel = "ar (INT4 .tzf)",
            languageCodes = listOf("ar"),
            downloadUrl = "$REPO_BASE_URL/ar.tzf.gz",
            approxSizeLabel = "~36 MB",
            estimatedCompressedBytes = 38_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_AR, VoskCatalog.MODEL_ID_EN_US),
        ),
        TinyAsrModelSpec(
            id = "zh",
            displayName = "TinyASR · Chinese",
            languageLabel = "zh (INT4 .tzf)",
            languageCodes = listOf("zh"),
            downloadUrl = "$REPO_BASE_URL/zh.tzf.gz",
            approxSizeLabel = "~42 MB",
            estimatedCompressedBytes = 44_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_CN, VoskCatalog.MODEL_ID_EN_US),
        ),
        TinyAsrModelSpec(
            id = "ja",
            displayName = "TinyASR · Japanese",
            languageLabel = "ja (INT4 .tzf)",
            languageCodes = listOf("ja"),
            downloadUrl = "$REPO_BASE_URL/ja.tzf.gz",
            approxSizeLabel = "~38 MB",
            estimatedCompressedBytes = 40_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_JA, VoskCatalog.MODEL_ID_EN_US),
        ),
        TinyAsrModelSpec(
            id = "ko",
            displayName = "TinyASR · Korean",
            languageLabel = "ko (INT4 .tzf)",
            languageCodes = listOf("ko"),
            downloadUrl = "$REPO_BASE_URL/ko.tzf.gz",
            approxSizeLabel = "~36 MB",
            estimatedCompressedBytes = 38_000_000L,
            voskFallbackIds = listOf(VoskCatalog.MODEL_ID_KO, VoskCatalog.MODEL_ID_EN_US),
        ),
    )

    @Volatile
    private var dynamicPacks: List<TinyAsrModelSpec> = emptyList()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    fun allPacks(): List<TinyAsrModelSpec> =
        if (dynamicPacks.isNotEmpty()) dynamicPacks else BUILTIN_PACKS

    fun findSpec(modelId: String?): TinyAsrModelSpec? {
        if (modelId.isNullOrBlank()) return null
        if (modelId == MODEL_ID_SILERO_VAD) return SILERO_VAD_SPEC
        return allPacks().firstOrNull { it.id == modelId }
            ?: BUILTIN_PACKS.firstOrNull { it.id == modelId }
    }

    fun rootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_models/tinyasr")

    fun sileroVadFile(context: Context): File =
        File(rootDir(context), "silero_vad.onnx")

    fun modelFile(context: Context, spec: TinyAsrModelSpec): File =
        if (spec.isVadHelper) sileroVadFile(context) else File(rootDir(context), "${spec.id}.tzf")

    fun partialGzFile(context: Context, spec: TinyAsrModelSpec): File =
        File(rootDir(context), ".download-${spec.id}.gz.part")

    fun partialBytes(context: Context, modelId: String): Long {
        val spec = findSpec(modelId) ?: return 0L
        val f = partialGzFile(context, spec)
        return if (f.isFile) f.length().coerceAtLeast(0L) else 0L
    }

    fun isSileroVadInstalled(context: Context): Boolean {
        val f = sileroVadFile(context)
        return f.isFile && f.length() > 80_000L
    }

    fun isModelInstalled(context: Context, modelId: String): Boolean {
        val spec = findSpec(modelId) ?: return false
        val f = modelFile(context, spec)
        val minBytes = if (spec.isVadHelper) 80_000L else 100_000L
        return f.isFile && f.length() >= minBytes
    }

    fun installedModelIds(context: Context): Set<String> =
        allPacks()
            .filter { isModelInstalled(context, it.id) }
            .mapTo(linkedSetOf()) { it.id }

    fun matchingInstalledVoskId(context: Context, tinyAsrModelId: String?): String? {
        val installedVosk = VoskCatalog.installedModelIds(context)
        if (installedVosk.isEmpty()) return null
        val spec = findSpec(tinyAsrModelId)
        if (spec != null) {
            spec.voskFallbackIds.firstOrNull { installedVosk.contains(it) }?.let { return it }
        }
        return OfflineModeStore.current(context).activeVoskModelId?.takeIf { installedVosk.contains(it) }
            ?: installedVosk.firstOrNull()
    }

    fun deleteModel(context: Context, modelId: String): Boolean {
        val spec = findSpec(modelId) ?: return false
        runCatching { partialGzFile(context, spec).delete() }
        val target = modelFile(context, spec)
        val ok = if (target.exists()) target.delete() else true
        if (!spec.isVadHelper && OfflineModeStore.current(context).activeTinyAsrModelId == modelId) {
            OfflineModeStore.selectTinyAsrModel(context, installedModelIds(context).firstOrNull())
        }
        return ok
    }

    /** Refreshes the official v10 model list from `TelegramMessenger/TinyASR/models.json`. */
    fun refreshRemoteCatalog(): Result<List<TinyAsrModelSpec>> = runCatching {
        val req = Request.Builder()
            .url(MODELS_JSON_URL)
            .header("User-Agent", "Stardive-Android-TinyASR")
            .build()
        val raw = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("TinyASR catalog HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val arr = JSONArray(raw)
        val builtinMap = BUILTIN_PACKS.associateBy { it.id }
        val parsed = mutableListOf<TinyAsrModelSpec>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val archiveName = obj.optString("archive_name").ifBlank { obj.optString("file") }.trim()
            if (!archiveName.endsWith(".tzf.gz")) continue
            val id = archiveName.removeSuffix(".tzf.gz")
            val builtin = builtinMap[id]
            val langsArr = obj.optJSONArray("languages")
            val langs = buildList {
                if (langsArr != null) {
                    for (j in 0 until langsArr.length()) {
                        langsArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }
            val sizeBytes = obj.optLong("size", obj.optLong("compressed_size", 42_000_000L))
                .coerceAtLeast(1_000_000L)
            val approxMb = (sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
            parsed += TinyAsrModelSpec(
                id = id,
                displayName = builtin?.displayName
                    ?: "TinyASR · ${langs.joinToString(", ").ifBlank { id }}",
                languageLabel = builtin?.languageLabel
                    ?: "${langs.joinToString(" · ").ifBlank { id }} (INT4 .tzf)",
                languageCodes = langs.ifEmpty { builtin?.languageCodes ?: listOf(id) },
                downloadUrl = "$REPO_BASE_URL/$archiveName",
                approxSizeLabel = builtin?.approxSizeLabel ?: "~$approxMb MB",
                estimatedCompressedBytes = sizeBytes,
                voskFallbackIds = builtin?.voskFallbackIds ?: emptyList(),
            )
        }
        if (parsed.isNotEmpty()) {
            val ordered = (parsed.filter { it.id in builtinMap } + parsed.filter { it.id !in builtinMap })
                .distinctBy { it.id }
            dynamicPacks = ordered
            ordered
        } else {
            allPacks()
        }
    }
}
