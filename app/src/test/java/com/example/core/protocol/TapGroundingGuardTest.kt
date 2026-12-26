package com.example.core.protocol

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.core.agentloop.AgentLoop
import com.example.core.agentloop.AgentLoopConfig
import com.example.core.live.GeminiLiveSessionRunner
import com.example.core.live.LiveFunctionCall
import com.example.core.live.LivePhoneTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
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
class TapGroundingGuardTest {

    private fun solidBitmapBytes(
        width: Int = 540,
        height: Int = 1200,
        bgColor: Int = Color.rgb(240, 244, 248),
        drawDotAt: Pair<Float, Float>? = null,
        dotColor: Int = Color.RED,
    ): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgColor)
        if (drawDotAt != null) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor }
            canvas.drawCircle(drawDotAt.first, drawDotAt.second, 24f, paint)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun `blocks hallucinated top-edge and non-existent red dot coordinate taps`() = runBlocking {
        val performed = mutableListOf<Action>()
        // Screenshot has ZERO red dots anywhere.
        val screenBytes = solidBitmapBytes(width = 540, height = 1200)
        val obs = Observation(
            jpegBytes = screenBytes,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Text", "9:41", "clock", 40.0, 20.0, 120.0, 50.0, packageName = "com.android.systemui"),
                ScreenElement(2, "Button", "Settings", "settings_btn", 880.0, 140.0, 140.0, 100.0, isClickable = true, packageName = "com.android.launcher"),
                ScreenElement(3, "Button", "Gallery", "gallery_btn", 120.0, 500.0, 200.0, 200.0, isClickable = true, packageName = "com.android.launcher"),
            ),
            appPackage = "com.android.launcher",
        )
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = obs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
            }
        }

        // 1. Hallucinated tap at the top of the screen (540, 70) when user asked "click the red dot".
        val topHallucination = LivePhoneTools.execute(
            call = LiveFunctionCall("h1", "tap", JSONObject().put("x", 540).put("y", 70)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = obs,
            rawUserUtterance = "click the red dot on screen",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertFalse(topHallucination.optBoolean("tapped", true))
        assertTrue(performed.isEmpty())

        // 2. Hallucinated tap in the middle (540, 1200) where bitmap has NO red pixels.
        val middleHallucination = LivePhoneTools.execute(
            call = LiveFunctionCall("h2", "tap", JSONObject().put("x", 540).put("y", 1200).put("target", "red dot")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = obs,
            rawUserUtterance = "click the red dot",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("target_not_found", middleHallucination.getString("status"))
        assertTrue(performed.isEmpty())

        // 3. Hallucinated tap on system status bar element #1 or unrelated top-bar element #2 ("Settings").
        val statusBarTap = LivePhoneTools.execute(
            call = LiveFunctionCall("h3", "tap", JSONObject().put("element", 1)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = obs,
            rawUserUtterance = "click the red dot",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("status_bar_misclick_blocked", statusBarTap.getString("status"))
        assertTrue(performed.isEmpty())

        val unrelatedElementTap = LivePhoneTools.execute(
            call = LiveFunctionCall("h4", "tap", JSONObject().put("element", 2).put("target", "red dot")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = obs,
            rawUserUtterance = "click the red dot",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("target_not_found", unrelatedElementTap.getString("status"))
        assertTrue(performed.isEmpty())

        // 4. Blind coordinate tap without prior read_screen (lastObservation == null).
        val noImagePhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = obs.copy(jpegBytes = null)
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
            }
        }
        val blindTap = LivePhoneTools.execute(
            call = LiveFunctionCall("h5", "tap", JSONObject().put("x", 540).put("y", 500).put("target", "red dot")),
            phone = noImagePhone,
            requireConfirmation = false,
            lastObservation = null,
            rawUserUtterance = "click the red dot",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("screen_not_read_yet", blindTap.getString("status"))
        assertTrue(performed.isEmpty())
    }

    @Test
    fun `allows tapping genuine red dot present in screenshot and genuine named elements`() = runBlocking {
        val performed = mutableListOf<Action>()
        // Bitmap 540x1200 corresponds to screen 1080x2400 -> dot at (300, 700) in bmp = (600, 1400) in px.
        val screenWithRedDot = solidBitmapBytes(
            width = 540,
            height = 1200,
            drawDotAt = 300f to 700f,
            dotColor = Color.rgb(230, 32, 32),
        )
        val obs = Observation(
            jpegBytes = screenWithRedDot,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Button", "Settings", "settings_btn", 880.0, 140.0, 140.0, 100.0, isClickable = true, packageName = "com.android.launcher"),
            ),
            appPackage = "com.demo.game",
        )
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = obs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
            }
        }

        val tapDot = LivePhoneTools.execute(
            call = LiveFunctionCall("ok1", "tap", JSONObject().put("x", 600).put("y", 1400).put("target", "red dot")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = obs,
            rawUserUtterance = "click the red dot",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("tapped", tapDot.getString("status"))
        assertTrue(performed.single() is Action.TapPoint)

        val tapSettings = LivePhoneTools.execute(
            call = LiveFunctionCall("ok2", "tap", JSONObject().put("element", 1).put("target", "Settings")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = obs,
            rawUserUtterance = "open Settings",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("tapped", tapSettings.getString("status"))
        assertEquals(2, performed.size)
    }

    @Test
    fun `AgentLoop refuses hallucinated tap_xy at top when red dot is missing`() = runBlocking {
        val performed = mutableListOf<Action>()
        val statuses = mutableListOf<AgentStatus>()
        val obs = Observation(
            jpegBytes = solidBitmapBytes(540, 1200),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Text", "Home", "home_title", 80.0, 140.0, 200.0, 80.0, packageName = "com.android.launcher"),
            ),
            appPackage = "com.android.launcher",
        )
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = obs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
            }
        }
        val terminal = kotlinx.coroutines.CompletableDeferred<AgentStatus>()
        val hallucinatingModel = object : ActionModel {
            override val name: String = "Test Model"
            override fun actions(request: ModelRequest): Flow<ModelEvent> = flowOf(
                ModelEvent.ActionEmitted(Action.TapPoint(540.0, 80.0)),
                ModelEvent.Finished(ModelTiming(firstTokenMs = 10.0, firstActionMs = 10.0, totalMs = 20.0)),
            )
        }
        val loopScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val loop = AgentLoop(
            phone = phone,
            model = hallucinatingModel,
            scope = loopScope,
            config = AgentLoopConfig(startsWhileSpeaking = false),
            onStatus = { st ->
                statuses += st
                if (st.phase == AgentPhase.ERROR || st.phase == AgentPhase.DONE) {
                    terminal.complete(st)
                }
            },
            onTapRecorded = {},
            onUtterance = {},
            onPartial = {},
        )
        loop.handleUtterance("click the red dot on screen")
        kotlinx.coroutines.withTimeout(5_000L) { terminal.await() }
        assertTrue("AgentLoop must NOT perform hallucinated top tap: $performed", performed.isEmpty())
        assertTrue(statuses.any { it.phase == AgentPhase.ERROR })
        loopScope.cancel()
    }

    @Test
    fun `shouldNudgeActionStall does not pressure honest missing-target replies`() {
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeActionStall(
                userCommand = "click the red dot on screen",
                assistantReply = "I don't see a red dot on the screen right now. Could you scroll to where it is?",
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeActionStall(
                userCommand = "click the red dot",
                assistantReply = "Could you clarify where?",
                executedTools = listOf("read_screen"),
            )
        )
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeActionStall(
                userCommand = "play a video on YouTube",
                assistantReply = "Which video would you like me to play?",
                executedTools = emptyList(),
            )
        )
    }
}
