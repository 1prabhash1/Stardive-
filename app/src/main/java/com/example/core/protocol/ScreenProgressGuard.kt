package com.example.core.protocol

/**
 * Tracks recent tool executions and screen states to catch:
 *  - App error / playback-failure screens (e.g. YouTube "Something went wrong" / "Video unavailable")
 *  - Stuck loops (repeating the same action without progress or bouncing between 2 screens)
 *
 * When detected, returns a structured [StuckDiagnosis] with concrete alternative options
 * so the assistant never falsely claims "Work done" and switches to a working fallback.
 */
class ScreenProgressGuard {

    enum class Kind(val wire: String) {
        ERROR_SCREEN("error_screen"),
        REPEATED_NO_PROGRESS("repeated_no_progress"),
        LOOP_DETECTED("loop_detected"),
        UNEXPECTED_SCREEN("unexpected_screen"),
        ACTION_TIMEOUT("action_timeout"),
    }

    data class StuckDiagnosis(
        val kind: Kind,
        val reason: String,
        val alternatives: List<String>,
    )

    private data class StepEntry(
        val toolName: String,
        val targetKey: String,
        val signature: String,
        val succeeded: Boolean,
    )

    private data class TapSnapshot(
        val targetKey: String,
        val x: Double,
        val y: Double,
        val signature: String,
        val timestampMs: Long,
    )

    private val history = ArrayDeque<StepEntry>()

    @Volatile
    var lastUnresolvedDiagnosis: StuckDiagnosis? = null
        private set

    @Volatile
    var lastRequestedApp: String? = null

    @Volatile
    private var autoNudgeSentForCurrentIssue: Boolean = false

    @Volatile
    private var lastTap: TapSnapshot? = null

    private val approvedSensitivePackages = mutableSetOf<String>()
    private val approvedPersonalEntryPackages = mutableSetOf<String>()
    private val perTargetAttempts = mutableMapOf<String, Int>()
    private var lastObservedSignature: String = ""

    @Volatile
    var progressStepCount: Int = 0
        private set

    @Volatile
    var strategyShiftCount: Int = 0
        private set

    @Synchronized
    fun approveSensitivePackage(packageName: String) {
        approvedSensitivePackages += packageName.trim().lowercase()
    }

    @Synchronized
    fun isSensitivePackageApproved(packageName: String): Boolean =
        packageName.trim().lowercase() in approvedSensitivePackages

    @Synchronized
    fun approvePersonalEntry(packageName: String) {
        approvedPersonalEntryPackages += packageName.trim().lowercase()
    }

    @Synchronized
    fun isPersonalEntryApproved(packageName: String): Boolean =
        packageName.trim().lowercase() in approvedPersonalEntryPackages

    @Synchronized
    fun reset() {
        history.clear()
        lastUnresolvedDiagnosis = null
        lastRequestedApp = null
        autoNudgeSentForCurrentIssue = false
        lastTap = null
        approvedSensitivePackages.clear()
        approvedPersonalEntryPackages.clear()
        perTargetAttempts.clear()
        lastObservedSignature = ""
        progressStepCount = 0
        strategyShiftCount = 0
    }

    @Synchronized
    fun markResolved() {
        lastUnresolvedDiagnosis = null
        autoNudgeSentForCurrentIssue = false
    }

    @Synchronized
    fun recordStrategyShift() {
        strategyShiftCount += 1
    }

    @Synchronized
    fun shouldShiftStrategy(
        toolName: String,
        targetKey: String,
        signature: String,
        maxRetriesPerAction: Int = DEFAULT_MAX_RETRIES_PER_ACTION,
    ): Boolean {
        val attemptKey = "$toolName|$targetKey|$signature"
        return (perTargetAttempts[attemptKey] ?: 0) >= maxRetriesPerAction
    }

    @Synchronized
    fun attemptsFor(toolName: String, targetKey: String, signature: String): Int =
        perTargetAttempts["$toolName|$targetKey|$signature"] ?: 0

    @Synchronized
    fun isMultiStepProgress(
        previousSignature: String,
        newSignature: String,
        previousTarget: String,
        newTarget: String,
    ): Boolean = previousSignature != newSignature || !previousTarget.equals(newTarget, ignoreCase = true)

    @Synchronized
    fun detectUnexpectedScreen(
        expectedPackage: String,
        observation: Observation,
    ): StuckDiagnosis? {
        val expected = expectedPackage.trim().lowercase()
        val actual = observation.appPackage.trim().lowercase()
        if (expected.isEmpty() || actual.isEmpty()) return null
        if (actual == expected || actual.contains(expected) || expected.contains(actual)) return null
        // Allow benign system overlays/choosers/keyboards while interacting inside an app.
        if (actual.contains("inputmethod") || actual == "android" || actual.contains("systemui")) return null
        val diag = StuckDiagnosis(
            kind = Kind.UNEXPECTED_SCREEN,
            reason = "Unexpected screen transition: expected \"$expectedPackage\" but now on \"${observation.appPackage}\".",
            alternatives = buildList {
                add("Press Back once to return to \"$expectedPackage\".")
                addAll(buildAlternatives(observation, lastRequestedApp))
            },
        )
        lastUnresolvedDiagnosis = diag
        autoNudgeSentForCurrentIssue = false
        return diag
    }

