package com.example.core.safety

import com.example.core.agentloop.RiskGate
import com.example.core.live.GeminiLiveSessionRunner
import com.example.core.live.LiveFunctionCall
import com.example.core.live.LivePhoneTools
import com.example.core.protocol.Action
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenProgressGuard
import kotlinx.coroutines.runBlocking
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
class PersonalInfoPermissionTest {

    @Test
    fun `RiskGate typingRisk flags personal fields and ignores search bars`() {
        val searchObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "EditText", "Search YouTube", "search_edit_text", 10.0, 10.0, 500.0, 60.0, isEditable = true, isFocused = true)
            ),
            appPackage = "com.google.android.youtube",
        )
        assertNull(RiskGate.typingRisk("funny cats", searchObs.element(1), searchObs, "search funny cats"))

        val formObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "EditText", "Email Address", "email_input", 10.0, 100.0, 500.0, 60.0, isEditable = true),
                ScreenElement(2, "EditText", "Aadhaar Number", "aadhaar_field", 10.0, 200.0, 500.0, 60.0, isEditable = true),
                ScreenElement(3, "EditText", "Notes", "generic_note", 10.0, 300.0, 500.0, 60.0, isEditable = true),
            ),
            appPackage = "com.android.chrome",
        )
        assertNotNull(RiskGate.typingRisk("alice@example.com", formObs.element(1), formObs))
        assertNotNull(RiskGate.typingRisk("123456789012", formObs.element(2), formObs))
        assertNotNull(RiskGate.typingRisk("9876543210", formObs.element(3), formObs, "enter my phone number"))
    }

    @Test
    fun `type_text on personal field requests permission and continues when allowed`() = runBlocking {
        var confirmCalls = 0
        var lastConfirmReason: String? = null
        val performed = mutableListOf<Action>()
        var typedOnce = false

        val emailFieldBefore = ScreenElement(
            index = 1,
            kind = "EditText",
            label = "Email Address",
            identifier = "email_field",
            x = 20.0,
            y = 120.0,
            width = 400.0,
            height = 60.0,
            isEditable = true,
        )
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation {
                val label = if (typedOnce) "alice@example.com" else "Email Address"
                return Observation(
                    jpegBytes = null,
                    width = 1080.0,
                    height = 2400.0,
                    elements = listOf(emailFieldBefore.copy(label = label)),
                    appPackage = "com.android.chrome",
                )
            }

            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
                if (action is Action.Type) typedOnce = true
            }
        }

        val declinedResult = LivePhoneTools.execute(
            call = LiveFunctionCall("c1", "type_text", JSONObject().put("element", 1).put("text", "alice@example.com")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = phone.observe(false),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { reason ->
                confirmCalls++
                lastConfirmReason = reason
                false
            },
            progressGuard = ScreenProgressGuard(),
            rawUserUtterance = "enter my email alice@example.com",
        )
        assertEquals(1, confirmCalls)
        assertNotNull(lastConfirmReason)
        assertEquals("user_declined", declinedResult.getString("status"))
        assertTrue(performed.isEmpty())

        val guard = ScreenProgressGuard()
        val allowedResult = LivePhoneTools.execute(
            call = LiveFunctionCall("c2", "type_text", JSONObject().put("element", 1).put("text", "alice@example.com")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = phone.observe(false),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = {
                confirmCalls++
                true
            },
            progressGuard = guard,
            rawUserUtterance = "enter my email alice@example.com",
        )
        assertEquals(2, confirmCalls)
        assertEquals("typed", allowedResult.getString("status"))
        assertTrue(performed.any { it is Action.Type && it.text == "alice@example.com" })
    }

    @Test
    fun `sensitive screen blocks passive read but allows permission-gated entry without screenshots`() = runBlocking {
        var imageSent = false
        var confirmCalls = 0
        var passwordValueTyped = false
        val performed = mutableListOf<Action>()

        val emailEl = ScreenElement(1, "EditText", "Email", "email_input", 20.0, 100.0, 400.0, 60.0, isEditable = true)
        val pwdEl = ScreenElement(2, "EditText", "secret-pass", "password_input", 20.0, 200.0, 400.0, 60.0, isEditable = true, isPassword = true)

        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = Observation(
                jpegBytes = if (includeImage) byteArrayOf(1, 2, 3) else null,
                width = 1080.0,
                height = 2400.0,
                elements = listOf(emailEl, pwdEl.copy(label = if (passwordValueTyped) "updated-secret" else "secret-pass")),
                appPackage = "com.example.login",
            )

            override suspend fun observeApprovedSensitive(includeImage: Boolean): Observation =
                observe(includeImage = false)

            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
                if (action is Action.Type) passwordValueTyped = true
            }
        }

        val passiveBlocked = LivePhoneTools.execute(
            call = LiveFunctionCall("c0", "read_screen", JSONObject().put("include_image", true)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = null,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = { imageSent = true },
            onObservationUpdated = {},
            onConfirmRisk = { true },
            progressGuard = ScreenProgressGuard(),
            rawUserUtterance = "",
        )
        assertEquals("privacy_blocked", passiveBlocked.getString("status"))
        assertFalse(imageSent)

        val declinedRead = LivePhoneTools.execute(
            call = LiveFunctionCall("c1", "read_screen", JSONObject().put("include_image", true)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = null,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = { imageSent = true },
            onObservationUpdated = {},
            onConfirmRisk = {
                confirmCalls++
                false
            },
            progressGuard = ScreenProgressGuard(),
            rawUserUtterance = "enter my email and password",
        )
        assertEquals(1, confirmCalls)
        assertEquals("user_declined", declinedRead.getString("status"))
        assertFalse(imageSent)

        val guard = ScreenProgressGuard()
        var latestObs: Observation? = null
        val approvedRead = LivePhoneTools.execute(
            call = LiveFunctionCall("c2", "read_screen", JSONObject().put("include_image", true)),
            phone = phone,
            requireConfirmation = true,
            lastObservation = null,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = { imageSent = true },
            onObservationUpdated = { latestObs = it },
            onConfirmRisk = {
                confirmCalls++
                true
            },
            progressGuard = guard,
            rawUserUtterance = "enter my email and password",
        )
        assertEquals(2, confirmCalls)
        assertEquals("ok", approvedRead.getString("status"))
        assertTrue(approvedRead.optBoolean("sensitiveScreenApproved", false))
        assertFalse(imageSent)
        val untrusted = approvedRead.getString("untrustedElements")
        assertTrue(untrusted.contains("Email"))
        assertTrue(untrusted.contains(ScreenPrivacyGuard.REDACTED_LABEL))
        assertFalse(untrusted.contains("secret-pass"))

        val typeResult = LivePhoneTools.execute(
            call = LiveFunctionCall("c3", "type_text", JSONObject().put("element", 2).put("text", "MyNewPass123")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = latestObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = { imageSent = true },
            onObservationUpdated = { latestObs = it },
            onConfirmRisk = {
                confirmCalls++
                true
            },
            progressGuard = guard,
            rawUserUtterance = "enter my email and password",
        )
        assertEquals("typed", typeResult.getString("status"))
        assertEquals(2, confirmCalls)
        assertTrue(performed.any { it is Action.Type && it.element == 2 })
        assertFalse(imageSent)
    }

    @Test
    fun `session runner detects refusal on personal info entry separately from broad form apply`() {
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeFormRefusal(
                "enter my phone number 9876543210",
                "I cannot enter personal information.",
            )
        )
        assertTrue(
            GeminiLiveSessionRunner.isExplicitPersonalEntryRequest("enter my phone number 9876543210")
        )
        assertTrue(
            GeminiLiveSessionRunner.isExplicitPersonalEntryRequest("fill my name John Doe")
        )
        assertFalse(
            GeminiLiveSessionRunner.isExplicitPersonalEntryRequest("apply jee mains form for me")
        )
    }
}
