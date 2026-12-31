package com.example.core.protocol

/**
 * Parses spoken voice commands that are permitted to modify Stardive app settings or navigation.
 * Callers MUST only execute these actions when the input originates from spoken voice audio
 * (and while the user's voice-modify permission toggle is enabled).
 */
sealed interface AppVoiceAction {
    data class ChangeTheme(val themeWire: String, val displayName: String) : AppVoiceAction
    data class SwitchEngineMode(val engineWire: String, val displayName: String) : AppVoiceAction
    data class SetSkipCountdowns(val skip: Boolean) : AppVoiceAction
    data class SetHybridProtectedFallback(val enabled: Boolean) : AppVoiceAction
    data class SetSpeakReplies(val enabled: Boolean) : AppVoiceAction
    data class SetWifiOnlyDownloads(val wifiOnly: Boolean) : AppVoiceAction
    data class SetSpeechRate(val rate: Float, val label: String) : AppVoiceAction
    data class SetInteractionMode(val mode: InteractionMode) : AppVoiceAction
    data class NavigateTo(val route: String, val label: String) : AppVoiceAction
}

object AppVoiceCommandHandler {

    private val THEME_NAMES = listOf(
        "blue" to "Blue",
        "orange" to "Orange",
        "green" to "Green",
        "purple" to "Purple",
        "red" to "Red",
        "teal" to "Teal",
        "gold" to "Gold",
    )

    private val THEME_VERB_PATTERN = Regex(
        """\b(?:change|set|switch|make|update|turn)\b.*\b(?:theme|color|colour|logo)\b""",
    )

    private val THEME_DIRECT_PATTERN = Regex(
        """^(?:use|apply|select)\s+(?:the\s+)?(blue|orange|green|purple|red|teal|gold)(?:\s+theme)?$""",
    )

    private val SPEED_NUMERIC_PATTERN = Regex(
        """\b(?:speech|voice|speaking|tts)?\s*(?:speed|rate)\s*(?:to\s*)?([01](?:\.\d+)?)\s*x?\b""",
    )

