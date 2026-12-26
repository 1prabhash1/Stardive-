package com.example.core.protocol

/**
 * Separates semantic page scrolling from pull-to-refresh / page reload gestures.
 *
 * On Android touchscreens:
 *  - Scrolling DOWN to read lower content requires dragging the finger UP (bottom -> top).
 *  - Dragging the finger DOWN (top -> bottom) scrolls UP if already scrolled down,
 *    OR triggers Pull-to-Refresh (RELOAD) if the page is already at the top.
 */
object ScrollNavigationGuard {

    private val EXPLICIT_RELOAD_OR_PULL_DOWN_REGEX = Regex(
        """\b(reload|refresh|pull\s+down|pull[-\s]to[-\s]refresh|swipe\s+down|drag\s+down|notification|notifications|shade|status\s+bar)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val RELOAD_LABEL_TOKENS = setOf(
        "reload",
        "refresh",
        "reload page",
        "refresh page",
        "reload this page",
        "refresh this page",
    )

    /**
     * Returns true when the visible page appears to be at the top of its scroll range
     * (so dragging a finger downward top-to-bottom would trigger pull-to-refresh reload).
     */
    fun isAtTopOfPage(obs: Observation): Boolean {
        val scrollables = obs.elements.filter { it.isScrollable }
        if (scrollables.any { it.canScrollBackward }) {
            return false
        }
        if (scrollables.isNotEmpty()) {
            return true
        }
        return InputTargetResolver.isBrowserPackage(obs.appPackage)
    }

    /**
     * True only when the user genuinely asked to reload/refresh, pull down,
     * open the notification shade, or swipe their finger downward.
     * Notably false for "scroll down" or form-filling requests.
     */
    fun userExplicitlyRequestedReloadOrFingerDown(utterance: String): Boolean {
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) return false
        return EXPLICIT_RELOAD_OR_PULL_DOWN_REGEX.containsMatchIn(trimmed)
    }

    /**
     * Guards against calling physical `swipe(direction="down")` at the top of a page
     * when the user did NOT ask to reload/refresh (typically a confused "scroll down" attempt).
     */
    fun shouldBlockSwipeDownAsAccidentalReload(
        obs: Observation,
        userUtterance: String,
    ): Boolean {
        if (userExplicitlyRequestedReloadOrFingerDown(userUtterance)) return false
        return isAtTopOfPage(obs)
    }

    /** Finds a visible browser/app Reload or Refresh button if present. */
    fun findReloadButton(obs: Observation): ScreenElement? {
        return obs.elements.firstOrNull { el ->
            if (!el.isClickable) return@firstOrNull false
            val lbl = el.label.trim().lowercase()
            val id = el.identifier.trim().lowercase()
            lbl in RELOAD_LABEL_TOKENS ||
                id == "reload_button" ||
                id == "refresh_button" ||
                id.endsWith("_reload") ||
                id.endsWith("_refresh")
        }
    }
}
