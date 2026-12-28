package com.example.speech

import android.content.Context
import java.io.File

enum class VoiceRegionGroup {
    INDIAN,
    GLOBAL,
}

data class SherpaVoiceSpec(
    val id: String,
    val displayName: String,
    val languageLabel: String,
    val qualityLabel: String,
    val accentTag: String,
    val approxSizeLabel: String,
    val regionGroup: VoiceRegionGroup = VoiceRegionGroup.GLOBAL,
    val languageCode: String = "en",
    val testPhrase: String = "Hello, this is Stardive speaking with $displayName.",
) {
    val isHindi: Boolean
        get() = languageCode.equals("hi", ignoreCase = true)

    val downloadUrl: String
        get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-$id.tar.bz2"
}

data class ResolvedSherpaModel(
    val voiceId: String,
    val modelPath: String,
    val tokensPath: String,
    val dataDirPath: String,
)

/**
 * Catalog and local storage resolver for built-in Sherpa-ONNX VITS Piper offline voices.
 * Voice packages are stored under `filesDir/voices/<voiceId>/`.
 */
object SherpaVoiceCatalog {

    const val HINDI_TEST_PHRASE = "नमस्ते, मैं आपकी कैसे मदद कर सकता हूँ?"

    val SUPPORTED_VOICES: List<SherpaVoiceSpec> = listOf(
        // Indian voices (shown at top)
        SherpaVoiceSpec(
            id = "hi_IN-priyamvada-medium",
            displayName = "Priyamvada",
            languageLabel = "Hindi · Female",
            qualityLabel = "Natural · Medium",
            accentTag = "hi-IN",
            approxSizeLabel = "~64 MB",
            regionGroup = VoiceRegionGroup.INDIAN,
            languageCode = "hi",
            testPhrase = HINDI_TEST_PHRASE,
        ),
        SherpaVoiceSpec(
            id = "hi_IN-pratham-medium",
            displayName = "Pratham",
            languageLabel = "Hindi · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "hi-IN",
            approxSizeLabel = "~64 MB",
            regionGroup = VoiceRegionGroup.INDIAN,
            languageCode = "hi",
            testPhrase = HINDI_TEST_PHRASE,
        ),
        SherpaVoiceSpec(
            id = "hi_IN-rohan-medium",
            displayName = "Rohan",
            languageLabel = "Hindi · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "hi-IN",
            approxSizeLabel = "~64 MB",
            regionGroup = VoiceRegionGroup.INDIAN,
            languageCode = "hi",
            testPhrase = HINDI_TEST_PHRASE,
        ),
        // Global English voices
        SherpaVoiceSpec(
            id = "en_US-amy-low",
            displayName = "Amy (US)",
            languageLabel = "English · United States",
            qualityLabel = "Fast · Low",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-ryan-medium",
            displayName = "Ryan (US)",
            languageLabel = "English · United States",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_GB-alan-medium",
            displayName = "Alan (UK)",
            languageLabel = "English · United Kingdom",
            qualityLabel = "Natural · Medium",
            accentTag = "en-GB",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-hfc_female-medium",
            displayName = "HFC Female (US)",
            languageLabel = "English · United States",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
    )

    val INDIAN_VOICES: List<SherpaVoiceSpec>
        get() = SUPPORTED_VOICES.filter { it.regionGroup == VoiceRegionGroup.INDIAN }

    val GLOBAL_VOICES: List<SherpaVoiceSpec>
        get() = SUPPORTED_VOICES.filter { it.regionGroup == VoiceRegionGroup.GLOBAL }

    fun findSpec(voiceId: String?): SherpaVoiceSpec? =
        if (voiceId.isNullOrBlank()) null
        else SUPPORTED_VOICES.firstOrNull { it.id == voiceId }

    fun voicesRootDir(context: Context): File =
        File(context.applicationContext.filesDir, "voices")

    fun voiceDir(context: Context, voiceId: String): File =
        File(voicesRootDir(context), voiceId)

    fun resolveModelFiles(context: Context, voiceId: String): ResolvedSherpaModel? =
        resolveModelFiles(voiceDir(context, voiceId), voiceId)

    fun resolveModelFiles(voiceDir: File, voiceId: String = voiceDir.name): ResolvedSherpaModel? {
        if (!voiceDir.isDirectory) return null
        val candidateRoots = buildList {
            add(voiceDir)
            val nested = File(voiceDir, "vits-piper-$voiceId")
            if (nested.isDirectory) add(nested)
        }
        for (root in candidateRoots) {
            val files = root.listFiles().orEmpty()
            val onnxFile = files.firstOrNull {
                it.isFile && it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 0L
            } ?: continue
            val tokensFile = File(root, "tokens.txt")
            val espeakDir = File(root, "espeak-ng-data")
            if (tokensFile.isFile && tokensFile.length() > 0L && espeakDir.isDirectory) {
                return ResolvedSherpaModel(
                    voiceId = voiceId,
                    modelPath = onnxFile.absolutePath,
                    tokensPath = tokensFile.absolutePath,
                    dataDirPath = espeakDir.absolutePath,
                )
            }
        }
        return null
    }

    fun isVoiceInstalled(context: Context, voiceId: String): Boolean =
        resolveModelFiles(context, voiceId) != null

    fun installedVoiceIds(context: Context): Set<String> =
        SUPPORTED_VOICES
            .filter { isVoiceInstalled(context, it.id) }
            .mapTo(linkedSetOf()) { it.id }

    fun deleteVoice(context: Context, voiceId: String): Boolean {
        val root = voicesRootDir(context)
        val target = File(root, voiceId)
        val staging = File(root, ".staging-$voiceId")
        val downloadTmp = File(root, ".download-$voiceId.tar.bz2")
        runCatching { staging.deleteRecursively() }
        runCatching { downloadTmp.delete() }
        val deleted = if (target.exists()) target.deleteRecursively() else true
        if (VoiceOutputStore.current(context).activeVoiceId == voiceId) {
            VoiceOutputStore.selectOfflineVoice(context, null)
        }
        return deleted
    }

    fun pruneStaleTempFiles(context: Context) {
        val root = voicesRootDir(context)
        if (!root.isDirectory) return
        root.listFiles().orEmpty().forEach { child ->
            if (child.name.startsWith(".staging-") || child.name.startsWith(".download-")) {
                runCatching {
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                }
            }
        }
    }
}
