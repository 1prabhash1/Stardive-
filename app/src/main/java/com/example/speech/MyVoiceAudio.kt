package com.example.speech

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

data class DecodedMonoWav(
    val samples: FloatArray,
    val sampleRate: Int,
)

data class VoiceQualityReport(
    val durationSeconds: Double,
    val sampleRate: Int,
    val rmsDb: Double,
    val peakAmplitude: Float,
    val noiseFloorDb: Double,
    val snrDb: Double,
    val clippingRatio: Double,
    val isTooShort: Boolean,
    val isTooQuiet: Boolean,
    val isNoisy: Boolean,
    val warnings: List<String>,
) {
    val hasWarnings: Boolean
        get() = warnings.isNotEmpty()
}

data class RecordedVoiceTake(
    val wavBytes: ByteArray,
    val sampleRate: Int,
    val quality: VoiceQualityReport,
)

/**
 * Pure-Kotlin mono PCM16 WAV encoder/decoder and quality analyzer for "My Voice" samples.
 */
object MyVoiceWavCodec {

    private const val HEADER_SIZE = 44
    private const val FLOOR_DB = -90.0

    fun encodeMonoPcm16Wav(pcm16: ByteArray, sampleRate: Int): ByteArray {
        val evenLen = pcm16.size and 1.inv()
        val totalDataLen = evenLen + 36
        val byteRate = sampleRate * 2 // mono * 16-bit (2 bytes)
        val buffer = ByteBuffer.allocate(HEADER_SIZE + evenLen).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(totalDataLen)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16) // PCM chunk size
        buffer.putShort(1) // PCM format
        buffer.putShort(1) // Mono
        buffer.putInt(sampleRate)
        buffer.putInt(byteRate)
        buffer.putShort(2) // Block align
        buffer.putShort(16) // Bits per sample
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(evenLen)
        buffer.put(pcm16, 0, evenLen)
        return buffer.array()
    }

    fun decodeMonoPcm16Wav(wavBytes: ByteArray): DecodedMonoWav? {
        if (wavBytes.size < HEADER_SIZE) return null
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = String(wavBytes, 0, 4, Charsets.US_ASCII)
        val wave = String(wavBytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        var offset = 12
        var sampleRate = 0
        var channels = 0
        var bitsPerSample = 0
        var audioFormat = 0
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 0 || offset + 8L + chunkSize.toLong() > wavBytes.size.toLong()) {
                return null
            }
            when (chunkId) {
                "fmt " -> {
                    if (chunkSize < 16) return null
                    audioFormat = buf.getShort(offset + 8).toInt() and 0xFFFF
                    channels = buf.getShort(offset + 10).toInt() and 0xFFFF
                    sampleRate = buf.getInt(offset + 12)
                    bitsPerSample = buf.getShort(offset + 22).toInt() and 0xFFFF
                }
                "data" -> {
                    dataOffset = offset + 8
                    dataSize = chunkSize
                    break
                }
            }
            offset += 8 + chunkSize + (chunkSize and 1)
        }

        if (audioFormat != 1 || channels != 1 || bitsPerSample != 16 || sampleRate <= 0 || dataOffset < 0) {
            return null
        }

        val sampleCount = dataSize / 2
        if (sampleCount <= 0) return null
        val samples = FloatArray(sampleCount)
        var pos = dataOffset
        for (i in 0 until sampleCount) {
            val s = buf.getShort(pos)
            samples[i] = (s / 32768f).coerceIn(-1f, 1f)
            pos += 2
        }
        return DecodedMonoWav(samples = samples, sampleRate = sampleRate)
    }

    fun extractPcm16Payload(wavBytes: ByteArray): Pair<ByteArray, Int>? {
        if (wavBytes.size < HEADER_SIZE) return null
        val decoded = decodeMonoPcm16Wav(wavBytes) ?: return null
        val pcm = ByteArray(decoded.samples.size * 2)
        val bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        for (s in decoded.samples) {
            bb.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }
        MyVoiceCrypto.zeroOut(decoded.samples)
        return pcm to decoded.sampleRate
    }

    fun analyzePcm16(pcm16: ByteArray, sampleRate: Int): VoiceQualityReport {
        val sampleCount = pcm16.size / 2
        val safeRate = sampleRate.coerceAtLeast(1)
        val durationSeconds = sampleCount.toDouble() / safeRate.toDouble()

        if (sampleCount == 0) {
            return VoiceQualityReport(
                durationSeconds = 0.0,
                sampleRate = safeRate,
                rmsDb = FLOOR_DB,
                peakAmplitude = 0f,
                noiseFloorDb = FLOOR_DB,
                snrDb = 0.0,
                clippingRatio = 0.0,
                isTooShort = true,
                isTooQuiet = true,
                isNoisy = false,
                warnings = listOf(
                    "Recording is too short (0.0s). Read the sentence for about 10 seconds.",
                    "Recording is too quiet. Speak clearly into the microphone.",
                ),
            )
        }

        val shorts = ByteBuffer.wrap(pcm16, 0, sampleCount * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()

        var sumSq = 0.0
        var peak = 0f
        var clippedCount = 0

        val frameSize = (safeRate / 20).coerceAtLeast(160) // 50 ms frames
        val frameRmsList = ArrayList<Double>((sampleCount / frameSize) + 1)
        var frameSumSq = 0.0
        var frameCount = 0

        for (i in 0 until sampleCount) {
            val raw = shorts.get(i).toInt()
            val normalized = raw / 32768.0
            val absVal = abs(normalized).toFloat()
            if (absVal > peak) peak = absVal
            if (absVal >= 0.985f) clippedCount++

            val sq = normalized * normalized
            sumSq += sq
            frameSumSq += sq
            frameCount++

            if (frameCount == frameSize) {
                frameRmsList.add(sqrt(frameSumSq / frameCount))
                frameSumSq = 0.0
                frameCount = 0
            }
        }
        if (frameCount >= frameSize / 2) {
            frameRmsList.add(sqrt(frameSumSq / frameCount))
        }

        val overallRms = sqrt(sumSq / sampleCount)
        val rmsDb = toDb(overallRms)
        val clippingRatio = clippedCount.toDouble() / sampleCount.toDouble()

        val sortedFrames = frameRmsList.sorted()
        val noiseFloorDb: Double
        val speechLevelDb: Double
        val snrDb: Double
        if (sortedFrames.size >= 4) {
            val lowIdx = (sortedFrames.size * 0.15).toInt().coerceIn(0, sortedFrames.lastIndex)
            val highIdx = (sortedFrames.size * 0.85).toInt().coerceIn(0, sortedFrames.lastIndex)
            noiseFloorDb = toDb(sortedFrames[lowIdx])
            speechLevelDb = toDb(sortedFrames[highIdx])
            snrDb = (speechLevelDb - noiseFloorDb).coerceAtLeast(0.0)
        } else {
            noiseFloorDb = rmsDb
            speechLevelDb = rmsDb
            snrDb = 0.0
        }

        val isTooShort = durationSeconds < MyVoiceCatalog.MIN_RECORDING_SECONDS
        val isTooQuiet = rmsDb < -34.0 || peak < 0.08f
        val isHighNoiseFloor = noiseFloorDb > -30.0
        val isLowSnr = !isTooQuiet && sortedFrames.size >= 6 && snrDb < 9.0
        val isClipped = clippingRatio > 0.01
        val isNoisy = isHighNoiseFloor || isLowSnr || isClipped

        val warnings = buildList {
            if (isTooShort) {
                add(
                    String.format(
                        Locale.US,
                        "Too short (%.1fs). Read the sentence for about 10 seconds for better voice cloning.",
                        durationSeconds,
                    ),
                )
            }
            if (isTooQuiet) {
                add("Too quiet. Hold your phone closer and speak at a normal, steady volume.")
            }
            if (isClipped) {
                add("Audio is distorting/clipping. Move slightly farther from the microphone.")
            } else if (isHighNoiseFloor || isLowSnr) {
                add("Background noise detected. Try recording in a quieter room.")
            }
        }

        return VoiceQualityReport(
            durationSeconds = durationSeconds,
            sampleRate = safeRate,
            rmsDb = rmsDb,
            peakAmplitude = peak,
            noiseFloorDb = noiseFloorDb,
            snrDb = snrDb,
            clippingRatio = clippingRatio,
            isTooShort = isTooShort,
            isTooQuiet = isTooQuiet,
            isNoisy = isNoisy,
            warnings = warnings,
        )
    }

    private fun toDb(amplitude: Double): Double =
        if (amplitude <= 1e-5) FLOOR_DB else (20.0 * log10(amplitude)).coerceAtLeast(FLOOR_DB)
}

