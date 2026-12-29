package com.example.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MyVoiceZipVoiceTest {

    @Test
    fun `zipvoice requires 8gb ram class and arm64`() {
        assertFalse(MyVoiceCatalog.isZipVoiceRamCompatible(totalRamGb = 6.0, isArm64 = true))
        assertFalse(MyVoiceCatalog.isZipVoiceRamCompatible(totalRamGb = 7.4, isArm64 = true))
        assertTrue(MyVoiceCatalog.isZipVoiceRamCompatible(totalRamGb = 8.0, isArm64 = true))
        assertFalse(MyVoiceCatalog.isZipVoiceRamCompatible(totalRamGb = 12.0, isArm64 = false))
    }

    @Test
    fun `zipvoice download urls match required endpoints`() {
        assertEquals(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-zipvoice-distill-int8-zh-en-emilia.tar.bz2",
            MyVoiceCatalog.ZIPVOICE_DOWNLOAD_URL,
        )
        assertEquals(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/vocos_24khz.onnx",
            MyVoiceCatalog.ZIPVOICE_VOCODER_URL,
        )
    }

    @Test
    fun `improve my voice provides 5 distinct English prompts and never says training`() {
        assertEquals(5, MyVoiceCatalog.IMPROVE_SAMPLE_SENTENCES.size)
        assertEquals(5, MyVoiceCatalog.IMPROVE_SAMPLE_SENTENCES.distinct().size)
        MyVoiceCatalog.IMPROVE_SAMPLE_SENTENCES.forEach { sentence ->
            assertFalse(sentence.contains("training", ignoreCase = true))
            assertFalse(MyVoiceCatalog.containsDevanagari(sentence))
        }
        assertEquals("This is my own voice and I agree to clone it.", MyVoiceCatalog.CONSENT_CHECKBOX_TEXT)
    }

    @Test
    fun `deleting my voice clears saved recording and improve sample files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeWav = "RIFFtest".toByteArray()
        MyVoiceCatalog.saveConsent(context, true)
        MyVoiceCatalog.saveEncryptedRecording(
            context = context,
            wavBytes = fakeWav,
            durationSeconds = 9.5,
            sampleRate = MyVoiceCatalog.IDEAL_SAMPLE_RATE,
            referenceText = MyVoiceCatalog.RECORDING_PROMPT_SENTENCE,
            encryptor = { it },
        )
        MyVoiceCatalog.saveImproveSample(
            context = context,
            sampleIndex = 0,
            wavBytes = fakeWav,
            durationSeconds = 4.2,
            sampleRate = MyVoiceCatalog.IDEAL_SAMPLE_RATE,
            encryptor = { it },
        )
        assertTrue(MyVoiceCatalog.hasSavedRecording(context))
        assertTrue(MyVoiceCatalog.encryptedImproveSampleFile(context, 0).exists())

        MyVoiceCatalog.deleteMyVoiceData(context, alsoDeleteModel = true)
        assertFalse(MyVoiceCatalog.hasSavedRecording(context))
        assertFalse(MyVoiceCatalog.encryptedImproveSampleFile(context, 0).exists())
        assertFalse(MyVoiceCatalog.loadMetadata(context).consentAccepted)
    }
}
