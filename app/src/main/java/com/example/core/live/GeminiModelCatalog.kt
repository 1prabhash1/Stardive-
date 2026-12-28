package com.example.core.live

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

enum class GeminiModelCategory(val wire: String, val label: String) {
    LIVE("live", "Live"),
    STATIC("static", "Static");

    companion object {
        fun fromWire(raw: String?): GeminiModelCategory =
            entries.firstOrNull { it.wire == raw } ?: LIVE
    }
}

data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val description: String,
    val category: GeminiModelCategory,
    val isExample: Boolean = false,
) {
    val bareId: String get() = GeminiModelCatalog.bareId(id)
    val resourceId: String get() = GeminiModelCatalog.normalizeResourceId(id)
}

data class GeminiModelCheckResult(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = 0L,
)

/**
 * Curated example lists plus real Gemini REST / Live WebSocket fetching and
 * per-model availability verification using the user's Gemini API key.
 */
object GeminiModelCatalog {

    private const val REST_BASE = "https://generativelanguage.googleapis.com/v1beta"
    private const val LIVE_WS_BASE =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    private const val MAX_FETCH_PAGES = 3
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    val DEFAULT_LIVE_MODELS: List<GeminiModelOption> = listOf(
        GeminiModelOption(
            id = "gemini-4-live",
            displayName = "Gemini 4 Live",
            description = "Default real-time voice & vision model",
            category = GeminiModelCategory.LIVE,
            isExample = true,
        ),
        GeminiModelOption(
            id = "gemini-3.8-live",
            displayName = "Gemini 3.8 Live",
            description = "Low-latency live audio & phone tools",
            category = GeminiModelCategory.LIVE,
            isExample = true,
        ),
        GeminiModelOption(
            id = "gemini-3-flash-live",
            displayName = "Gemini 3 Flash Live",
            description = "Fast multimodal live stream",
            category = GeminiModelCategory.LIVE,
            isExample = true,
        ),
    )

    val DEFAULT_STATIC_MODELS: List<GeminiModelOption> = listOf(
        GeminiModelOption(
            id = WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
            displayName = "Gemini 4 Hydrogen",
            description = "Primary text & reasoning model",
            category = GeminiModelCategory.STATIC,
            isExample = true,
        ),
        GeminiModelOption(
            id = "gemini-4-carbon",
            displayName = "Gemini 4 Carbon",
            description = "Deep reasoning & analysis model",
            category = GeminiModelCategory.STATIC,
            isExample = true,
        ),
        GeminiModelOption(
            id = "gemini-4-argon",
            displayName = "Gemini 4 Argon",
            description = "Balanced text-out & vision model",
            category = GeminiModelCategory.STATIC,
            isExample = true,
        ),
        GeminiModelOption(
            id = WorkCompletionVerifier.MODEL_GEMINI_38_FLASH,
            displayName = "Gemini 3.8 Flash",
            description = "Fast general text-out model",
            category = GeminiModelCategory.STATIC,
            isExample = true,
        ),
        GeminiModelOption(
            id = WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE,
            displayName = "Gemini 3.5 Flash Lite",
            description = "Lightweight ultra-fast replies",
            category = GeminiModelCategory.STATIC,
            isExample = true,
        ),
    )

    fun bareId(raw: String): String =
        raw.trim().removePrefix("models/")

    fun normalizeResourceId(raw: String): String {
        val bare = bareId(raw)
        return if (bare.isEmpty()) GEMINI_4_LIVE_MODEL else "models/$bare"
    }

    fun defaultsFor(category: GeminiModelCategory): List<GeminiModelOption> =
        if (category == GeminiModelCategory.LIVE) DEFAULT_LIVE_MODELS else DEFAULT_STATIC_MODELS

    fun isLiveModelId(rawId: String): Boolean {
        val bare = bareId(rawId).lowercase()
        if (bare.isEmpty()) return false
        return DEFAULT_LIVE_MODELS.any { it.bareId == bare } ||
            bare.contains("live") ||
            bare.contains("native-audio")
    }

    fun displayNameFor(rawId: String, category: GeminiModelCategory): String {
        val bare = bareId(rawId)
        if (bare.isEmpty()) return if (category == GeminiModelCategory.LIVE) "Gemini 4 Live" else "Gemini 4 Hydrogen"
        val known = (DEFAULT_LIVE_MODELS + DEFAULT_STATIC_MODELS).firstOrNull { it.bareId == bare }
        return known?.displayName ?: humanizeModelId(bare)
    }