/**
 * Records mono PCM16 audio strictly in memory (no unencrypted WAV written to disk)
 * and emits live level and elapsed seconds. Automatically stops at [MyVoiceCatalog.MAX_RECORDING_SECONDS].
 */
class MyVoiceRecorder {

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _elapsedSeconds = MutableStateFlow(0.0)
    val elapsedSeconds: StateFlow<Double> = _elapsedSeconds.asStateFlow()

    private val keepRecording = AtomicBoolean(false)
    private var recordJob: Job? = null

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onFinished: (RecordedVoiceTake) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (keepRecording.get()) return
        keepRecording.set(true)
        _level.value = 0f
        _elapsedSeconds.value = 0.0

        recordJob = scope.launch(Dispatchers.IO) {
            val (audioRecord, sampleRate) = openAudioRecord()
                ?: run {
                    keepRecording.set(false)
                    _isRecording.value = false
                    withContext(Dispatchers.Main) {
                        onError("Microphone could not be initialized. Check permissions and try again.")
                    }
                    return@launch
                }

            val maxBytes = (MyVoiceCatalog.MAX_RECORDING_SECONDS * sampleRate * 2).toInt()
            val pcmStream = ByteArrayOutputStream(minOf(maxBytes, sampleRate * 2 * 12))
            val readBuffer = ByteArray((sampleRate / 20) * 2) // 50ms chunks

            try {
                audioRecord.startRecording()
                if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    keepRecording.set(false)
                    _isRecording.value = false
                    withContext(Dispatchers.Main) {
                        onError("Microphone is busy or unavailable. Stop any active voice session and try again.")
                    }
                    return@launch
                }
                _isRecording.value = true

                while (isActive && keepRecording.get() && pcmStream.size() < maxBytes) {
                    val remaining = maxBytes - pcmStream.size()
                    val toRead = minOf(readBuffer.size, remaining)
                    val read = audioRecord.read(readBuffer, 0, toRead, AudioRecord.READ_BLOCKING)
                    if (read > 0) {
                        pcmStream.write(readBuffer, 0, read)
                        _level.value = computeLevel(readBuffer, read)
                        _elapsedSeconds.value = (pcmStream.size() / 2.0) / sampleRate.toDouble()
                    } else if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_DEAD_OBJECT) {
                        break
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (_: CancellationException) {
                // Stopped normally
                return@launch
            } catch (e: Throwable) {
                keepRecording.set(false)
                _isRecording.value = false
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Recording failed.")
                }
                return@launch
            } finally {
                keepRecording.set(false)
                _isRecording.value = false
                _level.value = 0f
                runCatching {
                    if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        audioRecord.stop()
                    }
                }
                runCatching { audioRecord.release() }
            }

