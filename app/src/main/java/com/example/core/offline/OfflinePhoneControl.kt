package com.example.core.offline

import android.content.Context
import com.example.core.appcontrol.AppSelfCommand
import com.example.core.appcontrol.StardiveAppController
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScrollDirection
import com.example.core.safety.ScreenPrivacyGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface FixedOfflineCommand {
    data class OpenApp(val appName: String) : FixedOfflineCommand
    data class Call(val target: String) : FixedOfflineCommand
    data class SetAlarm(val hour24: Int, val minute: Int, val label: String = "Stardive Alarm") : FixedOfflineCommand
    data class SetTorch(val enabled: Boolean) : FixedOfflineCommand
    data class SetVolume(val direction: VolumeAction, val percent: Int? = null) : FixedOfflineCommand
    data object GoHome : FixedOfflineCommand
    data object GoBack : FixedOfflineCommand
    data class Scroll(val direction: ScrollDirection) : FixedOfflineCommand
    data object ReadScreen : FixedOfflineCommand
    data object Stop : FixedOfflineCommand
    data class AppControl(val command: AppSelfCommand) : FixedOfflineCommand
}

enum class VolumeAction {
    UP,
    DOWN,
    MUTE,
    SET_PERCENT,
}

/**
 * Deterministic fixed-rule parser executed BEFORE the local LLM.
 * Supports English and basic Hindi commands for open app, call, alarm, torch,
 * volume, home, back, scroll, read screen, and stop.
 */
object OfflineFixedRuleParser {

