package com.example.core.neural

import com.example.core.protocol.Observation
import com.example.core.protocol.ScreenElement
import kotlin.math.abs
import kotlin.math.log10

/**
 * Converts live Android Accessibility screen observations into a normalized 32-dimensional
 * neural state vector and calculates reinforcement rewards from score & screen transitions.
 */
object GameFrameAnalyzer {

    const val FEATURE_DIM = 32
    private val NUMBER_REGEX = Regex("""\b\d{1,7}\b""")

    data class FrameAnalysis(
        val features: FloatArray,
        val extractedScore: Int,
        val clickableCount: Int,
        val screenSignature: Int,
        val hasRetryBanner: Boolean,
    )

    fun analyze(
        obs: Observation,
        prevObs: Observation? = null,
        prevScore: Int = 0,
        repeatCount: Int = 0,
        lastActionIndex: Int = 0,
    ): FrameAnalysis {
        val vec = FloatArray(FEATURE_DIM)
        val w = obs.width.toFloat().coerceAtLeast(1f)
        val h = obs.height.toFloat().coerceAtLeast(1f)
        val elements = obs.elements

        var clickable = 0
        var centerHits = 0
        var edgeHits = 0
        var maxScore = 0
        var retryDetected = false

        for (el in elements) {
            val cx = ((el.x + el.width * 0.5) / w).toFloat().coerceIn(0f, 0.999f)
            val cy = ((el.y + el.height * 0.5) / h).toFloat().coerceIn(0f, 0.999f)
            val gx = (cx * 4f).toInt().coerceIn(0, 3)
            val gy = (cy * 4f).toInt().coerceIn(0, 3)
            val bucket = gy * 4 + gx
            val weight = if (el.isClickable) 0.35f else 0.12f
            vec[bucket] = (vec[bucket] + weight).coerceIn(0f, 1f)

            if (el.isClickable) clickable++
            if (cx in 0.25f..0.75f && cy in 0.25f..0.75f) centerHits++ else edgeHits++

            val text = "${el.label} ${el.identifier}".trim()
            if (text.isNotEmpty()) {
                val lower = text.lowercase()
                if (lower.contains("play again") ||
                    lower.contains("retry") ||
                    lower.contains("game over") ||
                    lower.contains("restart")
                ) {
                    retryDetected = true
                }
                NUMBER_REGEX.findAll(text).forEach { m ->
                    val n = m.value.toIntOrNull() ?: 0
                    if (n in 1..9_999_999 && n > maxScore) maxScore = n
                }
            }
        }

        val sig = computeSignature(elements)
        val prevSig = prevObs?.let { computeSignature(it.elements) } ?: sig
        val changed = if (prevObs == null) 0f else if (sig != prevSig) 1f else 0f

        vec[16] = (clickable / 20f).coerceIn(0f, 1f)
        vec[17] = (elements.size / 40f).coerceIn(0f, 1f)
        vec[18] = changed
        vec[19] = (repeatCount / 6f).coerceIn(0f, 1f)
        vec[20] = (centerHits / 15f).coerceIn(0f, 1f)
        vec[21] = (edgeHits / 15f).coerceIn(0f, 1f)
        vec[22] = if (retryDetected) 1f else 0f
        vec[23] = if (obs.keyboardVisible) 1f else 0f
        vec[24] = (log10((maxScore + 1).toDouble()) / 6.0).toFloat().coerceIn(0f, 1f)
        vec[25] = if (maxScore > prevScore) 1f else if (maxScore < prevScore) -0.5f else 0f

        val actionSlot = 26 + (lastActionIndex % 5)
        vec[actionSlot] = 1f
        vec[31] = 1f

        return FrameAnalysis(
            features = vec,
            extractedScore = maxScore,
            clickableCount = clickable,
            screenSignature = sig,
            hasRetryBanner = retryDetected,
        )
    }

    fun computeReward(
        before: FrameAnalysis,
        after: FrameAnalysis,
        action: GameAction,
        goalHint: String,
    ): Float {
        var reward = 0f
        val scoreDelta = after.extractedScore - before.extractedScore
        if (scoreDelta > 0) {
            reward += (0.8f + (log10((scoreDelta + 1).toDouble()).toFloat() * 0.6f)).coerceAtMost(2.5f)
        }
        if (after.screenSignature != before.screenSignature) {
            reward += 0.35f
        } else {
            reward -= if (action == GameAction.IDLE) 0.15f else 0.30f
        }
        if (after.hasRetryBanner && !before.hasRetryBanner) {
            reward -= 0.75f
        }
        // Subtle AI goal-hint alignment shaping
        val hintLower = goalHint.lowercase()
        if (hintLower.contains("swipe") && action.isSwipe) {
            reward += 0.12f
        } else if (hintLower.contains("tap") && action.isTap) {
            reward += 0.12f
        }
        return reward.coerceIn(-2.0f, 3.0f)
    }

    private fun computeSignature(elements: List<ScreenElement>): Int {
        var hash = 17
        for (el in elements.take(36)) {
            hash = 31 * hash + el.label.hashCode()
            hash = 31 * hash + (el.x / 16.0).toInt()
            hash = 31 * hash + (el.y / 16.0).toInt()
        }
        return abs(hash)
    }
}
