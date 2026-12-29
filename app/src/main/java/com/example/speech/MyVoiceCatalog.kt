package com.example.speech

import android.content.Context
import com.example.core.offline.OfflineModelCatalog
import java.io.File

enum class MyVoiceClonerEngine(val wire: String, val label: String) {
    POCKET("pocket", "Pocket TTS (Faster)"),
    ZIPVOICE("zipvoice", "ZipVoice");

    companion object {
        fun fromWire(value: String?): MyVoiceClonerEngine =
            entries.firstOrNull { it.wire == value } ?: POCKET
    }
}

data class ResolvedPocketModel(
    val lmFlowPath: String,
    val lmMainPath: String,
    val encoderPath: String,
    val decoderPath: String,
    val textConditionerPath: String,
    val vocabJsonPath: String,
    val tokenScoresJsonPath: String,
)

data class ResolvedZipVoiceModel(
    val tokensPath: String,
    val encoderPath: String,
    val decoderPath: String,
    val vocoderPath: String,
    val dataDirPath: String,
    val lexiconPath: String,
)

data class ImproveVoiceSample(
    val index: Int,
    val promptSentence: String,
    val hasRecording: Boolean,
    val durationSeconds: Double,
    val sampleRate: Int,
)

data class MyVoiceMetadata(
    val consentAccepted: Boolean = false,
    val hasSavedRecording: Boolean = false,
    val durationSeconds: Double = 0.0,
    val sampleRate: Int = MyVoiceCatalog.IDEAL_SAMPLE_RATE,
    val savedAtMillis: Long = 0L,
    val referenceText: String = MyVoiceCatalog.RECORDING_PROMPT_SENTENCE,
    val preferredCloner: MyVoiceClonerEngine = MyVoiceClonerEngine.POCKET,
    val zipVoiceSpeedSeconds: Double = 0.0,
    val improveSamples: List<ImproveVoiceSample> = emptyList(),
)

/**
 * Storage resolver, constants, metadata, and cleanup helper for on-device "My Voice"
 * cloning powered by sherpa-onnx Pocket TTS and ZipVoice (8 GB+ RAM).
 *
 * All recordings, 5-sample previews, and downloaded voice cloner models live under
 * `noBackupFilesDir` so they stay in app-private storage and are excluded from backups.
 */
object MyVoiceCatalog {

    const val MY_VOICE_ID = "my_voice_pocket"
    const val MY_VOICE_DISPLAY_NAME = "My Voice"
    const val POCKET_TTS_MODEL_ID = "sherpa-onnx-pocket-tts-int8-2026-01-26"
    const val POCKET_TTS_DOWNLOAD_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$POCKET_TTS_MODEL_ID.tar.bz2"
    const val POCKET_TTS_APPROX_SIZE_LABEL = "~94 MB"

    const val ZIPVOICE_MODEL_ID = "sherpa-onnx-zipvoice-distill-int8-zh-en-emilia"
    const val ZIPVOICE_DOWNLOAD_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$ZIPVOICE_MODEL_ID.tar.bz2"
    const val ZIPVOICE_VOCODER_FILE = "vocos_24khz.onnx"
    const val ZIPVOICE_VOCODER_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/$ZIPVOICE_VOCODER_FILE"
    const val ZIPVOICE_APPROX_SIZE_LABEL = "~170 MB"
    const val ZIPVOICE_MIN_RAM_GB = 7.5 // ~8 GB device physical RAM threshold

    const val CONSENT_CHECKBOX_TEXT = "This is my own voice and I agree to clone it."
    const val RECORDING_PROMPT_SENTENCE =
        "The morning sun rose slowly over the quiet harbor, casting warm golden light across the water as I stepped outside to begin a brand new day."
    const val DEFAULT_TEST_SENTENCE =
        "Hello, this is my cloned voice running privately on my phone."

    val IMPROVE_SAMPLE_SENTENCES: List<String> = listOf(
        "The morning sun rose slowly over the quiet harbor, casting warm golden light across the water.",
        "Fresh mountain air filled the valley as bright birds sang near the clear rushing stream.",
        "Good technology should stay simple, private, and reliable every single time you need it.",
        "She packed her yellow notebook, checked the morning train schedule, and left before noon.",
        "Warm twilight settled over the busy market while bright lanterns glowed above the stone street.",
    )

