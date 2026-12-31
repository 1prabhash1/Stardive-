package com.example.core.offline

import android.content.Context
import com.example.core.NativeMemoryCoordinator
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import dev.ffmpegkit.llama.LlamaModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class OfflineLlmResponse(
    val text: String,
    val tokensGenerated: Int,
    val tokensPerSecond: Float,
)

/**
 * Local on-device `llama.cpp` GGUF engine running strictly offline via `dev.ffmpegkit.llama`.
 * Supports `arm64-v8a` devices, automatic post-download tok/s benchmarking, adaptive context
 * sizing, coordinated native RAM management, and progressive word-by-word display streaming.
 */
class OfflineLlmEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var loadedModelId: String? = null

    @Volatile
    private var loadedContextSize: Int = 0

    @Volatile
    private var loadedModel: LlamaModel? = null

    init {
        NativeMemoryCoordinator.registerLlmReleaser {
            if (mutex.tryLock()) {
                try {
                    loadedModel?.let { runCatching { Llama.releaseModel(it) } }
                    loadedModel = null
                    loadedModelId = null
                    loadedContextSize = 0
                } finally {
                    mutex.unlock()
                }
            }
        }
    }

    suspend fun generate(
        modelSpec: OfflineModelSpec,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 128,
        compactContext: Boolean = false,
    ): OfflineLlmResponse = withContext(Dispatchers.IO) {
        mutex.withLock {
            val specs = OfflineModelCatalog.readDeviceSpecs(appContext)
            if (!specs.isArm64) {
                throw IllegalStateException("Local llama.cpp engine requires arm64-v8a (device ABI: ${specs.primaryAbi}).")
            }
            val modelFile = OfflineModelCatalog.modelFile(appContext, modelSpec)
            if (!modelFile.isFile || !OfflineModelCatalog.hasGgufMagic(modelFile)) {
                throw IllegalStateException("${modelSpec.shortName} is not downloaded or is corrupted.")
            }

            NativeMemoryCoordinator.prepareForLlmLoad(appContext)
            val ramGb = specs.totalRamGb
            val maxCtxCeiling = when {
                ramGb >= 7.0 -> 4096
                ramGb >= 5.0 -> 3072
                else -> 2048
            }
            val targetCtx = if (compactContext) {
                minOf(modelSpec.recommendedContextSize, 1024)
            } else {
                maxOf(modelSpec.recommendedContextSize, 2048).coerceIn(1024, maxCtxCeiling)
            }
            val model = ensureLoaded(modelSpec, modelFile.absolutePath, targetCtx)
            val formattedPrompt = formatPrompt(modelSpec.family, userPrompt)
            val result = try {
                Llama.complete(
                    model = model,
                    prompt = formattedPrompt,
                    systemPrompt = systemPrompt,
                    maxTokens = maxTokens.coerceIn(24, 384),
                )
            } catch (oom: OutOfMemoryError) {
                releaseLocked()
                throw IllegalStateException("Not enough free RAM to run ${modelSpec.shortName}. Close background apps or pick a smaller model.", oom)
            }
            OfflineLlmResponse(
                text = cleanModelOutput(result.text),
                tokensGenerated = result.tokensGenerated,
                tokensPerSecond = result.tokensPerSecond,
            )
        }
    }

    /**
     * Generates a concise offline reply and streams it progressively via [onPartialText] so the
     * UI begins displaying text smoothly instead of dumping one large block silently.
     *
     * Note: `dev.ffmpegkit-maintained:llama-android:0.1.1` exposes only blocking `nativeComplete`
     * without a per-token JNI callback, so real speedup comes from compact prompts, tuned CPU
     * threads, smaller KV context, skipping unnecessary OCR scans, and keeping the model warm.
     */
    suspend fun generateProgressive(
        modelSpec: OfflineModelSpec,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 128,
        compactContext: Boolean = false,
        onPartialText: (String) -> Unit,
    ): OfflineLlmResponse {
        val response = generate(
            modelSpec = modelSpec,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            maxTokens = maxTokens,
            compactContext = compactContext,
        )
        val cleaned = response.text.trim()
        if (cleaned.isNotEmpty() && !cleaned.startsWith("{")) {
            streamWords(cleaned, onPartialText)
        }
        return response
    }

    /**
     * Runs a short deterministic local benchmark and persists measured tokens/sec to re-rank models.
     * Returns null when unsupported (e.g., non-arm64 ABI or model unavailable).
     */
    suspend fun benchmark(modelSpec: OfflineModelSpec): Float? = withContext(Dispatchers.IO) {
        runCatching {
            val specs = OfflineModelCatalog.readDeviceSpecs(appContext)
            if (!specs.isArm64) return@runCatching null
            val modelFile = OfflineModelCatalog.modelFile(appContext, modelSpec)
            if (!modelFile.isFile || !OfflineModelCatalog.hasGgufMagic(modelFile)) return@runCatching null
            mutex.withLock {
                NativeMemoryCoordinator.prepareForLlmLoad(appContext)
                val model = ensureLoaded(
                    spec = modelSpec,
                    modelPath = modelFile.absolutePath,
                    contextSize = minOf(modelSpec.recommendedContextSize, 768),
                )
                val startNs = System.nanoTime()
                val res = Llama.complete(
                    model = model,
                    prompt = "Reply in one short sentence: Offline benchmark check.",
                    systemPrompt = "Concise on-device assistant.",
                    maxTokens = 20,
                )
                val elapsedSec = ((System.nanoTime() - startNs).coerceAtLeast(1L)).toDouble() / 1_000_000_000.0
                val tokPerSec = if (res.tokensPerSecond > 0f) {
                    res.tokensPerSecond
                } else {
                    (res.tokensGenerated.coerceAtLeast(1) / elapsedSec).toFloat()
                }
                if (tokPerSec > 0f) {
                    OfflineModeStore.recordModelBenchmark(appContext, modelSpec.id, tokPerSec)
                    tokPerSec
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    /**
     * SmolVLM vision capability hook for Android 11+ screenshots when Accessibility + OCR are unclear.
     * Currently `dev.ffmpegkit-maintained:llama-android:0.1.1` exposes text-only `Llama.complete` without
     * multimodal `mmproj` image embedding bindings, so this honestly returns null so the scanner falls
     * back cleanly to Accessibility + Tesseract OCR without fabricating descriptions.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun describeScreenshotWithVision(jpegBytes: ByteArray): String? = withContext(Dispatchers.IO) {
        val specs = OfflineModelCatalog.readDeviceSpecs(appContext)
        if (!OfflineModelCatalog.isVisionCompatible(specs)) return@withContext null
        if (!OfflineModelCatalog.isVisionInstalled(appContext)) return@withContext null
        null
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        mutex.withLock {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        loadedModel?.let { runCatching { Llama.releaseModel(it) } }
        loadedModel = null
        loadedModelId = null
        loadedContextSize = 0
    }

    private suspend fun ensureLoaded(
        spec: OfflineModelSpec,
        modelPath: String,
        contextSize: Int,
    ): LlamaModel {
        val current = loadedModel
        if (current != null && loadedModelId == spec.id && current.isLoaded && loadedContextSize >= contextSize) {
            return current
        }
        releaseLocked()

        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        // Use performance headroom without starving Compose UI / audio threads.
        val threads = when {
            cores >= 8 -> 6
            cores >= 6 -> 4
            cores >= 4 -> 3
            else -> 2
        }
        val config = LlamaConfig(
            contextSize = contextSize.coerceIn(512, 4096),
            threads = threads,
            gpuLayers = 0,
            temperature = 0.2f,
            topP = 0.85f,
            topK = 32,
            seed = -1,
        )
        val model = try {
            Llama.loadModel(modelPath = modelPath, config = config)
        } catch (oom: OutOfMemoryError) {
            NativeMemoryCoordinator.releaseAllTts()
            throw IllegalStateException("Out of memory loading ${spec.shortName}. Try a smaller model.", oom)
        }
        loadedModel = model
        loadedModelId = spec.id
        loadedContextSize = contextSize
        return model
    }

    private suspend fun streamWords(fullText: String, onPartialText: (String) -> Unit) {
        val tokens = fullText.split(Regex("(?<=\\s)"))
        if (tokens.size <= 2) {
            onPartialText(fullText)
            return
        }
        val builder = StringBuilder(fullText.length)
        val chunkSize = if (tokens.size > 40) 3 else 2
        var i = 0
        while (i < tokens.size) {
            currentCoroutineContext().ensureActive()
            val end = minOf(i + chunkSize, tokens.size)
            for (j in i until end) {
                builder.append(tokens[j])
            }
            onPartialText(builder.toString().trimEnd())
            i = end
            if (i < tokens.size) {
                delay(22L)
            }
        }
    }

    companion object {
        fun formatPrompt(family: OfflineModelFamily, userPrompt: String): String =
            when (family) {
                OfflineModelFamily.QWEN25 -> userPrompt.trim()
                OfflineModelFamily.LLAMA32 -> userPrompt.trim()
                OfflineModelFamily.GEMMA2 -> userPrompt.trim()
                OfflineModelFamily.SARVAM -> userPrompt.trim()
            }

        fun cleanModelOutput(raw: String): String =
            raw.replace("<|im_end|>", "")
                .replace("<|eot_id|>", "")
                .replace("<|end_of_text|>", "")
                .trim()
    }
}
