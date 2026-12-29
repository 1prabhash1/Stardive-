package com.example.core.translate

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Arrays
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Experimental on-device speech recognizer using `sherpa-onnx-whisper-small`
 * for Tamil, Bengali, Marathi, Kannada, Urdu, and optional Telugu.
 *
 * Unlike Vosk streaming, Whisper decodes utterances after speech pauses (or max 12s window)
 * off the main thread. Raw PCM samples exist strictly in volatile memory and are wiped immediately.
 */
class WhisperOfflineRecognizer(
    private val context: Context,
) {
    private val appContext = context.applicationContext
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "stardive-whisper-stt").apply { isDaemon = true }
    }
    private val active = AtomicBoolean(false)
    private val pcmBuffer = ByteArrayOutputStream(64 * 1024)
    private var speechStarted = false
    private var lastSpeechMs = 0L
    private var bufferStartMs = 0L

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var currentLanguageCode: String = "en"

    @Volatile
    private var onPartial: ((String) -> Unit)? = null

    @Volatile
    private var onUtterance: ((String, CallTranslateLanguage) -> Unit)? = null

    @Volatile
    private var currentLanguage: CallTranslateLanguage = CallTranslateLanguage.TAMIL

    suspend fun start(
        language: CallTranslateLanguage,
        onPartialResult: (String) -> Unit,
        onFinalUtterance: (String, CallTranslateLanguage) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        onPartial = onPartialResult
        onUtterance = onFinalUtterance
        currentLanguage = language

        val files = LiveCallTranslateCatalog.resolveWhisperFiles(
            LiveCallTranslateCatalog.whisperRootDir(appContext),
        ) ?: return@withContext Result.failure(
            IllegalStateException("Whisper Small (Experimental) model is not downloaded yet."),
        )

        runCatching {
            val langCode = language.code
            val existing = recognizer
            if (existing == null || currentLanguageCode != langCode) {
                runCatching { existing?.release() }
                val whisperConfig = OfflineWhisperModelConfig(
                    encoder = files.encoderPath,
                    decoder = files.decoderPath,
                    language = langCode,
                    task = "transcribe",
                )
                val modelConfig = OfflineModelConfig(
                    whisper = whisperConfig,
                    tokens = files.tokensPath,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu",
                )
                val recConfig = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = modelConfig,
                    decodingMethod = "greedy_search",
                )
                recognizer = OfflineRecognizer(null, recConfig)
                currentLanguageCode = langCode
            }
            resetAudioWindow()
            active.set(true)
        }.onFailure {
            active.set(false)
            runCatching { recognizer?.release() }
            recognizer = null
        }
    }

    fun switchLanguage(language: CallTranslateLanguage) {
        if (!active.get()) {
            currentLanguage = language
            return
        }
        val flushBeforeSwitch = synchronized(pcmBuffer) { pcmBuffer.size() > 8000 }
        if (flushBeforeSwitch) {
            flushPending(currentLanguage)
        } else {
            resetAudioWindow()
        }
        currentLanguage = language
        executor.execute {
            runCatching {
                val files = LiveCallTranslateCatalog.resolveWhisperFiles(
                    LiveCallTranslateCatalog.whisperRootDir(appContext),
                ) ?: return@execute
                if (currentLanguageCode != language.code) {
                    runCatching { recognizer?.release() }
                    val whisperConfig = OfflineWhisperModelConfig(
                        encoder = files.encoderPath,
                        decoder = files.decoderPath,
                        language = language.code,
                        task = "transcribe",
                    )
                    val modelConfig = OfflineModelConfig(
                        whisper = whisperConfig,
                        tokens = files.tokensPath,
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                    )
                    val recConfig = OfflineRecognizerConfig(
                        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                        modelConfig = modelConfig,
                        decodingMethod = "greedy_search",
                    )
                    recognizer = OfflineRecognizer(null, recConfig)
                    currentLanguageCode = language.code
                }
            }
        }
    }

    fun appendPcm16(pcm16: ByteArray) {
        if (!active.get() || pcm16.isEmpty()) return
        val now = System.currentTimeMillis()
        val rms = computeRmsNormalized(pcm16)
        val hasSpeech = rms >= SPEECH_RMS_THRESHOLD

        var chunkToDecode: ByteArray? = null
        var decodeLang = currentLanguage

        synchronized(pcmBuffer) {
            if (bufferStartMs == 0L) bufferStartMs = now
            pcmBuffer.write(pcm16)

            if (hasSpeech) {
                speechStarted = true
                lastSpeechMs = now
                if (pcmBuffer.size() >= MIN_PARTIAL_HINT_BYTES) {
                    onPartial?.invoke("Listening (${currentLanguage.displayName}) — decodes on pause…")
                }
            }

            val silentElapsed = if (speechStarted) now - lastSpeechMs else 0L
            val windowElapsed = now - bufferStartMs

            val shouldFlushForPause = speechStarted &&
                silentElapsed >= PAUSE_FLUSH_MS &&
                pcmBuffer.size() >= MIN_UTTERANCE_BYTES
            val shouldFlushForMaxWindow = speechStarted &&
                windowElapsed >= MAX_WINDOW_MS
            val idleOverflow = !speechStarted && pcmBuffer.size() >= MAX_IDLE_PREROLL_BYTES

            if (shouldFlushForPause || shouldFlushForMaxWindow) {
                chunkToDecode = pcmBuffer.toByteArray()
                decodeLang = currentLanguage
                pcmBuffer.reset()
                speechStarted = false
                lastSpeechMs = 0L
                bufferStartMs = 0L
            } else if (idleOverflow) {
                // Keep only tiny sliding buffer in memory before speech starts.
                val raw = pcmBuffer.toByteArray()
                pcmBuffer.reset()
                val keepFrom = (raw.size - IDLE_KEEP_BYTES).coerceAtLeast(0)
                pcmBuffer.write(raw, keepFrom, raw.size - keepFrom)
                Arrays.fill(raw, 0.toByte())
            }
        }

        val readyBytes = chunkToDecode
        if (readyBytes != null) {
            decodeChunkAsync(readyBytes, decodeLang)
        }
    }

    fun flushPending(languageOverride: CallTranslateLanguage = currentLanguage) {
        val bytes = synchronized(pcmBuffer) {
            if (!speechStarted || pcmBuffer.size() < MIN_UTTERANCE_BYTES) {
                pcmBuffer.reset()
                speechStarted = false
                lastSpeechMs = 0L
                bufferStartMs = 0L
                null
            } else {
                val data = pcmBuffer.toByteArray()
                pcmBuffer.reset()
                speechStarted = false
                lastSpeechMs = 0L
                bufferStartMs = 0L
                data
            }
        }
        if (bytes != null) {
            decodeChunkAsync(bytes, languageOverride)
        }
    }

    fun stop() {
        active.set(false)
        resetAudioWindow()
        executor.execute {
            runCatching { recognizer?.release() }
            recognizer = null
        }
    }

    fun shutdown() {
        stop()
        runCatching { executor.shutdown() }
    }

    private fun decodeChunkAsync(pcmBytes: ByteArray, language: CallTranslateLanguage) {
        executor.execute {
            var floats: FloatArray? = null
            try {
                val rec = recognizer ?: return@execute
                floats = pcm16LeToFloat(pcmBytes)
                if (floats.isEmpty()) return@execute
                onPartial?.invoke("Transcribing (${language.displayName})…")
                val stream = rec.createStream()
                try {
                    stream.acceptWaveform(floats, SAMPLE_RATE)
                    rec.decode(stream)
                    val text = rec.getResult(stream).text.trim()
                    onPartial?.invoke("")
                    if (text.isNotBlank() && !isWhisperNoiseToken(text)) {
                        onUtterance?.invoke(text, language)
                    }
                } finally {
                    runCatching { stream.release() }
                }
            } catch (_: Throwable) {
                onPartial?.invoke("")
            } finally {
                Arrays.fill(pcmBytes, 0.toByte())
                if (floats != null) Arrays.fill(floats, 0f)
            }
        }
    }

    private fun resetAudioWindow() {
        synchronized(pcmBuffer) {
            pcmBuffer.reset()
            speechStarted = false
            lastSpeechMs = 0L
            bufferStartMs = 0L
        }
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val SPEECH_RMS_THRESHOLD = 0.015f
        private const val PAUSE_FLUSH_MS = 850L
        private const val MAX_WINDOW_MS = 11_000L
        private const val MIN_UTTERANCE_BYTES = 16000 * 2 * 4 / 10 // 0.4s
        private const val MIN_PARTIAL_HINT_BYTES = 16000 * 2 * 6 / 10
        private const val MAX_IDLE_PREROLL_BYTES = 16000 * 2 * 2 // 2s
        private const val IDLE_KEEP_BYTES = 16000 * 2 / 4 // 0.25s

        private fun computeRmsNormalized(pcm16: ByteArray): Float {
            val count = pcm16.size / 2
            if (count == 0) return 0f
            var sumSq = 0.0
            var i = 0
            while (i + 1 < pcm16.size) {
                val lo = pcm16[i].toInt() and 0xFF
                val hi = pcm16[i + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
                sumSq += sample * sample
                i += 2
            }
            return sqrt(sumSq / count).toFloat()
        }

        private fun pcm16LeToFloat(pcm16: ByteArray): FloatArray {
            val count = pcm16.size / 2
            val out = FloatArray(count)
            var idx = 0
            var i = 0
            while (i + 1 < pcm16.size) {
                val lo = pcm16[i].toInt() and 0xFF
                val hi = pcm16[i + 1].toInt()
                out[idx++] = ((hi shl 8) or lo).toShort().toFloat() / 32768.0f
                i += 2
            }
            return out
        }

        private fun isWhisperNoiseToken(text: String): Boolean {
            val t = text.trim().lowercase()
            return t.isEmpty() ||
                t == "[blank_audio]" ||
                t == "[music]" ||
                t == "(music)" ||
                t == "you" && t.length <= 3
        }
    }
}
