package com.example.core

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.core.diagnostics.SelfCheckEngine
import com.example.core.execution.MultiStepTaskPlanner
import com.example.core.execution.VoiceAnnouncementController
import com.example.core.execution.VoiceAnnouncementController.AnnouncementKind
import com.example.core.live.LivePhoneTools
import com.example.core.protocol.Action
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.AgentStatus
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenObservationPipeline
import com.example.core.protocol.ScreenProgressGuard
import com.example.core.system.SystemControlModeStore
import com.example.core.system.SystemExecutionMethod
import com.example.core.tasks.AssistantToolHandlers
import com.example.service.StardiveSessionService
import com.example.ui.SessionUiState
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SixIssuesVerificationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SystemControlModeStore.setInMemoryForTest(true)
        StardiveSessionService.stop(context)
    }

    // --- ISSUE 1: System Control ON (direct) vs OFF (manual UI automation) ---

    @Test
    fun issue1_systemControlOff_returnsManualUiPlanWithoutDirectApi() {
        SystemControlModeStore.setDirectEnabled(context, false)
        assertEquals(SystemExecutionMethod.MANUAL_UI, SystemControlModeStore.activeMethod(context))

        val res = AssistantToolHandlers.handleToggleSystemSetting(
            context = context,
            args = JSONObject().put("setting", "torch").put("action", "on"),
        )
        assertEquals("manual_ui_required", res.getString("status"))
        assertEquals("manual_ui", res.getString("executionMethod"))
        val steps = res.getJSONArray("steps")
        assertTrue("Expected Quick Settings manual steps", steps.length() >= 4)

        val promptOff = LivePhoneTools.systemInstruction(directSystemControlEnabled = false)
        assertTrue(promptOff.contains("OFF — MANUAL UI AUTOMATION"))
    }

    @Test
    fun issue1_systemControlOn_usesDirectExecutionMethod() {
        SystemControlModeStore.setDirectEnabled(context, true)
        assertEquals(SystemExecutionMethod.DIRECT_API, SystemControlModeStore.activeMethod(context))

        val statusOnly = AssistantToolHandlers.handleToggleSystemSetting(
            context = context,
            args = JSONObject().put("setting", "status"),
        )
        assertEquals("ok", statusOnly.getString("status"))

        val promptOn = LivePhoneTools.systemInstruction(directSystemControlEnabled = true)
        assertTrue(promptOn.contains("ON — DIRECT EXECUTION"))
    }

    // --- ISSUE 2: Loop Prevention vs Multi-Step Legitimate Clicks ---

    @Test
    fun issue2_legitimateMultiStepClicksOnDifferentTargets_notFlaggedAsLoop() {
        val guard = ScreenProgressGuard()
        val obs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "TextField", "First name", "first_name", 0.0, 100.0, 500.0, 80.0, isEditable = true),
                ScreenElement(2, "TextField", "Last name", "last_name", 0.0, 220.0, 500.0, 80.0, isEditable = true),
                ScreenElement(3, "TextField", "Email", "email", 0.0, 340.0, 500.0, 80.0, isEditable = true),
                ScreenElement(4, "Button", "Continue", "continue_btn", 0.0, 500.0, 500.0, 80.0, isClickable = true),
            ),
            appPackage = "com.example.form",
        )
        val sig = "form_screen_v1"
        assertNull(guard.recordStep("tap", "First name", obs, sig, actionSucceeded = true))
        assertNull(guard.recordStep("tap", "Last name", obs, sig, actionSucceeded = true))
        assertNull(guard.recordStep("tap", "Email", obs, sig, actionSucceeded = true))
        assertNull(guard.recordStep("tap", "Continue", obs, sig, actionSucceeded = true))
        assertTrue(guard.progressStepCount >= 4)
    }

    @Test
    fun issue2_stuckSameTargetAndUnexpectedScreen_detected() {
        val guard = ScreenProgressGuard()
        val obs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
            appPackage = "com.example.app",
        )
        val sig = "same_sig"
        assertNull(guard.recordStep("tap", "BrokenBtn", obs, sig, actionSucceeded = false))
        val stuckDiag = guard.recordStep("tap", "BrokenBtn", obs, sig, actionSucceeded = false)
        assertNotNull(stuckDiag)
        assertEquals(ScreenProgressGuard.Kind.REPEATED_NO_PROGRESS, stuckDiag?.kind)
        assertTrue(guard.shouldShiftStrategy("tap", "BrokenBtn", sig))

        val otherAppObs = obs.copy(appPackage = "com.other.adapp")
        val unexpected = guard.detectUnexpectedScreen("com.example.app", otherAppObs)
        assertNotNull(unexpected)
        assertEquals(ScreenProgressGuard.Kind.UNEXPECTED_SCREEN, unexpected?.kind)
    }

    // --- ISSUE 3: Observation Pipeline Revision Caching & Live Phases ---

    @Test
    fun issue3_observationPipelineSkipsRedundantCaptureAndUpdatesOnNewRevision() = runTest {
        var rev = 1L
        var calls = 0
        val fakePhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation {
                calls++
                return Observation(
                    jpegBytes = byteArrayOf(1, 2, 3),
                    width = 1080.0,
                    height = 2400.0,
                    elements = listOf(
                        ScreenElement(1, "Button", "Rev $rev", "btn", 0.0, 0.0, 100.0, 100.0, isClickable = true)
                    ),
                    appPackage = "com.test",
                    capturedAtMs = System.currentTimeMillis() + calls,
                )
            }

            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            override fun screenRevision(): Long = rev
        }

        val pipeline = ScreenObservationPipeline(fakePhone)
        val first = pipeline.observeSmart(includeImage = true)
        assertFalse(first.fromCache)
        assertEquals(1, calls)

        val second = pipeline.observeSmart(includeImage = true)
        assertTrue(second.fromCache)
        assertEquals(1, calls)

        rev = 2L
        val third = pipeline.observeSmart(includeImage = true)
        assertFalse(third.fromCache)
        assertTrue(third.changedSinceLast)
        assertEquals(2, calls)

        assertEquals(AgentPhase.OBSERVING, AgentStatus.observing().phase)
        assertEquals(AgentPhase.ANALYZING, AgentStatus.analyzing().phase)
        assertEquals(AgentPhase.EXECUTING, AgentStatus.executing("Tap").phase)
        assertEquals(AgentPhase.VERIFYING, AgentStatus.verifying().phase)
    }

    // --- ISSUE 4: Self-Check Engine & 7-Category Real Diagnostics ---

    @Test
    fun issue4_selfCheckRejectsIncompleteOrUnsentDraftAndApprovesVerifiedPlan() {
        val plan = MultiStepTaskPlanner.decompose("Send a message to Person A, Person B and Person C saying Hi")
        plan.markSucceeded("msg_1", "Sent")
        plan.markSucceeded("msg_2", "Sent")
        val incomplete = SelfCheckEngine.verifyTaskCompletion(plan = plan)
        assertEquals(SelfCheckEngine.SelfCheckVerdict.INCOMPLETE, incomplete.verdict)
        assertEquals(1, incomplete.missingSubTasks.size)

        val unsentDraftObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "EditText", "Hello there", "msg_input", 0.0, 100.0, 500.0, 80.0, isEditable = true),
                ScreenElement(2, "Button", "Send", "send_btn", 520.0, 100.0, 120.0, 80.0, isClickable = true),
            ),
            appPackage = "com.whatsapp",
        )
        val draftCheck = SelfCheckEngine.verifyTaskCompletion(
            observation = unsentDraftObs,
            requireDraftCleared = true,
        )
        assertTrue(draftCheck.draftStillPresent)
        assertEquals(SelfCheckEngine.SelfCheckVerdict.INCOMPLETE, draftCheck.verdict)

        plan.markSucceeded("msg_3", "Sent")
        val verified = SelfCheckEngine.verifyTaskCompletion(plan = plan)
        assertEquals(SelfCheckEngine.SelfCheckVerdict.VERIFIED_SUCCESS, verified.verdict)
    }

    @Test
    fun issue4_diagnosticsReturnsAll7RealCategoriesWithoutFakeGreens() {
        val results = SelfCheckEngine.runDiagnostics(context, SessionUiState(accessibilityConnected = false))
        assertEquals(7, results.size)
        val expectedIds = setOf(
            "ai_engine", "permissions", "system_control", "automation",
            "screen_observation", "voice", "task_execution",
        )
        assertEquals(expectedIds, results.map { it.id }.toSet())
        val automation = results.first { it.id == "automation" }
        assertEquals(SelfCheckEngine.DiagnosticStatus.RED, automation.status)
    }

    // --- ISSUE 5: Listening Notification Lifecycle ---

    @Test
    fun issue5_stopServiceDisablesUpdatesRejectsLateIntentsAndCancelsNotification() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(nm)

        StardiveSessionService.start(context)
        assertTrue(StardiveSessionService.isAcceptingUpdates())

        StardiveSessionService.stop(context)
        assertFalse(StardiveSessionService.isAcceptingUpdates())
        assertFalse(StardiveSessionService.isForegroundActiveForTest())

        val svc = Robolectric.buildService(StardiveSessionService::class.java).create().get()
        val lateIntent = Intent(context, StardiveSessionService::class.java).apply {
            action = "com.example.action.UPDATE_STATUS"
            putExtra("phase", AgentPhase.LISTENING.name)
            putExtra("label", "Listening")
            putExtra("detail", "Stale update")
        }
        svc.onStartCommand(lateIntent, 0, 1)

        assertFalse(StardiveSessionService.isForegroundActiveForTest())
        assertNull(shadowNm.getNotification(StardiveSessionService.notificationIdForTest()))
    }

    // --- ISSUE 6: Multi-Step Task Decomposition & Strict Completion ---

    @Test
    fun issue6_multiStepMessagePlanTracksAllThreePreventsDuplicatesAndReportsPartialHonesty() {
        val plan = MultiStepTaskPlanner.decompose("Send a message to Person A, Person B and Person C")
        assertEquals(3, plan.totalCount)

        val first = plan.nextPendingTask()!!
        assertEquals("Person A", first.targetKey)
        plan.markSucceeded(first.id, "Sent")
        assertTrue(plan.isDuplicateTargetAction("Person A"))
        assertFalse(plan.isAllComplete())

        val second = plan.nextPendingTask()!!
        assertEquals("Person B", second.targetKey)
        plan.markSucceeded(second.id, "Sent")
        assertFalse(plan.isAllComplete())

        val third = plan.nextPendingTask()!!
        assertEquals("Person C", third.targetKey)
        plan.markFailed(third.id, "contact not found")

        assertFalse(plan.isAllComplete())
        val summary = plan.buildFinalSummary()
        assertTrue("Expected honest 2 out of 3 summary, got: $summary", summary.contains("2 out of 3"))
        assertTrue(summary.contains("Person C"))
    }

    // --- ADDITIONAL: Intelligent Voice Announcement System ---

    @Test
    fun voiceController_silentDuringExecutionAndSingleVerifiedFinalAnnouncement() {
        val controller = VoiceAnnouncementController(dedupWindowMs = 30_000L)
        assertFalse(controller.evaluate(AnnouncementKind.OBSERVING, "Looking at screen").speak)
        assertFalse(controller.evaluate(AnnouncementKind.ANALYZING, "Analyzing").speak)
        assertFalse(controller.evaluate(AnnouncementKind.STEP_PROGRESS, "Clicking Search").speak)
        assertFalse(controller.evaluate(AnnouncementKind.NAVIGATING, "Opening app").speak)
        assertFalse(controller.evaluate(AnnouncementKind.SELF_CHECKING, "Checking result").speak)
        assertFalse(controller.evaluate(AnnouncementKind.RETRYING, "Retrying tap").speak)
        assertFalse(controller.evaluate(AnnouncementKind.PROVISIONAL_COMPLETE, "Done!").speak)
        assertFalse(
            controller.evaluate(
                AnnouncementKind.FINAL_VERIFIED_RESULT,
                "Done!",
                taskId = "t1",
                selfCheckVerified = false,
            ).speak
        )

        assertTrue(controller.evaluate(AnnouncementKind.PERMISSION_MISSING, "Please grant mic permission.").speak)
        assertTrue(controller.evaluate(AnnouncementKind.CONFIRMATION_NEEDED, "Send message to Ravi?").speak)
        assertTrue(controller.evaluate(AnnouncementKind.BLOCKING_ERROR, "Network disconnected.").speak)

        val final1 = controller.evaluate(
            AnnouncementKind.FINAL_VERIFIED_RESULT,
            "All 3 messages sent.",
            taskId = "t1",
            selfCheckVerified = true,
        )
        assertTrue(final1.speak)

        // Duplicate final announcement suppressed for same task
        val final2 = controller.evaluate(
            AnnouncementKind.FINAL_VERIFIED_RESULT,
            "Finished sending messages.",
            taskId = "t1",
            selfCheckVerified = true,
        )
        assertFalse(final2.speak)
    }
}
