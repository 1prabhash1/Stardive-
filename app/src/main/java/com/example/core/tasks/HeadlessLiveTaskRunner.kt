package com.example.core.tasks

import android.content.Context
import com.example.speech.VoiceOutputStore
import com.example.core.actionmodels.ActionChoice
import com.example.core.actionmodels.ActionPreset
import com.example.core.actionmodels.ChatCompletionsActionModel
import com.example.core.actionmodels.FallbackActionModel
import com.example.core.agentloop.AgentLoop
import com.example.core.agentloop.AgentLoopConfig
import com.example.core.live.AndroidExternalAssistantApiRunner
import com.example.core.live.CustomProviderSessionRunner
import com.example.core.live.DirectGeminiKeyTokenProvider
import com.example.core.live.FirebaseGeminiLiveTransport
import com.example.core.live.GEMINI_4_LIVE_MODEL
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiLiveClient
import com.example.core.live.GeminiLiveSessionRunner
import com.example.core.live.LiveAuthMode
import com.example.core.live.LiveBackendClient
import com.example.core.live.LivePhoneTools
import com.example.core.live.LiveServerEvent
import com.example.core.live.LiveSetupConfig
import com.example.core.live.LiveTransport
import com.example.core.protocol.ActionModel
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.ExternalAssistantPrefs
import com.example.core.protocol.InteractionMode
import com.example.data.ActionCatalog
import com.example.data.CustomProviderStore
import com.example.data.SecretStore
import com.example.service.StardiveAccessibilityService
import com.example.service.StardiveSessionService
import com.example.service.tasks.TaskNotificationHelper
import com.example.speech.LiveAudioPlayer
import com.example.ui.EngineMode
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull

interface ScheduledAiRunner {
    suspend fun runInstruction(
        task: ScheduledTaskEntity,
        onConfirmRisk: suspend (String) -> Boolean,
    ): StepExecutionResult
}

/**
 * Runs a scheduled task headlessly with ZERO microphone capture and ZERO screen capture.
 * Uses Gemini Live in text-only mode (or OpenRouter ActionLoop fallback) to execute the
 * self-contained task note, enforce RiskGate confirmations, verify results, and immediately
 * close the session back to Rest.
 */
