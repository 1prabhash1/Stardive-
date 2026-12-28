package com.example.core.offline

import android.content.Context
import com.example.core.protocol.SpeechEvent
import com.example.core.protocol.SpeechRecognizing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 100% offline speech recognizer powered by Vosk (`org.vosk`).
 * Feeds 16 kHz mono PCM16 frames from [com.example.speech.MicCapture] strictly off the main thread
 * and never makes any network or cloud call.
 */
class VoskOfflineRecognizer(
    private val context: Context,
    private val modelId: String,
) : SpeechRecognizing {

    private val _events = MutableSharedFlow<SpeechEvent>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: Flow<SpeechEvent> = _events.asSharedFlow()

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "stardive-vosk-stt").apply { isDaemon = true }
    }
    private val active = AtomicBoolean(false)

    @Volatile
    private var voskModel: Model? = null

    @Volatile
    private var recognizer: Recognizer? = null

    override suspend fun start(sampleRate: Int) = withContext(Dispatchers.IO) {
        val modelRoot = VoskCatalog.resolveExtractedRoot(VoskCatalog.modelDir(context, modelId))
            ?: run {
                _events.tryEmit(SpeechEvent.Failed("Vosk speech model is not installed."))
                return@withContext
            }

        try {
            runCatching { LibVosk.setLogLevel(LogLevel.WARNINGS) }
            val model = Model(modelRoot.absolutePath)
            val rec = Recognizer(model, sampleRate.toFloat())
            voskModel = model
            recognizer = rec
            active.set(true)
        } catch (t: Throwable) {
            releaseNative()
            _events.tryEmit(
                SpeechEvent.Failed(t.localizedMessage ?: "Failed to load offline Vosk model."),
            )
        }
    }

    override fun append(pcm16: ByteArray) {
        if (!active.get() || pcm16.isEmpty()) return
        val copy = pcm16.copyOf()
        runCatching {
            executor.execute {
                if (!active.get()) return@execute
                val rec = recognizer ?: return@execute
                try {
                    val isFinal = rec.acceptWaveForm(copy, copy.size)
                    if (isFinal) {
                        val text = parseTextField(rec.result, "text")
                        if (text.isNotBlank()) {
                            _events.tryEmit(SpeechEvent.Utterance(text))
                        }
                    } else {
                        val partial = parseTextField(rec.partialResult, "partial")
                        if (partial.isNotBlank()) {
                            _events.tryEmit(SpeechEvent.Partial(partial))
                        }
                    }
                } catch (_: Throwable) {
                    // Keep listening gracefully on transient frame errors
                }
            }
        }
    }

    override suspend fun stop(): Unit = withContext(Dispatchers.IO) {
        if (!active.compareAndSet(true, false)) {
            releaseNative()
            return@withContext
        }
        runCatching {
            executor.submit {
                try {
                    val rec = recognizer
                    if (rec != null) {
                        val finalText = parseTextField(rec.finalResult, "text")
                        if (finalText.isNotBlank()) {
                            _events.tryEmit(SpeechEvent.Utterance(finalText))
                        }
                    }
                } finally {
                    releaseNative()
                }
            }.get()
        }
        runCatching { executor.shutdown() }
        Unit
    }

    private fun releaseNative() {
        runCatching { recognizer?.close() }
        recognizer = null
        runCatching { voskModel?.close() }
        voskModel = null
    }

    companion object {
        fun parseTextField(jsonRaw: String?, field: String): String {
            if (jsonRaw.isNullOrBlank()) return ""
            return runCatching {
                JSONObject(jsonRaw).optString(field, "").trim()
            }.getOrDefault("")
        }
    }
}
