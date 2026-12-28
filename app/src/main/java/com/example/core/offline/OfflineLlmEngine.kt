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
 * Supports `arm64-v8a` devices and gracefully reports if the device ABI is unsupported.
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
            temperature = 0.35f,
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
                OfflineModelFamily.QWEN25 -> userPrompt.trim()
                OfflineModelFamily.LLAMA32 -> userPrompt.trim()
            }

        fun cleanModelOutput(raw: String): String =
            raw.replace("<|im_end|>", "")
                .replace("<|eot_id|>", "")
                .replace("<|end_of_text|>", "")
                .trim()
    }
}
