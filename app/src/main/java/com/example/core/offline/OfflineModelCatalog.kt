package com.example.core.offline

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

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
    SMOLLM2,
    GEMMA2,
    PHI3,
}

data class HfFileMetadata(
    val repoId: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val fetchedAtMs: Long = System.currentTimeMillis(),
    val missing: Boolean = false,
) {
    val key: String get() = "$repoId/$fileName"
    val hasValidSha256: Boolean get() = !missing && sha256.length == 64
}

data class OfflineModelSpec(
    val id: String,
    val repoId: String,
    val displayName: String,
    val shortName: String,
    val fileName: String,
    val downloadUrl: String,
    val exactSizeBytes: Long,
    val approxSizeLabel: String,
    val sha256Checksum: String,
    val license: String,
    val minRamGb: Double,
    val ramTierLabel: String,
    val expectedAbility: String,
    val disclaimer: String = OfflineModelCatalog.UNIVERSAL_DISCLAIMER,
    val family: OfflineModelFamily,
    val recommendedContextSize: Int,
) {
    val isChecksumAvailable: Boolean
        get() = sha256Checksum.length == 64

    val metadataKey: String
        get() = "$repoId/$fileName"

    fun withLiveMetadata(override: HfFileMetadata?): OfflineModelSpec {
        if (override == null || override.missing) return this
        val actualFile = override.fileName.ifBlank { fileName }
        val actualUrl = if (actualFile != fileName) {
            "https://huggingface.co/$repoId/resolve/main/$actualFile"
        } else {
            downloadUrl
        }
        val size = if (override.sizeBytes > 0L) override.sizeBytes else exactSizeBytes
        val sha = if (override.hasValidSha256) override.sha256 else sha256Checksum
        val approx = if (size > 0L) formatApproxSize(size) else approxSizeLabel
        return copy(
            fileName = actualFile,
            downloadUrl = actualUrl,
            exactSizeBytes = size,
            approxSizeLabel = approx,
            sha256Checksum = sha,
        )
    }

    private fun formatApproxSize(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "~%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "~%.0f MB", mb)
        }
    }
}

data class VisionFileSpec(
    val fileName: String,
    val downloadUrl: String,
    val fallbackSizeBytes: Long,
    val fallbackSha256: String = "",
) {
    fun metadataKey(repoId: String): String = "$repoId/$fileName"
}

data class OfflineVisionModelSpec(
    val id: String,
    val repoId: String,
    val displayName: String,
    val minRamGb: Double,
    val license: String,
    val files: List<VisionFileSpec>,
    val description: String,
) {
    fun totalSizeBytes(metadataOverrides: Map<String, HfFileMetadata>): Long =
        files.sumOf { f ->
            val live = metadataOverrides[f.metadataKey(repoId)]?.sizeBytes ?: 0L
            if (live > 0L) live else f.fallbackSizeBytes
        }

    fun approxSizeLabel(metadataOverrides: Map<String, HfFileMetadata>): String {
        val total = totalSizeBytes(metadataOverrides)
        val mb = total.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.US, "~%.0f MB", mb)
    }
}

data class OfflineOcrLangSpec(
    val code: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val fallbackSizeBytes: Long,
    val approxSizeLabel: String,
)

/**
 * Approved-only Hugging Face catalog client that fetches exact file size and SHA-256 (`lfs.oid`)
 * from `https://huggingface.co/api/models/{repo}/tree/main`. Never supports open search,
 * and cleanly skips missing files or 404 repos without failing the remaining approved catalog.
 */
