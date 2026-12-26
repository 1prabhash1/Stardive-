package com.example.core.live

import com.example.core.protocol.Action
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.OpenAppOutcome
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenHintBox
import com.example.speech.LiveAudioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HintAndTaskContinuationTest {

    @Test
    fun `hint tools report overlay_permission_required instead of faking circled true`() = runTest {
        val phone = FakePhone(currentObs = screenWith("Downloads", "Chrome"))
        var hintDrawnCount = 0

        val calls = listOf(
            LiveFunctionCall("h1", "highlight", JSONObject().put("elements", JSONArray().put(1))),
            LiveFunctionCall("h2", "open_app", JSONObject().put("app", "Chrome")),
            LiveFunctionCall("h3", "open_url", JSONObject().put("url", "https://chatgpt.com")),
            LiveFunctionCall("h4", "tap", JSONObject().put("element", 1)),
            LiveFunctionCall("h5", "type_text", JSONObject().put("text", "hello")),
            LiveFunctionCall("h6", "swipe", JSONObject().put("direction", "up")),
            LiveFunctionCall("h7", "back", JSONObject()),
            LiveFunctionCall("h8", "home", JSONObject()),
        )

        for (call in calls) {
            val res = LivePhoneTools.execute(
                call = call,
                phone = phone,
                requireConfirmation = false,
                lastObservation = phone.currentObs,
                interactionMode = InteractionMode.HINT,
                canDrawHints = { false },
                onStatus = {},
                onTapRecorded = {},
                onImageCaptured = {},
                onObservationUpdated = {},
                onConfirmRisk = { true },
                onHintBoxes = { hintDrawnCount++ },
                onHintSwipe = { _, _, _, _, _ -> hintDrawnCount++ },
            )
            assertEquals("Call ${call.name} should require overlay permission", "overlay_permission_required", res.getString("status"))
            assertFalse(res.getBoolean("circled"))
            assertTrue(res.getBoolean("overlayPermissionMissing"))
        }
        assertEquals(0, hintDrawnCount)
    }

    @Test
    fun `highlight auto-refreshes stale observation and falls back to matching note label`() = runTest {
        val staleObs = screenWith("Old Item")
        val freshObs = screenWith("Downloads", "Settings")
        val phone = FakePhone(currentObs = freshObs)
        val drawn = mutableListOf<ScreenHintBox>()

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall(
                id = "hl_note",
                name = "highlight",
                args = JSONObject()
                    .put("elements", JSONArray().put(99))
                    .put("action", "Click")
                    .put("note", "Settings"),
            ),
            phone = phone,
            requireConfirmation = false,
            lastObservation = staleObs,
            interactionMode = InteractionMode.HINT,
            canDrawHints = { true },
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            onHintBoxes = { drawn += it },
        )

        assertEquals("hint_shown", res.getString("status"))
        assertTrue(res.getBoolean("circled"))
        assertEquals(1, drawn.size)
        assertTrue(drawn.first().label.contains("Settings"))
    }

    @Test
    fun `isCompoundTask distinguishes single app opens from multi-step tasks`() {
        assertTrue(LivePhoneTools.isCompoundTask("open YouTube and search funny cats"))
        assertTrue(LivePhoneTools.isCompoundTask("open YouTube play music"))
        assertTrue(LivePhoneTools.isCompoundTask("open WhatsApp message Ravi hi"))
        assertTrue(LivePhoneTools.isCompoundTask("open Chrome and go to Downloads"))
        assertTrue(LivePhoneTools.isCompoundTask("open Settings turn on Bluetooth"))

        assertFalse(LivePhoneTools.isCompoundTask("open Chrome"))
        assertFalse(LivePhoneTools.isCompoundTask("open YouTube"))
        assertFalse(LivePhoneTools.isCompoundTask("open Settings"))
        assertFalse(LivePhoneTools.isCompoundTask("open Google Play"))
        assertFalse(LivePhoneTools.isCompoundTask("open Google Maps"))
        assertFalse(LivePhoneTools.isCompoundTask("open a ai website"))
    }

    @Test
    fun `open_app includes activeGoal and remainingTaskReminder for compound tasks`() = runTest {
        val phone = FakePhone(currentObs = screenWith("Chrome"), packageAfterOpen = "com.whatsapp")
        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("o1", "open_app", JSONObject().put("app", "WhatsApp")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = screenWith("WhatsApp"),
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            rawUserUtterance = "open WhatsApp and message Ravi hi",
        )

        assertEquals("opened", res.getString("status"))
        assertEquals("open WhatsApp and message Ravi hi", res.getString("activeGoal"))
        assertTrue(res.getString("remainingTaskReminder").contains("ONLY step 1"))
    }

    @Test
    fun `shouldNudgeCompoundIncomplete triggers until follow-up tool runs`() {
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeCompoundIncomplete(
                userCommand = "open WhatsApp and message Ravi hi",
                executedTools = listOf("open_app"),
                assistantReply = "I've opened WhatsApp.",
            )
        )
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeCompoundIncomplete(
                userCommand = "open Chrome and go to Downloads",
                executedTools = listOf("open_app", "read_screen"),
                assistantReply = "Chrome is open now.",
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeCompoundIncomplete(
                userCommand = "open Chrome and go to Downloads",
                executedTools = listOf("open_app", "read_screen", "tap"),
                assistantReply = "Opened Downloads.",
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeCompoundIncomplete(
                userCommand = "open Chrome",
                executedTools = listOf("open_app"),
                assistantReply = "Opened Chrome.",
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeCompoundIncomplete(
                userCommand = "apply jee mains form for me",
                executedTools = listOf("open_url"),
                assistantReply = "Sure, since I can't fill out sensitive details, I'll open the official link for you.",
            )
        )
    }

    @Test
    fun `runner preserves firebase input transcription across tool turn and nudges remaining steps`() = runBlocking {
        val runnerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = FakeTransport()
        val phone = FakePhone(currentObs = screenWith("YouTube"), packageAfterOpen = "com.google.android.youtube")
        val runner = GeminiLiveSessionRunner(
            client = transport,
            audioPlayer = LiveAudioPlayer(),
            phone = phone,
            scope = runnerScope,
            requireConfirmation = false,
            onStatus = {},
            onInputTranscript = { _, _ -> },
            onOutputTranscript = { _, _ -> },
            onTapRecorded = {},
            onConfirmRisk = { true },
            onFatalError = {},
            interactionModeProvider = { InteractionMode.ACT },
            canDrawHints = { true },
        )

        try {
            runner.start(LiveSetupConfig(model = GEMINI_4_LIVE_MODEL, systemInstruction = "test"))
            // Yield briefly so event collector attaches before emitting.
            delay(40)
            // Firebase Live emits InputTranscription with finished = false while Turn 1 tools run.
            transport.emit(LiveServerEvent.InputTranscription("open YouTube and search cats", finished = false))
            transport.emit(
                LiveServerEvent.ToolCall(
                    listOf(LiveFunctionCall("c1", "open_app", JSONObject().put("app", "YouTube")))
                )
            )
            withTimeout(5_000L) {
                while (transport.toolResponses.isEmpty()) delay(20)
            }
            // Wait for finally block to remove activeToolJobs entry.
            delay(60)
            transport.emit(LiveServerEvent.OutputText("I opened YouTube."))
            transport.emit(LiveServerEvent.TurnComplete)
            withTimeout(5_000L) {
                while (transport.sentTexts.isEmpty()) delay(20)
            }

            assertTrue(
                "Expected runner to auto-nudge remaining steps, got: ${transport.sentTexts}",
                transport.sentTexts.any { it.startsWith("CONTINUE REMAINING STEPS:") && it.contains("search cats") },
            )
        } finally {
            runner.stop()
            runnerScope.cancel()
        }
    }

    private fun screenWith(vararg labels: String): Observation = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = labels.mapIndexed { idx, lbl ->
            ScreenElement(
                index = idx + 1,
                kind = "Button",
                label = lbl,
                identifier = lbl.lowercase().replace(" ", "_"),
                x = 100.0,
                y = 200.0 + idx * 140.0,
                width = 240.0,
                height = 100.0,
                isClickable = true,
            )
        },
        appPackage = "com.android.launcher",
    )

    private class FakePhone(
        var currentObs: Observation,
        private val packageAfterOpen: String = "com.android.chrome",
    ) : PhoneControl {
        override suspend fun observe(includeImage: Boolean): Observation = currentObs

        override suspend fun perform(action: Action, decidedFrom: Observation) = Unit

        override suspend fun openAppWithFallback(
            appName: String,
            decidedFrom: Observation,
            query: String,
            forceWeb: Boolean,
        ): OpenAppOutcome {
            currentObs = currentObs.copy(appPackage = packageAfterOpen)
            return OpenAppOutcome(openedName = appName, usedWebFallback = false)
        }
    }

    private class FakeTransport : LiveTransport {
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
