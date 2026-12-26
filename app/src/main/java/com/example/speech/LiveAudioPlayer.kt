package com.example.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Streams 24 kHz 16-bit mono PCM audio responses from Gemini Live via [AudioTrack].
 *
 * Uses [AudioAttributes.USAGE_VOICE_COMMUNICATION] so Android's hardware Acoustic Echo
 * Canceler receives the proper playback reference signal, and tracks active playback
 * timing/RMS for software echo gating on devices without hardware AEC.
 */
class LiveAudioPlayer(
    private val sampleRate: Int = 24_000,
) {
    @Volatile
    private var writeJob: Job? = null
    @Volatile
    private var queue: Channel<ByteArray> = Channel(capacity = Channel.UNLIMITED)
    private val flushRequested = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val lastAudioActiveMs = AtomicLong(0L)
    @Volatile
    private var latestOutputRms: Float = 0f

    fun isActivelySpeaking(tailMs: Long = EchoGuard.ECHO_TAIL_MS): Boolean {
        if (stopped.get() || flushRequested.get()) return false
        val last = lastAudioActiveMs.get()
        if (last == 0L) return false
        return (SystemClock.elapsedRealtime() - last) <= tailMs
    }

    fun recentOutputRms(): Float = if (isActivelySpeaking()) latestOutputRms else 0f

    fun start(scope: CoroutineScope) {
        if (writeJob?.isActive == true && !stopped.get()) return
        stopped.set(false)
        flushRequested.set(false)
        lastAudioActiveMs.set(0L)
        latestOutputRms = 0f
        val activeQueue = Channel<ByteArray>(capacity = Channel.UNLIMITED)
        queue = activeQueue

        writeJob = scope.launch(Dispatchers.IO) {
            val minBuf = runCatching {
                AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
            }.getOrDefault(0).coerceAtLeast(4096)

            val audioTrack = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(minBuf * 2)
                    .build()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to construct AudioTrack", e)
                return@launch
            }

            if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
                Log.e(TAG, "AudioTrack failed to initialize (state=${audioTrack.state})")
                runCatching { audioTrack.release() }
                return@launch
            }

            try {
                runCatching { audioTrack.play() }
                    .onFailure { Log.e(TAG, "AudioTrack.play() failed", it) }

                while (isActive && !stopped.get()) {
                    if (flushRequested.compareAndSet(true, false)) {
                        lastAudioActiveMs.set(0L)
                        latestOutputRms = 0f
                        runCatching {
                            audioTrack.pause()
                            audioTrack.flush()
                            audioTrack.play()
                        }
                    }

                    val chunk = activeQueue.receiveCatching().getOrNull() ?: break
                    if (flushRequested.get()) continue

                    latestOutputRms = estimateRmsFast(chunk)
                    lastAudioActiveMs.set(SystemClock.elapsedRealtime())

                    var offset = 0
                    while (offset < chunk.size && isActive && !stopped.get()) {
                        if (flushRequested.get()) break
                        val written = audioTrack.write(
                            chunk,
                            offset,
                            chunk.size - offset,
                            AudioTrack.WRITE_NON_BLOCKING,
                        )
                        when {
                            written > 0 -> {
                                offset += written
                                lastAudioActiveMs.set(SystemClock.elapsedRealtime())
                            }
                            written == 0 -> delay(10L)
                            else -> {
                                Log.w(TAG, "AudioTrack.write returned error code $written")
                                break
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal teardown
            } catch (e: Exception) {
                Log.e(TAG, "Audio playback loop error", e)
            } finally {
                lastAudioActiveMs.set(0L)
                latestOutputRms = 0f
                runCatching { audioTrack.pause() }
                runCatching { audioTrack.flush() }
                runCatching { audioTrack.stop() }
                runCatching { audioTrack.release() }
            }
        }
    }

    fun enqueue(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty() || stopped.get()) return
        flushRequested.set(false)
        latestOutputRms = maxOf(latestOutputRms * 0.5f, estimateRmsFast(pcmBytes))
        lastAudioActiveMs.set(SystemClock.elapsedRealtime())
        queue.trySend(pcmBytes)
    }

    /** Non-blocking barge-in: drops queued audio and asks the IO owner coroutine to flush. */
    fun interrupt() {
        flushRequested.set(true)
        lastAudioActiveMs.set(0L)
        latestOutputRms = 0f
        while (queue.tryReceive().isSuccess) {
            // drain buffered chunks
        }
    }

    /** Non-blocking stop: signals and cancels the IO owner coroutine which releases AudioTrack. */
    fun stop() {
        stopped.set(true)
        flushRequested.set(true)
        lastAudioActiveMs.set(0L)
        latestOutputRms = 0f
        queue.close()
        writeJob?.cancel()
        writeJob = null
    }

    private fun estimateRmsFast(pcm16: ByteArray): Float {
        if (pcm16.size < 2) return 0f
        val shorts = ByteBuffer.wrap(pcm16).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val count = shorts.remaining()
        if (count == 0) return 0f
        val step = (count / 64).coerceAtLeast(1)
        var sumSq = 0.0
        var sampled = 0
        var i = 0
        while (i < count) {
            val s = shorts.get(i) / 32768.0
            sumSq += s * s
            sampled++
            i += step
        }
        val rms = sqrt(sumSq / sampled.coerceAtLeast(1))
        return (rms * 4.5).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "LiveAudioPlayer"
    }
}
