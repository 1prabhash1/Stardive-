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
        SherpaVoiceSpec(
            id = "ml_IN-meera-medium",
            displayName = "Meera (Malayalam)",
            languageLabel = "Malayalam · Female",
            qualityLabel = "Natural · Medium",
            accentTag = "ml-IN",
            approxSizeLabel = "~64 MB",
            regionGroup = VoiceRegionGroup.INDIAN,
            languageCode = "ml",
            testPhrase = "നമസ്കാരം, എനിക്ക് നിങ്ങളെ എങ്ങനെ സഹായിക്കാൻ കഴിയും?",
        ),
        SherpaVoiceSpec(
            id = "ml_IN-arjun-medium",
            displayName = "Arjun (Malayalam)",
            languageLabel = "Malayalam · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "ml-IN",
            approxSizeLabel = "~64 MB",
            regionGroup = VoiceRegionGroup.INDIAN,
            languageCode = "ml",
            testPhrase = "നമസ്കാരം, എനിക്ക് നിങ്ങളെ എങ്ങനെ സഹായിക്കാൻ കഴിയും?",
        ),
        SherpaVoiceSpec(
            id = "ne_NP-google-medium",
            displayName = "Nepali Natural",
            languageLabel = "Nepali · Natural",
            qualityLabel = "Natural · Medium",
            accentTag = "ne-NP",
            approxSizeLabel = "~64 MB",
            regionGroup = VoiceRegionGroup.INDIAN,
            languageCode = "ne",
            testPhrase = "नमस्ते, म तपाईंलाई कसरी मद्दत गर्न सक्छु?",
        ),
        // Global English voices (US)
        SherpaVoiceSpec(
            id = "en_US-amy-low",
            displayName = "Amy (US)",
            languageLabel = "English · United States · Female",
            qualityLabel = "Fast · Low",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-ryan-medium",
            displayName = "Ryan (US)",
            languageLabel = "English · United States · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-lessac-medium",
            displayName = "Lessac (US)",
            languageLabel = "English · United States · Female",
            qualityLabel = "Clear · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-hfc_female-medium",
            displayName = "HFC Female (US)",
            languageLabel = "English · United States · Female",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-joe-medium",
            displayName = "Joe (US)",
            languageLabel = "English · United States · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-kristin-medium",
            displayName = "Kristin (US)",
            languageLabel = "English · United States · Female",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-ljspeech-medium",
            displayName = "LJ Speech (US)",
            languageLabel = "English · United States · Female",
            qualityLabel = "Story · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-norman-medium",
            displayName = "Norman (US)",
            languageLabel = "English · United States · Male",
            qualityLabel = "Calm · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-bryce-medium",
            displayName = "Bryce (US)",
            languageLabel = "English · United States · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-john-medium",
            displayName = "John (US)",
            languageLabel = "English · United States · Male",
            qualityLabel = "Warm · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-danny-low",
            displayName = "Danny (US)",
            languageLabel = "English · United States · Male",
            qualityLabel = "Fast · Low",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-kathleen-low",
            displayName = "Kathleen (US)",
            languageLabel = "English · United States · Female",
            qualityLabel = "Fast · Low",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_US-kusal-medium",
            displayName = "Kusal (US)",
            languageLabel = "English · United States · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "en-US",
            approxSizeLabel = "~64 MB",
        ),
        // Global English voices (UK)
        SherpaVoiceSpec(
            id = "en_GB-alan-medium",
            displayName = "Alan (UK)",
            languageLabel = "English · United Kingdom · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "en-GB",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_GB-alba-medium",
            displayName = "Alba (UK)",
            languageLabel = "English · United Kingdom · Female",
            qualityLabel = "Scottish · Medium",
            accentTag = "en-GB",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_GB-cori-medium",
            displayName = "Cori (UK)",
            languageLabel = "English · United Kingdom · Female",
            qualityLabel = "Natural · Medium",
            accentTag = "en-GB",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_GB-jenny_dioco-medium",
            displayName = "Jenny (UK)",
            languageLabel = "English · United Kingdom · Female",
            qualityLabel = "Clear · Medium",
            accentTag = "en-GB",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_GB-northern_english_male-medium",
            displayName = "Northern Male (UK)",
            languageLabel = "English · United Kingdom · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "en-GB",
            approxSizeLabel = "~64 MB",
        ),
        SherpaVoiceSpec(
            id = "en_GB-aru-medium",
            displayName = "Aru (UK)",
            languageLabel = "English · United Kingdom",
            qualityLabel = "Natural · Medium",
            accentTag = "en-GB",
            approxSizeLabel = "~64 MB",
        ),
        // Popular international voices
        SherpaVoiceSpec(
            id = "es_ES-davefx-medium",
            displayName = "Dave (Spanish)",
            languageLabel = "Spanish · Spain · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "es-ES",
            approxSizeLabel = "~64 MB",
            languageCode = "es",
            testPhrase = "Hola, ¿en qué puedo ayudarte hoy?",
        ),
        SherpaVoiceSpec(
            id = "fr_FR-siwis-medium",
            displayName = "Siwis (French)",
            languageLabel = "French · France · Female",
            qualityLabel = "Natural · Medium",
            accentTag = "fr-FR",
            approxSizeLabel = "~64 MB",
            languageCode = "fr",
            testPhrase = "Bonjour, comment puis-je vous aider ?",
        ),
        SherpaVoiceSpec(
            id = "de_DE-thorsten-medium",
            displayName = "Thorsten (German)",
            languageLabel = "German · Germany · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "de-DE",
            approxSizeLabel = "~64 MB",
            languageCode = "de",
            testPhrase = "Hallo, wie kann ich dir heute helfen?",
        ),
        SherpaVoiceSpec(
            id = "it_IT-paola-medium",
            displayName = "Paola (Italian)",
            languageLabel = "Italian · Italy · Female",
            qualityLabel = "Natural · Medium",
            accentTag = "it-IT",
            approxSizeLabel = "~64 MB",
            languageCode = "it",
            testPhrase = "Ciao, come posso aiutarti oggi?",
        ),
        SherpaVoiceSpec(
            id = "pt_BR-faber-medium",
            displayName = "Faber (Portuguese)",
            languageLabel = "Portuguese · Brazil · Male",
            qualityLabel = "Natural · Medium",
            accentTag = "pt-BR",
            approxSizeLabel = "~64 MB",
            languageCode = "pt",
            testPhrase = "Olá, como posso ajudar você hoje?",
        ),
    )

    @Volatile
    private var cachedInstalledIds: Set<String>? = null

    @Volatile
    private var cachedInstalledAtMs: Long = 0L

    private const val INSTALL_CACHE_TTL_MS = 3_000L

    fun invalidateCache() {
        cachedInstalledIds = null
        cachedInstalledAtMs = 0L
    }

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
        installedVoiceIds(context).contains(voiceId)

    fun installedVoiceIds(context: Context): Set<String> {
        val now = System.currentTimeMillis()
        val cached = cachedInstalledIds
        if (cached != null && now - cachedInstalledAtMs < INSTALL_CACHE_TTL_MS) {
            return cached
        }
        val scanned = SUPPORTED_VOICES
            .filter { resolveModelFiles(context, it.id) != null }
            .mapTo(linkedSetOf()) { it.id }
        cachedInstalledIds = scanned
        cachedInstalledAtMs = now
        return scanned
    }

    fun deleteVoice(context: Context, voiceId: String): Boolean {
        val root = voicesRootDir(context)
        val target = File(root, voiceId)
        val staging = File(root, ".staging-$voiceId")
        val downloadTmp = File(root, ".download-$voiceId.tar.bz2")
        runCatching { staging.deleteRecursively() }
        runCatching { downloadTmp.delete() }
        val deleted = if (target.exists()) target.deleteRecursively() else true
        invalidateCache()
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
