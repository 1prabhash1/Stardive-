package com.example.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import com.example.core.NativeMemoryCoordinator
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Generates offline speech via sherpa-onnx [OfflineTts] for both:
 * - VITS Piper voices (model `.onnx`, `tokens.txt`, `espeak-ng-data`)
 * - Pocket TTS voice cloning ("My Voice", English only, using encrypted in-memory WAV reference)
 *
 * All model initialization, synthesis, and [AudioTrack] playback run strictly off the main thread,
 * serialized via [NativeMemoryCoordinator.sherpaEngineLock] so multiple screens never double-allocate
 * or free a native ONNX engine mid-inference. All UI callbacks are dispatched onto the main looper.
 */
class SherpaOfflineTtsPlayer(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "stardive-sherpa-tts").apply { isDaemon = true }
    }
    private val shutdownRequested = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private val activeTrack = AtomicReference<AudioTrack?>(null)

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    @Volatile
    private var cachedVoiceId: String? = null

    @Volatile
    private var cachedTts: OfflineTts? = null

    private val unregisterMemoryHook: () -> Unit = NativeMemoryCoordinator.registerTtsReleaser {
        if (!shutdownRequested.get()) {
            interrupt()
            runCatching {
                workerExecutor.execute {
                    synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                        releaseCachedEngineLocked()
                    }
                }
            }
        }
    }

    private fun postToMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun speak(
        voiceId: String,
        text: String,
        speed: Float,
        onFallback: (() -> Unit)? = null,
    ) {
        val clean = sanitizeForTts(text)
        if (clean.isEmpty() || shutdownRequested.get()) return

        val myGen = generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = true

        runCatching {
            workerExecutor.execute {
                if (shutdownRequested.get() || generation.get() != myGen) return@execute
                try {
                    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
                    val generated = synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                        if (shutdownRequested.get() || generation.get() != myGen) return@synchronized null
                        NativeMemoryCoordinator.prepareForTtsLoad(appContext, isPocketCloning = false)
                        val tts = getOrCreateVitsEngineLocked(voiceId) ?: return@synchronized null
                        if (shutdownRequested.get() || generation.get() != myGen) return@synchronized null
                        tts.generate(clean, 0, safeSpeed)
                    }
                    if (generated == null) {
                        if (!shutdownRequested.get() && generation.get() == myGen) {
                            clearSpeakingIfCurrent(myGen)
                            onFallback?.let { cb -> postToMain(cb) }
                        }
                        return@execute
                    }
                    if (shutdownRequested.get() || generation.get() != myGen) return@execute

                    val samples = generated.samples
                    if (samples.isEmpty()) {
                        clearSpeakingIfCurrent(myGen)
                        onFallback?.let { cb -> postToMain(cb) }
                        return@execute
                    }

                    playSamples(
                        samples = samples,
                        sampleRate = generated.sampleRate.takeIf { it in 8_000..48_000 } ?: 22_050,
                        myGen = myGen,
                    )
                } catch (_: Throwable) {
                    if (!shutdownRequested.get() && generation.get() == myGen) {
                        synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                            releaseCachedEngineLocked()
                        }
                        clearSpeakingIfCurrent(myGen)
                        onFallback?.let { cb -> postToMain(cb) }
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
     * Synthesizes English speech using Pocket TTS and the user's decrypted reference WAV.
     * Refuses Devanagari/Hindi text defensively so Hindi always routes to Piper voices.
     */
    fun speakWithMyVoice(
        text: String,
        speed: Float,
        onFallback: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null,
    ) {
        val clean = sanitizeForTts(text)
        if (clean.isEmpty() || shutdownRequested.get()) {
            if (text.isNotBlank()) {
                onError?.let { cb -> postToMain { cb("Enter a short English sentence with words to speak.") } }
            }
            return
        }
        if (MyVoiceCatalog.containsDevanagari(clean)) {
            onFallback?.let { cb -> postToMain(cb) }
            return
        }

        val myGen = generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = true

        runCatching {
            workerExecutor.execute {
                var rawWav: ByteArray? = null
                var refSamples: FloatArray? = null
                try {
                    if (shutdownRequested.get() || generation.get() != myGen) return@execute

                    if (MyVoiceCatalog.resolvePocketModelFiles(appContext) == null) {
                        clearSpeakingIfCurrent(myGen)
                        onError?.let { cb -> postToMain { cb("Pocket TTS model is not installed.") } }
                        onFallback?.let { cb -> postToMain(cb) }
                        return@execute
                    }

                    rawWav = MyVoiceCatalog.loadDecryptedRecording(appContext)
                    val decoded = rawWav?.let { runCatching { MyVoiceWavCodec.decodeMonoPcm16Wav(it) }.getOrNull() }
                    MyVoiceCrypto.zeroOut(rawWav)
                    rawWav = null

                    if (decoded == null || decoded.samples.isEmpty() || decoded.sampleRate !in 8_000..48_000) {
                        clearSpeakingIfCurrent(myGen)
                        onError?.let { cb -> postToMain { cb("Saved voice recording could not be loaded. Try re-recording and saving it.") } }
                        onFallback?.let { cb -> postToMain(cb) }
                        return@execute
                    }

                    // Cap reference audio to 10 seconds to prevent native ONNX memory spikes and slow cloning.
                    val maxRefSamples = decoded.sampleRate * 10
                    val trimmedRef = if (decoded.samples.size > maxRefSamples) {
                        val copy = decoded.samples.copyOf(maxRefSamples)
                        MyVoiceCrypto.zeroOut(decoded.samples)
                        copy
                    } else {
                        decoded.samples
                    }
                    refSamples = trimmedRef

                    if (trimmedRef.size < decoded.sampleRate) {
                        clearSpeakingIfCurrent(myGen)
                        onError?.let { cb -> postToMain { cb("Voice sample is too short. Record at least 5 seconds and save.") } }
                        onFallback?.let { cb -> postToMain(cb) }
                        return@execute
                    }

                    if (shutdownRequested.get() || generation.get() != myGen) return@execute

                    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
                    val safeSteps = if (NativeMemoryCoordinator.isLowRamDevice(appContext)) 3 else 4
                    val genConfig = GenerationConfig(
                        silenceScale = 0.2f,
                        speed = safeSpeed,
                        sid = 0,
                        referenceAudio = trimmedRef,
                        referenceSampleRate = decoded.sampleRate,
                        referenceText = MyVoiceCatalog.RECORDING_PROMPT_SENTENCE,
                        numSteps = safeSteps,
                        extra = emptyMap(),
                    )

                    val generated = synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                        if (shutdownRequested.get() || generation.get() != myGen) return@synchronized null
                        NativeMemoryCoordinator.prepareForTtsLoad(appContext, isPocketCloning = true)
                        val tts = getOrCreatePocketEngineLocked() ?: return@synchronized null
                        if (shutdownRequested.get() || generation.get() != myGen) return@synchronized null
                        tts.generateWithConfigAndCallback(clean, genConfig) { _ ->
                            if (shutdownRequested.get() || generation.get() != myGen) 0 else 1
                        }
                    }

                    if (shutdownRequested.get() || generation.get() != myGen) return@execute

                    val samples = generated?.samples
                    if (samples == null || samples.isEmpty()) {
                        clearSpeakingIfCurrent(myGen)
                        onError?.let { cb -> postToMain { cb("Pocket TTS couldn't generate audio. Try a shorter sentence or re-record.") } }
                        onFallback?.let { cb -> postToMain(cb) }
                        return@execute
                    }

                    playSamples(
                        samples = samples,
                        sampleRate = generated.sampleRate.takeIf { it in 8_000..48_000 } ?: 24_000,
                        myGen = myGen,
                    )
                } catch (oom: OutOfMemoryError) {
                    synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                        releaseCachedEngineLocked()
                    }
                    if (!shutdownRequested.get() && generation.get() == myGen) {
                        clearSpeakingIfCurrent(myGen)
                        onError?.let { cb ->
                            postToMain { cb("Not enough free RAM for My Voice right now. Close other apps or use a Piper voice.") }
                        }
                        onFallback?.let { cb -> postToMain(cb) }
                    }
                } catch (t: Throwable) {
                    synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                        releaseCachedEngineLocked()
                    }
                    if (!shutdownRequested.get() && generation.get() == myGen) {
                        clearSpeakingIfCurrent(myGen)
                        val msg = t.localizedMessage?.takeIf { it.isNotBlank() } ?: "My Voice synthesis failed."
                        onError?.let { cb -> postToMain { cb(msg) } }
                        onFallback?.let { cb -> postToMain(cb) }
                    }
                } finally {
                    MyVoiceCrypto.zeroOut(rawWav)
                    MyVoiceCrypto.zeroOut(refSamples)
                    clearSpeakingIfCurrent(myGen)
                }
            }
        }.onFailure {
            clearSpeakingIfCurrent(myGen)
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
                    synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                        if (cachedVoiceId == voiceId) {
                            releaseCachedEngineLocked()
                        }
                    }
                }
            }
        }
    }

    fun invalidateMyVoice() {
        invalidateVoice(MyVoiceCatalog.MY_VOICE_ID)
    }

    fun interrupt() {
        generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = false
    }

    fun shutdown() {
        if (!shutdownRequested.compareAndSet(false, true)) return
        unregisterMemoryHook()
        generation.incrementAndGet()
        stopActiveTrack()
        _isSpeaking.value = false
        runCatching {
            workerExecutor.execute {
                synchronized(NativeMemoryCoordinator.sherpaEngineLock) {
                    releaseCachedEngineLocked()
                }
            }
        }
        runCatching { workerExecutor.shutdown() }
    }

    private fun clearSpeakingIfCurrent(myGen: Long) {
        if (generation.get() == myGen) {
            _isSpeaking.value = false
        }
    }

    private fun getOrCreateVitsEngineLocked(voiceId: String): OfflineTts? {
        if (cachedVoiceId == voiceId && cachedTts != null) {
            return cachedTts
        }
        releaseCachedEngineLocked()
        val resolved = SherpaVoiceCatalog.resolveModelFiles(appContext, voiceId) ?: return null
        val threads = if (NativeMemoryCoordinator.isLowRamDevice(appContext)) 1 else 2
        val vitsConfig = OfflineTtsVitsModelConfig(
            model = resolved.modelPath,
            tokens = resolved.tokensPath,
            dataDir = resolved.dataDirPath,
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vitsConfig,
            numThreads = threads,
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

    private fun getOrCreatePocketEngineLocked(): OfflineTts? {
        if (cachedVoiceId == MyVoiceCatalog.MY_VOICE_ID && cachedTts != null) {
            return cachedTts
        }
        releaseCachedEngineLocked()
        val resolved = MyVoiceCatalog.resolvePocketModelFiles(appContext) ?: return null
        val threads = if (NativeMemoryCoordinator.isLowRamDevice(appContext)) 1 else 2
        val pocketConfig = OfflineTtsPocketModelConfig(
            lmFlow = resolved.lmFlowPath,
            lmMain = resolved.lmMainPath,
            encoder = resolved.encoderPath,
            decoder = resolved.decoderPath,
            textConditioner = resolved.textConditionerPath,
            vocabJson = resolved.vocabJsonPath,
            tokenScoresJson = resolved.tokenScoresJsonPath,
            voiceEmbeddingCacheCapacity = 6,
        )
        val modelConfig = OfflineTtsModelConfig(
            pocket = pocketConfig,
            numThreads = threads,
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

    private fun releaseCachedEngineLocked() {
        runCatching { cachedTts?.release() }
        cachedTts = null
        cachedVoiceId = null
    }

    private fun sanitizeForTts(raw: String): String {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty()) return ""
        // Strip pure markdown/emoji edge cases that can cause Pocket TTS to return empty audio.
        val cleaned = trimmed.replace("**", "").replace("`", "").trim()
        return if (cleaned.any { it.isLetterOrDigit() }) cleaned else ""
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

        val track = runCatching {
            AudioTrack.Builder()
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
        }.getOrNull() ?: run {
            pcm.fill(0)
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            pcm.fill(0)
            return
        }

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
                if (track.state == AudioTrack.STATE_INITIALIZED && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.stop()
                }
            }
            runCatching { track.release() }
            pcm.fill(0)
        }
    }

    private fun stopActiveTrack() {
        val current = activeTrack.getAndSet(null) ?: return
        runCatching {
            if (current.state == AudioTrack.STATE_INITIALIZED && current.playState == AudioTrack.PLAYSTATE_PLAYING) {
                current.pause()
                current.flush()
            }
            if (current.state == AudioTrack.STATE_INITIALIZED) {
                current.stop()
            }
        }
    }
}
