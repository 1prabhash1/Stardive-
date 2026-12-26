package com.example.core.protocol

import android.content.Intent
import android.net.Uri
import com.example.core.live.LiveFunctionCall
import com.example.core.live.LivePhoneTools
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExternalAiUrlAndFallbackTest {

    @Before
    fun setUp() {
        ExternalAiBridge.clearHelpSession()
    }

    @After
    fun tearDown() {
        ExternalAiBridge.clearHelpSession()
    }

    @Test
    fun `extractVisibleUrl grabs browser address bar URL, upgrades to https, and strips secrets`() {
        val chromeObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "EditText",
                    label = "example.com/docs?page=2&token=secret123&api_key=xyz",
                    identifier = "com.android.chrome:id/url_bar",
                    x = 120.0,
                    y = 90.0,
                    width = 760.0,
                    height = 100.0,
                    isEditable = true,
                    packageName = "com.android.chrome",
                ),
            ),
            appPackage = "com.android.chrome",
        )
        assertEquals(
            "https://example.com/docs?page=2",
            ExternalAiBridge.extractVisibleUrl(chromeObs),
        )

        val placeholderObs = chromeObs.copy(
            elements = listOf(
                chromeObs.elements.first().copy(label = "Search or type web address")
            )
        )
        assertNull(ExternalAiBridge.extractVisibleUrl(placeholderObs))
        assertNull(ExternalAiBridge.normalizeWebsiteUrl("javascript:alert(1)"))
        assertNull(ExternalAiBridge.normalizeWebsiteUrl("chrome://settings"))
        assertNull(ExternalAiBridge.normalizeWebsiteUrl("file:///sdcard/secret.txt"))
    }

    @Test
    fun `composeHelpPrompt includes website URL without duplicating or truncating it`() {
        val prompt = ExternalAiBridge.composeHelpPrompt(
            question = "Analyze this screenshot",
            url = "https://jeemain.nta.nic.in/registration",
        )
        assertTrue(prompt.contains("Analyze this screenshot"))
        assertTrue(prompt.contains("Website URL: https://jeemain.nta.nic.in/registration"))

        val alreadyHasUrl = ExternalAiBridge.composeHelpPrompt(
            question = "Analyze https://jeemain.nta.nic.in/registration",
            url = "https://jeemain.nta.nic.in/registration",
        )
        assertEquals("Analyze https://jeemain.nta.nic.in/registration", alreadyHasUrl)

        val longQuestion = "Explain this page in detail. ".repeat(40)
        val trimmed = ExternalAiBridge.composeHelpPrompt(longQuestion, "https://openai.com/blog")
        assertTrue(trimmed.endsWith("Website URL: https://openai.com/blog"))
        assertTrue(trimmed.length <= 600)
    }

    @Test
    fun `resolveTargetAgent rotates through installed AI apps then falls back to web AI`() {
        val installed = listOf("ChatGPT", "Claude")
        assertEquals("ChatGPT" to false, ExternalAiBridge.resolveTargetAgent("auto", installed))
        assertEquals(
            "Claude" to false,
            ExternalAiBridge.resolveTargetAgent("auto", installed, excluded = setOf("ChatGPT")),
        )
        val webFallback = ExternalAiBridge.resolveTargetAgent("auto", installed, excluded = setOf("ChatGPT", "Claude"))
        assertTrue("Expected web fallback when all installed AIs tried: $webFallback", webFallback.second)
        assertFalse(webFallback.first.equals("ChatGPT Web", ignoreCase = true))
        assertFalse(webFallback.first.equals("Claude Web", ignoreCase = true))
        assertTrue(ExternalAiBridge.webAiUrlFor("ChatGPT Web", "analyze https://example.com").startsWith("https://chatgpt.com/?q="))
    }

    @Test
    fun `ask_other_ai includes browser URL and try_next switches ChatGPT to Claude to Web AI`() = runBlocking {
        val chromeObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "EditText",
                    label = "https://news.ycombinator.com/item?id=42",
                    identifier = "com.android.chrome:id/url_bar",
                    x = 120.0,
                    y = 90.0,
                    width = 760.0,
                    height = 100.0,
                    isEditable = true,
                    packageName = "com.android.chrome",
                ),
            ),
            appPackage = "com.android.chrome",
        )
        val aiObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "EditText", "Message", "prompt_input", 100.0, 2000.0, 700.0, 120.0, isEditable = true, isFocused = true),
                ScreenElement(2, "Button", "Send", "send_btn", 900.0, 2000.0, 120.0, 120.0, isClickable = true),
            ),
            appPackage = "com.openai.chatgpt",
        )
        var currentObs = chromeObs
        val openedAgents = mutableListOf<String>()
        val typedPrompts = mutableListOf<String>()

        val phone = object : PhoneControl {
            override fun installedAiAgents(): List<String> = listOf("ChatGPT", "Claude")
            override suspend fun openAppWithFallback(name: String, decidedFrom: Observation, query: String, forceWeb: Boolean): OpenAppOutcome {
                openedAgents += name
                currentObs = aiObs.copy(appPackage = if (forceWeb) "com.android.chrome" else "com.ai.app")
                return OpenAppOutcome(openedName = name, usedWebFallback = forceWeb)
            }
            override suspend fun observe(includeImage: Boolean): Observation = currentObs
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                if (action is Action.Type) typedPrompts += action.text
            }
            override suspend fun submitActiveInput(expectedText: String): Boolean = true
        }

        // 1st attempt: ChatGPT gets both the question and the website URL.
        val first = LivePhoneTools.execute(
            call = LiveFunctionCall("a1", "ask_other_ai", JSONObject().put("question", "Analyze this website")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = chromeObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("ChatGPT", first.getString("agentUsed"))
        assertEquals("https://news.ycombinator.com/item?id=42", first.getString("sourceUrl"))
        assertEquals("Claude", first.getString("nextAgent"))
        assertFalse(first.getBoolean("nextAgentIsWeb"))
        assertTrue(typedPrompts.last().contains("Website URL: https://news.ycombinator.com/item?id=42"))

        // 2nd attempt: user says response wasn't good -> try_next=true routes to Claude with the SAME URL.
        val second = LivePhoneTools.execute(
            call = LiveFunctionCall("a2", "ask_other_ai", JSONObject().put("question", "").put("try_next", true)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = aiObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("Claude", second.getString("agentUsed"))
        assertEquals("https://news.ycombinator.com/item?id=42", second.getString("sourceUrl"))
        assertTrue(second.getBoolean("nextAgentIsWeb"))
        assertTrue(typedPrompts.last().contains("Website URL: https://news.ycombinator.com/item?id=42"))

        // 3rd attempt: no extra installed AI remains -> falls back to Web AI while keeping the URL.
        val third = LivePhoneTools.execute(
            call = LiveFunctionCall("a3", "ask_other_ai", JSONObject().put("question", "").put("try_next", true)),
            phone = phone,
            requireConfirmation = false,
            lastObservation = aiObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertTrue(third.getBoolean("usedWebFallback"))
        assertTrue(third.getString("agentUsed").endsWith("Web"))
        assertEquals("https://news.ycombinator.com/item?id=42", third.getString("sourceUrl"))
        assertTrue(typedPrompts.last().contains("Website URL: https://news.ycombinator.com/item?id=42"))
    }

    @Test
    fun `ask_other_ai_screenshot forwards visible browser URL to custom tool handler`() = runBlocking {
        val chromeObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(
                    index = 1,
                    kind = "EditText",
                    label = "docs.kotlinlang.org/docs/home.html",
                    identifier = "com.android.chrome:id/url_bar",
                    x = 120.0,
                    y = 90.0,
                    width = 760.0,
                    height = 100.0,
                    isEditable = true,
                    packageName = "com.android.chrome",
                ),
            ),
            appPackage = "com.android.chrome",
        )
        var capturedArgs: JSONObject? = null
        val dummyPhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = chromeObs
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }
        LivePhoneTools.execute(
            call = LiveFunctionCall("s1", "ask_other_ai_screenshot", JSONObject().put("question", "Analyze this website")),
            phone = dummyPhone,
            requireConfirmation = false,
            lastObservation = chromeObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            onCustomTool = { _, args ->
                capturedArgs = args
                JSONObject().put("status", "shared_screenshot")
            },
        )
        assertEquals("https://docs.kotlinlang.org/docs/home.html", capturedArgs?.optString("url"))

        val shareIntent = ExternalAiScreenshotSharer.buildImageShareIntent(
            uri = Uri.parse("content://example/shot.jpg"),
            plainQuestion = ExternalAiBridge.composeHelpPrompt("Analyze this website", "https://docs.kotlinlang.org/docs/home.html"),
            targetPackage = "com.openai.chatgpt",
        )
        assertEquals(Intent.ACTION_SEND, shareIntent.action)
        assertTrue(shareIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().contains("Website URL: https://docs.kotlinlang.org/docs/home.html"))
    }
}
