package com.example.core.live

import com.example.core.protocol.Action
import com.example.core.protocol.AppWebFallback
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.OpenAppOutcome
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenProgressGuard
import com.example.speech.LiveAudioPlayer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenProgressGuardTest {

    private val youtubeErrorScreen = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 1,
                kind = "StaticText",
                label = "Something went wrong",
                identifier = "error_message",
                x = 120.0,
                y = 800.0,
                width = 840.0,
                height = 100.0,
                packageName = "com.google.android.youtube",
            ),
            ScreenElement(
                index = 2,
                kind = "Button",
                label = "Retry",
                identifier = "retry_button",
                x = 400.0,
                y = 950.0,
                width = 280.0,
                height = 100.0,
                isClickable = true,
                packageName = "com.google.android.youtube",
            ),
        ),
        appPackage = "com.google.android.youtube",
    )

    private val youtubePlayingScreen = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 1,
                kind = "Button",
                label = "Pause video",
                identifier = "player_control_play_pause_replay_button",
                x = 460.0,
                y = 380.0,
                width = 160.0,
                height = 160.0,
                isClickable = true,
                packageName = "com.google.android.youtube",
            ),
        ),
        appPackage = "com.google.android.youtube",
    )

    private val youtubeFeedScreen = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 1,
                kind = "Button",
                label = "Play lofi beats",
                identifier = "video_title",
                x = 80.0,
                y = 400.0,
                width = 920.0,
                height = 140.0,
                isClickable = true,
                packageName = "com.google.android.youtube",
            ),
        ),
        appPackage = "com.google.android.youtube",
    )

    @Test
    fun `YouTube Web query fallback builds search results URL`() {
        val target = AppWebFallback.fallbackFor("YouTube Web", query = "lofi beats")
        assertNotNull(target)
        assertEquals("https://m.youtube.com/results?search_query=lofi+beats", target!!.url)
        assertEquals("YouTube Web", target.displayName)
    }

    @Test
    fun `open_app YouTube error screen marks verified=false and suggests YouTube Web alternative`() = runTest {
        val guard = ScreenProgressGuard()
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = youtubeErrorScreen
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            override suspend fun openAppWithFallback(
                appName: String,
                decidedFrom: Observation,
                query: String,
                forceWeb: Boolean,
            ): OpenAppOutcome = OpenAppOutcome(openedName = "YouTube", usedWebFallback = false)
        }

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("yt1", "open_app", JSONObject().put("app", "YouTube")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = youtubeFeedScreen,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = guard,
        )

        val verification = res.getJSONObject("verification")
        assertFalse("Error screen must never report verified=true", verification.getBoolean("verified"))
        assertTrue(verification.getBoolean("errorDetected"))
        assertTrue(res.getBoolean("stuckDetected"))
        assertEquals("error_screen", res.getString("stuckKind"))
        val alts = res.getJSONArray("suggestedAlternatives").toString()
        assertTrue("Expected YouTube Web alternative in: $alts", alts.contains("YouTube Web"))
        assertNotNull(guard.consumeAutoNudgeIfNeeded())
        // Auto-nudge must fire only once per unresolved failure to prevent spam.
        assertEquals(null, guard.consumeAutoNudgeIfNeeded())
    }

    @Test
    fun `media playback check distinguishes feed screen from active player`() {
        assertFalse(ScreenProgressGuard.hasMediaPlaybackSignals(youtubeFeedScreen))
        assertTrue(ScreenProgressGuard.hasMediaPlaybackSignals(youtubePlayingScreen))
    }

    @Test
    fun `repeated tap with no progress triggers stuck loop diagnosis`() = runTest {
        val guard = ScreenProgressGuard()
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = youtubeFeedScreen
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }

        // Attempt 1: unchanged
        LivePhoneTools.execute(
            call = LiveFunctionCall("t1", "tap", JSONObject().put("element", 1)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = youtubeFeedScreen,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = guard,
        )

        // Attempt 2: same button, same unchanged screen -> stuckDetected!
        val res2 = LivePhoneTools.execute(
            call = LiveFunctionCall("t2", "tap", JSONObject().put("element", 1)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = youtubeFeedScreen,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = guard,
        )

        assertTrue(res2.getBoolean("stuckDetected"))
        assertEquals("repeated_no_progress", res2.getString("stuckKind"))
        assertFalse(res2.getJSONObject("verification").getBoolean("verified"))
    }

    @Test
    fun `GeminiLiveSessionRunner sends one SYSTEM CHECK alternative command on unresolved TurnComplete`() = kotlinx.coroutines.runBlocking<Unit> {
        val runnerScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        )
        val eventsFlow = MutableSharedFlow<LiveServerEvent>(extraBufferCapacity = 16)
        val sentTexts = mutableListOf<String>()
        val toolResponded = kotlinx.coroutines.CompletableDeferred<JSONObject>()
        val fakeTransport = object : LiveTransport {
            override val events: SharedFlow<LiveServerEvent> = eventsFlow
            override val isSetupComplete: Boolean = true
            override suspend fun connect(config: LiveSetupConfig) = Unit
            override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean = true
            override fun sendAudioStreamEnd(): Boolean = true
            override fun sendScreenImage(jpegBytes: ByteArray): Boolean = true
            override fun sendText(text: String): Boolean {
                sentTexts += text
                return true
            }
            override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean {
                toolResponded.complete(payload)
                return true
            }
            override fun close() = Unit
        }
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = youtubeErrorScreen
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }

        val runner = GeminiLiveSessionRunner(
            client = fakeTransport,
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
        )
        runner.start(LiveSetupConfig(systemInstruction = "test"))

        // Wait until the background IO collector has subscribed to eventsFlow.
        val subscribed = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            while (eventsFlow.subscriptionCount.value == 0) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    kotlinx.coroutines.delay(10L)
                }
            }
            true
        }
        assertTrue("Expected runner to subscribe to events", subscribed == true)

        eventsFlow.emit(
            LiveServerEvent.ToolCall(
                listOf(LiveFunctionCall("r1", "read_screen", JSONObject().put("include_image", false)))
            )
        )
        val toolJson = kotlinx.coroutines.withTimeout(3_000L) { toolResponded.await() }
        assertTrue(toolJson.getBoolean("stuckDetected"))

        eventsFlow.emit(LiveServerEvent.TurnComplete)
        val nudged = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            while (sentTexts.isEmpty()) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    kotlinx.coroutines.delay(10L)
                }
            }
            true
        }
        assertTrue("Expected SYSTEM CHECK auto-nudge to be sent", nudged == true)

        eventsFlow.emit(LiveServerEvent.TurnComplete)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.delay(120L)
        }

        assertEquals(1, sentTexts.size)
        assertTrue(sentTexts.single().contains("SYSTEM CHECK"))
        assertTrue(sentTexts.single().contains("YouTube Web"))

        runner.stop()
        runnerScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun `yt abbreviation resolves to YouTube aliases and matches YouTube icon on screen`() {
        assertEquals("YouTube", AppWebFallback.canonicalAppName("yt"))
        assertTrue("youtube" in AppWebFallback.aliasesFor("yt"))
        assertTrue("yt" in AppWebFallback.aliasesFor("YouTube"))

        val obsWithYouTube = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "Button",
                    label = "YouTube",
                    identifier = "com.android.launcher:id/icon_yt",
                    x = 200.0,
                    y = 1400.0,
                    width = 180.0,
                    height = 180.0,
                    isClickable = true,
                    packageName = "com.android.launcher",
                )
            ),
            appPackage = "com.android.launcher",
        )
        val matched = LivePhoneTools.findMatchingAppIcon(obsWithYouTube, "yt")
        assertNotNull(matched)
        assertEquals("YouTube", matched!!.label)
    }

    @Test
    fun `shouldNudgeActionStall targets action stalls and ignores pure questions`() {
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeActionStall(
                "play a video on yt",
                "Which video would you like to watch?",
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeActionStall(
                "what is the capital of France",
                "Would you like to know more about Paris?",
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeActionStall(
                "play a video on yt",
                "Playing a video on YouTube now.",
            )
        )
    }

    @Test
    fun `GeminiLiveSessionRunner sends ACTION REQUIRED once when model asks back with zero tools`() = kotlinx.coroutines.runBlocking<Unit> {
        val runnerScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        )
        val eventsFlow = MutableSharedFlow<LiveServerEvent>(extraBufferCapacity = 16)
        val sentTexts = mutableListOf<String>()
        val fakeTransport = object : LiveTransport {
            override val events: SharedFlow<LiveServerEvent> = eventsFlow
            override val isSetupComplete: Boolean = true
            override suspend fun connect(config: LiveSetupConfig) = Unit
            override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean = true
            override fun sendAudioStreamEnd(): Boolean = true
            override fun sendScreenImage(jpegBytes: ByteArray): Boolean = true
            override fun sendText(text: String): Boolean {
                sentTexts += text
                return true
            }
            override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean = true
            override fun close() = Unit
        }
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = youtubeFeedScreen
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }

        val runner = GeminiLiveSessionRunner(
            client = fakeTransport,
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
        )
        runner.start(LiveSetupConfig(systemInstruction = "test"))

        val subscribed = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            while (eventsFlow.subscriptionCount.value == 0) {
                kotlinx.coroutines.delay(10L)
            }
            true
        }
        assertTrue(subscribed == true)

        runner.sendText("play a video on yt")
        val initialSent = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            while (sentTexts.isEmpty()) {
                kotlinx.coroutines.delay(10L)
            }
            true
        }
        assertTrue("Expected initial command text with screen context", initialSent == true)
        eventsFlow.emit(LiveServerEvent.OutputTranscription("Which video would you like to watch?", finished = false))
        eventsFlow.emit(LiveServerEvent.TurnComplete)

        val nudged = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            while (sentTexts.size < 2) {
                kotlinx.coroutines.delay(10L)
            }
            true
        }
        assertTrue("Expected ACTION REQUIRED nudge after user text", nudged == true)
        assertTrue(sentTexts[1].startsWith("ACTION REQUIRED:"))
        assertTrue(sentTexts[1].contains("YouTube"))

        // Second TurnComplete without a new user command must not loop nudges.
        eventsFlow.emit(LiveServerEvent.OutputTranscription("Which specific video?", finished = true))
        eventsFlow.emit(LiveServerEvent.TurnComplete)
        kotlinx.coroutines.delay(120L)
        assertEquals(2, sentTexts.size)

        runner.stop()
        runnerScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun `GeminiLiveSessionRunner sends ACTION REQUIRED on unfinished voice InputTranscription flushed at TurnComplete`() = kotlinx.coroutines.runBlocking<Unit> {
        val runnerScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        )
        val eventsFlow = MutableSharedFlow<LiveServerEvent>(extraBufferCapacity = 16)
        val sentTexts = mutableListOf<String>()
        val fakeTransport = object : LiveTransport {
            override val events: SharedFlow<LiveServerEvent> = eventsFlow
            override val isSetupComplete: Boolean = true
            override suspend fun connect(config: LiveSetupConfig) = Unit
            override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean = true
            override fun sendAudioStreamEnd(): Boolean = true
            override fun sendScreenImage(jpegBytes: ByteArray): Boolean = true
            override fun sendText(text: String): Boolean {
                sentTexts += text
                return true
            }
            override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean = true
            override fun close() = Unit
        }
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = youtubeFeedScreen
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }

        val runner = GeminiLiveSessionRunner(
            client = fakeTransport,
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
        )
        runner.start(LiveSetupConfig(systemInstruction = "test"))

        val subscribed = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            while (eventsFlow.subscriptionCount.value == 0) {
                kotlinx.coroutines.delay(10L)
            }
            true
        }
        assertTrue(subscribed == true)

        eventsFlow.emit(LiveServerEvent.InputTranscription("play a video on yt", finished = false))
        eventsFlow.emit(LiveServerEvent.OutputTranscription("Which video would you like to watch?", finished = false))
        eventsFlow.emit(LiveServerEvent.TurnComplete)

        val nudged = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            while (sentTexts.isEmpty()) {
                kotlinx.coroutines.delay(10L)
            }
            true
        }
        assertTrue("Expected ACTION REQUIRED nudge on voice TurnComplete flush", nudged == true)
        assertTrue(sentTexts.single().startsWith("ACTION REQUIRED:"))
        assertTrue(sentTexts.single().contains("YouTube"))

        runner.stop()
        runnerScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun `shouldNudgeInstructionalDeflection catches Colab verbal instructions even after open_url or read_screen`() {
        val colabReply =
            "To continue in Colab, tap \"New notebook,\" then go to the Runtime menu at the top to change your runtime type and select a T4 or L4 GPU for faster training."
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeInstructionalDeflection(
                assistantReply = colabReply,
                executedTools = listOf("open_url", "read_screen"),
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeInstructionalDeflection(
                assistantReply = colabReply,
                executedTools = listOf("open_url", "read_screen", "tap"),
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeInstructionalDeflection(
                assistantReply = "I don't see a New notebook button on the screen right now.",
                executedTools = listOf("read_screen"),
            )
        )
    }
}