object HuggingFaceCatalogClient {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /** Pure parser for the Hugging Face `/api/models/{repo}/tree/main` JSON array. */
    fun parseTreeJson(repoId: String, jsonText: String, targetFiles: Set<String>): Map<String, HfFileMetadata> {
        val out = linkedMapOf<String, HfFileMetadata>()
        val arr = JSONArray(jsonText)
        val now = System.currentTimeMillis()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val path = obj.optString("path", "").trim()
            if (path.isEmpty() || (targetFiles.isNotEmpty() && path !in targetFiles)) continue
            val lfs = obj.optJSONObject("lfs")
            val size = when {
                lfs != null && lfs.optLong("size", 0L) > 0L -> lfs.optLong("size", 0L)
                obj.optLong("size", 0L) > 0L -> obj.optLong("size", 0L)
                else -> 0L
            }
            val sha = lfs?.optString("oid", "").orEmpty().trim().lowercase(Locale.ROOT)
                .takeIf { it.length == 64 }
                .orEmpty()
            val entry = HfFileMetadata(
                repoId = repoId,
                fileName = path,
                sizeBytes = size,
                sha256 = sha,
                fetchedAtMs = now,
                missing = false,
            )
            out[entry.key] = entry
        }
        return out
    }

    suspend fun fetchApprovedMetadata(): Result<Map<String, HfFileMetadata>> = withContext(Dispatchers.IO) {
        val merged = linkedMapOf<String, HfFileMetadata>()
        val reposAndFiles = buildMap<String, MutableSet<String>> {
            OfflineModelCatalog.SUPPORTED_MODELS.forEach { spec ->
                getOrPut(spec.repoId) { linkedSetOf() }.add(spec.fileName)
            }
            val vision = OfflineModelCatalog.VISION_MODEL_SPEC
            vision.files.forEach { file ->
                getOrPut(vision.repoId) { linkedSetOf() }.add(file.fileName)
            }
        }
        var succeededRepos = 0
        var lastError: Throwable? = null
        val now = System.currentTimeMillis()
        for ((repoId, files) in reposAndFiles) {
            if (repoId !in OfflineModelCatalog.APPROVED_REPOS) continue
            val url = "https://huggingface.co/api/models/$repoId/tree/main"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Stardive-Android-Offline")
                .build()
            try {
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 404) {
                        // Mark expected files as missing so caller skips unavailable files cleanly.
                        files.forEach { expectedFile ->
                            val miss = HfFileMetadata(
                                repoId = repoId,
                                fileName = expectedFile,
                                sizeBytes = 0L,
                                sha256 = "",
                                fetchedAtMs = now,
                                missing = true,
                            )
                            merged[miss.key] = miss
                        }
                        succeededRepos++
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        lastError = IllegalStateException("HTTP ${resp.code} for $repoId")
                        return@use
                    }
                    val body = resp.body?.string().orEmpty()
                    if (body.isNotBlank()) {
                        val parsed = parseTreeJson(repoId, body, files)
                        merged.putAll(parsed)
                        files.forEach { expectedFile ->
                            val key = "$repoId/$expectedFile"
                            if (key !in parsed) {
                                merged[key] = HfFileMetadata(
                                    repoId = repoId,
                                    fileName = expectedFile,
                                    sizeBytes = 0L,
                                    sha256 = "",
                                    fetchedAtMs = now,
                                    missing = true,
                                )
                            }
                        }
                        succeededRepos++
                    }
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        if (succeededRepos == 0 && merged.isEmpty()) {
            Result.failure(lastError ?: IllegalStateException("Couldn't reach Hugging Face catalog."))
        } else {
            Result.success(merged)
        }
    }

    fun encodeCache(map: Map<String, HfFileMetadata>): String {
        val arr = JSONArray()
        map.values.forEach { entry ->
            arr.put(
                JSONObject()
                    .put("repo", entry.repoId)
                    .put("file", entry.fileName)
                    .put("size", entry.sizeBytes)
                    .put("sha", entry.sha256)
                    .put("ts", entry.fetchedAtMs)
                    .put("missing", entry.missing),
            )
        }
        return arr.toString()
    }

    fun decodeCache(raw: String?): Map<String, HfFileMetadata> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, HfFileMetadata>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val repo = o.optString("repo", "").trim()
                val file = o.optString("file", "").trim()
                if (repo.isEmpty() || file.isEmpty() || repo !in OfflineModelCatalog.APPROVED_REPOS) continue
                val entry = HfFileMetadata(
                    repoId = repo,
                    fileName = file,
                    sizeBytes = o.optLong("size", 0L),
                    sha256 = o.optString("sha", "").trim(),
                    fetchedAtMs = o.optLong("ts", 0L),
                    missing = o.optBoolean("missing", false),
                )
                map[entry.key] = entry
            }
            map
        }.getOrDefault(emptyMap())
    }
}

