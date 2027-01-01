package com.example.core.protocol

/**
 * Low-latency, revision-synchronized screen observation pipeline.
 *
 * Avoids redundant full-screen captures when the screen revision has not changed,
 * rejects stale frames, extracts compact screen signatures for change detection,
 * and exposes an optional OCR text hook for visible non-accessibility text.
 */
class ScreenObservationPipeline(
    private val phone: PhoneControl,
    private val ocrProvider: ((Observation) -> String)? = null,
) {
    data class NormalizedRegion(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
    ) {
        val isValid: Boolean get() = x2 > x1 && y2 > y1
    }

    data class Snapshot(
        val observation: Observation,
        val revision: Long,
        val signature: String,
        val fromCache: Boolean,
        val changedSinceLast: Boolean,
        val ocrText: String = "",
        val croppedRegion: NormalizedRegion? = null,
    )

    @Volatile
    private var lastSnapshot: Snapshot? = null

    @Volatile
    private var lastRevision: Long = -1L

    @Synchronized
    fun invalidate() {
        lastSnapshot = null
        lastRevision = -1L
    }

    /**
     * Returns a fresh observation if the screen revision changed or no cached snapshot exists;
     * otherwise reuses the cached snapshot to eliminate redundant full-screen analysis lag.
     */
    suspend fun observeSmart(
        includeImage: Boolean,
        forceFresh: Boolean = false,
        cropRegion: NormalizedRegion? = null,
        maxCacheAgeMs: Long = DEFAULT_MAX_CACHE_AGE_MS,
    ): Snapshot {
        val currentRev = phone.screenRevision()
        val cached = lastSnapshot
        val now = System.currentTimeMillis()
        val cacheIsFresh = cached != null &&
            !forceFresh &&
            currentRev > 0L &&
            currentRev == lastRevision &&
            (now - cached.observation.capturedAtMs) <= maxCacheAgeMs &&
            (!includeImage || cached.observation.jpegBytes != null) &&
            cropRegion == cached.croppedRegion

        if (cacheIsFresh && cached != null) {
            return cached.copy(fromCache = true, changedSinceLast = false)
        }

        val obs = phone.observe(includeImage = includeImage)
        val newRev = phone.screenRevision()
        val sig = signatureOf(obs)
        val changed = cached == null || sig != cached.signature
        val ocrFn = ocrProvider
        val ocr = if (ocrFn != null && (changed || forceFresh) && obs.jpegBytes != null) {
            runCatching { ocrFn(obs) }.getOrDefault("")
        } else {
            cached?.ocrText.orEmpty()
        }

        val snap = Snapshot(
            observation = obs,
            revision = newRev,
            signature = sig,
            fromCache = false,
            changedSinceLast = changed,
            ocrText = ocr,
            croppedRegion = cropRegion,
        )
        synchronized(this) {
            lastSnapshot = snap
            lastRevision = newRev
        }
        return snap
    }

    suspend fun observeFresh(includeImage: Boolean): Observation =
        observeSmart(includeImage = includeImage, forceFresh = true).observation

    /** True when the candidate observation is strictly older than the last accepted snapshot. */
    fun isStale(observation: Observation, revision: Long = phone.screenRevision()): Boolean {
        val prev = lastSnapshot ?: return false
        if (revision > 0L && prev.revision > 0L && revision < prev.revision) return true
        return observation.capturedAtMs < prev.observation.capturedAtMs
    }

    fun signatureOf(obs: Observation): String {
        if (obs.privacyBlockedReason != null) {
            return "PROTECTED:${obs.appPackage}:${obs.privacyBlockedReason}"
        }
        val sb = StringBuilder()
        sb.append(obs.appPackage)
        sb.append('|')
        sb.append(if (obs.keyboardVisible) 'K' else '_')
        sb.append('|')
        sb.append(obs.elements.size)
        sb.append('|')
        obs.elements.take(18).forEach { el ->
            sb.append(el.index)
            sb.append(':')
            sb.append(el.label.take(18))
            sb.append(':')
            sb.append(el.identifier.substringAfterLast('/').take(12))
            sb.append(';')
        }
        return sb.toString()
    }

    companion object {
        const val DEFAULT_MAX_CACHE_AGE_MS = 1_500L
    }
}
