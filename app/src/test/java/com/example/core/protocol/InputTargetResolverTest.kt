package com.example.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InputTargetResolverTest {

    private val chromeUrlBarElement = ScreenElement(
        index = 1,
        kind = "TextField",
        label = "Search or type URL",
        identifier = "url_bar",
        x = 120.0,
        y = 100.0,
        width = 800.0,
        height = 110.0,
        isClickable = true,
        isEditable = true,
        packageName = "com.android.chrome",
    )

    private val webInputElement = ScreenElement(
        index = 8,
        kind = "TextField",
        label = "Email address",
        identifier = "email_field",
        x = 80.0,
        y = 700.0,
        width = 920.0,
        height = 120.0,
        isClickable = true,
        isEditable = true,
        packageName = "com.android.chrome",
    )

    private val chromeUrlBarCandidate = InputTargetResolver.LiveCandidate(
        identifier = "url_bar",
        label = "https://example.com",
        left = 120.0,
        top = 100.0,
        right = 920.0,
        bottom = 210.0,
        isEditable = true,
        isClickable = true,
        isFocused = true,
        packageName = "com.android.chrome",
    )

    private val webInputCandidate = InputTargetResolver.LiveCandidate(
        identifier = "email_field",
        label = "Email address",
        left = 80.0,
        top = 640.0, // shifted up 60px after toolbar/keyboard resize
        right = 1000.0,
        bottom = 760.0,
        isEditable = true,
        isClickable = true,
        isFocused = false,
        packageName = "com.android.chrome",
    )

    @Test
    fun `classifies Chrome address bar distinctly from webpage input`() {
        assertEquals("address_bar", InputTargetResolver.roleHint(chromeUrlBarElement))
        assertEquals("input", InputTargetResolver.roleHint(webInputElement))
        assertTrue(InputTargetResolver.isAddressBar("url_bar", "", "com.android.chrome"))
        assertFalse(InputTargetResolver.isAddressBar("email_field", "Email address", "com.android.chrome"))
    }

    @Test
    fun `matches shifted webpage input instead of jumping to Chrome URL bar`() {
        val candidates = listOf(chromeUrlBarCandidate, webInputCandidate)
        val matched = InputTargetResolver.findBestMatchIndex(webInputElement, candidates)
        assertEquals(1, matched)
    }

    @Test
    fun `refuses to cross-match webpage input to Chrome URL bar when web input disappears`() {
        val onlyUrlBar = listOf(chromeUrlBarCandidate)
        assertNull(InputTargetResolver.findBestMatchIndex(webInputElement, onlyUrlBar))
        assertNull(
            InputTargetResolver.chooseTypingTargetIndex(
                focusedIndex = 0,
                lastTapped = webInputElement,
                candidates = onlyUrlBar,
                allowAddressBarFallback = false,
            )
        )
    }

    @Test
    fun `prefers tapped webpage input even if OS reports URL bar focused`() {
        val candidates = listOf(chromeUrlBarCandidate, webInputCandidate)
        val chosen = InputTargetResolver.chooseTypingTargetIndex(
            focusedIndex = 0,
            lastTapped = webInputElement,
            candidates = candidates,
            allowAddressBarFallback = false,
        )
        assertEquals(1, chosen)
    }

    @Test
    fun `allows typing directly into Chrome URL bar when explicitly targeted`() {
        val candidates = listOf(chromeUrlBarCandidate, webInputCandidate)
        val chosen = InputTargetResolver.chooseTypingTargetIndex(
            focusedIndex = 1,
            lastTapped = chromeUrlBarElement,
            candidates = candidates,
            allowAddressBarFallback = false,
        )
        assertEquals(0, chosen)
    }

    @Test
    fun `refuses ambiguous fallback when two fields exist and neither is focused or tapped`() {
        val unfocused = listOf(
            chromeUrlBarCandidate.copy(isFocused = false),
            webInputCandidate.copy(isFocused = false),
        )
        assertNull(
            InputTargetResolver.chooseTypingTargetIndex(
                focusedIndex = null,
                lastTapped = null,
                candidates = unfocused,
                allowAddressBarFallback = false,
            )
        )
    }
}