class AndroidHeadlessAiRunner(
    private val context: Context,
) : ScheduledAiRunner {

    override suspend fun runInstruction(
        task: ScheduledTaskEntity,
        onConfirmRisk: suspend (String) -> Boolean,
    ): StepExecutionResult {
        val accessibility = StardiveAccessibilityService.instance.value
        val steps = TriggerCodec.stepsFromJson(task.actionStepsJson)

        // If the task has purely local non-AI steps and Accessibility isn't strictly required
        // (e.g. "remind me to charge") or is deterministic offline-capable without needing Live AI,
        // wait: when online, prefer Live AI if Accessibility is available; otherwise handle notifications cleanly.
        if (accessibility == null && steps.isNotEmpty() && !task.needsInternet) {
            return OfflineStepRunner.run(context, task, steps, onConfirmRisk)
        }
        if (accessibility == null) {
            if (steps.any { it is SavedActionStep.NotifyStep }) {
                return OfflineStepRunner.run(context, task, steps, onConfirmRisk)
            }
            return StepExecutionResult(false, "Accessibility Control is not enabled.")
        }

        val prefs = context.getSharedPreferences("stardive_prefs", Context.MODE_PRIVATE)
        val engineMode = EngineMode.fromWire(prefs.getString("engine_mode", null))
        val secretStore = SecretStore(context)

        if (engineMode == EngineMode.OFFLINE) {
            return if (steps.isNotEmpty()) {
                OfflineStepRunner.run(context, task, steps, onConfirmRisk)
            } else {
                val llm = com.example.core.offline.OfflineLlmEngine(context)
                val out = StringBuilder()
                val controller = com.example.core.offline.OfflineAgentController(
                    context = context,
                    phone = accessibility,
                    llmEngine = llm,
                    confirmAction = onConfirmRisk,
                    onSpeak = {},
                    onCaption = { msg -> out.append(msg) },
                    onStatus = { _, _ -> },
                )
                try {
                    controller.handleUtterance(task.fullInstruction)
                    val msg = out.toString().trim().ifBlank { "Offline task completed." }
                    StepExecutionResult(true, msg)
                } catch (t: Throwable) {
                    StepExecutionResult(false, t.localizedMessage ?: "Offline task failed.")
                } finally {
                    llm.unload()
                }
            }
        }

        if (engineMode == EngineMode.CUSTOM_PROVIDER) {
            val customCfg = CustomProviderStore(context).load()
            if (customCfg.isConfigured) {
                return runWithCustomProvider(task, accessibility, customCfg, secretStore, onConfirmRisk)
            }
        }

        if (engineMode == EngineMode.OPEN_ROUTER) {
            val orKey = secretStore.get(SecretStore.Name.OPENROUTER)
            if (!orKey.isNullOrBlank()) {
                return runWithOpenRouter(task, accessibility, secretStore, prefs, orKey)
            }
        }

        val liveAuthMode = LiveAuthMode.fromWire(prefs.getString("live_auth_mode", null))
        val firebaseReady = runCatching {
            FirebaseApp.getApps(context).firstOrNull() ?: FirebaseApp.initializeApp(context)
        }.getOrNull() != null
        val effective = LiveAuthMode.resolveEffective(
            selected = liveAuthMode,
            firebaseConfigured = firebaseReady,
            userKeySaved = secretStore.hasKey(SecretStore.Name.GEMINI),
        )

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport: LiveTransport = when (effective) {
            LiveAuthMode.FIREBASE_NO_KEY -> {
                if (!firebaseReady) {
                    val orKey = secretStore.get(SecretStore.Name.OPENROUTER)
                    if (!orKey.isNullOrBlank()) {
                        scope.cancel()
                        return runWithOpenRouter(task, accessibility, secretStore, prefs, orKey)
                    }
                    scope.cancel()
                    return if (steps.isNotEmpty()) {
                        OfflineStepRunner.run(context, task, steps, onConfirmRisk)
                    } else {
                        StepExecutionResult(false, "Neither Firebase Live nor Gemini API key is configured.")
                    }
                }
                FirebaseGeminiLiveTransport(scope = scope)
            }
            LiveAuthMode.USER_API_KEY -> {
                val key = secretStore.get(SecretStore.Name.GEMINI)
                if (key.isNullOrBlank()) {
                    scope.cancel()
                    return StepExecutionResult(false, "Gemini API key is missing.")
                }
                GeminiLiveClient(tokenProvider = DirectGeminiKeyTokenProvider { key }, scope = scope)
            }
            LiveAuthMode.BACKEND_RELAY -> {
                val url = prefs.getString("live_backend_url", "").orEmpty()
                if (url.isBlank()) {
                    scope.cancel()
                    return StepExecutionResult(false, "Live backend URL is not configured.")
                }
                GeminiLiveClient(
                    tokenProvider = LiveBackendClient(
                        backendBaseUrlProvider = { url },
                        clientAuthTokenProvider = { secretStore.get(SecretStore.Name.BACKEND_TOKEN) },
                    ),
                    scope = scope,
                )
            }
        }

        val completion = CompletableDeferred<StepExecutionResult>()
        val transcript = StringBuilder()
        val runner = GeminiLiveSessionRunner(
            client = transport,
            audioPlayer = LiveAudioPlayer(), // Never started -> no speaker playback/mic capture in background
            phone = accessibility,
            scope = scope,
            requireConfirmation = true,
            onStatus = { status ->
                if (status.phase == AgentPhase.ERROR) {
                    completion.complete(StepExecutionResult(false, status.detail.ifBlank { status.label }))
                }
            },
            onInputTranscript = { _, _ -> },
            onOutputTranscript = { text, finished ->
                if (finished && text.isNotBlank()) {
                    if (transcript.isNotEmpty()) transcript.append(' ')
                    transcript.append(text.trim())
                }
            },
            onTapRecorded = {},
            onConfirmRisk = onConfirmRisk,
            onFatalError = { msg ->
                completion.complete(StepExecutionResult(false, msg))
            },
            interactionModeProvider = { InteractionMode.ACT },
            onCustomTool = { name, args ->
                when (name) {
                    "read_notifications" -> AssistantToolHandlers.handleReadNotifications(context, args)
                    "reply_notification" -> AssistantToolHandlers.handleReplyNotification(context, args)
                    "draft_sms" -> AssistantToolHandlers.handleDraftSms(context, args)
                    "open_permission_settings" -> AssistantToolHandlers.handleOpenPermissionSettings(context, args)
                    "ask_other_ai_screenshot" -> AssistantToolHandlers.handleAskOtherAiScreenshot(context, args)
                    "save_lesson" -> AssistantToolHandlers.handleSaveLesson(context, args)
                    "check_app_update" -> AssistantToolHandlers.handleCheckAppUpdate(context, args)
                    "show_visual_card" -> AssistantToolHandlers.handleShowVisualCard(context, args)
                    "read_pdf_book" -> AssistantToolHandlers.handleReadPdfBook(context, args)
                    "lookup_contact" -> AssistantToolHandlers.handleLookupContact(context, args)
                    "send_direct_sms" -> AssistantToolHandlers.handleSendDirectSms(context, args)
                    "find_share_media" -> AssistantToolHandlers.handleFindShareMedia(context, args)
                    else -> null
                }
            },
            onNotifyUser = { title, body ->
                TaskNotificationHelper.postCustomReminder(context, task.id, title, body)
            },
            externalAssistantSettingsProvider = { ExternalAssistantPrefs.current(context) },
            onAskApiAssistant = AndroidExternalAssistantApiRunner(context)::ask,
        )

        return try {
            val selectedLiveModel = prefs.getString("gemini_live_model", GEMINI_4_LIVE_MODEL)
                ?.takeIf { it.isNotBlank() }
                ?.let { GeminiModelCatalog.normalizeResourceId(it) }
                ?: GEMINI_4_LIVE_MODEL
            runner.start(
                LiveSetupConfig(
                    model = selectedLiveModel,
                    systemInstruction = LivePhoneTools.systemInstruction(
                        allowScheduleCreation = false,
                        replyLanguageGuidance = VoiceOutputStore.buildReplyLanguageGuidance(context),
                    ),
                    tools = LivePhoneTools.declarations(includeScheduleTools = false),
                )
            )

            runner.setScheduledTaskCompletionGuard(
                instruction = task.fullInstruction,
                requireToolCall = true,
            ) { tools, finalReply, error ->
                if (!completion.isCompleted) {
                    if (error != null) {
                        completion.complete(StepExecutionResult(false, error))
                    } else {
                        val out = finalReply.ifBlank { transcript.toString().trim() }
                            .ifBlank { "Executed (${tools.distinct().joinToString(", ")}): ${task.summary}" }
                        completion.complete(StepExecutionResult(true, out))
                    }
                }
            }

            val prompt = buildString {
                append(TaskExecutionCoordinator.buildFiredInstruction(task))
                append("\n(Execute EVERY step right now using your tools and verify twice; do NOT reschedule with create_task.)")
            }
            runner.sendText(prompt)

            withTimeoutOrNull(90_000L) { completion.await() }
                ?: StepExecutionResult(false, "Scheduled Live task timed out.")
        } catch (e: Exception) {
            StepExecutionResult(false, e.localizedMessage ?: "Headless Live session error.")
        } finally {
            runner.clearScheduledTaskCompletionGuard()
            runner.stop()
            StardiveSessionService.clearConfirmation(context)
            scope.cancel()
        }
    }

    private suspend fun runWithOpenRouter(
        task: ScheduledTaskEntity,
        accessibility: StardiveAccessibilityService,
        secretStore: SecretStore,
        prefs: android.content.SharedPreferences,
        apiKey: String,
    ): StepExecutionResult {
        val choice = ActionChoice.fromRaw(prefs.getString("action_choice", null))
        val catalog = ActionCatalog(context)
        val model: ActionModel = ChatCompletionsActionModel.openRouterModel(
            id = choice.id,
            apiKey = apiKey,
            routing = catalog.routing.value,
            effort = catalog.effort(choice),
            providerTag = catalog.provider(choice),
            replyLanguageGuidanceProvider = { VoiceOutputStore.buildReplyLanguageGuidance(context) },
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val done = CompletableDeferred<StepExecutionResult>()
        val loop = AgentLoop(
            phone = accessibility,
            model = model,
            scope = scope,
            config = AgentLoopConfig(confirmationSeconds = 3, startsWhileSpeaking = false),
            onStatus = { status ->
                when (status.phase) {
                    AgentPhase.DONE -> done.complete(StepExecutionResult(true, status.detail.ifBlank { status.label }))
                    AgentPhase.ERROR -> done.complete(StepExecutionResult(false, status.detail.ifBlank { status.label }))
                    else -> Unit
                }
            },
            onTapRecorded = {},
            onUtterance = {},
            onPartial = {},
        )
        return try {
            loop.handleUtterance(TaskExecutionCoordinator.buildFiredInstruction(task))
            withTimeoutOrNull(60_000L) { done.await() }
                ?: StepExecutionResult(false, "Scheduled OpenRouter task timed out.")
        } finally {
            loop.cancel("Finished")
            scope.cancel()
        }
    }

    private suspend fun runWithCustomProvider(
        task: ScheduledTaskEntity,
        accessibility: StardiveAccessibilityService,
        customCfg: com.example.data.CustomProviderConfig,
        secretStore: SecretStore,
        onConfirmRisk: suspend (String) -> Boolean,
    ): StepExecutionResult {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val runner = CustomProviderSessionRunner(
            config = customCfg,
            apiKeyProvider = { secretStore.get(SecretStore.Name.CUSTOM_PROVIDER) },
            phone = accessibility,
            scope = scope,
            ttsSpeaker = null,
            allowScheduleCreation = false,
            requireConfirmation = !customCfg.unrestrictedMode,
            interactionModeProvider = { InteractionMode.ACT },
            onConfirmRisk = onConfirmRisk,
            onCustomTool = { name, args ->
                when (name) {
                    "read_notifications" -> AssistantToolHandlers.handleReadNotifications(context, args)
                    "reply_notification" -> AssistantToolHandlers.handleReplyNotification(context, args)
                    "draft_sms" -> AssistantToolHandlers.handleDraftSms(context, args)
                    "open_permission_settings" -> AssistantToolHandlers.handleOpenPermissionSettings(context, args)
                    "ask_other_ai_screenshot" -> AssistantToolHandlers.handleAskOtherAiScreenshot(context, args)
                    "save_lesson" -> AssistantToolHandlers.handleSaveLesson(context, args)
                    "check_app_update" -> AssistantToolHandlers.handleCheckAppUpdate(context, args)
                    "show_visual_card" -> AssistantToolHandlers.handleShowVisualCard(context, args)
                    "read_pdf_book" -> AssistantToolHandlers.handleReadPdfBook(context, args)
                    "lookup_contact" -> AssistantToolHandlers.handleLookupContact(context, args)
                    "send_direct_sms" -> AssistantToolHandlers.handleSendDirectSms(context, args)
                    "find_share_media" -> AssistantToolHandlers.handleFindShareMedia(context, args)
                    else -> null
                }
            },
            onNotifyUser = { title, body ->
                TaskNotificationHelper.postCustomReminder(context, task.id, title, body)
            },
            externalAssistantSettingsProvider = { ExternalAssistantPrefs.current(context) },
            onAskApiAssistant = AndroidExternalAssistantApiRunner(context)::ask,
            replyLanguageGuidanceProvider = { VoiceOutputStore.buildReplyLanguageGuidance(context) },
        )
        return try {
            val prompt = buildString {
                append(TaskExecutionCoordinator.buildFiredInstruction(task))
                append("\n(Execute EVERY step right now using your tools; do NOT reschedule with create_task.)")
            }
            withTimeoutOrNull(90_000L) { runner.executeTurnAwait(prompt) }
                ?: StepExecutionResult(false, "Scheduled Custom Provider task timed out.")
        } finally {
            runner.stop()
            scope.cancel()
        }
    }
}