            if (pcmStream.size() < 64) {
                withContext(Dispatchers.Main) {
                    onError("No microphone audio was captured. Make sure no other app is using the mic.")
                }
                return@launch
            }

            val pcmBytes = pcmStream.toByteArray()
            val quality = MyVoiceWavCodec.analyzePcm16(pcmBytes, sampleRate)
            val wavBytes = MyVoiceWavCodec.encodeMonoPcm16Wav(pcmBytes, sampleRate)
            MyVoiceCrypto.zeroOut(pcmBytes)

            withContext(Dispatchers.Main) {
                onFinished(
                    RecordedVoiceTake(
                        wavBytes = wavBytes,
                        sampleRate = sampleRate,
                        quality = quality,
                    ),
                )
            }
        }
    }

    fun stop() {
        keepRecording.set(false)
    }

    fun release() {
        keepRecording.set(false)
        recordJob?.cancel()
        recordJob = null
        _isRecording.value = false
        _level.value = 0f
    }

    @SuppressLint("MissingPermission")
    private fun openAudioRecord(): Pair<AudioRecord, Int>? {
        val candidates = listOf(MyVoiceCatalog.IDEAL_SAMPLE_RATE, MyVoiceCatalog.FALLBACK_SAMPLE_RATE)
        for (rate in candidates) {
            val minBuf = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) continue
            val bufSize = maxOf(minBuf * 2, 4096)
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize,
                )
            }.getOrNull() ?: continue

            if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                return recorder to rate
            }
            runCatching { recorder.release() }
        }
        return null
    }

    private fun computeLevel(buffer: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        val samples = length / 2
        val shorts = ByteBuffer.wrap(buffer, 0, samples * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        var sumSq = 0.0
        for (i in 0 until samples) {
            val s = shorts.get(i) / 32768.0
            sumSq += s * s
        }
        return (sqrt(sumSq / samples) * 4.2).toFloat().coerceIn(0f, 1f)
    }
}