/**
 * Approved-list catalog and hardware compatibility engine for local `llama.cpp` GGUF brain models,
 * SmolVLM-500M screen vision (6 GB+ RAM only), and Tesseract offline OCR (`eng` + `hin`).
 */
object OfflineModelCatalog {

    const val UNIVERSAL_DISCLAIMER = "Can make mistakes; no live information."
    const val SAFETY_STORAGE_BUFFER_BYTES = 1L * 1024L * 1024L * 1024L // 1 GB headroom
    const val RAM_OVERHEAD_MULTIPLIER = 1.3
    const val VISION_MIN_RAM_GB = 6.0

    const val MODEL_ID_SMOLLM2_360M = "smollm2_360m"
    const val MODEL_ID_QWEN_05B = "qwen2_5_0_5b"
    const val MODEL_ID_LLAMA_1B = "llama_3_2_1b"
    const val MODEL_ID_QWEN_15B = "qwen2_5_1_5b"
    const val MODEL_ID_GEMMA2_2B = "gemma_2_2b_it"
    const val MODEL_ID_QWEN_3B = "qwen2_5_3b"
    const val MODEL_ID_LLAMA_3B = "llama_3_2_3b"
    const val MODEL_ID_PHI35_MINI = "phi_3_5_mini"

    const val VISION_MODEL_ID_SMOLVLM_500M = "smolvlm_500m_q8"
    const val OCR_BUNDLE_ID = "eng_hin"

    private const val HF_BARTOWSKI_BASE = "https://huggingface.co/bartowski"
    private const val HF_GGML_ORG_BASE = "https://huggingface.co/ggml-org"
    private const val TESSDATA_FAST_BASE = "https://github.com/tesseract-ocr/tessdata_fast/raw/main"

    val APPROVED_REPOS: Set<String> = setOf(
        "bartowski/SmolLM2-360M-Instruct-GGUF",
        "bartowski/Qwen2.5-0.5B-Instruct-GGUF",
        "bartowski/Llama-3.2-1B-Instruct-GGUF",
        "bartowski/Qwen2.5-1.5B-Instruct-GGUF",
        "bartowski/gemma-2-2b-it-GGUF",
        "bartowski/Qwen2.5-3B-Instruct-GGUF",
        "bartowski/Llama-3.2-3B-Instruct-GGUF",
        "bartowski/Phi-3.5-mini-instruct-GGUF",
        "ggml-org/SmolVLM-500M-Instruct-GGUF",
    )

