package com.example.core.wakeword

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class WakeWordTemplate(
    val id: String,
    val frames: List<FloatArray>,
    val durationMs: Int,
    /** Enrolled speaker median fundamental pitch in Hz (0f if unavailable). */
    val fundamentalHz: Float = 0f,
    /** Enrolled speaker median spectral centroid in Hz (0f if unavailable). */
    val spectralCentroidHz: Float = 0f,
)

data class WakeWordMatch(
    val score: Float, // 0f..1f phrase similarity confidence
    val threshold: Float,
    val matched: Boolean,
    val voiceMatch: Boolean = true,
    val pitchHz: Float = 0f,
    val referencePitchHz: Float = 0f,
    val pitchDiffSemitones: Float = 0f,
    val blockedReason: String? = null,
)

/**
 * Compact, 100% offline on-device keyword-spotting classifier with optional
 * speaker voice-frequency protection.
 *
 * Compares live Log-Mel spectrogram sequences against enrolled templates using
 * Sakoe-Chiba constrained Dynamic Time Warping (DTW), and when [voiceLockEnabled]
 * is true verifies the incoming speaker's fundamental pitch (F0) and spectral
 * centroid match the enrolled voice so other people cannot trigger the app.
 */
object WakeWordClassifier {

    /**
     * Converts user-facing sensitivity [0f..1f] (0 = strict, 1 = sensitive)
     * into the required similarity confidence threshold [0.58f..0.80f].
     */
    fun thresholdForSensitivity(sensitivity: Float): Float {
        val s = sensitivity.coerceIn(0f, 1f)
        return 0.80f - s * 0.22f
    }

    /**
     * Max allowed pitch shift (in musical semitones) before rejecting as a different voice.
     * Balanced sensitivity (0.6) allows ~4.0 semitones — natural mood/volume variation for
     * the same speaker, while blocking different voices (typically 6–14+ semitones apart).
     */
    fun maxSemitoneDiffForSensitivity(sensitivity: Float): Float {
        val s = sensitivity.coerceIn(0f, 1f)
        return 2.5f + s * 2.5f
    }

    /**
     * Scores a candidate Log-Mel spectrogram [candidateFrames] against all enrolled
     * [templates]. Optionally checks [candidateVoice] against the enrolled voiceprint
     * when [voiceLockEnabled] is true.
     */
    fun evaluate(
        candidateFrames: List<FloatArray>,
        templates: List<WakeWordTemplate>,
        sensitivity: Float,
        candidateVoice: VoiceProfile? = null,
        voiceLockEnabled: Boolean = true,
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
            val score = exp((-avgDist * 2.1f).toDouble()).toFloat().coerceIn(0f, 1f)
            if (score > bestScore) {
                bestScore = score
            }
        }

        val phraseMatched = bestScore >= threshold

        // Speaker voice-frequency verification (pitch F0 + vocal timbre centroid)
        val refPitches = templates.map { it.fundamentalHz }.filter { it > 0f }.sorted()
        val refCentroids = templates.map { it.spectralCentroidHz }.filter { it > 0f }.sorted()
        val refPitchHz = if (refPitches.isNotEmpty()) medianOf(refPitches) else 0f
        val refCentroidHz = if (refCentroids.isNotEmpty()) medianOf(refCentroids) else 0f
        val candPitchHz = candidateVoice?.fundamentalHz ?: 0f
        val candCentroidHz = candidateVoice?.spectralCentroidHz ?: 0f

        var voiceMatch = true
        var semitoneDiff = 0f
        var blockedReason: String? = null

        if (voiceLockEnabled && refPitchHz > 0f) {
            if (candPitchHz <= 0f) {
                // Only check pitch mismatch if we also had a candidate voice profile object passed in
                if (candidateVoice != null) {
                    voiceMatch = false
                    blockedReason = "Blocked: voice frequency couldn’t be verified."
                }
            } else {
                semitoneDiff = abs(12.0 * log2((candPitchHz / refPitchHz).toDouble())).toFloat()
                val maxSemitones = maxSemitoneDiffForSensitivity(sensitivity)
                if (semitoneDiff > maxSemitones) {
                    voiceMatch = false
                    blockedReason =
                        "Blocked: voice pitch ${candPitchHz.roundToInt()} Hz differs from yours (~${refPitchHz.roundToInt()} Hz)."
                }
            }
        }

        if (voiceMatch && voiceLockEnabled && refCentroidHz > 0f && candCentroidHz > 0f) {
            val ratio = candCentroidHz / refCentroidHz
            val maxRatio = 1.65f + sensitivity.coerceIn(0f, 1f) * 0.45f
            if (ratio > maxRatio || ratio < (1f / maxRatio)) {
                voiceMatch = false
                blockedReason =
                    "Blocked: voice timbre (${candCentroidHz.roundToInt()} Hz) differs from yours (~${refCentroidHz.roundToInt()} Hz)."
            }
        }

        return WakeWordMatch(
            score = bestScore,
            threshold = threshold,
            matched = phraseMatched && voiceMatch,
            voiceMatch = voiceMatch,
            pitchHz = candPitchHz,
            referencePitchHz = refPitchHz,
            pitchDiffSemitones = semitoneDiff,
            blockedReason = if (phraseMatched && !voiceMatch) blockedReason else null,
        )
    }

    /**
     * Builds a compact [WakeWordTemplate] from raw 16 kHz PCM samples.
     * Automatically amplifies quiet speech first when [autoAmplify] is true
     * and extracts the speaker's voice frequency fingerprint.
     */
    fun enrollSample(
        id: String,
        pcmSamples: ShortArray,
        autoAmplify: Boolean = true,
    ): WakeWordTemplate? {
        val boosted = if (autoAmplify) MelFeatureExtractor.amplifyAndNormalize(pcmSamples) else pcmSamples
        val trimmed = MelFeatureExtractor.trimSilence(boosted)
        val rawFrames = MelFeatureExtractor.extract(trimmed, trim = false) ?: return null
        val compact = MelFeatureExtractor.downsample(rawFrames, maxFrames = 48)
        val voice = MelFeatureExtractor.estimateVoiceProfile(trimmed)
        val durationMs = ((trimmed.size.toFloat() / MelFeatureExtractor.SAMPLE_RATE) * 1000f).toInt()
        return WakeWordTemplate(
            id = id,
            frames = compact,
            durationMs = durationMs.coerceAtLeast(150),
            fundamentalHz = voice?.fundamentalHz ?: 0f,
            spectralCentroidHz = voice?.spectralCentroidHz ?: 0f,
        )
    }

    private fun medianOf(sorted: List<Float>): Float {
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) * 0.5f else sorted[mid]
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
