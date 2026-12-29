package com.example.core.translate

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.core.offline.VoskOfflineRecognizer
import com.example.core.protocol.SpeechEvent
import com.example.speech.MyVoiceCatalog
import com.example.speech.SherpaOfflineTtsPlayer
import com.example.speech.SherpaVoiceCatalog
import com.example.speech.VoiceOutputStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class LiveCallTranslateUiState(
    val myLanguage: CallTranslateLanguage = CallTranslateLanguage.HINDI,
    val theirLanguage: CallTranslateLanguage = CallTranslateLanguage.ENGLISH,
    val activeSpeaker: CallSpeaker = CallSpeaker.OTHER_PERSON,
    val preferWhisperForTelugu: Boolean = false,
    val consentChecked: Boolean = false,
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val speakerSwitchEnabled: Boolean = false, // OFF by default
    val speakerVoiceAvailable: Boolean = false,
    val speakerVoiceDescription: String = "Checking offline voices…",
    val isSpeakingTts: Boolean = false,
    val livePartialText: String = "",
    val bubbles: List<CallTranslateBubble> = emptyList(),
    val statusNote: String = "Ready when language models are downloaded.",
    val errorMessage: String? = null,
    val downloadedMlKitCodes: Set<String> = emptySet(),
    val readiness: CallTranslateReadiness = CallTranslateReadiness(false, false, false, false, emptyList()),
    val savedTranscriptNotice: String? = null,
    val overlayVisible: Boolean = false,
    val overlayMinimized: Boolean = false,
)

/**
 * Orchestrates 100% on-device "Live Call Translate":
 * - Listens ONLY through the device microphone (second phone on speaker). Never uses Accessibility for call audio.
 * - Never saves raw audio. Captures transient PCM16 buffers in memory and zeroes them immediately.
 * - Uses Vosk (en-in, hi, te, gu) or Experimental Whisper Small (ta, bn, mr, kn, ur, optional te).
 * - Uses ML Kit On-Device Translation for source -> target translation.
 * - Speaker switch is OFF by default, disabled if no offline voice matches target language, and pauses mic while speaking.
 * - Transcript text is encrypted and persisted ONLY if user explicitly taps Save.
 */
object LiveCallTranslateController {

    private const val TAG = "LiveCallTranslate"
    private const val SAMPLE_RATE = 16000
    private const val FRAME_BYTES = 2048

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(LiveCallTranslateUiState())
    val state: StateFlow<LiveCallTranslateUiState> = _state.asStateFlow()

    private val nextBubbleId = AtomicLong(1L)
    private val micPausedForTts = AtomicBoolean(false)

    private var appContext: Context? = null
    private var voskRecognizer: VoskOfflineRecognizer? = null
    private var voskCollectJob: Job? = null
    private var whisperRecognizer: WhisperOfflineRecognizer? = null
    private var micJob: Job? = null
    private var sherpaPlayer: SherpaOfflineTtsPlayer? = null
    private var offlineTts: TextToSpeech? = null