    private val alarmRegex = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.|बजे)?""", RegexOption.IGNORE_CASE)
    private val percentRegex = Regex("""(\d{1,3})\s*%?""")

    fun parse(rawInput: String): FixedOfflineCommand? {
        val text = rawInput.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)
            .replace(Regex("[.!?।]+$"), "")
            .trim()

        // Stop
        if (lower in setOf("stop", "cancel", "halt", "abort", "रुको", "बंद करो", "रोको")) {
            return FixedOfflineCommand.Stop
        }

        // Stardive app self-control (voice commands to switch logo, screen, skip-countdown, mode)
        StardiveAppController.parseVoiceSelfCommand(text)?.let {
            return FixedOfflineCommand.AppControl(it)
        }

        // Home
        if (lower in setOf("home", "go home", "home screen", "open home", "होम", "होम पर जाओ", "होम स्क्रीन")) {
            return FixedOfflineCommand.GoHome
        }

        // Back
        if (lower in setOf("back", "go back", "previous", "वापस", "वापस जाओ", "पीछे जाओ")) {
            return FixedOfflineCommand.GoBack
        }

        // Read screen
        if (lower.contains("read screen") ||
            lower.contains("read the screen") ||
            lower.contains("what's on screen") ||
            lower.contains("whats on screen") ||
            lower.contains("what is on screen") ||
            lower.contains("स्क्रीन पढ़ो") ||
            lower.contains("स्क्रीन पर क्या है")
        ) {
            return FixedOfflineCommand.ReadScreen
        }

        // Scroll
        if (lower.contains("scroll down") || lower.contains("नीचे स्क्रॉल")) {
            return FixedOfflineCommand.Scroll(ScrollDirection.DOWN)
        }
        if (lower.contains("scroll up") || lower.contains("ऊपर स्क्रॉल")) {
            return FixedOfflineCommand.Scroll(ScrollDirection.UP)
        }

        // Torch / Flashlight
        val mentionsTorch = lower.contains("torch") || lower.contains("flashlight") ||
            lower.contains("flash light") || lower.contains("टॉर्च") || lower.contains("फ्लैशलाइट")
        if (mentionsTorch) {
            val turnOff = lower.contains("off") || lower.contains("disable") ||
                lower.contains("बंद") || lower.contains("ऑफ")
            return FixedOfflineCommand.SetTorch(enabled = !turnOff)
        }

        // Volume
        val mentionsVolume = lower.contains("volume") || lower.contains("sound") ||
            lower.contains("mute") || lower.contains("आवाज") || lower.contains("आवाज़") || lower.contains("वॉल्यूम")
        if (mentionsVolume) {
            return when {
                lower.contains("mute") || lower.contains("silent") || lower.contains("म्यूट") ->
                    FixedOfflineCommand.SetVolume(VolumeAction.MUTE)
                lower.contains("up") || lower.contains("increase") || lower.contains("louder") ||
                    lower.contains("raise") || lower.contains("बढ़ाओ") ->
                    FixedOfflineCommand.SetVolume(VolumeAction.UP)
                lower.contains("down") || lower.contains("decrease") || lower.contains("quieter") ||
                    lower.contains("lower") || lower.contains("कम") ->
                    FixedOfflineCommand.SetVolume(VolumeAction.DOWN)
                else -> {
                    val pct = percentRegex.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    if (pct != null) {
                        FixedOfflineCommand.SetVolume(VolumeAction.SET_PERCENT, pct.coerceIn(0, 100))
                    } else {
                        FixedOfflineCommand.SetVolume(VolumeAction.UP)
                    }
                }
            }
        }

        // Alarm
        if (lower.contains("alarm") || lower.contains("wake me") || lower.contains("अलार्म")) {
            val m = alarmRegex.find(lower)
            if (m != null) {
                var hour = m.groupValues[1].toIntOrNull() ?: 7
                val minute = m.groupValues[2].toIntOrNull() ?: 0
                val meridiem = m.groupValues[3].lowercase(Locale.ROOT)
                if (meridiem.startsWith("p") && hour in 1..11) hour += 12
                if (meridiem.startsWith("a") && hour == 12) hour = 0
                if (hour in 0..23 && minute in 0..59) {
                    return FixedOfflineCommand.SetAlarm(hour24 = hour, minute = minute)
                }
            }
        }

        // Call (ALWAYS gated by confirmation!)
        val callPrefixes = listOf("call ", "dial ", "phone ", "ring ")
        for (prefix in callPrefixes) {
            if (lower.startsWith(prefix)) {
                val target = text.substring(prefix.length).trim()
                if (target.isNotEmpty()) return FixedOfflineCommand.Call(target)
            }
        }
        val hindiCallMatch = Regex("""(.+?)\s*को\s*(?:कॉल|फ़ोन|फोन)\s*करो""").find(text)
        if (hindiCallMatch != null) {
            val target = hindiCallMatch.groupValues[1].trim()
            if (target.isNotEmpty()) return FixedOfflineCommand.Call(target)
        }

        // Open app
        val openPrefixes = listOf("open ", "launch ", "start ")
        for (prefix in openPrefixes) {
            if (lower.startsWith(prefix)) {
                val app = text.substring(prefix.length).trim()
                if (app.isNotEmpty()) return FixedOfflineCommand.OpenApp(app)
            }
        }
        val hindiOpenMatch = Regex("""(.+?)\s*खोलो""").find(text)
        if (hindiOpenMatch != null) {
            val app = hindiOpenMatch.groupValues[1].trim()
            if (app.isNotEmpty()) return FixedOfflineCommand.OpenApp(app)
        }

        return null
    }
}

/**
 * Enforces mandatory safety checks for offline phone control:
 * - Always confirm before call, send, delete, or pay.
 * - Never read or type passwords, PINs, CVVs, or OTPs.
 */
object OfflineSafetyGuard {

    private val confirmKeywords = listOf(
        "call", "dial", "phone", "send", "reply", "post", "email", "sms", "message",
        "delete", "remove", "erase", "uninstall", "wipe", "clear all",
        "install", "apk", "download app", "sideload",
        "pay", "payment", "transfer", "upi", "buy", "order", "purchase", "checkout",
        "कॉल", "भेजो", "मैसेज", "डिलीट", "हटाओ", "इनस्टॉल", "पैसे", "पेमेंट", "खरीदो",
    )

    private val otpOrPasswordRegex = Regex(
        """\b(password|passwd|pwd|passcode|otp|one[- ]time[- ]?(?:code|password)|pin|cvv|cvc|2fa|verification code)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun requiresConfirmation(textOrAction: String): Boolean {
        val lower = textOrAction.lowercase(Locale.ROOT)
        return confirmKeywords.any { token ->
            if (token.all { it.isLetter() && it.code < 128 }) {
                Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(lower)
            } else {
                lower.contains(token)
            }
        }
    }

    fun isTypingBlocked(target: ScreenElement?, textToType: String): String? {
        if (target != null && ScreenPrivacyGuard.isSensitiveElement(target)) {
            return "Blocked: Stardive never types into password, PIN, or OTP fields."
        }
        if (otpOrPasswordRegex.containsMatchIn(textToType)) {
            return "Blocked: Stardive never handles passwords or OTP text."
        }
        return null
    }

    fun sanitizeScreenText(elements: List<ScreenElement>): List<String> =
        elements
            .filter { !it.isPassword && !ScreenPrivacyGuard.isSensitiveElement(it) && !it.isKey }
            .mapNotNull { el ->
                val clean = el.label.trim()
                if (clean.isEmpty() || clean == ScreenPrivacyGuard.REDACTED_LABEL) null
                else "${el.index}: $clean"
            }
            .take(40)
}