    val SUPPORTED_MODELS: List<OfflineModelSpec> = listOf(
        OfflineModelSpec(
            id = MODEL_ID_SMOLLM2_360M,
            repoId = "bartowski/SmolLM2-360M-Instruct-GGUF",
            displayName = "SmolLM2 360M Instruct",
            shortName = "SmolLM2 360M",
            fileName = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 270_898_560L,
            approxSizeLabel = "~258 MB",
            sha256Checksum = "",
            license = "Apache 2.0",
            minRamGb = 0.5,
            ramTierLabel = "0.4+ GB free RAM",
            expectedAbility = "Ultra-lightweight quick English replies",
            family = OfflineModelFamily.SMOLLM2,
            recommendedContextSize = 1024,
        ),
        OfflineModelSpec(
            id = MODEL_ID_QWEN_05B,
            repoId = "bartowski/Qwen2.5-0.5B-Instruct-GGUF",
            displayName = "Qwen2.5 0.5B Instruct",
            shortName = "Qwen2.5 0.5B",
            fileName = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 397_808_192L,
            approxSizeLabel = "~400 MB",
            sha256Checksum = "6eb923e7d26e9cea28811e1a8e852009b21242fb157b26149d3b188f3a8c8653",
            license = "Apache 2.0",
            minRamGb = 0.6,
            ramTierLabel = "0.5+ GB free RAM",
            expectedAbility = "Short English replies; weak Hindi",
            family = OfflineModelFamily.QWEN25,
            recommendedContextSize = 1024,
        ),
        OfflineModelSpec(
            id = MODEL_ID_LLAMA_1B,
            repoId = "bartowski/Llama-3.2-1B-Instruct-GGUF",
            displayName = "Llama 3.2 1B Instruct",
            shortName = "Llama 3.2 1B",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 807_694_464L,
            approxSizeLabel = "~808 MB",
            sha256Checksum = "6f85a640a97cf2bf5b8e764087b1e83da0fdb51d7c9fab7d0fece9385611df83",
            license = "Llama 3.2 Community",
            minRamGb = 1.1,
            ramTierLabel = "1.0+ GB free RAM",
            expectedAbility = "Chat, short summaries, basic Hindi",
            family = OfflineModelFamily.LLAMA32,
            recommendedContextSize = 1536,
        ),
        OfflineModelSpec(
            id = MODEL_ID_QWEN_15B,
            repoId = "bartowski/Qwen2.5-1.5B-Instruct-GGUF",
            displayName = "Qwen2.5 1.5B Instruct",
            shortName = "Qwen2.5 1.5B",
            fileName = "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 986_049_824L,
            approxSizeLabel = "~986 MB",
            sha256Checksum = "",
            license = "Apache 2.0",
            minRamGb = 1.3,
            ramTierLabel = "1.3+ GB free RAM",
            expectedAbility = "Stronger JSON actions, English & basic Hindi",
            family = OfflineModelFamily.QWEN25,
            recommendedContextSize = 1536,
        ),
        OfflineModelSpec(
            id = MODEL_ID_GEMMA2_2B,
            repoId = "bartowski/gemma-2-2b-it-GGUF",
            displayName = "Gemma 2 2B IT",
            shortName = "Gemma 2 2B",
            fileName = "gemma-2-2b-it-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/gemma-2-2b-it-GGUF/resolve/main/gemma-2-2b-it-Q4_K_M.gguf",
            exactSizeBytes = 1_708_582_400L,
            approxSizeLabel = "~1.59 GB",
            sha256Checksum = "",
            license = "Gemma Terms",
            minRamGb = 2.2,
            ramTierLabel = "2.1+ GB free RAM",
            expectedAbility = "Clear structured reasoning & screen summaries",
            family = OfflineModelFamily.GEMMA2,
            recommendedContextSize = 1536,
        ),
        OfflineModelSpec(
            id = MODEL_ID_QWEN_3B,
            repoId = "bartowski/Qwen2.5-3B-Instruct-GGUF",
            displayName = "Qwen2.5 3B Instruct",
            shortName = "Qwen2.5 3B",
            fileName = "Qwen2.5-3B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/Qwen2.5-3B-Instruct-GGUF/resolve/main/Qwen2.5-3B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 1_929_903_360L,
            approxSizeLabel = "~1.80 GB",
            sha256Checksum = "",
            license = "Apache 2.0",
            minRamGb = 2.5,
            ramTierLabel = "2.4+ GB free RAM",
            expectedAbility = "Reliable JSON actions, English & Hindi drafts",
            family = OfflineModelFamily.QWEN25,
            recommendedContextSize = 2048,
        ),
        OfflineModelSpec(
            id = MODEL_ID_LLAMA_3B,
            repoId = "bartowski/Llama-3.2-3B-Instruct-GGUF",
            displayName = "Llama 3.2 3B Instruct",
            shortName = "Llama 3.2 3B",
            fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            exactSizeBytes = 2_019_377_696L,
            approxSizeLabel = "~2 GB",
            sha256Checksum = "6c1a2b41161032677be168d354123594c0e6e67d2b9227c84f296ad037c728ff",
            license = "Llama 3.2 Community",
            minRamGb = 2.6,
            ramTierLabel = "2.5+ GB free RAM",
            expectedAbility = "Better drafts & short multi-step tasks",
            family = OfflineModelFamily.LLAMA32,
            recommendedContextSize = 2048,
        ),
        OfflineModelSpec(
            id = MODEL_ID_PHI35_MINI,
            repoId = "bartowski/Phi-3.5-mini-instruct-GGUF",
            displayName = "Phi-3.5 Mini Instruct",
            shortName = "Phi-3.5 Mini",
            fileName = "Phi-3.5-mini-instruct-Q4_K_M.gguf",
            downloadUrl = "$HF_BARTOWSKI_BASE/Phi-3.5-mini-instruct-GGUF/resolve/main/Phi-3.5-mini-instruct-Q4_K_M.gguf",
            exactSizeBytes = 2_393_232_640L,
            approxSizeLabel = "~2.23 GB",
            sha256Checksum = "",
            license = "MIT",
            minRamGb = 3.1,
            ramTierLabel = "3.0+ GB free RAM",
            expectedAbility = "Strong step-by-step planning & reasoning",
            family = OfflineModelFamily.PHI3,
            recommendedContextSize = 2048,
        ),
    )

