package com.example.core.wakeword

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin, zero-dependency, 100% offline speech feature extractor for
 * Hello Edge-style keyword spotting.
 *
 * Pipeline (16 kHz mono PCM):
 *  1. RMS energy / silence gate (skips DSP work during quiet periods)
 *  2. Pre-emphasis (0.97) + Hamming window
 *  3. 256-point Radix-2 FFT (16 ms window, 160-sample / 10 ms hop)
 *  4. 20 triangular Log-Mel filterbank bands (80 Hz .. 7600 Hz)
 *  5. Per-clip cepstral mean normalization (volume / mic robustness)
 */
object MelFeatureExtractor {

    const val SAMPLE_RATE = 16_000
    const val FRAME_SIZE = 256
    const val HOP_SIZE = 160 // 10 ms hop
    const val NUM_MEL_BANDS = 20
    const val MIN_SPEECH_FRAMES = 14 // ~140 ms
    const val MAX_SPEECH_FRAMES = 140 // ~1.4 s

    private const val PRE_EMPHASIS = 0.97f
    private const val MIN_FREQ_HZ = 80.0
    private const val MAX_FREQ_HZ = 7600.0

    private val hammingWindow: FloatArray = FloatArray(FRAME_SIZE) { n ->
        (0.54 - 0.46 * cos(2.0 * PI * n / (FRAME_SIZE - 1))).toFloat()
    }

    private val melFilterbank: Array<FloatArray> = buildMelFilterbank(
        numBands = NUM_MEL_BANDS,
        fftSize = FRAME_SIZE,
        sampleRate = SAMPLE_RATE,
        minFreq = MIN_FREQ_HZ,
        maxFreq = MAX_FREQ_HZ,
    )

    private val cosTable: FloatArray = FloatArray(FRAME_SIZE / 2) { k ->
        cos(-2.0 * PI * k / FRAME_SIZE).toFloat()
    }
    private val sinTable: FloatArray = FloatArray(FRAME_SIZE / 2) { k ->
        sin(-2.0 * PI * k / FRAME_SIZE).toFloat()
    }

    /** Normalized RMS loudness in [0f, 1f] used for the ultra-low-power silence gate. */
    fun computeRms(pcm16: ShortArray, offset: Int = 0, length: Int = pcm16.size - offset): Float {
        if (length <= 0) return 0f
        var sumSq = 0.0
        val end = (offset + length).coerceAtMost(pcm16.size)
        val count = end - offset
        for (i in offset until end) {
            val s = pcm16[i] / 32768.0
            sumSq += s * s
        }
        return sqrt(sumSq / count.coerceAtLeast(1)).toFloat()
    }

