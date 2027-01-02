package com.example.core.gaming

import java.util.Locale

/**
 * Three-Level Low-Latency Command Parser ([FastResponseEngine]):
 *
 * - **LEVEL 1 (`LEVEL_1_IMMEDIATE`):** Pure local regex/token parsing (< 1ms, zero LLM!)
 *   for Gaming Mode activation/exit, long press, double tap, tap, zoom in/out, screenshot,
 *   and simple sequences ("Open the map, zoom in, and take a screenshot").
 * - **LEVEL 2 (`LEVEL_2_PERCEPTION`):** Lightweight screen-perception queries
 *   ("What is happening on the screen?", "Find the settings button", "Where is my character?").
 * - **LEVEL 3 (`LEVEL_3_REASONING`):** Complex gameplay planning routed to Online/Offline AI.
 *
 * Also guards against accidental screenshot / gesture activations during casual speech.
 */
class FastResponseEngine {

    fun parse(rawText: String, gamingModeActive: Boolean = false): ParsedGamingCommand {
        val text = rawText.trim()
        val lower = text.lowercase(Locale.US)
        if (text.isEmpty()) return ParsedGamingCommand.ComplexReasoning(text)

        // 0. Natural autonomous game-solving request (auto-detects & enables Gaming Mode silently)
        if (!NEGATION_OR_QUESTION_PREFIX.containsMatchIn(lower) &&
            SOLVE_OR_COMPLETE_GAME_REGEX.containsMatchIn(lower)
        ) {
            return ParsedGamingCommand.AutoPlayGame(rawText = text, goal = text)
        }

        // 1. Gaming Mode ON / OFF triggers
        if (DISABLE_GAMING_REGEX.containsMatchIn(lower)) {
            return ParsedGamingCommand.ToggleGamingMode(text, enable = false)
        }
        ENABLE_GAMING_REGEX.find(lower)?.let { match ->
            val gameHint = match.groupValues.getOrNull(1)?.trim().orEmpty()
                .removePrefix("a ").removePrefix("the ")
            return ParsedGamingCommand.ToggleGamingMode(text, enable = true, gameHint = gameHint)
        }
        if (HELP_GAMEPLAY_REGEX.containsMatchIn(lower) && !gamingModeActive) {
            return ParsedGamingCommand.ToggleGamingMode(text, enable = true)
        }

        // 2. Multi-step sequence splitting ("open the map, zoom in, and take a screenshot")
        val segments = splitCompoundCommand(lower)
        if (segments.size >= 2) {
            val parsedSteps = segments.mapNotNull { seg -> parseSingleGesture(seg, seg) }
            if (parsedSteps.size >= 2) {
                return ParsedGamingCommand.GestureSequence(text, parsedSteps)
            }
        }

        // 3. Single Level 1 immediate gesture
        parseSingleGesture(text, lower)?.let { single ->
            // Prevent accidental conversational triggers when Gaming Mode is OFF.
            val isExplicitSafe = single.type == GestureType.THREE_FINGER_SCREENSHOT ||
                single.type == GestureType.LONG_PRESS ||
                single.type == GestureType.DOUBLE_TAP ||
                single.type == GestureType.PINCH_ZOOM_IN ||
                single.type == GestureType.PINCH_ZOOM_OUT
            if (gamingModeActive || isExplicitSafe) {
                return single
            }
        }

        // 4. Level 2 lightweight perception query
        if (gamingModeActive || PERCEPTION_STRONG_REGEX.containsMatchIn(lower)) {
            PERCEPTION_QUERY_REGEX.find(lower)?.let {
                return ParsedGamingCommand.PerceptionQuery(text, focus = extractFocusTarget(lower))
            }
        }

        // 5. Fallback to Level 3 full AI reasoning
        return ParsedGamingCommand.ComplexReasoning(text)
    }

