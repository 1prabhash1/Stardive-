package com.example.core.live

import android.content.Context
import com.example.data.ActionCatalog
import com.example.data.SecretStore
import com.example.speech.VoiceOutputStore
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WritingModelResponse(
    val modelLabel: String,
    val text: String,
)

/**
 * Detects pure writing/drafting commands and routes them to a free static text model
 * (OpenRouter `:free` / `$0` model when available, else Gemini `gemini-3.5-flash-lite`
 * via API key or Firebase AI Logic) instead of using a streaming Live or paid model.
 */
object WritingStaticModelRouter {

    private const val GEMINI_REST_BASE = "https://generativelanguage.googleapis.com/v1beta"
    private const val OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
    private const val SYSTEM_PROMPT =
        "You are Stardive's writing assistant. Write clear, well-structured, ready-to-use text that directly fulfills the user's request. Keep it natural and concise unless asked for length."

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val WRITING_START_PATTERN = Regex(
        """^(?:please\s+|can\s+you\s+|could\s+you\s+|help\s+me\s+)?(?:write|draft|compose|author|rewrite|rephrase|proofread)\b""",
    )

    private val WRITING_NOUN_PATTERN = Regex(
        """\b(?:essay|poem|poetry|story|letter|email|e-mail|paragraph|article|blog|speech|caption|bio|biography|cover\s+letter|leave\s+application|application|resume|summary|script|dialogue|slogan|tag\s*line|thank\s+you\s+note|invitation|haiku|rap|lyrics|report|proposal)\b""",
    )

    private val DEVICE_TYPING_EXCLUSION = Regex(
        """\b(?:into\s+the|in\s+the\s+(?:box|field|search|chat)|on\s+screen|in\s+whatsapp|in\s+messages|to\s+mom|to\s+dad|to\s+my\s+)\b""",
    )

    fun isWritingCommand(raw: String): Boolean {
        val text = raw.trim().lowercase().replace(Regex("""\s+"""), " ")
        if (text.length < 8) return false
        if (DEVICE_TYPING_EXCLUSION.containsMatchIn(text)) return false
        if (WRITING_START_PATTERN.containsMatchIn(text)) return true
        return text.startsWith("generate a ") && WRITING_NOUN_PATTERN.containsMatchIn(text) ||
            text.startsWith("create a ") && WRITING_NOUN_PATTERN.containsMatchIn(text) ||
            text.startsWith("give me a ") && WRITING_NOUN_PATTERN.containsMatchIn(text)
    }

    suspend fun generate(
        context: Context,
        prompt: String,
        secretStore: SecretStore,
        catalog: ActionCatalog,
    ): Result<WritingModelResponse> {
        val appContext = context.applicationContext
        val langGuidance = VoiceOutputStore.buildReplyLanguageGuidance(appContext)
        val systemPrompt = if (langGuidance.isBlank()) SYSTEM_PROMPT else "$SYSTEM_PROMPT $langGuidance"

        val errors = mutableListOf<String>()

        // 1. Prefer OpenRouter free static models when an OpenRouter key is configured.
        val openRouterKey = secretStore.get(SecretStore.Name.OPENROUTER)?.trim().orEmpty()
        if (openRouterKey.isNotEmpty()) {
            val candidates = pickFreeOpenRouterModels(catalog)
            for (modelId in candidates) {
                val res = callOpenRouter(openRouterKey, modelId, systemPrompt, prompt)
                res.onSuccess { text ->
                    return Result.success(WritingModelResponse(modelLabel = modelId, text = text))
                }.onFailure { err ->
                    errors += "$modelId: ${err.localizedMessage ?: "failed"}"
                }
            }
        }

        // 2. Fallback to Gemini 3.5 Flash Lite via saved Gemini API key (free tier static model).
        val geminiKey = secretStore.get(SecretStore.Name.GEMINI)?.trim().orEmpty()
        if (geminiKey.isNotEmpty()) {
            val res = callGeminiRest(geminiKey, WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE, systemPrompt, prompt)
            res.onSuccess { text ->
                return Result.success(
                    WritingModelResponse(
                        modelLabel = WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE,
                        text = text,
                    ),
                )
            }.onFailure { err ->
                errors += "gemini-3.5-flash-lite: ${err.localizedMessage ?: "failed"}"
            }
        }

        // 3. Fallback to Cloud Gemini via Firebase AI Logic (no API key required).
        val fbApp = runCatching {
            FirebaseApp.getApps(appContext).firstOrNull() ?: FirebaseApp.initializeApp(appContext)
        }.getOrNull()
        if (fbApp != null) {
            val res = callFirebaseGeminiStatic(WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE, systemPrompt, prompt)
            res.onSuccess { text ->
                return Result.success(
                    WritingModelResponse(
                        modelLabel = WorkCompletionVerifier.MODEL_GEMINI_35_FLASH_LITE,
                        text = text,
                    ),
                )
            }.onFailure { err ->
                errors += "firebase-gemini: ${err.localizedMessage ?: "failed"}"
            }
        }

        return Result.failure(
            IllegalStateException(
                errors.firstOrNull() ?: "No free static writing model is currently available.",
            ),
        )
    }

