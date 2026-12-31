package com.example.core.protocol

import android.graphics.BitmapFactory
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Prevents AI tap hallucinations and accidental top-edge / status-bar / wrong-element misclicks.
 * Runs before dispatching any touch gesture or coordinate tap across Live, Custom, and OpenRouter loops.
 */
object TapGroundingGuard {

    sealed class ValidationResult {
        data object Allowed : ValidationResult()
        data class Blocked(
            val code: String,
            val reason: String,
        ) : ValidationResult()
    }

    enum class TargetColor(val label: String) {
        RED("red"),
        ORANGE("orange"),
        YELLOW("yellow"),
        GREEN("green"),
        CYAN("cyan"),
        BLUE("blue"),
        PURPLE("purple"),
        PINK("pink"),
        WHITE("white"),
        BLACK("black");

        fun matchesRgb(pixel: Int): Boolean {
            val hsv = FloatArray(3)
            Color.colorToHSV(pixel, hsv)
            val hue = hsv[0]
            val sat = hsv[1]
            val value = hsv[2]
            return when (this) {
                RED -> (hue <= 18f || hue >= 338f) && sat >= 0.35f && value >= 0.22f
                ORANGE -> hue in 15f..42f && sat >= 0.40f && value >= 0.30f
                YELLOW -> hue in 40f..70f && sat >= 0.35f && value >= 0.35f
                GREEN -> hue in 75f..165f && sat >= 0.28f && value >= 0.20f
                CYAN -> hue in 165f..205f && sat >= 0.30f && value >= 0.22f
                BLUE -> hue in 195f..255f && sat >= 0.30f && value >= 0.20f
                PURPLE -> hue in 255f..305f && sat >= 0.28f && value >= 0.20f
                PINK -> hue in 300f..342f && sat >= 0.25f && value >= 0.30f
                WHITE -> sat <= 0.18f && value >= 0.82f
                BLACK -> value <= 0.18f
            }
        }
    }

    private val STOP_WORDS = setOf(
        "the", "a", "an", "on", "in", "at", "to", "of", "for", "from", "with", "this", "that",
        "my", "screen", "page", "app", "please", "now", "just", "click", "tap", "press", "hit",
        "touch", "select", "open", "button", "icon", "item", "option", "dot", "circle", "box",
        "link", "control", "element", "here", "there", "one",
    )

    private val VISUAL_SHAPE_WORDS = setOf(
        "dot", "circle", "square", "triangle", "star", "oval", "pill", "badge", "marker",
        "pin", "point", "target", "indicator", "icon", "shape", "button",
    )

    private val STATUS_BAR_INTENT_WORDS = setOf(
        "notification", "notifications", "status bar", "statusbar", "quick settings",
        "shade", "battery", "wifi", "wi-fi", "clock", "time", "signal", "airplane",
    )

    private val TOP_EDGE_INTENT_WORDS = setOf(
        "top", "status", "notification", "url", "address", "search", "back", "close", "menu",
        "home", "tab", "tabs", "settings", "gear", "share", "profile", "account", "more",
        "three dots", "3 dots", "hamburger", "toolbar", "header",
    )

    private val DIRECT_TAP_UTTERANCE_REGEX = Regex(
        """^(?:please\s+|can you\s+|could you\s+)?(?:click|tap|press|touch|hit|select)\s+(?:on\s+)?(?:the\s+)?(.+?)(?:\s+on\s+(?:the\s+)?screen|\s+on\s+screen|\s+please|\s+now)?[.!?]*$""",
        RegexOption.IGNORE_CASE,
    )