    private fun parseSingleGesture(rawSegment: String, lower: String): ParsedGamingCommand.SingleGesture? {
        // Guard against questions/negations like "don't take a screenshot" or "how do I zoom in?"
        if (NEGATION_OR_QUESTION_PREFIX.containsMatchIn(lower)) return null

        // Three-finger screenshot / capture screen
        if (SCREENSHOT_REGEX.containsMatchIn(lower)) {
            return ParsedGamingCommand.SingleGesture(
                rawText = rawSegment,
                type = GestureType.THREE_FINGER_SCREENSHOT,
            )
        }

        // Double tap (must precede single tap check!)
        DOUBLE_TAP_REGEX.find(lower)?.let { m ->
            val target = cleanTarget(m.groupValues.getOrNull(1).orEmpty())
            return ParsedGamingCommand.SingleGesture(
                rawText = rawSegment,
                type = GestureType.DOUBLE_TAP,
                targetHint = target,
                normalizedTarget = if (target.isEmpty() || target == "here") TouchPoint(0.5f, 0.5f) else null,
            )
        }

        // Long press / hold
        LONG_PRESS_REGEX.find(lower)?.let { m ->
            val durationMs = parseHoldDurationMs(lower)
            val target = cleanTarget(m.groupValues.getOrNull(1).orEmpty())
            return ParsedGamingCommand.SingleGesture(
                rawText = rawSegment,
                type = GestureType.LONG_PRESS,
                targetHint = target,
                normalizedTarget = if (target.isEmpty() || target == "here") TouchPoint(0.5f, 0.5f) else null,
                durationMs = durationMs,
            )
        }

        // Two-finger zoom in / out
        if (ZOOM_IN_REGEX.containsMatchIn(lower)) {
            val target = extractZoomArea(lower)
            return ParsedGamingCommand.SingleGesture(
                rawText = rawSegment,
                type = GestureType.PINCH_ZOOM_IN,
                targetHint = target,
                normalizedTarget = TouchPoint(0.5f, 0.5f),
                zoomDistancePx = if (lower.contains("lot") || lower.contains("more")) 380f else GestureSpec.DEFAULT_ZOOM_DISTANCE_PX,
            )
        }
        if (ZOOM_OUT_REGEX.containsMatchIn(lower)) {
            val target = extractZoomArea(lower)
            return ParsedGamingCommand.SingleGesture(
                rawText = rawSegment,
                type = GestureType.PINCH_ZOOM_OUT,
                targetHint = target,
                normalizedTarget = TouchPoint(0.5f, 0.5f),
                zoomDistancePx = if (lower.contains("lot") || lower.contains("more")) 380f else GestureSpec.DEFAULT_ZOOM_DISTANCE_PX,
            )
        }

        // Simple tap / open named game control (e.g., "open the map", "tap start")
        OPEN_OR_TAP_REGEX.find(lower)?.let { m ->
            val target = cleanTarget(m.groupValues.getOrNull(1).orEmpty())
            if (target.isNotEmpty() && target.length <= 28) {
                return ParsedGamingCommand.SingleGesture(
                    rawText = rawSegment,
                    type = GestureType.TAP,
                    targetHint = target,
                    normalizedTarget = if (target == "here" || target == "center") TouchPoint(0.5f, 0.5f) else null,
                )
            }
        }

        return null
    }

