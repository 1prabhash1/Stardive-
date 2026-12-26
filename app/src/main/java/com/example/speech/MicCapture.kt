package com.example.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono PCM16 audio and emits normalized RMS levels (0..1).
 *
 * Uses [MediaRecorder.AudioSource.VOICE_COMMUNICATION] plus hardware [AcousticEchoCanceler]
 * and [NoiseSuppressor] when available so assistant speaker output is not re-captured as input.
 * All [AudioRecord] creation, reading, stopping, and releasing happen exclusively on
 * [Dispatchers.IO] inside a single owner coroutine so [stop] can never deadlock the main thread.
 */
class MicCapture(
    private val sampleRate: Int = 16_000,
    private val useVoiceCommunicationSource: Boolean = true,
    private val onPcm: (ByteArray) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val shouldSuppressChunk: (micRms: Float, hasHardwareAec: Boolean) -> Boolean = { _, _ -> false },
) {
    private val running = AtomicBoolean(false)
    @Volatile
    private var captureJob: Job? = null
    @Volatile
    var hasHardwareAec: Boolean = false
        private set

    @SuppressLint("MissingPermission")
    suspend fun start(scope: CoroutineScope): Boolean = withContext(Dispatchers.IO) {
        if (captureJob?.isActive == true && running.get()) return@withContext true
        stop()

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            Log.e(TAG, "Invalid AudioRecord min buffer size: $minBuf")
            return@withContext false
        }
        val bufferSize = maxOf(minBuf * 2, 4096)

        val audioSource = if (useVoiceCommunicationSource) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }

        val audioRecord = createAudioRecord(audioSource, bufferSize)
            ?: if (useVoiceCommunicationSource) {
                Log.w(TAG, "VOICE_COMMUNICATION unavailable; falling back to VOICE_RECOGNITION")
                createAudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferSize)
            } else {
                null
            }
            ?: return@withContext false

        val aec = attachEchoCanceler(audioRecord.audioSessionId)
        val ns = attachNoiseSuppressor(audioRecord.audioSessionId)
        hasHardwareAec = aec?.enabled == true
        Log.d(TAG, "Mic initialized (source=$audioSource, aec=$hasHardwareAec, ns=${ns?.enabled == true})")

        val started = runCatching {
            audioRecord.startRecording()
            true
        }.getOrElse { e ->
            Log.e(TAG, "AudioRecord.startRecording() failed", e)
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { audioRecord.release() }
            hasHardwareAec = false
            false
        }
        if (!started) return@withContext false

        running.set(true)
        captureJob = scope.launch(Dispatchers.IO) {
            val chunk = ByteArray(3200) // ~100ms at 16kHz PCM16
            try {
                while (isActive && running.get()) {
                    val read = audioRecord.read(chunk, 0, chunk.size, AudioRecord.READ_NON_BLOCKING)
                    when {
                        read > 0 -> {
                            val data = if (read == chunk.size) chunk.copyOf() else chunk.copyOf(read)
                            val rms = computeRmsLevel(data)
                            if (shouldSuppressChunk(rms, hasHardwareAec)) {
                                onLevel(0f)
                            } else {
                                onLevel(rms)
                                onPcm(data)
                            }
                        }
                        read == 0 -> delay(15L)
                        else -> {
                            Log.w(TAG, "AudioRecord.read returned error code $read; stopping capture")
                            break
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal teardown
            } catch (e: Exception) {
                Log.e(TAG, "Mic capture loop error", e)
            } finally {
                running.set(false)
                hasHardwareAec = false
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                onLevel(0f)
            }
        }
        true
    }

    /** Non-blocking stop; the owner IO coroutine stops and releases [AudioRecord] and effects. */
    fun stop() {
        running.set(false)
        hasHardwareAec = false
        captureJob?.cancel()
        captureJob = null
        onLevel(0f)
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(source: Int, bufferSize: Int): AudioRecord? {
        val record = try {
            AudioRecord(
                source,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to construct AudioRecord for source=$source", e)
            return null
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord failed to initialize (source=$source, state=${record.state})")
            runCatching { record.release() }
            return null
        }
        return record
    }

    private fun attachEchoCanceler(sessionId: Int): AcousticEchoCanceler? {
        if (!AcousticEchoCanceler.isAvailable()) return null
        return runCatching {
            AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
        }.onFailure { e ->
            Log.w(TAG, "Failed to attach AcousticEchoCanceler", e)
        }.getOrNull()
    }

    private fun attachNoiseSuppressor(sessionId: Int): NoiseSuppressor? {
        if (!NoiseSuppressor.isAvailable()) return null
        return runCatching {
            NoiseSuppressor.create(sessionId)?.apply { enabled = true }
        }.onFailure { e ->
            Log.w(TAG, "Failed to attach NoiseSuppressor", e)
        }.getOrNull()
    }

    private fun computeRmsLevel(pcm16: ByteArray): Float {
        if (pcm16.size < 2) return 0f
        val shorts = ByteBuffer.wrap(pcm16).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var sumSq = 0.0
        val count = shorts.remaining()
        while (shorts.hasRemaining()) {
            val sample = shorts.get() / 32768.0
            sumSq += sample * sample
        }
        val rms = sqrt(sumSq / count.coerceAtLeast(1))
        return (rms * 4.5).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "MicCapture"
    }
}
