package com.example.speech

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

data class InstalledVoiceOption(
    val name: String,
    val displayName: String,
    val localeTag: String,
    val languageLabel: String,
    val isNetworkRequired: Boolean,
    val qualityLabel: String,
)

data class VoiceOutputSettings(
    val voiceName: String? = null,
    val voiceLabel: String = "System Default",
    val speechRate: Float = 1.0f,
    val speakRepliesInStaticModes: Boolean = true,
    val geminiLiveVoice: String = DEFAULT_GEMINI_LIVE_VOICE,
) {
    companion object {
        const val DEFAULT_GEMINI_LIVE_VOICE = "Puck"
        val GEMINI_LIVE_VOICES: List<Pair<String, String>> = listOf(
            "Puck" to "Upbeat & conversational",
            "Charon" to "Deep & calm",
            "Kore" to "Warm & clear",
            "Fenrir" to "Bold & energetic",
            "Aoede" to "Smooth & expressive",
            "Leda" to "Bright & crisp",
            "Orus" to "Steady & informative",
            "Zephyr" to "Light & natural",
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
 * Persists custom voice output preferences (system TTS voice package + rate +
 * Gemini Live prebuilt voice) and discovers/launches Android TTS voice package downloads.
 */
object VoiceOutputStore {

    private const val PREFS_NAME = "stardive_voice_output"
    private const val KEY_VOICE_NAME = "tts_voice_name"
    private const val KEY_VOICE_LABEL = "tts_voice_label"
    private const val KEY_SPEECH_RATE = "tts_speech_rate"
    private const val KEY_SPEAK_STATIC = "speak_static_replies"
    private const val KEY_GEMINI_VOICE = "gemini_live_voice"

    private val _state = MutableStateFlow(VoiceOutputSettings())
    val state: StateFlow<VoiceOutputSettings> = _state.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun load(context: Context): VoiceOutputSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val voiceName = prefs.getString(KEY_VOICE_NAME, null)?.trim()?.takeIf { it.isNotEmpty() }
        val voiceLabel = prefs.getString(KEY_VOICE_LABEL, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (voiceName == null) "System Default" else friendlyVoiceName(voiceName)
        val rate = prefs.getFloat(KEY_SPEECH_RATE, 1.0f).coerceIn(0.6f, 1.8f)
        val speakStatic = prefs.getBoolean(KEY_SPEAK_STATIC, true)
        val geminiVoice = prefs.getString(KEY_GEMINI_VOICE, VoiceOutputSettings.DEFAULT_GEMINI_LIVE_VOICE)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: VoiceOutputSettings.DEFAULT_GEMINI_LIVE_VOICE
        val loaded = VoiceOutputSettings(
            voiceName = voiceName,
            voiceLabel = voiceLabel,
            speechRate = rate,
            speakRepliesInStaticModes = speakStatic,
            geminiLiveVoice = geminiVoice,
        )
        loadedFromDisk = true
        _state.value = loaded
        return loaded
    }

    fun current(context: Context): VoiceOutputSettings =
        if (loadedFromDisk) _state.value else load(context)

    fun selectTtsVoice(context: Context, option: InstalledVoiceOption?) {
        val current = current(context)
        val next = if (option == null) {
            current.copy(voiceName = null, voiceLabel = "System Default")
        } else {
            current.copy(voiceName = option.name, voiceLabel = option.displayName)
        }
        save(context, next)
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

    fun save(context: Context, settings: VoiceOutputSettings) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (settings.voiceName.isNullOrBlank()) {
                remove(KEY_VOICE_NAME)
            } else {
                putString(KEY_VOICE_NAME, settings.voiceName)
            }
            putString(KEY_VOICE_LABEL, settings.voiceLabel)
            putFloat(KEY_SPEECH_RATE, settings.speechRate)
            putBoolean(KEY_SPEAK_STATIC, settings.speakRepliesInStaticModes)
            putString(KEY_GEMINI_VOICE, settings.geminiLiveVoice)
        }.apply()
        loadedFromDisk = true
        _state.value = settings
    }

    fun applyTo(tts: TextToSpeech, settings: VoiceOutputSettings) {
        runCatching { tts.setSpeechRate(settings.speechRate) }
        val targetName = settings.voiceName
        if (targetName.isNullOrBlank()) {
            runCatching { tts.language = Locale.getDefault() }
            return
        }
        val matched = runCatching {
            tts.voices?.firstOrNull { it.name == targetName }
        }.getOrNull()
        if (matched != null) {
            runCatching { tts.voice = matched }
        } else {
            runCatching { tts.language = Locale.getDefault() }
        }
    }

    suspend fun loadInstalledVoices(context: Context): Result<List<InstalledVoiceOption>> =
        suspendCancellableCoroutine { cont ->
            val appContext = context.applicationContext
            val mainHandler = Handler(Looper.getMainLooper())
            mainHandler.post {
                var engine: TextToSpeech? = null
                engine = TextToSpeech(appContext) { status ->
                    val tts = engine
                    if (status != TextToSpeech.SUCCESS || tts == null) {
                        runCatching { tts?.shutdown() }
                        if (cont.isActive) {
                            cont.resume(Result.failure(IllegalStateException("Android Text-to-Speech engine unavailable.")))
                        }
                        return@TextToSpeech
                    }
                    val options = runCatching {
                        val rawVoices = tts.voices.orEmpty()
                        val defaultLang = Locale.getDefault().language
                        rawVoices
                            .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                            .map { voice -> toOption(voice) }
                            .distinctBy { it.name }
                            .sortedWith(
                                compareByDescending<InstalledVoiceOption> { it.localeTag.startsWith(defaultLang, ignoreCase = true) }
                                    .thenBy { it.isNetworkRequired }
                                    .thenBy { it.languageLabel.lowercase() }
                                    .thenBy { it.displayName.lowercase() },
                            )
                    }.getOrElse { emptyList() }
                    runCatching { tts.shutdown() }
                    if (cont.isActive) {
                        cont.resume(Result.success(options))
                    }
                }
            }
        }

    fun launchDownloadVoicePackage(context: Context): Boolean {
        val candidates = listOf(
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val pm = context.packageManager
        for (intent in candidates) {
            val resolved = runCatching {
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null
            }.getOrDefault(false)
            if (resolved) {
                return runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
            }
        }
        return false
    }

    internal fun toOption(voice: Voice): InstalledVoiceOption {
        val locale = voice.locale ?: Locale.getDefault()
        val langLabel = locale.getDisplayName(Locale.getDefault())
            .replaceFirstChar { it.uppercase() }
            .ifBlank { locale.toLanguageTag() }
        val quality = when {
            voice.quality >= Voice.QUALITY_VERY_HIGH -> "HD"
            voice.quality >= Voice.QUALITY_HIGH -> "High"
            else -> "Standard"
        }
        return InstalledVoiceOption(
            name = voice.name,
            displayName = friendlyVoiceName(voice.name, locale),
            localeTag = locale.toLanguageTag(),
            languageLabel = langLabel,
            isNetworkRequired = voice.isNetworkConnectionRequired,
            qualityLabel = quality,
        )
    }

    internal fun friendlyVoiceName(rawName: String, locale: Locale = Locale.getDefault()): String {
        val clean = rawName
            .removePrefix("en-us-x-")
            .removePrefix("en-gb-x-")
            .removeSuffix("-local")
            .removeSuffix("-network")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
        val shortTitle = clean
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(3)
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch -> ch.uppercase() }
            }
            .ifBlank { rawName }
        val country = locale.country.takeIf { it.isNotBlank() }?.uppercase()
        return if (country != null && !shortTitle.contains(country, ignoreCase = true)) {
            "$shortTitle ($country)"
        } else {
            shortTitle
        }
    }
}
