package com.example.core.offline

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OfflineModeSettings(
    val selectedModelId: String? = null,
    val activeVoskModelId: String? = null,
    val wifiOnlyDownloads: Boolean = true,
    val lastOnlineEngineWire: String = "gemini_live",
)

/**
 * Backup-excluded local preferences for Stardive's fully offline mode.
 * Never uploaded and never silently switched back to Online mode.
 */
object OfflineModeStore {

    const val PREFS_NAME = "stardive_offline_mode"
    private const val KEY_SELECTED_MODEL = "selected_gguf_model_id"
    private const val KEY_ACTIVE_VOSK = "active_vosk_model_id"
    private const val KEY_WIFI_ONLY = "wifi_only_downloads"
    private const val KEY_LAST_ONLINE_ENGINE = "last_online_engine_wire"

    private val _state = MutableStateFlow(OfflineModeSettings())
    val state: StateFlow<OfflineModeSettings> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): OfflineModeSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawModel = prefs.getString(KEY_SELECTED_MODEL, null)?.trim()?.takeIf { it.isNotEmpty() }
        val validModel = rawModel?.takeIf { OfflineModelCatalog.isModelDownloaded(context, it) }
        val rawVosk = prefs.getString(KEY_ACTIVE_VOSK, null)?.trim()?.takeIf { it.isNotEmpty() }
        val validVosk = rawVosk?.takeIf { VoskCatalog.isModelInstalled(context, it) }
        val wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true)
        val lastOnline = prefs.getString(KEY_LAST_ONLINE_ENGINE, "gemini_live")
            ?.takeIf { it.isNotBlank() && it != "offline" }
            ?: "gemini_live"

        val next = OfflineModeSettings(
            selectedModelId = validModel,
            activeVoskModelId = validVosk,
            wifiOnlyDownloads = wifiOnly,
            lastOnlineEngineWire = lastOnline,
        )
        loaded = true
        _state.value = next
        return next
    }

    fun current(context: Context): OfflineModeSettings =
        if (loaded) _state.value else load(context)

    fun selectModel(context: Context, modelId: String?) {
        val valid = modelId?.takeIf { OfflineModelCatalog.isModelDownloaded(context, it) }
        val next = current(context).copy(selectedModelId = valid)
        persist(context, next)
    }

    fun selectVoskModel(context: Context, modelId: String?) {
        val valid = modelId?.takeIf { VoskCatalog.isModelInstalled(context, it) }
        val next = current(context).copy(activeVoskModelId = valid)
        persist(context, next)
    }

    fun setWifiOnlyDownloads(context: Context, wifiOnly: Boolean) {
        val next = current(context).copy(wifiOnlyDownloads = wifiOnly)
        persist(context, next)
    }

    fun rememberLastOnlineEngine(context: Context, engineWire: String) {
        if (engineWire.isBlank() || engineWire == "offline") return
        val next = current(context).copy(lastOnlineEngineWire = engineWire)
        persist(context, next)
    }

    private fun persist(context: Context, settings: OfflineModeSettings) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (settings.selectedModelId == null) remove(KEY_SELECTED_MODEL)
                else putString(KEY_SELECTED_MODEL, settings.selectedModelId)

                if (settings.activeVoskModelId == null) remove(KEY_ACTIVE_VOSK)
                else putString(KEY_ACTIVE_VOSK, settings.activeVoskModelId)

                putBoolean(KEY_WIFI_ONLY, settings.wifiOnlyDownloads)
                putString(KEY_LAST_ONLINE_ENGINE, settings.lastOnlineEngineWire)
            }
            .apply()
        loaded = true
        _state.value = settings
    }
}
