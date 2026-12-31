package com.example.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class VoiceOutputSettings(
    val activeVoiceId: String? = null,
    val activeVoiceLabel: String = "Android Default",
    val speechRate: Float = 1.0f,
    val speakRepliesInStaticModes: Boolean = true,
    val geminiLiveVoice: String = DEFAULT_GEMINI_LIVE_VOICE,
    val cloudTtsProvider: String = "None",
    val cloudTtsApiKey: String = "",
) {
    companion object {
        const val DEFAULT_GEMINI_LIVE_VOICE = "Puck"

        val CLOUD_PROVIDERS: List<String> = listOf("None", "ElevenLabs", "Google Cloud TTS", "Murf AI")
        val GEMINI_LIVE_VOICES: List<Pair<String, String>> = listOf(
            "Puck" to "Upbeat & conversational",
            "Charon" to "Deep & calm",
            "Kore" to "Warm & clear",
            "Fenrir" to "Bold & energetic",
            "Aoede" to "Smooth & expressive",
            "Leda" to "Bright & crisp",
            "Orus" to "Steady & informative",
            "Zephyr" to "Light & natural",
            "Achernar" to "Soft & gentle",
            "Algenib" to "Gravelly & expressive",
            "Algieba" to "Smooth & warm",
            "Callirrhoe" to "Easy-going & relaxed",
            "Despina" to "Smooth & clear",
            "Enceladus" to "Breathy & calm",
            "Erinome" to "Clear & poised",
            "Gacrux" to "Mature & steady",
            "Iapetus" to "Clear & articulate",
            "Sulafat" to "Warm & soothing",
            "Vindemiatrix" to "Gentle & calm",
        )
        val SPEECH_RATES: List<Pair<Float, String>> = listOf(
            0.85f to "0.85x",
            1.0f to "1.0x",
            1.15f to "1.15x",
            1.3f to "1.3x",
        )
    }
}

/**
 * Persists custom voice output preferences (selected Sherpa-ONNX offline voice or Android
 * default TTS fallback, speech speed, Gemini Live prebuilt voice, and Cloud TTS provider).
 */
object VoiceOutputStore {

    const val MY_VOICE_ID = MyVoiceCatalog.MY_VOICE_ID

    private const val PREFS_NAME = "stardive_voice_output"
    private const val KEY_ACTIVE_VOICE_ID = "sherpa_active_voice_id"
    private const val KEY_ACTIVE_VOICE_LABEL = "sherpa_active_voice_label"
    private const val KEY_LAST_HINDI_VOICE_ID = "sherpa_last_hindi_voice_id"
    private const val KEY_SPEECH_RATE = "tts_speech_rate"
    private const val KEY_SPEAK_STATIC = "speak_static_replies"
    private const val KEY_GEMINI_VOICE = "gemini_live_voice"
    private const val KEY_CLOUD_PROVIDER = "cloud_tts_provider"
    private const val KEY_CLOUD_KEY = "cloud_tts_api_key"

