package com.example.core.protocol

import androidx.test.core.app.ApplicationProvider
import com.example.core.live.ApiAssistantRequest
import com.example.core.live.ApiAssistantResult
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
class ExternalAssistantRoutingTest {

    @Before
    fun setUp() {
        ExternalAiBridge.clearHelpSession()
    }

    @After
    fun tearDown() {
        ExternalAiBridge.clearHelpSession()
    }

    @Test
    fun `classifyFeature categorizes coding reasoning language image research summarize analyze and general accurately`() {
        assertEquals(
            AssistantFeature.SUMMARIZE,
            ExternalAssistantPrefs.classifyFeature("Summarize this YouTube video", isScreenshot = false, isYouTube = true),
        )
        assertEquals(
            AssistantFeature.SUMMARIZE,
            ExternalAssistantPrefs.classifyFeature("Give me a quick recap of this article", isScreenshot = false, isYouTube = false),
        )
        assertEquals(
            AssistantFeature.CODING,
            ExternalAssistantPrefs.classifyFeature("Fix this Kotlin stack trace and SQL query", isScreenshot = false, isYouTube = false),
        )
        assertEquals(
            AssistantFeature.REASONING,
            ExternalAssistantPrefs.classifyFeature("Solve this logic puzzle step by step", isScreenshot = false, isYouTube = false),
        )
        assertEquals(
            AssistantFeature.LANGUAGE,
            ExternalAssistantPrefs.classifyFeature("Translate this paragraph into Spanish with natural grammar", isScreenshot = false, isYouTube = false),
        )
        assertEquals(
            AssistantFeature.IMAGE,
            ExternalAssistantPrefs.classifyFeature("What is shown in this chart image?", isScreenshot = true, isYouTube = false),
        )
        assertEquals(
            AssistantFeature.RESEARCH,
            ExternalAssistantPrefs.classifyFeature("Give me a deep dive documentation overview of HTTP/3", isScreenshot = false, isYouTube = false),
        )
        assertEquals(
            AssistantFeature.ANALYZE,
            ExternalAssistantPrefs.classifyFeature("Explain what is wrong here", isScreenshot = true, isYouTube = false),
        )
        assertEquals(
            AssistantFeature.ANALYZE,
            ExternalAssistantPrefs.classifyFeature("Analyze this website page", isScreenshot = false, isYouTube = false),
        )
        assertNull(
            ExternalAssistantPrefs.classifyFeature("What is the formula for compound interest?", isScreenshot = false, isYouTube = false),
        )
        assertNull(
            ExternalAssistantPrefs.classifyFeature("Help me with this", isScreenshot = false, isYouTube = false, explicitCategory = "general"),
        )
        assertEquals(
            AssistantFeature.CODING,
            ExternalAssistantPrefs.classifyFeature("Help me with this", isScreenshot = false, isYouTube = false, explicitCategory = "coding"),
        )
    }

