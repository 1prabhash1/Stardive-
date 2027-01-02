package com.example.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean

sealed interface SpeakerRoute {
    data object MyVoice : SpeakerRoute
    data class Piper(val voiceId: String) : SpeakerRoute
    data object DefaultTts : SpeakerRoute
}

/**
 * Unified offline speech speaker:
 * - For **Hindi (Devanagari)** text: always uses an installed Hindi Piper voice (never My Voice / Pocket TTS),
 *   or Android default TTS if no Hindi Piper voice is installed.
 * - For **English** text: uses "My Voice" (Pocket TTS) when selected & ready, or the selected installed
 *   Piper voice, or falls back to Android's default [TextToSpeech].
 */
class AndroidTtsSpeaker(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sherpaPlayer = SherpaOfflineTtsPlayer(appContext)
    private val defaultTtsInitialized = AtomicBoolean(false)
    private val shutdownRequested = AtomicBoolean(false)

    val isSpeaking: StateFlow<Boolean> = sherpaPlayer.isSpeaking

    @Volatile
    private var pendingDefaultUtterance: String? = null

    @Volatile
    private var defaultTts: TextToSpeech? = null

    private fun ensureDefaultTts() {
        if (shutdownRequested.get() || defaultTts != null) return
        mainHandler.post {
            if (shutdownRequested.get() || defaultTts != null) return@post
            defaultTtsInitialized.set(false)
            defaultTts = TextToSpeech(appContext) { status ->
                if (shutdownRequested.get()) {
                    runCatching { defaultTts?.shutdown() }
                    defaultTts = null
                    return@TextToSpeech
                }
                if (status == TextToSpeech.SUCCESS) {
                    defaultTts?.let { engine ->
                        VoiceOutputStore.applyDefaultTtsSettings(engine, VoiceOutputStore.current(appContext))
                    }
                    defaultTtsInitialized.set(true)
                    val queued = pendingDefaultUtterance
                    pendingDefaultUtterance = null
                    if (!queued.isNullOrBlank()) {
                        speakWithDefaultAndroidTts(queued)
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return

        val settings = VoiceOutputStore.current(appContext)
        val installedHindiIds = SherpaVoiceCatalog.INDIAN_VOICES
            .filter { it.isHindi && SherpaVoiceCatalog.isVoiceInstalled(appContext, it.id) }
            .map { it.id }
        val activeVoiceId = settings.activeVoiceId
        val activePiperInstalled = activeVoiceId != null &&
            activeVoiceId != MyVoiceCatalog.MY_VOICE_ID &&
            SherpaVoiceCatalog.isVoiceInstalled(appContext, activeVoiceId)

        val route = resolveSpeakerRoute(
            text = clean,
            activeVoiceId = activeVoiceId,
            activePiperInstalled = activePiperInstalled,
            myVoiceReady = MyVoiceCatalog.isReadyToSpeak(appContext),
            installedHindiVoiceIds = installedHindiIds,
            lastHindiVoiceId = VoiceOutputStore.lastHindiVoiceId(appContext),
        )

        when (route) {
            is SpeakerRoute.MyVoice -> {
                stopDefaultAndroidTts()
                sherpaPlayer.speakWithMyVoice(
                    text = clean,
                    speed = settings.speechRate,
                    onFallback = { speakWithDefaultAndroidTts(clean) },
                )
            }
            is SpeakerRoute.Piper -> {
                stopDefaultAndroidTts()
                sherpaPlayer.speak(
                    voiceId = route.voiceId,
                    text = clean,
                    speed = settings.speechRate,
                    onFallback = { speakWithDefaultAndroidTts(clean) },
                )
            }
            is SpeakerRoute.DefaultTts -> {
                sherpaPlayer.interrupt()
                speakWithDefaultAndroidTts(clean)
            }
        }
    }

    fun speakWithVoice(voiceId: String, text: String, speed: Float = VoiceOutputStore.current(appContext).speechRate) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return
        stopDefaultAndroidTts()
        sherpaPlayer.speak(
            voiceId = voiceId,
            text = clean,
            speed = speed,
            onFallback = { speakWithDefaultAndroidTts(clean) },
        )
    }

    fun speakWithMyVoice(
        text: String,
        speed: Float = VoiceOutputStore.current(appContext).speechRate,
        onError: ((String) -> Unit)? = null,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return

        // My Voice is English only; route Hindi text to an installed Hindi Piper voice.
        if (MyVoiceCatalog.containsDevanagari(clean)) {
            val hindiVoiceId = VoiceOutputStore.resolvePreferredHindiVoiceId(appContext)
            if (hindiVoiceId != null) {
                speakWithVoice(hindiVoiceId, clean, speed)
            } else {
                onError?.invoke("My Voice is for English only. Install a Hindi Piper voice for Devanagari text.")
                speakWithDefaultAndroidTts(clean)
            }
            return
        }

        stopDefaultAndroidTts()
        sherpaPlayer.speakWithMyVoice(
            text = clean,
            speed = speed,
            onFallback = null,
            onError = onError,
        )
    }

    fun speakWithDefaultAndroidTts(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return
        if (defaultTts == null) {
            pendingDefaultUtterance = clean
            ensureDefaultTts()
            return
        }
        if (!defaultTtsInitialized.get()) {
            pendingDefaultUtterance = clean
            return
        }
        mainHandler.post {
            if (shutdownRequested.get()) return@post
            runCatching {
                defaultTts?.let { engine ->
                    VoiceOutputStore.applyDefaultTtsSettings(engine, VoiceOutputStore.current(appContext))
                    engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "stardive_tts_${System.currentTimeMillis()}")
                }
            }
        }
    }

    /**
     * Speaks [text] and notifies [onCompleted] only when Android TTS actually finishes
     * playing the utterance (used by ContinuousTTSManager for reliable long-form reading).
     */
    fun speakWithCallback(
        text: String,
        onStarted: () -> Unit = {},
        onCompleted: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) {
            onError("Empty text or TTS shut down.")
            return
        }
        val utteranceId = "stardive_long_${System.currentTimeMillis()}"
        fun enqueue(engine: TextToSpeech) {
            engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    if (id == utteranceId) onStarted()
                }
                override fun onDone(id: String?) {
                    if (id == utteranceId) onCompleted()
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) onError("TTS playback failed.")
                }
                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId) onError("TTS playback failed (code=$errorCode).")
                }
            })
            VoiceOutputStore.applyDefaultTtsSettings(engine, VoiceOutputStore.current(appContext))
            val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (res == TextToSpeech.ERROR) {
                onError("Android TTS rejected utterance.")
            }
        }
        if (defaultTts == null || !defaultTtsInitialized.get()) {
            ensureDefaultTts()
            mainHandler.postDelayed({
                val ready = defaultTts
                if (ready != null && defaultTtsInitialized.get()) {
                    runCatching { enqueue(ready) }.onFailure { onError(it.localizedMessage ?: "TTS error") }
                } else {
                    onError("TTS engine is not ready yet.")
                }
            }, 600L)
            return
        }
        mainHandler.post {
            if (shutdownRequested.get()) {
                onError("TTS shut down.")
                return@post
            }
            val engine = defaultTts ?: run {
                onError("TTS engine unavailable.")
                return@post
            }
            runCatching { enqueue(engine) }.onFailure { onError(it.localizedMessage ?: "TTS error") }
        }
    }

    fun invalidateVoice(voiceId: String) {
        sherpaPlayer.invalidateVoice(voiceId)
    }

    fun invalidateMyVoice() {
        sherpaPlayer.invalidateMyVoice()
    }

    fun interrupt() {
        sherpaPlayer.interrupt()
        stopDefaultAndroidTts()
    }

    private fun stopDefaultAndroidTts() {
        pendingDefaultUtterance = null
        mainHandler.post {
            runCatching { defaultTts?.stop() }
        }
    }

    fun shutdown() {
        shutdownRequested.set(true)
        defaultTtsInitialized.set(false)
        pendingDefaultUtterance = null
        sherpaPlayer.shutdown()
        mainHandler.post {
            runCatching {
                defaultTts?.stop()
                defaultTts?.shutdown()
            }
            defaultTts = null
        }
    }

    companion object {
        fun resolveSpeakerRoute(
            text: String,
            activeVoiceId: String?,
            activePiperInstalled: Boolean,
            myVoiceReady: Boolean,
            installedHindiVoiceIds: List<String>,
            lastHindiVoiceId: String?,
        ): SpeakerRoute {
            if (MyVoiceCatalog.containsDevanagari(text)) {
                if (activeVoiceId != null && activePiperInstalled && installedHindiVoiceIds.contains(activeVoiceId)) {
                    return SpeakerRoute.Piper(activeVoiceId)
                }
                if (lastHindiVoiceId != null && installedHindiVoiceIds.contains(lastHindiVoiceId)) {
                    return SpeakerRoute.Piper(lastHindiVoiceId)
                }
                val firstHindi = installedHindiVoiceIds.firstOrNull()
                return if (firstHindi != null) SpeakerRoute.Piper(firstHindi) else SpeakerRoute.DefaultTts
            }

            if (activeVoiceId == MyVoiceCatalog.MY_VOICE_ID && myVoiceReady) {
                return SpeakerRoute.MyVoice
            }
            if (activeVoiceId != null && activeVoiceId != MyVoiceCatalog.MY_VOICE_ID && activePiperInstalled) {
                return SpeakerRoute.Piper(activeVoiceId)
            }
            return SpeakerRoute.DefaultTts
        }
    }
}
