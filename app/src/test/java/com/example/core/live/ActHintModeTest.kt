package com.example.core.live

import com.example.core.agentloop.RiskGate
import com.example.core.protocol.Action
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenHintBox
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ActHintModeTest {

    private val sampleObservation = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 1,
                kind = "TextField",
                label = "Search Google",
                identifier = "com.google.android.googlequicksearchbox:id/search_box",
                x = 100.0,
                y = 400.0,
                width = 880.0,
                height = 120.0,
                isClickable = true,
                isEditable = true,
                isFocused = true,
                packageName = "com.google.android.googlequicksearchbox",
            ),
            ScreenElement(
                index = 2,
                kind = "Button",
                label = "Chrome",
                identifier = "com.android.launcher:id/icon_chrome",
                x = 340.0,
                y = 600.0,
                width = 200.0,
                height = 200.0,
                isClickable = true,
                packageName = "com.android.launcher",
            ),
            ScreenElement(
                index = 3,
                kind = "Button",
                label = "Messages",
                identifier = "com.android.launcher:id/icon_messages",
                x = 100.0,
                y = 2000.0,
                width = 180.0,
                height = 180.0,
                isClickable = true,
                packageName = "com.android.launcher",
            ),
        ),
        appPackage = "com.android.launcher",
        keyboardVisible = true,
    )

    private val searchResultsObservation = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 1,
                kind = "StaticText",
                label = "72°F Sunny Today",
                identifier = "weather_card",
                x = 60.0,
                y = 320.0,
                width = 960.0,
                height = 240.0,
                packageName = "com.google.android.googlequicksearchbox",
            ),
        ),
        appPackage = "com.google.android.googlequicksearchbox",
        keyboardVisible = false,
    )

    private class RecordingPhoneControl(
        private var currentObs: Observation,
        private val afterSubmitObs: Observation? = null,
        private val submitSucceedsOnAttempt: Int = 1,
    ) : PhoneControl {
        val performed = mutableListOf<Action>()
        var submitCalls = 0
        override suspend fun observe(includeImage: Boolean): Observation = currentObs
        override suspend fun perform(action: Action, decidedFrom: Observation) {
            performed += action
        }

        override suspend fun submitActiveInput(queryText: String): Boolean {
            submitCalls++
            if (afterSubmitObs != null && submitCalls >= submitSucceedsOnAttempt) {
                currentObs = afterSubmitObs
            }
            return submitCalls >= submitSucceedsOnAttempt
        }
    }

    @Test
    fun `InteractionMode fromWire defaults to ACT and parses hint`() {
        assertEquals(InteractionMode.ACT, InteractionMode.fromWire(null))
        assertEquals(InteractionMode.ACT, InteractionMode.fromWire("unknown"))
        assertEquals(InteractionMode.ACT, InteractionMode.fromWire("act"))
        assertEquals(InteractionMode.HINT, InteractionMode.fromWire("hint"))
        assertEquals(InteractionMode.HINT, InteractionMode.fromWire(" HINT "))
    }

    @Test
    fun `read_screen reports current interactionMode`() = runTest {
        val phone = RecordingPhoneControl(sampleObservation)

        val actResult = LivePhoneTools.execute(
            call = LiveFunctionCall("c1", "read_screen", JSONObject().put("include_image", false)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
        )
        assertEquals("act", actResult.getString("interactionMode"))

        val hintResult = LivePhoneTools.execute(
            call = LiveFunctionCall("c2", "read_screen", JSONObject().put("include_image", false)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
        )
        assertEquals("hint", hintResult.getString("interactionMode"))
    }

    @Test
    fun `HINT mode encircles Chrome on open_app with Click label and slides when missing`() = runTest {
        val phone = RecordingPhoneControl(sampleObservation)
        val emittedBoxes = mutableListOf<List<ScreenHintBox>>()
        val emittedSwipes = mutableListOf<String>()

        val foundRes = LivePhoneTools.execute(
            call = LiveFunctionCall("o1", "open_app", JSONObject().put("app", "Chrome")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintBoxes = { emittedBoxes += it },
            onHintSwipe = { _, _, _, _, lbl -> emittedSwipes += lbl },
        )
        assertEquals("hint_shown", foundRes.getString("status"))
        assertTrue(foundRes.getBoolean("circled"))
        assertEquals("Click · Chrome", emittedBoxes.last().single().label)

        val missingRes = LivePhoneTools.execute(
            call = LiveFunctionCall("o2", "open_app", JSONObject().put("app", "Calculator")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintBoxes = { emittedBoxes += it },
            onHintSwipe = { _, _, _, _, lbl -> emittedSwipes += lbl },
        )
        assertEquals("hint_shown", missingRes.getString("status"))
        assertFalse(missingRes.getBoolean("circled"))
        assertEquals("Slide · find Calculator", emittedSwipes.last())
        assertTrue(phone.performed.isEmpty())
    }

    @Test
    fun `HINT mode highlight, tap, type_text, swipe, and home always attach action words and never touch screen`() = runTest {
        val phone = RecordingPhoneControl(sampleObservation)
        val emittedBoxes = mutableListOf<List<ScreenHintBox>>()
        val emittedSwipes = mutableListOf<String>()

        val highlightRes = LivePhoneTools.execute(
            call = LiveFunctionCall(
                "h1",
                "highlight",
                JSONObject()
                    .put("elements", JSONArray(listOf(1, 2)))
                    .put("action", "Click")
                    .put("note", "Search box"),
            ),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintBoxes = { emittedBoxes += it },
            onHintSwipe = { _, _, _, _, lbl -> emittedSwipes += lbl },
        )
        assertEquals("hint_shown", highlightRes.getString("status"))
        assertEquals(2, highlightRes.getInt("count"))
        assertEquals("Click · Search box", emittedBoxes.last()[0].label)
        assertEquals("Click · Chrome", emittedBoxes.last()[1].label)

        val tapRes = LivePhoneTools.execute(
            call = LiveFunctionCall("t1", "tap", JSONObject().put("element", 2)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintBoxes = { emittedBoxes += it },
        )
        assertEquals("hint_shown", tapRes.getString("status"))
        assertEquals("Click · Chrome", emittedBoxes.last().single().label)

        val typeRes = LivePhoneTools.execute(
            call = LiveFunctionCall("ty1", "type_text", JSONObject().put("text", "weather").put("element", 1)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintBoxes = { emittedBoxes += it },
        )
        assertEquals("hint_shown", typeRes.getString("status"))
        assertTrue(emittedBoxes.last().single().label.startsWith("Type · weather"))

        val swipeRes = LivePhoneTools.execute(
            call = LiveFunctionCall("s1", "swipe", JSONObject().put("direction", "down")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintSwipe = { _, _, _, _, lbl -> emittedSwipes += lbl },
        )
        assertEquals("hint_shown", swipeRes.getString("status"))
        assertEquals(listOf("Slide · down"), emittedSwipes)

        val homeRes = LivePhoneTools.execute(
            call = LiveFunctionCall("hm1", "home", JSONObject()),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintBoxes = { emittedBoxes += it },
        )
        assertEquals("hint_shown", homeRes.getString("status"))
        assertEquals("Click · Home", emittedBoxes.last().single().label)

        assertTrue("Hint mode must never perform phone actions", phone.performed.isEmpty())
    }

    @Test
    fun `ACT mode search auto-submits, retries submit if first check unchanged, and verifies twice`() = runTest {
        val phone = RecordingPhoneControl(
            currentObs = sampleObservation,
            afterSubmitObs = searchResultsObservation,
            submitSucceedsOnAttempt = 2,
        )

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall(
                "sr1",
                "type_text",
                JSONObject()
                    .put("text", "today's weather")
                    .put("element", 1),
            ),
            phone = phone,
            requireConfirmation = true,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false }, // Search must NOT require human confirmation!
        )

        assertEquals("typed_and_submitted", res.getString("status"))
        assertTrue(res.getBoolean("submitted"))
        assertEquals(2, phone.submitCalls)
        val verification = res.getJSONObject("verification")
        assertEquals(2, verification.getInt("checksCompleted"))
        assertTrue(verification.getBoolean("check1Passed"))
        assertTrue(verification.getBoolean("check2Passed"))
        assertTrue(verification.getBoolean("verified"))
    }

    @Test
    fun `RiskGate never blocks Enter on search box or home screen with Messages icon`() {
        assertNull(RiskGate.risk(Action.Enter, sampleObservation))
        val messagingObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "TextField",
                    label = "Text message",
                    identifier = "compose_message_text",
                    x = 40.0,
                    y = 2000.0,
                    width = 800.0,
                    height = 120.0,
                    isEditable = true,
                    isFocused = true,
                    packageName = "com.google.android.apps.messaging",
                )
            ),
            appPackage = "com.google.android.apps.messaging",
        )
        assertNotNull(RiskGate.risk(Action.Enter, messagingObs))
    }

    @Test
    fun `ACT mode tap calls phone perform and reports 2 verification checks`() = runTest {
        val phone = RecordingPhoneControl(sampleObservation, afterSubmitObs = searchResultsObservation)

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("a1", "tap", JSONObject().put("element", 2)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = sampleObservation,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("tapped", res.getString("status"))
        assertEquals(listOf(Action.Tap(2)), phone.performed)
        assertEquals(2, res.getJSONObject("verification").getInt("checksCompleted"))
    }
}
