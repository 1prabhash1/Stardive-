package com.example.speech

import android.content.Context
import java.io.File

data class ResolvedPocketModel(
    val lmFlowPath: String,
    val lmMainPath: String,
    val encoderPath: String,
    val decoderPath: String,
    val textConditionerPath: String,
    val vocabJsonPath: String,
    val tokenScoresJsonPath: String,
)

data class MyVoiceMetadata(
    val consentAccepted: Boolean = false,
    val hasSavedRecording: Boolean = false,
    val durationSeconds: Double = 0.0,
    val sampleRate: Int = MyVoiceCatalog.IDEAL_SAMPLE_RATE,
    val savedAtMillis: Long = 0L,
)

/**
 * Storage resolver, constants, metadata, and cleanup helper for on-device "My Voice"
 * cloning powered by sherpa-onnx Pocket TTS.
 *
 * All recordings and downloaded Pocket TTS artifacts live under `noBackupFilesDir`
 * so they remain in app-private storage and are excluded from Android backups.
 */
object MyVoiceCatalog {

    const val MY_VOICE_ID = "my_voice_pocket"
    const val MY_VOICE_DISPLAY_NAME = "My Voice"
    const val POCKET_TTS_MODEL_ID = "sherpa-onnx-pocket-tts-int8-2026-01-26"
    const val POCKET_TTS_DOWNLOAD_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$POCKET_TTS_MODEL_ID.tar.bz2"
    const val POCKET_TTS_APPROX_SIZE_LABEL = "~94 MB"

    const val CONSENT_CHECKBOX_TEXT = "This is my own voice and I agree to clone it."
    const val RECORDING_PROMPT_SENTENCE =
        "The morning sun rose slowly over the quiet harbor, casting warm golden light across the water as I stepped outside to begin a brand new day."
    const val DEFAULT_TEST_SENTENCE =
        "Hello, this is my cloned voice running privately on my phone."

    const val IDEAL_SAMPLE_RATE = 24_000
    const val FALLBACK_SAMPLE_RATE = 16_000
    const val MIN_RECORDING_SECONDS = 5.0
    const val MAX_RECORDING_SECONDS = 15.0

    const val PREFS_NAME = "stardive_my_voice"
    private const val KEY_CONSENT = "consent_accepted"
    private const val KEY_DURATION_SEC = "saved_duration_sec"
    private const val KEY_SAMPLE_RATE = "saved_sample_rate"
    private const val KEY_SAVED_AT = "saved_at_millis"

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

