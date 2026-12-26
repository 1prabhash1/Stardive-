package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class KeyProvider(
    val displayName: String,
    val account: SecretStore.Name,
    val dashboardUrl: String,
    val subtitle: String,
) {
    GEMINI(
        displayName = "Gemini API",
        account = SecretStore.Name.GEMINI,
        dashboardUrl = "https://aistudio.google.com/apikey",
        subtitle = "Optional personal key for Gemini 4 Live",
    ),
    OPEN_ROUTER(
        displayName = "OpenRouter",
        account = SecretStore.Name.OPENROUTER,
        dashboardUrl = "https://openrouter.ai/settings/keys",
        subtitle = "Actions and voice input",
    ),
    SONIOX(
        displayName = "Soniox",
        account = SecretStore.Name.SONIOX,
        dashboardUrl = "https://console.soniox.com/",
        subtitle = "Optional live transcription",
    );

    enum class Check(val message: String, val ok: Boolean) {
        ACCEPTED("Connection successful. Key accepted.", true),
        REJECTED("Access denied. Check the key and its permissions.", false),
        LIMITED("Too many requests. Try again later.", false),
        UNAVAILABLE("Couldn’t verify this key. Try again later.", false),
        OFFLINE("Couldn’t connect. Check your internet connection.", false),
    }

    suspend fun check(key: String): Check = withContext(Dispatchers.IO) {
        val reqBuilder = when (this@KeyProvider) {
            GEMINI -> Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models")
                .header("x-goog-api-key", key)
            OPEN_ROUTER -> Request.Builder()
                .url("https://openrouter.ai/api/v1/key")
                .header("Authorization", "Bearer $key")
            SONIOX -> Request.Builder()
                .url("https://api.soniox.com/v1/models")
                .header("Authorization", "Bearer $key")
        }
        val req = reqBuilder
            .header("Cache-Control", "no-store")
            .get()
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    400, 401, 403 -> Check.REJECTED
                    429 -> Check.LIMITED
                    200 -> {
                        val body = resp.body?.string().orEmpty()
                        val json = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext Check.UNAVAILABLE
                        val valid = when (this@KeyProvider) {
                            GEMINI -> json.optJSONArray("models") != null
                            OPEN_ROUTER -> json.optJSONObject("data") != null
                            SONIOX -> json.optJSONArray("models") != null
                        }
                        if (valid) Check.ACCEPTED else Check.UNAVAILABLE
                    }
                    else -> Check.UNAVAILABLE
                }
            }
        } catch (_: Exception) {
            Check.OFFLINE
        }
    }

    companion object {
        private val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        fun cleaned(input: String): String? {
            val value = input.trim()
            if (value.isEmpty()) return null
            return if (value.all { it.code in 33..126 }) value else null
        }
    }
}