    const val IDEAL_SAMPLE_RATE = 24_000
    const val FALLBACK_SAMPLE_RATE = 16_000
    const val MIN_RECORDING_SECONDS = 5.0
    const val IMPROVE_MIN_RECORDING_SECONDS = 3.0
    const val MAX_RECORDING_SECONDS = 15.0

    const val PREFS_NAME = "stardive_my_voice"
    private const val KEY_CONSENT = "consent_accepted"
    private const val KEY_DURATION_SEC = "saved_duration_sec"
    private const val KEY_SAMPLE_RATE = "saved_sample_rate"
    private const val KEY_SAVED_AT = "saved_at_millis"
    private const val KEY_REFERENCE_TEXT = "saved_reference_text"
    private const val KEY_PREFERRED_CLONER = "preferred_cloner_engine"
    private const val KEY_ZIPVOICE_SPEED_SEC = "zipvoice_speed_sec"

    private const val FILE_LM_FLOW = "lm_flow.int8.onnx"
    private const val FILE_LM_MAIN = "lm_main.int8.onnx"
    private const val FILE_ENCODER = "encoder.onnx"
    private const val FILE_DECODER = "decoder.int8.onnx"
    private const val FILE_TEXT_CONDITIONER = "text_conditioner.onnx"
    private const val FILE_VOCAB_JSON = "vocab.json"
    private const val FILE_TOKEN_SCORES_JSON = "token_scores.json"

