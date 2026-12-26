package com.example.core.live

import com.example.core.protocol.Action
import com.example.core.protocol.AppWebFallback
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.OpenAppOutcome
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenHintBox
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppWebFallbackTest {

    private val launcherWithChrome = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 1,
                kind = "Button",
                label = "Chrome",
                identifier = "com.android.launcher:id/icon_chrome",
                x = 200.0,
                y = 1800.0,
                width = 180.0,
                height = 180.0,
                isClickable = true,
                packageName = "com.android.launcher",
            ),
        ),
        appPackage = "com.android.launcher",
    )

    private val chromeWhatsappWeb = Observation(
        jpegBytes = null,
        width = 1080.0,
        height = 2400.0,
        elements = listOf(
            ScreenElement(
                index = 1,
                kind = "StaticText",
                label = "WhatsApp Web",
                identifier = "wa_web",
                x = 40.0,
                y = 240.0,
                width = 960.0,
                height = 120.0,
                packageName = "com.android.chrome",
            ),
        ),
        appPackage = "com.android.chrome",
    )

    @Test
    fun `AppWebFallback resolves WhatsApp and WhatsApp Web plus package aliases`() {
        val wa = AppWebFallback.fallbackFor("WhatsApp")
        assertEquals("https://web.whatsapp.com", wa?.url)
        assertEquals("WhatsApp Web", wa?.displayName)

        val waWeb = AppWebFallback.fallbackFor("whatsapp web")
        assertEquals("https://web.whatsapp.com", waWeb?.url)
        assertTrue(AppWebFallback.isExplicitWebRequest("WhatsApp Web"))

        assertTrue("com.whatsapp" in AppWebFallback.knownPackagesFor("WhatsApp"))
        assertEquals("https://web.telegram.org", AppWebFallback.fallbackFor("Telegram")?.url)
        assertNull(AppWebFallback.fallbackFor("RandomUnknownAppXYZ"))
    }

    @Test
    fun `ACT mode open_app returns opened_web with URL and note when fallback runs`() = runTest {
        var obs = launcherWithChrome
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = obs
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
            override suspend fun openAppWithFallback(
                appName: String,
                decidedFrom: Observation,
                query: String,
                forceWeb: Boolean,
            ): OpenAppOutcome {
                obs = chromeWhatsappWeb
                return OpenAppOutcome(
                    openedName = "WhatsApp Web",
                    usedWebFallback = true,
                    webUrl = "https://web.whatsapp.com",
                    note = "Enable Desktop site if prompted.",
                )
            }
        }

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("wa1", "open_app", JSONObject().put("app", "WhatsApp")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = launcherWithChrome,
            interactionMode = InteractionMode.ACT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
        )

        assertEquals("opened_web", res.getString("status"))
        assertEquals("WhatsApp Web", res.getString("app"))
        assertTrue(res.getBoolean("usedWebFallback"))
        assertEquals("https://web.whatsapp.com", res.getString("url"))
        assertTrue(res.getJSONObject("verification").getBoolean("verified"))
    }

    @Test
    fun `HINT mode circles Chrome when WhatsApp icon is missing`() = runTest {
        val boxes = mutableListOf<List<ScreenHintBox>>()
        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = launcherWithChrome
            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit
        }

        val res = LivePhoneTools.execute(
            call = LiveFunctionCall("wa_h1", "open_app", JSONObject().put("app", "WhatsApp")),
            phone = phone,
            requireConfirmation = true,
            lastObservation = launcherWithChrome,
            interactionMode = InteractionMode.HINT,
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { false },
            onHintBoxes = { boxes += it },
        )

        assertEquals("hint_shown", res.getString("status"))
        assertTrue(res.getBoolean("circled"))
        assertTrue(res.getBoolean("usedWebFallback"))
        assertEquals("https://web.whatsapp.com", res.getString("url"))
        assertEquals("Click · Chrome (Web)", boxes.single().single().label)
    }
}