sealed interface OfflineActionCommand {
    data class Tap(val elementNumber: Int) : OfflineActionCommand
    data class Type(val elementNumber: Int, val text: String) : OfflineActionCommand
    data class Scroll(val direction: ScrollDirection) : OfflineActionCommand
    data object Back : OfflineActionCommand
    data object Home : OfflineActionCommand
    data class OpenApp(val appName: String) : OfflineActionCommand
    data class Reply(val text: String) : OfflineActionCommand
}

sealed interface JsonActionParseResult {
    data class Valid(val command: OfflineActionCommand) : JsonActionParseResult
    data class Rejected(val reason: String) : JsonActionParseResult
}

/**
 * Strict JSON validator for offline model outputs.
 * - Allows ONLY: `tap`, `type`, `scroll`, `back`, `home`, `open_app` (and `reply`).
 * - Rejects raw screen coordinates (`x`, `y`, `cx`, `cy`, `coord`, `coordinates`, `point`).
 * - Requires element numbers strictly within `1..maxElement` (when elements exist).
 */
object OfflineJsonActionParser {

    private val allowedActions = setOf("tap", "type", "scroll", "back", "home", "open_app", "reply")
    private val forbiddenCoordinateKeys = setOf("x", "y", "cx", "cy", "px", "py", "coord", "coords", "coordinates", "point")

    fun parse(rawOutput: String, validElementNumbers: Set<Int>): JsonActionParseResult {
        val jsonText = extractFirstJsonObject(rawOutput)
            ?: return JsonActionParseResult.Rejected("Model did not return a JSON object.")
        val obj = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: return JsonActionParseResult.Rejected("Invalid JSON syntax.")

        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next().lowercase(Locale.ROOT)
            if (key in forbiddenCoordinateKeys) {
                return JsonActionParseResult.Rejected("Raw coordinates ('$key') are not allowed. Use an element number.")
            }
        }

        val action = obj.optString("action", "").trim().lowercase(Locale.ROOT)
        if (action !in allowedActions) {
            return JsonActionParseResult.Rejected("Disallowed action '$action'. Allowed: tap, type, scroll, back, home, open_app.")
        }

