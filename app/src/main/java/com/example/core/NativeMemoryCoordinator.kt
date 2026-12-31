package com.example.core

import android.app.ActivityManager
import android.content.Context
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Coordinates native heap usage between heavy on-device runtimes (`llama.cpp` GGUF and
 * `sherpa-onnx` Piper/Pocket TTS) so low-RAM devices do not allocate both simultaneously
 * and crash with native OOM / SIGABRT.
 */
object NativeMemoryCoordinator {

    private val ttsReleasers = CopyOnWriteArrayList<() -> Unit>()
    private val llmReleasers = CopyOnWriteArrayList<() -> Unit>()

    /** Shared lock serializing `OfflineTts` native creation/synthesis/release across screens. */
    val sherpaEngineLock = Any()

    fun registerTtsReleaser(releaser: () -> Unit): () -> Unit {
        ttsReleasers.add(releaser)
        return { ttsReleasers.remove(releaser) }
    }

    fun registerLlmReleaser(releaser: () -> Unit): () -> Unit {
        llmReleasers.add(releaser)
        return { llmReleasers.remove(releaser) }
    }

    fun isLowRamDevice(context: Context): Boolean {
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val totalGb = info.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return info.lowMemory || totalGb < 6.0
    }

    fun isMemoryTight(context: Context): Boolean {
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024L * 1024L)
        return info.lowMemory || availMb < 900L
    }

    /** Called before loading a heavy GGUF LLM so TTS releases unused native buffers if RAM is tight. */
    fun prepareForLlmLoad(context: Context) {
        if (isLowRamDevice(context) || isMemoryTight(context)) {
            releaseAllTts()
        }
    }

    /** Called before loading a heavy Pocket/Piper TTS engine if RAM is tight. */
    fun prepareForTtsLoad(context: Context, isPocketCloning: Boolean) {
        if (isPocketCloning && (isLowRamDevice(context) || isMemoryTight(context))) {
            releaseAllLlm()
        } else if (isMemoryTight(context)) {
            releaseAllLlm()
        }
    }

    fun releaseAllTts() {
        for (fn in ttsReleasers) {
            runCatching { fn() }
        }
    }

    fun releaseAllLlm() {
        for (fn in llmReleasers) {
            runCatching { fn() }
        }
    }

    fun onTrimMemory(severe: Boolean) {
        releaseAllTts()
        if (severe) {
            releaseAllLlm()
        }
    }
}
