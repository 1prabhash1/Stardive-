package com.example.core.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.example.core.protocol.Action
import com.example.core.protocol.InputTargetResolver
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.speech.LiveAudioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhatsAppSendAndVerificationTest {

    private fun testScreenBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(20, 40, 30))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun `matches WhatsApp send button and excludes mic attach and emoji controls`() {
        val composer = InputTargetResolver.LiveCandidate(
            identifier = "entry",
            label = "Hello friend",
            left = 120.0,
            top = 1900.0,
            right = 880.0,
            bottom = 2030.0,
            isEditable = true,
            isClickable = true,
            isFocused = true,
            packageName = "com.whatsapp",
            isMultiLine = true,
        )
        val candidates = listOf(
            composer,
            InputTargetResolver.LiveCandidate(
                identifier = "emoji_picker_btn",
                label = "Emoji",
                left = 20.0,
                top = 1910.0,
                right = 110.0,
                bottom = 2020.0,
                isEditable = false,
                isClickable = true,
                isFocused = false,
                packageName = "com.whatsapp",
            ),
            InputTargetResolver.LiveCandidate(
                identifier = "voice_note_btn",
                label = "Voice message",
                left = 910.0,
                top = 1910.0,
                right = 1040.0,
                bottom = 2020.0,
                isEditable = false,
                isClickable = true,
                isFocused = false,
                packageName = "com.whatsapp",
            ),
            InputTargetResolver.LiveCandidate(
                identifier = "send",
                label = "Send",
                left = 910.0,
                top = 1910.0,
                right = 1040.0,
                bottom = 2020.0,
                isEditable = false,
                isClickable = true,
                isFocused = false,
                packageName = "com.whatsapp",
            ),
        )

        val idx = InputTargetResolver.findBestSendButtonIndex(candidates, composer)
        assertEquals(3, idx)
        assertTrue(InputTargetResolver.isSendButton("com.whatsapp:id/send", "Send"))
        assertTrue(InputTargetResolver.isSendButton("btn_send", "भेजें"))
        assertFalse(InputTargetResolver.isSendButton("voice_note_btn", "Voice message"))
        assertFalse(InputTargetResolver.isSendButton("send_feedback", "Send feedback"))
        assertTrue(
            InputTargetResolver.isLikelyMessagingComposer(
                packageName = "com.whatsapp",
                identifier = "entry",
                label = "Message",
                isEditable = true,
                isMultiLine = true,
            ),
        )
        assertFalse(
            InputTargetResolver.isLikelyMessagingComposer(
                packageName = "com.whatsapp",
                identifier = "search_src_text",
                label = "Search...",
                isEditable = true,
                isMultiLine = false,
            ),
        )
    }

    @Test
    fun `detects unsent WhatsApp draft even after Enter added a newline`() {
        val afterEnterElements = listOf(
            ScreenElement(
                index = 1,
                kind = "TextField",
                label = "Hello friend\n",
                identifier = "entry",
                x = 120.0,
                y = 1850.0,
                width = 760.0,
                height = 180.0,
                isEditable = true,
                isFocused = true,
                packageName = "com.whatsapp",
            ),
            ScreenElement(
                index = 2,
                kind = "Button",
                label = "Send",
                identifier = "send",
                x = 910.0,
                y = 1910.0,
                width = 120.0,
                height = 120.0,
                isClickable = true,
                packageName = "com.whatsapp",
            ),
        )
        val afterSentElements = listOf(
            ScreenElement(
                index = 1,
                kind = "TextField",
                label = "Message",
                identifier = "entry",
                x = 120.0,
                y = 1900.0,
                width = 760.0,
                height = 130.0,
                isEditable = true,
                isFocused = true,
                packageName = "com.whatsapp",
            ),
        )

        assertTrue(InputTargetResolver.didMessageTextRemainUnsent("Hello friend", afterEnterElements))
        assertFalse(InputTargetResolver.didMessageTextRemainUnsent("Hello friend", afterSentElements))
        assertEquals("Hello friend", InputTargetResolver.findDraftComposerText(afterEnterElements))
        assertNull(InputTargetResolver.findDraftComposerText(afterSentElements))
    }

    @Test
    fun `LivePhoneTools type_text returns typed_not_sent when WhatsApp message stays in compose box`() = runBlocking {
        val unsentObs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "TextField",
                    label = "Hello there\n",
                    identifier = "entry",
                    x = 120.0,
                    y = 1880.0,
                    width = 760.0,
                    height = 160.0,
                    isEditable = true,
                    isFocused = true,
                    packageName = "com.whatsapp",
                ),
                ScreenElement(
                    index = 2,
                    kind = "Button",
                    label = "Send",
                    identifier = "send",
                    x = 910.0,
                    y = 1910.0,
                    width = 120.0,
                    height = 120.0,
                    isClickable = true,
                    packageName = "com.whatsapp",
                ),
            ),
            appPackage = "com.whatsapp",
        )
        var submitAttempts = 0
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = unsentObs
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            override suspend fun submitActiveInput(queryText: String): Boolean {
                submitAttempts++
                return false
            }
        }

        val result = LivePhoneTools.execute(
            call = LiveFunctionCall(
                id = "c1",
                name = "type_text",
                args = JSONObject()
                    .put("element", 1)
                    .put("text", "Hello there")
                    .put("submit", true),
            ),
            phone = phone,
            requireConfirmation = false,
            lastObservation = unsentObs,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )

        assertTrue("Expected submitActiveInput to be attempted", submitAttempts >= 1)
        assertEquals("typed_not_sent", result.optString("status"))
        assertFalse(result.optBoolean("submitted", true))
        val verification = result.optJSONObject("verification")
        assertNotNull(verification)
        assertFalse(verification!!.optBoolean("verified", true))
    }

    @Test
    fun `WorkCompletionVerifier catches false completed reply when draft text remains in WhatsApp box`() = runBlocking {
        val unsentObs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "TextField",
                    label = "Hi Ravi\n",
                    identifier = "entry",
                    x = 120.0,
                    y = 1880.0,
                    width = 760.0,
                    height = 160.0,
                    isEditable = true,
                    isFocused = true,
                    packageName = "com.whatsapp",
                ),
                ScreenElement(
                    index = 2,
                    kind = "Button",
                    label = "Send",
                    identifier = "send",
                    x = 910.0,
                    y = 1910.0,
                    width = 120.0,
                    height = 120.0,
                    isClickable = true,
                    packageName = "com.whatsapp",
                ),
            ),
            appPackage = "com.whatsapp",
        )
        var capturedPrompt = ""
        val verifier = WorkCompletionVerifier(
            backend = object : WorkCompletionVerifier.VerifierBackend {
                override suspend fun generateVerificationJson(
                    modelName: String,
                    bitmap: Bitmap,
                    prompt: String,
                ): String {
                    capturedPrompt = prompt
                    // Simulate model falsely claiming workCompleted=true despite draft still sitting in box
                    return JSONObject()
                        .put("workCompleted", true)
                        .put("nextActionNeeded", "")
                        .put("statusSummary", "Message already sent.")
                        .toString()
                }
            },
        )
        val outcome = verifier.captureAndVerify(
            work = "send 'Hi Ravi' on WhatsApp",
            phone = object : PhoneControl {
                override suspend fun observe(includeImage: Boolean): Observation = unsentObs
                override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            },
        )

        assertTrue(capturedPrompt.contains("CRITICAL MESSAGING SELF-CHECK"))
        assertTrue(outcome is WorkCompletionVerifier.Outcome.NeedsNextStep)
        val needsStep = outcome as WorkCompletionVerifier.Outcome.NeedsNextStep
        assertTrue(needsStep.nextStep.contains("Send button", ignoreCase = true))
    }

    @Test
    fun `WorkCompletionVerifier never turns workCompleted=false into VerifiedComplete even with empty nextAction`() = runBlocking {
        val obs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
            appPackage = "com.android.settings",
        )
        val verifier = WorkCompletionVerifier(
            backend = object : WorkCompletionVerifier.VerifierBackend {
                override suspend fun generateVerificationJson(
                    modelName: String,
                    bitmap: Bitmap,
                    prompt: String,
                ): String = JSONObject()
                    .put("workCompleted", false)
                    .put("nextActionNeeded", "")
                    .put("statusSummary", "Setting is still turned off.")
                    .toString()
            },
        )
        val outcome = verifier.captureAndVerify(
            work = "turn on bluetooth",
            phone = object : PhoneControl {
                override suspend fun observe(includeImage: Boolean): Observation = obs
                override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            },
        )

        assertTrue(outcome is WorkCompletionVerifier.Outcome.NeedsNextStep)
    }

    @Test
    fun `GeminiLiveSessionRunner sends initial screenshot with command and verifies claims of already sent`() = runBlocking {
        val runnerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = RecordingLiveTransport()
        val obs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "TextField", "Hi Ravi", "entry", 120.0, 1900.0, 760.0, 120.0, isEditable = true, packageName = "com.whatsapp"),
                ScreenElement(2, "Button", "Send", "send", 910.0, 1900.0, 120.0, 120.0, isClickable = true, packageName = "com.whatsapp"),
            ),
            appPackage = "com.whatsapp",
        )
        var verifyCalls = 0
        val runner = GeminiLiveSessionRunner(
            client = transport,
            audioPlayer = LiveAudioPlayer(),
            phone = object : PhoneControl {
                override suspend fun observe(includeImage: Boolean): Observation = obs
                override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            },
            scope = runnerScope,
            requireConfirmation = false,
            onStatus = {},
            onInputTranscript = { _, _ -> },
            onOutputTranscript = { _, _ -> },
            onTapRecorded = {},
            onConfirmRisk = { true },
            onFatalError = {},
            interactionModeProvider = { InteractionMode.ACT },
            workVerifier = { work ->
                verifyCalls++
                WorkCompletionVerifier.Outcome.NeedsNextStep(
                    modelUsed = WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
                    summary = "Message still unsent in input box.",
                    nextStep = "Tap the Send button.",
                    promptUsed = work,
                )
            },
        )

        try {
            runner.start(LiveSetupConfig(model = GEMINI_4_LIVE_MODEL, systemInstruction = "test"))
            assertTrue(runner.sendText("send Hi Ravi"))

            withTimeout(5_000L) {
                while (transport.sentImages.isEmpty() || transport.sentTexts.isEmpty()) delay(20)
            }
            assertEquals(1, transport.sentImages.size)
            assertTrue(transport.sentTexts.first().contains("INITIAL SCREEN SNAPSHOT ATTACHED"))
            assertTrue(transport.sentTexts.first().contains("com.whatsapp"))

            // Even with zero non-passive tool calls, claiming "message is already sent" triggers screenshot self-check.
            transport.emit(LiveServerEvent.OutputText("The message is already sent."))
            transport.emit(LiveServerEvent.TurnComplete)

            withTimeout(5_000L) {
                while (verifyCalls == 0 || transport.sentTexts.none { it.startsWith("POST-WORK PHOTO CHECK") }) {
                    delay(20)
                }
            }
            assertEquals(1, verifyCalls)
            assertTrue(transport.sentTexts.any { it.startsWith("POST-WORK PHOTO CHECK") && it.contains("Tap the Send button.") })
        } finally {
            runner.stop()
            runnerScope.cancel()
        }
    }

    @Test
    fun `claimsWorkDone detects English and Hindi completion claims and ignores honest negatives`() {
        assertTrue(GeminiLiveSessionRunner.claimsWorkDone("The message is already sent."))
        assertTrue(GeminiLiveSessionRunner.claimsWorkDone("Done, I sent it!"))
        assertTrue(GeminiLiveSessionRunner.claimsWorkDone("संदेश भेज दिया गया है।"))
        assertFalse(GeminiLiveSessionRunner.claimsWorkDone("The message was not sent yet."))
        assertFalse(GeminiLiveSessionRunner.claimsWorkDone("Couldn't find the Send button."))
    }

    private class RecordingLiveTransport : LiveTransport {
        private val _events = MutableSharedFlow<LiveServerEvent>(extraBufferCapacity = 32)
        override val events: Flow<LiveServerEvent> = _events
        override val isSetupComplete: Boolean = true
        val sentTexts = mutableListOf<String>()
        val sentImages = mutableListOf<ByteArray>()

        suspend fun emit(event: LiveServerEvent) {
            _events.emit(event)
        }

        override suspend fun connect(config: LiveSetupConfig) = Unit
        override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean = true
        override fun sendScreenImage(jpegBytes: ByteArray): Boolean {
            sentImages += jpegBytes
            return true
        }
        override fun sendText(text: String): Boolean {
            sentTexts += text
            return true
        }
        override fun sendAudioStreamEnd(): Boolean = true
        override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean = true
        override fun close() = Unit
    }
}