        return when (action) {
            "back" -> JsonActionParseResult.Valid(OfflineActionCommand.Back)
            "home" -> JsonActionParseResult.Valid(OfflineActionCommand.Home)
            "open_app" -> {
                val app = obj.optString("app", obj.optString("target", "")).trim()
                if (app.isEmpty()) JsonActionParseResult.Rejected("open_app requires 'app'.")
                else JsonActionParseResult.Valid(OfflineActionCommand.OpenApp(app))
            }
            "scroll" -> {
                val dirRaw = obj.optString("direction", "down").trim()
                val dir = ScrollDirection.parse(dirRaw) ?: ScrollDirection.DOWN
                JsonActionParseResult.Valid(OfflineActionCommand.Scroll(dir))
            }
            "tap" -> {
                val elem = obj.optInt("element", -1)
                if (elem <= 0 || (validElementNumbers.isNotEmpty() && elem !in validElementNumbers)) {
                    JsonActionParseResult.Rejected("tap requires a valid visible 'element' number.")
                } else {
                    JsonActionParseResult.Valid(OfflineActionCommand.Tap(elem))
                }
            }
            "type" -> {
                val elem = obj.optInt("element", -1)
                val text = obj.optString("text", "")
                if (elem <= 0 || (validElementNumbers.isNotEmpty() && elem !in validElementNumbers)) {
                    JsonActionParseResult.Rejected("type requires a valid visible 'element' number.")
                } else if (text.isEmpty()) {
                    JsonActionParseResult.Rejected("type requires non-empty 'text'.")
                } else {
                    JsonActionParseResult.Valid(OfflineActionCommand.Type(elem, text))
                }
            }
            "reply" -> {
                val text = obj.optString("text", "").trim()
                if (text.isEmpty()) JsonActionParseResult.Rejected("reply requires non-empty 'text'.")
                else JsonActionParseResult.Valid(OfflineActionCommand.Reply(text))
            }
            else -> JsonActionParseResult.Rejected("Unsupported action '$action'.")
        }
    }

    private fun extractFirstJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val ch = raw[i]
            when {
                escaped -> escaped = false
                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                !inString && ch == '{' -> depth++
                !inString && ch == '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        return null
    }
}

data class OfflineActionLogEntry(
    val timestampMs: Long,
    val source: String, // "RULE", "MODEL", "SAFETY"
    val action: String,
    val outcome: String, // "OK", "BLOCKED", "CANCELLED", "ERROR"
) {
    fun formattedTime(): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))
}

/**
 * Backup-excluded, strictly local action log (last 100 entries) saved under
 * `noBackupFilesDir/offline_logs/action_log.json`. Never uploaded.
 */
object OfflineActionLogStore {

    private const val MAX_ENTRIES = 100

    private val _entries = MutableStateFlow<List<OfflineActionLogEntry>>(emptyList())
    val entries: StateFlow<List<OfflineActionLogEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    private fun logFile(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_logs/action_log.json")

    fun load(context: Context): List<OfflineActionLogEntry> {
        val file = logFile(context)
        if (!file.isFile) {
            loaded = true
            _entries.value = emptyList()
            return emptyList()
        }
        val parsed = runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        OfflineActionLogEntry(
                            timestampMs = o.optLong("t", 0L),
                            source = o.optString("s", "RULE"),
                            action = o.optString("a", ""),
                            outcome = o.optString("o", "OK"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
        loaded = true
        _entries.value = parsed
        return parsed
    }

    fun append(
        context: Context,
        source: String,
        action: String,
        outcome: String,
    ) {
        val current = if (loaded) _entries.value else load(context)
        val next = (listOf(
            OfflineActionLogEntry(
                timestampMs = System.currentTimeMillis(),
                source = source,
                action = action.take(180),
                outcome = outcome,
            ),
        ) + current).take(MAX_ENTRIES)
        _entries.value = next
        loaded = true
        persist(context, next)
    }

    fun clear(context: Context) {
        _entries.value = emptyList()
        loaded = true
        runCatching { logFile(context).delete() }
    }

    private fun persist(context: Context, entries: List<OfflineActionLogEntry>) {
        runCatching {
            val file = logFile(context)
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            for (e in entries) {
                arr.put(
                    JSONObject()
                        .put("t", e.timestampMs)
                        .put("s", e.source)
                        .put("a", e.action)
                        .put("o", e.outcome),
                )
            }
            file.writeText(arr.toString())
        }
    }
}
