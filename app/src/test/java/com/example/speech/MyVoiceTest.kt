package com.example.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.KeyGenerator
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class MyVoiceTest {

    @Test
    fun pocketModelUrlAndDevanagariDetectionMatchSpec() {
        assertEquals(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2",
            MyVoiceCatalog.POCKET_TTS_DOWNLOAD_URL,
        )
        assertEquals("~94 MB", MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL)
        assertEquals(
            "This is my own voice and I agree to clone it.",
            MyVoiceCatalog.CONSENT_CHECKBOX_TEXT,
        )
        assertTrue(MyVoiceCatalog.containsDevanagari("नमस्ते, मैं आपकी कैसे मदद कर सकता हूँ?"))
        assertTrue(MyVoiceCatalog.containsDevanagari("Hello नमस्ते"))
        assertFalse(MyVoiceCatalog.containsDevanagari("Hello, this is my cloned voice."))
    }

    @Test
    fun cryptoRoundTripUsesRandomIvAndRejectsTampering() {
        val keyGen = KeyGenerator.getInstance("AES")
        keyGen.init(256)
        val key = keyGen.generateKey()

        val sample = ByteArray(1024) { (it * 31).toByte() }
        val enc1 = MyVoiceCrypto.encrypt(sample) { key }
        val enc2 = MyVoiceCrypto.encrypt(sample) { key }

        assertFalse("Ciphertext must differ across encryptions due to random IV", enc1.contentEquals(enc2))
        assertArrayEquals(sample, MyVoiceCrypto.decrypt(enc1) { key })
        assertArrayEquals(sample, MyVoiceCrypto.decrypt(enc2) { key })

        val tampered = enc1.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0xFF).toByte()
        try {
            MyVoiceCrypto.decrypt(tampered) { key }
            fail("Expected AEAD failure for tampered ciphertext")
        } catch (_: Throwable) {
            // Expected
        }
    }

    @Test
    fun wavCodecRoundTripAndQualityAnalyzerWarnings() {
        val sampleRate = 24_000

        // 1. Clean 8-second alternating speech-like tone bursts with quiet gaps
        val cleanPcm = synthesizeBursts(sampleRate, seconds = 8.0, speechAmp = 0.45f, noiseAmp = 0.002f)
        val wav = MyVoiceWavCodec.encodeMonoPcm16Wav(cleanPcm, sampleRate)
        val decoded = MyVoiceWavCodec.decodeMonoPcm16Wav(wav)
        assertNotNull(decoded)
        assertEquals(sampleRate, decoded!!.sampleRate)
        assertEquals(cleanPcm.size / 2, decoded.samples.size)

        val cleanReport = MyVoiceWavCodec.analyzePcm16(cleanPcm, sampleRate)
        assertFalse(cleanReport.isTooShort)
        assertFalse(cleanReport.isTooQuiet)
        assertFalse(cleanReport.isNoisy)
        assertFalse(cleanReport.hasWarnings)

        // 2. Too short (2s)
        val shortPcm = synthesizeBursts(sampleRate, seconds = 2.0, speechAmp = 0.45f, noiseAmp = 0.002f)
        val shortReport = MyVoiceWavCodec.analyzePcm16(shortPcm, sampleRate)
        assertTrue(shortReport.isTooShort)
        assertTrue(shortReport.warnings.any { it.contains("Too short") })

        // 3. Too quiet (8s)
        val quietPcm = synthesizeBursts(sampleRate, seconds = 8.0, speechAmp = 0.01f, noiseAmp = 0.0005f)
        val quietReport = MyVoiceWavCodec.analyzePcm16(quietPcm, sampleRate)
        assertTrue(quietReport.isTooQuiet)
        assertTrue(quietReport.warnings.any { it.contains("Too quiet") })

        // 4. Noisy (constant loud noise floor)
        val noisyPcm = synthesizeBursts(sampleRate, seconds = 8.0, speechAmp = 0.2f, noiseAmp = 0.12f)
        val noisyReport = MyVoiceWavCodec.analyzePcm16(noisyPcm, sampleRate)
        assertTrue(noisyReport.isNoisy)
        assertTrue(noisyReport.warnings.any { it.contains("noise", ignoreCase = true) || it.contains("clipping", ignoreCase = true) })
    }

    @Test
    fun routingUsesMyVoiceForEnglishOnlyAndPiperForHindi() {
        val hindiVoices = listOf("hi_IN-priyamvada-medium", "hi_IN-rohan-medium")

        // English with My Voice active & ready -> MyVoice
        assertEquals(
            SpeakerRoute.MyVoice,
            AndroidTtsSpeaker.resolveSpeakerRoute(
                text = "Good morning, how can I help you?",
                activeVoiceId = MyVoiceCatalog.MY_VOICE_ID,
                activePiperInstalled = false,
                myVoiceReady = true,
                installedHindiVoiceIds = hindiVoices,
                lastHindiVoiceId = "hi_IN-rohan-medium",
            ),
        )

        // Hindi with My Voice active -> preferred Hindi Piper voice (NEVER MyVoice)
        assertEquals(
            SpeakerRoute.Piper("hi_IN-rohan-medium"),
            AndroidTtsSpeaker.resolveSpeakerRoute(
                text = "नमस्ते, मैं आपकी कैसे मदद कर सकता हूँ?",
                activeVoiceId = MyVoiceCatalog.MY_VOICE_ID,
                activePiperInstalled = false,
                myVoiceReady = true,
                installedHindiVoiceIds = hindiVoices,
                lastHindiVoiceId = "hi_IN-rohan-medium",
            ),
        )

        // Hindi with NO Hindi Piper installed -> DefaultTts (NEVER MyVoice)
        assertEquals(
            SpeakerRoute.DefaultTts,
            AndroidTtsSpeaker.resolveSpeakerRoute(
                text = "नमस्ते दुनिया",
                activeVoiceId = MyVoiceCatalog.MY_VOICE_ID,
                activePiperInstalled = false,
                myVoiceReady = true,
                installedHindiVoiceIds = emptyList(),
                lastHindiVoiceId = null,
            ),
        )

        // English with My Voice not ready -> DefaultTts
        assertEquals(
            SpeakerRoute.DefaultTts,
            AndroidTtsSpeaker.resolveSpeakerRoute(
                text = "Hello world",
                activeVoiceId = MyVoiceCatalog.MY_VOICE_ID,
                activePiperInstalled = false,
                myVoiceReady = false,
                installedHindiVoiceIds = hindiVoices,
                lastHindiVoiceId = null,
            ),
        )
    }

    @Test
    fun extractPocketArchiveSaveEncryptedAndDeleteAllRelatedFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyGen = KeyGenerator.getInstance("AES")
        keyGen.init(256)
        val key = keyGen.generateKey()

        val archive = File(context.cacheDir, "pocket_tts_test.tar.bz2")
        val modelDir = MyVoiceCatalog.pocketModelDir(context)
        val tempDownload = File(MyVoiceCatalog.pocketRootDir(context), ".download-pocket-tts.tar.bz2")
        val strayCache = File(context.cacheDir, "my_voice_temp.wav")

        val prefix = MyVoiceCatalog.POCKET_TTS_MODEL_ID
        writeTarBz2(archive) { tar ->
            addDir(tar, "$prefix/")
            addFile(tar, "$prefix/lm_flow.int8.onnx", "lm_flow".toByteArray())
            addFile(tar, "$prefix/lm_main.int8.onnx", "lm_main".toByteArray())
            addFile(tar, "$prefix/encoder.onnx", "encoder".toByteArray())
            addFile(tar, "$prefix/decoder.int8.onnx", "decoder".toByteArray())
            addFile(tar, "$prefix/text_conditioner.onnx", "text_cond".toByteArray())
            addFile(tar, "$prefix/vocab.json", "{}".toByteArray())
            addFile(tar, "$prefix/token_scores.json", "{}".toByteArray())
        }

        try {
            SherpaVoiceDownloadWorker.extractTarBz2Safely(
                archiveFile = archive,
                destDir = modelDir,
                stripTopPrefix = prefix,
            )
            assertTrue(MyVoiceCatalog.isPocketModelInstalled(context))

            val wavBytes = MyVoiceWavCodec.encodeMonoPcm16Wav(
                synthesizeBursts(24_000, seconds = 6.0, speechAmp = 0.4f, noiseAmp = 0.002f),
                24_000,
            )
            assertTrue(
                MyVoiceCatalog.saveEncryptedRecording(
                    context = context,
                    wavBytes = wavBytes,
                    durationSeconds = 6.0,
                    sampleRate = 24_000,
                    encryptor = { MyVoiceCrypto.encrypt(it) { key } },
                ),
            )
            assertTrue(MyVoiceCatalog.isReadyToSpeak(context))
            assertTrue(MyVoiceCatalog.encryptedVoiceFile(context).absolutePath.contains("no_backup"))
            assertTrue(VoiceOutputStore.selectMyVoice(context))
            assertFalse("My Voice must not enable Devanagari AI replies", VoiceOutputStore.isHindiVoiceActive(context))

            val loaded = MyVoiceCatalog.loadDecryptedRecording(context) { MyVoiceCrypto.decrypt(it) { key } }
            assertNotNull(loaded)
            assertArrayEquals(wavBytes, loaded)

            // Create temp/cache files that must be wiped by deleteMyVoiceData
            tempDownload.writeText("partial")
            strayCache.writeText("temp")

            MyVoiceCatalog.deleteMyVoiceData(context, alsoDeleteModel = true)
            assertFalse(MyVoiceCatalog.hasSavedRecording(context))
            assertFalse(MyVoiceCatalog.isPocketModelInstalled(context))
            assertFalse(tempDownload.exists())
            assertFalse(strayCache.exists())
            assertFalse(MyVoiceCatalog.loadMetadata(context).consentAccepted)
            assertNull(VoiceOutputStore.current(context).activeVoiceId)
        } finally {
            archive.delete()
            MyVoiceCatalog.deleteMyVoiceData(context, alsoDeleteModel = true)
        }
    }

    private fun synthesizeBursts(
        sampleRate: Int,
        seconds: Double,
        speechAmp: Float,
        noiseAmp: Float,
    ): ByteArray {
        val totalSamples = (sampleRate * seconds).toInt()
        val buf = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
        val rng = Random(42)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // Alternate 0.6s active speech with 0.4s quiet pauses
            val active = (t % 1.0) < 0.6
            val tone = if (active) (speechAmp * sin(2.0 * PI * 220.0 * t)).toFloat() else 0f
            val noise = ((rng.nextFloat() * 2f) - 1f) * noiseAmp
            val sample = (tone + noise).coerceIn(-1f, 1f)
            buf.putShort((sample * 32767f).toInt().toShort())
        }
        return buf.array()
    }

    private fun writeTarBz2(outFile: File, block: (TarArchiveOutputStream) -> Unit) {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            BZip2CompressorOutputStream(fos).use { bzOut ->
                TarArchiveOutputStream(bzOut).use { tar ->
                    tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    block(tar)
                    tar.finish()
                }
            }
        }
    }

    private fun addDir(tar: TarArchiveOutputStream, name: String) {
        val entry = TarArchiveEntry(name)
        @Suppress("UNCHECKED_CAST")
        (tar as ArchiveOutputStream<ArchiveEntry>).putArchiveEntry(entry)
        tar.closeArchiveEntry()
    }

    private fun addFile(tar: TarArchiveOutputStream, name: String, bytes: ByteArray) {
        val entry = TarArchiveEntry(name)
        entry.size = bytes.size.toLong()
        @Suppress("UNCHECKED_CAST")
        (tar as ArchiveOutputStream<ArchiveEntry>).putArchiveEntry(entry)
        tar.write(bytes)
        tar.closeArchiveEntry()
    }
}