    fun pocketRootDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "pocket_tts")

    fun pocketModelDir(context: Context): File =
        File(pocketRootDir(context), POCKET_TTS_MODEL_ID)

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

    @Volatile
    private var cachedPocketInstalled: Boolean? = null

    @Volatile
    private var cachedPocketCheckedAtMs: Long = 0L

    @Volatile
    private var cachedHasRecording: Boolean? = null

    @Volatile
    private var cachedRecordingCheckedAtMs: Long = 0L

    private const val CACHE_TTL_MS = 2_000L

    fun invalidateCache() {
        cachedPocketInstalled = null
        cachedPocketCheckedAtMs = 0L
        cachedHasRecording = null
        cachedRecordingCheckedAtMs = 0L
    }

    fun isPocketModelInstalled(context: Context): Boolean {
        val now = System.currentTimeMillis()
        val cached = cachedPocketInstalled
        if (cached != null && now - cachedPocketCheckedAtMs < CACHE_TTL_MS) {
            return cached
        }
        val installed = resolvePocketModelFiles(context) != null
        cachedPocketInstalled = installed
        cachedPocketCheckedAtMs = now
        return installed
    }

    fun hasSavedRecording(context: Context): Boolean {
        val now = System.currentTimeMillis()
        val cached = cachedHasRecording
        if (cached != null && now - cachedRecordingCheckedAtMs < CACHE_TTL_MS) {
            return cached
        }
        val enc = encryptedVoiceFile(context)
        val exists = enc.isFile && enc.length() > 0L
        cachedHasRecording = exists
        cachedRecordingCheckedAtMs = now
        return exists
    }

    fun isReadyToSpeak(context: Context): Boolean =
        isPocketModelInstalled(context) && hasSavedRecording(context) && loadMetadata(context).consentAccepted

    fun containsDevanagari(text: String): Boolean =
        text.any { ch -> ch in '\u0900'..'\u097F' }

    fun loadMetadata(context: Context): MyVoiceMetadata {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasFile = hasSavedRecording(context)
        return MyVoiceMetadata(
            consentAccepted = prefs.getBoolean(KEY_CONSENT, false),
            hasSavedRecording = hasFile,
            durationSeconds = if (hasFile) prefs.getFloat(KEY_DURATION_SEC, 0f).toDouble() else 0.0,
            sampleRate = prefs.getInt(KEY_SAMPLE_RATE, IDEAL_SAMPLE_RATE),
            savedAtMillis = if (hasFile) prefs.getLong(KEY_SAVED_AT, 0L) else 0L,
        )
    }

    fun saveConsent(context: Context, accepted: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_CONSENT, accepted).apply()
    }

    fun saveEncryptedRecording(
        context: Context,
        wavBytes: ByteArray,
        durationSeconds: Double,
        sampleRate: Int,
        encryptor: ((ByteArray) -> ByteArray)? = null,
    ): Boolean {
        val dir = myVoiceRootDir(context)
        if (!dir.exists() && !dir.mkdirs()) return false

        val finalFile = encryptedVoiceFile(context)
        val tmpFile = File(dir, "reference_voice.wav.enc.tmp")
        return try {
            val encrypted = if (encryptor != null) {
                encryptor(wavBytes)
            } else {
                try {
                    MyVoiceCrypto.encrypt(wavBytes)
                } catch (_: Throwable) {
                    // Recover once if AndroidKeyStore invalidated/corrupted the old key.
                    MyVoiceCrypto.resetKeystoreKey()
                    MyVoiceCrypto.encrypt(wavBytes)
                }
            }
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
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putBoolean(KEY_CONSENT, true)
                .putFloat(KEY_DURATION_SEC, durationSeconds.toFloat())
                .putInt(KEY_SAMPLE_RATE, sampleRate)
                .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                .apply()
            invalidateCache()
            true
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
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
     * Removes all voice recording files, temporary/staging/cache files, and saved consent.
     * Optionally deletes the downloaded Pocket TTS model (~94 MB) as well.
     */
    fun deleteMyVoiceData(context: Context, alsoDeleteModel: Boolean = false) {
        val app = context.applicationContext

        // Wipe encrypted recording & any temp files in private noBackup storage
        runCatching { myVoiceRootDir(app).deleteRecursively() }

        // Wipe any stray temp files under filesDir / cacheDir
        runCatching { File(app.filesDir, "my_voice").deleteRecursively() }
        runCatching { File(app.cacheDir, "my_voice").deleteRecursively() }
        runCatching {
            app.cacheDir.listFiles().orEmpty().forEach { child ->
                if (child.name.startsWith("my_voice", ignoreCase = true) ||
                    child.name.startsWith("pocket_tts", ignoreCase = true)
                ) {
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                }
            }
        }

        // Remove any temporary download/staging artifacts in pocket_tts dir
        prunePocketTempFiles(app)

        if (alsoDeleteModel) {
            deletePocketModel(app)
        }

        // Clear metadata and consent
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()

        invalidateCache()
        if (VoiceOutputStore.current(app).activeVoiceId == MY_VOICE_ID) {
            VoiceOutputStore.selectOfflineVoice(app, null)
        }
    }

    fun deletePocketModel(context: Context) {
        val app = context.applicationContext
        runCatching { pocketRootDir(app).deleteRecursively() }
        invalidateCache()
        if (VoiceOutputStore.current(app).activeVoiceId == MY_VOICE_ID) {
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
}
