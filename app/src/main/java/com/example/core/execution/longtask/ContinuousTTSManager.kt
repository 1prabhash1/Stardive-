package com.example.core.execution.longtask

import com.example.speech.AndroidTtsSpeaker
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Default [TtsPlaybackEngine] adapter wrapping the existing [AndroidTtsSpeaker]
 * so TTS voices/models are reused with zero duplication.
 */
class AndroidTtsPlaybackAdapter(
    private val speaker: AndroidTtsSpeaker,
) : TtsPlaybackEngine {
    override fun play(
        chunk: ReadingChunk,
        onStarted: () -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit,
    ) {
        speaker.speakWithCallback(
            text = chunk.text,
            onStarted = onStarted,
            onCompleted = onCompleted,
            onError = onError,
        )
    }

    override fun pause() = speaker.interrupt()
    override fun stop() = speaker.interrupt()
}

/**
 * Sequential continuous TTS playback manager:
 * - Prevents overlapping playback sessions.
 * - Pre-prepares the next chunk while the current chunk plays.
 * - Waits strictly for the actual playback completion callback before advancing.
 */
class ContinuousTTSManager(
    private val engine: TtsPlaybackEngine,
) {
    private val playingSession = AtomicBoolean(false)

    data class PlaybackResult(
        val started: Boolean,
        val completed: Boolean,
        val error: String? = null,
    )

    fun isPlaying(): Boolean = playingSession.get()

    fun prepareNext(chunk: ReadingChunk?) {
        if (chunk != null) {
            runCatching { engine.prepare(chunk) }
        }
    }

    /**
     * Plays a single [chunk] sequentially and returns ONLY when playback completes,
     * errors, or is cancelled.
     */
    suspend fun playChunkAndAwait(
        chunk: ReadingChunk,
        nextChunkToPrepare: ReadingChunk? = null,
        onStarted: () -> Unit = {},
    ): PlaybackResult {
        if (!playingSession.compareAndSet(false, true)) {
            return PlaybackResult(
                started = false,
                completed = false,
                error = "Another TTS playback session is already active.",
            )
        }
        return try {
            suspendCancellableCoroutine { cont ->
                var startedFlag = false
                val resumed = AtomicBoolean(false)
                fun finish(result: PlaybackResult) {
                    if (resumed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(result)
                    }
                }
                cont.invokeOnCancellation {
                    runCatching { engine.stop() }
                }
                // Pre-prepare next chunk while current chunk plays for low-gap transitions.
                prepareNext(nextChunkToPrepare)
                engine.play(
                    chunk = chunk,
                    onStarted = {
                        startedFlag = true
                        onStarted()
                    },
                    onCompleted = {
                        finish(PlaybackResult(started = startedFlag || true, completed = true))
                    },
                    onError = { err ->
                        finish(PlaybackResult(started = startedFlag, completed = false, error = err))
                    },
                )
            }
        } finally {
            playingSession.set(false)
        }
    }

    fun pause() {
        runCatching { engine.pause() }
        playingSession.set(false)
    }

    fun stop() {
        runCatching { engine.stop() }
        playingSession.set(false)
    }

    fun release() {
        runCatching { engine.release() }
        playingSession.set(false)
    }
}
