package com.example.core.translate

import android.content.Context
import com.example.core.offline.VoskCatalog
import com.google.mlkit.nl.translate.TranslateLanguage
import java.io.File

enum class CallSttBackend(val label: String, val isExperimental: Boolean = false) {
    VOSK("Vosk Offline"),
    WHISPER_EXPERIMENTAL("Whisper Small · Experimental", isExperimental = true),
}

enum class CallSpeaker {
    OTHER_PERSON,
    YOU,
}

enum class CallTranslateLanguage(
    val code: String,
    val displayName: String,
    val nativeLabel: String,
    val mlKitCode: String,
    val voskModelId: String?,
    val supportsWhisper: Boolean,
) {
    ENGLISH(
        code = "en",
        displayName = "English",
        nativeLabel = "English",
        mlKitCode = TranslateLanguage.ENGLISH,
        voskModelId = VoskCatalog.MODEL_ID_EN_IN,
        supportsWhisper = true,
    ),
    HINDI(
        code = "hi",
        displayName = "Hindi",
        nativeLabel = "हिन्दी",
        mlKitCode = TranslateLanguage.HINDI,
        voskModelId = VoskCatalog.MODEL_ID_HI,
        supportsWhisper = true,
    ),
    TELUGU(
        code = "te",
        displayName = "Telugu",
        nativeLabel = "తెలుగు",
        mlKitCode = TranslateLanguage.TELUGU,
        voskModelId = LiveCallTranslateCatalog.VOSK_MODEL_ID_TE,
        supportsWhisper = true,
    ),
    GUJARATI(
        code = "gu",
        displayName = "Gujarati",
        nativeLabel = "ગુજરાતી",
        mlKitCode = TranslateLanguage.GUJARATI,
        voskModelId = LiveCallTranslateCatalog.VOSK_MODEL_ID_GU,
        supportsWhisper = false,
    ),
    TAMIL(
        code = "ta",
        displayName = "Tamil",
        nativeLabel = "தமிழ்",
        mlKitCode = TranslateLanguage.TAMIL,
        voskModelId = null,
        supportsWhisper = true,
    ),
    BENGALI(
        code = "bn",
        displayName = "Bengali",
        nativeLabel = "বাংলা",
        mlKitCode = TranslateLanguage.BENGALI,
        voskModelId = null,
        supportsWhisper = true,
    ),
    MARATHI(
        code = "mr",
        displayName = "Marathi",
        nativeLabel = "मराठी",
        mlKitCode = TranslateLanguage.MARATHI,
        voskModelId = null,
        supportsWhisper = true,
    ),
    KANNADA(
        code = "kn",
        displayName = "Kannada",
        nativeLabel = "ಕನ್ನಡ",
        mlKitCode = TranslateLanguage.KANNADA,
        voskModelId = null,
        supportsWhisper = true,
    ),
    URDU(
        code = "ur",
        displayName = "Urdu",
        nativeLabel = "اردو",
        mlKitCode = TranslateLanguage.URDU,
        voskModelId = null,
        supportsWhisper = true,
    );

    val defaultBackend: CallSttBackend
        get() = if (voskModelId != null) CallSttBackend.VOSK else CallSttBackend.WHISPER_EXPERIMENTAL

    companion object {
        fun fromCode(code: String?): CallTranslateLanguage? =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) }
    }
}

data class CallTranslateSttPackSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val backend: CallSttBackend,
    val downloadUrl: String,
    val approxSizeBytes: Long,
    val approxSizeLabel: String,
    val isExperimental: Boolean = false,
    val languages: List<CallTranslateLanguage>,
)

data class ResolvedWhisperFiles(
    val encoderPath: String,
    val decoderPath: String,
    val tokensPath: String,
)

data class CallTranslateBubble(
    val id: Long,
    val speaker: CallSpeaker,
    val sourceLanguage: CallTranslateLanguage,
    val targetLanguage: CallTranslateLanguage,
    val originalText: String,
    val translatedText: String,
    val timestampMs: Long,
    val isTranslating: Boolean = false,
)

data class SavedCallTranscript(
    val id: String,
    val createdAtMs: Long,
    val title: String,
    val myLanguage: CallTranslateLanguage,
    val theirLanguage: CallTranslateLanguage,
    val bubbles: List<CallTranslateBubble>,
)