    @Test
    fun `ExternalAssistantPrefs persists API and App assistant preferences and per-feature overrides`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val saved = ExternalAssistantPrefs.update(context) { cur ->
            cur.copy(
                preferredApiAssistant = ApiAssistantOption.OPEN_ROUTER,
                preferredAppAssistant = "Gemini",
                askApiFirst = true,
            )
                .withFeatureEnabled(AssistantFeature.SUMMARIZE, true)
                .withFeatureRoute(AssistantFeature.SUMMARIZE, FeatureRouteMode.API_FIRST)
                .withFeatureEnabled(AssistantFeature.ANALYZE, false)
                .withFeatureRoute(AssistantFeature.ANALYZE, FeatureRouteMode.APP_ONLY)
                .withFeatureRoute(AssistantFeature.RESEARCH, FeatureRouteMode.ASK_CHOICE)
                .withFeatureApiOverride(AssistantFeature.CODING, ApiAssistantOption.CUSTOM_PROVIDER)
                .withFeatureAppOverride(AssistantFeature.CODING, "Claude")
                .withFeatureApiOverride(AssistantFeature.IMAGE, ApiAssistantOption.GEMINI_KEY)
        }
        val reloaded = ExternalAssistantPrefs.load(context)
        assertEquals(saved, reloaded)
        assertEquals(ApiAssistantOption.OPEN_ROUTER, reloaded.preferredApiAssistant)
        assertEquals("Gemini", reloaded.preferredAppAssistant)
        assertFalse(reloaded.isFeatureEnabled(AssistantFeature.ANALYZE))
        assertEquals(FeatureRouteMode.ASK_CHOICE, reloaded.routeFor(AssistantFeature.RESEARCH))
        assertEquals(ApiAssistantOption.CUSTOM_PROVIDER, reloaded.effectiveApiFor(AssistantFeature.CODING))
        assertEquals("Claude", reloaded.effectivePreferredApp("auto", AssistantFeature.CODING))
        assertEquals(ApiAssistantOption.GEMINI_KEY, reloaded.effectiveApiFor(AssistantFeature.IMAGE))
        assertNull(reloaded.apiOverrideFor(AssistantFeature.LANGUAGE))
        assertEquals(ApiAssistantOption.OPEN_ROUTER, reloaded.effectiveApiFor(AssistantFeature.LANGUAGE))
        assertNull(reloaded.modelOverrideFor(null))
    }

    @Test
    fun `ask_other_ai answers directly via API assistant first without opening ChatGPT or external apps`() = runBlocking {
        val ytObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "StaticText", "Kotlin Architecture Overview", "video_title", 40.0, 720.0, 960.0, 90.0),
            ),
            appPackage = "com.google.android.youtube",
        )
        val launchedApps = mutableListOf<String>()
        var apiCalled = 0
        var capturedRequest: ApiAssistantRequest? = null

        val phone = object : PhoneControl {
            override fun installedAiAgents(): List<String> = listOf("ChatGPT", "Gemini", "Perplexity")
            override suspend fun openAppWithFallback(name: String, decidedFrom: Observation, query: String, forceWeb: Boolean): OpenAppOutcome {
                launchedApps += name
                return OpenAppOutcome(openedName = name, usedWebFallback = forceWeb)
            }
            override suspend fun observe(includeImage: Boolean): Observation = ytObs
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }

        val settings = ExternalAssistantSettings(
            preferredApiAssistant = ApiAssistantOption.GEMINI_KEY,
            preferredAppAssistant = "Gemini",
            askApiFirst = true,
        )
            .withFeatureEnabled(AssistantFeature.SUMMARIZE, true)
            .withFeatureRoute(AssistantFeature.SUMMARIZE, FeatureRouteMode.API_FIRST)

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("api1", "ask_other_ai", JSONObject().put("question", "Summarize this video")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = ytObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            rawUserUtterance = "summarize this yt video",
            externalAssistantSettings = settings,
            onAskApiAssistant = { req ->
                apiCalled++
                capturedRequest = req
                ApiAssistantResult.Answered(
                    providerOption = ApiAssistantOption.GEMINI_KEY,
                    providerLabel = "Gemini API",
                    answerText = "This video covers layered ViewModel and Repository architecture in Kotlin.",
                )
            },
        )

        assertEquals(1, apiCalled)
        assertEquals(AssistantFeature.SUMMARIZE, capturedRequest?.feature)
        assertTrue("Expected no external app launch when API answered: $launchedApps", launchedApps.isEmpty())
        assertEquals("answered_by_api", res.getString("status"))
        assertTrue(res.getBoolean("usedApiAssistant"))
        assertEquals("Gemini API", res.getString("agentUsed"))
        assertTrue(res.getString("answer").contains("Kotlin"))
    }

    @Test
    fun `ask_other_ai uses per-feature API override and falls back to per-feature App AI when API fails`() = runBlocking {
        val ideObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "StaticText", "NullPointerException on line 42", "error_log", 40.0, 200.0, 900.0, 90.0),
            ),
            appPackage = "com.termux",
        )
        val claudeObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "EditText", "Reply to Claude", "prompt_input", 100.0, 2000.0, 700.0, 120.0, isEditable = true, isFocused = true),
            ),
            appPackage = "com.anthropic.claude",
        )
        var currentObs = ideObs
        val openedApps = mutableListOf<String>()
        var observedEffectiveApi: ApiAssistantOption? = null

        val phone = object : PhoneControl {
            override fun installedAiAgents(): List<String> = listOf("ChatGPT", "Claude", "Gemini")
            override suspend fun openAppWithFallback(name: String, decidedFrom: Observation, query: String, forceWeb: Boolean): OpenAppOutcome {
                openedApps += name
                currentObs = claudeObs
                return OpenAppOutcome(openedName = name, usedWebFallback = forceWeb)
            }
            override suspend fun observe(includeImage: Boolean): Observation = currentObs
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            override suspend fun submitActiveInput(expectedText: String): Boolean = true
        }

        val settings = ExternalAssistantSettings(
            preferredApiAssistant = ApiAssistantOption.OPEN_ROUTER,
            preferredAppAssistant = "Perplexity",
            askApiFirst = true,
        )
            .withFeatureApiOverride(AssistantFeature.CODING, ApiAssistantOption.CUSTOM_PROVIDER)
            .withFeatureAppOverride(AssistantFeature.CODING, "Claude")

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("fb_code", "ask_other_ai", JSONObject().put("question", "Debug this Python stack trace")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = ideObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            externalAssistantSettings = settings,
            onAskApiAssistant = { req ->
                observedEffectiveApi = req.settings.effectiveApiFor(req.feature)
                ApiAssistantResult.FailedOrUnconfigured("Custom API server timed out.")
            },
        )

        assertEquals(ApiAssistantOption.CUSTOM_PROVIDER, observedEffectiveApi)
        assertEquals(listOf("Claude"), openedApps)
        assertEquals("asked_external_ai", res.getString("status"))
        assertEquals("Claude", res.getString("agentUsed"))
        assertEquals("coding", res.getString("feature"))
        assertEquals("Custom API server timed out.", res.getString("apiFallbackReason"))
    }

    @Test
    fun `disabled feature returns feature_disabled and APP_ONLY bypasses API to selected app`() = runBlocking {
        val pageObs = Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(ScreenElement(1, "StaticText", "Test Screen", "txt", 10.0, 20.0, 300.0, 60.0)),
            appPackage = "com.example.browser",
        )
        val phone = object : PhoneControl {
            override fun installedAiAgents(): List<String> = listOf("ChatGPT", "Gemini")
            override suspend fun openAppWithFallback(name: String, decidedFrom: Observation, query: String, forceWeb: Boolean) =
                OpenAppOutcome(openedName = name, usedWebFallback = forceWeb)
            override suspend fun observe(includeImage: Boolean): Observation = pageObs
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }

        val disabledSettings = ExternalAssistantSettings()
            .withFeatureEnabled(AssistantFeature.SUMMARIZE, false)
        val disabledRes = LivePhoneTools.execute(
            call = LiveFunctionCall("d1", "ask_other_ai", JSONObject().put("question", "Summarize this article")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = pageObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            externalAssistantSettings = disabledSettings,
            onAskApiAssistant = { error("Should not call API when feature disabled") },
        )
        assertEquals("feature_disabled", disabledRes.getString("status"))

        var apiInvoked = false
        val appOnlySettings = ExternalAssistantSettings(preferredAppAssistant = "Gemini")
            .withFeatureEnabled(AssistantFeature.LANGUAGE, true)
            .withFeatureRoute(AssistantFeature.LANGUAGE, FeatureRouteMode.APP_ONLY)
        val appOnlyRes = LivePhoneTools.execute(
            call = LiveFunctionCall("d2", "ask_other_ai", JSONObject().put("question", "Translate this sentence to French")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = pageObs,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            externalAssistantSettings = appOnlySettings,
            onAskApiAssistant = {
                apiInvoked = true
                ApiAssistantResult.Answered(ApiAssistantOption.GEMINI_KEY, "Gemini API", "Bonjour")
            },
        )
        assertFalse(apiInvoked)
        assertEquals("Gemini", appOnlyRes.getString("agentUsed"))
        assertEquals("language", appOnlyRes.getString("feature"))
    }
}
