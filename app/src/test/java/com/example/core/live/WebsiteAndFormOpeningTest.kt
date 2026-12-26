package com.example.core.live

import com.example.core.protocol.Action
import com.example.core.protocol.AppWebFallback
import com.example.core.protocol.Observation
import com.example.core.protocol.OpenAppOutcome
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import kotlinx.coroutines.test.runTest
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
class WebsiteAndFormOpeningTest {

    @Test
    fun `jee mains form resolves to official NTA portal HTTPS URL`() {
        val target = AppWebFallback.fallbackFor("jee mains form")
        assertNotNull(target)
        assertEquals("https://jeemain.nta.nic.in", target!!.url)

        val naturalPhrase = AppWebFallback.fallbackFor("apply jee mains form for me")
        assertNotNull(naturalPhrase)
        assertEquals("https://jeemain.nta.nic.in", naturalPhrase!!.url)
    }

    @Test
    fun `generic ai website resolves to chatgpt and is explicit web request`() {
        assertTrue(AppWebFallback.isExplicitWebRequest("ai website"))
        assertTrue(AppWebFallback.isWebsiteLikeRequest("open a ai website"))
        val target = AppWebFallback.fallbackFor("ai website")
        assertNotNull(target)
        assertEquals("https://chatgpt.com", target!!.url)
    }

    @Test
    fun `browser name with query resolves to real HTTPS search or portal instead of bare chrome`() {
        val knownPortal = AppWebFallback.fallbackFor("Chrome", query = "jee mains official")
        assertNotNull(knownPortal)
        assertEquals("https://jeemain.nta.nic.in", knownPortal!!.url)

        val search = AppWebFallback.fallbackFor("Chrome", query = "python tutorials")
        assertNotNull(search)
        assertTrue(search!!.url.startsWith("https://www.google.com/search?q="))

        val direct = AppWebFallback.fallbackFor("Chrome", query = "https://jeemain.nta.nic.in")
        assertNotNull(direct)
        assertEquals("https://jeemain.nta.nic.in", direct!!.url)
    }