    fun parse(raw: String): AppVoiceAction? {
        val text = raw.trim()
            .lowercase()
            .replace(Regex("""[.,!?;:]+$"""), "")
            .replace(Regex("""\s+"""), " ")
        if (text.length < 4 || text.length > 140) return null

        // 1. App Theme (and logo color)
        if (THEME_VERB_PATTERN.containsMatchIn(text)) {
            THEME_NAMES.firstOrNull { (wire, _) ->
                Regex("""\b$wire\b""").containsMatchIn(text)
            }?.let { (wire, name) ->
                return AppVoiceAction.ChangeTheme(wire, name)
            }
        }
        THEME_DIRECT_PATTERN.find(text)?.groupValues?.getOrNull(1)?.let { wire ->
            THEME_NAMES.firstOrNull { it.first == wire }?.let { (_, name) ->
                return AppVoiceAction.ChangeTheme(wire, name)
            }
        }

        // 2. Online / Offline / Engine Mode switching
        if (Regex("""\b(?:switch|go|change|set|turn|enable)\b.*\boffline\s+mode\b""").containsMatchIn(text) ||
            text == "offline mode" || text == "go offline" || text == "use offline"
        ) {
            return AppVoiceAction.SwitchEngineMode("offline", "Offline")
        }
        if (Regex("""\b(?:switch|go|change|set|turn|enable)\b.*\bonline\s+mode\b""").containsMatchIn(text) ||
            text == "online mode" || text == "go online" || text == "use online"
        ) {
            return AppVoiceAction.SwitchEngineMode("online_restore", "Online")
        }
        if (Regex("""\b(?:switch|change|set|use)\b.*\bopen\s*router\b""").containsMatchIn(text)) {
            return AppVoiceAction.SwitchEngineMode("open_router", "OpenRouter + STT")
        }
        if (Regex("""\b(?:switch|change|set|use)\b.*\bcustom\s*(?:ai|provider|server)\b""").containsMatchIn(text)) {
            return AppVoiceAction.SwitchEngineMode("custom_provider", "Custom AI Provider")
        }
        if (Regex("""\b(?:switch|change|set|use)\b.*\bgemini(?:\s+live|\s+4)?\s*(?:mode|engine)?\b""").containsMatchIn(text) &&
            !text.contains("write") && !text.contains("ask")
        ) {
            return AppVoiceAction.SwitchEngineMode("gemini_live", "Gemini 4 Live")
        }

        // 3. Interaction Mode (Act vs Hint)
        if (Regex("""\b(?:switch|change|set|use|go)\b.*\bhint\s+mode\b""").containsMatchIn(text) || text == "hint mode") {
            return AppVoiceAction.SetInteractionMode(InteractionMode.HINT)
        }
        if (Regex("""\b(?:switch|change|set|use|go)\b.*\bact\s+mode\b""").containsMatchIn(text) || text == "act mode") {
            return AppVoiceAction.SetInteractionMode(InteractionMode.ACT)
        }

        // 4. Safety: Skip action countdowns
        if (Regex("""\b(?:skip|disable|turn\s+off)\b.*\bcountdowns?\b""").containsMatchIn(text)) {
            return AppVoiceAction.SetSkipCountdowns(true)
        }
        if (Regex("""\b(?:enable|restore|turn\s+on|use)\b.*\bcountdowns?\b""").containsMatchIn(text)) {
            return AppVoiceAction.SetSkipCountdowns(false)
        }

        // 5. Hybrid protected-screen offline fallback
        if (text.contains("hybrid") || (text.contains("protected screen") && text.contains("offline"))) {
            if (Regex("""\b(?:disable|turn\s+off|stop)\b""").containsMatchIn(text)) {
                return AppVoiceAction.SetHybridProtectedFallback(false)
            }
            if (Regex("""\b(?:enable|turn\s+on|use|activate)\b""").containsMatchIn(text)) {
                return AppVoiceAction.SetHybridProtectedFallback(true)
            }
        }

        // 6. Spoken replies toggle
        if (Regex("""\b(?:mute|disable|turn\s+off|stop)\b.*\b(?:voice\s+replies|spoken\s+replies|speaking\s+replies)\b""").containsMatchIn(text)) {
            return AppVoiceAction.SetSpeakReplies(false)
        }
        if (Regex("""\b(?:unmute|enable|turn\s+on)\b.*\b(?:voice\s+replies|spoken\s+replies)\b""").containsMatchIn(text)) {
            return AppVoiceAction.SetSpeakReplies(true)
        }

        // 7. Wi-Fi only downloads toggle
        if (text.contains("wi-fi only") || text.contains("wifi only")) {
            if (Regex("""\b(?:disable|turn\s+off)\b""").containsMatchIn(text)) {
                return AppVoiceAction.SetWifiOnlyDownloads(false)
            }
            if (Regex("""\b(?:enable|turn\s+on)\b""").containsMatchIn(text)) {
                return AppVoiceAction.SetWifiOnlyDownloads(true)
            }
        }

        // 8. Speech speed
        SPEED_NUMERIC_PATTERN.find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { parsed ->
            val clamped = parsed.coerceIn(0.6f, 1.8f)
            return AppVoiceAction.SetSpeechRate(clamped, "${clamped}x")
        }
        if (Regex("""\b(?:speak|voice|speech|talk)\s+slower\b|\bslow\s+(?:speech|voice)\s+speed\b""").containsMatchIn(text)) {
            return AppVoiceAction.SetSpeechRate(0.85f, "0.85x")
        }
        if (Regex("""\b(?:speak|voice|speech|talk)\s+faster\b|\bfast\s+(?:speech|voice)\s+speed\b""").containsMatchIn(text)) {
            return AppVoiceAction.SetSpeechRate(1.3f, "1.3x")
        }
        if (Regex("""\bnormal\s+(?:speech|voice|speaking)\s+speed\b|\breset\s+(?:speech|voice)\s+speed\b""").containsMatchIn(text)) {
            return AppVoiceAction.SetSpeechRate(1.0f, "1.0x")
        }

        // 9. In-app navigation
        if (Regex("""^(?:open|go\s+to|show)\s+(?:the\s+)?(?:app\s+)?(.+)$""").containsMatchIn(text)) {
            return when {
                text.contains("api key") || text.contains("api setup") ->
                    AppVoiceAction.NavigateTo("api_setup", "API Key Setup")
                text.contains("permission") ->
                    AppVoiceAction.NavigateTo("permissions", "Permissions & Control")
                text.contains("offline speech") || text.contains("vosk") || text.contains("piper") ->
                    AppVoiceAction.NavigateTo("offline_mode/SPEECH", "Offline Speech")
                text.contains("offline mode") || text.contains("offline model") ->
                    AppVoiceAction.NavigateTo("offline_mode/MODELS", "Offline Mode")
                text.contains("voice output") ->
                    AppVoiceAction.NavigateTo("voice_output", "Voice Output")
                text.contains("model spec") ->
                    AppVoiceAction.NavigateTo("model_specification", "Model Specification")
                text.contains("task") ->
                    AppVoiceAction.NavigateTo("tasks", "Scheduled Tasks")
                text.contains("wake word") ->
                    AppVoiceAction.NavigateTo("wake_word", "Custom Wake Word")
                text.contains("personalization") ->
                    AppVoiceAction.NavigateTo("personalization", "Personalization")
                text.contains("system access") || text.contains("memory") || text.contains("journal") || text.contains("notification rule") ->
                    AppVoiceAction.NavigateTo("system_access", "System Access & Memory")
                text.contains("learning") ->
                    AppVoiceAction.NavigateTo("learning", "Learning & Memory")
                text.contains("settings") ->
                    AppVoiceAction.NavigateTo("settings", "Settings")
                text.contains("home") ->
                    AppVoiceAction.NavigateTo("home", "Home")
                else -> null
            }
        }
        return null
    }
}
