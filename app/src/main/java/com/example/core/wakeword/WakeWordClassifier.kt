package com.example.core.wakeword

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class WakeWordTemplate(
    val id: String,
    val frames: List<FloatArray>,
    val durationMs: Int,
)

data class WakeWordMatch(
    val score: Float, // 0f..1f similarity confidence
    val threshold: Float,
    val matched: Boolean,
)

/**
 * Compact, 100% offline on-device keyword-spotting classifier.
 * Compares live Log-Mel spectrogram sequences against the user's enrolled
 * phrase templates using Sakoe-Chiba constrained Dynamic Time Warping (DTW)
 * with duration-ratio gating to reject claps, hums, and unrelated short sounds.
 */
object WakeWordClassifier {

    /**
     * Converts user-facing sensitivity [0f..1f] (0 = strict, 1 = sensitive)
     * into the required similarity confidence threshold [0.58f..0.82f].
     */
    fun thresholdForSensitivity(sensitivity: Float): Float {
        val s = sensitivity.coerceIn(0f, 1f)
        return 0.80f - s * 0.22f
    }

    /**
     * Scores a candidate Log-Mel spectrogram [candidateFrames] against all enrolled
     * [templates]. Returns the best match score in [0f..1f] and whether it exceeds
     * the threshold for [sensitivity].
     */
    fun evaluate(
        candidateFrames: List<FloatArray>,
        templates: List<WakeWordTemplate>,
        sensitivity: Float,
    ): WakeWordMatch {
        val threshold = thresholdForSensitivity(sensitivity)
        if (candidateFrames.size < MelFeatureExtractor.MIN_SPEECH_FRAMES || templates.isEmpty()) {
            return WakeWordMatch(score = 0f, threshold = threshold, matched = false)
        }

        val compactCandidate = MelFeatureExtractor.downsample(candidateFrames, maxFrames = 48)
        var bestScore = 0f

        for (template in templates) {
            if (template.frames.isEmpty()) continue
            val durationRatio = compactCandidate.size.toFloat() / template.frames.size.toFloat()
            if (durationRatio < 0.45f || durationRatio > 2.25f) continue

            val avgDist = constrainedDtwDistance(compactCandidate, template.frames)
            // Map normalized cosine distance [0..2] -> smooth confidence [0..1]
            val score = exp((-avgDist * 2.1f).toDouble()).toFloat().coerceIn(0f, 1f)
            if (score > bestScore) {
                bestScore = score
            }
        }

        return WakeWordMatch(
            score = bestScore,
            threshold = threshold,
            matched = bestScore >= threshold,
        )
    }

    /** Builds a compact [WakeWordTemplate] from raw 16 kHz PCM samples. */
    fun enrollSample(id: String, pcmSamples: ShortArray): WakeWordTemplate? {
        val trimmed = MelFeatureExtractor.trimSilence(pcmSamples)
        val rawFrames = MelFeatureExtractor.extract(trimmed, trim = false) ?: return null
        val compact = MelFeatureExtractor.downsample(rawFrames, maxFrames = 48)
        val durationMs = ((trimmed.size.toFloat() / MelFeatureExtractor.SAMPLE_RATE) * 1000f).toInt()
        return WakeWordTemplate(
            id = id,
            frames = compact,
            durationMs = durationMs.coerceAtLeast(150),
        )
    }

    private fun constrainedDtwDistance(
        a: List<FloatArray>,
        b: List<FloatArray>,
    ): Float {
        val n = a.size
        val m = b.size
        val band = max(8, (max(n, m) * 0.35f).toInt())
        val inf = 1e9f
        var prev = FloatArray(m + 1) { inf }
        var cur = FloatArray(m + 1) { inf }
        prev[0] = 0f

        for (i in 1..n) {
            cur.fill(inf)
            val expectedJ = (i.toFloat() * m / n).toInt()
            val jStart = max(1, expectedJ - band)
            val jEnd = min(m, expectedJ + band)
            val frameA = a[i - 1]
            for (j in jStart..jEnd) {
                val cost = cosineDistance(frameA, b[j - 1])
                val bestPrev = min(prev[j - 1], min(prev[j], cur[j - 1]))
                if (bestPrev < inf * 0.5f) {
                    cur[j] = cost + bestPrev
                }
            }
            val tmp = prev
            prev = cur
            cur = tmp
        }

        val total = prev[m]
        if (total >= inf * 0.5f) return 2f
        return total / (n + m).coerceAtLeast(1) * 2f
    }

    private fun cosineDistance(a: FloatArray, b: FloatArray): Float {
        val len = min(a.size, b.size)
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in 0 until len) {
            val av = a[i]
            val bv = b[i]
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt((normA * normB).toDouble()).toFloat()
        if (denom < 1e-6f) return 1f
        val sim = (dot / denom).coerceIn(-1f, 1f)
        return abs(1f - sim)
    }
}
