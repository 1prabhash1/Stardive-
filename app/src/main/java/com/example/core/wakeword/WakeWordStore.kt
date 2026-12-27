package com.example.core.wakeword

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Selects how Stardive wakes up:
 * - [NO_MIC_TRIGGERS]: Stardive never opens the microphone in the background.
 *   Waking relies on "Hey Google" (Google's system DSP), Quick Settings tile,
 *   pinned home-screen shortcut, or the phone's Digital Assistant button.
 * - [OFFLINE_MIC]: Low-power on-device foreground silence-gated listener matching
 *   the user's custom phrase templates locally.
 */
enum class WakeTriggerMode(val wire: String) {
    NO_MIC_TRIGGERS("no_mic_triggers"),
    OFFLINE_MIC("offline_mic");

    companion object {
        fun fromWire(raw: String?): WakeTriggerMode =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
                ?: OFFLINE_MIC
    }
}

data class WakeWordConfig(
    val enabled: Boolean = false,
    val phrase: String = WakeWordStore.DEFAULT_PHRASE,
    val customPhrases: List<String> = WakeWordStore.DEFAULT_PHRASES,
    val sensitivity: Float = 0.6f,
    val templates: List<WakeWordTemplate> = emptyList(),
    val triggerMode: WakeTriggerMode = WakeTriggerMode.OFFLINE_MIC,
    val autoStartOnExternalWake: Boolean = true,
    val autoAmplifyEnabled: Boolean = true,
    val voiceLockEnabled: Boolean = true,
    /** When true, microphone stays OFF until the user shakes the phone, then opens for [shakeListenSeconds]. */
    val shakeToListenEnabled: Boolean = false,
    val shakeListenSeconds: Int = 4,
    /** 0f = firm shake, 1f = gentle shake. */
    val shakeSensitivity: Float = 0.55f,
) {
    val isReady: Boolean get() = templates.isNotEmpty() && phrase.isNotBlank()

    /** True only when at least one enrolled template includes speaker voice-frequency metadata. */
    val hasVoiceprint: Boolean get() = templates.any { it.fundamentalHz > 0f }

    /** True only when Stardive is allowed to run the background offline microphone listener. */
    val usesBackgroundMic: Boolean
        get() = triggerMode == WakeTriggerMode.OFFLINE_MIC && enabled && isReady
}

/**
 * Strictly local on-device storage for custom wake-word settings and
 * compact Log-Mel spectrogram templates. Voice templates never leave the device.
 */
object WakeWordStore {

    private const val PREFS_NAME = "stardive_wakeword"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PHRASE = "phrase"
    private const val KEY_CUSTOM_PHRASES = "custom_phrases"
    private const val KEY_SENSITIVITY = "sensitivity"
    private const val KEY_TEMPLATES = "templates"
    private const val KEY_TRIGGER_MODE = "trigger_mode"
    private const val KEY_AUTO_START_EXTERNAL = "auto_start_external"
    private const val KEY_AUTO_AMPLIFY = "auto_amplify"
    private const val KEY_VOICE_LOCK = "voice_lock"
    private const val KEY_SHAKE_TO_LISTEN = "shake_to_listen"
    private const val KEY_SHAKE_LISTEN_SECONDS = "shake_listen_seconds"
    private const val KEY_SHAKE_SENSITIVITY = "shake_sensitivity"
    const val MIN_SHAKE_LISTEN_SECONDS = 3
    const val MAX_SHAKE_LISTEN_SECONDS = 8
    const val MAX_TEMPLATES = 5
    const val MAX_CUSTOM_PHRASES = 12
    const val MAX_PHRASE_LENGTH = 40
    const val DEFAULT_PHRASE = "Hey Stardive"
    val DEFAULT_PHRASES = listOf(
        "Hey Stardive",
        "Hey Jarvis",
        "OK Stardive",
        "Hey Nova",
        "Wake up",
        "Computer",
    )

    private val _state = MutableStateFlow(WakeWordConfig())
    val state: StateFlow<WakeWordConfig> = _state.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun load(context: Context): WakeWordConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val templates = readTemplates(prefs.getString(KEY_TEMPLATES, null))
        val mode = WakeTriggerMode.fromWire(prefs.getString(KEY_TRIGGER_MODE, null))
        val phrase = prefs.getString(KEY_PHRASE, DEFAULT_PHRASE)
            ?.trim()
            ?.take(MAX_PHRASE_LENGTH)
            ?.ifBlank { DEFAULT_PHRASE }
            ?: DEFAULT_PHRASE
        val savedPhrases = readPhrases(prefs.getString(KEY_CUSTOM_PHRASES, null))
        val mergedPhrases = ensureContains(savedPhrases.ifEmpty { DEFAULT_PHRASES }, phrase)
        val cfg = WakeWordConfig(
            enabled = mode == WakeTriggerMode.OFFLINE_MIC &&
                prefs.getBoolean(KEY_ENABLED, false) &&
                templates.isNotEmpty(),
            phrase = phrase,
            customPhrases = mergedPhrases,
            sensitivity = prefs.getFloat(KEY_SENSITIVITY, 0.6f).coerceIn(0f, 1f),
            templates = templates,
            triggerMode = mode,
            autoStartOnExternalWake = prefs.getBoolean(KEY_AUTO_START_EXTERNAL, true),
            autoAmplifyEnabled = prefs.getBoolean(KEY_AUTO_AMPLIFY, true),
            voiceLockEnabled = prefs.getBoolean(KEY_VOICE_LOCK, true),
            shakeToListenEnabled = prefs.getBoolean(KEY_SHAKE_TO_LISTEN, false),
            shakeListenSeconds = prefs.getInt(KEY_SHAKE_LISTEN_SECONDS, 4)
                .coerceIn(MIN_SHAKE_LISTEN_SECONDS, MAX_SHAKE_LISTEN_SECONDS),
            shakeSensitivity = prefs.getFloat(KEY_SHAKE_SENSITIVITY, 0.55f).coerceIn(0f, 1f),
        )
        loadedFromDisk = true
        _state.value = cfg
        return cfg
    }

    fun current(context: Context): WakeWordConfig {
        return if (loadedFromDisk) _state.value else load(context)
    }

    fun setTriggerMode(context: Context, mode: WakeTriggerMode): WakeWordConfig {
        val cur = current(context)
        val next = when (mode) {
            WakeTriggerMode.NO_MIC_TRIGGERS -> cur.copy(
                triggerMode = WakeTriggerMode.NO_MIC_TRIGGERS,
                enabled = false,
            )
            WakeTriggerMode.OFFLINE_MIC -> cur.copy(
                triggerMode = WakeTriggerMode.OFFLINE_MIC,
            )
        }
        save(context, next)
        return next
    }

    fun setAutoStartOnExternalWake(context: Context, autoStart: Boolean): WakeWordConfig {
        val next = current(context).copy(autoStartOnExternalWake = autoStart)
        save(context, next)
        return next
    }

    fun setAutoAmplifyEnabled(context: Context, enabled: Boolean): WakeWordConfig {
        val next = current(context).copy(autoAmplifyEnabled = enabled)
        save(context, next)
        return next
    }

    fun setVoiceLockEnabled(context: Context, enabled: Boolean): WakeWordConfig {
        val next = current(context).copy(voiceLockEnabled = enabled)
        save(context, next)
        return next
    }

    fun setShakeToListenEnabled(context: Context, enabled: Boolean): WakeWordConfig {
        val next = current(context).copy(shakeToListenEnabled = enabled)
        save(context, next)
        return next
    }

    fun setShakeListenSeconds(context: Context, seconds: Int): WakeWordConfig {
        val clamped = seconds.coerceIn(MIN_SHAKE_LISTEN_SECONDS, MAX_SHAKE_LISTEN_SECONDS)
        val next = current(context).copy(shakeListenSeconds = clamped)
        save(context, next)
        return next
    }

    fun setShakeSensitivity(context: Context, sensitivity: Float): WakeWordConfig {
        val next = current(context).copy(shakeSensitivity = sensitivity.coerceIn(0f, 1f))
        save(context, next)
        return next
    }

    fun setEnabled(context: Context, enabled: Boolean): WakeWordConfig {
        val cur = current(context)
        val next = if (cur.triggerMode == WakeTriggerMode.NO_MIC_TRIGGERS) {
            cur.copy(enabled = false)
        } else {
            cur.copy(enabled = enabled && cur.isReady)
        }
        save(context, next)
        return next
    }

    fun setPhrase(context: Context, phrase: String): WakeWordConfig {
        val clean = normalizePhrase(phrase) ?: DEFAULT_PHRASE
        val cur = current(context)
        val canonical = cur.customPhrases.firstOrNull { it.equals(clean, ignoreCase = true) } ?: clean
        val next = cur.copy(
            phrase = canonical,
            customPhrases = ensureContains(cur.customPhrases, canonical),
        )
        save(context, next)
        return next
    }

    /**
     * Adds a user-defined custom wake word to the saved list and selects it as active.
     */
    fun addCustomPhrase(context: Context, phrase: String): WakeWordConfig {
        val clean = normalizePhrase(phrase) ?: return current(context)
        val cur = current(context)
        val canonical = cur.customPhrases.firstOrNull { it.equals(clean, ignoreCase = true) } ?: clean
        val updatedList = ensureContains(cur.customPhrases, canonical)
        val next = cur.copy(
            phrase = canonical,
            customPhrases = updatedList,
        )
        save(context, next)
        return next
    }

    /**
     * Removes a saved wake word. Never leaves the list empty; if the active phrase
     * is removed, selects the first remaining phrase.
     */
    fun removeCustomPhrase(context: Context, phrase: String): WakeWordConfig {
        val cur = current(context)
        val remaining = cur.customPhrases.filterNot { it.equals(phrase.trim(), ignoreCase = true) }
        val finalList = remaining.ifEmpty { listOf(DEFAULT_PHRASE) }
        val nextActive = if (cur.phrase.equals(phrase.trim(), ignoreCase = true)) {
            finalList.first()
        } else {
            cur.phrase
        }
        val next = cur.copy(
            phrase = nextActive,
            customPhrases = finalList,
        )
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
            .putString(KEY_CUSTOM_PHRASES, writePhrases(cfg.customPhrases))
            .putFloat(KEY_SENSITIVITY, cfg.sensitivity)
            .putString(KEY_TEMPLATES, writeTemplates(cfg.templates))
            .putString(KEY_TRIGGER_MODE, cfg.triggerMode.wire)
            .putBoolean(KEY_AUTO_START_EXTERNAL, cfg.autoStartOnExternalWake)
            .putBoolean(KEY_AUTO_AMPLIFY, cfg.autoAmplifyEnabled)
            .putBoolean(KEY_VOICE_LOCK, cfg.voiceLockEnabled)
            .putBoolean(KEY_SHAKE_TO_LISTEN, cfg.shakeToListenEnabled)
            .putInt(KEY_SHAKE_LISTEN_SECONDS, cfg.shakeListenSeconds)
            .putFloat(KEY_SHAKE_SENSITIVITY, cfg.shakeSensitivity)
            .apply()
        loadedFromDisk = true
        _state.value = cfg
    }

    private fun normalizePhrase(raw: String): String? =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_PHRASE_LENGTH).ifBlank { null }

    private fun ensureContains(existing: List<String>, phrase: String): List<String> {
        val deduped = existing
            .mapNotNull { normalizePhrase(it) }
            .distinctBy { it.lowercase() }
        val alreadyPresent = deduped.any { it.equals(phrase, ignoreCase = true) }
        val combined = if (alreadyPresent) deduped else deduped + phrase
        return if (combined.size <= MAX_CUSTOM_PHRASES) {
            combined
        } else {
            // Keep the newly requested phrase and trim the oldest non-active entry
            (combined.filterNot { it.equals(phrase, ignoreCase = true) }
                .takeLast(MAX_CUSTOM_PHRASES - 1) + phrase)
        }
    }

    private fun writePhrases(phrases: List<String>): String {
        val arr = JSONArray()
        for (p in phrases) arr.put(p)
        return arr.toString()
    }

    private fun readPhrases(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList<String> {
                for (i in 0 until arr.length()) {
                    val item = normalizePhrase(arr.optString(i, "")) ?: continue
                    if (none { it.equals(item, ignoreCase = true) }) add(item)
                }
            }
        }.getOrDefault(emptyList())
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
                    .put("fundamentalHz", t.fundamentalHz.toDouble())
                    .put("spectralCentroidHz", t.spectralCentroidHz.toDouble())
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
                    val f0 = obj.optDouble("fundamentalHz", 0.0).toFloat()
                    val centroid = obj.optDouble("spectralCentroidHz", 0.0).toFloat()
                    val framesArr = obj.optJSONArray("frames") ?: continue
                    val frames = buildList<FloatArray> {
                        for (fIdx in 0 until framesArr.length()) {
                            val fJson = framesArr.optJSONArray(fIdx) ?: continue
                            val vec = FloatArray(fJson.length()) { j -> fJson.optDouble(j, 0.0).toFloat() }
                            add(vec)
                        }
                    }
                    if (frames.isNotEmpty()) {
                        add(
                            WakeWordTemplate(
                                id = id,
                                frames = frames,
                                durationMs = durationMs,
                                fundamentalHz = f0,
                                spectralCentroidHz = centroid,
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
