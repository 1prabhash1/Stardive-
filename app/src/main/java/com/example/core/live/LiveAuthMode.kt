package com.example.core.live

/**
 * How Stardive authenticates Gemini 4 Live sessions.
 *
 * - [FIREBASE_NO_KEY]: Default for all users. Uses Firebase AI Logic + App Check (no API key needed).
 * - [USER_API_KEY]: Power-user BYOK mode. Connects directly using the user's Android Keystore-encrypted Gemini API key.
 * - [BACKEND_RELAY]: Optional self-hosted ephemeral-token server mode (`backend/server.mjs`).
 */
enum class LiveAuthMode(
    val wire: String,
    val title: String,
    val shortLabel: String,
    val subtitle: String,
) {
    FIREBASE_NO_KEY(
        wire = "firebase_no_key",
        title = "No API Key (Firebase)",
        shortLabel = "Live · No Key",
        subtitle = "Works for everyone via Firebase AI Logic + App Check",
    ),
    USER_API_KEY(
        wire = "user_api_key",
        title = "My Gemini API Key",
        shortLabel = "Live · My Key",
        subtitle = "Direct WebSocket using your encrypted Gemini key",
    ),
    BACKEND_RELAY(
        wire = "backend_relay",
        title = "Custom Token Backend",
        shortLabel = "Live · Backend",
        subtitle = "Ephemeral tokens from your own relay server",
    );

    companion object {
        fun fromWire(value: String?): LiveAuthMode =
            entries.firstOrNull { it.wire == value } ?: FIREBASE_NO_KEY

        fun resolveEffective(
            selected: LiveAuthMode,
            firebaseConfigured: Boolean,
            userKeySaved: Boolean,
        ): LiveAuthMode = when (selected) {
            BACKEND_RELAY -> BACKEND_RELAY
            USER_API_KEY -> USER_API_KEY
            FIREBASE_NO_KEY -> when {
                firebaseConfigured -> FIREBASE_NO_KEY
                userKeySaved -> USER_API_KEY
                else -> FIREBASE_NO_KEY
            }
        }
    }
}
