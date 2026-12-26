package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Configuration for a user-hosted / custom OpenAI-compatible AI endpoint
 * (Ollama, vLLM, LM Studio, LiteLLM, custom HTTPS/local server, etc.).
 */
data class CustomProviderConfig(
    val providerName: String = "My Self-Hosted AI",
    val baseUrl: String = "",
    val modelId: String = "",
    val sendScreenshots: Boolean = true,
    val speakReplies: Boolean = true,
    val unrestrictedMode: Boolean = true,
    val customHeadersJson: String = "",
    val systemPromptOverride: String = "",
    val timeoutSeconds: Int = 60,
) {
    val isConfigured: Boolean
        get() = baseUrl.trim().isNotEmpty() && modelId.trim().isNotEmpty()

    fun normalizedBaseUrl(): String {
        val raw = baseUrl.trim().trimEnd('/')
        if (raw.isEmpty()) return ""
        return if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            raw
        } else {
            val lower = raw.lowercase()
            val scheme = if (
                lower.startsWith("localhost") ||
                lower.startsWith("127.") ||
                lower.startsWith("10.") ||
                lower.startsWith("192.168.") ||
                lower.startsWith("172.") ||
                lower.contains(".local") ||
                lower.contains(".lan")
            ) {
                "http://"
            } else {
                "https://"
            }
            "$scheme$raw"
        }
    }

    fun chatCompletionsUrl(): String {
        val base = normalizedBaseUrl()
        if (base.isEmpty()) return ""
        val lower = base.lowercase()
        return when {
            lower.endsWith("/chat/completions") -> base
            lower.endsWith("/models") -> base.removeSuffix("/models") + "/chat/completions"
            lower.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/chat/completions"
        }
    }

    fun fallbackV1ChatCompletionsUrl(): String? {
        val base = normalizedBaseUrl()
        if (base.isEmpty()) return null
        val path = runCatching { URI(base).path.orEmpty().trimEnd('/') }.getOrDefault("")
        return if (path.isEmpty()) "$base/v1/chat/completions" else null
    }

    fun modelsUrl(): String {
        val base = normalizedBaseUrl()
        if (base.isEmpty()) return ""
        val lower = base.lowercase()
        return when {
            lower.endsWith("/models") -> base
            lower.endsWith("/chat/completions") -> base.removeSuffix("/chat/completions") + "/models"
            else -> "$base/models"
        }
    }

    fun fallbackV1ModelsUrl(): String? {
        val base = normalizedBaseUrl()
        if (base.isEmpty()) return null
        val path = runCatching { URI(base).path.orEmpty().trimEnd('/') }.getOrDefault("")
        return if (path.isEmpty()) "$base/v1/models" else null
    }

    fun parsedHeaders(): Map<String, String> {
        val raw = customHeadersJson.trim()
        if (raw.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, String>()
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val v = obj.optString(k).trim()
                if (k.isNotEmpty() && !k.equals("Authorization", ignoreCase = true) && v.isNotEmpty()) {
                    out[k] = v
                }
            }
        }
        return out
    }
}

class CustomProviderStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): CustomProviderConfig = CustomProviderConfig(
        providerName = prefs.getString(KEY_NAME, null).orEmpty().ifBlank { "My Self-Hosted AI" },
        baseUrl = prefs.getString(KEY_BASE_URL, null).orEmpty(),
        modelId = prefs.getString(KEY_MODEL_ID, null).orEmpty(),
        sendScreenshots = prefs.getBoolean(KEY_SEND_SCREENSHOTS, true),
        speakReplies = prefs.getBoolean(KEY_SPEAK_REPLIES, true),
        unrestrictedMode = prefs.getBoolean(KEY_UNRESTRICTED, true),
        customHeadersJson = prefs.getString(KEY_CUSTOM_HEADERS, null).orEmpty(),
        systemPromptOverride = prefs.getString(KEY_SYSTEM_PROMPT, null).orEmpty(),
        timeoutSeconds = prefs.getInt(KEY_TIMEOUT_SEC, 60).coerceIn(10, 180),
    )

    fun save(config: CustomProviderConfig) {
        prefs.edit()
            .putString(KEY_NAME, config.providerName.trim().ifBlank { "My Self-Hosted AI" })
            .putString(KEY_BASE_URL, config.baseUrl.trim())
            .putString(KEY_MODEL_ID, config.modelId.trim())
            .putBoolean(KEY_SEND_SCREENSHOTS, config.sendScreenshots)
            .putBoolean(KEY_SPEAK_REPLIES, config.speakReplies)
            .putBoolean(KEY_UNRESTRICTED, config.unrestrictedMode)
            .putString(KEY_CUSTOM_HEADERS, config.customHeadersJson.trim())
            .putString(KEY_SYSTEM_PROMPT, config.systemPromptOverride.trim())
            .putInt(KEY_TIMEOUT_SEC, config.timeoutSeconds.coerceIn(10, 180))
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "stardive_custom_provider"
        private const val KEY_NAME = "provider_name"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL_ID = "model_id"
        private const val KEY_SEND_SCREENSHOTS = "send_screenshots"
        private const val KEY_SPEAK_REPLIES = "speak_replies"
        private const val KEY_UNRESTRICTED = "unrestricted_mode"
        private const val KEY_CUSTOM_HEADERS = "custom_headers_json"
        private const val KEY_SYSTEM_PROMPT = "system_prompt_override"
        private const val KEY_TIMEOUT_SEC = "timeout_seconds"
    }
}

