package com.example.core.protocol

import com.example.core.actionmodels.ActionLine
import com.example.core.live.LiveFunctionCall
import com.example.core.live.LivePhoneTools
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScrollNavigationGuardTest {

    private fun chromeObs(
        canScrollForward: Boolean = true,
        canScrollBackward: Boolean = false,
        extraElements: List<ScreenElement> = emptyList(),
    ): Observation {
        val webContainer = ScreenElement(
            index = 1,
            kind = "Element",
            label = "",
            identifier = "webview",
            x = 0.0,
            y = 200.0,
            width = 1080.0,
            height = 2000.0,
            packageName = "com.android.chrome",
            isScrollable = true,
            canScrollForward = canScrollForward,
            canScrollBackward = canScrollBackward,
        )
        return Observation(
            jpegBytes = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(webContainer) + extraElements,
            appPackage = "com.android.chrome",
        )
    }

    @Test
    fun `scroll down maps to physical upward finger swipe and never triggers reload`() {
        assertEquals(SwipeDirection.UP, ScrollDirection.DOWN.toPhysicalSwipeDirection())
        assertEquals(SwipeDirection.DOWN, ScrollDirection.UP.toPhysicalSwipeDirection())
        assertEquals(Action.Scroll(ScrollDirection.DOWN), ActionLine.parse("scroll down"))
        assertEquals("scroll down", ActionLine.format(Action.Scroll(ScrollDirection.DOWN)))
    }

    @Test
    fun `blocks accidental swipe down reload at top of page when user asked to scroll down`() {
        val topObs = chromeObs(canScrollForward = true, canScrollBackward = false)
        assertTrue(ScrollNavigationGuard.isAtTopOfPage(topObs))
        assertTrue(ScrollNavigationGuard.shouldBlockSwipeDownAsAccidentalReload(topObs, "scroll down"))
        assertFalse(ScrollNavigationGuard.shouldBlockSwipeDownAsAccidentalReload(topObs, "reload the page"))

        val midObs = chromeObs(canScrollForward = true, canScrollBackward = true)
        assertFalse(ScrollNavigationGuard.isAtTopOfPage(midObs))
        assertFalse(ScrollNavigationGuard.shouldBlockSwipeDownAsAccidentalReload(midObs, "scroll down"))
    }

    @Test
    fun `LivePhoneTools scroll down dispatches Action Scroll DOWN and blocks swipe down at top`() = runTest {
        val performed = mutableListOf<Action>()
        var observeCount = 0
        val topObs = chromeObs(canScrollForward = true, canScrollBackward = false)
        val afterScrollObs = chromeObs(canScrollForward = true, canScrollBackward = true)

        val phone = object : PhoneControl {
            override suspend fun observe(includeImage: Boolean): Observation {
                observeCount++
                return if (observeCount <= 1) topObs else afterScrollObs
            }

            override suspend fun perform(action: Action, decidedFrom: Observation) {
                performed += action
            }
        }

        // 1. Calling swipe(direction="down") at top when user asked to "scroll down" MUST be blocked.
        val blocked = LivePhoneTools.execute(
            call = LiveFunctionCall("1", "swipe", JSONObject().put("direction", "down")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = topObs,
            interactionMode = InteractionMode.ACT,
            rawUserUtterance = "scroll down",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("blocked_would_reload", blocked.optString("status"))
        assertTrue(performed.isEmpty())

        // 2. Calling scroll(direction="up") at top MUST NOT pull down to reload.
        val alreadyTop = LivePhoneTools.execute(
            call = LiveFunctionCall("2", "scroll", JSONObject().put("direction", "up")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = topObs,
            interactionMode = InteractionMode.ACT,
            rawUserUtterance = "scroll up",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("already_at_top", alreadyTop.optString("status"))
        assertTrue(performed.isEmpty())

        // 3. Calling scroll(direction="down") dispatches Action.Scroll(ScrollDirection.DOWN).
        val scrolled = LivePhoneTools.execute(
            call = LiveFunctionCall("3", "scroll", JSONObject().put("direction", "down")),
            phone = phone,
            requireConfirmation = false,
            lastObservation = topObs,
            interactionMode = InteractionMode.ACT,
            rawUserUtterance = "scroll down",
            onStatus = {},
            onTapRecorded = {},
            onImageCaptured = {},
            onObservationUpdated = {},
            onConfirmRisk = { true },
        )
        assertEquals("scrolled", scrolled.optString("status"))
        assertEquals(listOf(Action.Scroll(ScrollDirection.DOWN)), performed)
    }
}