/**
 * Plays a recorded mono WAV [ByteArray] through [AudioTrack] strictly off the main thread.
 */
class MyVoiceClipPlayer {

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val generation = AtomicLong(0L)
    private val activeTrack = AtomicReference<AudioTrack?>(null)
    private var playJob: Job? = null

    fun playWav(scope: CoroutineScope, wavBytes: ByteArray, zeroBytesOnFinish: Boolean = false) {
        val myGen = generation.incrementAndGet()
        stopActiveTrack()
        playJob?.cancel()

        playJob = scope.launch(Dispatchers.IO) {
            val decoded = runCatching { MyVoiceWavCodec.decodeMonoPcm16Wav(wavBytes) }.getOrNull()
            if (decoded == null) {
                if (zeroBytesOnFinish) MyVoiceCrypto.zeroOut(wavBytes)
                return@launch
            }
            val samples = decoded.samples
            val sampleRate = decoded.sampleRate.coerceIn(8_000, 48_000)
            var track: AudioTrack? = null
            try {
                val pcm = ShortArray(samples.size) { i ->
                    (samples[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
                }
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(4096)

                val created = runCatching {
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
                        .setBufferSizeInBytes(maxOf(minBuf, (sampleRate / 5) * 2))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                }.getOrNull() ?: return@launch

                if (created.state != AudioTrack.STATE_INITIALIZED) {
                    runCatching { created.release() }
                    return@launch
                }

                track = created
                activeTrack.set(created)
                _isPlaying.value = true
                try {
                    created.play()
                    var offset = 0
                    val chunk = 2048
                    while (offset < pcm.size && isActive && generation.get() == myGen) {
                        val written = created.write(pcm, offset, minOf(chunk, pcm.size - offset), AudioTrack.WRITE_BLOCKING)
                        if (written <= 0) break
                        offset += written
                    }
                    if (generation.get() == myGen) {
                        runCatching { created.stop() }
                    }
                } finally {
                    pcm.fill(0)
                }
            } finally {
                track?.let { t ->
                    activeTrack.compareAndSet(t, null)
                    runCatching {
                        if (t.state == AudioTrack.STATE_INITIALIZED && t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            t.pause()
                            t.flush()
                        }
                        if (t.state == AudioTrack.STATE_INITIALIZED) {
                            t.stop()
                        }
                    }
                    runCatching { t.release() }
                }
                MyVoiceCrypto.zeroOut(samples)
                if (zeroBytesOnFinish) MyVoiceCrypto.zeroOut(wavBytes)
                if (generation.get() == myGen) {
                    _isPlaying.value = false
                }
            }
        }
    }

    fun stop() {
        generation.incrementAndGet()
        stopActiveTrack()
        playJob?.cancel()
        playJob = null
        _isPlaying.value = false
    }

    private fun stopActiveTrack() {
        val track = activeTrack.getAndSet(null) ?: return
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.stop()
        }
    }
}
