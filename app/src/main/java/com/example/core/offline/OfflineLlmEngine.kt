package com.example.core.offline

import android.content.Context
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import dev.ffmpegkit.llama.LlamaModel
import kotlinx.coroutines.Dispatchers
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
 * Supports `arm64-v8a` devices, automatic post-download tok/s benchmarking, and graceful ABI checks.
 */
class OfflineLlmEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var loadedModelId: String? = null

    @Volatile
    private var loadedModel: LlamaModel? = null

    suspend fun generate(
        modelSpec: OfflineModelSpec,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 180,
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

            val model = ensureLoaded(modelSpec, modelFile.absolutePath)
            val formattedPrompt = formatPrompt(modelSpec.family, userPrompt)
            val result = Llama.complete(
                model = model,
                prompt = formattedPrompt,
                systemPrompt = systemPrompt,
                maxTokens = maxTokens.coerceIn(32, 384),
            )
            OfflineLlmResponse(
                text = cleanModelOutput(result.text),
                tokensGenerated = result.tokensGenerated,
                tokensPerSecond = result.tokensPerSecond,
            )
        }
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
                val model = ensureLoaded(modelSpec, modelFile.absolutePath)
                val startNs = System.nanoTime()
                val res = Llama.complete(
                    model = model,
                    prompt = "Reply in one short sentence: Offline benchmark check.",
                    systemPrompt = "You are a concise on-device assistant.",
                    maxTokens = 24,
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
            loadedModel?.let { runCatching { Llama.releaseModel(it) } }
            loadedModel = null
            loadedModelId = null
        }
    }

    private suspend fun ensureLoaded(spec: OfflineModelSpec, modelPath: String): LlamaModel {
        val current = loadedModel
        if (current != null && loadedModelId == spec.id && current.isLoaded) {
            return current
        }
        current?.let { runCatching { Llama.releaseModel(it) } }
        loadedModel = null
        loadedModelId = null

        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val config = LlamaConfig(
            contextSize = spec.recommendedContextSize,
            threads = threads,
            gpuLayers = 0,
            temperature = 0.25f,
            topP = 0.9f,
            topK = 40,
            seed = -1,
        )
        val model = Llama.loadModel(modelPath = modelPath, config = config)
        loadedModel = model
        loadedModelId = spec.id
        return model
    }

    companion object {
        fun formatPrompt(family: OfflineModelFamily, userPrompt: String): String =
            when (family) {
                OfflineModelFamily.QWEN25,
                OfflineModelFamily.LLAMA32,
                OfflineModelFamily.SMOLLM2,
                OfflineModelFamily.GEMMA2,
                OfflineModelFamily.PHI3 -> userPrompt.trim()
            }

        fun cleanModelOutput(raw: String): String =
            raw.replace("<|im_end|>", "")
                .replace("<|eot_id|>", "")
                .replace("<|end_of_text|>", "")
                .replace("<end_of_turn>", "")
                .replace("<|end|>", "")
                .replace("<|assistant|>", "")
                .trim()
    }
}
