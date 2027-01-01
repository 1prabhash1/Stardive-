package com.example.core.diagnostics

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.core.execution.MultiStepTaskPlanner
import com.example.core.protocol.Observation
import com.example.core.protocol.ScreenProgressGuard
import com.example.core.system.SystemControlHelper
import com.example.core.system.SystemControlModeStore
import com.example.service.MediaProjectionCaptureService
import com.example.service.StardiveAccessibilityService
import com.example.service.tasks.AlarmPlanner
import com.example.service.tasks.TriggerWatcherService
import com.example.ui.EngineMode
import com.example.ui.SessionUiState

/**
 * Local, independent self-checking engine (no cloud/Firebase dependency required).
 *
 * 1. Task self-check: verifies real completion via Android system state, accessibility tree
 *    (error screens, unsent message drafts), and MultiStepTaskPlan completion counts.
 * 2. System diagnostics: reports factual GREEN/YELLOW/RED/GREY status across all 7 assistant
 *    categories with real failure reasons and actionable settings routes.
 */
object SelfCheckEngine {

    enum class SelfCheckVerdict {
        VERIFIED_SUCCESS,
        INCOMPLETE,
        MAX_RETRIES_REACHED,
    }

    data class TaskSelfCheckResult(
        val verdict: SelfCheckVerdict,
        val reason: String,
        val missingSubTasks: List<MultiStepTaskPlanner.SubTask> = emptyList(),
        val roundsUsed: Int = 1,
        val systemVerified: Boolean? = null,
        val draftStillPresent: Boolean = false,
        val errorOnScreen: String? = null,
    )

    fun verifyTaskCompletion(
        context: Context? = null,
        plan: MultiStepTaskPlanner.MultiStepTaskPlan? = null,
        observation: Observation? = null,
        expectedSettingKey: String? = null,
        expectedSettingOn: Boolean? = null,
        expectedSettingPercent: Int? = null,
        round: Int = 1,
        maxRounds: Int = DEFAULT_MAX_SELF_CHECK_ROUNDS,
        previousMissingCount: Int = Int.MAX_VALUE,
        requireDraftCleared: Boolean = false,
    ): TaskSelfCheckResult {
        val errorOnScreen = observation?.let { ScreenProgressGuard.detectErrorText(it) }
        val draftStillPresent = if (requireDraftCleared && observation != null) {
            hasUnsentMessageDraft(observation)
        } else {
            false
        }
        val systemCheckPair = if (context != null && !expectedSettingKey.isNullOrBlank()) {
            SystemControlHelper.verifySettingState(
                context = context,
                setting = expectedSettingKey,
                expectedOn = expectedSettingOn,
                expectedPercent = expectedSettingPercent,
            )
        } else {
            null
        }
        val systemVerified = systemCheckPair?.first
        val missing = plan?.missingTasks().orEmpty()

        val failureReasons = mutableListOf<String>()
        if (errorOnScreen != null) {
            failureReasons += "Screen shows error: \"$errorOnScreen\""
        }
        if (systemVerified == false) {
            failureReasons += systemCheckPair?.second?.ifBlank { null }
                ?: "System state for \"$expectedSettingKey\" did not match expected value"
        }
        if (draftStillPresent) {
            failureReasons += "Message draft is still unsent in the input box"
        }
        if (missing.isNotEmpty()) {
            failureReasons += "${missing.size} of ${plan?.totalCount ?: missing.size} task(s) not completed: " +
                missing.joinToString(", ") { it.targetKey.ifBlank { it.description } }
        }

        if (failureReasons.isEmpty()) {
            return TaskSelfCheckResult(
                verdict = SelfCheckVerdict.VERIFIED_SUCCESS,
                reason = "Independently verified complete.",
                roundsUsed = round,
                systemVerified = systemVerified,
                draftStillPresent = false,
                errorOnScreen = null,
            )
        }

        val noProgress = missing.isNotEmpty() && missing.size >= previousMissingCount && round >= maxRounds
        val exhausted = round >= maxRounds || noProgress
        return TaskSelfCheckResult(
            verdict = if (exhausted) SelfCheckVerdict.MAX_RETRIES_REACHED else SelfCheckVerdict.INCOMPLETE,
            reason = failureReasons.joinToString("; "),
            missingSubTasks = missing,
            roundsUsed = round,
            systemVerified = systemVerified,
            draftStillPresent = draftStillPresent,
            errorOnScreen = errorOnScreen,
        )
    }