    /**
     * Fetches models available on [apiKey] from `GET /v1beta/models` and filters
     * them into [category] (Live vs Static text-out).
     */
    suspend fun fetchModels(
        apiKey: String,
        category: GeminiModelCategory,
    ): Result<List<GeminiModelOption>> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter or save a Gemini API key first."))
        }

        val collected = LinkedHashMap<String, GeminiModelOption>()
        var pageToken: String? = null
        var page = 0

        try {
            do {
                val url = buildString {
                    append("$REST_BASE/models?pageSize=100")
                    if (!pageToken.isNullOrBlank()) {
                        append("&pageToken=")
                        append(URLEncoder.encode(pageToken, "UTF-8"))
                    }
                }
                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", trimmedKey)
                    .header("Cache-Control", "no-store")
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = when (resp.code) {
                            400, 401, 403 -> "API key denied (${resp.code}). Check the key."
                            429 -> "Rate limited (429). Try again shortly."
                            else -> "Couldn’t fetch models (HTTP ${resp.code})."
                        }
                        return@withContext Result.failure(IllegalStateException(msg))
                    }
                    val root = JSONObject(body)
                    val arr = root.optJSONArray("models") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val option = parseModelOption(obj, category) ?: continue
                        collected.putIfAbsent(option.bareId, option)
                    }
                    pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
                }
                page++
            } while (pageToken != null && page < MAX_FETCH_PAGES)

            val sorted = collected.values.sortedWith(
                compareByDescending<GeminiModelOption> {
                    it.bareId.contains("gemini-4") || it.bareId.contains("gemini-3.8") || it.bareId.contains("gemini-3")
                }.thenBy { it.displayName.lowercase() },
            )
            Result.success(sorted)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Couldn’t connect to Gemini API to fetch models."))
        }
    }

    private fun parseModelOption(
        obj: JSONObject,
        targetCategory: GeminiModelCategory,
    ): GeminiModelOption? {
        val rawName = obj.optString("name").trim()
        val bare = bareId(rawName)
        if (bare.isEmpty()) return null
        val lower = bare.lowercase()

        // Skip non-conversational/utility endpoints.
        if (
            lower.contains("embedding") ||
            lower.contains("imagen") ||
            lower.contains("veo") ||
            lower.contains("aqa") ||
            lower.contains("moderation") ||
            lower.contains("bisect") ||
            lower.endsWith("-tts")
        ) {
            return null
        }

        val methodsJson = obj.optJSONArray("supportedGenerationMethods") ?: JSONArray()
        val methods = buildSet {
            for (i in 0 until methodsJson.length()) {
                add(methodsJson.optString(i))
            }
        }

        val isLive = methods.contains("bidiGenerateContent") ||
            lower.contains("-live") ||
            lower.contains("live-") ||
            lower.contains("realtime") ||
            lower.contains("native-audio")

        val isStatic = methods.contains("generateContent") && !lower.contains("native-audio")

        val matches = when (targetCategory) {
            GeminiModelCategory.LIVE -> isLive
            GeminiModelCategory.STATIC -> isStatic
        }
        if (!matches) return null

        val displayName = obj.optString("displayName")
            .trim()
            .ifBlank { humanizeModelId(bare) }
        val desc = obj.optString("description")
            .trim()
            .replace(Regex("\\s+"), " ")
            .take(90)
            .ifBlank {
                if (targetCategory == GeminiModelCategory.LIVE) "Live streaming model" else "Text generation model"
            }

        return GeminiModelOption(
            id = bare,
            displayName = displayName,
            description = desc,
            category = targetCategory,
            isExample = false,
        )
    }

    private fun humanizeModelId(id: String): String =
        id.split('-')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch -> ch.uppercaseChar() }
            }

    /**
     * Checks whether [model] actually works with [apiKey].
     * - For [GeminiModelCategory.STATIC]: sends a minimal `generateContent` request.
     * - For [GeminiModelCategory.LIVE]: verifies REST metadata and opens a brief WebSocket setup probe.
     */
    suspend fun checkModel(
        apiKey: String,
        model: GeminiModelOption,
    ): GeminiModelCheckResult = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext GeminiModelCheckResult(false, "Enter or save a Gemini API key to test.")
        }
        val bare = model.bareId
        val started = SystemClock.elapsedRealtime()
        when (model.category) {
            GeminiModelCategory.STATIC -> checkStaticModel(trimmedKey, bare, started)
            GeminiModelCategory.LIVE -> checkLiveModel(trimmedKey, bare, started)
        }
    }

    private fun checkStaticModel(
        apiKey: String,
        bareModelId: String,
        startedMs: Long,
    ): GeminiModelCheckResult {
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "OK")),
                    ),
                ),
            )
            .put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", 8),
            )
            .toString()

        val encodedModel = URLEncoder.encode(bareModelId, "UTF-8")
        val req = Request.Builder()
            .url("$REST_BASE/models/$encodedModel:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Cache-Control", "no-store")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        return try {
            client.newCall(req).execute().use { resp ->
                val elapsed = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    GeminiModelCheckResult(true, "Working · ${elapsed}ms", elapsed)
                } else {
                    GeminiModelCheckResult(false, parseHttpError(resp.code, body), elapsed)
                }
            }
        } catch (_: Exception) {
            GeminiModelCheckResult(false, "Couldn’t connect. Check internet.")
        }
    }

    private suspend fun checkLiveModel(
        apiKey: String,
        bareModelId: String,
        startedMs: Long,
    ): GeminiModelCheckResult {
        val encodedModel = URLEncoder.encode(bareModelId, "UTF-8")
        val metaReq = Request.Builder()
            .url("$REST_BASE/models/$encodedModel")
            .header("x-goog-api-key", apiKey)
            .header("Cache-Control", "no-store")
            .get()
            .build()

        try {
            client.newCall(metaReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val elapsed = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
                    return GeminiModelCheckResult(false, parseHttpError(resp.code, body), elapsed)
                }
                val methods = JSONObject(body).optJSONArray("supportedGenerationMethods")
                if (methods != null && methods.length() > 0) {
                    var supportsBidi = false
                    for (i in 0 until methods.length()) {
                        if (methods.optString(i) == "bidiGenerateContent") {
                            supportsBidi = true
                            break
                        }
                    }
                    if (!supportsBidi) {
                        val elapsed = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
                        return GeminiModelCheckResult(false, "Does not support Live streaming.", elapsed)
                    }
                }
            }
        } catch (_: Exception) {
            return GeminiModelCheckResult(false, "Couldn’t reach Gemini API.")
        }

        // Open a brief real WebSocket setup handshake to confirm the Live session accepts this model.
        val wsUrl = "$LIVE_WS_BASE?key=${URLEncoder.encode(apiKey, "UTF-8")}"
        val setupJson = JSONObject()
            .put(
                "setup",
                JSONObject()
                    .put("model", "models/$bareModelId")
                    .put(
                        "generationConfig",
                        JSONObject().put("responseModalities", JSONArray().put("AUDIO")),
                    ),
            )
            .toString()

        val probeResult = withTimeoutOrNull(7_000L) {
            suspendCancellableCoroutine { cont ->
                val done = AtomicBoolean(false)
                val req = Request.Builder().url(wsUrl).build()
                val ws = client.newWebSocket(
                    req,
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            webSocket.send(setupJson)
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            handleProbePayload(webSocket, text)
                        }

                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            handleProbePayload(webSocket, bytes.utf8())
                        }

                        private fun handleProbePayload(webSocket: WebSocket, payload: String) {
                            if (!done.compareAndSet(false, true)) return
                            val elapsed = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
                            runCatching { webSocket.close(1000, "probe done") }
                            if (payload.contains("setupComplete")) {
                                cont.resume(GeminiModelCheckResult(true, "Working · Live ready (${elapsed}ms)", elapsed))
                            } else {
                                val err = runCatching {
                                    JSONObject(payload).optJSONObject("error")?.optString("message")
                                }.getOrNull().orEmpty().take(90)
                                cont.resume(
                                    GeminiModelCheckResult(
                                        false,
                                        err.ifBlank { "Live setup rejected by server." },
                                        elapsed,
                                    ),
                                )
                            }
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(code, reason)
                            if (!done.compareAndSet(false, true)) return
                            val elapsed = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
                            cont.resume(
                                GeminiModelCheckResult(
                                    false,
                                    reason.trim().take(90).ifBlank { "Live session closed ($code)." },
                                    elapsed,
                                ),
                            )
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            if (!done.compareAndSet(false, true)) return
                            val elapsed = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
                            val msg = when (response?.code) {
                                401, 403 -> "Access denied (${response.code})."
                                404 -> "Live model not found (404)."
                                429 -> "Rate limited (429)."
                                else -> "Live connection failed."
                            }
                            cont.resume(GeminiModelCheckResult(false, msg, elapsed))
                        }
                    },
                )
                cont.invokeOnCancellation {
                    runCatching { ws.cancel() }
                }
            }
        }
        return probeResult ?: GeminiModelCheckResult(false, "Live check timed out.")
    }

    private fun parseHttpError(code: Int, body: String): String {
        val serverMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull().orEmpty().replace(Regex("\\s+"), " ").trim().take(90)

        return when (code) {
            404 -> "Not available on this API key (404)."
            401, 403 -> "Access denied (${code}). Check key permissions."
            429 -> "Rate limited or quota exceeded (429)."
            400 -> serverMsg.ifBlank { "Model rejected the test request (400)." }
            else -> serverMsg.ifBlank { "Model unavailable (HTTP $code)." }
        }
    }
}
