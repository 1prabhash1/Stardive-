package com.example.core.offline

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class OfflineModeSettings(
    val selectedModelId: String? = null,
    val activeVoskModelId: String? = null,
    val activeTinyAsrModelId: String? = null,
    val useTinyAsrOffline: Boolean = false,
    val wifiOnlyDownloads: Boolean = true,
    val skipActionCountdowns: Boolean = false,
    val lastOnlineEngineWire: String = "gemini_live",
    val modelBenchmarksTokPerSec: Map<String, Float> = emptyMap(),
    val hfMetadataOverrides: Map<String, HfFileMetadata> = emptyMap(),
    val lastCatalogRefreshMs: Long = 0L,
    val hybridProtectedFallback: Boolean = true,
    val voiceModifyAppAllowed: Boolean = true,
)

/**
 * Backup-excluded local preferences for Stardive's fully offline mode.
 * Never uploaded and never silently switched back to Online mode.
 */
object OfflineModeStore {

    const val PREFS_NAME = "stardive_offline_mode"
    private const val KEY_SELECTED_MODEL = "selected_gguf_model_id"
    private const val KEY_ACTIVE_VOSK = "active_vosk_model_id"
    private const val KEY_ACTIVE_TINYASR = "active_tinyasr_model_id"
    private const val KEY_USE_TINYASR_OFFLINE = "use_tinyasr_offline"
    private const val KEY_WIFI_ONLY = "wifi_only_downloads"
    private const val KEY_SKIP_COUNTDOWNS = "skip_action_countdowns"
    private const val KEY_LAST_ONLINE_ENGINE = "last_online_engine_wire"
    private const val KEY_BENCHMARKS_JSON = "model_benchmarks_tok_s_json"
    private const val KEY_HF_CACHE_JSON = "hf_metadata_cache_json"
    private const val KEY_HF_CACHE_TS = "hf_metadata_cache_ts"
    private const val KEY_HYBRID_PROTECTED_FALLBACK = "hybrid_protected_fallback"
    private const val KEY_VOICE_MODIFY_APP_ALLOWED = "voice_modify_app_allowed"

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
        val rawTinyAsr = prefs.getString(KEY_ACTIVE_TINYASR, null)?.trim()?.takeIf { it.isNotEmpty() }
        val validTinyAsr = rawTinyAsr?.takeIf { TinyAsrCatalog.isModelInstalled(context, it) }
        val useTinyAsr = prefs.getBoolean(KEY_USE_TINYASR_OFFLINE, validTinyAsr != null)
        val wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true)
        val skipCountdowns = prefs.getBoolean(KEY_SKIP_COUNTDOWNS, false)
        val lastOnline = prefs.getString(KEY_LAST_ONLINE_ENGINE, "gemini_live")
            ?.takeIf { it.isNotBlank() && it != "offline" }
            ?: "gemini_live"
        val benchmarks = decodeBenchmarks(prefs.getString(KEY_BENCHMARKS_JSON, null))
        val hfCache = HuggingFaceCatalogClient.decodeCache(prefs.getString(KEY_HF_CACHE_JSON, null))
        val hfTs = prefs.getLong(KEY_HF_CACHE_TS, 0L)
        val hybridProtected = prefs.getBoolean(KEY_HYBRID_PROTECTED_FALLBACK, true)
        val voiceModifyApp = prefs.getBoolean(KEY_VOICE_MODIFY_APP_ALLOWED, true)

        val next = OfflineModeSettings(
            selectedModelId = validModel,
            activeVoskModelId = validVosk,
            activeTinyAsrModelId = validTinyAsr,
            useTinyAsrOffline = useTinyAsr,
            wifiOnlyDownloads = wifiOnly,
            skipActionCountdowns = skipCountdowns,
            lastOnlineEngineWire = lastOnline,
            modelBenchmarksTokPerSec = benchmarks,
            hfMetadataOverrides = hfCache,
            lastCatalogRefreshMs = hfTs,
            hybridProtectedFallback = hybridProtected,
            voiceModifyAppAllowed = voiceModifyApp,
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
        val cur = current(context)
        val next = cur.copy(
            activeVoskModelId = valid,
            useTinyAsrOffline = if (valid != null) false else cur.useTinyAsrOffline,
        )
        persist(context, next)
    }

    fun selectTinyAsrModel(context: Context, modelId: String?) {
        val valid = modelId?.takeIf { TinyAsrCatalog.isModelInstalled(context, it) }
        val next = current(context).copy(
            activeTinyAsrModelId = valid,
            useTinyAsrOffline = valid != null || TinyAsrCatalog.isSileroVadInstalled(context),
        )
        persist(context, next)
    }

    fun setUseTinyAsrOffline(context: Context, enabled: Boolean) {
        val next = current(context).copy(useTinyAsrOffline = enabled)
        persist(context, next)
    }

    fun setWifiOnlyDownloads(context: Context, wifiOnly: Boolean) {
        val next = current(context).copy(wifiOnlyDownloads = wifiOnly)
        persist(context, next)
    }

    fun setSkipActionCountdowns(context: Context, skip: Boolean) {
        val next = current(context).copy(skipActionCountdowns = skip)
        persist(context, next)
    }

    fun setHybridProtectedFallback(context: Context, enabled: Boolean) {
        val next = current(context).copy(hybridProtectedFallback = enabled)
        persist(context, next)
    }

    fun setVoiceModifyAppAllowed(context: Context, enabled: Boolean) {
        val next = current(context).copy(voiceModifyAppAllowed = enabled)
        persist(context, next)
    }

    fun recordModelBenchmark(context: Context, modelId: String, tokPerSec: Float) {
        if (modelId.isBlank() || tokPerSec <= 0f) return
        val cur = current(context)
        val updated = cur.modelBenchmarksTokPerSec.toMutableMap().apply {
            put(modelId, tokPerSec)
        }
        persist(context, cur.copy(modelBenchmarksTokPerSec = updated))
    }

    fun saveHfMetadata(context: Context, metadata: Map<String, HfFileMetadata>) {
        if (metadata.isEmpty()) return
        val cur = current(context)
        val merged = cur.hfMetadataOverrides.toMutableMap().apply {
            putAll(metadata)
        }
        persist(
            context,
            cur.copy(
                hfMetadataOverrides = merged,
                lastCatalogRefreshMs = System.currentTimeMillis(),
            ),
        )
    }

    fun rememberLastOnlineEngine(context: Context, engineWire: String) {
        if (engineWire.isBlank() || engineWire == "offline") return
        val next = current(context).copy(lastOnlineEngineWire = engineWire)
        persist(context, next)
    }

    private fun decodeBenchmarks(raw: String?): Map<String, Float> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val out = linkedMapOf<String, Float>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optDouble(k, 0.0).toFloat()
                if (v > 0f) out[k] = v
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun encodeBenchmarks(map: Map<String, Float>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> if (v > 0f) obj.put(k, v.toDouble()) }
        return obj.toString()
    }

    private fun persist(context: Context, settings: OfflineModeSettings) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (settings.selectedModelId == null) remove(KEY_SELECTED_MODEL)
                else putString(KEY_SELECTED_MODEL, settings.selectedModelId)

                if (settings.activeVoskModelId == null) remove(KEY_ACTIVE_VOSK)
                else putString(KEY_ACTIVE_VOSK, settings.activeVoskModelId)

                if (settings.activeTinyAsrModelId == null) remove(KEY_ACTIVE_TINYASR)
                else putString(KEY_ACTIVE_TINYASR, settings.activeTinyAsrModelId)

                putBoolean(KEY_USE_TINYASR_OFFLINE, settings.useTinyAsrOffline)
                putBoolean(KEY_WIFI_ONLY, settings.wifiOnlyDownloads)
                putBoolean(KEY_SKIP_COUNTDOWNS, settings.skipActionCountdowns)
                putString(KEY_LAST_ONLINE_ENGINE, settings.lastOnlineEngineWire)
                putString(KEY_BENCHMARKS_JSON, encodeBenchmarks(settings.modelBenchmarksTokPerSec))
                putString(KEY_HF_CACHE_JSON, HuggingFaceCatalogClient.encodeCache(settings.hfMetadataOverrides))
                putLong(KEY_HF_CACHE_TS, settings.lastCatalogRefreshMs)
                putBoolean(KEY_HYBRID_PROTECTED_FALLBACK, settings.hybridProtectedFallback)
                putBoolean(KEY_VOICE_MODIFY_APP_ALLOWED, settings.voiceModifyAppAllowed)
            }
            .apply()
        loaded = true
        _state.value = settings
    }
}
