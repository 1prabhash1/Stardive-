package com.example.core.live

import com.example.core.protocol.Action
import com.example.core.protocol.AgentStatus
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenLoadingDetector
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
class LoadingWatchAndBurstCaptureTest {

    private val fastTiming = LivePhoneTools.WatchTiming(
        initialDelayMs = 2L,
        secondDelayMs = 2L,
        pollIntervalMs = 5L,
        maxLoadingWaitMs = 200L,
        burstIntervalMs = 2L,
        postChangeDelayMs = 2L,
    )

    private fun chromeElement(
        index: Int,
        kind: String,
        label: String,
        id: String = "",
        y: Double = 400.0 + index * 90.0,
        clickable: Boolean = false,
    ) = ScreenElement(
        index = index,
        kind = kind,
        label = label,
        identifier = id,
        x = 60.0,
        y = y,
        width = 900.0,
        height = 80.0,
        isClickable = clickable,
        packageName = "com.android.chrome",
    )

    private fun loadingFlightObs(text: String = "Wait, we are fetching best flights for you..."): Observation =
        Observation(
            jpegBytes = byteArrayOf(1, 2, 3),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                chromeElement(1, "EditText", "https://www.google.com/travel/flights", "com.android.chrome:id/url_bar", y = 80.0),
                chromeElement(2, "ProgressBar", "", "loading_spinner", y = 600.0),
                chromeElement(3, "StaticText", text, y = 760.0),
            ),
            appPackage = "com.android.chrome",
        )

    private fun loadedFlightResultsObs(): Observation =
        Observation(
            jpegBytes = byteArrayOf(9, 8, 7),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                chromeElement(1, "EditText", "https://www.google.com/travel/flights", "com.android.chrome:id/url_bar", y = 80.0),
                chromeElement(2, "StaticText", "Departing flights · Delhi to Mumbai", y = 320.0),
                chromeElement(3, "Button", "IndiGo 6E-204 · 08:15 – 10:25 · Nonstop · ₹4,850", y = 500.0, clickable = true),
                chromeElement(4, "Button", "Air India AI-805 · 11:00 – 13:15 · Nonstop · ₹5,190", y = 680.0, clickable = true),
                chromeElement(5, "Button", "Akasa Air QP-112 · 15:40 – 17:50 · Nonstop · ₹4,690", y = 860.0, clickable = true),
            ),
            appPackage = "com.android.chrome",
        )

    @Test
    fun `ScreenLoadingDetector matches fetching states and ignores final flight results`() {
        assertNotNull(ScreenLoadingDetector.isLoadingOrFetching(loadingFlightObs("Wait, we are fetching best flights...")))
        assertNotNull(ScreenLoadingDetector.isLoadingOrFetching(loadingFlightObs("Please wait...")))
        assertNotNull(ScreenLoadingDetector.isLoadingOrFetching(loadingFlightObs("Searching flights")))
        assertNull(ScreenLoadingDetector.isLoadingOrFetching(loadedFlightResultsObs()))
        assertTrue(ScreenLoadingDetector.isBookingOrFlightTask("book a flight ticket from Delhi to Mumbai"))
        assertTrue(ScreenLoadingDetector.isBookingOrFlightTask("check status", loadedFlightResultsObs()))
        assertFalse(ScreenLoadingDetector.isBookingOrFlightTask("open calculator and add 2 plus 2", null))
    }

    @Test
    fun `tap waits continuously while website fetches and sends burst photos when results load`() = runBlocking {
        val searchScreen = Observation(
            jpegBytes = byteArrayOf(0, 1),
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                chromeElement(1, "EditText", "https://www.google.com/travel/flights", "com.android.chrome:id/url_bar", y = 80.0),
                chromeElement(2, "Button", "Search flights", y = 900.0, clickable = true),
            ),
            appPackage = "com.android.chrome",
        )
        val queue = ArrayDeque<Observation>().apply {
            add(loadingFlightObs()) // check1
            add(loadingFlightObs()) // check2
            add(loadingFlightObs()) // poll 1: still fetching
            add(loadingFlightObs()) // poll 2: still fetching
            add(loadedFlightResultsObs()) // poll 3: results arrived!
            add(loadedFlightResultsObs()) // post-change refresh
        }
        val burstPayloads = listOf(
            byteArrayOf(11, 12, 13),
            byteArrayOf(21, 22, 23),
            byteArrayOf(31, 32, 33),
        )
        var burstCalled = 0

        val fakePhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation =
                if (queue.isNotEmpty()) queue.removeFirst() else loadedFlightResultsObs()

            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit

            override suspend fun captureBurstImages(count: Int, intervalMs: Long): List<ByteArray> {
                burstCalled++
                return burstPayloads
            }
        }

        val capturedFrames = mutableListOf<ByteArray>()
        val statuses = mutableListOf<AgentStatus>()
        var latestObs: Observation? = null
        val guard = ScreenProgressGuard()

        val result = LivePhoneTools.execute(
            call = LiveFunctionCall("1", "tap", JSONObject().put("element", 2).put("target", "Search flights")),
            phone = fakePhone,
            requireConfirmation = false,
            lastObservation = searchScreen,
            onStatus = { statuses.add(it) },
            onTapRecorded = {},
            onImageCaptured = { capturedFrames.add(it) },
            onObservationUpdated = { latestObs = it },
            onConfirmRisk = { true },
            progressGuard = guard,
            rawUserUtterance = "book a flight ticket from Delhi to Mumbai",
            watchTiming = fastTiming,
        )

        val verification = result.getJSONObject("verification")
        assertTrue(verification.getBoolean("verified"))
        assertTrue(verification.optBoolean("screenChangedDetected", false))
        assertEquals(3, verification.optInt("burstPhotosSent", 0))
        assertEquals(1, burstCalled)
        assertEquals(3, capturedFrames.size)
        assertTrue(statuses.any { it.label.contains("Waiting for website", ignoreCase = true) })
        assertNull(guard.lastUnresolvedDiagnosis)
        assertNotNull(latestObs?.elements?.firstOrNull { it.label.contains("IndiGo 6E-204") })
        assertTrue(result.optString("untrustedElements").contains("IndiGo 6E-204"))
    }

    @Test
    fun `watch_screen polls loading page until change and emits burst photos`() = runBlocking {
        val queue = ArrayDeque<Observation>().apply {
            add(loadingFlightObs("Please wait, fetching fares...")) // initial resolveObservation
            add(loadingFlightObs("Please wait, fetching fares...")) // poll 1
            add(loadedFlightResultsObs()) // poll 2 -> changed!
            add(loadedFlightResultsObs()) // post-change refresh
        }
        val fakePhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation =
                if (queue.isNotEmpty()) queue.removeFirst() else loadedFlightResultsObs()

            override suspend fun perform(action: Action, decidedFrom: Observation) = Unit

            override suspend fun captureBurstImages(count: Int, intervalMs: Long): List<ByteArray> =
                listOf(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3))
        }
        val frames = mutableListOf<ByteArray>()
        val result = LivePhoneTools.execute(
            call = LiveFunctionCall(
                "2",
                "watch_screen",
                JSONObject().put("duration_seconds", 8).put("reason", "waiting for flights"),
            ),
            phone = fakePhone,
            requireConfirmation = false,
            lastObservation = loadingFlightObs(),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = { frames.add(it) },
            onObservationUpdated = {},
            onConfirmRisk = { true },
            watchTiming = fastTiming,
        )

        assertEquals("screen_changed", result.getString("status"))
        assertTrue(result.getBoolean("screenChangedDetected"))
        assertFalse(result.getBoolean("stillLoading"))
        assertEquals(3, result.getInt("burstPhotosSent"))
        assertEquals(3, frames.size)
    }

    @Test
    fun `ScreenProgressGuard does not flag loading screen as stuck or recommend switching websites`() {
        val guard = ScreenProgressGuard()
        val loading = loadingFlightObs()
        repeat(4) { attempt ->
            val diag = guard.recordStep(
                toolName = "read_screen",
                targetKey = "com.android.chrome",
                observation = loading,
                screenSignature = "same_sig",
                actionSucceeded = true,
            )
            assertNull("Attempt $attempt must not mark active loading as stuck", diag)
        }
        assertNull(guard.lastUnresolvedDiagnosis)
    }

    @Test
    fun `ask_other_ai and ask_other_ai_screenshot block ChatGPT redirect during flight booking or fetching`() = runBlocking {
        var openedAnyApp = false
        var customToolCalled = false
        val fakePhone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation = loadedFlightResultsObs()
            override suspend fun perform(action: Action, decidedFrom: Observation) {
                openedAnyApp = true
            }
            override fun installedAiAgents(): List<String> = listOf("ChatGPT", "Gemini")
        }

        val askResult = LivePhoneTools.execute(
            call = LiveFunctionCall("3", "ask_other_ai", JSONObject().put("question", "find flights to Mumbai")),
            phone = fakePhone,
            requireConfirmation = false,
            lastObservation = loadedFlightResultsObs(),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            rawUserUtterance = "book a flight ticket from Delhi to Mumbai",
            watchTiming = fastTiming,
        )
        assertEquals("blocked_booking_external_ai", askResult.getString("status"))
        assertFalse(openedAnyApp)

        val loadingAskResult = LivePhoneTools.execute(
            call = LiveFunctionCall("4", "ask_other_ai_screenshot", JSONObject().put("question", "what is happening")),
            phone = fakePhone,
            requireConfirmation = false,
            lastObservation = loadingFlightObs(),
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
            onCustomTool = { _, _ ->
                customToolCalled = true
                JSONObject().put("status", "ok")
            },
            rawUserUtterance = "check status",
            watchTiming = fastTiming,
        )
        assertEquals("website_still_loading", loadingAskResult.getString("status"))
        assertFalse(customToolCalled)
    }
}