data class CustomProviderModelsResult(
    val ok: Boolean,
    val models: List<String> = emptyList(),
    val error: String? = null,
)

data class CustomProviderTestResult(
    val ok: Boolean,
    val message: String,
    val discoveredModels: List<String> = emptyList(),
)

data class CustomChatCompletionOutcome(
    val response: JSONObject,
    val toolsRejectedFallbackUsed: Boolean = false,
)

class CustomProviderClient(
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun clientWithTimeout(timeoutSeconds: Int): OkHttpClient {
        val secs = timeoutSeconds.coerceIn(10, 180).toLong()
        return baseClient.newBuilder()
            .readTimeout(secs, TimeUnit.SECONDS)
            .callTimeout(secs + 15L, TimeUnit.SECONDS)
            .build()
    }

    private fun applyAuthAndHeaders(
        builder: Request.Builder,
        config: CustomProviderConfig,
        apiKey: String?,
    ): Request.Builder {
        val trimmedKey = apiKey?.trim().orEmpty()
        if (trimmedKey.isNotEmpty()) {
            builder.header("Authorization", "Bearer $trimmedKey")
        }
        config.parsedHeaders().forEach { (k, v) ->
            builder.header(k, v)
        }
        return builder
    }

    suspend fun fetchModels(
        config: CustomProviderConfig,
        apiKey: String?,
    ): CustomProviderModelsResult = withContext(Dispatchers.IO) {
        val primaryUrl = config.modelsUrl()
        if (primaryUrl.isEmpty()) {
            return@withContext CustomProviderModelsResult(ok = false, error = "Enter a Server URL first.")
        }
        val candidates = listOfNotNull(primaryUrl, config.fallbackV1ModelsUrl()).distinct()
        var lastError = "Could not load models."
        val client = clientWithTimeout(config.timeoutSeconds)
        for (url in candidates) {
            val res = runCatching {
                val req = applyAuthAndHeaders(Request.Builder().url(url).get(), config, apiKey).build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        lastError = formatHttpFailure(resp.code, body, url)
                        null
                    } else {
                        parseModelsArray(body)
                    }
                }
            }.onFailure { e ->
                lastError = formatNetworkFailure(e, url)
            }.getOrNull()
            if (res != null && res.isNotEmpty()) {
                return@withContext CustomProviderModelsResult(ok = true, models = res)
            }
        }
        CustomProviderModelsResult(ok = false, error = lastError)
    }

    suspend fun testConnection(
        config: CustomProviderConfig,
        apiKey: String?,
    ): CustomProviderTestResult = withContext(Dispatchers.IO) {
        if (config.baseUrl.isBlank()) {
            return@withContext CustomProviderTestResult(ok = false, message = "Enter a Server URL first.")
        }
        val modelsRes = fetchModels(config, apiKey)
        if (modelsRes.ok) {
            val chosen = config.modelId.trim()
            val note = if (chosen.isNotEmpty() && chosen !in modelsRes.models) {
                "Connected (${modelsRes.models.size} models found). Tap a model chip or verify '$chosen'."
            } else {
                "Connected! Found ${modelsRes.models.size} model(s)."
            }
            return@withContext CustomProviderTestResult(
                ok = true,
                message = note,
                discoveredModels = modelsRes.models,
            )
        }
        // Some custom endpoints omit GET /models and only implement POST /chat/completions.
        val modelToProbe = config.modelId.trim()
        if (modelToProbe.isEmpty()) {
            return@withContext CustomProviderTestResult(
                ok = false,
                message = modelsRes.error ?: "Connection failed.",
            )
        }
        val probeMessages = JSONArray().put(
            JSONObject().put("role", "user").put("content", "Reply with OK"),
        )
        runCatching {
            val outcome = chatCompletion(config, apiKey, probeMessages, tools = null)
            val content = outcome.response.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
                .trim()
            CustomProviderTestResult(
                ok = true,
                message = "Connected to $modelToProbe${if (content.isNotEmpty()) " (\"${content.take(32)}\")" else "!"}",
            )
        }.getOrElse { e ->
            CustomProviderTestResult(
                ok = false,
                message = formatNetworkFailure(e, config.chatCompletionsUrl()),
            )
        }
    }

    suspend fun chatCompletion(
        config: CustomProviderConfig,
        apiKey: String?,
        messages: JSONArray,
        tools: JSONArray?,
    ): CustomChatCompletionOutcome = withContext(Dispatchers.IO) {
        val primary = config.chatCompletionsUrl()
        val urlCandidates = listOfNotNull(primary, config.fallbackV1ChatCompletionsUrl()).distinct()
        require(urlCandidates.isNotEmpty()) { "Custom provider URL is missing." }
        val model = config.modelId.trim()
        require(model.isNotEmpty()) { "Custom provider Model ID is missing." }

        val client = clientWithTimeout(config.timeoutSeconds)
        var lastError: Throwable? = null
        for (url in urlCandidates) {
            try {
                val res = executeChatCall(client, url, config, apiKey, model, messages, tools)
                return@withContext CustomChatCompletionOutcome(res, toolsRejectedFallbackUsed = false)
            } catch (e: HttpStatusException) {
                lastError = e
                // If endpoint rejects OpenAI `tools` payload, retry seamlessly without `tools`.
                if (tools != null && tools.length() > 0 && e.code in setOf(400, 422, 501)) {
                    try {
                        val fallbackRes = executeChatCall(client, url, config, apiKey, model, messages, tools = null)
                        return@withContext CustomChatCompletionOutcome(fallbackRes, toolsRejectedFallbackUsed = true)
                    } catch (e2: Throwable) {
                        lastError = e2
                    }
                }
                if (e.code != 404) throw IllegalStateException(e.message, e)
            } catch (e: Throwable) {
                lastError = e
                throw IllegalStateException(formatNetworkFailure(e, url), e)
            }
        }
        throw IllegalStateException(lastError?.let { formatNetworkFailure(it, primary) } ?: "Custom AI request failed.")
    }

    private fun executeChatCall(
        client: OkHttpClient,
        url: String,
        config: CustomProviderConfig,
        apiKey: String?,
        model: String,
        messages: JSONArray,
        tools: JSONArray?,
    ): JSONObject {
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.2)
            .put("max_tokens", 1024)
        if (tools != null && tools.length() > 0) {
            payload.put("tools", tools)
            payload.put("tool_choice", "auto")
        }
        val req = applyAuthAndHeaders(
            Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMedia)),
            config,
            apiKey,
        ).build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw HttpStatusException(resp.code, formatHttpFailure(resp.code, raw, url))
            }
            return JSONObject(raw)
        }
    }

    private fun parseModelsArray(rawJson: String): List<String> = runCatching {
        val obj = JSONObject(rawJson)
        val out = mutableListOf<String>()
        val data = obj.optJSONArray("data") ?: obj.optJSONArray("models")
        if (data != null) {
            for (i in 0 until data.length()) {
                val item = data.opt(i)
                val id = when (item) {
                    is JSONObject -> item.optString("id").ifBlank { item.optString("name") }
                    is String -> item
                    else -> ""
                }.trim()
                if (id.isNotEmpty()) out.add(id)
            }
        }
        out.distinct()
    }.getOrDefault(emptyList())

    private fun formatHttpFailure(code: Int, body: String, url: String): String {
        val detail = runCatching {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull() ?: body.take(180)
        return when (code) {
            401, 403 -> "Authentication failed ($code) at $url. Check your API key or custom headers. $detail"
            404 -> "Endpoint not found (404) at $url. Check the base URL (try appending /v1). $detail"
            else -> "Server returned HTTP $code from $url: $detail"
        }.trim()
    }

    private fun formatNetworkFailure(e: Throwable, url: String): String {
        val msg = e.localizedMessage.orEmpty()
        val lower = msg.lowercase()
        return when {
            "cleartext" in lower ->
                "Android blocked plain HTTP to $url. Use HTTPS (e.g. Cloudflare/Tailscale/ngrok tunnel) or a localhost / .local hostname."
            "failed to connect" in lower || "timeout" in lower || "unable to resolve" in lower ->
                "Cannot reach $url ($msg). Verify the server is running and reachable from your phone."
            else -> msg.ifBlank { "Request to $url failed (${e.javaClass.simpleName})." }
        }
    }

    private class HttpStatusException(val code: Int, message: String) : Exception(message)
}
