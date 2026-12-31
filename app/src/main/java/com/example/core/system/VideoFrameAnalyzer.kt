package com.example.core.system

import android.content.Context
import android.media.AudioManager
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.safety.ScreenPrivacyGuard
import kotlinx.coroutines.delay

/**
 * Detects active video/media playback and captures spaced burst frames for temporal frame analysis
 * (comparing motion, scene transitions, on-screen captions/text, and tutorial steps across frames).
 */
object VideoFrameAnalyzer {

    private val VIDEO_PACKAGE_HINTS = listOf(
        "youtube", "vlc", "mxtech", "videoplayer", "netflix", "primevideo",
        "disney", "hotstar", "instagram", "tiktok", "musically", "twitch",
        "chrome", "firefox", "brave", "opera", "edge", "browser", "gallery", "photos",
    )

    data class FrameSample(
        val index: Int,
        val elapsedMs: Long,
        val observation: Observation,
        val changeScore: Double,
        val textDelta: String,
    )

    data class BurstResult(
        val isMediaActive: Boolean,
        val foregroundPackage: String,
        val frames: List<FrameSample>,
        val summary: String,
    )

    fun isVideoLikelyPlaying(context: Context, foregroundPackage: String): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val audioActive = runCatching { am?.isMusicActive == true }.getOrDefault(false)
        val pkgLower = foregroundPackage.lowercase()
        val isVideoApp = VIDEO_PACKAGE_HINTS.any { pkgLower.contains(it) }
        return audioActive || isVideoApp
    }

    suspend fun captureFrames(
        context: Context,
        phone: PhoneControl,
        durationSeconds: Double,
        frameCount: Int,
        focus: String,
        onFrameCaptured: ((ByteArray) -> Unit)? = null,
    ): BurstResult {
        val clampedDurationMs = (durationSeconds.coerceIn(1.5, 10.0) * 1000.0).toLong()
        val count = frameCount.coerceIn(3, 6)
        val intervalMs = (clampedDurationMs / (count - 1)).coerceAtLeast(350L)

        val startMs = System.currentTimeMillis()
        val samples = mutableListOf<FrameSample>()
        var prevObs: Observation? = null

        for (i in 0 until count) {
            val rawObs = runCatching { phone.observe(includeImage = true) }.getOrNull()
            if (rawObs != null) {
                val safeObs = ScreenPrivacyGuard.sanitizeObservation(rawObs)
                val prevLabels = prevObs?.elements?.mapNotNull { it.label.trim().takeIf { l -> l.length > 1 } }?.toSet().orEmpty()
                val currLabels = safeObs.elements.mapNotNull { it.label.trim().takeIf { l -> l.length > 1 } }.toSet()
                val newTexts = (currLabels - prevLabels).take(8)
                val changeScore = computeByteChangeScore(prevObs?.jpegBytes, safeObs.jpegBytes)

                if (safeObs.privacyBlockedReason == null) {
                    safeObs.jpegBytes?.let { onFrameCaptured?.invoke(it) }
                }

                samples += FrameSample(
                    index = i + 1,
                    elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
                    observation = safeObs,
                    changeScore = changeScore,
                    textDelta = if (newTexts.isNotEmpty()) newTexts.joinToString(" | ") else "",
                )
                prevObs = safeObs
            }
            if (i < count - 1) delay(intervalMs)
        }

        val lastPkg = samples.lastOrNull()?.observation?.appPackage.orEmpty()
        val mediaActive = isVideoLikelyPlaying(context, lastPkg)
        val avgChange = if (samples.size > 1) samples.drop(1).map { it.changeScore }.average() else 0.0
        val motionLabel = when {
            avgChange > 0.16 -> "High motion / rapid scene cuts"
            avgChange > 0.05 -> "Active video playback / visible movement"
            else -> "Low motion / paused or mostly static frame"
        }

        val summary = buildString {
            append("Captured ${samples.size} frame(s) across ${"%.1f".format(clampedDurationMs / 1000.0)}s")
            if (lastPkg.isNotBlank()) append(" in $lastPkg")
            append(". Audio/video active: $mediaActive. Motion: $motionLabel.")
            if (focus.isNotBlank()) append(" Focus: $focus.")
            samples.forEach { f ->
                append("\n- Frame ${f.index} (+${"%.1f".format(f.elapsedMs / 1000.0)}s, delta=${"%.2f".format(f.changeScore)})")
                if (f.textDelta.isNotEmpty()) append(": new text -> ${f.textDelta}")
            }
        }

        return BurstResult(
            isMediaActive = mediaActive,
            foregroundPackage = lastPkg,
            frames = samples,
            summary = summary,
        )
    }

    private fun computeByteChangeScore(prev: ByteArray?, curr: ByteArray?): Double {
        if (prev == null || curr == null || prev.isEmpty() || curr.isEmpty()) return 0.0
        val sizeDiff = kotlin.math.abs(prev.size - curr.size).toDouble() / maxOf(prev.size, curr.size).toDouble()
        val minLen = minOf(prev.size, curr.size)
        val step = (minLen / 512).coerceAtLeast(1)
        var diffCount = 0
        var checked = 0
        var idx = 0
        while (idx < minLen) {
            if (kotlin.math.abs(prev[idx].toInt() - curr[idx].toInt()) > 16) diffCount++
            checked++
            idx += step
        }
        val sampleDiff = if (checked > 0) diffCount.toDouble() / checked.toDouble() else 0.0
        return (sampleDiff * 0.65 + sizeDiff * 0.35).coerceIn(0.0, 1.0)
    }
}
