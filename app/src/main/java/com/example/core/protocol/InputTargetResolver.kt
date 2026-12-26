package com.example.core.protocol

import kotlin.math.hypot

/**
 * Pure matching & classification helpers that prevent mis-clicks and wrong-input pasting
 * (for example, typing into Chrome's URL bar instead of an input inside the webpage).
 */
object InputTargetResolver {

    private val ADDRESS_BAR_ID_TOKENS = listOf(
        "url_bar",
        "omnibox",
        "address_bar",
        "location_bar",
        "url_field",
        "search_box_text",
        "mozac_browser_toolbar_url_view",
        "bro_omnibar_address_title_text",
    )

    private val ADDRESS_BAR_LABEL_TOKENS = listOf(
        "search or type url",
        "search or enter address",
        "search or type web address",
        "address bar",
        "enter url",
    )

    private val BROWSER_PACKAGES = listOf(
        "com.android.chrome",
        "com.chrome.",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.opera.",
        "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android",
    )

    fun isBrowserPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return BROWSER_PACKAGES.any { pkg.startsWith(it) || pkg.contains(it) }
    }

    fun isAddressBar(identifier: String, label: String, packageName: String): Boolean {
        val id = identifier.lowercase()
        val lbl = label.lowercase()
        if (ADDRESS_BAR_ID_TOKENS.any { id.contains(it) }) return true
        if (isBrowserPackage(packageName) && ADDRESS_BAR_LABEL_TOKENS.any { lbl.contains(it) }) return true
        return false
    }

    private val SEARCH_ID_TOKENS = listOf(
        "search",
        "omnibox",
        "url_bar",
        "query",
        "google_app_search",
        "search_box",
        "search_src_text",
        "search_plate",
        "location_bar",
    )

    private val SEARCH_LABEL_TOKENS = listOf(
        "search google",
        "search or type",
        "search the web",
        "search",
        "ask anything",
        "google search",
    )

    private val MESSAGING_TOKENS = listOf(
        "message",
        "sms",
        "reply",
        "comment",
        "tweet",
        "chat",
        "email",
        "compose",
        "send a message",
    )

    fun isSearchInput(identifier: String, label: String, packageName: String): Boolean {
        val id = identifier.lowercase()
        val lbl = label.lowercase()
        val pkg = packageName.lowercase()
        if (MESSAGING_TOKENS.any { id.contains(it) || lbl.contains(it) }) return false
        if (isAddressBar(identifier, label, packageName)) return true
        if (SEARCH_ID_TOKENS.any { id.contains(it) }) return true
        if (SEARCH_LABEL_TOKENS.any { lbl == it || lbl.startsWith("$it ") || lbl.contains(it) }) return true
        if (pkg.contains("googlequicksearchbox") && (id.contains("text") || lbl.isNotBlank())) return true
        return false
    }

    fun isSearchInput(element: ScreenElement): Boolean =
        element.isEditable && isSearchInput(element.identifier, element.label, element.packageName)

    fun isMessagingInput(element: ScreenElement): Boolean {
        if (!element.isEditable || element.isPassword) return false
        val id = element.identifier.lowercase()
        val lbl = element.label.lowercase()
        return MESSAGING_TOKENS.any { id.contains(it) || lbl.contains(it) }
    }

    fun isFormInputElement(element: ScreenElement): Boolean {
        if (element.isKeypadOrKeyboard) return false
        if (isAddressBar(element.identifier, element.label, element.packageName)) return false
        return element.isEditable || element.kind in setOf("TextField", "EditText", "Password")
    }

    fun hasVisibleFormTextbox(obs: Observation): Boolean =
        obs.elements.any { isFormInputElement(it) }

    fun defaultHintAction(element: ScreenElement): String = when {
        element.isEditable -> "Type"
        element.isCheckable -> "Toggle"
        else -> "Click"
    }

    fun roleHint(element: ScreenElement): String = when {
        element.isPassword -> "password"
        isAddressBar(element.identifier, element.label, element.packageName) -> "address_bar"
        isSearchInput(element) -> "search_input"
        element.isEditable -> "input"
        element.isClickable -> "button"
        else -> element.kind.lowercase()
    }

    /**
     * Picks the best live editable node index matching a requested target element or point,
     * rejecting ambiguous/distant nodes so we never drift from a webpage input into Chrome's URL bar.
     */
    data class LiveCandidate(
        val identifier: String,
        val label: String,
        val left: Double,
        val top: Double,
        val right: Double,
        val bottom: Double,
        val isEditable: Boolean,
        val isClickable: Boolean,
        val isFocused: Boolean,
        val packageName: String,
    ) {
        val width: Double get() = (right - left).coerceAtLeast(0.0)
        val height: Double get() = (bottom - top).coerceAtLeast(0.0)
        val area: Double get() = width * height
        val centerX: Double get() = (left + right) / 2.0
        val centerY: Double get() = (top + bottom) / 2.0

        fun contains(px: Double, py: Double): Boolean =
            px in left..right && py in top..bottom

        fun isBrowserAddressBar(): Boolean = isAddressBar(identifier, label, packageName)
    }

    /**
     * Finds the best live candidate index for a previously observed [target] element.
     * Prioritizes exact ID+label+proximity match, then tight containment around the target center,
     * never jumping across distant fields (e.g. webpage input -> URL bar).
     */
    fun findBestMatchIndex(
        target: ScreenElement,
        candidates: List<LiveCandidate>,
        maxCenterDriftPx: Double = 220.0,
    ): Int? {
        if (candidates.isEmpty()) return null
        val targetIsBar = isAddressBar(target.identifier, target.label, target.packageName)

        var bestIndex: Int? = null
        var bestScore = Double.NEGATIVE_INFINITY

        candidates.forEachIndexed { idx, c ->
            // Hard guard: never cross-match a browser URL bar with a webpage input (or vice versa).
            if (targetIsBar != c.isBrowserAddressBar()) return@forEachIndexed
            if (target.isEditable && !c.isEditable && !c.isClickable) return@forEachIndexed

            val dist = hypot(c.centerX - target.centerX, c.centerY - target.centerY)
            val idMatch = target.identifier.isNotBlank() && c.identifier.equals(target.identifier, ignoreCase = true)
            val labelMatch = target.label.isNotBlank() && c.label.equals(target.label, ignoreCase = true)
            val contained = c.contains(target.centerX, target.centerY)

            if (!idMatch && !contained && dist > maxCenterDriftPx) return@forEachIndexed

            var score = 0.0
            if (idMatch) score += 200.0
            if (labelMatch) score += 120.0
            if (contained) score += 60.0
            if (target.isEditable && c.isEditable) score += 80.0
            if (target.isClickable && c.isClickable) score += 30.0
            // Prefer smaller, more specific elements over huge wrapping containers.
            score -= (c.area / 200_000.0).coerceAtMost(40.0)
            score -= (dist / 8.0)

            if (score > bestScore) {
                bestScore = score
                bestIndex = idx
            }
        }
        return bestIndex
    }

    /**
     * Resolves which editable node should receive typed text.
     * Refuses to silently fall back to a browser URL bar when no field was explicitly tapped/focused.
     */
    fun chooseTypingTargetIndex(
        focusedIndex: Int?,
        lastTapped: ScreenElement?,
        candidates: List<LiveCandidate>,
        allowAddressBarFallback: Boolean = false,
    ): Int? {
        if (candidates.isEmpty()) return null

        // 1. If the user/model explicitly tapped an element, prefer a tight match for it.
        if (lastTapped != null) {
            val tappedEditableCandidates = candidates.filterIndexed { _, c -> c.isEditable }
            if (tappedEditableCandidates.isNotEmpty()) {
                val matched = findBestMatchIndex(lastTapped, candidates)
                if (matched != null && candidates[matched].isEditable) {
                    return matched
                }
            }
        }

        // 2. Otherwise use the OS-focused editable node, unless it conflicts with a non-bar tapped field.
        if (focusedIndex != null && focusedIndex in candidates.indices) {
            val focused = candidates[focusedIndex]
            if (focused.isEditable) {
                val tappedNonBar = lastTapped != null &&
                    !isAddressBar(lastTapped.identifier, lastTapped.label, lastTapped.packageName)
                if (!(tappedNonBar && focused.isBrowserAddressBar())) {
                    return focusedIndex
                }
            }
        }

        // 3. Only allow unguided fallback when there is exactly one editable field on screen
        // and it is not a browser address bar. When 2+ fields exist (e.g. URL bar + web input),
        // require explicit tap/element targeting or OS focus so we never paste into the wrong box.
        val nonBarEditable = candidates.indexOfFirst { it.isEditable && !it.isBrowserAddressBar() }
        if (nonBarEditable >= 0 && lastTapped == null) {
            val totalEditableCount = candidates.count { it.isEditable }
            return if (totalEditableCount == 1) nonBarEditable else null
        }

        if (allowAddressBarFallback) {
            return candidates.indexOfFirst { it.isEditable }.takeIf { it >= 0 }
        }
        return null
    }
}
