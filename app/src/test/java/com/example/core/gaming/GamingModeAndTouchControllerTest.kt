package com.example.core.gaming

import com.example.core.execution.VoiceController
import com.example.core.protocol.Action
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GamingModeAndTouchControllerTest {

    private class VoiceRecorder {
        val spoken = mutableListOf<String>()
        val controller = VoiceController(
            speakStatus = { text, _ -> spoken += text },
        )
        fun clear() {
            spoken.clear()
            controller.clear()
        }
    }

    private class FakePhoneControl(
        private var pkg: String = "com.example.testgame",
        private var rev: Long = 1L,
        private val elements: List<ScreenElement> = listOf(
            ScreenElement(index = 0, kind = "button", label = "Map", identifier = "btn_map", x = 820.0, y = 120.0, width = 160.0, height = 100.0, isClickable = true),
            ScreenElement(index = 1, kind = "text", label = "Health 85%", identifier = "txt_hp", x = 40.0, y = 40.0, width = 220.0, height = 60.0),
            ScreenElement(index = 2, kind = "text", label = "Score 1200", identifier = "txt_score", x = 760.0, y = 40.0, width = 260.0, height = 60.0),
        ),
        private val bumpRevisionOnAction: Boolean = true,
    ) : PhoneControl {
        override suspend fun observe(includeImage: Boolean): Observation = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 1920.0,
            elements = elements,
            appPackage = pkg,
        )

        override suspend fun perform(action: Action, decidedFrom: Observation) {
            if (bumpRevisionOnAction) rev++
        }

        override fun screenRevision(): Long = rev
        fun bumpRevision() { rev++ }
    }

    private class FakeTouchBackend(
        override var isReady: Boolean = true,
        override var unavailableReason: String = "",
        var protectedScreen: Boolean = false,
        var threeFingerSucceeds: Boolean = true,
        var fallbackBytes: ByteArray? = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02),
        var cancelNextGesture: Boolean = false,
        var phoneToBump: FakePhoneControl? = null,
    ) : TouchGestureBackend {
        val log = mutableListOf<String>()
        var lastHoldMs: Long = 0L
        var lastTapCount: Int = 0
        var lastPinchStartDist: Float = 0f
        var lastPinchEndDist: Float = 0f
        var lastPinchPoints: List<TouchPoint> = emptyList()
        var lastThreeFingerTrackCount: Int = 0

        override suspend fun dispatchTap(x: Float, y: Float, durationMs: Long): Boolean {
            if (cancelNextGesture) {
                cancelNextGesture = false
                log += "tap_cancelled"
                return false
            }
            log += "tap(${x.toInt()},${y.toInt()})"
            phoneToBump?.bumpRevision()
            return true
        }

        override suspend fun dispatchLongPress(x: Float, y: Float, holdDurationMs: Long): Boolean {
            if (cancelNextGesture) {
                cancelNextGesture = false
                log += "long_press_cancelled"
                return false
            }
            lastHoldMs = holdDurationMs
            log += "long_press(${x.toInt()},${y.toInt()},$holdDurationMs)"
            phoneToBump?.bumpRevision()
            return true
        }

        override suspend fun dispatchDoubleTap(x: Float, y: Float, intervalMs: Long): Pair<Boolean, Int> {
            if (cancelNextGesture) {
                cancelNextGesture = false
                log += "double_tap_cancelled"
                return false to 1
            }
            lastTapCount = 2
            log += "double_tap(${x.toInt()},${y.toInt()},$intervalMs)"
            phoneToBump?.bumpRevision()
            return true to 2
        }

        override suspend fun dispatchPinchZoom(
            p1Start: TouchPoint,
            p1End: TouchPoint,
            p2Start: TouchPoint,
            p2End: TouchPoint,
            durationMs: Long,
        ): Boolean {
            if (cancelNextGesture) {
                cancelNextGesture = false
                log += "pinch_cancelled"
                return false
            }
            lastPinchStartDist = hypot(p2Start.x - p1Start.x, p2Start.y - p1Start.y)
            lastPinchEndDist = hypot(p2End.x - p1End.x, p2End.y - p1End.y)
            lastPinchPoints = listOf(p1Start, p1End, p2Start, p2End)
            log += "pinch(d0=${lastPinchStartDist.toInt()}->d1=${lastPinchEndDist.toInt()})"
            phoneToBump?.bumpRevision()
            return true
        }

        override suspend fun dispatchThreeFingerScreenshot(
            tracks: List<Pair<TouchPoint, TouchPoint>>,
            durationMs: Long,
        ): Boolean {
            lastThreeFingerTrackCount = tracks.size
            if (cancelNextGesture) {
                cancelNextGesture = false
                log += "three_finger_cancelled"
                return false
            }
            log += "three_finger(${tracks.size})"
            return threeFingerSucceeds
        }

        override suspend fun dispatchSwipe(start: TouchPoint, end: TouchPoint, durationMs: Long): Boolean {
            log += "swipe(${start.x.toInt()},${start.y.toInt()}->${end.x.toInt()},${end.y.toInt()})"
            phoneToBump?.bumpRevision()
            return true
        }

        override suspend fun captureScreenshotFallback(): ByteArray? {
            log += "fallback_capture"
            return fallbackBytes
        }

        override suspend fun triggerSystemScreenshotApi(): Boolean {
            log += "system_screenshot_api"
            return true
        }

        override suspend fun isProtectedScreen(): Boolean = protectedScreen
    }

    private fun buildManager(
        backend: FakeTouchBackend,
        phone: FakePhoneControl = FakePhoneControl(),
        voice: VoiceRecorder = VoiceRecorder(),
    ): Triple<GamingModeManager, FakePhoneControl, VoiceRecorder> {
        backend.phoneToBump = phone
        val mgr = GamingModeManager(
            context = null,
            backendProvider = { backend },
            phoneProvider = { phone },
            voiceControllerProvider = { voice.controller },
        )
        return Triple(mgr, phone, voice)
    }

    // Scenario 1: Long press with configurable hold duration & hold+release verification
    @Test
    fun scenario01_longPressConfigurableHoldAndVerified() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, voice) = buildManager(backend)
        val out = mgr.handleCommand("Hold this for 2 seconds", isOffline = true)
        assertTrue(out.handled)
        assertTrue(out.succeeded)
        assertEquals(2000L, backend.lastHoldMs)
        assertEquals(true, out.gestureResult?.holdCompleted)
        assertEquals(GamingVerificationLevel.HOLD_AND_RELEASE, out.verification?.level)
        assertTrue(voice.spoken.isNotEmpty())
    }

    // Scenario 2: Double tap sends exactly 2 taps, never 3
    @Test
    fun scenario02_doubleTapExactTwoTaps() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, _) = buildManager(backend)
        val out = mgr.handleCommand("Double tap here", isOffline = true)
        assertTrue(out.handled)
        assertTrue(out.succeeded)
        assertEquals(2, backend.lastTapCount)
        assertEquals(2, out.gestureResult?.tapEventsSent)
        assertEquals(GamingVerificationLevel.DUAL_TAP, out.verification?.level)
    }

    // Scenario 3: Three-finger screenshot uses 3 simultaneous tracks & authorized API fallback
    @Test
    fun scenario03_threeFingerScreenshotAndFallback() = runBlocking {
        val backend = FakeTouchBackend(threeFingerSucceeds = true)
        val (mgr, _, _) = buildManager(backend)
        val out = mgr.handleCommand("Take a three-finger screenshot", isOffline = false)
        assertTrue(out.succeeded)
        assertEquals(3, backend.lastThreeFingerTrackCount)
        assertEquals(3, out.gestureResult?.pointersUsed)
        assertEquals(GamingVerificationLevel.SCREENSHOT_CAPTURED, out.verification?.level)

        // When 3-finger gesture fails, authorized API fallback triggers cleanly
        val fallbackBackend = FakeTouchBackend(threeFingerSucceeds = false)
        val (fallbackMgr, _, _) = buildManager(fallbackBackend)
        val fallbackOut = fallbackMgr.handleCommand("Take a screenshot", isOffline = true)
        assertTrue(fallbackOut.succeeded)
        assertTrue(fallbackOut.gestureResult?.usedFallbackApi == true)
        assertTrue(fallbackBackend.log.contains("fallback_capture") || fallbackBackend.log.contains("system_screenshot_api"))
    }

    // Scenario 4: Two-finger pinch-in (zoom out) reduces finger separation within clamped bounds
    @Test
    fun scenario04_pinchInZoomOut() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, _) = buildManager(backend)
        val out = mgr.handleCommand("Pinch in to zoom out", isOffline = true)
        assertTrue(out.succeeded)
        assertTrue("Expected end distance < start distance", backend.lastPinchEndDist < backend.lastPinchStartDist)
        assertEquals(2, out.gestureResult?.pointersUsed)
        assertEquals(GamingVerificationLevel.DUAL_POINTER, out.verification?.level)
        backend.lastPinchPoints.forEach { p ->
            assertTrue(p.x in 0f..1080f && p.y in 0f..1920f)
        }
    }

    // Scenario 5: Two-finger pinch-out (zoom in) increases finger separation
    @Test
    fun scenario05_pinchOutZoomIn() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, _) = buildManager(backend)
        val out = mgr.handleCommand("Zoom in a lot", isOffline = false)
        assertTrue(out.succeeded)
        assertTrue("Expected end distance > start distance", backend.lastPinchEndDist > backend.lastPinchStartDist)
        assertEquals(2, out.gestureResult?.pointersUsed)
    }

    // Scenario 6: Screen rotation compensation (0 / 90 / 180 / 270 degrees)
    @Test
    fun scenario06_screenRotationCompensation() {
        val mapper = CoordinateMappingEngine()
        val pt = TouchPoint(200f, 100f) // normalized (0.2, 0.1) in 1000x1000 screenshot
        val base0 = DisplayGeometry(1000, 1000, rotationDegrees = 0, screenshotWidthPx = 1000, screenshotHeightPx = 1000)
        val m0 = mapper.mapScreenshotToTouch(pt, base0, screenshotRotationDegrees = 0)
        assertEquals(200f, m0.x, 1f)
        assertEquals(100f, m0.y, 1f)

        val rot90 = base0.copy(rotationDegrees = 90)
        val m90 = mapper.mapScreenshotToTouch(pt, rot90, screenshotRotationDegrees = 0)
        assertEquals(900f, m90.x, 1f) // 1 - 0.1
        assertEquals(200f, m90.y, 1f) // 0.2

        val rot180 = base0.copy(rotationDegrees = 180)
        val m180 = mapper.mapScreenshotToTouch(pt, rot180, screenshotRotationDegrees = 0)
        assertEquals(800f, m180.x, 1f)
        assertEquals(900f, m180.y, 1f)

        val rot270 = base0.copy(rotationDegrees = 270)
        val m270 = mapper.mapScreenshotToTouch(pt, rot270, screenshotRotationDegrees = 0)
        assertEquals(100f, m270.x, 1f)
        assertEquals(800f, m270.y, 1f)
    }

    // Scenario 7: Coordinate mapping across differing screenshot vs display resolution + window offsets
    @Test
    fun scenario07_coordinateMappingNoDrift() {
        val mapper = CoordinateMappingEngine()
        val geom = DisplayGeometry(
            displayWidthPx = 1440,
            displayHeightPx = 3120,
            windowLeftPx = 100,
            windowTopPx = 200,
            windowWidthPx = 1200,
            windowHeightPx = 2400,
            screenshotWidthPx = 720,
            screenshotHeightPx = 1560,
        )
        val mapped = mapper.mapScreenshotToTouch(TouchPoint(360f, 780f), geom) // exact center
        assertTrue(abs(mapped.x - 700f) < 1f) // 100 + 0.5*1200
        assertTrue(abs(mapped.y - 1400f) < 1f) // 200 + 0.5*2400

        // Out-of-bounds clamped safely into window interior
        val clamped = mapper.clampToWindow(TouchPoint(-500f, 9999f), geom)
        assertTrue(clamped.x >= geom.windowLeftPx && clamped.x <= geom.windowRightPx)
        assertTrue(clamped.y >= geom.windowTopPx && clamped.y <= geom.windowBottomPx)
    }

    // Scenario 8: Rapid consecutive commands serialize cleanly & record latency metrics
    @Test
    fun scenario08_rapidConsecutiveCommandsSerialized() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, _) = buildManager(backend)
        mgr.startGamingMode(activePackage = "com.example.racer")
        val r1 = mgr.handleCommand("double tap here", isOffline = true)
        val r2 = mgr.handleCommand("zoom in", isOffline = true)
        val r3 = mgr.handleCommand("zoom out", isOffline = true)
        assertTrue(r1.succeeded && r2.succeeded && r3.succeeded)
        assertEquals(3, mgr.state.value.metrics.totalGestures)
        assertEquals(3, mgr.state.value.metrics.verifiedGestures)
        assertEquals(0, mgr.state.value.metrics.failedGestures)
        assertEquals(3, backend.log.size)
    }

    // Scenario 9: Voice commands during gameplay use short verified confirmations & mute toggle
    @Test
    fun scenario09_shortVoiceConfirmationsAndMuteToggle() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, voice) = buildManager(backend)
        mgr.setShortConfirmationsEnabled(true)
        mgr.handleCommand("double tap here", isOffline = true)
        assertEquals(1, voice.spoken.size)
        val spoken = voice.spoken.first()
        assertTrue("Expected short message, got: $spoken", spoken.length <= 40)

        voice.clear()
        mgr.setShortConfirmationsEnabled(false)
        mgr.handleCommand("zoom in", isOffline = true)
        assertTrue("Muted confirmations should not emit voice events", voice.spoken.isEmpty())
    }

    // Scenario 10: Online Gaming Mode runs Level 1 locally and delegates Level 3 to AI planner
    @Test
    fun scenario10_onlineModeFastLocalAndComplexDelegation() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, _) = buildManager(backend)
        mgr.startGamingMode(activePackage = "com.example.moba")

        val fast = mgr.handleCommand("zoom in", isOffline = false)
        assertTrue(fast.handled)
        assertEquals(ProcessingLevel.LEVEL_1_IMMEDIATE, fast.level)
        assertTrue(fast.succeeded)

        val complex = mgr.handleCommand("Suggest the best strategy to beat the final boss in level 7", isOffline = false)
        assertFalse(complex.handled)
        assertEquals(ProcessingLevel.LEVEL_3_REASONING, complex.level)
    }

    // Scenario 11: Offline Gaming Mode executes Level 1 & Level 2 with zero cloud dependency
    @Test
    fun scenario11_offlineModeFullyLocal() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, _) = buildManager(backend)
        mgr.startGamingMode(activePackage = "com.example.rpg")

        val hud = mgr.handleCommand("Where is the map button?", isOffline = true)
        assertTrue(hud.handled)
        assertEquals(ProcessingLevel.LEVEL_2_PERCEPTION, hud.level)
        assertTrue(hud.spokenMessage.contains("Map", ignoreCase = true))

        val gesture = mgr.handleCommand("long press here", isOffline = true)
        assertTrue(gesture.handled)
        assertTrue(gesture.succeeded)
    }

    // Scenario 12: Protected screen blocks screenshot honestly without bypass
    @Test
    fun scenario12_protectedScreenBlocksScreenshotHonestly() = runBlocking {
        val backend = FakeTouchBackend(protectedScreen = true)
        val (mgr, _, voice) = buildManager(backend)
        val out = mgr.handleCommand("Take a screenshot", isOffline = true)
        assertTrue(out.handled)
        assertFalse(out.succeeded)
        assertNotNull(out.gestureResult?.blockedReason)
        assertFalse(backend.log.contains("fallback_capture"))
        assertFalse(backend.log.contains("system_screenshot_api"))
        assertTrue(voice.spoken.isNotEmpty())
    }

    // Scenario 13: Recovery after interrupted/cancelled gesture leaves controller ready for next action
    @Test
    fun scenario13_recoveryAfterCancelledGesture() = runBlocking {
        val backend = FakeTouchBackend(cancelNextGesture = true)
        val (mgr, _, _) = buildManager(backend)
        val failed = mgr.handleCommand("long press here", isOffline = true)
        assertFalse(failed.succeeded)
        assertEquals(1, mgr.state.value.metrics.failedGestures)

        // Next gesture executes cleanly without getting stuck on mutex or stale state
        val recovered = mgr.handleCommand("double tap here", isOffline = true)
        assertTrue(recovered.succeeded)
        assertNull(mgr.state.value.lastError)
        assertEquals(1, mgr.state.value.metrics.verifiedGestures)
    }

    // Scenario 14: Activation/deactivation, compound sequence & false-activation guard
    @Test
    fun scenario14_activationDeactivationSequenceAndGuards() = runBlocking {
        val backend = FakeTouchBackend()
        val (mgr, _, _) = buildManager(backend)
        assertFalse(mgr.isEnabled())

        val on = mgr.handleCommand("Start Gaming Mode", isOffline = true)
        assertTrue(on.handled && on.succeeded && mgr.isEnabled())

        // False-activation guard: negation must NOT trigger screenshot
        val negated = mgr.handleCommand("don't take a screenshot right now", isOffline = true)
        assertFalse(negated.handled)
        assertFalse(backend.log.any { it.contains("three_finger") })

        // Compound sequence executes every step in order
        val seq = mgr.handleCommand("Open the map, zoom in, and take a screenshot", isOffline = true)
        assertTrue(seq.handled && seq.succeeded)
        assertTrue(backend.log.any { it.startsWith("tap(") })
        assertTrue(backend.log.any { it.startsWith("pinch(") })
        assertTrue(backend.log.any { it.startsWith("three_finger(") })

        val off = mgr.handleCommand("Exit Gaming Mode", isOffline = true)
        assertTrue(off.handled && off.succeeded && !mgr.isEnabled())
    }

    // Scenario 15: Automatic game detection (no manual Home toggle) & natural solve/complete parsing
    @Test
    fun scenario15_autoDetectGameAndNaturalSolveCommands() = runBlocking {
        val parser = FastResponseEngine()
        val p1 = parser.parse("Let's solve the game present in screen")
        val p2 = parser.parse("Complete the game on screen")
        val p3 = parser.parse("Finish this puzzle")
        val p4 = parser.parse("Beat this level")
        assertTrue(p1 is ParsedGamingCommand.AutoPlayGame)
        assertTrue(p2 is ParsedGamingCommand.AutoPlayGame)
        assertTrue(p3 is ParsedGamingCommand.AutoPlayGame)
        assertTrue(p4 is ParsedGamingCommand.AutoPlayGame)

        val negated = parser.parse("don't solve the game")
        assertFalse(negated is ParsedGamingCommand.AutoPlayGame)

        val gameObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 1920.0,
            elements = listOf(
                ScreenElement(0, "text", "Score: 150", "score", 40.0, 40.0, 200.0, 60.0),
                ScreenElement(1, "text", "Level 3", "level", 400.0, 40.0, 200.0, 60.0),
                ScreenElement(2, "button", "Moves left: 5", "moves", 760.0, 40.0, 240.0, 60.0),
            ),
            appPackage = "com.studio.puzzlequest",
        )
        val nonGameObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 1920.0,
            elements = listOf(
                ScreenElement(0, "text", "Inbox", "inbox", 40.0, 40.0, 200.0, 60.0),
                ScreenElement(1, "button", "Compose", "compose", 800.0, 1700.0, 180.0, 80.0, isClickable = true),
            ),
            appPackage = "com.google.android.gm",
        )

        val backend = FakeTouchBackend()
        val (mgr, _, voice) = buildManager(backend)
        val nonGame = mgr.detectAndAutoSync(observationOverride = nonGameObs)
        assertFalse(nonGame.isGame)
        assertFalse(mgr.isEnabled())

        val detected = mgr.detectAndAutoSync(observationOverride = gameObs)
        assertTrue(detected.isGame)
        assertTrue(mgr.isEnabled())
        assertTrue(mgr.state.value.autoDetected)
        assertTrue("Auto-detect should stay silent", voice.spoken.isEmpty())

        // Leaving game automatically turns Gaming Mode back off
        val left = mgr.detectAndAutoSync(observationOverride = nonGameObs)
        assertFalse(left.isGame)
    }

    // Scenario 16: Autonomous observe -> understand -> gesture -> verify -> completion loop
    @Test
    fun scenario16_autonomousSolveGameOnScreenToCompletion() = runBlocking {
        val backend = FakeTouchBackend()
        val phone = FakePhoneControl(pkg = "com.example.sudoku")
        val voice = VoiceRecorder()
        backend.phoneToBump = phone
        val mgr = GamingModeManager(
            context = null,
            backendProvider = { backend },
            phoneProvider = { phone },
            voiceControllerProvider = { voice.controller },
        )

        val plan = listOf(
            GameAutoPlayStep.ExecuteGesture(
                GestureSpec(GestureType.TAP, TouchPoint(300f, 600f), targetLabel = "Cell A1"),
                reasoning = "Select empty cell",
            ),
            GameAutoPlayStep.ExecuteGesture(
                GestureSpec(GestureType.TAP, TouchPoint(540f, 1600f), targetLabel = "Digit 5"),
                reasoning = "Place solving digit",
            ),
            GameAutoPlayStep.Completed("Solved Sudoku puzzle in 2 moves."),
        )

        val outcome = mgr.solveGameOnScreen(
            goal = "Let's solve the game present in screen",
            maxSteps = 10,
            planner = GamePlayPlanner { _, _, _, _, _, idx -> plan[idx] },
        )

        assertTrue(outcome.handled)
        assertTrue(outcome.succeeded)
        assertTrue(mgr.isEnabled())
        assertEquals(2, mgr.state.value.autoPlayStepsCompleted)
        assertEquals(2, backend.log.count { it.startsWith("tap(") })
        // Only ONE final verified completion announcement (silent during moves)
        assertEquals(1, voice.spoken.size)
        assertTrue(voice.spoken.first().contains("Solved", ignoreCase = true))

        // Repeated identical failures stop honestly instead of looping infinitely
        val stuckBackend = FakeTouchBackend(cancelNextGesture = true)
        val stuckMgr = GamingModeManager(
            context = null,
            backendProvider = { stuckBackend },
            phoneProvider = { phone },
            voiceControllerProvider = { VoiceRecorder().controller },
        )
        var calls = 0
        val stuckOut = stuckMgr.solveGameOnScreen(
            goal = "Beat this level",
            maxSteps = 10,
            planner = GamePlayPlanner { _, _, _, _, _, _ ->
                calls++
                stuckBackend.cancelNextGesture = true
                GameAutoPlayStep.ExecuteGesture(
                    GestureSpec(GestureType.TAP, TouchPoint(400f, 400f), targetLabel = "Stuck button"),
                )
            },
        )
        assertFalse(stuckOut.succeeded)
        assertEquals(3, calls)
    }
}