    val VISION_MODEL_SPEC = OfflineVisionModelSpec(
        id = VISION_MODEL_ID_SMOLVLM_500M,
        repoId = "ggml-org/SmolVLM-500M-Instruct-GGUF",
        displayName = "SmolVLM 500M Vision",
        minRamGb = VISION_MIN_RAM_GB,
        license = "Apache 2.0",
        files = listOf(
            VisionFileSpec(
                fileName = "SmolVLM-500M-Instruct-Q8_0.gguf",
                downloadUrl = "$HF_GGML_ORG_BASE/SmolVLM-500M-Instruct-GGUF/resolve/main/SmolVLM-500M-Instruct-Q8_0.gguf",
                fallbackSizeBytes = 436_809_344L,
            ),
            VisionFileSpec(
                fileName = "mmproj-SmolVLM-500M-Instruct-Q8_0.gguf",
                downloadUrl = "$HF_GGML_ORG_BASE/SmolVLM-500M-Instruct-GGUF/resolve/main/mmproj-SmolVLM-500M-Instruct-Q8_0.gguf",
                fallbackSizeBytes = 109_000_000L,
            ),
        ),
        description = "Fallback screen understanding on Android 11+ when accessibility labels and OCR are unclear. Requires 6 GB+ RAM.",
    )

    val OCR_LANGUAGE_SPECS: List<OfflineOcrLangSpec> = listOf(
        OfflineOcrLangSpec(
            code = "eng",
            displayName = "English OCR",
            fileName = "eng.traineddata",
            downloadUrl = "$TESSDATA_FAST_BASE/eng.traineddata",
            fallbackSizeBytes = 4_113_088L,
            approxSizeLabel = "~4 MB",
        ),
        OfflineOcrLangSpec(
            code = "hin",
            displayName = "Hindi OCR",
            fileName = "hin.traineddata",
            downloadUrl = "$TESSDATA_FAST_BASE/hin.traineddata",
            fallbackSizeBytes = 941_826L,
            approxSizeLabel = "~1 MB",
        ),
    )

    fun findSpec(modelId: String?, metadataOverrides: Map<String, HfFileMetadata> = emptyMap()): OfflineModelSpec? {
        if (modelId.isNullOrBlank()) return null
        val base = SUPPORTED_MODELS.firstOrNull { it.id == modelId } ?: return null
        return base.withLiveMetadata(metadataOverrides[base.metadataKey])
    }

    fun recommendModelId(totalRamGb: Double): String = when {
        totalRamGb < 5.5 -> MODEL_ID_QWEN_05B
        totalRamGb <= 7.5 -> MODEL_ID_LLAMA_1B
        else -> MODEL_ID_LLAMA_3B
    }

    fun isVisionCompatible(specs: DeviceHardwareSpecs): Boolean =
        specs.isArm64 && specs.totalRamGb >= VISION_MIN_RAM_GB

    /**
     * Filters to every approved Q4_K_M model that fits the device's `arm64-v8a` ABI,
     * free RAM (>= ~1.3x file size), and free storage (>= size + 1 GB headroom),
     * skipping any files confirmed missing by the Hugging Face API, and re-ranking
     * installed/benchmarked models fastest-first without any fixed model count cap.
     */
    fun compatibleBrainModels(
        specs: DeviceHardwareSpecs,
        installedIds: Set<String> = emptySet(),
        benchmarksTokPerSec: Map<String, Float> = emptyMap(),
        metadataOverrides: Map<String, HfFileMetadata> = emptyMap(),
    ): List<OfflineModelSpec> {
        if (!specs.isArm64) return emptyList()

        val fitting = SUPPORTED_MODELS.mapNotNull { base ->
            val meta = metadataOverrides[base.metadataKey]
            if (meta?.missing == true && base.id !in installedIds) {
                return@mapNotNull null
            }
            val model = base.withLiveMetadata(meta)
            val installed = model.id in installedIds
            val requiredFreeRam = (model.exactSizeBytes.toDouble() * RAM_OVERHEAD_MULTIPLIER).toLong()
            val fitsRam = specs.availableRamBytes >= requiredFreeRam
            val fitsStorage = installed || hasEnoughSpaceFor(specs.freeStorageBytes, model.exactSizeBytes)
            if (fitsRam && fitsStorage) model else null
        }
        if (fitting.isEmpty()) return emptyList()

        val hwRecommended = recommendModelId(specs.totalRamGb)
        return fitting.sortedWith(
            compareByDescending<OfflineModelSpec> { it.id in installedIds }
                .thenByDescending { benchmarksTokPerSec[it.id] ?: -1f }
                .thenByDescending { it.id == hwRecommended }
                .thenByDescending { it.exactSizeBytes },
        )
    }