    fun validateTap(
        action: Action,
        observation: Observation,
        hasObservedScreen: Boolean = true,
        explicitTarget: String = "",
        userUtterance: String = "",
    ): ValidationResult {
        val w = observation.width.coerceAtLeast(1.0)
        val h = observation.height.coerceAtLeast(1.0)

        val matchedEl: ScreenElement?
        val px: Double
        val py: Double
        when (action) {
            is Action.Tap -> {
                val el = observation.element(action.element)
                    ?: return ValidationResult.Blocked(
                        code = "target_not_found",
                        reason = "Element #${action.element} does not exist on the current screen. Call read_screen first; if the target is missing, tell the user it is not on screen.",
                    )
                matchedEl = el
                px = el.centerX
                py = el.centerY
            }
            is Action.TapPoint -> {
                if (!hasObservedScreen && observation.jpegBytes == null) {
                    return ValidationResult.Blocked(
                        code = "screen_not_read_yet",
                        reason = "You have not inspected the current screen yet. Call read_screen(include_image=true) first and only tap if the requested target actually exists.",
                    )
                }
                px = action.x
                py = action.y
                if (!px.isFinite() || !py.isFinite() || px < 4.0 || py < 4.0 || px > w - 2.0 || py > h - 2.0) {
                    return ValidationResult.Blocked(
                        code = "offscreen_or_origin_tap",
                        reason = "Blocked tap at (${px.roundToInt()}, ${py.roundToInt()}): coordinates are out of bounds or at the origin corner.",
                    )
                }
                matchedEl = observation.elementsAt(px, py)
                    .filter { it.width * it.height < w * h * 0.75 }
                    .minByOrNull { it.width * it.height }
            }
            else -> return ValidationResult.Allowed
        }

        val targetPhrase = resolveTargetPhrase(explicitTarget, userUtterance)
        val combinedIntent = "${explicitTarget.trim()} ${userUtterance.trim()}".lowercase()
        val allowsStatusBar = STATUS_BAR_INTENT_WORDS.any { it in combinedIntent }
        val allowsTopEdge = allowsStatusBar || TOP_EDGE_INTENT_WORDS.any { it in combinedIntent }

        // 1. Block accidental taps on the Android SystemUI status bar strip (clock, battery, mic/camera dot).
        if (matchedEl != null &&
            matchedEl.packageName == "com.android.systemui" &&
            (matchedEl.y + matchedEl.height) < h * 0.075 &&
            !allowsStatusBar
        ) {
            return ValidationResult.Blocked(
                code = "status_bar_misclick_blocked",
                reason = "Blocked tap on system status bar (${matchedEl.label.ifBlank { "SystemUI" }}). Do NOT tap top status bar icons or indicator dots unless explicitly asked.",
            )
        }

        // 2. Block ungrounded taps in the very top strip (e.g. LLM normalized y=50..100 or top hallucination).
        val topStripLimit = h * 0.055
        if (action is Action.TapPoint && py < topStripLimit && !allowsStatusBar) {
            val validInteractiveControl = matchedEl != null &&
                matchedEl.packageName != "com.android.systemui" &&
                (matchedEl.isClickable || matchedEl.isEditable) &&
                matchedEl.label.isNotBlank()
            if (!validInteractiveControl) {
                return ValidationResult.Blocked(
                    code = "top_edge_misclick_blocked",
                    reason = "Blocked suspicious top-edge tap at (${px.roundToInt()}, ${py.roundToInt()}): no matching interactive control exists there.",
                )
            }
        }

        // 3. Check explicit color + visual target grounding (e.g. "red dot", "blue circle", "green button").
        val requestedColor = extractRequestedColor(targetPhrase)
        if (requestedColor != null) {
            val labelMatchesByText = matchedEl != null && sharesMeaningfulToken(
                query = targetPhrase,
                candidate = "${matchedEl.label} ${matchedEl.identifier}",
            )
            if (!labelMatchesByText) {
                // Element tap with an unrelated non-empty text label (e.g. tapping "Search" or "9:41" for "red dot").
                if (action is Action.Tap && matchedEl != null && matchedEl.label.isNotBlank() && !isVisualContainer(matchedEl, w, h)) {
                    val bitmapColorFound = checkColorNearPoint(observation, px, py, requestedColor)
                    if (bitmapColorFound != true) {
                        return ValidationResult.Blocked(
                            code = "target_not_found",
                            reason = "Blocked tap on #${matchedEl.index} (\"${matchedEl.label}\"): it does not match '$targetPhrase'. Do NOT click unrelated controls — tell the user clearly that '$targetPhrase' is not present on the screen.",
                        )
                    }
                }
                if (action is Action.TapPoint) {
                    val bitmapColorFound = checkColorNearPoint(observation, px, py, requestedColor)
                    when (bitmapColorFound) {
                        false -> {
                            return ValidationResult.Blocked(
                                code = "target_not_found",
                                reason = "Blocked tap at (${px.roundToInt()}, ${py.roundToInt()}): no ${requestedColor.label} visual target found there. Do NOT guess or click elsewhere — inform the user that '$targetPhrase' is not present on the screen.",
                            )
                        }
                        null -> {
                            // No decodable screenshot available and no matching UI text label -> cannot confirm visual target exists.
                            return ValidationResult.Blocked(
                                code = "visual_target_unverified",
                                reason = "Blocked unverified coordinate tap for '$targetPhrase' at (${px.roundToInt()}, ${py.roundToInt()}): no matching element exists in the UI tree and no screen image confirms it. Call read_screen(include_image=true) first or inform the user it is not on screen.",
                            )
                        }
                        true -> Unit
                    }
                }
            }
        }

        // 4. Block blind raw-coordinate taps into empty space when there is neither a UI element nor a screenshot,
        // or when landing in top-8% empty chrome without top-edge user intent.
        if (action is Action.TapPoint) {
            if (matchedEl == null && observation.jpegBytes == null) {
                return ValidationResult.Blocked(
                    code = "ungrounded_coordinate_tap",
                    reason = "Blocked blind coordinate tap at (${px.roundToInt()}, ${py.roundToInt()}): no UI element sits there and no screenshot was observed. Call read_screen(include_image=true) first.",
                )
            }
            if (py < h * 0.08 && !allowsTopEdge && (matchedEl == null || (!matchedEl.isClickable && matchedEl.label.isBlank()))) {
                return ValidationResult.Blocked(
                    code = "top_edge_misclick_blocked",
                    reason = "Blocked tap at (${px.roundToInt()}, ${py.roundToInt()}) near the top edge where no matching control exists.",
                )
            }
        }

        // 5. Block mismatched element clicks when caller explicitly named a different target (e.g. target="Submit" -> clicked "Cancel"),
        // anywhere on screen when explicitTarget is given, or in the top bar for inferred targets.
        if (action is Action.Tap && matchedEl != null && targetPhrase.isNotBlank()) {
            val isExplicit = explicitTarget.isNotBlank()
            val inTopChrome = py < h * 0.12
            if ((isExplicit || inTopChrome) && matchedEl.label.isNotBlank() && !isVisualContainer(matchedEl, w, h)) {
                val tokens = meaningfulTokens(targetPhrase)
                val labelText = "${matchedEl.label} ${matchedEl.identifier}".trim()
                val labelTokens = meaningfulTokens(matchedEl.label)
                if (tokens.isNotEmpty() &&
                    labelTokens.isNotEmpty() &&
                    !sharesMeaningfulToken(targetPhrase, labelText) &&
                    !(inTopChrome && allowsTopEdge) &&
                    requestedColor == null
                ) {
                    val where = if (inTopChrome) "top bar element" else "element"
                    return ValidationResult.Blocked(
                        code = "target_mismatch",
                        reason = "Blocked tap on $where #${matchedEl.index} (\"${matchedEl.label}\"), which does not match requested target '$targetPhrase'. The screen may have changed — call read_screen(include_image=true) first.",
                    )
                }
            }
        }

        return ValidationResult.Allowed
    }

