package com.example.core.live

import java.net.URLEncoder

/**
 * Builds a direct Gemini Live WebSocket grant from a user-supplied Gemini API key
 * stored encrypted in Android Keystore. The key is never logged or hardcoded.
 */
class DirectGeminiKeyTokenProvider(
    private val apiKeyProvider: () -> String?,
) : LiveSessionTokenProvider {

    override suspend fun requestSessionToken(model: String): LiveTokenGrant {
        val rawKey = apiKeyProvider()?.trim().orEmpty()
        if (rawKey.isEmpty()) {
            throw IllegalStateException("Add your Gemini API key in Settings, or switch to No API Key (Firebase).")
        }
        val cleanKey = rawKey.takeIf { it.all { ch -> ch.code in 33..126 } }
            ?: throw IllegalArgumentException("Your saved Gemini API key contains invalid characters.")
        val wsUrl = buildDirectWebSocketUrl(cleanKey)
        return LiveTokenGrant(
            token = "user_api_key",
            wsUrl = wsUrl,
            model = model,
        )
    }

    companion object {
        const val DIRECT_WS_BASE =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

        fun buildDirectWebSocketUrl(apiKey: String): String {
            val encoded = URLEncoder.encode(apiKey.trim(), Charsets.UTF_8.name())
            return "$DIRECT_WS_BASE?key=$encoded"
        }
    }
}
