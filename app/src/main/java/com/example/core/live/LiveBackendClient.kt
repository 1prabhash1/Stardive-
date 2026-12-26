package com.example.core.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class LiveTokenGrant(
    val token: String,
    val wsUrl: String,
    val model: String,
)

interface LiveSessionTokenProvider {
    suspend fun requestSessionToken(model: String = GEMINI_4_LIVE_MODEL): LiveTokenGrant
}

/**
 * Fetches short-lived ephemeral Live API tokens from our backend server.
 * The Gemini API key never leaves the backend.
 */
class LiveBackendClient(
    private val backendBaseUrlProvider: () -> String,
    private val clientAuthTokenProvider: () -> String? = { null },
    private val httpClient: OkHttpClient = defaultHttpClient,
) : LiveSessionTokenProvider {

    override suspend fun requestSessionToken(model: String): LiveTokenGrant = withContext(Dispatchers.IO) {
        val base = normalizedBaseUrl(backendBaseUrlProvider())
        val reqBody = JSONObject()
            .put("model", model)
            .toString()
            .toRequestBody(JSON_MEDIA_TYPE)

        val builder = Request.Builder()
            .url("$base/api/live/token")
            .header("Content-Type", "application/json")
            .post(reqBody)

        clientAuthTokenProvider()?.takeIf { it.isNotBlank() }?.let { auth ->
            builder.header("Authorization", "Bearer ${auth.trim()}")
        }

        httpClient.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (!resp.isSuccessful) {
                val err = json?.optString("error").orEmpty().ifBlank {
                    "Live backend rejected token request (HTTP ${resp.code})."
                }
                throw IOException(err)
            }
            val token = json?.optString("token").orEmpty()
            val wsUrl = json?.optString("wsUrl").orEmpty()
            val grantedModel = json?.optString("model").orEmpty().ifBlank { model }
            if (token.isBlank() || wsUrl.isBlank()) {
                throw IOException("Live backend returned an invalid token payload.")
            }
            LiveTokenGrant(token = token, wsUrl = wsUrl, model = grantedModel)
        }
    }

    suspend fun checkHealth(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val base = normalizedBaseUrl(backendBaseUrlProvider())
        val req = Request.Builder()
            .url("$base/health")
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful || json == null) {
                    false to "Backend returned HTTP ${resp.code}."
                } else if (!json.optBoolean("configured", false)) {
                    false to "Backend is reachable, but GEMINI_API_KEY is not configured on the server."
                } else {
                    true to "Backend ready (${json.optString("model", GEMINI_4_LIVE_MODEL)})."
                }
            }
        }.getOrElse { err ->
            false to "Cannot reach Live backend at $base: ${err.localizedMessage ?: "offline"}"
        }
    }

    companion object {
        const val DEFAULT_EMULATOR_BACKEND_URL = "http://10.0.2.2:8787"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val defaultHttpClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        fun normalizedBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            require(trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
                "Backend URL must start with http:// or https://"
            }
            return trimmed
        }
    }
}
