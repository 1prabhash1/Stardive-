package com.example.core.neural

import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.InputTargetResolver
import com.example.core.protocol.Observation
import com.example.core.protocol.ScreenProgressGuard
import com.example.core.protocol.ScrollNavigationGuard
import java.util.Calendar
import kotlin.math.abs

/**
 * Extracts a fixed-width normalized [FloatArray] feature vector ([INPUT_DIM] = 28)
 * from the active screen [Observation], tool/action type, target label, and command context.
 */
object StepFeatureExtractor {

    const val INPUT_DIM = 28

    private val ERROR_KEYWORDS = arrayOf(
        "error",
        "failed",
        "retry",
        "try again",
        "offline",
        "unavailable",
        "blocked",
        "denied",
        "something went wrong",
        "cannot",
        "can't",
        "not found",
    )

    private val RISKY_TARGET_KEYWORDS = arrayOf(
        "send",
        "submit",
        "pay",
        "buy",
        "delete",
        "confirm",
        "post",
        "save",
        "login",
        "sign in",
        "next",
        "continue",
    )

    fun normalizeActionCategory(toolOrActionName: String): String {
        val raw = toolOrActionName.trim().lowercase()
        return when {
            raw == "tap" || raw == "tap_point" || raw.startsWith("tapping") -> "tap"
            raw == "type_text" || raw == "type" || raw == "enter" || raw.startsWith("typing") -> "type_text"
            raw == "scroll" || raw.startsWith("scroll") -> "scroll"
            raw == "open_app" || raw.startsWith("opening") -> "open_app"
            raw == "open_url" -> "open_url"
            raw == "swipe" || raw.startsWith("swip") -> "swipe"
            raw == "reload_page" || raw == "reload" -> "reload"
            raw == "back" || raw == "home" || raw.contains("going back") || raw.contains("going home") -> "navigation"
            raw == "ask_other_ai" || raw == "choose_other_ai" || raw == "ask_other_ai_screenshot" -> "external_ai"
            raw == "draw_shape" || raw == "draw_path" || raw == "clear_drawings" -> "draw"
            else -> "other"
        }
    }

    fun extractFeatures(
        toolName: String,
        targetKey: String,
        observation: Observation?,
        userCommand: String = "",
        repeatedFailures: Int = 0,
    ): FloatArray {
        val features = FloatArray(INPUT_DIM)
        val cat = normalizeActionCategory(toolName)

        // [0..7] Action category one-hot / grouped encoding
        features[0] = if (cat == "tap") 1f else 0f
        features[1] = if (cat == "type_text") 1f else 0f
        features[2] = if (cat == "scroll") 1f else 0f
        features[3] = if (cat == "open_app") 1f else 0f
        features[4] = if (cat == "open_url") 1f else 0f
        features[5] = if (cat == "swipe" || cat == "reload") 1f else 0f
        features[6] = if (cat == "navigation" || cat == "external_ai") 1f else 0f
        features[7] = if (cat == "draw" || cat == "other") 1f else 0f

        // [8..16] Core screen state & target matching features
        val elements = observation?.elements.orEmpty()
        features[8] = (elements.size / 60f).coerceIn(0f, 1f)
        features[9] = if (observation != null && InputTargetResolver.hasVisibleFormTextbox(observation)) 1f else 0f
        features[10] = if (observation?.keyboardVisible == true) 1f else 0f
        features[11] = if (observation != null && ScrollNavigationGuard.isAtTopOfPage(observation)) 1f else 0f
        features[12] = if (observation != null && InputTargetResolver.isBrowserPackage(observation.appPackage)) 1f else 0f
        features[13] = if (observation != null && ScreenProgressGuard.isMediaApp(observation, "$toolName $userCommand")) 1f else 0f
        features[14] = if (ExternalAiBridge.isYouTubeContext(observation, question = targetKey, userUtterance = userCommand)) 1f else 0f
        features[15] = computeTargetMatchScore(observation, targetKey)
        features[16] = (repeatedFailures.coerceAtLeast(0) / 4f).coerceIn(0f, 1f)

        // [17..19] Hashed interaction embeddings
        val pkg = observation?.appPackage.orEmpty().trim().lowercase()
        val normTarget = targetKey.trim().lowercase().take(32)
        features[17] = hashToUnit("$pkg|$cat")
        features[18] = hashToUnit("$cat|$normTarget")
        features[19] = hashToUnit("$pkg|$cat|$normTarget")

        // [20..27] Error-prevention & context signals (v2)
        features[20] = if (
            pkg.contains("launcher") || pkg.contains("trebuchet") || pkg.contains("quickstep")
        ) 1f else 0f
        features[21] = if (pkg.contains("settings")) 1f else 0f

        var hasScrollable = false
        var hasEditable = false
        var clickableCount = 0
        var hasErrorKeyword = false
        for (el in elements) {
            if (el.isScrollable) hasScrollable = true
            if (el.isEditable) hasEditable = true
            if (el.isClickable) clickableCount++
            if (!hasErrorKeyword && el.label.isNotBlank()) {
                val lower = el.label.lowercase()
                if (ERROR_KEYWORDS.any { lower.contains(it) }) {
                    hasErrorKeyword = true
                }
            }
        }
        features[22] = if (hasScrollable) 1f else 0f
        features[23] = if (elements.isEmpty()) 0f else (clickableCount.toFloat() / elements.size).coerceIn(0f, 1f)
        features[24] = if (hasEditable) 1f else 0f
        features[25] = if (hasErrorKeyword) 1f else 0f

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        features[26] = (hour / 23f).coerceIn(0f, 1f)

        features[27] = if (normTarget.isNotEmpty() && RISKY_TARGET_KEYWORDS.any { normTarget.contains(it) }) 1f else 0f

        return features
    }

    private fun computeTargetMatchScore(observation: Observation?, targetKey: String): Float {
        if (observation == null) return 0f
        val clean = targetKey.trim().lowercase()
        if (clean.isEmpty() || clean == "point" || clean == "focus") return 0f
        var best = 0f
        for (el in observation.elements) {
            if (!el.isClickable && !el.isEditable && !el.isScrollable) continue
            val lbl = el.label.trim().lowercase()
            val id = el.identifier.trim().lowercase()
            when {
                lbl == clean || id == clean -> return 1f
                lbl.contains(clean) || (clean.length >= 3 && clean in id) -> {
                    if (best < 0.75f) best = 0.75f
                }
            }
        }
        return best
    }

    private fun hashToUnit(key: String): Float {
        var h = 2166136261L
        for (ch in key) {
            h = h xor ch.code.toLong()
            h *= 16777619L
        }
        val unsigned = (h and 0x7FFFFFFFL).toDouble()
        return (abs(unsigned % 10_000.0) / 10_000.0).toFloat().coerceIn(0f, 1f)
    }
}
