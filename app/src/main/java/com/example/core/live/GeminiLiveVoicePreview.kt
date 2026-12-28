package com.example.core.live

import com.example.speech.LiveAudioPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

enum class GeminiVoicePreviewStatus {
    IDLE,
    CONNECTING,
    PLAYING,
    ERROR,
}

data class GeminiVoicePreviewState(
    val status: GeminiVoicePreviewStatus = GeminiVoicePreviewStatus.IDLE,
    val activeVoiceName: String? = null,
    val errorMessage: String? = null,
)

/**
 * Real one-shot voice preview player for Gemini Live prebuilt voices.
 * Opens the user's configured live transport (Firebase AI Logic, direct API key, or backend relay),
 * requests a short spoken greeting using the selected voice, streams PCM via [LiveAudioPlayer],
 * and closes the connection cleanly right after the turn completes or when stopped.
 */
class GeminiLiveVoicePreview(
    private val transportFactory: (CoroutineScope) -> LiveTransport?,
    private val modelIdProvider: () -> String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var activeTransport: LiveTransport? = null
    private var activePlayer: LiveAudioPlayer? = null

    private val _state = MutableStateFlow(GeminiVoicePreviewState())
    val state: StateFlow<GeminiVoicePreviewState> = _state.asStateFlow()

    fun preview(voiceName: String) {
        stop()
        val cleanVoice = voiceName.trim().ifBlank { "Puck" }
        _state.value = GeminiVoicePreviewState(
            status = GeminiVoicePreviewStatus.CONNECTING,
            activeVoiceName = cleanVoice,
        )

        activeJob = scope.launch {
            val transport = transportFactory(this)
            if (transport == null) {
                _state.value = GeminiVoicePreviewState(
                    status = GeminiVoicePreviewStatus.ERROR,
                    activeVoiceName = cleanVoice,
                    errorMessage = "Configure Gemini Live (Firebase, API key, or backend relay) to preview voices.",
                )
                return@launch
            }
            activeTransport = transport
            val player = LiveAudioPlayer()
            activePlayer = player
            player.start(this)

            var receivedAudio = false
            val collectJob = launch {
                transport.events.collect { event ->
                    when (event) {
                        is LiveServerEvent.AudioChunk -> {
                            if (!receivedAudio) {
                                receivedAudio = true
                                _state.value = GeminiVoicePreviewState(
                                    status = GeminiVoicePreviewStatus.PLAYING,
                                    activeVoiceName = cleanVoice,
                                )
                            }
                            player.enqueue(event.pcmBytes)
                        }
                        is LiveServerEvent.TurnComplete -> {
                            var waited = 0L
                            while (player.isActivelySpeaking() && waited < 2500L) {
                                kotlinx.coroutines.delay(100L)
                                waited += 100L
                            }
                            _state.value = GeminiVoicePreviewState(status = GeminiVoicePreviewStatus.IDLE)
                            transport.close()
                            throw CancellationException("Preview complete")
                        }
                        is LiveServerEvent.Error -> {
                            _state.value = GeminiVoicePreviewState(
                                status = GeminiVoicePreviewStatus.ERROR,
                                activeVoiceName = cleanVoice,
                                errorMessage = event.message,
                            )
                            transport.close()
                            throw CancellationException("Preview error")
                        }
                        else -> Unit
                    }
                }
            }

            try {
                withTimeout(20_000L) {
                    transport.connect(
                        LiveSetupConfig(
                            model = modelIdProvider().ifBlank { GEMINI_4_LIVE_MODEL },
                            systemInstruction = "You are a voice preview. Repeat the user's greeting aloud verbatim in a natural tone. Do not call any tools.",
                            voiceName = cleanVoice,
                        ),
                    )
                    transport.sendText(
                        "Say aloud: \"Hello, this is Stardive speaking with the $cleanVoice voice.\"",
                    )
                    collectJob.join()
                }
            } catch (_: CancellationException) {
                // User pressed Stop or navigated away.
            } catch (t: Throwable) {
                _state.value = GeminiVoicePreviewState(
                    status = GeminiVoicePreviewStatus.ERROR,
                    activeVoiceName = cleanVoice,
                    errorMessage = t.localizedMessage ?: "Couldn't preview Gemini Live voice.",
                )
            } finally {
                collectJob.cancel()
                runCatching { player.stop() }
                runCatching { transport.close() }
                if (activeTransport === transport) activeTransport = null
                if (activePlayer === player) activePlayer = null
                if (_state.value.status != GeminiVoicePreviewStatus.ERROR) {
                    _state.value = GeminiVoicePreviewState(status = GeminiVoicePreviewStatus.IDLE)
                }
            }
        }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        activePlayer?.let { runCatching { it.stop() } }
        activePlayer = null
        activeTransport?.let { t ->
            scope.launch { runCatching { t.close() } }
        }
        activeTransport = null
        _state.value = GeminiVoicePreviewState(status = GeminiVoicePreviewStatus.IDLE)
    }

    fun shutdown() {
        stop()
        scope.cancel()
    }
}
