package com.example.core.wakeword

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Records a short offline 16 kHz mono PCM clip on [Dispatchers.IO]
 * for enrolling or testing a custom wake-word phrase.
 */
object WakeWordRecorder {

    const val DEFAULT_DURATION_MS = 1800

    @SuppressLint("MissingPermission")
    suspend fun recordClip(
        durationMs: Int = DEFAULT_DURATION_MS,
        onLevel: (Float) -> Unit = {},
    ): ShortArray? = withContext(Dispatchers.IO) {
        val sampleRate = MelFeatureExtractor.SAMPLE_RATE
        val targetSamples = (sampleRate * (durationMs / 1000f)).toInt().coerceAtLeast(sampleRate / 2)
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return@withContext null

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 4096),
            )
        } catch (_: Exception) {
            return@withContext null
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            return@withContext null
        }

        val out = ShortArray(targetSamples)
        var written = 0
        val buf = ShortArray(1600) // 100 ms
        try {
            record.startRecording()
            while (written < targetSamples) {
                val want = minOf(buf.size, targetSamples - written)
                val read = record.read(buf, 0, want)
                if (read > 0) {
                    System.arraycopy(buf, 0, out, written, read)
                    written += read
                    val rms = MelFeatureExtractor.computeRms(buf, 0, read)
                    onLevel((rms * 4.5f).coerceIn(0f, 1f))
                } else if (read < 0) {
                    break
                }
            }
        } catch (_: Exception) {
            return@withContext null
        } finally {
            onLevel(0f)
            runCatching { record.stop() }
            runCatching { record.release() }
        }
        if (written < sampleRate / 4) null else out.copyOf(written)
    }
}