    /** Converts little-endian PCM16 bytes to normalized ShortArray. */
    fun bytesToShorts(pcmBytes: ByteArray): ShortArray {
        val count = pcmBytes.size / 2
        val out = ShortArray(count)
        var i = 0
        while (i < count) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
            i++
        }
        return out
    }

    /**
     * Trims leading & trailing silence from [samples] using frame RMS energy,
     * keeping a tiny 40 ms margin so consonants aren't clipped.
     */
    fun trimSilence(samples: ShortArray, energyRatio: Float = 0.14f): ShortArray {
        if (samples.size < FRAME_SIZE * 2) return samples
        val frameRms = ArrayList<Float>(samples.size / HOP_SIZE)
        var maxRms = 0f
        var pos = 0
        while (pos + FRAME_SIZE <= samples.size) {
            val r = computeRms(samples, pos, FRAME_SIZE)
            frameRms.add(r)
            if (r > maxRms) maxRms = r
            pos += HOP_SIZE
        }
        if (frameRms.isEmpty() || maxRms < 0.012f) return ShortArray(0)
        val threshold = (maxRms * energyRatio).coerceAtLeast(0.008f)
        val first = frameRms.indexOfFirst { it >= threshold }
        val last = frameRms.indexOfLast { it >= threshold }
        if (first < 0 || last <= first) return ShortArray(0)
        val padFrames = 4 // ~40 ms margin
        val startSample = ((first - padFrames).coerceAtLeast(0)) * HOP_SIZE
        val endSample = ((last + padFrames) * HOP_SIZE + FRAME_SIZE).coerceAtMost(samples.size)
        return if (endSample > startSample) samples.copyOfRange(startSample, endSample) else ShortArray(0)
    }

    /**
     * Extracts per-frame Log-Mel spectrogram features from 16 kHz PCM samples.
     * Applies per-band mean normalization so templates match across volume levels.
     * Returns null if there isn't enough speech energy.
     */
    fun extract(samples: ShortArray, trim: Boolean = true): List<FloatArray>? {
        val working = if (trim) trimSilence(samples) else samples
        if (working.size < FRAME_SIZE + HOP_SIZE * 4) return null

        val frames = ArrayList<FloatArray>()
        val real = FloatArray(FRAME_SIZE)
        val imag = FloatArray(FRAME_SIZE)
        val power = FloatArray(FRAME_SIZE / 2 + 1)

        var pos = 0
        while (pos + FRAME_SIZE <= working.size && frames.size < MAX_SPEECH_FRAMES) {
            // Pre-emphasis + Hamming window
            var prev = working[pos] / 32768f
            real[0] = prev * hammingWindow[0]
            imag[0] = 0f
            for (n in 1 until FRAME_SIZE) {
                val cur = working[pos + n] / 32768f
                real[n] = (cur - PRE_EMPHASIS * prev) * hammingWindow[n]
                imag[n] = 0f
                prev = cur
            }

            fft256(real, imag)

            for (k in 0..FRAME_SIZE / 2) {
                power[k] = real[k] * real[k] + imag[k] * imag[k]
            }

            val melFrame = FloatArray(NUM_MEL_BANDS)
            for (m in 0 until NUM_MEL_BANDS) {
                val weights = melFilterbank[m]
                var sum = 0f
                for (k in weights.indices) {
                    val w = weights[k]
                    if (w > 0f) sum += power[k] * w
                }
                melFrame[m] = ln((sum + 1e-6f).toDouble()).toFloat()
            }
            frames.add(melFrame)
            pos += HOP_SIZE
        }

        if (frames.size < MIN_SPEECH_FRAMES) return null
        return normalizeFrames(frames)
    }

    /**
     * Subsamples frames to [maxFrames] for compact storage and fast DTW comparison.
     */
    fun downsample(frames: List<FloatArray>, maxFrames: Int = 48): List<FloatArray> {
        if (frames.size <= maxFrames || maxFrames <= 0) return frames
        return List(maxFrames) { i ->
            val srcIdx = ((i.toFloat() / (maxFrames - 1).coerceAtLeast(1)) * (frames.size - 1))
                .toInt()
                .coerceIn(0, frames.lastIndex)
            frames[srcIdx].copyOf()
        }
    }

    /** Returns normalized [0f..1f] matrix copy suitable for spectrogram heatmap UI rendering. */
    fun toHeatmap(frames: List<FloatArray>): List<FloatArray> {
        if (frames.isEmpty()) return emptyList()
        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        for (f in frames) {
            for (v in f) {
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }
        val span = (maxV - minV).coerceAtLeast(1e-4f)
        return frames.map { f -> FloatArray(f.size) { i -> ((f[i] - minV) / span).coerceIn(0f, 1f) } }
    }

    /** Cepstral mean & unit-variance normalization across the clip (volume/mic invariant). */
    private fun normalizeFrames(frames: List<FloatArray>): List<FloatArray> {
        val count = frames.size.toFloat()
        val mean = FloatArray(NUM_MEL_BANDS)
        for (f in frames) {
            for (m in 0 until NUM_MEL_BANDS) mean[m] += f[m]
        }
        for (m in 0 until NUM_MEL_BANDS) mean[m] /= count

        val variance = FloatArray(NUM_MEL_BANDS)
        for (f in frames) {
            for (m in 0 until NUM_MEL_BANDS) {
                val d = f[m] - mean[m]
                variance[m] += d * d
            }
        }
        val std = FloatArray(NUM_MEL_BANDS) { m ->
            sqrt((variance[m] / count).toDouble()).toFloat().coerceAtLeast(0.15f)
        }

        return frames.map { f ->
            FloatArray(NUM_MEL_BANDS) { m -> (f[m] - mean[m]) / std[m] }
        }
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
    private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    private fun buildMelFilterbank(
        numBands: Int,
        fftSize: Int,
        sampleRate: Int,
        minFreq: Double,
        maxFreq: Double,
    ): Array<FloatArray> {
        val melMin = hzToMel(minFreq)
        val melMax = hzToMel(maxFreq)
        val bins = IntArray(numBands + 2) { i ->
            val mel = melMin + (melMax - melMin) * i / (numBands + 1)
            val hz = melToHz(mel)
            (((fftSize + 1) * hz) / sampleRate).toInt().coerceIn(0, fftSize / 2)
        }
        return Array(numBands) { m ->
            val filter = FloatArray(fftSize / 2 + 1)
            val left = bins[m]
            val center = bins[m + 1]
            val right = bins[m + 2]
            if (center > left) {
                for (k in left until center) {
                    filter[k] = (k - left).toFloat() / (center - left)
                }
            }
            if (right > center) {
                for (k in center..right.coerceAtMost(fftSize / 2)) {
                    filter[k] = (right - k).toFloat() / (right - center)
                }
            }
            filter
        }
    }

    /** In-place iterative Radix-2 Cooley-Tukey FFT for FRAME_SIZE = 256. */
    private fun fft256(real: FloatArray, imag: FloatArray) {
        val n = FRAME_SIZE
        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }
        // Butterfly stages
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val step = n / len
            var start = 0
            while (start < n) {
                var k = 0
                for (i in 0 until half) {
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val idx1 = start + i
                    val idx2 = idx1 + half
                    val tr = wr * real[idx2] - wi * imag[idx2]
                    val ti = wr * imag[idx2] + wi * real[idx2]
                    real[idx2] = real[idx1] - tr
                    imag[idx2] = imag[idx1] - ti
                    real[idx1] += tr
                    imag[idx1] += ti
                    k += step
                }
                start += len
            }
            len = len shl 1
        }
    }
}
