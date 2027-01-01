package com.example.core.offline

import android.content.Context
import com.example.core.protocol.SpeechEvent
import com.example.core.protocol.SpeechRecognizing
import com.example.speech.AndroidSpeechRecognizer
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * TinyASR voice-input recognizer integrating `dkaraush/tinyasr` architecture:
 * - Uses TinyASR's downloaded `silero_vad.onnx` via `sherpa-onnx` native `Vad` for neural speech
 *   endpointing whenever installed (falling back to lightweight RMS energy VAD otherwise).
 * - Decodes speech cleanly using `TinyAsrNative` when `libtinyasr.so` is bundled, or seamlessly
 *   routes VAD-gated PCM to an installed language-matched `VoskOfflineRecognizer`, or on-device
 *   `AndroidSpeechRecognizer` when `allowAndroidFallback = true` (Online/Custom/OpenRouter).
 */
class TinyAsrRecognizer(
    private val context: Context,
    private val modelId: String?,
    private val scope: CoroutineScope,
    private val allowAndroidFallback: Boolean = true,
    private val onLevel: ((Float) -> Unit)? = null,
) : SpeechRecognizing {

    private val _events = MutableSharedFlow<SpeechEvent>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: Flow<SpeechEvent> = _events.asSharedFlow()

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "stardive-tinyasr-stt").apply { isDaemon = true }
    }
    private val active = AtomicBoolean(false)

    @Volatile
    private var vad: Vad? = null

    @Volatile
    private var nativeModelHandle: Long = 0L

    @Volatile
    private var nativeCtxHandle: Long = 0L

    @Volatile
    private var voskDelegate: VoskOfflineRecognizer? = null

    @Volatile
    private var voskForwardJob: Job? = null

    @Volatile
    private var androidDelegate: AndroidSpeechRecognizer? = null

    @Volatile
    private var androidForwardJob: Job? = null

    @Volatile
    private var speechActiveInVad: Boolean = false

    @Volatile
    private var lastVoiceMs: Long = 0L

    private val preRollFrames = ArrayDeque<ByteArray>(8)
    private val floatChunkBuffer = ArrayList<Float>(VAD_WINDOW_SIZE * 2)

    val usesMicCapturePcm: Boolean
        get() = androidDelegate == null

    override suspend fun start(sampleRate: Int): Unit = withContext(Dispatchers.IO) {
        val spec = TinyAsrCatalog.findSpec(modelId)
        val tzfFile = spec?.let { TinyAsrCatalog.modelFile(context, it) }?.takeIf { it.isFile && it.length() > 100_000L }

        // 1. Initialize neural Silero VAD from TinyASR's downloaded silero_vad.onnx when installed.
        if (TinyAsrCatalog.isSileroVadInstalled(context)) {
            runCatching {
                val sileroPath = TinyAsrCatalog.sileroVadFile(context).absolutePath
                val vadCfg = VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = sileroPath,
                        threshold = 0.48f,
                        minSilenceDuration = 0.40f,
                        minSpeechDuration = 0.20f,
                        windowSize = VAD_WINDOW_SIZE,
                        maxSpeechDuration = 22.0f,
                    ),
                    sampleRate = sampleRate,
                    numThreads = 1,
                    provider = "cpu",
                    debug = false,
                )
                vad = Vad(null, vadCfg)
            }.onFailure {
                runCatching { vad?.release() }
                vad = null
            }
        }

        // 2. Initialize native TinyASR (.tzf) backend if libtinyasr.so is bundled and model is present.
        if (TinyAsrNative.isNativeLoaded && tzfFile != null) {
            val loadedNative = runCatching {
                val m = TinyAsrNative.nativeCreateModel(tzfFile.absolutePath)
                if (m != 0L) {
                    val c = TinyAsrNative.nativeCreateContext(m, sampleRate)
                    if (c != 0L) {
                        nativeModelHandle = m
                        nativeCtxHandle = c
                        true
                    } else {
                        TinyAsrNative.nativeFreeModel(m)
                        false
                    }
                } else {
                    false
                }
            }.getOrDefault(false)
            if (loadedNative) {
                active.set(true)
                return@withContext
            }
        }

        // 3. Otherwise use Silero VAD + language-matched on-device Vosk model when installed.
        val matchingVoskId = TinyAsrCatalog.matchingInstalledVoskId(context, modelId)
        if (matchingVoskId != null) {
            val delegate = VoskOfflineRecognizer(context, matchingVoskId)
            voskDelegate = delegate
            voskForwardJob = scope.launch {
                delegate.events.collect { ev ->
                    _events.tryEmit(ev)
                }
            }
            delegate.start(sampleRate)
            active.set(true)
            return@withContext
        }

        // 4. In Online/Custom/OpenRouter voice choice without local .tzf/Vosk weights, fall back to Android Speech.
        if (allowAndroidFallback) {
            val delegate = AndroidSpeechRecognizer(context) { lvl -> onLevel?.invoke(lvl) }
            androidDelegate = delegate
            androidForwardJob = scope.launch {
                delegate.events.collect { ev ->
                    _events.tryEmit(ev)
                }
            }
            delegate.start(sampleRate)
            active.set(true)
            return@withContext
        }

        // Strict Offline mode without installed decode weights: keep session alive cleanly and report setup hint.
        releaseVad()
        _events.tryEmit(
            SpeechEvent.Failed(
                if (TinyAsrCatalog.isSileroVadInstalled(context)) {
                    "TinyASR Silero VAD is installed; install a TinyASR or Vosk language pack in Offline Setup → Speech to transcribe voice offline."
                } else {
                    "Download TinyASR (Silero VAD + language pack) or Vosk in Offline Setup → Speech."
                },
            ),
        )
    }

    override fun append(pcm16: ByteArray) {
        if (!active.get() || pcm16.isEmpty()) return
        if (androidDelegate != null) return // AndroidSpeechRecognizer captures its own mic stream.

        val copy = pcm16.copyOf()
        runCatching {
            executor.execute {
                if (!active.get()) return@execute
                processPcmFrame(copy)
            }
        }
    }

    private fun processPcmFrame(pcm16: ByteArray) {
        val sampleCount = pcm16.size / 2
        if (sampleCount <= 0) return
        val shorts = ShortArray(sampleCount)
        ByteBuffer.wrap(pcm16).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

        // Compute normalized audio level for RMS fallback
        var sumSq = 0.0
        val floats = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val f = shorts[i] / 32768.0f
            floats[i] = f
            sumSq += f * f
        }
        val rms = sqrt(sumSq / sampleCount)

        // Feed Silero VAD if active
        val activeVad = vad
        var isSpeech = rms > 0.018
        if (activeVad != null) {
            for (f in floats) floatChunkBuffer.add(f)
            while (floatChunkBuffer.size >= VAD_WINDOW_SIZE) {
                val window = FloatArray(VAD_WINDOW_SIZE) { idx -> floatChunkBuffer[idx] }
                repeat(VAD_WINDOW_SIZE) { floatChunkBuffer.removeAt(0) }
                activeVad.acceptWaveform(window)
                while (!activeVad.empty()) {
                    val seg = activeVad.front()
                    activeVad.pop()
                    if (nativeCtxHandle != 0L && seg.samples.isNotEmpty()) {
                        val segShorts = ShortArray(seg.samples.size) { i ->
                            (seg.samples[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                        }
                        val segText = runCatching {
                            TinyAsrNative.nativeFeedPcm16(nativeCtxHandle, segShorts, segShorts.size)
                        }.getOrDefault("")
                        if (segText.isNotBlank()) {
                            _events.tryEmit(SpeechEvent.Utterance(segText.trim()))
                        }
                    }
                }
            }
            isSpeech = activeVad.isSpeechDetected() || rms > 0.025
        }

        val now = System.currentTimeMillis()
        if (isSpeech) {
            lastVoiceMs = now
        }

        // Maintain small pre-roll ring so beginning syllables are never clipped when speech starts
        if (!speechActiveInVad && !isSpeech) {
            if (preRollFrames.size >= 6) preRollFrames.removeFirst()
            preRollFrames.addLast(pcm16)
            return
        }

        val justStarted = !speechActiveInVad && isSpeech
        if (justStarted) {
            speechActiveInVad = true
            while (preRollFrames.isNotEmpty()) {
                forwardActivePcm(preRollFrames.removeFirst(), null)
            }
        }

        forwardActivePcm(pcm16, shorts)

        if (!isSpeech && (now - lastVoiceMs) > SILENCE_HANGOVER_MS) {
            speechActiveInVad = false
        }
    }

    private fun forwardActivePcm(pcm16: ByteArray, shortsOpt: ShortArray?) {
        val ctx = nativeCtxHandle
        if (ctx != 0L) {
            val shorts = shortsOpt ?: run {
                val n = pcm16.size / 2
                ShortArray(n).also {
                    ByteBuffer.wrap(pcm16).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it)
                }
            }
            val partial = runCatching {
                TinyAsrNative.nativeFeedPcm16(ctx, shorts, shorts.size)
            }.getOrDefault("")
            if (partial.isNotBlank()) {
                _events.tryEmit(SpeechEvent.Partial(partial.trim()))
            }
        } else {
            voskDelegate?.append(pcm16)
        }
    }

    override suspend fun stop(): Unit = withContext(Dispatchers.IO) {
        active.set(false)
        androidForwardJob?.cancel()
        androidForwardJob = null
        androidDelegate?.stop()
        androidDelegate = null

        voskForwardJob?.cancel()
        voskForwardJob = null
        voskDelegate?.stop()
        voskDelegate = null

        val ctx = nativeCtxHandle
        if (ctx != 0L) {
            runCatching {
                val tail = TinyAsrNative.nativeFinalize(ctx).trim()
                if (tail.isNotBlank()) _events.tryEmit(SpeechEvent.Utterance(tail))
                TinyAsrNative.nativeFreeContext(ctx)
            }
            nativeCtxHandle = 0L
        }
        val mdl = nativeModelHandle
        if (mdl != 0L) {
            runCatching { TinyAsrNative.nativeFreeModel(mdl) }
            nativeModelHandle = 0L
        }
        releaseVad()
        runCatching { executor.shutdown() }
    }

    private fun releaseVad() {
        runCatching { vad?.flush() }
        runCatching { vad?.release() }
        vad = null
        floatChunkBuffer.clear()
        preRollFrames.clear()
    }

    companion object {
        private const val VAD_WINDOW_SIZE = 512
        private const val SILENCE_HANGOVER_MS = 650L
    }
}
