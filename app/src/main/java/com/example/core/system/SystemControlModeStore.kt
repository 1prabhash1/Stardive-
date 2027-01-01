package com.example.core.system

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Determines how Android system operations are executed across BOTH Online and Offline modes:
 * - [DIRECT_API] (System Control toggle ON): execute via authorized Android system APIs and verify real state.
 * - [MANUAL_UI] (System Control toggle OFF): execute via human-like Quick Settings / Settings UI navigation.
 */
enum class SystemExecutionMethod(val wire: String) {
    DIRECT_API("direct_api"),
    MANUAL_UI("manual_ui"),
}

data class ManualNavigationPlan(
    val setting: String,
    val targetAction: String,
    val targetValue: Int?,
    val tileKeywords: List<String>,
    val fallbackSettingsLabel: String,
    val steps: List<String>,
) {
    val summary: String
        get() = "System Control is OFF — use manual UI: ${steps.joinToString(" -> ")}"

    fun toJson(): JSONObject = JSONObject()
        .put("status", "manual_ui_required")
        .put("executionMethod", SystemExecutionMethod.MANUAL_UI.wire)
        .put("directApiBlocked", true)
        .put("setting", setting)
        .put("action", targetAction)
        .apply { if (targetValue != null) put("value", targetValue) }
        .put("tileKeywords", JSONArray(tileKeywords))
        .put("fallbackSettingsLabel", fallbackSettingsLabel)
        .put("steps", JSONArray(steps))
        .put("manualSteps", JSONArray(steps))
        .put("message", summary)
}

object SystemControlModeStore {
    const val PREFS_NAME = "stardive_system_control_mode"
    private const val KEY_DIRECT_ENABLED = "direct_system_control_enabled"

    private val _directEnabled = MutableStateFlow(true)
    val directEnabled: StateFlow<Boolean> = _directEnabled.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): Boolean {
        val value = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DIRECT_ENABLED, true)
        loaded = true
        _directEnabled.value = value
        return value
    }

    fun isDirectEnabled(context: Context): Boolean =
        if (loaded) _directEnabled.value else load(context)

    fun setDirectEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DIRECT_ENABLED, enabled)
            .apply()
        loaded = true
        _directEnabled.value = enabled
    }

    fun activeMethod(context: Context): SystemExecutionMethod =
        if (isDirectEnabled(context)) SystemExecutionMethod.DIRECT_API else SystemExecutionMethod.MANUAL_UI

    /** For unit tests without SharedPreferences side-effects. */
    fun setInMemoryForTest(enabled: Boolean) {
        loaded = true
        _directEnabled.value = enabled
    }

    fun normalizeSettingKey(raw: String): String =
        raw.trim().lowercase().replace("-", "_").replace(" ", "_")

    fun buildManualNavigationPlan(
        setting: String,
        action: String = "toggle",
        value: Int? = null,
    ): ManualNavigationPlan {
        val key = normalizeSettingKey(setting)
        val act = action.trim().lowercase().ifBlank { "toggle" }
        val (keywords, label) = when (key) {
            "flashlight", "torch" -> listOf("Flashlight", "Torch", "Flash") to "Quick Settings -> Flashlight"
            "wifi", "wi_fi" -> listOf("Wi-Fi", "Internet", "WLAN") to "Settings -> Network & internet -> Wi-Fi"
            "internet", "mobile_data", "data", "connectivity" ->
                listOf("Internet", "Mobile data", "Cellular data") to "Settings -> Network & internet -> Mobile data"
            "bluetooth", "bt" -> listOf("Bluetooth", "BT") to "Settings -> Connected devices -> Bluetooth"
            "airplane", "airplane_mode", "flight_mode" ->
                listOf("Airplane mode", "Flight mode") to "Settings -> Network & internet -> Airplane mode"
            "dnd", "do_not_disturb" -> listOf("Do Not Disturb", "Modes", "DND") to "Settings -> Modes / Sound -> Do Not Disturb"
            "location", "gps" -> listOf("Location", "GPS") to "Settings -> Location"
            "hotspot", "tethering" -> listOf("Hotspot", "Mobile Hotspot", "Tethering") to "Settings -> Hotspot & tethering"
            "nfc" -> listOf("NFC") to "Settings -> Connected devices -> NFC"
            "battery_saver", "power_saver" -> listOf("Battery Saver", "Power saving") to "Settings -> Battery -> Battery Saver"
            "brightness", "screen_brightness" -> listOf("Brightness", "Display") to "Quick Settings brightness slider / Settings -> Display"
            "volume", "media_volume", "sound", "ring_volume" ->
                listOf("Volume", "Sound", "Ring") to "Hardware volume UI / Settings -> Sound & vibration"
            "dark_mode", "display", "screen" -> listOf("Dark theme", "Dark mode", "Display") to "Settings -> Display"
            else -> listOf(setting.replace('_', ' ')) to "Settings -> ${setting.replace('_', ' ')}"
        }

        val actionText = when {
            value != null -> "set $key to $value%"
            act in setOf("on", "enable", "true") -> "turn ON $key"
            act in setOf("off", "disable", "false") -> "turn OFF $key"
            act in setOf("up", "increase") -> "increase $key"
            act in setOf("down", "decrease") -> "decrease $key"
            act in setOf("mute", "silence") -> "mute $key"
            else -> "toggle $key"
        }

        val steps = if (key in setOf("volume", "media_volume", "ring_volume", "sound")) {
            listOf(
                "Observe the current screen",
                "Open Android Settings -> Sound & vibration (or use visible volume slider)",
                "Adjust the slider/control to $actionText",
                "Observe the updated screen and verify the volume level changed",
            )
        } else {
            listOf(
                "Observe the current screen",
                "Swipe down from the top edge (y=1% -> y=60%) to open Quick Settings",
                "Read visible shortcuts and look for: ${keywords.joinToString(" / ")}",
                "If not visible, swipe down again to expand Quick Settings or scroll left/right through tile pages",
                "If still unavailable in Quick Settings, open Android Settings app and navigate to $label",
                "Tap the target control to $actionText",
                "Observe the updated screen and verify the actual state matches '$actionText'",
            )
        }

        return ManualNavigationPlan(
            setting = key,
            targetAction = act,
            targetValue = value,
            tileKeywords = keywords,
            fallbackSettingsLabel = label,
            steps = steps,
        )
    }
}
