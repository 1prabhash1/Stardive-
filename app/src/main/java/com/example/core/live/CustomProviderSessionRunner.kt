package com.example.core.live

import android.util.Base64
import com.example.core.agentloop.LocalCommand
import com.example.core.neural.StepLearningEngine
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.AgentStatus
import com.example.core.protocol.ExternalAssistantSettings
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenDrawingShape
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenHintBox
import com.example.core.protocol.ScreenProgressGuard
import com.example.core.safety.ScreenPrivacyGuard
import com.example.core.tasks.StepExecutionResult
import com.example.data.CustomProviderClient
import com.example.data.CustomProviderConfig
import com.example.speech.AndroidTtsSpeaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Autonomous OpenAI-compatible agent runner for user-hosted / custom AI servers.
 * Uses [LivePhoneTools] directly (OpenAI `tools`/`tool_calls` with automatic JSON/text fallback
 * for servers that omit native function calling) and honours [CustomProviderConfig.unrestrictedMode]
 * so the user's custom AI can perform any requested action on their behalf.
 */
class CustomProviderSessionRunner(
    private val config: CustomProviderConfig,
    private val apiKeyProvider: () -> String?,
    private val client: CustomProviderClient = CustomProviderClient(),
    private val phone: PhoneControl,
    private val scope: CoroutineScope,
    private val ttsSpeaker: AndroidTtsSpeaker? = null,
    private val allowScheduleCreation: Boolean = true,
    private val requireConfirmation: Boolean = true,
    private val interactionModeProvider: () -> InteractionMode = { InteractionMode.ACT },
    private val onStatus: (AgentStatus) -> Unit = {},
    private val onUtterance: (String) -> Unit = {},
    private val onPartialCaption: (String) -> Unit = {},
    private val onAssistantReply: (String) -> Unit = {},
    private val onTapRecorded: (String) -> Unit = {},
    private val onConfirmRisk: suspend (String) -> Boolean = { true },
    private val canDrawHints: () -> Boolean = { true },
    private val onHintBoxes: (List<ScreenHintBox>) -> Unit = {},
    private val onHintSwipe: (Float, Float, Float, Float, String) -> Unit = { _, _, _, _, _ -> },
    private val onDrawShapes: (List<ScreenDrawingShape>, Boolean, Long) -> Boolean = { _, _, _ -> false },
    private val onClearDrawings: () -> Unit = {},
    private val resolveHintBox: (ScreenElement, Int, String) -> ScreenHintBox = { el, num, lbl ->
        ScreenHintBox(
            left = el.x.toFloat(),
            top = el.y.toFloat(),
            right = (el.x + el.width).toFloat(),
            bottom = (el.y + el.height).toFloat(),
            number = num,
            label = lbl.ifBlank { el.label.take(24) },
        )
    },
    private val onCreateTask: (suspend (JSONObject) -> JSONObject)? = null,
    private val onCustomTool: (suspend (name: String, args: JSONObject) -> JSONObject?)? = null,
    private val onEnterRest: (() -> Unit)? = null,
    private val onNotifyUser: ((title: String, body: String) -> Unit)? = null,
    private val workVerifier: (suspend (work: String, allowSensitive: Boolean) -> WorkCompletionVerifier.Outcome)? = null,
    private val stepLearner: StepLearningEngine? = null,
    private val externalAssistantSettingsProvider: (() -> ExternalAssistantSettings)? = null,
    private val onAskApiAssistant: (suspend (ApiAssistantRequest) -> ApiAssistantResult)? = null,
    private val personalizationGuidanceProvider: () -> String = { "" },
    private val replyLanguageGuidanceProvider: () -> String = { "" },
    private val onProtectedScreenFallback: (suspend (instruction: String, reason: String) -> Boolean)? = null,
) {
    private val runMutex = Mutex()
    private val conversationHistory = mutableListOf<JSONObject>()
    private val progressGuard = ScreenProgressGuard()
    private val recentUserUtterances = mutableListOf<String>()
    private val compactedHistoryNotes = mutableListOf<String>()
    private val stopped = AtomicBoolean(false)

    @Volatile
    private var lastObservation: Observation? = null

    @Volatile
    private var currentJob: Job? = null

    fun submitUtterance(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || stopped.get()) return
        if (LocalCommand.parse(clean) == LocalCommand.REST) {
            onEnterRest?.invoke()
            return
        }
        if (LocalCommand.parse(clean) == LocalCommand.STOP) {
            cancelActiveCommand()
            return
        }
        currentJob?.cancel()
        currentJob = scope.launch(Dispatchers.IO) {
            runMutex.withLock {
                executeTurnInternal(clean)
            }
        }
    }

    suspend fun executeTurnAwait(text: String): StepExecutionResult = runMutex.withLock {
        val clean = text.trim()
        if (clean.isEmpty()) return@withLock StepExecutionResult(false, "Instruction is empty.")
        executeTurnInternal(clean)
    }

    fun cancelActiveCommand() {
        currentJob?.cancel()
        currentJob = null
        ttsSpeaker?.interrupt()
        onStatus(AgentStatus.Listening)
    }

    fun stop() {
        stopped.set(true)
        currentJob?.cancel()
        currentJob = null
        ttsSpeaker?.interrupt()
    }

    private suspend fun executeTurnInternal(userText: String): StepExecutionResult {
        ttsSpeaker?.interrupt()
        onPartialCaption("")
        onUtterance("You: $userText")
        recentUserUtterances.add(userText)
        while (recentUserUtterances.size > MAX_RECENT_UTTERANCES) recentUserUtterances.removeAt(0)
        com.example.core.memory.AssistantContextJournal.recordUserCommand(null, userText)
        progressGuard.reset()

        val unrestricted = config.unrestrictedMode
        onStatus(AgentStatus(AgentPhase.THINKING, "Thinking…", config.providerName))

        val initialObs = runCatching {
            if (unrestricted) {
                phone.observeApprovedSensitive(includeImage = config.sendScreenshots)
            } else {
                ScreenPrivacyGuard.sanitizeObservation(phone.observe(includeImage = config.sendScreenshots))
            }
        }.getOrNull()
        if (initialObs != null) {
            lastObservation = initialObs
            val blockedReason = initialObs.privacyBlockedReason
            if (!unrestricted && blockedReason != null && onProtectedScreenFallback != null) {
                if (onProtectedScreenFallback.invoke(userText, blockedReason)) {
                    onStatus(AgentStatus.Listening)
                    return StepExecutionResult(true, "Protected screen handled locally via Offline mode.")
                }
            }
        }

        val initialUserMsg = buildUserTurnMessage(
            userText = userText,
            obs = initialObs,
            includeImage = config.sendScreenshots && initialObs?.privacyBlockedReason == null,
        )
        conversationHistory.add(initialUserMsg)
        trimHistory()

        val toolsArray = buildOpenAiTools(LivePhoneTools.declarations(includeScheduleTools = allowScheduleCreation))
        var toolsSupportedByEndpoint = true
        var lastAssistantText = ""
        val executedTools = mutableListOf<String>()
        var forceNoToolRetryCount = 0
        var selfChecksDone = 0
        var lastToolBlockedOrDeclined = false
        var lastApiModelUsed: String? = null

        try {
            for (step in 1..MAX_TOOL_STEPS) {
                if (stopped.get()) {
                    return StepExecutionResult(false, "Cancelled.")
                }

                val messagesPayload = buildMessagesPayload(
                    useInlineToolProtocol = !toolsSupportedByEndpoint,
                )
                val outcome = client.chatCompletion(
                    config = config,
                    apiKey = apiKeyProvider(),
                    messages = messagesPayload,
                    tools = if (toolsSupportedByEndpoint) toolsArray else null,
                )
                if (outcome.toolsRejectedFallbackUsed) {
                    toolsSupportedByEndpoint = false
                }

                val assistantMsg = extractAssistantMessage(outcome.response)
                val rawContent = extractTextContent(assistantMsg)
                val parsedNativeCalls = parseNativeToolCalls(assistantMsg)
                val parsedInlineCalls = if (parsedNativeCalls.isEmpty()) {
                    parseInlineToolCalls(rawContent)
                } else {
                    emptyList()
                }
                val toolCalls = if (parsedNativeCalls.isNotEmpty()) parsedNativeCalls else parsedInlineCalls

                if (toolCalls.isEmpty()) {
                    val reply = rawContent.trim()
                    if (reply.isNotEmpty()) {
                        lastAssistantText = reply
                    }
                    // Nudge if model instructs the user verbally or stalls instead of acting with tools.
                    val shouldRetryForDeflection = !lastToolBlockedOrDeclined &&
                        forceNoToolRetryCount < 2 &&
                        (GeminiLiveSessionRunner.shouldNudgeInstructionalDeflection(
                            assistantReply = reply,
                            executedTools = executedTools,
                            lastToolBlockedOrDeclined = lastToolBlockedOrDeclined,
                        ) || (executedTools.isEmpty() &&
                            (GeminiLiveSessionRunner.shouldNudgeActionStall(userText, reply, executedTools) ||
                                GeminiLiveSessionRunner.shouldNudgeFormRefusal(userText, reply))))
                    if (shouldRetryForDeflection) {
                        forceNoToolRetryCount++
                        conversationHistory.add(JSONObject().put("role", "assistant").put("content", reply))
                        conversationHistory.add(
                            JSONObject().put("role", "user").put(
                                "content",
                                "ACTION REQUIRED: Do NOT instruct the user to tap buttons or open menus, and do NOT explain or ask clarifying questions. Execute the steps yourself right now using your tools (read_screen, open_app, open_url, tap, type_text, scroll, highlight, draw_shape)."
                            )
                        )
                        continue
                    }

                    if (
                        selfChecksDone < 1 &&
                        !lastToolBlockedOrDeclined &&
                        interactionModeProvider() == InteractionMode.ACT &&
                        GeminiLiveSessionRunner.shouldVerifyCompletedWork(userText, executedTools, reply)
                    ) {
                        selfChecksDone++
                        onStatus(AgentStatus(AgentPhase.THINKING, "Self-checking…", userText.take(40)))
                        delay(450L)
                        val freshObs = runCatching {
                            if (unrestricted) {
                                phone.observeApprovedSensitive(includeImage = config.sendScreenshots)
                            } else {
                                ScreenPrivacyGuard.sanitizeObservation(phone.observe(includeImage = config.sendScreenshots))
                            }
                        }.getOrNull()
                        if (freshObs != null) {
                            lastObservation = freshObs
                        }
                        if (reply.isNotEmpty()) {
                            conversationHistory.add(JSONObject().put("role", "assistant").put("content", reply))
                        }
                        val selfCheckPrompt = "SELF-CHECK: You reported that the job is completed for \"$userText\"" +
                            (if (reply.isNotBlank()) " (you said: \"${reply.take(140)}\"). " else ". ") +
                            "Inspect this LATEST screenshot and screen elements carefully — did the job REALLY complete? " +
                            "If anything is missing, unfinished, or showing an error, complete the remaining steps now using your tools. " +
                            "If it is genuinely complete, briefly confirm in one sentence."
                        conversationHistory.add(
                            buildUserTurnMessage(
                                userText = selfCheckPrompt,
                                obs = freshObs,
                                includeImage = config.sendScreenshots && freshObs?.privacyBlockedReason == null,
                            )
                        )
                        trimHistory()
                        continue
                    }

                    val finalMsg = lastAssistantText.ifBlank {
                        if (executedTools.isNotEmpty()) "Done (${executedTools.distinct().joinToString(", ")})." else "Completed."
                    }
                    conversationHistory.add(JSONObject().put("role", "assistant").put("content", finalMsg))
                    com.example.core.memory.AssistantContextJournal.recordAssistantReply(null, finalMsg)
                    trimHistory()
                    onAssistantReply(finalMsg)
                    val baseModelLabel = config.modelId.ifBlank { config.providerName }
                    val responderTag = buildString {
                        append(baseModelLabel)
                        lastApiModelUsed?.takeIf { it.isNotBlank() && !it.equals(baseModelLabel, ignoreCase = true) }?.let {
                            append(" · ").append(it)
                        }
                    }
                    onUtterance("Stardive [$responderTag]: $finalMsg")
                    if (config.speakReplies) {
                        ttsSpeaker?.speak(finalMsg)
                    }
                    onStatus(AgentStatus.Listening)
                    return StepExecutionResult(true, finalMsg)
                }

                // Append the assistant message before executing its tool calls so OpenAI chat history stays valid.
                if (parsedNativeCalls.isNotEmpty()) {
                    conversationHistory.add(sanitizeAssistantToolCallMessage(assistantMsg))
                } else {
                    conversationHistory.add(JSONObject().put("role", "assistant").put("content", rawContent))
                }

                for (call in toolCalls) {
                    if (stopped.get()) return StepExecutionResult(false, "Stopped.")
                    executedTools.add(call.name)
                    val burstFrames = mutableListOf<ByteArray>()
                    val result = LivePhoneTools.execute(
                        call = LiveFunctionCall(id = call.id, name = call.name, args = call.args),
                        phone = phone,
                        requireConfirmation = requireConfirmation && !unrestricted,
                        lastObservation = lastObservation,
                        interactionMode = interactionModeProvider(),
                        onStatus = onStatus,
                        onTapRecorded = onTapRecorded,
                        onImageCaptured = { bytes ->
                            if (bytes.isNotEmpty()) burstFrames.add(bytes)
                        },
                        onObservationUpdated = { obs -> lastObservation = obs },
                        onConfirmRisk = onConfirmRisk,
                        canDrawHints = canDrawHints,
                        onHintBoxes = onHintBoxes,
                        onHintSwipe = onHintSwipe,
                        onDrawShapes = onDrawShapes,
                        onClearDrawings = onClearDrawings,
                        resolveHintBox = resolveHintBox,
                        progressGuard = progressGuard,
                        onCreateTask = onCreateTask,
                        onCustomTool = onCustomTool,
                        onEnterRest = onEnterRest,
                        onNotifyUser = onNotifyUser,
                        rawUserUtterance = userText,
                        recentUserUtterances = recentUserUtterances.toList(),
                        unrestrictedMode = unrestricted,
                        stepLearner = stepLearner,
                        externalAssistantSettings = externalAssistantSettingsProvider?.invoke(),
                        onAskApiAssistant = onAskApiAssistant?.let { delegate ->
                            { req ->
                                delegate.invoke(req).also { apiRes ->
                                    if (apiRes is ApiAssistantResult.Answered) {
                                        lastApiModelUsed = apiRes.providerLabel
                                    }
                                }
                            }
                        },
                    )
                    val toolStatus = result.optString("status")
                    val protectedFallback = onProtectedScreenFallback
                    if (!unrestricted && toolStatus == "privacy_blocked" && protectedFallback != null) {
                        val reason = result.optString("reason", "protected screen")
                        val handledLocally = runCatching {
                            protectedFallback.invoke(userText, reason)
                        }.getOrDefault(false)
                        if (handledLocally) {
                            com.example.core.memory.AssistantContextJournal.recordToolAction(
                                context = null,
                                toolName = call.name,
                                target = "hybrid_offline_fallback",
                                status = "handled_locally_offline",
                                appPackage = lastObservation?.appPackage.orEmpty(),
                            )
                            onStatus(AgentStatus.Listening)
                            return StepExecutionResult(true, "Protected screen handled locally via Offline mode.")
                        }
                    }
                    val actionTarget = call.args.optString("target")
                        .ifBlank { call.args.optString("app") }
                        .ifBlank { call.args.optString("setting") }
                        .ifBlank { call.args.optString("key") }
                        .ifBlank { call.args.optString("url") }
                    com.example.core.memory.AssistantContextJournal.recordToolAction(
                        context = null,
                        toolName = call.name,
                        target = actionTarget,
                        status = toolStatus.ifBlank { "ok" },
                        appPackage = lastObservation?.appPackage.orEmpty(),
                    )
                    if (toolStatus == "target_not_found" || toolStatus == "user_declined") {
                        lastToolBlockedOrDeclined = true
                    } else if (call.name != "read_screen" && !toolStatus.contains("error", ignoreCase = true)) {
                        lastToolBlockedOrDeclined = false
                    }
                    if (parsedNativeCalls.isNotEmpty()) {
                        conversationHistory.add(
                            JSONObject()
                                .put("role", "tool")
                                .put("tool_call_id", call.id)
                                .put("content", result.toString())
                        )
                    } else {
                        conversationHistory.add(
                            JSONObject()
                                .put("role", "user")
                                .put("content", "Tool result (${call.name}): $result")
                        )
                    }
                    // Refresh image context (or burst photo sequence after screen changes) when allowed.
                    if (config.sendScreenshots && (unrestricted || lastObservation?.privacyBlockedReason == null)) {
                        if (burstFrames.size > 1) {
                            conversationHistory.add(buildBurstScreenshotContextMessage(burstFrames.takeLast(3)))
                        } else if (call.name == "read_screen" || burstFrames.isNotEmpty()) {
                            val imgBytes = burstFrames.lastOrNull() ?: lastObservation?.jpegBytes
                            if (imgBytes != null && imgBytes.isNotEmpty()) {
                                conversationHistory.add(buildScreenshotContextMessage(imgBytes))
                            }
                        }
                    }
                }
                trimHistory()
            }

            val modelTag = config.modelId.ifBlank { config.providerName }
            val fallbackMsg = "Reached maximum autonomous steps (${executedTools.distinct().joinToString(", ")})."
            onAssistantReply(fallbackMsg)
            onUtterance("Stardive [$modelTag]: $fallbackMsg")
            if (config.speakReplies) ttsSpeaker?.speak(fallbackMsg)
            onStatus(AgentStatus.Listening)
            return StepExecutionResult(true, fallbackMsg)
        } catch (ce: CancellationException) {
            onStatus(AgentStatus.Listening)
            throw ce
        } catch (e: Exception) {
            val modelTag = config.modelId.ifBlank { config.providerName }
            val errMsg = e.localizedMessage?.ifBlank { null } ?: "Custom AI request failed."
            onStatus(AgentStatus(AgentPhase.ERROR, "Custom AI error", errMsg.take(48)))
            onUtterance("Stardive [$modelTag]: $errMsg")
            return StepExecutionResult(false, errMsg)
        }
    }

    private fun buildMessagesPayload(useInlineToolProtocol: Boolean): JSONArray {
        val baseInstruction = buildString {
            append(
                LivePhoneTools.systemInstruction(
                    allowScheduleCreation = allowScheduleCreation,
                    unrestrictedMode = config.unrestrictedMode,
                    neuralGuidance = stepLearner?.buildPromptGuidance(lastObservation, recentUserUtterances.lastOrNull().orEmpty()).orEmpty(),
                    personalizationGuidance = personalizationGuidanceProvider(),
                    replyLanguageGuidance = replyLanguageGuidanceProvider(),
                    directSystemControlEnabled = com.example.core.system.SystemControlModeStore.directEnabled.value,
                )
            )
            val customExtra = config.systemPromptOverride.trim()
            if (customExtra.isNotEmpty()) {
                append("\n\nCUSTOM SERVER INSTRUCTIONS:\n")
                append(customExtra)
            }
            if (useInlineToolProtocol) {
                append(
                    "\n\nTOOL CALL FORMAT (fallback because native tool schema was rejected): " +
                        "To invoke a tool, respond ONLY with a JSON object {\"name\":\"<tool_name>\",\"arguments\":{...}} " +
                        "or {\"tool_calls\":[{\"name\":\"<tool_name>\",\"arguments\":{...}}]} with no extra text. " +
                        "Respond with plain natural language ONLY after the task is completely finished."
                )
            }
        }
        val journalBlock = com.example.core.memory.AssistantContextJournal.buildPromptSummary()
        val compactedBlock = if (compactedHistoryNotes.isNotEmpty()) {
            "\n\nEARLIER SESSION SUMMARY (compacted to keep long context):\n" +
                compactedHistoryNotes.takeLast(14).joinToString("\n") { "- $it" }
        } else {
            ""
        }
        val arr = JSONArray()
        arr.put(
            JSONObject().put(
                "role",
                "system",
            ).put(
                "content",
                buildString {
                    append(baseInstruction)
                    if (journalBlock.isNotBlank()) {
                        append("\n\n").append(journalBlock)
                    }
                    append(compactedBlock)
                }
            )
        )
        for (msg in conversationHistory) {
            arr.put(msg)
        }
        return arr
    }

    private fun buildUserTurnMessage(
        userText: String,
        obs: Observation?,
        includeImage: Boolean,
    ): JSONObject {
        val promptText = buildString {
            append(userText)
            if (obs != null) {
                val obsSummary = LivePhoneTools.observationJson(obs, interactionModeProvider())
                append("\n\nCURRENT LIVE SCREEN SNAPSHOT (replaces any earlier screen you saw — describe and act ONLY on this newest screen; if the target app/chat is already open, continue from here instead of restarting from Home):\n")
                append(obsSummary.toString())
            }
        }
        val jpeg = if (includeImage) obs?.jpegBytes else null
        return if (jpeg != null && jpeg.isNotEmpty()) {
            val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
            val parts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", promptText))
                .put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                )
            JSONObject().put("role", "user").put("content", parts)
        } else {
            JSONObject().put("role", "user").put("content", promptText)
        }
    }

    private fun buildScreenshotContextMessage(jpeg: ByteArray): JSONObject {
        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        val parts = JSONArray()
            .put(JSONObject().put("type", "text").put("text", "Updated screen snapshot:"))
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
            )
        return JSONObject().put("role", "user").put("content", parts)
    }

    private fun buildBurstScreenshotContextMessage(frames: List<ByteArray>): JSONObject {
        val parts = JSONArray()
            .put(
                JSONObject()
                    .put("type", "text")
                    .put("text", "Burst photos (${frames.size} frames) captured after website/screen update — analyze all frames and report exact results:")
            )
        for (frame in frames) {
            val b64 = Base64.encodeToString(frame, Base64.NO_WRAP)
            parts.put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
            )
        }
        return JSONObject().put("role", "user").put("content", parts)
    }

    private fun trimHistory() {
        while (conversationHistory.size > MAX_HISTORY_MESSAGES) {
            val dropped = conversationHistory.removeAt(0)
            summarizeDroppedMessage(dropped)?.let { note ->
                compactedHistoryNotes.add(note)
                while (compactedHistoryNotes.size > 20) compactedHistoryNotes.removeAt(0)
            }
        }
        // Ensure trimmed history never starts with an orphaned "tool" response message.
        while (conversationHistory.isNotEmpty() && conversationHistory.first().optString("role") == "tool") {
            conversationHistory.removeAt(0)
        }
    }

    private fun summarizeDroppedMessage(msg: JSONObject): String? {
        val role = msg.optString("role")
        val content = when (val raw = msg.opt("content")) {
            is String -> raw.trim()
            is JSONArray -> (0 until raw.length()).mapNotNull { i ->
                raw.optJSONObject(i)?.optString("text")?.takeIf { it.isNotBlank() }
            }.joinToString(" ").trim()
            else -> ""
        }
        if (content.isBlank() || content.startsWith("Updated screen snapshot:") || content.startsWith("Burst photos")) {
            return null
        }
        val snippet = content.lineSequence().firstOrNull().orEmpty().take(110)
        return when (role) {
            "user" -> "User: $snippet"
            "assistant" -> "You: $snippet"
            "tool" -> "Tool: $snippet"
            else -> null
        }
    }

    companion object {
        private const val MAX_TOOL_STEPS = 30
        private const val MAX_HISTORY_MESSAGES = 64
        private const val MAX_RECENT_UTTERANCES = 16

        internal data class ParsedToolCall(
            val id: String,
            val name: String,
            val args: JSONObject,
        )

        internal fun buildOpenAiTools(declarations: List<LiveFunctionDeclaration>): JSONArray {
            val arr = JSONArray()
            for (decl in declarations) {
                val params = decl.parametersSchema ?: JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject())
                val fn = JSONObject()
                    .put("name", decl.name)
                    .put("description", decl.description)
                    .put("parameters", params)
                arr.put(JSONObject().put("type", "function").put("function", fn))
            }
            return arr
        }

        private fun extractAssistantMessage(response: JSONObject): JSONObject {
            val choice0 = response.optJSONArray("choices")?.optJSONObject(0)
                ?: throw IllegalStateException("Custom AI response missing 'choices'.")
            return choice0.optJSONObject("message")
                ?: throw IllegalStateException("Custom AI choice missing 'message'.")
        }

        private fun sanitizeAssistantToolCallMessage(msg: JSONObject): JSONObject {
            val copy = JSONObject()
            copy.put("role", "assistant")
            val content = msg.opt("content")
            if (content == null || content == JSONObject.NULL) {
                copy.put("content", "")
            } else {
                copy.put("content", content)
            }
            msg.optJSONArray("tool_calls")?.let { copy.put("tool_calls", it) }
            return copy
        }

        private fun extractTextContent(msg: JSONObject): String {
            val raw = msg.opt("content") ?: return ""
            return when (raw) {
                is String -> raw
                is JSONArray -> buildString {
                    for (i in 0 until raw.length()) {
                        val part = raw.optJSONObject(i) ?: continue
                        val txt = part.optString("text")
                        if (txt.isNotEmpty()) {
                            if (isNotEmpty()) append('\n')
                            append(txt)
                        }
                    }
                }
                else -> ""
            }
        }

        internal fun parseNativeToolCalls(msg: JSONObject): List<ParsedToolCall> {
            val toolCallsArr = msg.optJSONArray("tool_calls") ?: return emptyList()
            val out = mutableListOf<ParsedToolCall>()
            for (i in 0 until toolCallsArr.length()) {
                val tc = toolCallsArr.optJSONObject(i) ?: continue
                val id = tc.optString("id").ifBlank { "call_$i" }
                val fn = tc.optJSONObject("function") ?: continue
                val name = fn.optString("name").trim()
                if (name.isEmpty()) continue
                val argsRaw = fn.opt("arguments")
                val argsObj = when (argsRaw) {
                    is JSONObject -> argsRaw
                    is String -> runCatching {
                        val trimmed = argsRaw.trim()
                        if (trimmed.isEmpty()) JSONObject() else JSONObject(trimmed)
                    }.getOrDefault(JSONObject())
                    else -> JSONObject()
                }
                out.add(ParsedToolCall(id = id, name = name, args = argsObj))
            }
            return out
        }

        internal fun parseInlineToolCalls(rawContent: String): List<ParsedToolCall> {
            val trimmed = rawContent.trim()
            if (trimmed.isEmpty()) return emptyList()
            val unwrapped = trimmed
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val candidateJson = extractFirstJsonObject(unwrapped) ?: return emptyList()
            return runCatching {
                val obj = JSONObject(candidateJson)
                val nestedCalls = obj.optJSONArray("tool_calls")
                if (nestedCalls != null) {
                    return@runCatching (0 until nestedCalls.length()).mapNotNull { idx ->
                        val item = nestedCalls.optJSONObject(idx) ?: return@mapNotNull null
                        val fn = item.optJSONObject("function") ?: item
                        val name = fn.optString("name").ifBlank { fn.optString("tool") }.trim()
                        if (name.isEmpty()) return@mapNotNull null
                        val rawArgs = fn.opt("arguments") ?: fn.opt("args")
                        val args = when (rawArgs) {
                            is JSONObject -> rawArgs
                            is String -> runCatching { JSONObject(rawArgs) }.getOrDefault(JSONObject())
                            else -> JSONObject()
                        }
                        ParsedToolCall("inline_$idx", name, args)
                    }
                }
                val singleName = obj.optString("name").ifBlank { obj.optString("tool") }.trim()
                if (singleName.isEmpty()) return@runCatching emptyList()
                val rawArgs = obj.opt("arguments") ?: obj.opt("args")
                val args = when (rawArgs) {
                    is JSONObject -> rawArgs
                    is String -> runCatching { JSONObject(rawArgs) }.getOrDefault(JSONObject())
                    else -> JSONObject()
                }
                listOf(ParsedToolCall("inline_0", singleName, args))
            }.getOrDefault(emptyList())
        }

        private fun extractFirstJsonObject(text: String): String? {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return text.substring(start, end + 1)
        }
    }
}
