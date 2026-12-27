package com.example.core.wakeword

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class WakeWordConfig(
    val enabled: Boolean = false,
    val phrase: String = "Hey Stardive",
    val sensitivity: Float = 0.6f,
    val templates: List<WakeWordTemplate> = emptyList(),
) {
    val isReady: Boolean get() = templates.isNotEmpty() && phrase.isNotBlank()
}

/**
 * Strictly local on-device storage for custom wake-word settings and
 * compact Log-Mel spectrogram templates. Voice templates never leave the device.
 */
object WakeWordStore {

    private const val PREFS_NAME = "stardive_wakeword"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PHRASE = "phrase"
    private const val KEY_SENSITIVITY = "sensitivity"
    private const val KEY_TEMPLATES = "templates"
    const val MAX_TEMPLATES = 5

    private val _state = MutableStateFlow(WakeWordConfig())
    val state: StateFlow<WakeWordConfig> = _state.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun load(context: Context): WakeWordConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val templates = readTemplates(prefs.getString(KEY_TEMPLATES, null))
        val cfg = WakeWordConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false) && templates.isNotEmpty(),
            phrase = prefs.getString(KEY_PHRASE, "Hey Stardive")?.trim()?.ifBlank { "Hey Stardive" }
                ?: "Hey Stardive",
            sensitivity = prefs.getFloat(KEY_SENSITIVITY, 0.6f).coerceIn(0f, 1f),
            templates = templates,
        )
        loadedFromDisk = true
        _state.value = cfg
        return cfg
    }

    fun current(context: Context): WakeWordConfig {
        return if (loadedFromDisk) _state.value else load(context)
    }

    fun setEnabled(context: Context, enabled: Boolean): WakeWordConfig {
        val cur = current(context)
        val next = cur.copy(enabled = enabled && cur.isReady)
        save(context, next)
        return next
    }

    fun setPhrase(context: Context, phrase: String): WakeWordConfig {
        val clean = phrase.trim().take(40).ifBlank { "Hey Stardive" }
        val next = current(context).copy(phrase = clean)
        save(context, next)
        return next
    }

    fun setSensitivity(context: Context, sensitivity: Float): WakeWordConfig {
        val next = current(context).copy(sensitivity = sensitivity.coerceIn(0f, 1f))
        save(context, next)
        return next
    }

    fun addTemplate(context: Context, template: WakeWordTemplate): WakeWordConfig {
        val cur = current(context)
        val nextTemplates = (cur.templates + template).takeLast(MAX_TEMPLATES)
        val next = cur.copy(templates = nextTemplates)
        save(context, next)
        return next
    }

    fun removeTemplate(context: Context, id: String): WakeWordConfig {
        val cur = current(context)
        val nextTemplates = cur.templates.filterNot { it.id == id }
        val next = cur.copy(
            templates = nextTemplates,
            enabled = cur.enabled && nextTemplates.isNotEmpty(),
        )
        save(context, next)
        return next
    }

    fun clearTemplates(context: Context): WakeWordConfig {
        val next = current(context).copy(enabled = false, templates = emptyList())
        save(context, next)
        return next
    }

    private fun save(context: Context, cfg: WakeWordConfig) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, cfg.enabled)
            .putString(KEY_PHRASE, cfg.phrase)
            .putFloat(KEY_SENSITIVITY, cfg.sensitivity)
            .putString(KEY_TEMPLATES, writeTemplates(cfg.templates))
            .apply()
        loadedFromDisk = true
        _state.value = cfg
    }

    private fun writeTemplates(templates: List<WakeWordTemplate>): String {
        val arr = JSONArray()
        for (t in templates) {
            val framesJson = JSONArray()
            for (frame in t.frames) {
                val fArr = JSONArray()
                for (v in frame) {
                    // Round to 3 decimals to keep SharedPreferences tiny
                    fArr.put(((v * 1000f).roundToInt() / 1000.0))
                }
                framesJson.put(fArr)
            }
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("durationMs", t.durationMs)
                    .put("frames", framesJson),
            )
        }
        return arr.toString()
    }

    private fun readTemplates(raw: String?): List<WakeWordTemplate> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().ifEmpty { continue }
                    val durationMs = obj.optInt("durationMs", 400)
                    val framesArr = obj.optJSONArray("frames") ?: continue
                    val frames = buildList<FloatArray> {
                        for (fIdx in 0 until framesArr.length()) {
                            val fJson = framesArr.optJSONArray(fIdx) ?: continue
                            val vec = FloatArray(fJson.length()) { j -> fJson.optDouble(j, 0.0).toFloat() }
                            add(vec)
                        }
                    }
                    if (frames.isNotEmpty()) {
                        add(WakeWordTemplate(id = id, frames = frames, durationMs = durationMs))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
