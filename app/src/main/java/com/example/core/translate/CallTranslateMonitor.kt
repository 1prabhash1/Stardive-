package com.example.core.translate

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CallTranslatePrefs(
    val settingsToggleEnabled: Boolean = false,
    val autoDistinguishSpeaker: Boolean = true,
    val singlePhoneMode: Boolean = true,
    val singlePhoneSpeakerphone: Boolean = false,
    val audioTranslateEnabled: Boolean = true,
    val turnSensitivity: Float = 0.55f,
    val ttsMicPauseMs: Int = 350,
    val activeCallDetected: Boolean = false,
    val activeCallLabel: String? = null,
    val activeCallSource: String? = null,
)

/**
 * Persists Live Call Translate settings and tracks active call detection state
 * so incoming call triggers can sync with LiveCallTranslateController.
 */
object CallTranslateMonitor {

    private const val PREFS_NAME = "stardive_call_translate_prefs"
    private const val KEY_MONITOR_ENABLED = "monitor_enabled"
    private const val KEY_AUTO_SPEAKER = "auto_distinguish_speaker"
    private const val KEY_SINGLE_PHONE = "single_phone_mode"
    private const val KEY_SPEAKERPHONE = "single_phone_speakerphone"
    private const val KEY_AUDIO_MODE = "audio_translate_enabled"
    private const val KEY_TURN_SENSITIVITY = "turn_sensitivity"
    private const val KEY_TTS_PAUSE_MS = "tts_mic_pause_ms"

    private val _prefs = MutableStateFlow(CallTranslatePrefs())
    val prefs: StateFlow<CallTranslatePrefs> = _prefs.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context): CallTranslatePrefs {
        val ctx = context.applicationContext
        if (!loaded) {
            val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _prefs.value = CallTranslatePrefs(
                settingsToggleEnabled = sp.getBoolean(KEY_MONITOR_ENABLED, false),
                autoDistinguishSpeaker = sp.getBoolean(KEY_AUTO_SPEAKER, true),
                singlePhoneMode = sp.getBoolean(KEY_SINGLE_PHONE, true),
                singlePhoneSpeakerphone = sp.getBoolean(KEY_SPEAKERPHONE, false),
                audioTranslateEnabled = sp.getBoolean(KEY_AUDIO_MODE, true),
                turnSensitivity = sp.getFloat(KEY_TURN_SENSITIVITY, 0.55f).coerceIn(0.20f, 0.90f),
                ttsMicPauseMs = sp.getInt(KEY_TTS_PAUSE_MS, 350).coerceIn(150, 800),
            )
            loaded = true
        }
        return _prefs.value
    }

    fun setMonitorEnabled(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        ensureLoaded(ctx)
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MONITOR_ENABLED, enabled)
            .apply()
        _prefs.value = _prefs.value.copy(settingsToggleEnabled = enabled)
        LiveCallTranslateController.syncPrefs(_prefs.value)
        if (enabled && _prefs.value.activeCallDetected) {
            LiveCallTranslateController.openCircularBubbleForIncomingCall(
                context = ctx,
                callerLabel = _prefs.value.activeCallLabel ?: "Ongoing Call",
                callSource = _prefs.value.activeCallSource ?: "Call",
            )
        }
    }

    fun setAudioTranslateEnabled(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        ensureLoaded(ctx)
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUDIO_MODE, enabled)
            .apply()
        _prefs.value = _prefs.value.copy(audioTranslateEnabled = enabled)
        LiveCallTranslateController.syncPrefs(_prefs.value)
    }
}
