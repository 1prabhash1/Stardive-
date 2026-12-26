package com.example.core.live

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

const val GEMINI_4_LIVE_MODEL = "models/gemini-4-live"

data class LiveFunctionDeclaration(
    val name: String,
    val description: String,
    val parametersSchema: JSONObject? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name)
        .put("description", description)
        .apply {
            if (parametersSchema != null) {
                put("parameters", parametersSchema)
            }
        }
}

data class LiveSetupConfig(
    val model: String = GEMINI_4_LIVE_MODEL,
    val voiceName: String = "Puck",
    val systemInstruction: String,
    val tools: List<LiveFunctionDeclaration> = emptyList(),
    val resumptionHandle: String? = null,
)

data class LiveFunctionCall(
    val id: String,
    val name: String,
    val args: JSONObject,
)

sealed interface LiveServerEvent {
    data object SetupComplete : LiveServerEvent
    data class AudioChunk(val pcmBytes: ByteArray, val mimeType: String) : LiveServerEvent
    data class OutputText(val text: String) : LiveServerEvent
    data class InputTranscription(val text: String, val finished: Boolean) : LiveServerEvent
    data class OutputTranscription(val text: String, val finished: Boolean) : LiveServerEvent
    data object Interrupted : LiveServerEvent
    data object TurnComplete : LiveServerEvent
    data class ToolCall(val calls: List<LiveFunctionCall>) : LiveServerEvent
    data class ToolCallCancellation(val ids: List<String>) : LiveServerEvent
    data class GoAway(val timeLeft: String) : LiveServerEvent
    data class SessionResumptionUpdate(val newHandle: String?, val resumable: Boolean) : LiveServerEvent
    data class Reconnecting(val attempt: Int, val reason: String) : LiveServerEvent
    data class Error(val message: String, val recoverable: Boolean = false) : LiveServerEvent
}

/**
 * Pure JSON serializer/parser for Gemini Live API (BidiGenerateContent / BidiGenerateContentConstrained).
 */
object GeminiLiveProtocol {

