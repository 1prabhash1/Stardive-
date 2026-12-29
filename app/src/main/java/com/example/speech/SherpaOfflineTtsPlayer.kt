package com.example.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Generates offline speech via sherpa-onnx [OfflineTts] for:
 * - VITS Piper voices (model `.onnx`, `tokens.txt`, `espeak-ng-data`)
 * - Pocket TTS voice cloning ("My Voice", English only)
 * - ZipVoice voice cloning ("My Voice", English only, 8 GB+ RAM, passing both reference audio & exact referenceText)
 *
 * All model initialization, synthesis, and [AudioTrack] playback run strictly off the main thread.
 */
class SherpaOfflineTtsPlayer(context: Context) {

    private val appContext = context.applicationContext
    private val workerExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "stardive-sherpa-tts").apply { isDaemon = true }
    }
    private val shutdownRequested = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private val activeTrack = AtomicReference<AudioTrack?>(null)

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var cachedVoiceId: String? = null
    private var cachedTts: OfflineTts? = null

    fun speak(
        voiceId: String,
        text: String,
        speed: Float,
        onFallback: (() -> Unit)? = null,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return

        val myGen = generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = true

        runCatching {
            workerExecutor.execute {
                if (shutdownRequested.get() || generation.get() != myGen) return@execute
                try {
                    val tts = getOrCreateVitsEngine(voiceId)
                    if (tts == null) {
                        clearSpeakingIfCurrent(myGen)
                        onFallback?.invoke()
                        return@execute
                    }
                    if (shutdownRequested.get() || generation.get() != myGen) return@execute

                    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
                    val audio = tts.generate(clean, 0, safeSpeed)
                    if (shutdownRequested.get() || generation.get() != myGen) return@execute

                    val samples = audio.samples
                    if (samples.isEmpty()) {
                        clearSpeakingIfCurrent(myGen)
                        onFallback?.invoke()
                        return@execute
                    }

                    playSamples(
                        samples = samples,
                        sampleRate = audio.sampleRate.takeIf { it > 0 } ?: 22050,
                        myGen = myGen,
                    )
                } catch (_: Throwable) {
                    if (!shutdownRequested.get() && generation.get() == myGen) {
                        releaseCachedEngine()
                        clearSpeakingIfCurrent(myGen)
                        onFallback?.invoke()
                    }
                } finally {
                    clearSpeakingIfCurrent(myGen)
                }
            }
        }.onFailure {
            clearSpeakingIfCurrent(myGen)
        }
    }

    /**
     * Synthesizes English speech using Pocket TTS or ZipVoice (when [engineOverride] or preferred cloner is ZipVoice)
     * with the user's decrypted reference WAV AND exact [MyVoiceMetadata.referenceText].
     */
    fun speakWithMyVoice(
        text: String,
        speed: Float,
        engineOverride: MyVoiceClonerEngine? = null,
        onFallback: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return
        if (MyVoiceCatalog.containsDevanagari(clean)) {
            onFallback?.invoke()
            return
        }

        val myGen = generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = true

        runCatching {
            workerExecutor.execute {
                val targetEngine = engineOverride ?: MyVoiceCatalog.resolveActiveClonerEngine(appContext)
                synthesizeAndPlayCloned(
                    cleanText = clean,
                    speed = speed,
                    engine = targetEngine,
                    myGen = myGen,
                    onFallback = onFallback,
                    onError = onError,
                )
                clearSpeakingIfCurrent(myGen)
            }
        }.onFailure {
            clearSpeakingIfCurrent(myGen)
        }
    }

    /**
     * Side-by-side comparison: speaks the exact same [text] with Pocket TTS first, then ZipVoice,
     * notifying [onStage] so the UI can show which engine is currently speaking.
     */
    fun comparePocketAndZipVoice(
        text: String,
        speed: Float,
        onStage: (MyVoiceClonerEngine?) -> Unit,
        onError: ((String) -> Unit)? = null,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || shutdownRequested.get()) return
        if (MyVoiceCatalog.containsDevanagari(clean)) {
            onError?.invoke("Compare supports English text only.")
            return
        }

        val myGen = generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = true

        runCatching {
            workerExecutor.execute {
                try {
                    if (MyVoiceCatalog.isPocketModelInstalled(appContext)) {
                        onStage(MyVoiceClonerEngine.POCKET)
                        synthesizeAndPlayCloned(
                            cleanText = clean,
                            speed = speed,
                            engine = MyVoiceClonerEngine.POCKET,
                            myGen = myGen,
                            onFallback = null,
                            onError = onError,
                        )
                    }
                    if (!shutdownRequested.get() && generation.get() == myGen &&
                        MyVoiceCatalog.isZipVoiceInstalled(appContext) &&
                        MyVoiceCatalog.isZipVoiceSupported(appContext)
                    ) {
                        onStage(MyVoiceClonerEngine.ZIPVOICE)
                        synthesizeAndPlayCloned(
                            cleanText = clean,
                            speed = speed,
                            engine = MyVoiceClonerEngine.ZIPVOICE,
                            myGen = myGen,
                            onFallback = null,
                            onError = onError,
                        )
                    }
                } finally {
                    onStage(null)
                    clearSpeakingIfCurrent(myGen)
                }
            }
        }.onFailure {
            onStage(null)
            clearSpeakingIfCurrent(myGen)
        }
    }

    private fun synthesizeAndPlayCloned(
        cleanText: String,
        speed: Float,
        engine: MyVoiceClonerEngine,
        myGen: Long,
        onFallback: (() -> Unit)?,
        onError: ((String) -> Unit)?,
    ) {
        var rawWav: ByteArray? = null
        var refSamples: FloatArray? = null
        try {
            if (shutdownRequested.get() || generation.get() != myGen) return

            val tts = when (engine) {
                MyVoiceClonerEngine.ZIPVOICE -> getOrCreateZipVoiceEngine()
                MyVoiceClonerEngine.POCKET -> getOrCreatePocketEngine()
            }
            if (tts == null) {
                onError?.invoke("${engine.label} model is not installed.")
                onFallback?.invoke()
                return
            }

            rawWav = MyVoiceCatalog.loadDecryptedRecording(appContext)
            val decoded = rawWav?.let { MyVoiceWavCodec.decodeMonoPcm16Wav(it) }
            MyVoiceCrypto.zeroOut(rawWav)
            rawWav = null

            if (decoded == null || decoded.samples.isEmpty()) {
                onError?.invoke("Saved voice recording could not be loaded.")
                onFallback?.invoke()
                return
            }
            refSamples = decoded.samples
            val refText = MyVoiceCatalog.loadMetadata(appContext).referenceText

            if (shutdownRequested.get() || generation.get() != myGen) return

            val safeSpeed = speed.coerceIn(0.5f, 2.0f)
            val genConfig = GenerationConfig(
                silenceScale = 0.2f,
                speed = safeSpeed,
                sid = 0,
                referenceAudio = refSamples,
                referenceSampleRate = decoded.sampleRate,
                referenceText = refText,
                numSteps = if (engine == MyVoiceClonerEngine.ZIPVOICE) 8 else 5,
                extra = emptyMap(),
            )

            val t0 = System.nanoTime()
            val audio = tts.generateWithConfigAndCallback(cleanText, genConfig) { _ ->
                if (shutdownRequested.get() || generation.get() != myGen) 0 else 1
            }
            val elapsedSec = (System.nanoTime() - t0).coerceAtLeast(1L) / 1_000_000_000.0
            if (engine == MyVoiceClonerEngine.ZIPVOICE) {
                MyVoiceCatalog.saveZipVoiceSpeed(appContext, elapsedSec)
            }
            if (shutdownRequested.get() || generation.get() != myGen) return

            val samples = audio.samples
            if (samples.isEmpty()) {
                onError?.invoke("No audio was generated for that text.")
                onFallback?.invoke()
                return
            }

            playSamples(
                samples = samples,
                sampleRate = audio.sampleRate.takeIf { it > 0 } ?: 24000,
                myGen = myGen,
            )
        } catch (t: Throwable) {
            if (!shutdownRequested.get() && generation.get() == myGen) {
                releaseCachedEngine()
                onError?.invoke(t.localizedMessage ?: "${engine.label} synthesis failed.")
                onFallback?.invoke()
            }
        } finally {
            MyVoiceCrypto.zeroOut(rawWav)
            MyVoiceCrypto.zeroOut(refSamples)
        }
    }

    fun invalidateVoice(voiceId: String) {
        if (shutdownRequested.get()) return
        if (cachedVoiceId == voiceId) {
            generation.incrementAndGet()
            stopActiveTrack()
            _isSpeaking.value = false
            runCatching {
                workerExecutor.execute {
                    if (cachedVoiceId == voiceId) {
                        releaseCachedEngine()
                    }
                }
            }
        }
    }

    fun invalidateMyVoice() {
        val id = cachedVoiceId
        if (id == MyVoiceCatalog.MY_VOICE_ID || id == MyVoiceCatalog.ZIPVOICE_MODEL_ID) {
            invalidateVoice(id)
        }
    }

    fun interrupt() {
        generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = false
    }

    fun shutdown() {
        if (!shutdownRequested.compareAndSet(false, true)) return
        generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = false
        runCatching {
            workerExecutor.execute {
                releaseCachedEngine()
            }
        }
        runCatching { workerExecutor.shutdown() }
    }

    private fun clearSpeakingIfCurrent(myGen: Long) {
        if (generation.get() == myGen) {
            _isSpeaking.value = false
        }
    }

    private fun getOrCreateVitsEngine(voiceId: String): OfflineTts? {
        if (cachedVoiceId == voiceId && cachedTts != null) {
            return cachedTts
        }
        releaseCachedEngine()
        val resolved = SherpaVoiceCatalog.resolveModelFiles(appContext, voiceId) ?: return null
        val vitsConfig = OfflineTtsVitsModelConfig(
            model = resolved.modelPath,
            tokens = resolved.tokensPath,
            dataDir = resolved.dataDirPath,
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vitsConfig,
            numThreads = 2,
            debug = false,
            provider = "cpu",
        )
        val config = OfflineTtsConfig(
            model = modelConfig,
            maxNumSentences = 1,
        )
        val created = OfflineTts(assetManager = null, config = config)
        cachedVoiceId = voiceId
        cachedTts = created
        return created
    }

    private fun getOrCreatePocketEngine(): OfflineTts? {
        if (cachedVoiceId == MyVoiceCatalog.MY_VOICE_ID && cachedTts != null) {
            return cachedTts
        }
        releaseCachedEngine()
        val resolved = MyVoiceCatalog.resolvePocketModelFiles(appContext) ?: return null
        val pocketConfig = OfflineTtsPocketModelConfig(
            lmFlow = resolved.lmFlowPath,
            lmMain = resolved.lmMainPath,
            encoder = resolved.encoderPath,
            decoder = resolved.decoderPath,
            textConditioner = resolved.textConditionerPath,
            vocabJson = resolved.vocabJsonPath,
            tokenScoresJson = resolved.tokenScoresJsonPath,
            voiceEmbeddingCacheCapacity = 50,
        )
        val modelConfig = OfflineTtsModelConfig(
            pocket = pocketConfig,
            numThreads = 2,
            debug = false,
            provider = "cpu",
        )
        val config = OfflineTtsConfig(
            model = modelConfig,
            maxNumSentences = 1,
        )
        val created = OfflineTts(assetManager = null, config = config)
        cachedVoiceId = MyVoiceCatalog.MY_VOICE_ID
        cachedTts = created
        return created
    }

    private fun getOrCreateZipVoiceEngine(): OfflineTts? {
        if (cachedVoiceId == MyVoiceCatalog.ZIPVOICE_MODEL_ID && cachedTts != null) {
            return cachedTts
        }
        releaseCachedEngine()
        val resolved = MyVoiceCatalog.resolveZipVoiceModelFiles(appContext) ?: return null
        val zipConfig = OfflineTtsZipVoiceModelConfig(
            tokens = resolved.tokensPath,
            encoder = resolved.encoderPath,
            decoder = resolved.decoderPath,
            vocoder = resolved.vocoderPath,
            dataDir = resolved.dataDirPath,
            lexicon = resolved.lexiconPath,
            featScale = 0.1f,
            tShift = 0.5f,
            targetRms = 0.1f,
            guidanceScale = 1.0f,
        )
        val modelConfig = OfflineTtsModelConfig(
            zipvoice = zipConfig,
            numThreads = 2,
            debug = false,
            provider = "cpu",
        )
        val config = OfflineTtsConfig(
            model = modelConfig,
            maxNumSentences = 1,
        )
        val created = OfflineTts(assetManager = null, config = config)
        cachedVoiceId = MyVoiceCatalog.ZIPVOICE_MODEL_ID
        cachedTts = created
        return created
    }

    private fun releaseCachedEngine() {
        runCatching { cachedTts?.release() }
        cachedTts = null
        cachedVoiceId = null
    }

    private fun playSamples(
        samples: FloatArray,
        sampleRate: Int,
        myGen: Long,
    ) {
        val pcm = ShortArray(samples.size) { i ->
            val clamped = samples[i].coerceIn(-1.0f, 1.0f)
            (clamped * Short.MAX_VALUE).toInt().toShort()
        }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)
        val bufferSizeBytes = maxOf(minBuf, (sampleRate / 5) * 2)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufferSizeBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack.set(track)
        try {
            track.play()
            var offset = 0
            val chunkSize = 2048
            while (offset < pcm.size && !shutdownRequested.get() && generation.get() == myGen) {
                val count = minOf(chunkSize, pcm.size - offset)
                val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
            if (!shutdownRequested.get() && generation.get() == myGen) {
                runCatching { track.stop() }
            }
        } finally {
            activeTrack.compareAndSet(track, null)
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
                track.stop()
            }
            runCatching { track.release() }
            pcm.fill(0)
        }
    }

    private fun stopActiveTrack() {
        val current = activeTrack.getAndSet(null) ?: return
        runCatching {
            if (current.playState == AudioTrack.PLAYSTATE_PLAYING) {
                current.pause()
                current.flush()
            }
            current.stop()
        }
    }
}