    private fun pickFreeOpenRouterModels(catalog: ActionCatalog): List<String> {
        val fromCatalog = catalog.models.value
            .filter { model ->
                model.id.endsWith(":free") ||
                    (model.inputPrice == "\$0" && model.outputPrice == "\$0")
            }
            .map { it.id }
            .take(3)
        val defaults = listOf(
            "openrouter/free",
            "meta-llama/llama-3.2-3b-instruct:free",
            "google/gemma-3-4b-it:free",
        )
        return (fromCatalog + defaults).distinct().take(4)
    }

    private suspend fun callOpenRouter(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        prompt: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("model", modelId)
            .put("stream", false)
            .put("temperature", 0.6)
            .put("max_tokens", 1200)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", prompt)),
            )
            .toString()

        val req = Request.Builder()
            .url(OPENROUTER_ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("HTTP-Referer", "https://github.com/DanielOu1208/stardive")
            .header("X-Title", "Stardive Android")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty().take(100)
                    throw IllegalStateException("HTTP ${resp.code}${if (msg.isNotBlank()) ": $msg" else ""}")
                }
                val answer = JSONObject(raw)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                    .trim()
                if (answer.isBlank()) throw IllegalStateException("Empty reply")
                answer
            }
        }
    }

    private suspend fun callGeminiRest(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        prompt: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))),
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", prompt))),
                ),
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.6)
                    .put("maxOutputTokens", 1200),
            )
            .toString()

        val encoded = URLEncoder.encode(modelId, "UTF-8")
        val req = Request.Builder()
            .url("$GEMINI_REST_BASE/models/$encoded:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Cache-Control", "no-store")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty().take(100)
                    throw IllegalStateException("HTTP ${resp.code}${if (msg.isNotBlank()) ": $msg" else ""}")
                }
                val answer = AndroidExternalAssistantApiRunner.parseGeminiRestText(raw)
                if (answer.isBlank()) throw IllegalStateException("Empty reply")
                answer
            }
        }
    }

    private suspend fun callFirebaseGeminiStatic(
        modelId: String,
        systemPrompt: String,
        prompt: String,
    ): Result<String> = try {
        val model = Firebase.ai.generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                maxOutputTokens = 1200
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content { text(systemPrompt) },
        )
        val answer = withTimeout(22_000L) {
            val sb = StringBuilder()
            model.generateContentStream(content { text(prompt) }).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) sb.append(delta)
            }
            sb.toString().trim()
        }
        if (answer.isBlank()) {
            Result.failure(IllegalStateException("Empty reply"))
        } else {
            Result.success(answer)
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        Result.failure(e)
    }
}