    fun buildSetupMessage(config: LiveSetupConfig): JSONObject {
        val generationConfig = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .apply {
                if (config.voiceName.isNotBlank()) {
                    put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", config.voiceName),
                            ),
                        ),
                    )
                }
            }

        val setup = JSONObject()
            .put("model", config.model)
            .put("generationConfig", generationConfig)
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", config.systemInstruction)),
                ),
            )
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put(
                "sessionResumption",
                JSONObject().apply {
                    val handle = config.resumptionHandle
                    if (!handle.isNullOrBlank()) put("handle", handle)
                },
            )
            .put(
                "realtimeInputConfig",
                JSONObject().put(
                    "automaticActivityDetection",
                    JSONObject().put("disabled", false),
                ),
            )

        if (config.tools.isNotEmpty()) {
            val declarations = JSONArray()
            config.tools.forEach { declarations.put(it.toJson()) }
            setup.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
        }

        return JSONObject().put("setup", setup)
    }

    fun buildAudioInput(pcm16Bytes: ByteArray, sampleRate: Int = 16_000): JSONObject =
        JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("mimeType", "audio/pcm;rate=$sampleRate")
                    .put("data", Base64.encodeToString(pcm16Bytes, Base64.NO_WRAP)),
            ),
        )

    fun buildImageInput(jpegBytes: ByteArray): JSONObject =
        JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "video",
                JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", Base64.encodeToString(jpegBytes, Base64.NO_WRAP)),
            ),
        )

    fun buildTextInput(text: String): JSONObject =
        JSONObject().put(
            "realtimeInput",
            JSONObject().put("text", text),
        )

    fun buildAudioStreamEnd(): JSONObject =
        JSONObject().put(
            "realtimeInput",
            JSONObject().put("audioStreamEnd", true),
        )

    fun buildToolResponse(callId: String, name: String, responsePayload: JSONObject): JSONObject =
        JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", callId)
                        .put("name", name)
                        .put("response", responsePayload),
                ),
            ),
        )

    fun parseServerMessage(rawJson: String): List<LiveServerEvent> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return listOf(LiveServerEvent.Error("Malformed JSON from Gemini Live server.", recoverable = true))

        val events = mutableListOf<LiveServerEvent>()

        root.optJSONObject("error")?.let { err ->
            val msg = err.optString("message").ifBlank { "Gemini Live error ${err.optInt("code")}" }
            events += LiveServerEvent.Error(msg, recoverable = false)
            return events
        }

        if (root.has("setupComplete")) {
            events += LiveServerEvent.SetupComplete
        }

        root.optJSONObject("sessionResumptionUpdate")?.let { update ->
            val handle = update.optString("newHandle").takeIf { it.isNotBlank() }
            val resumable = update.optBoolean("resumable", handle != null)
            events += LiveServerEvent.SessionResumptionUpdate(newHandle = handle, resumable = resumable)
        }

        root.optJSONObject("goAway")?.let { goAway ->
            events += LiveServerEvent.GoAway(timeLeft = goAway.optString("timeLeft", "soon"))
        }

        root.optJSONObject("toolCall")?.let { toolCall ->
            val arr = toolCall.optJSONArray("functionCalls")
            if (arr != null && arr.length() > 0) {
                val calls = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").ifBlank { "call_$i" }
                        val name = obj.optString("name")
                        if (name.isNotBlank()) {
                            add(
                                LiveFunctionCall(
                                    id = id,
                                    name = name,
                                    args = obj.optJSONObject("args") ?: JSONObject(),
                                )
                            )
                        }
                    }
                }
                if (calls.isNotEmpty()) events += LiveServerEvent.ToolCall(calls)
            }
        }

        root.optJSONObject("toolCallCancellation")?.let { cancel ->
            val arr = cancel.optJSONArray("ids")
            if (arr != null && arr.length() > 0) {
                val ids = (0 until arr.length()).mapNotNull { i ->
                    arr.optString(i).takeIf { it.isNotBlank() }
                }
                if (ids.isNotEmpty()) events += LiveServerEvent.ToolCallCancellation(ids)
            }
        }

        root.optJSONObject("serverContent")?.let { content ->
            if (content.optBoolean("interrupted", false)) {
                events += LiveServerEvent.Interrupted
            }
            content.optJSONObject("inputTranscription")?.let { tr ->
                val text = tr.optString("text")
                val finished = tr.optBoolean("finished", false)
                if (text.isNotEmpty() || finished) {
                    events += LiveServerEvent.InputTranscription(text = text, finished = finished)
                }
            }
            content.optJSONObject("outputTranscription")?.let { tr ->
                val text = tr.optString("text")
                val finished = tr.optBoolean("finished", false)
                if (text.isNotEmpty() || finished) {
                    events += LiveServerEvent.OutputTranscription(text = text, finished = finished)
                }
            }
            content.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val text = part.optString("text")
                    if (text.isNotEmpty()) {
                        events += LiveServerEvent.OutputText(text)
                    }
                    part.optJSONObject("inlineData")?.let { inline ->
                        val mime = inline.optString("mimeType")
                        val b64 = inline.optString("data")
                        if (mime.startsWith("audio/") && b64.isNotEmpty()) {
                            val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                            if (decoded != null && decoded.isNotEmpty()) {
                                events += LiveServerEvent.AudioChunk(pcmBytes = decoded, mimeType = mime)
                            }
                        }
                    }
                }
            }
            if (content.optBoolean("turnComplete", false)) {
                events += LiveServerEvent.TurnComplete
            }
        }

        return events
    }

    private val queryKeyRegex = Regex("""([?&]key=)[^&\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val googleKeyRegex = Regex("""AIza[0-9A-Za-z_\-]{10,}""")

    /** Strips query-string API keys and AIza tokens before logging or showing errors. */
    fun redactApiKey(raw: String): String =
        raw
            .replace(queryKeyRegex, "$1[REDACTED]")
            .replace(googleKeyRegex, "AIza[REDACTED]")
}
