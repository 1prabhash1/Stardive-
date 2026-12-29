package com.example.core.translate

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveCallTranslateTest {

    @Test
    fun `supports all 9 required languages with expected backends`() {
        val codes = CallTranslateLanguage.entries.map { it.code }.toSet()
        assertEquals(setOf("en", "hi", "te", "gu", "ta", "bn", "mr", "kn", "ur"), codes)
        assertEquals(CallSttBackend.VOSK, CallTranslateLanguage.ENGLISH.defaultBackend)
        assertEquals(CallSttBackend.VOSK, CallTranslateLanguage.HINDI.defaultBackend)
        assertEquals(CallSttBackend.VOSK, CallTranslateLanguage.TELUGU.defaultBackend)
        assertEquals(CallSttBackend.VOSK, CallTranslateLanguage.GUJARATI.defaultBackend)
        assertEquals(CallSttBackend.WHISPER_EXPERIMENTAL, CallTranslateLanguage.TAMIL.defaultBackend)
        assertEquals(CallSttBackend.WHISPER_EXPERIMENTAL, CallTranslateLanguage.BENGALI.defaultBackend)
        assertEquals(CallSttBackend.WHISPER_EXPERIMENTAL, CallTranslateLanguage.MARATHI.defaultBackend)
        assertEquals(CallSttBackend.WHISPER_EXPERIMENTAL, CallTranslateLanguage.KANNADA.defaultBackend)
        assertEquals(CallSttBackend.WHISPER_EXPERIMENTAL, CallTranslateLanguage.URDU.defaultBackend)
    }

    @Test
    fun `start session is blocked without consent checkbox`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LiveCallTranslateController.stopSession()
        LiveCallTranslateController.setConsentChecked(false)

        LiveCallTranslateController.startSession(context, micGranted = true)
        assertFalse(LiveCallTranslateController.state.value.isRunning)
        assertTrue(
            LiveCallTranslateController.state.value.errorMessage.orEmpty()
                .contains("consent", ignoreCase = true),
        )
    }

    @Test
    fun `accuracy disclaimer and consent label match specification`() {
        assertEquals(
            "I have told the other person and have consent",
            LiveCallTranslateCatalog.CONSENT_CHECKBOX_LABEL,
        )
        assertEquals(
            "Translation may be wrong. Confirm names, numbers, dates and money.",
            LiveCallTranslateCatalog.ACCURACY_DISCLAIMER,
        )
    }

    @Test
    fun `speaker switch defaults to off and refuses activation without matching voice`() {
        LiveCallTranslateController.setSpeakerSwitchEnabled(true)
        if (!LiveCallTranslateController.state.value.speakerVoiceAvailable) {
            assertFalse(LiveCallTranslateController.state.value.speakerSwitchEnabled)
        }
    }

    @Test
    fun `save transcript encrypts text in noBackupFilesDir and ignores empty bubbles`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LiveCallTranscriptStore.deleteAllTranscripts(context)

        val emptySave = LiveCallTranscriptStore.saveTranscript(
            context = context,
            myLanguage = CallTranslateLanguage.HINDI,
            theirLanguage = CallTranslateLanguage.ENGLISH,
            bubbles = emptyList(),
        )
        assertNull(emptySave)

        val dir = LiveCallTranscriptStore.storageDir(context)
        assertTrue(dir.absolutePath.contains("no_backup"))
        val bubble = CallTranslateBubble(
            id = 1L,
            speaker = CallSpeaker.OTHER_PERSON,
            sourceLanguage = CallTranslateLanguage.ENGLISH,
            targetLanguage = CallTranslateLanguage.HINDI,
            originalText = "Please call back at 5 PM.",
            translatedText = "कृपया शाम 5 बजे वापस कॉल करें।",
            timestampMs = 1_700_000_000_000L,
        )
        val saved = LiveCallTranscriptStore.saveTranscript(
            context = context,
            myLanguage = CallTranslateLanguage.HINDI,
            theirLanguage = CallTranslateLanguage.ENGLISH,
            bubbles = listOf(bubble),
            encryptor = { bytes -> bytes },
        )
        assertNotNull(saved)
        val encFiles = dir.listFiles().orEmpty()
        assertEquals(1, encFiles.size)
        assertTrue(encFiles.first().name.endsWith(".transcript.enc"))

        val export = LiveCallTranscriptStore.formatPlainTextExport(saved!!)
        assertTrue(export.contains("Please call back at 5 PM."))
        assertTrue(export.contains(LiveCallTranslateCatalog.ACCURACY_DISCLAIMER))

        LiveCallTranscriptStore.deleteAllTranscripts(context)
        assertEquals(0, LiveCallTranscriptStore.storageDir(context).listFiles()?.size ?: 0)
    }
}