data class CallTranslateReadiness(
    val mySttReady: Boolean,
    val theirSttReady: Boolean,
    val myMlKitPackReady: Boolean,
    val theirMlKitPackReady: Boolean,
    val missingItems: List<String>,
) {
    val allReady: Boolean
        get() = mySttReady && theirSttReady && myMlKitPackReady && theirMlKitPackReady && missingItems.isEmpty()
}

object LiveCallTranslateCatalog {

    const val CONSENT_CHECKBOX_LABEL = "I have told the other person and have consent"
    const val ACCURACY_DISCLAIMER = "Translation may be wrong. Confirm names, numbers, dates and money."

    const val VOSK_MODEL_ID_TE = "vosk-model-small-te-0.42"
    const val VOSK_MODEL_ID_GU = "vosk-model-small-gu-0.42"
    const val WHISPER_SMALL_ID = "sherpa-onnx-whisper-small"

    private const val VOSK_BASE = "https://alphacephei.com/vosk/models"
    const val WHISPER_SMALL_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-small.tar.bz2"

    val STT_PACKS: List<CallTranslateSttPackSpec> = listOf(
        CallTranslateSttPackSpec(
            id = VoskCatalog.MODEL_ID_HI,
            title = "Hindi Speech (Vosk Small)",
            subtitle = "Shared with Offline Speech · fast live partial text",
            backend = CallSttBackend.VOSK,
            downloadUrl = "$VOSK_BASE/${VoskCatalog.MODEL_ID_HI}.zip",
            approxSizeBytes = 44_458_845L,
            approxSizeLabel = "~42 MB",
            languages = listOf(CallTranslateLanguage.HINDI),
        ),
        CallTranslateSttPackSpec(
            id = VoskCatalog.MODEL_ID_EN_IN,
            title = "English — India (Vosk Small)",
            subtitle = "Shared with Offline Speech · fast live partial text",
            backend = CallSttBackend.VOSK,
            downloadUrl = "$VOSK_BASE/${VoskCatalog.MODEL_ID_EN_IN}.zip",
            approxSizeBytes = 37_573_330L,
            approxSizeLabel = "~36 MB",
            languages = listOf(CallTranslateLanguage.ENGLISH),
        ),
        CallTranslateSttPackSpec(
            id = VOSK_MODEL_ID_TE,
            title = "Telugu Speech (Vosk Small)",
            subtitle = "Fast on-device live speech recognition",
            backend = CallSttBackend.VOSK,
            downloadUrl = "$VOSK_BASE/$VOSK_MODEL_ID_TE.zip",
            approxSizeBytes = 61_000_000L,
            approxSizeLabel = "~58 MB",
            languages = listOf(CallTranslateLanguage.TELUGU),
        ),
        CallTranslateSttPackSpec(
            id = VOSK_MODEL_ID_GU,
            title = "Gujarati Speech (Vosk Small)",
            subtitle = "Fast on-device live speech recognition",
            backend = CallSttBackend.VOSK,
            downloadUrl = "$VOSK_BASE/$VOSK_MODEL_ID_GU.zip",
            approxSizeBytes = 105_000_000L,
            approxSizeLabel = "~100 MB",
            languages = listOf(CallTranslateLanguage.GUJARATI),
        ),
        CallTranslateSttPackSpec(
            id = WHISPER_SMALL_ID,
            title = "Whisper Small Multilingual (Experimental)",
            subtitle = "Decodes after pauses for Tamil, Bengali, Marathi, Kannada, Urdu & optional Telugu",
            backend = CallSttBackend.WHISPER_EXPERIMENTAL,
            downloadUrl = WHISPER_SMALL_URL,
            approxSizeBytes = 252_000_000L,
            approxSizeLabel = "~240 MB",
            isExperimental = true,
            languages = listOf(
                CallTranslateLanguage.TAMIL,
                CallTranslateLanguage.BENGALI,
                CallTranslateLanguage.MARATHI,
                CallTranslateLanguage.KANNADA,
                CallTranslateLanguage.URDU,
                CallTranslateLanguage.TELUGU,
            ),
        ),
    )