    fun myVoiceRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "my_voice")

    fun encryptedVoiceFile(context: Context): File =
        File(myVoiceRootDir(context), "reference_voice.wav.enc")

    fun encryptedImproveSampleFile(context: Context, index: Int): File =
        File(myVoiceRootDir(context), "improve_sample_${index.coerceIn(0, IMPROVE_SAMPLE_SENTENCES.lastIndex)}.wav.enc")

    fun pocketRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "pocket_tts")

    fun pocketModelDir(context: Context): File =
        File(pocketRootDir(context), POCKET_TTS_MODEL_ID)

    fun zipVoiceRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "zipvoice_tts")

    fun zipVoiceModelDir(context: Context): File =
        File(zipVoiceRootDir(context), ZIPVOICE_MODEL_ID)

    fun zipVoiceVocoderFile(context: Context): File =
        File(zipVoiceRootDir(context), ZIPVOICE_VOCODER_FILE)

    fun isZipVoiceSupported(context: Context): Boolean =
        isZipVoiceRamCompatible(OfflineModelCatalog.readDeviceSpecs(context).totalRamGb, OfflineModelCatalog.readDeviceSpecs(context).isArm64)

    fun isZipVoiceRamCompatible(totalRamGb: Double, isArm64: Boolean = true): Boolean =
        isArm64 && totalRamGb >= ZIPVOICE_MIN_RAM_GB

    fun resolvePocketModelFiles(context: Context): ResolvedPocketModel? =
        resolvePocketModelFiles(pocketModelDir(context))

    fun resolvePocketModelFiles(modelDir: File): ResolvedPocketModel? {
        if (!modelDir.isDirectory) return null
        val candidates = buildList {
            add(modelDir)
            val nested = File(modelDir, POCKET_TTS_MODEL_ID)
            if (nested.isDirectory) add(nested)
        }
        for (root in candidates) {
            val lmFlow = File(root, FILE_LM_FLOW)
            val lmMain = File(root, FILE_LM_MAIN)
            val encoder = File(root, FILE_ENCODER)
            val decoder = File(root, FILE_DECODER)
            val textConditioner = File(root, FILE_TEXT_CONDITIONER)
            val vocabJson = File(root, FILE_VOCAB_JSON)
            val tokenScoresJson = File(root, FILE_TOKEN_SCORES_JSON)
            val required = listOf(lmFlow, lmMain, encoder, decoder, textConditioner, vocabJson, tokenScoresJson)
            if (required.all { it.isFile && it.length() > 0L }) {
                return ResolvedPocketModel(
                    lmFlowPath = lmFlow.absolutePath,
                    lmMainPath = lmMain.absolutePath,
                    encoderPath = encoder.absolutePath,
                    decoderPath = decoder.absolutePath,
                    textConditionerPath = textConditioner.absolutePath,
                    vocabJsonPath = vocabJson.absolutePath,
                    tokenScoresJsonPath = tokenScoresJson.absolutePath,
                )
            }
        }
        return null
    }

    fun resolveZipVoiceModelFiles(context: Context): ResolvedZipVoiceModel? =
        resolveZipVoiceModelFiles(zipVoiceModelDir(context), zipVoiceVocoderFile(context))

    fun resolveZipVoiceModelFiles(modelDir: File, vocoderFile: File): ResolvedZipVoiceModel? {
        if (!modelDir.isDirectory || !vocoderFile.isFile || vocoderFile.length() < 100_000L) return null
        val candidates = buildList {
            add(modelDir)
            val nested = File(modelDir, ZIPVOICE_MODEL_ID)
            if (nested.isDirectory) add(nested)
        }
        for (root in candidates) {
            val files = root.listFiles().orEmpty()
            val tokens = files.firstOrNull { it.isFile && it.name == "tokens.txt" && it.length() > 0L }
                ?: continue
            val encoder = files.firstOrNull {
                it.isFile && it.length() > 0L && it.name.endsWith(".onnx") &&
                    (it.name.contains("encoder", ignoreCase = true) && !it.name.contains("decoder", ignoreCase = true))
            } ?: continue
            val decoder = files.firstOrNull {
                it.isFile && it.length() > 0L && it.name.endsWith(".onnx") &&
                    it.name.contains("decoder", ignoreCase = true)
            } ?: continue
            val dataDir = files.firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }
            val lexicon = files.firstOrNull { it.isFile && it.name == "lexicon.txt" && it.length() > 0L }
            return ResolvedZipVoiceModel(
                tokensPath = tokens.absolutePath,
                encoderPath = encoder.absolutePath,
                decoderPath = decoder.absolutePath,
                vocoderPath = vocoderFile.absolutePath,
                dataDirPath = dataDir?.absolutePath.orEmpty(),
                lexiconPath = lexicon?.absolutePath.orEmpty(),
            )
        }
        return null
    }

    fun isPocketModelInstalled(context: Context): Boolean =
        resolvePocketModelFiles(context) != null

    fun isZipVoiceInstalled(context: Context): Boolean =
        resolveZipVoiceModelFiles(context) != null

    fun hasSavedRecording(context: Context): Boolean {
        val enc = encryptedVoiceFile(context)
        return enc.isFile && enc.length() > 0L
    }

    fun isReadyToSpeak(context: Context): Boolean =
        (isPocketModelInstalled(context) || isZipVoiceInstalled(context)) &&
            hasSavedRecording(context) &&
            loadMetadata(context).consentAccepted

    fun resolveActiveClonerEngine(context: Context): MyVoiceClonerEngine {
        val meta = loadMetadata(context)
        val hasPocket = isPocketModelInstalled(context)
        val hasZip = isZipVoiceInstalled(context) && isZipVoiceSupported(context)
        return when {
            meta.preferredCloner == MyVoiceClonerEngine.ZIPVOICE && hasZip -> MyVoiceClonerEngine.ZIPVOICE
            hasPocket -> MyVoiceClonerEngine.POCKET
            hasZip -> MyVoiceClonerEngine.ZIPVOICE
            else -> MyVoiceClonerEngine.POCKET
        }
    }

    fun containsDevanagari(text: String): Boolean =
        text.any { ch -> ch in '\u0900'..'\u097F' }

    fun loadMetadata(context: Context): MyVoiceMetadata {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasFile = hasSavedRecording(app)
        val samples = IMPROVE_SAMPLE_SENTENCES.mapIndexed { idx, sentence ->
            val f = encryptedImproveSampleFile(app, idx)
            val exists = f.isFile && f.length() > 0L
            ImproveVoiceSample(
                index = idx,
                promptSentence = sentence,
                hasRecording = exists,
                durationSeconds = if (exists) prefs.getFloat("improve_${idx}_dur", 0f).toDouble() else 0.0,
                sampleRate = prefs.getInt("improve_${idx}_rate", IDEAL_SAMPLE_RATE),
            )
        }
        return MyVoiceMetadata(
            consentAccepted = prefs.getBoolean(KEY_CONSENT, false),
            hasSavedRecording = hasFile,
            durationSeconds = if (hasFile) prefs.getFloat(KEY_DURATION_SEC, 0f).toDouble() else 0.0,
            sampleRate = prefs.getInt(KEY_SAMPLE_RATE, IDEAL_SAMPLE_RATE),
            savedAtMillis = if (hasFile) prefs.getLong(KEY_SAVED_AT, 0L) else 0L,
            referenceText = prefs.getString(KEY_REFERENCE_TEXT, RECORDING_PROMPT_SENTENCE)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: RECORDING_PROMPT_SENTENCE,
            preferredCloner = MyVoiceClonerEngine.fromWire(prefs.getString(KEY_PREFERRED_CLONER, null)),
            zipVoiceSpeedSeconds = prefs.getFloat(KEY_ZIPVOICE_SPEED_SEC, 0f).toDouble(),
            improveSamples = samples,
        )
    }

    fun saveConsent(context: Context, accepted: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_CONSENT, accepted).apply()
    }

    fun setPreferredCloner(context: Context, engine: MyVoiceClonerEngine) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREFERRED_CLONER, engine.wire)
            .apply()
    }

    fun saveZipVoiceSpeed(context: Context, synthesisSeconds: Double) {
        if (synthesisSeconds <= 0.0) return
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_ZIPVOICE_SPEED_SEC, synthesisSeconds.toFloat())
            .apply()
    }

    fun saveEncryptedRecording(
        context: Context,
        wavBytes: ByteArray,
        durationSeconds: Double,
        sampleRate: Int,
        referenceText: String = RECORDING_PROMPT_SENTENCE,
        encryptor: (ByteArray) -> ByteArray = { bytes -> MyVoiceCrypto.encrypt(bytes) },
    ): Boolean {
        val dir = myVoiceRootDir(context)
        if (!dir.exists() && !dir.mkdirs()) return false

        val finalFile = encryptedVoiceFile(context)
        val tmpFile = File(dir, "reference_voice.wav.enc.tmp")
        return try {
            val encrypted = encryptor(wavBytes)
            tmpFile.outputStream().use { out ->
                out.write(encrypted)
                out.fd.sync()
            }
            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            val cleanRef = referenceText.trim().ifBlank { RECORDING_PROMPT_SENTENCE }
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putBoolean(KEY_CONSENT, true)
                .putFloat(KEY_DURATION_SEC, durationSeconds.toFloat())
                .putInt(KEY_SAMPLE_RATE, sampleRate)
                .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                .putString(KEY_REFERENCE_TEXT, cleanRef)
                .apply()
            true
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
            false
        }
    }

    fun saveImproveSample(
        context: Context,
        sampleIndex: Int,
        wavBytes: ByteArray,
        durationSeconds: Double,
        sampleRate: Int,
        encryptor: (ByteArray) -> ByteArray = { bytes -> MyVoiceCrypto.encrypt(bytes) },
    ): Boolean {
        if (sampleIndex !in IMPROVE_SAMPLE_SENTENCES.indices) return false
        val dir = myVoiceRootDir(context)
        if (!dir.exists() && !dir.mkdirs()) return false

        val finalFile = encryptedImproveSampleFile(context, sampleIndex)
        val tmpFile = File(dir, "improve_sample_$sampleIndex.wav.enc.tmp")
        return try {
            val encrypted = encryptor(wavBytes)
            tmpFile.outputStream().use { out ->
                out.write(encrypted)
                out.fd.sync()
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putFloat("improve_${sampleIndex}_dur", durationSeconds.toFloat())
                .putInt("improve_${sampleIndex}_rate", sampleRate)
                .apply()
            true
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
            false
        }
    }

    fun loadDecryptedImproveSample(
        context: Context,
        sampleIndex: Int,
        decryptor: (ByteArray) -> ByteArray = { bytes -> MyVoiceCrypto.decrypt(bytes) },
    ): ByteArray? {
        if (sampleIndex !in IMPROVE_SAMPLE_SENTENCES.indices) return null
        val encFile = encryptedImproveSampleFile(context, sampleIndex)
        if (!encFile.isFile || encFile.length() <= 0L) return null
        return runCatching { decryptor(encFile.readBytes()) }.getOrNull()
    }

    /**
     * Promotes one of the 5 recorded "Improve my voice" samples to the active My Voice reference,
     * saving both its encrypted audio and its exact spoken sentence as [KEY_REFERENCE_TEXT].
     */
    fun selectBestImproveSample(context: Context, sampleIndex: Int): Boolean {
        if (sampleIndex !in IMPROVE_SAMPLE_SENTENCES.indices) return false
        val app = context.applicationContext
        val src = encryptedImproveSampleFile(app, sampleIndex)
        if (!src.isFile || src.length() <= 0L) return false
        val dir = myVoiceRootDir(app)
        if (!dir.exists() && !dir.mkdirs()) return false
        val dst = encryptedVoiceFile(app)
        val tmp = File(dir, "reference_voice.wav.enc.tmp")
        return try {
            src.copyTo(tmp, overwrite = true)
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dur = prefs.getFloat("improve_${sampleIndex}_dur", 0f)
            val rate = prefs.getInt("improve_${sampleIndex}_rate", IDEAL_SAMPLE_RATE)
            prefs.edit()
                .putBoolean(KEY_CONSENT, true)
                .putFloat(KEY_DURATION_SEC, dur)
                .putInt(KEY_SAMPLE_RATE, rate)
                .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                .putString(KEY_REFERENCE_TEXT, IMPROVE_SAMPLE_SENTENCES[sampleIndex])
                .apply()
            true
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            false
        }
    }

    fun loadDecryptedRecording(
        context: Context,
        decryptor: (ByteArray) -> ByteArray = { bytes -> MyVoiceCrypto.decrypt(bytes) },
    ): ByteArray? {
        val encFile = encryptedVoiceFile(context)
        if (!encFile.isFile || encFile.length() <= 0L) return null
        return runCatching {
            val encrypted = encFile.readBytes()
            decryptor(encrypted)
        }.getOrNull()
    }

    /**
     * Removes all voice recording files, all 5 improve-sample takes, temporary/staging/cache files,
     * and saved consent. Optionally deletes downloaded Pocket TTS & ZipVoice models too.
     */
    fun deleteMyVoiceData(context: Context, alsoDeleteModel: Boolean = false) {
        val app = context.applicationContext

        runCatching { myVoiceRootDir(app).deleteRecursively() }
        runCatching { File(app.filesDir, "my_voice").deleteRecursively() }
        runCatching { File(app.cacheDir, "my_voice").deleteRecursively() }
        runCatching {
            app.cacheDir.listFiles().orEmpty().forEach { child ->
                if (child.name.startsWith("my_voice", ignoreCase = true) ||
                    child.name.startsWith("pocket_tts", ignoreCase = true) ||
                    child.name.startsWith("zipvoice", ignoreCase = true)
                ) {
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                }
            }
        }

        prunePocketTempFiles(app)
        pruneZipVoiceTempFiles(app)

        if (alsoDeleteModel) {
            deletePocketModel(app)
            deleteZipVoiceModel(app)
        }

        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()

        if (VoiceOutputStore.current(app).activeVoiceId == MY_VOICE_ID) {
            VoiceOutputStore.selectOfflineVoice(app, null)
        }
    }

    fun deletePocketModel(context: Context) {
        val app = context.applicationContext
        runCatching { pocketRootDir(app).deleteRecursively() }
        if (VoiceOutputStore.current(app).activeVoiceId == MY_VOICE_ID && !isZipVoiceInstalled(app)) {
            VoiceOutputStore.selectOfflineVoice(app, null)
        }
    }

    fun deleteZipVoiceModel(context: Context) {
        val app = context.applicationContext
        runCatching { zipVoiceRootDir(app).deleteRecursively() }
        val cur = loadMetadata(app).preferredCloner
        if (cur == MyVoiceClonerEngine.ZIPVOICE) {
            setPreferredCloner(app, MyVoiceClonerEngine.POCKET)
        }
        if (VoiceOutputStore.current(app).activeVoiceId == MY_VOICE_ID && !isPocketModelInstalled(app)) {
            VoiceOutputStore.selectOfflineVoice(app, null)
        }
    }

    fun prunePocketTempFiles(context: Context) {
        val root = pocketRootDir(context)
        if (!root.isDirectory) return
        root.listFiles().orEmpty().forEach { child ->
            if (child.name.startsWith(".staging-") || child.name.startsWith(".download-")) {
                runCatching {
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                }
            }
        }
    }

    fun pruneZipVoiceTempFiles(context: Context) {
        val root = zipVoiceRootDir(context)
        if (!root.isDirectory) return
        root.listFiles().orEmpty().forEach { child ->
            if (child.name.startsWith(".staging-") || child.name.startsWith(".download-") || child.name.endsWith(".part")) {
                runCatching {
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                }
            }
        }
    }
}
