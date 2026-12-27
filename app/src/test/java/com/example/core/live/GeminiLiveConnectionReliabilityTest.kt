package com.example.core.live

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiLiveConnectionReliabilityTest {

    @Test
    fun `client completes handshake when setupComplete arrives as binary UTF-8 frame`() = runBlocking {
        val sockets = mutableListOf<FakeWebSocket>()
        val client = GeminiLiveClient(
            tokenProvider = staticTokenProvider("wss://example.test/ws?key=AIzaSuperSecretKey123456"),
            scope = this,
            webSocketFactory = WebSocket.Factory { req, listener ->
                FakeWebSocket(req, listener).also { sockets += it }
            },
            handshakeTimeoutMs = 2_000L,
        )

        val connectJob = launch {
            client.connect(
                LiveSetupConfig(
                    model = GEMINI_4_LIVE_MODEL,
                    systemInstruction = "Test",
                )
            )
        }

        while (sockets.isEmpty()) delay(10)
        val ws = sockets.first()
        ws.open()
        ws.emitBytes("""{"setupComplete": {}}""".encodeUtf8())

        connectJob.join()
        assertTrue(client.isSetupComplete)
        client.close()
    }

    @Test
    fun `client times out and cancels socket when setupComplete never arrives`() = runBlocking {
        val sockets = mutableListOf<FakeWebSocket>()
        val client = GeminiLiveClient(
            tokenProvider = staticTokenProvider("wss://example.test/ws?key=AIzaSuperSecretKey123456"),
            scope = this,
            webSocketFactory = WebSocket.Factory { req, listener ->
                FakeWebSocket(req, listener).also { sockets += it }
            },
            handshakeTimeoutMs = 250L,
        )

        val error = runCatching {
            client.connect(
                LiveSetupConfig(
                    model = GEMINI_4_LIVE_MODEL,
                    systemInstruction = "Test",
                )
            )
        }.exceptionOrNull()

        assertTrue("Expected timeout IllegalStateException, got $error", error is IllegalStateException)
        assertTrue(error!!.message.orEmpty().contains("timed out", ignoreCase = true))
        assertFalse(client.isSetupComplete)
        assertTrue("Expected socket.cancel() to be invoked on timeout", sockets.first().cancelled.get())
    }

    @Test
    fun `client redacts API keys from connection failure messages`() = runBlocking {
        val secretKey = "AIzaVerySecretValue987654321"
        val wsUrl = "wss://generativelanguage.googleapis.com/ws/BidiGenerateContent?key=$secretKey"
        val client = GeminiLiveClient(
            tokenProvider = staticTokenProvider(wsUrl),
            scope = this,
            webSocketFactory = WebSocket.Factory { req, listener ->
                FakeWebSocket(req, listener).also { ws ->
                    listener.onFailure(ws, IOException("Failed connecting to $wsUrl"), null)
                }
            },
            handshakeTimeoutMs = 2_000L,
        )

        val error = runCatching {
            client.connect(
                LiveSetupConfig(
                    model = GEMINI_4_LIVE_MODEL,
                    systemInstruction = "Test",
                )
            )
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        val msg = error!!.message.orEmpty()
        assertFalse("API key must never leak in error message: $msg", msg.contains(secretKey))
        assertTrue("Expected [REDACTED] marker in: $msg", msg.contains("[REDACTED]"))
    }

    @Test
    fun `zero-parameter tools back and home omit empty parameters object`() {
        val declarations = LivePhoneTools.declarations().associateBy { it.name }
        assertFalse(declarations.getValue("back").toJson().has("parameters"))
        assertFalse(declarations.getValue("home").toJson().has("parameters"))
        assertFalse(declarations.getValue("go_to_rest").toJson().has("parameters"))
        assertTrue(declarations.getValue("open_app").toJson().has("parameters"))
        assertTrue(declarations.getValue("highlight").toJson().has("parameters"))
        assertTrue(declarations.getValue("ask_other_ai").toJson().has("parameters"))
        assertTrue(declarations.getValue("create_task").toJson().has("parameters"))
        assertTrue(declarations.getValue("tap").toJson().getJSONObject("parameters").getJSONObject("properties").has("allow_multiple"))
        assertFalse(declarations.getValue("clear_drawings").toJson().has("parameters"))
        assertTrue(declarations.containsKey("read_notifications"))
        assertTrue(declarations.containsKey("reply_notification"))
        assertTrue(declarations.containsKey("draft_sms"))
        assertTrue(declarations.containsKey("open_permission_settings"))
        assertTrue(declarations.containsKey("ask_other_ai_screenshot"))
        assertTrue(declarations.containsKey("open_url"))
        assertTrue(declarations.containsKey("save_lesson"))
        assertTrue(declarations.containsKey("draw_shape"))
        assertTrue(declarations.containsKey("clear_drawings"))
        assertEquals(LivePhoneTools.declarations().size, declarations.size)
        assertEquals(LivePhoneTools.declarations(includeScheduleTools = false).size, LivePhoneTools.declarations(includeScheduleTools = false).size)
    }

    @Test
    fun `formatFirebaseError includes root cause and App Check hint on 403`() {
        val err = IllegalStateException(
            "HTTP 403 rejected",
            IOException("AppCheck token invalid"),
        )
        val msg = FirebaseGeminiLiveTransport.formatFirebaseError(err, "fallback")
        assertTrue(msg.contains("HTTP 403 rejected"))
        assertTrue(msg.contains("AppCheck token invalid"))
        assertTrue(msg.contains("App Check", ignoreCase = true))
    }

    private fun staticTokenProvider(url: String) = object : LiveSessionTokenProvider {
        override suspend fun requestSessionToken(model: String): LiveTokenGrant =
            LiveTokenGrant(token = "test", wsUrl = url, model = model)
    }

    private class FakeWebSocket(
        private val req: Request,
        private val listener: WebSocketListener,
    ) : WebSocket {
        val cancelled = AtomicBoolean(false)

        fun open() {
            val resp = Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(101)
                .message("Switching Protocols")
                .build()
            listener.onOpen(this, resp)
        }

        fun emitBytes(bytes: ByteString) {
            listener.onMessage(this, bytes)
        }

        override fun request(): Request = req
        override fun queueSize(): Long = 0L
        override fun send(text: String): Boolean = true
        override fun send(bytes: ByteString): Boolean = true
        override fun close(code: Int, reason: String?): Boolean = true
        override fun cancel() {
            cancelled.set(true)
        }
    }
}