    @Synchronized
    fun checkActionTimeout(
        toolName: String,
        startedAtMs: Long,
        timeoutMs: Long = DEFAULT_ACTION_TIMEOUT_MS,
        nowMs: Long = System.currentTimeMillis(),
        observation: Observation? = null,
    ): StuckDiagnosis? {
        val elapsed = (nowMs - startedAtMs).coerceAtLeast(0L)
        if (elapsed <= timeoutMs) return null
        val diag = StuckDiagnosis(
            kind = Kind.ACTION_TIMEOUT,
            reason = "Action \"$toolName\" timed out after ${elapsed}ms (limit ${timeoutMs}ms).",
            alternatives = if (observation != null) buildAlternatives(observation, lastRequestedApp) else listOf(
                "Observe a fresh screen before retrying with a different control or navigation path.",
            ),
        )
        lastUnresolvedDiagnosis = diag
        autoNudgeSentForCurrentIssue = false
        return diag
    }

    @Synchronized
    fun recordTapExecuted(
        targetKey: String,
        x: Double,
        y: Double,
        afterSignature: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        lastTap = TapSnapshot(
            targetKey = targetKey,
            x = x,
            y = y,
            signature = afterSignature,
            timestampMs = nowMs,
        )
    }

    /**
     * Prevents accidental duplicate taps on the same unchanged screen (especially when stuck),
     * while still permitting legitimate multi-clicks (keypad, zoom, +/- steppers, or explicit
     * allow_multiple=true) when NOT stuck.
     *
     * @return human-readable block reason if the tap should be prevented, or null if allowed.
     */
    @Synchronized
    fun checkDoubleClick(
        targetKey: String,
        targetElement: ScreenElement?,
        x: Double,
        y: Double,
        currentSignature: String,
        allowMultiple: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val prev = lastTap ?: return null
        if (prev.signature != currentSignature) return null

        val sameKey = targetKey.isNotBlank() && prev.targetKey.equals(targetKey, ignoreCase = true)
        val samePoint = kotlin.math.hypot(x - prev.x, y - prev.y) <= 44.0
        if (!sameKey && !samePoint) return null

        val isStuck = lastUnresolvedDiagnosis != null
        val intentionalMulti = allowMultiple || isMultiClickControl(targetElement)
        if (intentionalMulti && !isStuck) {
            return null
        }

        val ageMs = (nowMs - prev.timestampMs).coerceAtLeast(0L)
        return when {
            isStuck -> "Blocked duplicate tap on \"$targetKey\" because the screen is already stuck on the same state (${lastUnresolvedDiagnosis?.reason}). Choose a different control or an alternative option."
            !allowMultiple && ageMs <= DOUBLE_CLICK_GUARD_WINDOW_MS ->
                "Double-click prevented: \"$targetKey\" was already tapped just ${ageMs}ms ago and the screen has not changed. Check the screen before tapping again, or set allow_multiple=true only if multiple taps are genuinely required."
            else ->
                "Blocked repeated tap on \"$targetKey\" with no screen change. Pick a different UI element or alternative path."
        }
    }

    @Synchronized
    fun recordDoubleClickBlocked(
        targetKey: String,
        reason: String,
        observation: Observation,
    ): StuckDiagnosis {
        val diag = lastUnresolvedDiagnosis ?: StuckDiagnosis(
            kind = Kind.REPEATED_NO_PROGRESS,
            reason = reason,
            alternatives = buildAlternatives(observation, lastRequestedApp),
        )
        lastUnresolvedDiagnosis = diag
        autoNudgeSentForCurrentIssue = false
        return diag
    }

    @Synchronized
    fun consumeAutoNudgeIfNeeded(): StuckDiagnosis? {
        val diag = lastUnresolvedDiagnosis ?: return null
        if (autoNudgeSentForCurrentIssue) return null
        autoNudgeSentForCurrentIssue = true
        return diag
    }

