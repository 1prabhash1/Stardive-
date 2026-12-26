package com.example.core.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.example.core.protocol.Action
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.speech.LiveAudioPlayer
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ServerException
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
class WorkCompletionVerifierTest {

    private fun serverException(message: String): ServerException {
        val ctor = ServerException::class.java.getDeclaredConstructor(String::class.java, Throwable::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(message, null)
    }

    private fun quotaExceededException(message: String): QuotaExceededException {
        val ctor = QuotaExceededException::class.java.getDeclaredConstructor(String::class.java, Throwable::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(message, null)
    }

    private fun testScreenBytes(width: Int = 540, height: Int = 960): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(25, 30, 40))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun fakePhone(
        obs: Observation,
        onObserve: (Boolean) -> Unit = {},
    ): PhoneControl = object : PhoneControl {
        override suspend fun observe(includeImage: Boolean): Observation {
            onObserve(includeImage)
            return obs
        }

        override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
    }

    @Test
    fun `captures photo and sends prompt what should I do next for work to Gemini 4 Hydrogen`() = runBlocking {
        var includeImageRequested = false
        var calledModel = ""
        var capturedPrompt = ""
        var bitmapWidth = 0
        val screenBytes = testScreenBytes()
        val obs = Observation(
            jpegBytes = screenBytes,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Button", "Downloads", "downloads_btn", 100.0, 300.0, 300.0, 90.0, isClickable = true),
            ),
            appPackage = "com.android.chrome",
        )
        val backend = object : WorkCompletionVerifier.VerifierBackend {
            override suspend fun generateVerificationJson(
                modelName: String,
                bitmap: Bitmap,
                prompt: String,
            ): String {
                calledModel = modelName
                capturedPrompt = prompt
                bitmapWidth = bitmap.width
                return JSONObject()
                    .put("workCompleted", true)
                    .put("nextActionNeeded", "")
                    .put("statusSummary", "Chrome Downloads page is clearly visible on screen.")
                    .toString()
            }
        }
        val verifier = WorkCompletionVerifier(backend = backend)

        val outcome = verifier.captureAndVerify(
            work = "open Chrome and go to Downloads",
            phone = fakePhone(obs) { includeImageRequested = it },
        )

        assertTrue("Expected fresh photo capture", includeImageRequested)
        assertEquals(WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN, calledModel)
        assertTrue(bitmapWidth > 0)
        assertTrue(
            "Expected prompt to contain 'what should I do next for <work>', got: $capturedPrompt",
            capturedPrompt.contains("what should I do next for open Chrome and go to Downloads"),
        )
        assertTrue(outcome is WorkCompletionVerifier.Outcome.VerifiedComplete)
        val complete = outcome as WorkCompletionVerifier.Outcome.VerifiedComplete
        assertEquals(WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN, complete.modelUsed)
    }

    @Test
    fun `falls over from Gemini 4 Hydrogen to next latest model when quota limit or timeout occurs`() = runBlocking {
        val attemptedModels = mutableListOf<String>()
        val obs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
            appPackage = "com.android.settings",
        )
        val backend = object : WorkCompletionVerifier.VerifierBackend {
            override suspend fun generateVerificationJson(
                modelName: String,
                bitmap: Bitmap,
                prompt: String,
            ): String {
                attemptedModels += modelName
                return when (modelName) {
                    WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN ->
                        throw serverException("HTTP 429 quota limit reached for gemini-4-hydrogen")
                    WorkCompletionVerifier.MODEL_GEMINI_38_FLASH -> {
                        delay(500L) // exceed 100ms test timeout to exercise 2nd failover too
                        "{}"
                    }
                    else -> JSONObject()
                        .put("workCompleted", false)
                        .put("nextActionNeeded", "Tap the Wi-Fi toggle switch to turn it ON.")
                        .put("statusSummary", "Settings Wi-Fi screen is open, but toggle is still OFF.")
                        .toString()
                }
            }
        }
        val verifier = WorkCompletionVerifier(
            backend = backend,
            modelCascade = listOf(
                WorkCompletionVerifier.ModelAttempt(WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN, timeoutMs = 1_000L),
                WorkCompletionVerifier.ModelAttempt(WorkCompletionVerifier.MODEL_GEMINI_38_FLASH, timeoutMs = 80L),
                WorkCompletionVerifier.ModelAttempt(WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE, timeoutMs = 1_000L),
            ),
        )