    internal fun resolveTargetPhrase(explicitTarget: String, userUtterance: String): String {
        val explicit = explicitTarget.trim()
        if (explicit.isNotEmpty()) return explicit
        val clean = userUtterance.trim()
        if (clean.isEmpty()) return ""
        val lower = clean.lowercase()
        // Only infer direct target when utterance is a direct click/tap command rather than a multi-step flow.
        if (Regex("""\b(and|then)\b""").containsMatchIn(lower) || lower.startsWith("open ") || lower.startsWith("launch ")) {
            return ""
        }
        val match = DIRECT_TAP_UTTERANCE_REGEX.matchEntire(clean) ?: return ""
        return match.groupValues.getOrNull(1)?.trim().orEmpty()
    }

    internal fun extractRequestedColor(text: String): TargetColor? {
        val clean = text.trim().lowercase()
        if (clean.isEmpty()) return null
        val words = clean.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        val color = words.firstNotNullOfOrNull { word ->
            TargetColor.entries.firstOrNull { it.label == word }
        } ?: return null
        // Require either a visual noun ("red dot", "blue button") or standalone 1-2 word color target.
        val hasVisualWord = words.any { it in VISUAL_SHAPE_WORDS }
        return if (hasVisualWord || words.size <= 3) color else null
    }