    @Test
    fun `sanitizeHttpsUrl accepts valid https and bare domains and rejects unsafe schemes`() {
        assertEquals("https://jeemain.nta.nic.in", AppWebFallback.sanitizeHttpsUrl("https://jeemain.nta.nic.in"))
        assertEquals("https://chatgpt.com", AppWebFallback.sanitizeHttpsUrl("chatgpt.com"))

        assertNull(AppWebFallback.sanitizeHttpsUrl("javascript:alert(1)"))
        assertNull(AppWebFallback.sanitizeHttpsUrl("file:///etc/passwd"))
        assertNull(AppWebFallback.sanitizeHttpsUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(AppWebFallback.sanitizeHttpsUrl("content://com.example/secret"))
        assertNull(AppWebFallback.sanitizeHttpsUrl("http://insecure.example.com"))
        assertNull(AppWebFallback.sanitizeHttpsUrl("https://bad host.com"))
    }

    @Test
    fun `open_url tool launches valid https link and rejects unsafe schemes`() = runTest {
        val phone = RecordingPhoneControl()
        val result = LivePhoneTools.execute(
            call = LiveFunctionCall(
                id = "c1",
                name = "open_url",
                args = JSONObject()
                    .put("url", "https://jeemain.nta.nic.in")
                    .put("label", "JEE Main Official Portal"),
            ),
            phone = phone,
            requireConfirmation = false,
            lastObservation = launcherObservation(),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )

        assertEquals("opened_url", result.getString("status"))
        assertTrue(result.getBoolean("websiteLoaded"))
        assertFalse(result.getBoolean("bareBrowserOpened"))
        assertEquals("https://jeemain.nta.nic.in", result.getString("url"))
        assertEquals("https://jeemain.nta.nic.in", phone.lastOpenedUrl)

        val blocked = LivePhoneTools.execute(
            call = LiveFunctionCall(
                id = "c2",
                name = "open_url",
                args = JSONObject().put("url", "javascript:alert(1)"),
            ),
            phone = phone,
            requireConfirmation = false,
            lastObservation = launcherObservation(),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )

        assertEquals("error", blocked.getString("status"))
        assertTrue(blocked.getString("error").contains("unsafe", ignoreCase = true))
        assertEquals("https://jeemain.nta.nic.in", phone.lastOpenedUrl)
    }

    @Test
    fun `open_app with bare Chrome flags bareBrowserOpened true and websiteLoaded false`() = runTest {
        val phone = RecordingPhoneControl()
        val result = LivePhoneTools.execute(
            call = LiveFunctionCall(
                id = "c3",
                name = "open_app",
                args = JSONObject().put("app", "Chrome"),
            ),
            phone = phone,
            requireConfirmation = false,
            lastObservation = launcherObservation(),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )

        assertEquals("opened", result.getString("status"))
        assertTrue(result.getBoolean("bareBrowserOpened"))
        assertFalse(result.getBoolean("websiteLoaded"))
        assertTrue(result.getString("note").contains("open_url"))
    }

    @Test
    fun `form refusal nudge catches dead-end sensitive info refusal`() {
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeFormRefusal(
                userCommand = "apply jee mains form for me",
                assistantReply = "I cannot fill out that application, as it requires sensitive information.",
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeFormRefusal(
                userCommand = "what is the weather today",
                assistantReply = "It is sunny.",
            )
        )
    }

    @Test
    fun `bare browser fake-done nudge triggers only when bareBrowserOnly is true`() {
        assertTrue(
            GeminiLiveSessionRunner.shouldNudgeBareBrowserClaim(
                userCommand = "open a ai website",
                assistantReply = "I've opened the website for you. You can proceed",
                bareBrowserOnly = true,
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeBareBrowserClaim(
                userCommand = "open a ai website",
                assistantReply = "I've opened the website for you. You can proceed",
                bareBrowserOnly = false,
            )
        )
        assertFalse(
            GeminiLiveSessionRunner.shouldNudgeBareBrowserClaim(
                userCommand = "open chrome",
                assistantReply = "I've opened the website for you. You can proceed",
                bareBrowserOnly = true,
            )
        )
    }

    @Test
    fun `request_form_data blocks asking until a real non-address-bar textbox appears on screen`() = runTest {
        val phone = RecordingPhoneControl()
        val landingWithUrlBar = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "TextField",
                    label = "Search or type URL",
                    identifier = "url_bar",
                    x = 120.0,
                    y = 80.0,
                    width = 700.0,
                    height = 90.0,
                    isEditable = true,
                    packageName = "com.android.chrome",
                ),
                ScreenElement(
                    index = 2,
                    kind = "Button",
                    label = "New Registration",
                    identifier = "reg_btn",
                    x = 200.0,
                    y = 600.0,
                    width = 400.0,
                    height = 100.0,
                    isClickable = true,
                    packageName = "com.android.chrome",
                ),
            ),
            appPackage = "com.android.chrome",
        )
        val formWithTextbox = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "TextField",
                    label = "Candidate Name",
                    identifier = "candidate_name",
                    x = 100.0,
                    y = 500.0,
                    width = 800.0,
                    height = 100.0,
                    isEditable = true,
                    packageName = "com.android.chrome",
                ),
            ),
            appPackage = "com.android.chrome",
        )

        val args = JSONObject()
            .put("title", "JEE Main Registration")
            .put("missing_fields", org.json.JSONArray(listOf("Candidate Name")))
            .put("question", "What is your full name?")

        val deniedOnLanding = LivePhoneTools.execute(
            call = LiveFunctionCall("f1", "request_form_data", args),
            phone = phone,
            requireConfirmation = false,
            lastObservation = landingWithUrlBar,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("no_textbox_on_screen", deniedOnLanding.getString("status"))
        assertFalse(deniedOnLanding.getBoolean("hasFormTextbox"))

        val allowedOnForm = LivePhoneTools.execute(
            call = LiveFunctionCall("f2", "request_form_data", args),
            phone = phone,
            requireConfirmation = false,
            lastObservation = formWithTextbox,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("awaiting_user_input", allowedOnForm.getString("status"))
        assertTrue(allowedOnForm.getBoolean("hasFormTextbox"))
    }

    private fun launcherObservation() = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 0,
                kind = "Button",
                label = "Chrome",
                identifier = "chrome_icon",
                x = 100.0,
                y = 200.0,
                width = 120.0,
                height = 120.0,
                isClickable = true,
            )
        ),
        appPackage = "com.android.launcher",
    )

    private class RecordingPhoneControl : PhoneControl {
        var lastOpenedUrl: String? = null
        private var currentPackage: String = "com.android.launcher"

        override suspend fun observe(includeImage: Boolean): Observation = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = emptyList(),
            appPackage = currentPackage,
        )

        override suspend fun perform(action: Action, decidedFrom: Observation) {
            if (action is Action.Open) {
                currentPackage = "com.android.chrome"
            }
        }

        override suspend fun openAppWithFallback(
            appName: String,
            decidedFrom: Observation,
            query: String,
            forceWeb: Boolean,
        ): OpenAppOutcome {
            currentPackage = "com.android.chrome"
            return OpenAppOutcome(openedName = appName, usedWebFallback = false)
        }

        override suspend fun openUrl(
            url: String,
            decidedFrom: Observation,
            label: String,
        ): OpenAppOutcome {
            lastOpenedUrl = url
            currentPackage = "com.android.chrome"
            return OpenAppOutcome(
                openedName = label.ifBlank { url },
                usedWebFallback = true,
                webUrl = url,
            )
        }
    }
}