    /** Picks the single "Recommended" badge ID among the visible compatible models. */
    fun recommendedVisibleModelId(
        visibleModels: List<OfflineModelSpec>,
        totalRamGb: Double,
        benchmarksTokPerSec: Map<String, Float> = emptyMap(),
    ): String? {
        if (visibleModels.isEmpty()) return null
        val hwRec = recommendModelId(totalRamGb)
        val benchmarked = visibleModels
            .filter { (benchmarksTokPerSec[it.id] ?: 0f) > 0f }
            .maxByOrNull { benchmarksTokPerSec[it.id] ?: 0f }
        return benchmarked?.id
            ?: visibleModels.firstOrNull { it.id == hwRec }?.id
            ?: visibleModels.first().id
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

    // --- GGUF Brain Storage ---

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

    // --- SmolVLM Vision Storage ---

    fun visionRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_models/vision")

    fun visionFile(context: Context, fileSpec: VisionFileSpec): File =
        File(visionRootDir(context), fileSpec.fileName)

    fun visionPartialFile(context: Context, fileSpec: VisionFileSpec): File =
        File(visionRootDir(context), "${fileSpec.fileName}.part")

    fun isVisionInstalled(context: Context): Boolean =
        VISION_MODEL_SPEC.files.all { spec ->
            val f = visionFile(context, spec)
            f.isFile && f.length() > 0L && hasGgufMagic(f)
        }

    fun visionPartialBytes(context: Context): Long =
        VISION_MODEL_SPEC.files.sumOf { spec ->
            val part = visionPartialFile(context, spec)
            if (part.isFile) part.length().coerceAtLeast(0L) else 0L
        }

    fun deleteVisionModel(context: Context) {
        runCatching { visionRootDir(context).deleteRecursively() }
    }

    // --- Tesseract Offline OCR (`eng` + `hin`) Storage ---

    fun ocrRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_ocr")

    fun ocrTessdataDir(context: Context): File =
        File(ocrRootDir(context), "tessdata")

    fun ocrFile(context: Context, lang: OfflineOcrLangSpec): File =
        File(ocrTessdataDir(context), lang.fileName)

    fun ocrPartialFile(context: Context, lang: OfflineOcrLangSpec): File =
        File(ocrTessdataDir(context), "${lang.fileName}.part")

    fun isOcrInstalled(context: Context): Boolean =
        OCR_LANGUAGE_SPECS.all { lang ->
            val f = ocrFile(context, lang)
            f.isFile && f.length() > 100_000L
        }

    fun installedOcrLangCodes(context: Context): List<String> =
        OCR_LANGUAGE_SPECS.filter { lang ->
            val f = ocrFile(context, lang)
            f.isFile && f.length() > 100_000L
        }.map { it.code }

    fun deleteOcrData(context: Context) {
        runCatching { ocrRootDir(context).deleteRecursively() }
    }

    /** Deletes any leftover temporary screenshot files inside app cache / offline temp folder. */
    fun clearTempScreenshotsAndCache(context: Context): Long {
        var reclaimed = 0L
        val tempDir = File(context.applicationContext.cacheDir, "offline_scan_tmp")
        if (tempDir.exists()) {
            tempDir.walkBottomUp().forEach { f ->
                if (f.isFile) reclaimed += f.length()
                runCatching { f.delete() }
            }
        }
        return reclaimed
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
