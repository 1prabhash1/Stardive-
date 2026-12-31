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

    private val MESSAGING_APP_PACKAGES = listOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.facebook.orca",
        "com.instagram.android",
        "com.discord",
        "com.slack",
        "com.viber.voip",
        "jp.naver.line.android",
        "com.snapchat.android",
        "com.android.mms",
        "com.google.android.gm",
    )

    private val SEND_BUTTON_EXCLUDED_TOKENS = listOf(
        "voice",
        "mic",
        "record",
        "audio",
        "attach",
        "emoji",
        "sticker",
        "camera",
        "gif",
        "gallery",
        "photo",
        "video",
        "plus",
        "schedule",
        "cancel",
        "delete",
        "clear",
        "search",
        "feedback",
        "resend",
        "unsubscribe",
        "otp",
        "code",
        "back",
        "call",
    )

    private val SEND_BUTTON_EXACT_LABELS = setOf(
        "send",
        "send message",
        "send now",
        "send sms",
        "send mms",
        "send reply",
        "send chat",
        "send note",
        "भेजें",
        "संदेश भेजें",
    )

    private val COMPOSER_PLACEHOLDER_LABELS = setOf(
        "message",
        "type a message",
        "write a message",
        "enter message",
        "text message",
        "send a message",
        "chat message",
        "reply",
        "add a comment",
        "comment",
        "संदेश",
        "संदेश लिखें",
    )

    fun isMessagingAppPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return MESSAGING_APP_PACKAGES.any { pkg == it || pkg.startsWith("$it.") }
    }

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

    /**
     * Returns true when an editable input belongs to a messaging/chat composer (e.g. WhatsApp,
     * Telegram, Signal, SMS, Instagram DM) where pressing Enter inserts a newline instead of sending.
     */
    fun isLikelyMessagingComposer(
        packageName: String,
        identifier: String,
        label: String,
        isEditable: Boolean,
        isMultiLine: Boolean = false,
    ): Boolean {
        if (!isEditable) return false
        if (isAddressBar(identifier, label, packageName)) return false
        if (isSearchInput(identifier, label, packageName)) return false
        val id = identifier.lowercase()
        val lbl = label.lowercase()
        if (isMessagingAppPackage(packageName)) return true
        if (MESSAGING_TOKENS.any { id.contains(it) || lbl.contains(it) }) return true
        if (id == "entry" || id.endsWith("_entry")) return true
        return isMultiLine
    }

    /**
     * Matches explicit Send buttons (e.g. WhatsApp `com.whatsapp:id/send`, "Send message", "भेजें")
     * while strictly excluding Voice message/Mic/Attach/Emoji/Camera controls.
     */
    fun isSendButton(identifier: String, label: String): Boolean {
        val id = identifier.substringAfterLast('/').trim().lowercase()
        val lbl = label.trim().lowercase()
        if (id.isEmpty() && lbl.isEmpty()) return false
        if (SEND_BUTTON_EXCLUDED_TOKENS.any { token ->
                id.contains(token) || lbl == token || lbl.startsWith("$token ") || lbl.contains(" $token")
            }
        ) {
            return false
        }
        val idMatches = id == "send" ||
            id == "ib_send" ||
            id == "btn_send" ||
            id.endsWith("_send") ||
            id.startsWith("send_btn") ||
            id.startsWith("send_button") ||
            id.contains("send_message") ||
            id.contains("send_container") ||
            id.contains("compose_send") ||
            id.contains("chat_send") ||
            id.contains("send_icon") ||
            id.contains("action_send")
        val labelMatches = lbl in SEND_BUTTON_EXACT_LABELS ||
            (lbl.startsWith("send ") && lbl.length <= 18)
        return idMatches || labelMatches
    }

    fun findBestSendButtonIndex(
        candidates: List<LiveCandidate>,
        composer: LiveCandidate? = null,
    ): Int? {
        var bestIdx: Int? = null
        var bestScore = Double.NEGATIVE_INFINITY
        candidates.forEachIndexed { idx, c ->
            if (c.isEditable) return@forEachIndexed
            if (c.packageName.contains("inputmethod", ignoreCase = true)) return@forEachIndexed
            if (!isSendButton(c.identifier, c.label)) return@forEachIndexed

            var score = 0.0
            val id = c.identifier.substringAfterLast('/').trim().lowercase()
            val lbl = c.label.trim().lowercase()
            if (id == "send" || id == "ib_send" || id == "btn_send") score += 120.0
            if (lbl in SEND_BUTTON_EXACT_LABELS) score += 100.0
            if (c.isClickable) score += 60.0
            if (composer != null) {
                val verticalDist = kotlin.math.abs(c.centerY - composer.centerY)
                if (verticalDist <= 220.0) score += 90.0 else score -= (verticalDist / 10.0)
                if (c.centerX >= composer.right - 80.0) score += 70.0
                if (c.centerX > composer.centerX) score += 25.0
            } else {
                // Without a composer reference, prefer lower-right Send buttons over top header icons.
                score += (c.centerY / 40.0) + (c.centerX / 40.0)
            }
            if (score > bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }
        return bestIdx
    }

    fun findDraftComposerText(elements: List<ScreenElement>): String? {
        val candidate = elements.firstOrNull { el ->
            if (!el.isEditable || el.isPassword || el.isKeypadOrKeyboard) return@firstOrNull false
            if (isAddressBar(el.identifier, el.label, el.packageName)) return@firstOrNull false
            if (isSearchInput(el.identifier, el.label, el.packageName)) return@firstOrNull false
            val norm = normalizeMessageText(el.label)
            norm.isNotEmpty() && norm !in COMPOSER_PLACEHOLDER_LABELS
        } ?: return null
        return candidate.label.trim()
    }

    /**
     * Returns true if [typedText] appears to still be sitting unsent inside an editable messaging
     * compose box (for example when Enter inserted a newline instead of tapping Send).
     */
    fun didMessageTextRemainUnsent(typedText: String, afterElements: List<ScreenElement>): Boolean {
        val normalizedTyped = normalizeMessageText(typedText)
        if (normalizedTyped.isEmpty()) return false
        val prefix = normalizedTyped.take(18)
        return afterElements.any { el ->
            if (!el.isEditable || el.isPassword || el.isKeypadOrKeyboard) return@any false
            if (isAddressBar(el.identifier, el.label, el.packageName)) return@any false
            if (isSearchInput(el.identifier, el.label, el.packageName)) return@any false
            val normalizedElem = normalizeMessageText(el.label)
            if (normalizedElem.isEmpty() || normalizedElem in COMPOSER_PLACEHOLDER_LABELS) return@any false
            if (normalizedTyped.length <= 5) {
                normalizedElem == normalizedTyped ||
                    normalizedElem.split(' ').contains(normalizedTyped) && el.label.contains('\n')
            } else {
                normalizedElem.contains(normalizedTyped) || normalizedElem.contains(prefix)
            }
        }
    }

    private fun normalizeMessageText(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")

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
        val isMultiLine: Boolean = false,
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
        maxCenterDriftPx: Double = 160.0,
    ): Int? {
        if (candidates.isEmpty()) return null
        val targetIsBar = isAddressBar(target.identifier, target.label, target.packageName)
        val targetPkg = target.packageName.trim()
        val normTargetLabel = target.label.trim().lowercase().replace(Regex("\\s+"), " ")

        var bestIndex: Int? = null
        var bestScore = Double.NEGATIVE_INFINITY

        candidates.forEachIndexed { idx, c ->
            // Hard guard: never cross-match a button from a DIFFERENT app after the user switched screens.
            val candPkg = c.packageName.trim()
            if (targetPkg.isNotEmpty() && candPkg.isNotEmpty() && targetPkg != candPkg) {
                return@forEachIndexed
            }
            // Hard guard: never cross-match a browser URL bar with a webpage input (or vice versa).
            if (targetIsBar != c.isBrowserAddressBar()) return@forEachIndexed
            if (target.isEditable && !c.isEditable && !c.isClickable) return@forEachIndexed

            val dist = hypot(c.centerX - target.centerX, c.centerY - target.centerY)
            val idMatch = target.identifier.isNotBlank() && c.identifier.equals(target.identifier, ignoreCase = true)
            val normCandLabel = c.label.trim().lowercase().replace(Regex("\\s+"), " ")
            val exactLabelMatch = normTargetLabel.isNotEmpty() && normCandLabel == normTargetLabel
            val fuzzyLabelMatch = !exactLabelMatch &&
                normTargetLabel.length >= 3 &&
                normCandLabel.length >= 3 &&
                (normCandLabel.contains(normTargetLabel) || normTargetLabel.contains(normCandLabel))
            val contained = c.contains(target.centerX, target.centerY)

            val strongIdentity = idMatch && exactLabelMatch
            if (!strongIdentity && !exactLabelMatch && !idMatch && !contained && dist > maxCenterDriftPx) {
                return@forEachIndexed
            }
            // Prevent jumping across identical generic labels/IDs far away if a better anchor isn't present.
            if ((idMatch || exactLabelMatch) && !contained && !strongIdentity && dist > 650.0) {
                return@forEachIndexed
            }

            var score = 0.0
            if (idMatch) score += 220.0
            if (exactLabelMatch) score += 160.0
            else if (fuzzyLabelMatch) score += 70.0
            if (contained) score += 65.0
            if (target.isEditable && c.isEditable) score += 80.0
            if (target.isClickable && c.isClickable) score += 45.0
            // Prefer smaller, more specific elements over huge wrapping containers.
            score -= (c.area / 160_000.0).coerceAtMost(45.0)
            score -= (dist / 6.0)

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
