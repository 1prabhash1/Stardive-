package com.example.core.live

import android.util.Base64
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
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
class GeminiLiveProtocolTest {

    @Test
    fun `setup message requests models gemini-4-live AUDIO transcriptions and resumption`() {
        val setup = GeminiLiveProtocol.buildSetupMessage(
            LiveSetupConfig(
                model = GEMINI_4_LIVE_MODEL,
                voiceName = "Puck",
                systemInstruction = "Be concise",
                tools = LivePhoneTools.declarations(),
                resumptionHandle = "handle_prev_1",
            )
        ).getJSONObject("setup")

        assertEquals("models/gemini-4-live", setup.getString("model"))
        val gen = setup.getJSONObject("generationConfig")
        assertEquals("AUDIO", gen.getJSONArray("responseModalities").getString(0))
        assertTrue(setup.has("inputAudioTranscription"))
        assertTrue(setup.has("outputAudioTranscription"))
        assertEquals("handle_prev_1", setup.getJSONObject("sessionResumption").getString("handle"))
        val fnCount = setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").length()
        assertEquals(LivePhoneTools.declarations().size, fnCount)
    }

    @Test
    fun `parseServerMessage handles audio transcriptions interruption toolCall goAway and resumption`() {
        val pcmB64 = Base64.encodeToString(byteArrayOf(1, 2, 3, 4), Base64.NO_WRAP)
        val raw = """
            {
              "sessionResumptionUpdate": {"newHandle": "handle_2", "resumable": true},
              "goAway": {"timeLeft": "180s"},
              "toolCall": {
                "functionCalls": [
                  {"id": "call_1", "name": "tap", "args": {"element": 3}}
                ]
              },
              "toolCallCancellation": {"ids": ["call_old"]},
              "serverContent": {
                "interrupted": true,
                "inputTranscription": {"text": "open calc", "finished": true},
                "outputTranscription": {"text": "Opening Calculator", "finished": false},
                "modelTurn": {
                  "parts": [
                    {"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": "$pcmB64"}}
                  ]
                },
                "turnComplete": true
              }
            }
        """.trimIndent()

        val events = GeminiLiveProtocol.parseServerMessage(raw)
        assertTrue(events.any { it is LiveServerEvent.SessionResumptionUpdate && it.newHandle == "handle_2" })
        assertTrue(events.any { it is LiveServerEvent.GoAway && it.timeLeft == "180s" })
        assertTrue(events.any { it is LiveServerEvent.ToolCall && it.calls.first().name == "tap" })
        assertTrue(events.any { it is LiveServerEvent.ToolCallCancellation && it.ids == listOf("call_old") })
        assertTrue(events.any { it is LiveServerEvent.Interrupted })
        assertTrue(events.any { it is LiveServerEvent.InputTranscription && it.text == "open calc" && it.finished })
        assertTrue(events.any { it is LiveServerEvent.OutputTranscription && it.text == "Opening Calculator" })
        assertTrue(events.any { it is LiveServerEvent.AudioChunk && it.pcmBytes.contentEquals(byteArrayOf(1, 2, 3, 4)) })
        assertTrue(events.any { it is LiveServerEvent.TurnComplete })
    }

    @Test
    fun `client gates realtimeInput until setupComplete and resumes on goAway`() = runTest {
        val sockets = mutableListOf<FakeWebSocket>()
        val tokenCalls = mutableListOf<String>()

        val tokenProvider = object : LiveSessionTokenProvider {
            override suspend fun requestSessionToken(model: String): LiveTokenGrant {
                val n = tokenCalls.size + 1
                tokenCalls += model
                return LiveTokenGrant(
                    token = "ephemeral_$n",
                    wsUrl = "wss://example.test/ws?access_token=ephemeral_$n",
                    model = model,
                )
            }
        }

        val factory = WebSocket.Factory { req, listener ->
            FakeWebSocket(req, listener).also { sockets += it }
        }

        val client = GeminiLiveClient(
            tokenProvider = tokenProvider,
            scope = backgroundScope,
            webSocketFactory = factory,
        )

        val collected = async { client.events.take(4).toList() }

        val connectJob = launch {
            client.connect(
                LiveSetupConfig(
                    model = GEMINI_4_LIVE_MODEL,
                    systemInstruction = "Test",
                )
            )
        }

        // Wait until first FakeWebSocket is created and opened
        while (sockets.isEmpty()) delay(10)
        val firstWs = sockets[0]
        firstWs.open()

        // Must send setup first, and reject realtimeInput prior to setupComplete
        assertEquals(1, firstWs.sentMessages.size)
        assertTrue(JSONObject(firstWs.sentMessages[0]).has("setup"))
        assertFalse(client.sendAudioChunk(byteArrayOf(10, 20)))

        // Deliver setupComplete
        firstWs.emitText("""{"setupComplete": {}}""")
        connectJob.join()
        assertTrue(client.isSetupComplete)

        // Now realtimeInput is allowed
        assertTrue(client.sendAudioChunk(byteArrayOf(10, 20)))
        assertTrue(JSONObject(firstWs.sentMessages.last()).has("realtimeInput"))

        // Deliver resumption handle + goAway -> triggers reconnect with saved handle
        firstWs.emitText("""{"sessionResumptionUpdate": {"newHandle": "resume_xyz", "resumable": true}}""")
        firstWs.emitText("""{"goAway": {"timeLeft": "30s"}}""")

        while (sockets.size < 2) delay(20)
        val secondWs = sockets[1]
        secondWs.open()
        val secondSetup = JSONObject(secondWs.sentMessages.first()).getJSONObject("setup")
        assertEquals("resume_xyz", secondSetup.getJSONObject("sessionResumption").getString("handle"))
        secondWs.emitText("""{"setupComplete": {}}""")

        val events = collected.await()
        assertTrue(events.any { it is LiveServerEvent.SetupComplete })
        assertTrue(events.any { it is LiveServerEvent.GoAway })

        client.close()
    }

    private class FakeWebSocket(
        private val req: Request,
        private val listener: WebSocketListener,
    ) : WebSocket {
        val sentMessages = mutableListOf<String>()

        fun open() {
            val resp = Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(101)
                .message("Switching Protocols")
                .build()
            listener.onOpen(this, resp)
        }

        fun emitText(json: String) {
            listener.onMessage(this, json)
        }

        override fun request(): Request = req
        override fun queueSize(): Long = 0L
        override fun send(text: String): Boolean {
            sentMessages += text
            return true
        }
        override fun send(bytes: ByteString): Boolean = true
        override fun close(code: Int, reason: String?): Boolean = true
        override fun cancel() = Unit
    }
}
