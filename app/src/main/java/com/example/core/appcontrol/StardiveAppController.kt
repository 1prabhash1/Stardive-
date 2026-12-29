package com.example.core.appcontrol

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class AppLogoVariant(
    val wire: String,
    val label: String,
    val subtitle: String,
    val aliasClassName: String,
) {
    DEFAULT(
        wire = "default",
        label = "Cosmic Navy",
        subtitle = "Original cyan orbit",
        aliasClassName = "com.example.MainActivityDefault",
    ),
    SOLAR(
        wire = "solar",
        label = "Solar Gold",
        subtitle = "Warm amber horizon",
        aliasClassName = "com.example.MainActivitySolar",
    ),
    EMERALD(
        wire = "emerald",
        label = "Emerald Shield",
        subtitle = "Deep privacy green",
        aliasClassName = "com.example.MainActivityEmerald",
    ),
    CRIMSON(
        wire = "crimson",
        label = "Crimson Pulse",
        subtitle = "High-contrast ruby glow",
        aliasClassName = "com.example.MainActivityCrimson",
    );

    companion object {
        fun parse(raw: String?): AppLogoVariant? {
            val clean = raw.orEmpty().trim().lowercase(Locale.ROOT)
            return when {
                clean.isEmpty() -> null
                clean in setOf("default", "classic", "original", "cosmic", "navy", "blue", "cyan") -> DEFAULT
                clean in setOf("solar", "gold", "yellow", "amber", "sun") -> SOLAR
                clean in setOf("emerald", "green", "shield", "mint") -> EMERALD
                clean in setOf("crimson", "red", "ruby", "pulse") -> CRIMSON
                else -> entries.firstOrNull { it.wire == clean }
            }
        }
    }
}

sealed interface AppSelfCommand {
    data class SwitchEngine(val offline: Boolean) : AppSelfCommand
    data class SwitchInteractionMode(val modeWire: String) : AppSelfCommand
    data class SetSkipCountdowns(val skip: Boolean) : AppSelfCommand
    data class SwitchLogo(val variant: AppLogoVariant) : AppSelfCommand
    data class OpenScreen(val route: String) : AppSelfCommand
    data class SwitchVoice(val voiceQuery: String) : AppSelfCommand
}

object StardiveAppController {

    private const val PREFS_NAME = "stardive_app_control"
    private const val KEY_LOGO = "selected_logo_variant"

    private val _currentLogo = MutableStateFlow(AppLogoVariant.DEFAULT)
    val currentLogo: StateFlow<AppLogoVariant> = _currentLogo.asStateFlow()

    private val _pendingRoutes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val pendingRoutes: SharedFlow<String> = _pendingRoutes.asSharedFlow()

    fun getCurrentLogo(context: Context): AppLogoVariant {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = AppLogoVariant.parse(prefs.getString(KEY_LOGO, null)) ?: AppLogoVariant.DEFAULT
        _currentLogo.value = saved
        return saved
    }

    fun switchLogo(context: Context, variant: AppLogoVariant): AppLogoVariant {
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        for (entry in AppLogoVariant.entries) {
            val state = if (entry == variant) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                pm.setComponentEnabledSetting(
                    ComponentName(appContext.packageName, entry.aliasClassName),
                    state,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOGO, variant.wire)
            .apply()
        _currentLogo.value = variant
        return variant
    }

    fun requestNavigate(route: String) {
        _pendingRoutes.tryEmit(route)
    }

    /**
     * Parses direct natural-language voice commands targeting Stardive itself
     * (used by Offline mode deterministic rules as well as quick app control).
     */
    fun parseVoiceSelfCommand(rawText: String): AppSelfCommand? {
        val lower = rawText.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return null

        // Mode switching: Online / Offline
        if (lower.contains("offline mode") ||
            Regex("""\b(switch|go|turn|enable|set|change)\b.*\boffline\b""").containsMatchIn(lower)
        ) {
            return AppSelfCommand.SwitchEngine(offline = true)
        }
        if (lower.contains("online mode") ||
            Regex("""\b(switch|go|turn|enable|set|change)\b.*\bonline\b""").containsMatchIn(lower)
        ) {
            return AppSelfCommand.SwitchEngine(offline = false)
        }

        // Interaction mode: Act vs Hint
        if (Regex("""\b(hint\s+mode|switch\s+to\s+hint|use\s+hint)\b""").containsMatchIn(lower)) {
            return AppSelfCommand.SwitchInteractionMode("hint")
        }
        if (Regex("""\b(act\s+mode|switch\s+to\s+act|use\s+act)\b""").containsMatchIn(lower)) {
            return AppSelfCommand.SwitchInteractionMode("act")
        }

        // App icon / logo switching
        if (lower.contains("logo") || lower.contains("app icon") || lower.contains("launcher icon")) {
            val variant = when {
                lower.contains("solar") || lower.contains("gold") || lower.contains("amber") -> AppLogoVariant.SOLAR
                lower.contains("emerald") || lower.contains("green") || lower.contains("shield") -> AppLogoVariant.EMERALD
                lower.contains("crimson") || lower.contains("red") || lower.contains("ruby") -> AppLogoVariant.CRIMSON
                lower.contains("default") || lower.contains("classic") || lower.contains("navy") || lower.contains("original") -> AppLogoVariant.DEFAULT
                else -> null
            }
            if (variant != null) return AppSelfCommand.SwitchLogo(variant)
        }

        // In-app screen navigation
        if (lower.contains("live call translate") || lower.contains("call translate") || lower.contains("call translator")) {
            return AppSelfCommand.OpenScreen("live_call_translate")
        }
        if (lower.contains("hint tour") || lower.contains("app tour") || lower.contains("walkthrough")) {
            return AppSelfCommand.OpenScreen("hint_tour")
        }
        if (lower.contains("stardive settings") || lower == "open settings" || lower == "open stardive settings") {
            return AppSelfCommand.OpenScreen("settings")
        }
        if (lower.contains("stardive permissions") || lower.contains("open permissions")) {
            return AppSelfCommand.OpenScreen("permissions")
        }
        if (lower.contains("offline models") || lower.contains("download model")) {
            return AppSelfCommand.OpenScreen("offline_models")
        }
        if (lower.contains("my voice") || lower.contains("voice cloning") || lower.contains("offline speech")) {
            return AppSelfCommand.OpenScreen("offline_speech")
        }

        // Skip countdowns
        if (lower.contains("skip countdown") || lower.contains("skip action countdown")) {
            val disable = lower.contains("off") || lower.contains("disable") || lower.contains("turn off")
            return AppSelfCommand.SetSkipCountdowns(skip = !disable)
        }

        return null
    }

    fun normalizeRouteKey(rawScreen: String?): String? {
        val clean = rawScreen.orEmpty().trim().lowercase(Locale.ROOT)
        return when (clean) {
            "live_call_translate", "call_translate", "translate" -> "live_call_translate"
            "hint_tour", "tour", "guide", "walkthrough" -> "hint_tour"
            "settings" -> "settings"
            "permissions" -> "permissions"
            "offline_models", "models" -> "offline_models"
            "offline_speech", "speech", "my_voice" -> "offline_speech"
            "voice_output", "voices" -> "voice_output"
            "tasks" -> "tasks"
            "home" -> "home"
            else -> null
        }
    }
}