    private fun splitCompoundCommand(lower: String): List<String> {
        if (!lower.contains(" and ") && !lower.contains(" then ") && !lower.contains(",")) return listOf(lower)
        return lower
            .split(Regex("""\s*(?:,|\bthen\b|\band\b)\s*"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun parseHoldDurationMs(lower: String): Long {
        val secMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:s|sec|secs|second|seconds)\b""").find(lower)
        if (secMatch != null) {
            val sec = secMatch.groupValues[1].toDoubleOrNull() ?: 0.65
            return (sec * 1000.0).toLong().coerceIn(GestureSpec.MIN_LONG_PRESS_MS, GestureSpec.MAX_LONG_PRESS_MS)
        }
        val msMatch = Regex("""(\d+)\s*(?:ms|millis|milliseconds)\b""").find(lower)
        if (msMatch != null) {
            return (msMatch.groupValues[1].toLongOrNull() ?: 650L)
                .coerceIn(GestureSpec.MIN_LONG_PRESS_MS, GestureSpec.MAX_LONG_PRESS_MS)
        }
        return GestureSpec.DEFAULT_LONG_PRESS_MS
    }

    private fun extractZoomArea(lower: String): String {
        val m = Regex("""zoom\s+(?:in|out)\s+(?:on\s+|at\s+)?(?:the\s+)?([a-z0-9 ]{2,20})""").find(lower)
        return cleanTarget(m?.groupValues?.getOrNull(1).orEmpty())
    }

    private fun extractFocusTarget(lower: String): String {
        val m = Regex("""(?:find|where\s+is|locate)\s+(?:the\s+|my\s+)?([a-z0-9 ]{2,24})""").find(lower)
        return cleanTarget(m?.groupValues?.getOrNull(1).orEmpty())
    }

    private fun cleanTarget(raw: String): String =
        raw.trim()
            .removePrefix("the ")
            .removePrefix("this ")
            .removePrefix("on ")
            .removePrefix("at ")
            .replace(Regex("""\bfor\s+\d+(?:\.\d+)?\s*(?:s|sec|secs|second|seconds|ms)\b"""), "")
            .replace(Regex("""[?.!,]+$"""), "")
            .trim()

    companion object {
        private val SOLVE_OR_COMPLETE_GAME_REGEX = Regex(
            """\b(?:let'?s\s+)?(?:solve|complete|finish|beat|win|clear|play(?:\s+the)?\s+complete|play\s+and\s+(?:solve|complete|finish|beat|win)|play)\s+(?:the\s+|this\s+|a\s+)?(?:game|puzzle|level|stage|quiz|challenge|match)(?:\s+(?:present\s+)?(?:on|in)\s+(?:the\s+)?screen)?\b|\b(?:solve|complete|finish|beat)\s+(?:what'?s|the\s+one)\s+(?:on|in)\s+(?:the\s+)?screen\b""",
        )
        private val ENABLE_GAMING_REGEX = Regex("""\b(?:start|enable|activate|enter|turn\s+on)\s+gaming\s+mode\b|\bplay\s+(?:the\s+game\s+|a\s+game\s*)?([a-z0-9 ]{2,24})?$""")
        private val DISABLE_GAMING_REGEX = Regex("""\b(?:stop|exit|disable|deactivate|leave|turn\s+off|end)\s+gaming\s+mode\b""")
        private val HELP_GAMEPLAY_REGEX = Regex("""\bhelp\s+(?:me\s+)?(?:in|with|during)\s+(?:this\s+|the\s+)?game\b|\bhelp\s+during\s+gameplay\b""")
        private val NEGATION_OR_QUESTION_PREFIX = Regex("""^(?:don'?t|do\s+not|never|avoid|how\s+to|how\s+do|why\s+did|can\s+you\s+explain)\b""")

        private val SCREENSHOT_REGEX = Regex("""\b(?:take\s+(?:a\s+)?screenshot|three[\s-]finger\s+screenshot|capture\s+(?:the\s+)?(?:game\s+)?screen|screenshot)\b""")
        private val DOUBLE_TAP_REGEX = Regex("""\b(?:double[\s-]tap|tap\s+twice)(?:\s+(?:on|at|the)?\s*([a-z0-9 ]{1,24}))?\b""")
        private val LONG_PRESS_REGEX = Regex("""\b(?:long[\s-]press|hold|keep\s+pressing)(?:\s+(?:on|at|the)?\s*([a-z0-9 ]{1,28}))?\b""")
        private val ZOOM_IN_REGEX = Regex("""\b(?:zoom\s+in|pinch\s+out|magnify)\b""")
        private val ZOOM_OUT_REGEX = Regex("""\b(?:zoom\s+out|pinch\s+in|shrink)\b""")
        private val OPEN_OR_TAP_REGEX = Regex("""^(?:tap|click|press|open)\s+(?:the\s+)?([a-z0-9 ]{1,24})$""")

        private val PERCEPTION_STRONG_REGEX = Regex("""\b(?:find\s+(?:the\s+)?settings\s+button|where\s+is\s+my\s+character|what\s+is\s+happening\s+on\s+the\s+screen)\b""")
        private val PERCEPTION_QUERY_REGEX = Regex("""\b(?:what\s+is\s+happening|find\s+(?:the\s+)?|where\s+is\s+|show\s+my\s+health|check\s+score|locate\s+)\b""")
    }
}
