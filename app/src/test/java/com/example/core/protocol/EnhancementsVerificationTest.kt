package com.example.core.protocol

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.core.live.GeminiLiveSessionRunner
import com.example.core.live.LiveFunctionCall
import com.example.core.live.LivePhoneTools
import com.example.core.live.LiveServerEvent
import com.example.core.live.LiveSetupConfig
import com.example.core.live.LiveTransport
import com.example.core.safety.VoiceConfirmationParser
import com.example.core.tasks.ScheduledTaskRepository
import com.example.core.tasks.TaskExecutionCoordinator
import com.example.core.tasks.TriggerNode
import com.example.service.tasks.AlarmPlanner
import com.example.service.tasks.TaskAlarmReceiver
import com.example.speech.LiveAudioPlayer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnhancementsVerificationTest {

    private lateinit var context: Context
    private lateinit var repo: ScheduledTaskRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repo = ScheduledTaskRepository.forContext(context)
        runBlocking {
            repo.getAllTasks().forEach { repo.deleteTask(it.id) }
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            repo.getAllTasks().forEach { repo.deleteTask(it.id) }
        }
        TaskExecutionCoordinator.snapshotSourceFactory = { ctx ->
            com.example.core.tasks.AndroidSnapshotSource(ctx)
        }
        TaskExecutionCoordinator.liveListeningAiExecutor = null
        TaskExecutionCoordinator.riskConfirmHandler = null
    }

    @Test
    fun `scheduled tasks use setAlarmClock for alarm-grade wake and do not self-trigger getSystemNextAlarmMs`() = runBlocking {
        val futureAt = System.currentTimeMillis() + 600_000L
        val task = repo.createTask(
            summary = "Open Chrome & Downloads",
            fullInstruction = "Open Chrome and go to Downloads",
            trigger = TriggerNode.ExactTime(futureAt),
            nowMs = System.currentTimeMillis(),
        )

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        shadowAm.scheduledAlarms.clear()
        // On Android 14+ (SDK 36), SCHEDULE_EXACT_ALARM must be granted for canScheduleExactAlarms() to return true.
        shadowOf(context.applicationContext as android.app.Application)
            .grantPermissions(android.Manifest.permission.SCHEDULE_EXACT_ALARM)
        runCatching {
            org.robolectric.shadows.ShadowAlarmManager::class.java
                .getMethod("setCanScheduleExactAlarms", Boolean::class.javaPrimitiveType)
                .invoke(null, true)
        }

        AlarmPlanner.scheduleTaskAlarm(context, task, futureAt, isRetry = false, useAlarmClock = true)
        val alarmClock = am.nextAlarmClock
        assertNotNull("Expected AlarmManager.setAlarmClock entry for alarm-grade reliability", alarmClock)
        assertTrue(shadowAm.scheduledAlarms.isNotEmpty())
        // Own showIntent must be ignored by getSystemNextAlarmMs to avoid recursive feedback.
        assertNull(AlarmPlanner.getSystemNextAlarmMs(context))

        val ran = AtomicBoolean(false)
        TaskExecutionCoordinator.snapshotSourceFactory = {
            object : com.example.core.tasks.SnapshotSource {
                override fun capture(
                    overrideBatteryPct: Int?,
                    overrideCharging: Boolean?,
                    overrideCallState: com.example.core.tasks.CallAudioState?,
                ) = com.example.core.tasks.DeviceTriggerSnapshot(
                    nowMs = futureAt + 1_000L,
                    batteryPercent = overrideBatteryPct ?: 80,
                    isCharging = overrideCharging ?: false,
                    callState = overrideCallState ?: com.example.core.tasks.CallAudioState.IDLE,
                    nextAlarmTriggerMs = null,
                    isOnline = true,
                    isLocked = false,
                    inActiveCall = false,
                    batterySaverOn = false,
                )
            }
        }
        TaskExecutionCoordinator.liveListeningAiExecutor = { _, _ ->
            ran.set(true)
            com.example.core.tasks.StepExecutionResult(true, "Done")
        }
        TaskAlarmReceiver().onReceive(
            context,
            Intent(TaskAlarmReceiver.ACTION_TASK_ALARM).putExtra(TaskAlarmReceiver.EXTRA_TASK_ID, task.id),
        )
        for (i in 0..40) {
            if (ran.get()) break
            delay(25L)
        }
        assertTrue("Expected TaskAlarmReceiver to trigger scheduled task automatically", ran.get())
    }

    @Test
    fun `double-click guard blocks accidental repeat tap on unchanged screen but permits stepper or allow_multiple unless stuck`() = runBlocking {
        val tapCount = AtomicInteger(0)
        val stuckObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Button", "Submit", "btn_submit", 400.0, 1000.0, 200.0, 90.0, isClickable = true, packageName = "com.demo.app"),
                ScreenElement(2, "Button", "+", "btn_plus", 800.0, 1000.0, 120.0, 90.0, isClickable = true, packageName = "com.demo.app"),
            ),
            appPackage = "com.demo.app",
        )
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = stuckObs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                if (action is Action.Tap || action is Action.TapPoint) tapCount.incrementAndGet()
            }
        }
        val guard = ScreenProgressGuard()

        // 1. First tap on Submit runs cleanly.
        val first = LivePhoneTools.execute(
            call = LiveFunctionCall("1", "tap", JSONObject().put("element", 1)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = stuckObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = guard,
        )
        assertEquals("tapped", first.getString("status"))
        assertEquals(1, tapCount.get())

        // 2. Accidental second tap on Submit on unchanged screen is prevented!
        val second = LivePhoneTools.execute(
            call = LiveFunctionCall("2", "tap", JSONObject().put("element", 1)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = stuckObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = guard,
        )
        assertEquals("double_click_prevented", second.getString("status"))
        assertTrue(second.getBoolean("doubleClickBlocked"))
        assertEquals(1, tapCount.get())

        // 3. Explicit allow_multiple=true works on a non-stuck screen (even before diagnosis is locked).
        val cleanGuard = ScreenProgressGuard()
        LivePhoneTools.execute(
            call = LiveFunctionCall("3a", "tap", JSONObject().put("element", 1)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = stuckObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = cleanGuard,
        )
        val explicitMulti = LivePhoneTools.execute(
            call = LiveFunctionCall("3b", "tap", JSONObject().put("element", 1).put("allow_multiple", true)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = stuckObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = cleanGuard,
        )
        assertEquals("tapped", explicitMulti.getString("status"))
        assertEquals(3, tapCount.get())

        // 4. Legitimate multi-click control ("+") allows repeated clicks automatically while NOT stuck.
        val stepperGuard = ScreenProgressGuard()
        val plus1 = LivePhoneTools.execute(
            call = LiveFunctionCall("4", "tap", JSONObject().put("element", 2)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = stuckObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = stepperGuard,
        )
        val plus2 = LivePhoneTools.execute(
            call = LiveFunctionCall("5", "tap", JSONObject().put("element", 2)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = stuckObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = stepperGuard,
        )
        assertEquals("tapped", plus1.getString("status"))
        assertEquals("tapped", plus2.getString("status"))
        assertEquals(5, tapCount.get())

        // 5. Once guard marks screen STUCK, even allow_multiple or "+" is blocked!
        val stuckErrorObs = stuckObs.copy(
            elements = stuckObs.elements + ScreenElement(3, "Text", "Something went wrong", "err", 100.0, 200.0, 300.0, 60.0, isClickable = false),
        )
        guard.recordStep("read_screen", "com.demo.app", stuckErrorObs, "sig_err", actionSucceeded = false)
        guard.recordTapExecuted("+", 860.0, 1045.0, "sig_stuck")
        val blockedWhenStuck = guard.checkDoubleClick(
            targetKey = "+",
            targetElement = stuckObs.elements[1],
            x = 860.0,
            y = 1045.0,
            currentSignature = "sig_stuck",
            allowMultiple = true,
        )
        assertNotNull("Expected duplicate tap to be blocked when stuck", blockedWhenStuck)
    }

    @Test
    fun `ask_other_ai picks installed AI app or web fallback and submits prompt`() = runBlocking {
        assertEquals("Claude" to false, ExternalAiBridge.resolveTargetAgent("auto", listOf("Claude", "ChatGPT")))
        assertEquals("ChatGPT Web" to true, ExternalAiBridge.resolveTargetAgent("auto", emptyList()))
        assertEquals("Gemini Web" to true, ExternalAiBridge.resolveTargetAgent("Gemini", listOf("ChatGPT")))

        var opened = ""
        var typed = ""
        var tappedSend = false
        val claudeObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "EditText", "Ask Claude", "prompt_input", 100.0, 2000.0, 700.0, 120.0, isClickable = true, isEditable = true, isFocused = true, packageName = "com.anthropic.claude"),
                ScreenElement(2, "Button", "Send", "send_button", 900.0, 2000.0, 120.0, 120.0, isClickable = true, packageName = "com.anthropic.claude"),
                ScreenElement(3, "Text", "Claude answers: Kotlin coroutines suspend safely.", "answer_1", 100.0, 600.0, 800.0, 200.0, isClickable = false, packageName = "com.anthropic.claude"),
            ),
            appPackage = "com.anthropic.claude",
        )
        val homeObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Icon", "Claude", "icon_claude", 200.0, 400.0, 140.0, 140.0, isClickable = true),
            ),
            appPackage = "com.android.launcher",
        )
        val phone = object : PhoneControl {
            override fun installedAiAgents(): List<String> = listOf("Claude", "ChatGPT")
            override suspend fun openAppWithFallback(name: String, decidedFrom: Observation, query: String, forceWeb: Boolean): OpenAppOutcome {
                opened = name
                return OpenAppOutcome(openedName = name, usedWebFallback = forceWeb)
            }
            override suspend fun observe(includeImage: Boolean): Observation = if (opened.isNotEmpty()) claudeObs else homeObs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                when (action) {
                    is Action.Type -> typed = action.text
                    is Action.Tap -> if (action.element == 2) tappedSend = true
                    else -> Unit
                }
            }
            override suspend fun submitActiveInput(expectedText: String): Boolean = false
        }

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("ai1", "ask_other_ai", JSONObject().put("question", "How do Kotlin coroutines suspend?").put("preferred_agent", "auto")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = homeObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("asked_external_ai", res.getString("status"))
        assertEquals("Claude", res.getString("agentUsed"))
        assertEquals("How do Kotlin coroutines suspend?", typed)
        assertTrue(tappedSend)

        // Verify Hint mode circles Claude icon instead of launching.
        val hints = mutableListOf<ScreenHintBox>()
        val hintRes = LivePhoneTools.execute(
            call = LiveFunctionCall("ai2", "ask_other_ai", JSONObject().put("question", "Explain DNS")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = homeObs,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            onHintBoxes = { hints += it },
        )
        assertEquals("hint_shown", hintRes.getString("status"))
        assertTrue(hints.single().label.contains("Claude"))
    }

    @Test
    fun `voice confirmation parser accepts ok and accepted and unblocks GeminiLiveSessionRunner`() = runBlocking {
        assertEquals(VoiceConfirmationParser.Decision.ACCEPT, VoiceConfirmationParser.parse("ok"))
        assertEquals(VoiceConfirmationParser.Decision.ACCEPT, VoiceConfirmationParser.parse("Accepted"))
        assertEquals(VoiceConfirmationParser.Decision.ACCEPT, VoiceConfirmationParser.parse("okay", isPartial = true))
        assertEquals(VoiceConfirmationParser.Decision.DECLINE, VoiceConfirmationParser.parse("cancel", isPartial = true))
        assertNull(VoiceConfirmationParser.parse("no", isPartial = true))
        assertEquals(VoiceConfirmationParser.Decision.DECLINE, VoiceConfirmationParser.parse("no", isPartial = false))

        val eventsFlow = MutableSharedFlow<LiveServerEvent>(extraBufferCapacity = 16)
        val toolResponses = mutableListOf<JSONObject>()
        val transport = object : LiveTransport {
            override val events: SharedFlow<LiveServerEvent> = eventsFlow
            override val isSetupComplete: Boolean = true
            override suspend fun connect(config: LiveSetupConfig) = Unit
            override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean = true
            override fun sendAudioStreamEnd(): Boolean = true
            override fun sendScreenImage(jpegBytes: ByteArray): Boolean = true
            override fun sendText(text: String): Boolean = true
            override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean {
                toolResponses += payload
                return true
            }
            override fun close() = Unit
        }
        val whatsappObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Button", "Send", "send_btn", 900.0, 2000.0, 120.0, 100.0, isClickable = true, packageName = "com.whatsapp"),
            ),
            appPackage = "com.whatsapp",
        )
        var pendingConfirm: CompletableDeferred<Boolean>? = null
        var tapped = false

        val runner = GeminiLiveSessionRunner(
            client = transport,
            audioPlayer = LiveAudioPlayer(),
            phone = object : PhoneControl {
                override suspend fun observe(includeImage: Boolean): Observation = whatsappObs
                override suspend fun perform(action: Action, decidedFrom: Observation) {
                    if (action is Action.Tap) tapped = true
                }
            },
            scope = this,
            requireConfirmation = true,
            onStatus = {},
            onInputTranscript = { _, _ -> },
            onOutputTranscript = { _, _ -> },
            onTapRecorded = {},
            onConfirmRisk = {
                val d = CompletableDeferred<Boolean>()
                pendingConfirm = d
                d.await()
            },
            onFatalError = {},
            isAwaitingConfirmation = { pendingConfirm?.let { !it.isCompleted } == true },
            onVoiceConfirmation = { approved -> pendingConfirm?.complete(approved) },
        )

        runner.start(LiveSetupConfig(systemInstruction = "test"))
        delay(40L)

        // Risky Send tap starts and suspends waiting for human verification.
        eventsFlow.emit(LiveServerEvent.ToolCall(listOf(LiveFunctionCall("t1", "tap", JSONObject().put("element", 1)))))
        var wait = 0
        while (pendingConfirm == null && wait < 30) {
            delay(20L)
            wait++
        }
        assertNotNull("Expected tap on Send to request confirmation", pendingConfirm)
        assertFalse(tapped)

        // User speaks "accepted" (even as partial streaming transcript) -> immediately approves!
        eventsFlow.emit(LiveServerEvent.InputTranscription("accepted", finished = false))
        delay(900L)
        assertTrue("Expected spoken 'accepted' to approve and execute tap", tapped)
        assertEquals("tapped", toolResponses.last().getString("status"))
        runner.stop()
    }
}