    private fun hasUnsentMessageDraft(obs: Observation): Boolean {
        val hasSendButton = obs.elements.any { el ->
            val l = el.label.trim().lowercase()
            l == "send" || l.contains("send message") || el.identifier.lowercase().contains("send")
        }
        if (!hasSendButton) return false
        return obs.elements.any { el ->
            el.isTextInput && el.label.trim().isNotEmpty() &&
                !el.label.trim().equals("message", ignoreCase = true) &&
                !el.label.trim().equals("type a message", ignoreCase = true) &&
                !el.label.trim().equals("write a message", ignoreCase = true) &&
                !el.label.trim().equals("search", ignoreCase = true)
        }
    }

    enum class DiagnosticStatus(val label: String) {
        GREEN("Working"),
        YELLOW("Limited"),
        RED("Failed"),
        GREY("Not tested"),
    }

    data class DiagnosticCategoryResult(
        val id: String,
        val title: String,
        val status: DiagnosticStatus,
        val summary: String,
        val reason: String,
        val settingsRoute: String,
    )

    fun runDiagnostics(
        context: Context,
        uiState: SessionUiState,
    ): List<DiagnosticCategoryResult> {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val a11yConnected = StardiveAccessibilityService.instance.value != null || uiState.accessibilityConnected
        val hasOverlay = Settings.canDrawOverlays(context)
        val hasWriteSettings = Settings.System.canWrite(context)
        val hasProjection = MediaProjectionCaptureService.isReady.value || uiState.mediaProjectionReady
        val canA11yShot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && a11yConnected
        val speechAvailable = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
        val offlineModelsCount = runCatching {
            com.example.core.offline.OfflineModelCatalog.downloadedModelIds(context).size
        }.getOrDefault(0)
        val directSysControl = SystemControlModeStore.isDirectEnabled(context)
        val hasTorch = SystemControlHelper.hasFlashlight(context)
        val dndAccess = runCatching {
            context.getSystemService(android.app.NotificationManager::class.java)
                ?.isNotificationPolicyAccessGranted == true
        }.getOrDefault(false)
        val exactAlarms = AlarmPlanner.canScheduleExactAlarms(context)
        val hasNotifications = uiState.notificationsGranted
        val watcherRunning = TriggerWatcherService.isRunning || uiState.watcherServiceRunning

        val aiEngine = when (uiState.engineMode) {
            EngineMode.GEMINI_LIVE -> when {
                uiState.geminiKeySaved -> DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.GREEN,
                    summary = "Gemini Live configured",
                    reason = "API key saved and ready.",
                    settingsRoute = "api_setup",
                )
                uiState.firebaseLiveAvailable -> DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.YELLOW,
                    summary = "Requires API key or cloud auth",
                    reason = "No Gemini API key saved locally.",
                    settingsRoute = "api_setup",
                )
                else -> DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.RED,
                    summary = "Gemini engine unavailable",
                    reason = uiState.firebaseUnavailableReason.ifBlank { "No API key saved and cloud auth unavailable." },
                    settingsRoute = "api_setup",
                )
            }
            EngineMode.OPEN_ROUTER -> if (uiState.openRouterSaved) {
                DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.GREEN,
                    summary = "OpenRouter key ready",
                    reason = "OpenRouter API key is saved.",
                    settingsRoute = "api_setup",
                )
            } else {
                DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.RED,
                    summary = "OpenRouter key missing",
                    reason = "Add an OpenRouter API key to run online requests.",
                    settingsRoute = "api_setup",
                )
            }
            EngineMode.CUSTOM_PROVIDER -> if (uiState.customProviderConfig.baseUrl.isNotBlank()) {
                DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = if (uiState.customProviderKeySaved) DiagnosticStatus.GREEN else DiagnosticStatus.YELLOW,
                    summary = "Custom provider configured",
                    reason = if (uiState.customProviderKeySaved) "Endpoint and key saved." else "Endpoint configured; API key missing.",
                    settingsRoute = "custom_provider",
                )
            } else {
                DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.RED,
                    summary = "Custom provider not configured",
                    reason = "Set a base URL and model ID.",
                    settingsRoute = "custom_provider",
                )
            }
            EngineMode.OFFLINE -> if (offlineModelsCount > 0) {
                DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.GREEN,
                    summary = "Offline ($offlineModelsCount model(s) ready)",
                    reason = "Local on-device model downloaded.",
                    settingsRoute = "offline_mode/MODELS",
                )
            } else {
                DiagnosticCategoryResult(
                    id = "ai_engine",
                    title = "AI Engine",
                    status = DiagnosticStatus.RED,
                    summary = "No offline model downloaded",
                    reason = "Download a local model to execute offline tasks.",
                    settingsRoute = "offline_mode/MODELS",
                )
            }
        }

        val permissions = when {
            hasMic && a11yConnected && (canA11yShot || hasProjection) -> DiagnosticCategoryResult(
                id = "permissions",
                title = "Permissions",
                status = DiagnosticStatus.GREEN,
                summary = "Core permissions granted",
                reason = "Microphone, accessibility, and screen capture ready.",
                settingsRoute = "permissions",
            )
            !hasMic || !a11yConnected -> DiagnosticCategoryResult(
                id = "permissions",
                title = "Permissions",
                status = DiagnosticStatus.RED,
                summary = "Missing required permission(s)",
                reason = buildList {
                    if (!hasMic) add("Microphone denied")
                    if (!a11yConnected) add("Accessibility service disabled")
                }.joinToString(", "),
                settingsRoute = "permissions",
            )
            else -> DiagnosticCategoryResult(
                id = "permissions",
                title = "Permissions",
                status = DiagnosticStatus.YELLOW,
                summary = "Screen capture limited",
                reason = "Grant MediaProjection or enable Accessibility screenshots.",
                settingsRoute = "permissions",
            )
        }

        val systemControl = when {
            !directSysControl -> DiagnosticCategoryResult(
                id = "system_control",
                title = "System Control",
                status = DiagnosticStatus.YELLOW,
                summary = "Manual UI mode active",
                reason = "Direct System Control toggle is OFF; using Quick Settings UI automation.",
                settingsRoute = "settings",
            )
            hasWriteSettings && dndAccess && hasTorch -> DiagnosticCategoryResult(
                id = "system_control",
                title = "System Control",
                status = DiagnosticStatus.GREEN,
                summary = "Direct APIs authorized",
                reason = "Write settings, DND policy, and camera torch ready.",
                settingsRoute = "system_access",
            )
            else -> DiagnosticCategoryResult(
                id = "system_control",
                title = "System Control",
                status = DiagnosticStatus.YELLOW,
                summary = "Partially authorized",
                reason = buildList {
                    if (!hasWriteSettings) add("Modify system settings not granted")
                    if (!dndAccess) add("DND policy access not granted")
                    if (!hasTorch) add("No flash hardware detected")
                }.joinToString(", "),
                settingsRoute = "system_access",
            )
        }

        val automation = if (a11yConnected) {
            DiagnosticCategoryResult(
                id = "automation",
                title = "Automation",
                status = if (hasOverlay) DiagnosticStatus.GREEN else DiagnosticStatus.YELLOW,
                summary = if (hasOverlay) "Click, scroll & input ready" else "Automation ready (overlay off)",
                reason = if (hasOverlay) "Accessibility service and visual overlay active." else "Display over other apps is disabled; hints/overlay limited.",
                settingsRoute = "permissions",
            )
        } else {
            DiagnosticCategoryResult(
                id = "automation",
                title = "Automation",
                status = DiagnosticStatus.RED,
                summary = "Accessibility disconnected",
                reason = "Enable Stardive Accessibility Service for taps, scrolling, navigation, and text input.",
                settingsRoute = "permissions",
            )
        }

        val screenObservation = when {
            canA11yShot || hasProjection -> DiagnosticCategoryResult(
                id = "screen_observation",
                title = "Screen Observation",
                status = DiagnosticStatus.GREEN,
                summary = if (canA11yShot) "A11y capture + revision sync" else "MediaProjection ready",
                reason = "Revision-synced screen capture and node hierarchy inspection available.",
                settingsRoute = "permissions",
            )
            a11yConnected -> DiagnosticCategoryResult(
                id = "screen_observation",
                title = "Screen Observation",
                status = DiagnosticStatus.YELLOW,
                summary = "Accessibility tree only",
                reason = "Screenshot capture unavailable below API 30 without MediaProjection.",
                settingsRoute = "permissions",
            )
            else -> DiagnosticCategoryResult(
                id = "screen_observation",
                title = "Screen Observation",
                status = DiagnosticStatus.RED,
                summary = "Observation unavailable",
                reason = "Enable Accessibility Service and/or MediaProjection screen capture.",
                settingsRoute = "permissions",
            )
        }

        val voice = when {
            !hasMic -> DiagnosticCategoryResult(
                id = "voice",
                title = "Voice",
                status = DiagnosticStatus.RED,
                summary = "Microphone permission missing",
                reason = "Grant RECORD_AUDIO to enable speech recognition.",
                settingsRoute = "permissions",
            )
            speechAvailable -> DiagnosticCategoryResult(
                id = "voice",
                title = "Voice",
                status = DiagnosticStatus.GREEN,
                summary = "Speech recognition & TTS ready",
                reason = "Android SpeechRecognizer available and microphone permitted.",
                settingsRoute = "voice_output",
            )
            else -> DiagnosticCategoryResult(
                id = "voice",
                title = "Voice",
                status = DiagnosticStatus.YELLOW,
                summary = "System STT unavailable",
                reason = "Android SpeechRecognizer is missing; configure offline speech (TinyASR) or cloud STT.",
                settingsRoute = "offline_mode/SPEECH",
            )
        }

        val taskExecution = when {
            exactAlarms && hasNotifications && watcherRunning -> DiagnosticCategoryResult(
                id = "task_execution",
                title = "Task Execution",
                status = DiagnosticStatus.GREEN,
                summary = "Planner & verification active",
                reason = "Exact alarms, notifications, and watcher service running.",
                settingsRoute = "tasks",
            )
            !hasNotifications -> DiagnosticCategoryResult(
                id = "task_execution",
                title = "Task Execution",
                status = DiagnosticStatus.RED,
                summary = "Notifications disabled",
                reason = "Enable POST_NOTIFICATIONS for task alerts and results.",
                settingsRoute = "permissions",
            )
            else -> DiagnosticCategoryResult(
                id = "task_execution",
                title = "Task Execution",
                status = DiagnosticStatus.YELLOW,
                summary = "Partial background readiness",
                reason = buildList {
                    if (!exactAlarms) add("Exact alarms not permitted")
                    if (!watcherRunning) add("Trigger watcher idle")
                }.joinToString(", "),
                settingsRoute = "tasks",
            )
        }

        return listOf(
            aiEngine,
            permissions,
            systemControl,
            automation,
            screenObservation,
            voice,
            taskExecution,
        )
    }

    const val DEFAULT_MAX_SELF_CHECK_ROUNDS = 2
}
