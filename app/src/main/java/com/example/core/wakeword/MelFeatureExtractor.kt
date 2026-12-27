package com.example.core.wakeword

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Compact speaker voice-frequency fingerprint extracted from voiced speech frames.
 * Used to protect wake-word triggers so other people with different voice pitch
 * or timbre cannot wake the app using the same command.
 */
data class VoiceProfile(
    val fundamentalHz: Float,
    val spectralCentroidHz: Float,
)

/**
 * Pure-Kotlin, zero-dependency, 100% offline speech feature extractor for
 * Hello Edge-style keyword spotting.
 *
 * Pipeline (16 kHz mono PCM):
 *  1. RMS energy / silence gate (skips DSP work during quiet periods)
 *  2. Auto-gain amplification (boosts quiet bottom-mic speech safely up to +18 dB)
 *  3. Pre-emphasis (0.97) + Hamming window
 *  4. 256-point Radix-2 FFT (16 ms window, 160-sample / 10 ms hop)
 *  5. 20 triangular Log-Mel filterbank bands (80 Hz .. 7600 Hz)
 *  6. Per-clip cepstral mean normalization (volume / mic robustness)
 *  7. Autocorrelation F0 pitch & spectral centroid extraction (speaker voice lock)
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
    private const val PITCH_FRAME_SIZE = 512 // 32 ms window for accurate F0 down to 75 Hz
    private const val PITCH_MIN_HZ = 75f
    private const val PITCH_MAX_HZ = 400f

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

    /**
     * Automatically amplifies quiet speech (common with bottom-mounted phone mics)
     * to a healthy [targetPeak] while capping gain at [maxGain] (default 8x ≈ +18 dB)
     * so pure silence isn't turned into loud hiss and loud speech never clips.
     */
    fun amplifyAndNormalize(
        samples: ShortArray,
        targetPeak: Float = 0.85f,
        maxGain: Float = 8.0f,
    ): ShortArray {
        if (samples.isEmpty()) return samples
        var peak = 0f
        for (s in samples) {
            val a = abs(s.toInt()) / 32768f
            if (a > peak) peak = a
        }
        // Ignore pure room silence so background floor isn't boosted into fake speech
        if (peak < 0.004f) return samples
        val gain = (targetPeak / peak).coerceIn(1f, maxGain)
        if (gain <= 1.05f) return samples

        return ShortArray(samples.size) { i ->
            val boosted = (samples[i] * gain).toInt().coerceIn(-32767, 32767)
            boosted.toShort()
        }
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
        if (frameRms.isEmpty() || maxRms < 0.006f) return ShortArray(0)
        val threshold = (maxRms * energyRatio).coerceAtLeast(0.004f)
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
    fun extract(samples: ShortArray, trim: Boolean = true, autoAmplify: Boolean = false): List<FloatArray>? {
        val boosted = if (autoAmplify) amplifyAndNormalize(samples) else samples
        val working = if (trim) trimSilence(boosted) else boosted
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
     * Estimates the speaker's median fundamental vocal frequency (F0, 75..400 Hz)
     * via normalized autocorrelation on voiced frames, plus average spectral centroid (Hz).
     * Used as a voiceprint guard so another person with a different voice frequency
     * cannot trigger the wake word.
     */
    fun estimateVoiceProfile(samples: ShortArray): VoiceProfile? {
        if (samples.size < PITCH_FRAME_SIZE) return null
        val minLag = (SAMPLE_RATE / PITCH_MAX_HZ).toInt().coerceAtLeast(1) // ~40
        val maxLag = (SAMPLE_RATE / PITCH_MIN_HZ).toInt().coerceAtMost(PITCH_FRAME_SIZE / 2) // ~213
        val pitchEstimates = ArrayList<Float>()
        val centroids = ArrayList<Float>()

        val real = FloatArray(FRAME_SIZE)
        val imag = FloatArray(FRAME_SIZE)
        val hop = 240 // 15 ms hop keeps computation fast on device
        var pos = 0
        var frameCount = 0
        while (pos + PITCH_FRAME_SIZE <= samples.size && frameCount < 80) {
            val rms = computeRms(samples, pos, PITCH_FRAME_SIZE)
            if (rms >= 0.025f) {
                // Zero-mean energy for normalized autocorrelation
                var mean = 0.0
                for (i in 0 until PITCH_FRAME_SIZE) {
                    mean += samples[pos + i] / 32768.0
                }
                mean /= PITCH_FRAME_SIZE

                var energy0 = 0.0
                for (i in 0 until PITCH_FRAME_SIZE) {
                    val v = samples[pos + i] / 32768.0 - mean
                    energy0 += v * v
                }

                if (energy0 > 1e-5) {
                    var bestLag = -1
                    var bestCorr = 0.0
                    for (lag in minLag..maxLag) {
                        var sum = 0.0
                        val limit = PITCH_FRAME_SIZE - lag
                        for (i in 0 until limit) {
                            val a = samples[pos + i] / 32768.0 - mean
                            val b = samples[pos + i + lag] / 32768.0 - mean
                            sum += a * b
                        }
                        val corr = sum / energy0
                        if (corr > bestCorr) {
                            bestCorr = corr
                            bestLag = lag
                        }
                    }
                    if (bestLag > 0 && bestCorr >= 0.36) {
                        pitchEstimates.add(SAMPLE_RATE.toFloat() / bestLag.toFloat())
                    }
                }

                // Spectral centroid on center 256-sample window
                for (n in 0 until FRAME_SIZE) {
                    val s = samples[pos + n] / 32768f
                    real[n] = s * hammingWindow[n]
                    imag[n] = 0f
                }
                fft256(real, imag)
                var weightedSum = 0.0
                var magSum = 0.0
                val binHz = SAMPLE_RATE.toDouble() / FRAME_SIZE
                for (k in 1..FRAME_SIZE / 2) {
                    val mag = sqrt((real[k] * real[k] + imag[k] * imag[k]).toDouble())
                    weightedSum += mag * (k * binHz)
                    magSum += mag
                }
                if (magSum > 1e-4) {
                    centroids.add((weightedSum / magSum).toFloat())
                }
            }
            pos += hop
            frameCount++
        }

        val medianPitch = if (pitchEstimates.isNotEmpty()) medianOf(pitchEstimates) else 0f
        val medianCentroid = if (centroids.isNotEmpty()) medianOf(centroids) else 0f
        if (medianPitch <= 0f && medianCentroid <= 0f) return null
        return VoiceProfile(
            fundamentalHz = medianPitch,
            spectralCentroidHz = medianCentroid,
        )
    }

    private fun medianOf(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) * 0.5f else sorted[mid]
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