        val outcome = verifier.captureAndVerify(
            work = "turn on Wi-Fi",
            phone = fakePhone(obs),
        )

        assertEquals(
            listOf(
                WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
                WorkCompletionVerifier.MODEL_GEMINI_38_FLASH,
                WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE,
            ),
            attemptedModels,
        )
        assertTrue(outcome is WorkCompletionVerifier.Outcome.NeedsNextStep)
        val needsStep = outcome as WorkCompletionVerifier.Outcome.NeedsNextStep
        assertEquals(WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE, needsStep.modelUsed)
        assertTrue(needsStep.nextStep.contains("Wi-Fi"))
    }

    @Test
    fun `does not fall over on 403 App Check error and classifies QuotaExceededException as transient`() = runBlocking {
        assertTrue(
            WorkCompletionVerifier.isTransientAiFailure(
                quotaExceededException("Quota exceeded"),
            ),
        )
        assertFalse(
            WorkCompletionVerifier.isTransientAiFailure(
                serverException("HTTP 403 App Check token rejected"),
            ),
        )

        val attempted = mutableListOf<String>()
        val obs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
        )
        val verifier = WorkCompletionVerifier(
            backend = object : WorkCompletionVerifier.VerifierBackend {
                override suspend fun generateVerificationJson(
                    modelName: String,
                    bitmap: Bitmap,
                    prompt: String,
                ): String {
                    attempted += modelName
                    throw serverException("HTTP 403 App Check attestation error")
                }
            },
        )

        val outcome = verifier.captureAndVerify("open Spotify", fakePhone(obs))

        assertEquals(listOf(WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN), attempted)
        assertTrue(outcome is WorkCompletionVerifier.Outcome.Failed)
    }

    @Test
    fun `skips photo verification on privacy-protected screens unless approved`() = runBlocking {
        var backendCalled = false
        val bankObs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
            appPackage = "com.example.banking",
        )
        val verifier = WorkCompletionVerifier(
            backend = object : WorkCompletionVerifier.VerifierBackend {
                override suspend fun generateVerificationJson(
                    modelName: String,
                    bitmap: Bitmap,
                    prompt: String,
                ): String {
                    backendCalled = true
                    return "{}"
                }
            },
        )

        val outcome = verifier.captureAndVerify("check balance", fakePhone(bankObs), allowSensitiveApproved = false)

        assertFalse(backendCalled)
        assertTrue(outcome is WorkCompletionVerifier.Outcome.Skipped)
    }

    @Test
    fun `GeminiLiveSessionRunner triggers post-work photo check on TurnComplete and caps continuation loop`() = runBlocking {
        val runnerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = TestLiveTransport()
        var currentObs = Observation(
            jpegBytes = testScreenBytes(),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Button", "Menu", "menu_btn", 900.0, 120.0, 120.0, 90.0, isClickable = true),
            ),
            appPackage = "com.android.chrome",
        )
        var tapStep = 0
        val dynamicPhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = currentObs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                tapStep++
                currentObs = if (tapStep == 1) {
                    currentObs.copy(
                        elements = listOf(
                            ScreenElement(1, "Button", "Downloads", "downloads_item", 600.0, 420.0, 320.0, 90.0, isClickable = true),
                        ),
                    )
                } else {
                    currentObs.copy(
                        elements = listOf(
                            ScreenElement(1, "Text", "Downloaded files", "downloads_header", 80.0, 220.0, 400.0, 80.0),
                        ),
                    )
                }
            }
        }
        val verifiedWorks = mutableListOf<String>()
        var verifyCalls = 0
        var idleCalls = 0

        val runner = GeminiLiveSessionRunner(
            client = transport,
            audioPlayer = LiveAudioPlayer(),
            phone = dynamicPhone,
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
                verifiedWorks += work
                verifyCalls++
                if (verifyCalls == 1) {
                    WorkCompletionVerifier.Outcome.NeedsNextStep(
                        modelUsed = WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
                        summary = "Chrome menu opened, Downloads not tapped yet.",
                        nextStep = "Tap Downloads.",
                        promptUsed = "what should I do next for $work",
                    )
                } else {
                    // Even if verifier still flags incomplete on turn 2, cap must prevent infinite loop.
                    WorkCompletionVerifier.Outcome.NeedsNextStep(
                        modelUsed = WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
                        summary = "Downloads opened.",
                        nextStep = "Optional check",
                        promptUsed = "what should I do next for $work",
                    )
                }
            },
        )
        runner.setTurnIdleCallback { idleCalls++ }

        try {
            runner.start(LiveSetupConfig(model = GEMINI_4_LIVE_MODEL, systemInstruction = "test"))
            delay(40)

            transport.emit(LiveServerEvent.InputTranscription("open Chrome and go to Downloads", finished = true))
            transport.emit(LiveServerEvent.ToolCall(listOf(LiveFunctionCall("t1", "tap", JSONObject().put("element", 1)))))
            withTimeout(5_000L) {
                while (transport.toolResponses.isEmpty()) delay(20)
            }
            delay(50)

            // Assistant believes turn 1 work is complete -> TurnComplete fires photo verification
            transport.emit(LiveServerEvent.OutputText("I have opened it."))
            transport.emit(LiveServerEvent.TurnComplete)

            withTimeout(5_000L) {
                while (transport.sentTexts.isEmpty()) delay(20)
            }

            assertEquals(1, verifyCalls)
            assertEquals("open Chrome and go to Downloads", verifiedWorks.first())
            assertTrue(
                "Expected POST-WORK PHOTO CHECK prompt with 'what should I do next for', got: ${transport.sentTexts}",
                transport.sentTexts.any {
                    it.startsWith("POST-WORK PHOTO CHECK") &&
                        it.contains("what should I do next for open Chrome and go to Downloads") &&
                        it.contains("Tap Downloads.")
                },
            )
            assertEquals("Idle callback should wait while continuation runs", 0, idleCalls)

            // Assistant completes remaining step on updated screen and ends Turn 2
            transport.emit(LiveServerEvent.ToolCall(listOf(LiveFunctionCall("t2", "tap", JSONObject().put("element", 1)))))
            withTimeout(5_000L) {
                while (transport.toolResponses.size < 2) delay(20)
            }
            delay(50)
            transport.emit(LiveServerEvent.OutputText("Now inside Downloads."))
            transport.emit(LiveServerEvent.TurnComplete)

            withTimeout(5_000L) {
                while (idleCalls == 0) delay(20)
            }
            assertEquals(2, verifyCalls)
            assertEquals(1, transport.sentTexts.count { it.startsWith("POST-WORK PHOTO CHECK") })
            assertEquals(1, idleCalls)
        } finally {
            runner.stop()
            runnerScope.cancel()
        }
    }

    private class TestLiveTransport : LiveTransport {
        private val _events = MutableSharedFlow<LiveServerEvent>(extraBufferCapacity = 32)
        override val events: Flow<LiveServerEvent> = _events
        override val isSetupComplete: Boolean = true
        val sentTexts = mutableListOf<String>()
        val toolResponses = mutableListOf<Pair<String, JSONObject>>()

        suspend fun emit(event: LiveServerEvent) {
            _events.emit(event)
        }

        override suspend fun connect(config: LiveSetupConfig) = Unit
        override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean = true
        override fun sendScreenImage(jpegBytes: ByteArray): Boolean = true
        override fun sendText(text: String): Boolean {
            sentTexts += text
            return true
        }
        override fun sendAudioStreamEnd(): Boolean = true
        override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean {
            toolResponses += name to payload
            return true
        }
        override fun close() = Unit
    }
}