    @Synchronized
    fun recordStep(
        toolName: String,
        targetKey: String,
        observation: Observation,
        screenSignature: String,
        actionSucceeded: Boolean,
        errorText: String? = detectErrorText(observation),
        requestedApp: String? = lastRequestedApp,
    ): StuckDiagnosis? {
        if (!requestedApp.isNullOrBlank()) {
            lastRequestedApp = requestedApp
        }
        if (toolName != "tap" && toolName != "read_screen") {
            lastTap = null
        }

        if (errorText != null) {
            val diag = StuckDiagnosis(
                kind = Kind.ERROR_SCREEN,
                reason = "The screen shows an error: \"$errorText\"",
                alternatives = buildAlternatives(observation, requestedApp ?: lastRequestedApp),
            )
            lastUnresolvedDiagnosis = diag
            autoNudgeSentForCurrentIssue = false
            append(StepEntry(toolName, targetKey, screenSignature, succeeded = false))
            return diag
        }

        val loadingIndicator = ScreenLoadingDetector.isLoadingOrFetching(observation)
        if (loadingIndicator != null) {
            // Website/app is actively loading or fetching results — do NOT declare stuck/loop or
            // recommend switching websites; let the continuous watcher wait and analyze burst photos.
            lastUnresolvedDiagnosis = null
            autoNudgeSentForCurrentIssue = false
            return null
        }

        val screenChanged = lastObservedSignature.isNotEmpty() && lastObservedSignature != screenSignature
        if (screenChanged) {
            perTargetAttempts.clear()
        }
        lastObservedSignature = screenSignature

        val entry = StepEntry(toolName, targetKey, screenSignature, actionSucceeded)
        val sameActionRecent = history.takeLast(3).count {
            it.toolName == toolName &&
                it.targetKey == targetKey &&
                it.signature == screenSignature
        }
        val attemptKey = "$toolName|$targetKey|$screenSignature"
        val currentAttemptCount = if (toolName != "read_screen") {
            (perTargetAttempts[attemptKey] ?: 0) + 1
        } else {
            0
        }
        if (toolName != "read_screen") {
            perTargetAttempts[attemptKey] = currentAttemptCount
        }
        append(entry)

        if (toolName != "read_screen" && actionSucceeded && (screenChanged || sameActionRecent == 0)) {
            progressStepCount += 1
        }

        if (toolName != "read_screen" && !actionSucceeded && sameActionRecent >= 1) {
            val diag = StuckDiagnosis(
                kind = Kind.REPEATED_NO_PROGRESS,
                reason = "Repeated \"$toolName\" on \"$targetKey\" on the same screen with no progress (attempt $currentAttemptCount).",
                alternatives = buildAlternatives(observation, requestedApp ?: lastRequestedApp),
            )
            lastUnresolvedDiagnosis = diag
            autoNudgeSentForCurrentIssue = false
            return diag
        }

        val actionSteps = history.filter { it.toolName != "read_screen" }
        val tailOnSameScreen = actionSteps.takeLast(5).filter { it.signature == screenSignature }
        val distinctTargetsOnSameScreen = tailOnSameScreen.map { "${it.toolName}:${it.targetKey.lowercase()}" }.distinct().size
        val sameSigCount = tailOnSameScreen.size
        // Legitimate multi-step interactions (e.g. filling multiple fields or tapping different
        // controls on one form screen) must NOT be misclassified as a loop.
        val isRepeatedSameTargetLoop = currentAttemptCount > DEFAULT_MAX_RETRIES_PER_ACTION
        val isPingPong = actionSteps.size >= 4 && run {
            val tail = actionSteps.takeLast(4)
            tail[0].signature == tail[2].signature &&
                tail[1].signature == tail[3].signature &&
                tail[0].signature != tail[1].signature &&
                tail[0].targetKey.equals(tail[2].targetKey, ignoreCase = true)
        }

        if (isRepeatedSameTargetLoop || isPingPong || (sameSigCount >= 4 && distinctTargetsOnSameScreen <= 1)) {
            val diag = StuckDiagnosis(
                kind = Kind.LOOP_DETECTED,
                reason = if (isPingPong) {
                    "Stuck switching back and forth between the same two screens."
                } else {
                    "Stuck in a loop on \"$targetKey\" after $currentAttemptCount attempts on the same screen."
                },
                alternatives = buildAlternatives(observation, requestedApp ?: lastRequestedApp),
            )
            lastUnresolvedDiagnosis = diag
            autoNudgeSentForCurrentIssue = false
            return diag
        }

        if (actionSucceeded) {
            // Only clear unresolved diagnosis when an actual progress step succeeded.
            lastUnresolvedDiagnosis = null
            autoNudgeSentForCurrentIssue = false
        }
        return null
    }

    private fun append(entry: StepEntry) {
        history.addLast(entry)
        while (history.size > MAX_HISTORY) {
            history.removeFirst()
        }
    }