    private val _state = MutableStateFlow(VoiceOutputSettings())
    val state: StateFlow<VoiceOutputSettings> = _state.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun load(context: Context): VoiceOutputSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawVoiceId = prefs.getString(KEY_ACTIVE_VOICE_ID, null)?.trim()?.takeIf { it.isNotEmpty() }
        val validVoiceId = when {
            rawVoiceId == MY_VOICE_ID && MyVoiceCatalog.isReadyToSpeak(context) -> MY_VOICE_ID
            rawVoiceId != null && rawVoiceId != MY_VOICE_ID && SherpaVoiceCatalog.isVoiceInstalled(context, rawVoiceId) -> rawVoiceId
            else -> null
        }
        val voiceLabel = when (validVoiceId) {
            MY_VOICE_ID -> MyVoiceCatalog.MY_VOICE_DISPLAY_NAME
            null -> "Android Default"
            else -> SherpaVoiceCatalog.findSpec(validVoiceId)?.displayName
                ?: prefs.getString(KEY_ACTIVE_VOICE_LABEL, null)?.trim()?.takeIf { it.isNotEmpty() }
                ?: validVoiceId
        }
        val rate = prefs.getFloat(KEY_SPEECH_RATE, 1.0f).coerceIn(0.6f, 1.8f)
        val speakStatic = prefs.getBoolean(KEY_SPEAK_STATIC, true)
        val geminiVoice = prefs.getString(KEY_GEMINI_VOICE, VoiceOutputSettings.DEFAULT_GEMINI_LIVE_VOICE)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: VoiceOutputSettings.DEFAULT_GEMINI_LIVE_VOICE
        val cloudProvider = prefs.getString(KEY_CLOUD_PROVIDER, "None")?.trim().orEmpty().ifBlank { "None" }
        val cloudKey = prefs.getString(KEY_CLOUD_KEY, "")?.trim().orEmpty()
        val loaded = VoiceOutputSettings(
            activeVoiceId = validVoiceId,
            activeVoiceLabel = voiceLabel,
            speechRate = rate,
            speakRepliesInStaticModes = speakStatic,
            geminiLiveVoice = geminiVoice,
            cloudTtsProvider = cloudProvider,
            cloudTtsApiKey = cloudKey,
        )
        loadedFromDisk = true
        _state.value = loaded
        return loaded
    }

    fun current(context: Context): VoiceOutputSettings {
        val base = if (loadedFromDisk) _state.value else load(context)
        val id = base.activeVoiceId
        return when {
            id == MY_VOICE_ID && !MyVoiceCatalog.isReadyToSpeak(context) ->
                base.copy(activeVoiceId = null, activeVoiceLabel = "Android Default")
            id != null && id != MY_VOICE_ID && !SherpaVoiceCatalog.isVoiceInstalled(context, id) ->
                base.copy(activeVoiceId = null, activeVoiceLabel = "Android Default")
            else -> base
        }
    }

    fun selectOfflineVoice(context: Context, voiceId: String?) {
        val current = current(context)
        if (voiceId == MY_VOICE_ID) {
            selectMyVoice(context)
            return
        }
        val validSpec = voiceId?.takeIf { SherpaVoiceCatalog.isVoiceInstalled(context, it) }
            ?.let { SherpaVoiceCatalog.findSpec(it) }
        if (validSpec != null && validSpec.isHindi) {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_HINDI_VOICE_ID, validSpec.id)
                .apply()
        }
        val next = if (validSpec == null) {
            current.copy(activeVoiceId = null, activeVoiceLabel = "Android Default")
        } else {
            current.copy(activeVoiceId = validSpec.id, activeVoiceLabel = validSpec.displayName)
        }
        save(context, next)
    }

    fun selectMyVoice(context: Context): Boolean {
        if (!MyVoiceCatalog.isReadyToSpeak(context)) return false
        val next = current(context).copy(
            activeVoiceId = MY_VOICE_ID,
            activeVoiceLabel = MyVoiceCatalog.MY_VOICE_DISPLAY_NAME,
        )
        save(context, next)
        return true
    }

    fun isMyVoiceActive(context: Context): Boolean =
        current(context).activeVoiceId == MY_VOICE_ID && MyVoiceCatalog.isReadyToSpeak(context)

    fun lastHindiVoiceId(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_HINDI_VOICE_ID, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun resolvePreferredHindiVoiceId(context: Context): String? {
        val installedHindi = SherpaVoiceCatalog.INDIAN_VOICES
            .filter { it.isHindi && SherpaVoiceCatalog.isVoiceInstalled(context, it.id) }
            .map { it.id }
        if (installedHindi.isEmpty()) return null
        val activeId = current(context).activeVoiceId
        if (activeId != null && installedHindi.contains(activeId)) return activeId
        val last = lastHindiVoiceId(context)
        if (last != null && installedHindi.contains(last)) return last
        return installedHindi.first()
    }

    fun setSpeechRate(context: Context, rate: Float) {
        val clamped = rate.coerceIn(0.6f, 1.8f)
        save(context, current(context).copy(speechRate = clamped))
    }

    fun setSpeakRepliesInStaticModes(context: Context, enabled: Boolean) {
        save(context, current(context).copy(speakRepliesInStaticModes = enabled))
    }

    fun setGeminiLiveVoice(context: Context, voiceName: String) {
        val clean = voiceName.trim().ifBlank { VoiceOutputSettings.DEFAULT_GEMINI_LIVE_VOICE }
        save(context, current(context).copy(geminiLiveVoice = clean))
    }

    fun setCloudTtsProvider(context: Context, provider: String) {
        val clean = provider.trim().ifBlank { "None" }
        save(context, current(context).copy(cloudTtsProvider = clean))
    }

    fun setCloudTtsApiKey(context: Context, apiKey: String) {
        save(context, current(context).copy(cloudTtsApiKey = apiKey.trim()))
    }

    fun save(context: Context, settings: VoiceOutputSettings) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (settings.activeVoiceId.isNullOrBlank()) {
                remove(KEY_ACTIVE_VOICE_ID)
            } else {
                putString(KEY_ACTIVE_VOICE_ID, settings.activeVoiceId)
            }
            putString(KEY_ACTIVE_VOICE_LABEL, settings.activeVoiceLabel)
            putFloat(KEY_SPEECH_RATE, settings.speechRate)
            putBoolean(KEY_SPEAK_STATIC, settings.speakRepliesInStaticModes)
            putString(KEY_GEMINI_VOICE, settings.geminiLiveVoice)
            putString(KEY_CLOUD_PROVIDER, settings.cloudTtsProvider)
            putString(KEY_CLOUD_KEY, settings.cloudTtsApiKey)
        }.apply()
        loadedFromDisk = true
        _state.value = settings
    }

    fun applyDefaultTtsSettings(tts: TextToSpeech, settings: VoiceOutputSettings) {
        runCatching { tts.setSpeechRate(settings.speechRate) }
        runCatching { tts.language = Locale.getDefault() }
    }

    fun isHindiVoiceActive(context: Context): Boolean {
        val activeId = current(context).activeVoiceId ?: return false
        if (activeId == MY_VOICE_ID) return false
        return SherpaVoiceCatalog.findSpec(activeId)?.isHindi == true &&
            SherpaVoiceCatalog.isVoiceInstalled(context, activeId)
    }

    fun buildReplyLanguageGuidance(context: Context): String {
        if (!isHindiVoiceActive(context)) return ""
        return "REPLY LANGUAGE (MANDATORY — HINDI VOICE ACTIVE): " +
            "Always reply to the user and speak aloud exclusively in natural Hindi written in Devanagari script " +
            "(हिन्दी, देवनागरी लिपि में, जैसे \"${SherpaVoiceCatalog.HINDI_TEST_PHRASE}\"). " +
            "Never use Romanized Hindi (Hinglish) or English for your spoken replies or user-facing messages, " +
            "though keep internal tool names and action keywords unchanged."
    }
}