    /**
     * Checks whether [requestedColor] exists within a small radius of (px, py) on [observation.jpegBytes].
     * Returns true if found, false if decoded image does NOT contain that color there,
     * or null if no decodable image bytes are present.
     */
    internal fun checkColorNearPoint(
        observation: Observation,
        px: Double,
        py: Double,
        requestedColor: TargetColor,
    ): Boolean? {
        val bytes = observation.jpegBytes ?: return null
        if (bytes.size < 16) return null
        val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return null
        return try {
            if (bmp.width <= 0 || bmp.height <= 0) return null
            val scaleX = bmp.width.toDouble() / observation.width.coerceAtLeast(1.0)
            val scaleY = bmp.height.toDouble() / observation.height.coerceAtLeast(1.0)
            val bx = (px * scaleX).roundToInt().coerceIn(0, bmp.width - 1)
            val by = (py * scaleY).roundToInt().coerceIn(0, bmp.height - 1)
            val radius = max(10, (min(bmp.width, bmp.height) * 0.04f).roundToInt())
            val minX = (bx - radius).coerceAtLeast(0)
            val maxX = (bx + radius).coerceAtMost(bmp.width - 1)
            val minY = (by - radius).coerceAtLeast(0)
            val maxY = (by + radius).coerceAtMost(bmp.height - 1)
            val step = if (radius >= 24) 2 else 1
            var matches = 0
            var x = minX
            while (x <= maxX) {
                var y = minY
                while (y <= maxY) {
                    val pixel = bmp.getPixel(x, y)
                    if (Color.alpha(pixel) >= 128 && requestedColor.matchesRgb(pixel)) {
                        matches++
                        if (matches >= 3) return true
                    }
                    y += step
                }
                x += step
            }
            false
        } finally {
            bmp.recycle()
        }
    }

    private fun isVisualContainer(el: ScreenElement, screenW: Double, screenH: Double): Boolean {
        if (el.label.isBlank()) return true
        val kindLower = el.kind.lowercase()
        val largeContainer = el.width > screenW * 0.5 && el.height > screenH * 0.35
        return largeContainer || kindLower.contains("webview") || kindLower.contains("canvas") || kindLower.contains("surface")
    }

    private fun meaningfulTokens(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()

    private fun sharesMeaningfulToken(query: String, candidate: String): Boolean {
        val qLower = query.trim().lowercase()
        val cLower = candidate.trim().lowercase()
        if (qLower.isEmpty() || cLower.isEmpty()) return false
        if (cLower.contains(qLower)) return true
        val qTokens = meaningfulTokens(qLower)
        if (qTokens.isEmpty()) return false
        val cTokens = meaningfulTokens(cLower)
        return qTokens.any { qt -> cTokens.any { ct -> ct == qt || ct.contains(qt) || qt.contains(ct) } }
    }
}