    companion object {
        const val DEFAULT_MAX_RETRIES_PER_ACTION = 2
        const val DEFAULT_ACTION_TIMEOUT_MS = 8_000L
        private const val MAX_HISTORY = 12
        private const val DOUBLE_CLICK_GUARD_WINDOW_MS = 12_000L

        private val MULTI_CLICK_TOKENS = listOf(
            "plus", "minus", "increase", "decrease", "increment", "decrement",
            "zoom", "volume", "brightness", "next", "prev", "previous",
            "forward", "rewind", "skip", "backspace", "quantity", "qty", "step",
        )

        fun isMultiClickControl(el: ScreenElement?): Boolean {
            if (el == null) return false
            if (el.isKeypadOrKeyboard) return true
            val lbl = el.label.trim().lowercase()
            val id = el.identifier.lowercase()
            if (lbl == "+" || lbl == "-" || lbl == "−") return true
            if (lbl.length == 1 && lbl[0].isDigit()) return true
            return MULTI_CLICK_TOKENS.any { token ->
                Regex("""\b$token\b""").containsMatchIn(lbl) || id.contains(token)
            }
        }

        private val ERROR_PHRASES = listOf(
            "something went wrong",
            "playback error",
            "video unavailable",
            "this video is unavailable",
            "video is private",
            "couldn't load",
            "could not load",
            "can't load",
            "failed to load",
            "error loading",
            "unable to connect",
            "can't connect",
            "cannot connect",
            "no internet",
            "no connection",
            "you're offline",
            "you are offline",
            "network error",
            "server error",
            "an error occurred",
            "error occurred",
            "app isn't responding",
            "keeps stopping",
            "update required",
            "update youtube",
            "not available in your country",
            "content isn't available",
            "couldn't play",
            "can't play",
            "playback failed",
            "tap to retry",
            "trouble playing",
            "connection lost",
            "timed out",
        )

        private val SHORT_ERROR_LABELS = listOf(
            "retry",
            "try again",
            "reload",
            "oops!",
        )

        private val PLAYBACK_ID_TOKENS = listOf(
            "player_overlay",
            "watch_player",
            "time_bar",
            "media_progress",
            "player_control",
            "video_player",
            "controls_play_pause",
        )

        private val PLAYBACK_LABEL_TOKENS = listOf(
            "pause video",
            "pause",
            "seek slider",
            "enter fullscreen",
            "exit fullscreen",
            "minimize",
            "playback speed",
            "captions",
            "next video",
        )

        fun detectErrorText(obs: Observation): String? {
            for (el in obs.elements) {
                val raw = el.label.trim()
                if (raw.isEmpty()) continue
                val lower = raw.lowercase()
                if (ERROR_PHRASES.any { lower.contains(it) }) {
                    return raw.take(64)
                }
                if (raw.length <= 28 && SHORT_ERROR_LABELS.any { lower == it }) {
                    return raw
                }
            }
            return null
        }

        fun hasMediaPlaybackSignals(obs: Observation): Boolean {
            return obs.elements.any { el ->
                val id = el.identifier.lowercase()
                val lbl = el.label.trim().lowercase()
                PLAYBACK_ID_TOKENS.any { id.contains(it) } ||
                    PLAYBACK_LABEL_TOKENS.any { lbl == it || lbl.startsWith("$it ") }
            }
        }

        fun isMediaApp(obs: Observation, actionDescription: String = ""): Boolean {
            val pkg = obs.appPackage.lowercase()
            val desc = actionDescription.lowercase()
            return pkg.contains("youtube") ||
                pkg.contains("spotify") ||
                pkg.contains("netflix") ||
                desc.contains("video") ||
                desc.contains("youtube") ||
                desc.contains("play ")
        }

        fun buildAlternatives(obs: Observation, requestedApp: String?): List<String> {
            val pkg = obs.appPackage.lowercase()
            val out = mutableListOf<String>()
            val webTarget = requestedApp?.let { AppWebFallback.fallbackFor(it) }
                ?: when {
                    pkg.contains("youtube") -> AppWebFallback.fallbackFor("YouTube")
                    pkg.contains("whatsapp") -> AppWebFallback.fallbackFor("WhatsApp")
                    pkg.contains("telegram") -> AppWebFallback.fallbackFor("Telegram")
                    pkg.contains("instagram") -> AppWebFallback.fallbackFor("Instagram")
                    pkg.contains("spotify") -> AppWebFallback.fallbackFor("Spotify")
                    pkg.contains("netflix") -> AppWebFallback.fallbackFor("Netflix")
                    else -> null
                }
            if (webTarget != null && !pkg.contains("chrome")) {
                out += "Open ${webTarget.displayName} in Chrome by calling open_app(app=\"${webTarget.displayName}\", force_web=true, query=\"<your search query>\")"
            }
            out += "Try searching directly in Google or Chrome browser as an alternative."
            out += "If alternatives also fail, tell the user honestly that the task did NOT complete and ask which alternative option they want."
            return out
        }
    }
}
