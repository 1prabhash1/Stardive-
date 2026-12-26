package com.example.core.live

import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

/**
 * Common bidirectional streaming transport used by [GeminiLiveSessionRunner]
 * for both Firebase AI Logic (no API key) and WebSocket (BYOK / ephemeral backend token).
 */
interface LiveTransport {
    val events: Flow<LiveServerEvent>
    val isSetupComplete: Boolean

    suspend fun connect(config: LiveSetupConfig)
    fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int = 16_000): Boolean
    fun sendScreenImage(jpegBytes: ByteArray): Boolean
    fun sendText(text: String): Boolean
    fun sendAudioStreamEnd(): Boolean
    fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean
    fun close()
}
