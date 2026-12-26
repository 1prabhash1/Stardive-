package com.example

import com.example.core.live.DirectGeminiKeyTokenProvider
import com.example.core.live.GEMINI_4_LIVE_MODEL
import com.example.core.live.LiveAuthMode
import com.example.data.KeyProvider
import com.example.data.SecretStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAuthModeAndKeyTest {

    @Test
    fun `default auth mode is keyless Firebase`() {
        assertEquals(LiveAuthMode.FIREBASE_NO_KEY, LiveAuthMode.fromWire(null))
        assertEquals(LiveAuthMode.FIREBASE_NO_KEY, LiveAuthMode.fromWire("unknown"))
        assertEquals(LiveAuthMode.USER_API_KEY, LiveAuthMode.fromWire(LiveAuthMode.USER_API_KEY.wire))
        assertEquals(LiveAuthMode.BACKEND_RELAY, LiveAuthMode.fromWire(LiveAuthMode.BACKEND_RELAY.wire))
    }

    @Test
    fun `resolveEffective falls back cleanly when Firebase is unavailable`() {
        assertEquals(
            LiveAuthMode.FIREBASE_NO_KEY,
            LiveAuthMode.resolveEffective(LiveAuthMode.FIREBASE_NO_KEY, firebaseConfigured = true, userKeySaved = true),
        )
        assertEquals(
            LiveAuthMode.USER_API_KEY,
            LiveAuthMode.resolveEffective(LiveAuthMode.FIREBASE_NO_KEY, firebaseConfigured = false, userKeySaved = true),
        )
        assertEquals(
            LiveAuthMode.USER_API_KEY,
            LiveAuthMode.resolveEffective(LiveAuthMode.USER_API_KEY, firebaseConfigured = true, userKeySaved = false),
        )
        assertEquals(
            LiveAuthMode.BACKEND_RELAY,
            LiveAuthMode.resolveEffective(LiveAuthMode.BACKEND_RELAY, firebaseConfigured = true, userKeySaved = true),
        )
    }

    @Test
    fun `direct Gemini token provider encodes user key into BidiGenerateContent websocket URL`() = runTest {
        val provider = DirectGeminiKeyTokenProvider { "  AIzaTest+Key/123=  " }
        val grant = provider.requestSessionToken(GEMINI_4_LIVE_MODEL)
        assertEquals(GEMINI_4_LIVE_MODEL, grant.model)
        assertEquals("user_api_key", grant.token)
        assertTrue(grant.wsUrl.startsWith(DirectGeminiKeyTokenProvider.DIRECT_WS_BASE + "?key="))
        assertTrue(grant.wsUrl.contains("AIzaTest%2BKey%2F123%3D"))
    }

    @Test
    fun `direct Gemini token provider rejects blank or whitespace keys without leaking secret`() = runTest {
        val blankProvider = DirectGeminiKeyTokenProvider { "   " }
        val blankErr = runCatching { blankProvider.requestSessionToken(GEMINI_4_LIVE_MODEL) }.exceptionOrNull()
        assertTrue(blankErr is IllegalStateException)

        val secretWithSpace = "AIzaSecret With Space"
        val badProvider = DirectGeminiKeyTokenProvider { secretWithSpace }
        val badErr = runCatching { badProvider.requestSessionToken(GEMINI_4_LIVE_MODEL) }.exceptionOrNull()
        assertTrue(badErr is IllegalArgumentException)
        assertFalse(badErr?.message.orEmpty().contains(secretWithSpace))
    }

    @Test
    fun `KeyProvider GEMINI uses dedicated encrypted SecretStore slot`() {
        assertEquals(SecretStore.Name.GEMINI, KeyProvider.GEMINI.account)
        assertEquals("AIzaCleanKey", KeyProvider.cleaned("  AIzaCleanKey\n"))
        assertEquals(null, KeyProvider.cleaned("AIza bad key"))
    }
}
