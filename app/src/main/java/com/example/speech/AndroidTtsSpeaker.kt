package com.example.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight wrapper around Android's built-in [TextToSpeech] for speaking
 * replies from self-hosted / custom AI providers aloud.
 */
class AndroidTtsSpeaker(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initialized = AtomicBoolean(false)
    private val shutdownRequested = AtomicBoolean(false)

    @Volatile
    private var pendingUtterance: String? = null

    @Volatile
    private var tts: TextToSpeech? = null

    init {
        mainHandler.post {
            if (shutdownRequested.get()) return@post
            tts = TextToSpeech(appContext) { status ->
                if (shutdownRequested.get()) {
                    runCatching { tts?.shutdown() }
                    tts = null
                    return@TextToSpeech
                }
                if (status == TextToSpeech.SUCCESS) {
                    tts?.let { engine ->
                        VoiceOutputStore.applyTo(engine, VoiceOutputStore.current(appContext))
                    }
                    initialized.set(true)
                    val queued = pendingUtterance
                    pendingUtterance = null
                    if (!queued.isNullOrBlank()) {
                        speakInternal(queued)
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return
        if (!initialized.get()) {
            pendingUtterance = clean
            return
        }
        speakInternal(clean)
    }

    private fun speakInternal(text: String) {
        mainHandler.post {
            if (shutdownRequested.get()) return@post
            runCatching {
                tts?.let { engine ->
                    VoiceOutputStore.applyTo(engine, VoiceOutputStore.current(appContext))
                    engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "stardive_tts_${System.currentTimeMillis()}")
                }
            }
        }
    }

    fun interrupt() {
        pendingUtterance = null
        mainHandler.post {
            runCatching { tts?.stop() }
        }
    }

    fun shutdown() {
        shutdownRequested.set(true)
        initialized.set(false)
        pendingUtterance = null
        mainHandler.post {
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
        }
    }
}