    fun findSttPack(id: String?): CallTranslateSttPackSpec? =
        STT_PACKS.firstOrNull { it.id == id }

    fun voskRootDir(context: Context): File = VoskCatalog.modelsRootDir(context)

    fun voskModelDir(context: Context, voskId: String): File = VoskCatalog.modelDir(context, voskId)

    fun voskPartialFile(context: Context, voskId: String): File =
        File(voskRootDir(context), ".download-$voskId.zip.part")

    fun resolveVoskRoot(context: Context, voskId: String): File? =
        VoskCatalog.resolveExtractedRoot(voskModelDir(context, voskId))
            ?.takeIf { VoskCatalog.isValidVoskDir(it) }

    fun isVoskInstalled(context: Context, voskId: String): Boolean =
        resolveVoskRoot(context, voskId) != null

    fun whisperRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_models/whisper/$WHISPER_SMALL_ID")

    fun whisperPartialFile(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "offline_models/whisper/.download-$WHISPER_SMALL_ID.tar.bz2.part")

    fun resolveWhisperFiles(dir: File): ResolvedWhisperFiles? {
        if (!dir.isDirectory) return null
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val encoder = files.firstOrNull { f ->
            val n = f.name.lowercase()
            n.contains("encoder") && n.endsWith(".onnx")
        } ?: return null
        val decoder = files.firstOrNull { f ->
            val n = f.name.lowercase()
            n.contains("decoder") && n.endsWith(".onnx")
        } ?: return null
        val tokens = files.firstOrNull { f ->
            val n = f.name.lowercase()
            n.endsWith("tokens.txt")
        } ?: return null
        return ResolvedWhisperFiles(
            encoderPath = encoder.absolutePath,
            decoderPath = decoder.absolutePath,
            tokensPath = tokens.absolutePath,
        )
    }

    fun isWhisperInstalled(context: Context): Boolean =
        resolveWhisperFiles(whisperRootDir(context)) != null

    fun isSttPackInstalled(context: Context, packId: String): Boolean = when (packId) {
        WHISPER_SMALL_ID -> isWhisperInstalled(context)
        else -> isVoskInstalled(context, packId)
    }

    fun sttPartialBytes(context: Context, packId: String): Long {
        val part = if (packId == WHISPER_SMALL_ID) {
            whisperPartialFile(context)
        } else {
            voskPartialFile(context, packId)
        }
        return if (part.isFile) part.length().coerceAtLeast(0L) else 0L
    }

    fun deleteSttPack(context: Context, packId: String): Boolean {
        return if (packId == WHISPER_SMALL_ID) {
            runCatching { whisperPartialFile(context).delete() }
            runCatching { File(whisperRootDir(context).parentFile, ".staging-$WHISPER_SMALL_ID").deleteRecursively() }
            val dir = whisperRootDir(context)
            if (dir.exists()) dir.deleteRecursively() else true
        } else {
            runCatching { voskPartialFile(context, packId).delete() }
            runCatching { File(voskRootDir(context), ".staging-$packId").deleteRecursively() }
            val dir = voskModelDir(context, packId)
            if (dir.exists()) dir.deleteRecursively() else true
        }
    }

    fun preferredBackendFor(
        context: Context,
        language: CallTranslateLanguage,
        preferWhisperForTelugu: Boolean = false,
    ): CallSttBackend {
        if (language == CallTranslateLanguage.TELUGU && preferWhisperForTelugu) {
            return CallSttBackend.WHISPER_EXPERIMENTAL
        }
        val voskId = language.voskModelId
        if (voskId != null && isVoskInstalled(context, voskId)) {
            return CallSttBackend.VOSK
        }
        if (voskId != null) return CallSttBackend.VOSK
        return CallSttBackend.WHISPER_EXPERIMENTAL
    }

    fun isLanguageSttReady(
        context: Context,
        language: CallTranslateLanguage,
        preferWhisperForTelugu: Boolean = false,
    ): Boolean {
        val backend = preferredBackendFor(context, language, preferWhisperForTelugu)
        return when (backend) {
            CallSttBackend.VOSK -> language.voskModelId?.let { isVoskInstalled(context, it) } == true
            CallSttBackend.WHISPER_EXPERIMENTAL -> isWhisperInstalled(context)
        }
    }
}