    @Volatile
    private var offlineTtsReady = false
    private var activeSttLang: CallTranslateLanguage = CallTranslateLanguage.ENGLISH

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        LiveCallTranscriptStore.refresh(ctx)
        ensureOfflineTts(ctx)
        if (sherpaPlayer == null) {
            sherpaPlayer = SherpaOfflineTtsPlayer(ctx)
        }
        scope.launch {
            LiveCallTranslateDownloads.refreshMlKitLanguages()
            refreshReadiness(ctx)
            refreshSpeakerVoiceAvailability(ctx)
        }
    }

    fun setConsentChecked(checked: Boolean) {
        _state.value = _state.value.copy(consentChecked = checked, errorMessage = null)
    }

    fun setMyLanguage(language: CallTranslateLanguage) {
        val cur = _state.value
        _state.value = cur.copy(myLanguage = language, errorMessage = null)
        appContext?.let { ctx ->
            refreshReadiness(ctx)
            refreshSpeakerVoiceAvailability(ctx)
            if (_state.value.isRunning && _state.value.activeSpeaker == CallSpeaker.YOU) {
                scope.launch { activateRecognizerForCurrentSpeaker(ctx) }
            }
        }
    }

    fun setTheirLanguage(language: CallTranslateLanguage) {
        val cur = _state.value
        _state.value = cur.copy(theirLanguage = language, errorMessage = null)
        appContext?.let { ctx ->
            refreshReadiness(ctx)
            refreshSpeakerVoiceAvailability(ctx)
            if (_state.value.isRunning && _state.value.activeSpeaker == CallSpeaker.OTHER_PERSON) {
                scope.launch { activateRecognizerForCurrentSpeaker(ctx) }
            }
        }
    }

    fun swapLanguages() {
        val cur = _state.value
        _state.value = cur.copy(
            myLanguage = cur.theirLanguage,
            theirLanguage = cur.myLanguage,
            errorMessage = null,
        )
        appContext?.let { ctx ->
            refreshReadiness(ctx)
            refreshSpeakerVoiceAvailability(ctx)
            if (_state.value.isRunning) {
                scope.launch { activateRecognizerForCurrentSpeaker(ctx) }
            }
        }
    }

    fun setPreferWhisperForTelugu(prefer: Boolean) {
        _state.value = _state.value.copy(preferWhisperForTelugu = prefer)
        appContext?.let { ctx ->
            refreshReadiness(ctx)
            if (_state.value.isRunning && currentListeningLanguage() == CallTranslateLanguage.TELUGU) {
                scope.launch { activateRecognizerForCurrentSpeaker(ctx) }
            }
        }
    }

    fun setSpeakerSwitchEnabled(enabled: Boolean) {
        val cur = _state.value
        if (enabled && !cur.speakerVoiceAvailable) {
            _state.value = cur.copy(speakerSwitchEnabled = false)
            return
        }
        _state.value = cur.copy(speakerSwitchEnabled = enabled)
        if (!enabled) {
            stopSpeakingTts()
        }
    }

    fun setActiveSpeaker(speaker: CallSpeaker) {
        val cur = _state.value
        if (cur.activeSpeaker == speaker) return
        _state.value = cur.copy(activeSpeaker = speaker, livePartialText = "")
        val ctx = appContext ?: return
        refreshSpeakerVoiceAvailability(ctx)
        if (cur.isRunning) {
            scope.launch { activateRecognizerForCurrentSpeaker(ctx) }
        }
    }

    fun refreshReadiness(context: Context) {
        appContext = context.applicationContext
        val downloaded = LiveCallTranslateDownloads.downloadedMlKitLangs.value
        val cur = _state.value
        val readiness = LiveCallTranslateDownloads.checkPairReadiness(
            context = context,
            myLanguage = cur.myLanguage,
            theirLanguage = cur.theirLanguage,
            preferWhisperForTelugu = cur.preferWhisperForTelugu,
            downloadedMlKitCodes = downloaded,
        )
        _state.value = cur.copy(downloadedMlKitCodes = downloaded, readiness = readiness)
    }

    fun startSession(context: Context, micGranted: Boolean) {
        val ctx = context.applicationContext
        appContext = ctx
        val cur = _state.value
        if (!cur.consentChecked) {
            _state.value = cur.copy(errorMessage = "Please confirm consent first before listening.")
            return
        }
        if (!micGranted) {
            _state.value = cur.copy(errorMessage = "Microphone permission is required.")
            return
        }
        scope.launch {
            val codes = LiveCallTranslateDownloads.refreshMlKitLanguages()
            val readiness = LiveCallTranslateDownloads.checkPairReadiness(
                ctx,
                cur.myLanguage,
                cur.theirLanguage,
                cur.preferWhisperForTelugu,
                codes,
            )
            if (!readiness.allReady) {
                _state.value = _state.value.copy(
                    downloadedMlKitCodes = codes,
                    readiness = readiness,
                    errorMessage = "Download missing packs first: ${readiness.missingItems.joinToString(", ")}",
                )
                return@launch
            }
            refreshSpeakerVoiceAvailability(ctx)
            _state.value = _state.value.copy(
                isRunning = true,
                isPaused = false,
                errorMessage = null,
                livePartialText = "",
                statusNote = "Listening via microphone (no audio saved)",
            )
            activateRecognizerForCurrentSpeaker(ctx)
            startMicLoop()
        }
    }

    fun togglePause() {
        val cur = _state.value
        if (!cur.isRunning) return
        val nextPaused = !cur.isPaused
        _state.value = cur.copy(
            isPaused = nextPaused,
            livePartialText = if (nextPaused) "" else cur.livePartialText,
            statusNote = if (nextPaused) "Paused" else "Listening via microphone (no audio saved)",
        )
        if (nextPaused) {
            whisperRecognizer?.flushPending(activeSttLang)
            stopSpeakingTts()
        }
    }

    fun stopSession() {
        _state.value = _state.value.copy(
            isRunning = false,
            isPaused = false,
            livePartialText = "",
            statusNote = "Stopped · Audio discarded",
            overlayVisible = false,
        )
        micJob?.cancel()
        micJob = null
        stopActiveRecognizers()
        stopSpeakingTts()
        appContext?.let { LiveCallTranslateOverlay.hide(it) }
    }

    fun clearSessionBubbles() {
        _state.value = _state.value.copy(bubbles = emptyList(), livePartialText = "", savedTranscriptNotice = null)
    }

    fun copyAllToClipboard(context: Context): Boolean {
        val bubbles = _state.value.bubbles
        if (bubbles.isEmpty()) return false
        val text = LiveCallTranscriptStore.formatBubblesAsPlainText("Stardive Live Call Translate", bubbles)
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return false
        cm.setPrimaryClip(ClipData.newPlainText("Live Call Translate", text))
        _state.value = _state.value.copy(savedTranscriptNotice = "Transcript copied to clipboard.")
        return true
    }

    fun saveEncryptedTranscript(context: Context): Boolean {
        val cur = _state.value
        val saved = LiveCallTranscriptStore.saveTranscript(
            context = context,
            myLanguage = cur.myLanguage,
            theirLanguage = cur.theirLanguage,
            bubbles = cur.bubbles,
        )
        return if (saved != null) {
            _state.value = _state.value.copy(
                savedTranscriptNotice = "Transcript encrypted & saved locally.",
                errorMessage = null,
            )
            true
        } else {
            _state.value = _state.value.copy(errorMessage = "Nothing to save yet.")
            false
        }
    }

    fun editBubbleAndRetranslate(bubbleId: Long, newOriginalText: String) {
        val clean = newOriginalText.trim()
        if (clean.isEmpty()) return
        val cur = _state.value
        val targetBubble = cur.bubbles.firstOrNull { it.id == bubbleId } ?: return
        _state.value = cur.copy(
            bubbles = cur.bubbles.map {
                if (it.id == bubbleId) it.copy(originalText = clean, isTranslating = true) else it
            },
        )
        scope.launch {
            val res = MlKitOnDeviceTranslator.translate(
                text = clean,
                source = targetBubble.sourceLanguage,
                target = targetBubble.targetLanguage,
            )
            val translated = res.getOrElse { "[Translation failed] $clean" }
            _state.value = _state.value.copy(
                bubbles = _state.value.bubbles.map {
                    if (it.id == bubbleId) it.copy(translatedText = translated, isTranslating = false) else it
                },
                errorMessage = res.exceptionOrNull()?.localizedMessage,
            )
        }
    }

    fun showOverlay(context: Context) {
        appContext = context.applicationContext
        _state.value = _state.value.copy(overlayVisible = true, overlayMinimized = false)
        LiveCallTranslateOverlay.show(context.applicationContext)
    }

    fun setOverlayMinimized(minimized: Boolean) {
        _state.value = _state.value.copy(overlayMinimized = minimized)
        appContext?.let { LiveCallTranslateOverlay.updateUi() }
    }

    fun closeOverlay() {
        _state.value = _state.value.copy(overlayVisible = false, overlayMinimized = false)
        appContext?.let { LiveCallTranslateOverlay.hide(it) }
    }

    private fun currentListeningLanguage(): CallTranslateLanguage {
        val cur = _state.value
        return if (cur.activeSpeaker == CallSpeaker.OTHER_PERSON) cur.theirLanguage else cur.myLanguage
    }

    private fun currentTargetLanguage(): CallTranslateLanguage {
        val cur = _state.value
        return if (cur.activeSpeaker == CallSpeaker.OTHER_PERSON) cur.myLanguage else cur.theirLanguage
    }

    private suspend fun activateRecognizerForCurrentSpeaker(context: Context) {
        val cur = _state.value
        val listenLang = currentListeningLanguage()
        val speakerSnapshot = cur.activeSpeaker
        val backend = LiveCallTranslateCatalog.preferredBackendFor(
            context = context,
            language = listenLang,
            preferWhisperForTelugu = cur.preferWhisperForTelugu,
        )
        activeSttLang = listenLang

        if (backend == CallSttBackend.WHISPER_EXPERIMENTAL) {
            stopVoskOnly()
            val w = whisperRecognizer ?: WhisperOfflineRecognizer(context).also { whisperRecognizer = it }
            val startRes = w.start(
                language = listenLang,
                onPartialResult = { partial ->
                    _state.value = _state.value.copy(livePartialText = partial)
                },
                onFinalUtterance = { text, lang ->
                    handleRecognizedUtterance(text, lang, _state.value.activeSpeaker)
                },
            )
            if (startRes.isFailure) {
                _state.value = _state.value.copy(
                    errorMessage = startRes.exceptionOrNull()?.localizedMessage ?: "Whisper init failed.",
                )
            } else {
                _state.value = _state.value.copy(
                    statusNote = "Whisper Experimental (${listenLang.displayName}) · Mic only",
                )
            }
        } else {
            stopWhisperOnly()
            stopVoskOnly()
            val voskId = listenLang.voskModelId ?: return
            val v = VoskOfflineRecognizer(context, voskId)
            voskRecognizer = v
            voskCollectJob = scope.launch {
                v.events.collectLatest { ev ->
                    when (ev) {
                        is SpeechEvent.Partial -> _state.value = _state.value.copy(livePartialText = ev.text)
                        is SpeechEvent.Utterance -> {
                            _state.value = _state.value.copy(livePartialText = "")
                            handleRecognizedUtterance(ev.text, listenLang, _state.value.activeSpeaker)
                        }
                        is SpeechEvent.Failed -> _state.value = _state.value.copy(errorMessage = ev.message)
                    }
                }
            }
            v.start(SAMPLE_RATE)
            _state.value = _state.value.copy(
                statusNote = "${if (speakerSnapshot == CallSpeaker.OTHER_PERSON) "Other person" else "You"} · Vosk (${listenLang.displayName})",
            )
        }
    }

    private fun handleRecognizedUtterance(
        text: String,
        sourceLang: CallTranslateLanguage,
        speaker: CallSpeaker,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val cur = _state.value
        val targetLang = if (speaker == CallSpeaker.OTHER_PERSON) cur.myLanguage else cur.theirLanguage
        val bubbleId = nextBubbleId.getAndIncrement()
        val pendingBubble = CallTranslateBubble(
            id = bubbleId,
            speaker = speaker,
            sourceLanguage = sourceLang,
            targetLanguage = targetLang,
            originalText = clean,
            translatedText = "Translating…",
            timestampMs = System.currentTimeMillis(),
            isTranslating = true,
        )
        _state.value = _state.value.copy(
            bubbles = _state.value.bubbles + pendingBubble,
            livePartialText = "",
        )

        scope.launch {
            val res = MlKitOnDeviceTranslator.translate(clean, sourceLang, targetLang)
            val translated = res.getOrElse { "[Translation unavailable] $clean" }
            _state.value = _state.value.copy(
                bubbles = _state.value.bubbles.map {
                    if (it.id == bubbleId) it.copy(translatedText = translated, isTranslating = false) else it
                },
                errorMessage = res.exceptionOrNull()?.localizedMessage,
            )
            if (res.isSuccess && _state.value.speakerSwitchEnabled && translated.isNotBlank()) {
                speakTranslationOffline(translated, targetLang)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicLoop() {
        micJob?.cancel()
        micJob = scope.launch(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(FRAME_BYTES * 2)

            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(errorMessage = "Mic unavailable: ${t.localizedMessage}", isRunning = false)
                return@launch
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record.release() }
                _state.value = _state.value.copy(errorMessage = "Failed to initialize microphone.", isRunning = false)
                return@launch
            }

            val buf = ByteArray(FRAME_BYTES)
            try {
                record.startRecording()
                while (isActive && _state.value.isRunning) {
                    val read = record.read(buf, 0, buf.size)
                    if (read > 0) {
                        val paused = _state.value.isPaused || micPausedForTts.get()
                        if (!paused) {
                            val slice = buf.copyOf(read)
                            voskRecognizer?.append(slice)
                            whisperRecognizer?.appendPcm16(slice)
                            Arrays.fill(slice, 0.toByte())
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Mic loop stopped", t)
            } finally {
                // Privacy: wipe in-memory PCM buffer and never store audio anywhere.
                Arrays.fill(buf, 0.toByte())
                runCatching { record.stop() }
                runCatching { record.release() }
            }
        }
    }

    private fun ensureOfflineTts(context: Context) {
        if (offlineTts != null) return
        offlineTts = TextToSpeech(context.applicationContext) { status ->
            offlineTtsReady = status == TextToSpeech.SUCCESS
            if (offlineTtsReady) {
                offlineTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        micPausedForTts.set(true)
                        _state.value = _state.value.copy(isSpeakingTts = true)
                    }

                    override fun onDone(utteranceId: String?) {
                        scope.launch {
                            delay(250L)
                            micPausedForTts.set(false)
                            _state.value = _state.value.copy(isSpeakingTts = false)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        micPausedForTts.set(false)
                        _state.value = _state.value.copy(isSpeakingTts = false)
                    }
                })
                appContext?.let { refreshSpeakerVoiceAvailability(it) }
            }
        }
    }

    fun refreshSpeakerVoiceAvailability(context: Context) {
        val target = currentTargetLanguage()
        val matchingPiper = findMatchingPiperVoiceId(context, target)
        val matchingAndroidVoice = findMatchingOfflineAndroidVoice(target)

        val (available, desc) = when {
            matchingPiper != null -> true to "Offline Piper (${target.displayName})"
            matchingAndroidVoice != null -> true to "Offline Android TTS (${target.displayName})"
            target == CallTranslateLanguage.ENGLISH && MyVoiceCatalog.isReadyToSpeak(context) ->
                true to "My Voice (${target.displayName})"
            else -> false to "No offline ${target.displayName} voice installed"
        }
        val cur = _state.value
        _state.value = cur.copy(
            speakerVoiceAvailable = available,
            speakerVoiceDescription = desc,
            speakerSwitchEnabled = if (!available) false else cur.speakerSwitchEnabled,
        )
    }

    private fun findMatchingPiperVoiceId(context: Context, target: CallTranslateLanguage): String? {
        return when (target) {
            CallTranslateLanguage.HINDI -> VoiceOutputStore.resolvePreferredHindiVoiceId(context)
            CallTranslateLanguage.ENGLISH -> {
                val activeId = VoiceOutputStore.current(context).activeVoiceId
                val activeSpec = SherpaVoiceCatalog.findSpec(activeId)
                if (activeSpec != null && !activeSpec.isHindi && SherpaVoiceCatalog.isVoiceInstalled(context, activeSpec.id)) {
                    activeSpec.id
                } else {
                    SherpaVoiceCatalog.SUPPORTED_VOICES
                        .firstOrNull { !it.isHindi && SherpaVoiceCatalog.isVoiceInstalled(context, it.id) }
                        ?.id
                }
            }
            else -> null
        }
    }

    private fun findMatchingOfflineAndroidVoice(target: CallTranslateLanguage): android.speech.tts.Voice? {
        val tts = offlineTts ?: return null
        if (!offlineTtsReady) return null
        val voices = runCatching { tts.voices }.getOrNull() ?: return null
        return voices.firstOrNull { v ->
            !v.isNetworkConnectionRequired &&
                v.locale?.language.equals(target.code, ignoreCase = true)
        }
    }

    private fun speakTranslationOffline(text: String, target: CallTranslateLanguage) {
        val ctx = appContext ?: return
        val piperId = findMatchingPiperVoiceId(ctx, target)
        if (piperId != null) {
            speakWithSherpaAndPauseMic(ctx, text, useMyVoice = false, piperId = piperId)
            return
        }
        if (target == CallTranslateLanguage.ENGLISH && MyVoiceCatalog.isReadyToSpeak(ctx)) {
            speakWithSherpaAndPauseMic(ctx, text, useMyVoice = true, piperId = null)
            return
        }
        val androidVoice = findMatchingOfflineAndroidVoice(target)
        val tts = offlineTts
        if (androidVoice != null && tts != null && offlineTtsReady) {
            micPausedForTts.set(true)
            _state.value = _state.value.copy(isSpeakingTts = true)
            scope.launch(Dispatchers.Main) {
                runCatching {
                    tts.voice = androidVoice
                    tts.language = androidVoice.locale ?: Locale(target.code)
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "call_tr_${System.currentTimeMillis()}")
                }.onFailure {
                    micPausedForTts.set(false)
                    _state.value = _state.value.copy(isSpeakingTts = false)
                }
            }
        }
    }

    private fun speakWithSherpaAndPauseMic(
        context: Context,
        text: String,
        useMyVoice: Boolean,
        piperId: String?,
    ) {
        val player = sherpaPlayer ?: SherpaOfflineTtsPlayer(context).also { sherpaPlayer = it }
        micPausedForTts.set(true)
        _state.value = _state.value.copy(isSpeakingTts = true)
        val rate = VoiceOutputStore.current(context).speechRate
        if (useMyVoice) {
            player.speakWithMyVoice(text, rate)
        } else if (piperId != null) {
            player.speak(piperId, text, rate)
        }
        scope.launch {
            delay(350L)
            while (player.isSpeaking.value) {
                delay(120L)
            }
            delay(250L)
            micPausedForTts.set(false)
            _state.value = _state.value.copy(isSpeakingTts = false)
        }
    }

    private fun stopSpeakingTts() {
        micPausedForTts.set(false)
        _state.value = _state.value.copy(isSpeakingTts = false)
        runCatching { sherpaPlayer?.interrupt() }
        runCatching { offlineTts?.stop() }
    }

    private fun stopVoskOnly() {
        voskCollectJob?.cancel()
        voskCollectJob = null
        val old = voskRecognizer
        voskRecognizer = null
        if (old != null) {
            scope.launch { runCatching { old.stop() } }
        }
    }

    private fun stopWhisperOnly() {
        whisperRecognizer?.stop()
    }

    private fun stopActiveRecognizers() {
        stopVoskOnly()
        whisperRecognizer?.stop()
    }

    fun syncPrefs(prefs: CallTranslatePrefs) {
        _state.value = _state.value.copy(
            speakerSwitchEnabled = if (prefs.audioTranslateEnabled) _state.value.speakerSwitchEnabled else false,
        )
    }

    fun openCircularBubbleForIncomingCall(
        context: Context,
        callerLabel: String,
        callSource: String,
    ) {
        val ctx = context.applicationContext
        appContext = ctx
        _state.value = _state.value.copy(
            overlayVisible = true,
            overlayMinimized = true,
            statusNote = "$callerLabel ($callSource) · Tap bubble to translate",
        )
        runCatching {
            LiveCallTranslateOverlay.show(ctx)
        }
    }
}

