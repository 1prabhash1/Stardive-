package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.actionmodels.ActionChoice
import com.example.core.actionmodels.ActionPreset
import com.example.core.actionmodels.ChatCompletionsActionModel
import com.example.core.actionmodels.FallbackActionModel
import com.example.core.actionmodels.OpenRouterRouting
import com.example.core.actionmodels.VoiceChoice
import com.example.core.agentloop.AgentLoop
import com.example.core.agentloop.AgentLoopConfig
import com.example.core.agentloop.LocalCommand
import com.example.core.live.AndroidExternalAssistantApiRunner
import com.example.core.live.CustomProviderSessionRunner
import com.example.core.live.DirectGeminiKeyTokenProvider
import com.example.core.live.FirebaseGeminiLiveTransport
import com.example.core.live.GEMINI_4_LIVE_MODEL
import com.example.core.live.GeminiLiveClient
import com.example.core.live.GeminiLiveProtocol
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.GeminiLiveSessionRunner
import com.example.core.live.LiveAuthMode
import com.example.core.live.LiveBackendClient
import com.example.core.live.LivePhoneTools
import com.example.core.live.LiveSetupConfig
import com.example.core.live.LiveTransport
import com.example.core.live.WorkCompletionVerifier
import com.example.core.neural.NeuralLearningSnapshot
import com.example.core.neural.StepLearningEngine
import com.example.core.visual.VisualSummary
import com.example.core.visual.WikipediaVisualClient
import com.google.firebase.FirebaseApp
import com.example.core.protocol.ActionModel
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.AgentStatus
import com.example.core.protocol.ApiAssistantOption
import com.example.core.protocol.AssistantFeature
import com.example.core.protocol.ClipboardAccess
import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.ExternalAiScreenshotSharer
import com.example.core.protocol.ExternalAssistantPrefs
import com.example.core.protocol.ExternalAssistantSettings
import com.example.core.protocol.FeatureRouteMode
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.ScreenDrawingShape
import com.example.core.protocol.SpeechEvent
import com.example.core.protocol.SpeechRecognizing
import com.example.core.safety.VoiceConfirmationParser
import com.example.core.tasks.AssistantMemoryRepository
import com.example.core.tasks.AssistantToolHandlers
import com.example.core.tasks.CreateTaskToolHandler
import com.example.core.tasks.LessonEntity
import com.example.core.tasks.MessageDraftEntity
import com.example.core.tasks.OfflineStepRunner
import com.example.core.tasks.ScheduledTaskEntity
import com.example.core.tasks.ScheduledTaskRepository
import com.example.core.tasks.TaskExecutionCoordinator
import com.example.core.tasks.TaskRunLogEntity
import com.example.core.tasks.TaskStatus
import com.example.core.tasks.TriggerEventSignal
import com.example.data.ActionCatalog
import com.example.data.CustomProviderClient
import com.example.data.CustomProviderConfig
import com.example.data.CustomProviderModelsResult
import com.example.data.CustomProviderStore
import com.example.data.CustomProviderTestResult
import com.example.data.FetchedModelOption
import com.example.data.FetchedModelsStore
import com.example.core.personalization.PersonalCategory
import com.example.core.personalization.PersonalInfoItem
import com.example.core.personalization.PersonalizationStore
import com.example.core.wakeword.WakeTriggerMode
import com.example.core.wakeword.WakeWordStore
import com.example.core.wakeword.ZeroMicWakeHelper
import com.example.data.KeyProvider
import com.example.data.SecretStore
import com.example.service.MediaProjectionCaptureService
import com.example.service.StardiveAccessibilityService
import com.example.service.StardiveNotificationListenerService
import com.example.service.StardiveSessionService
import com.example.service.WakeWordService
import com.example.service.tasks.AlarmPlanner
import com.example.service.tasks.TaskNotificationHelper
import com.example.service.tasks.TriggerWatcherService
import com.example.speech.AndroidSpeechRecognizer
import com.example.speech.AndroidTtsSpeaker
import com.example.speech.LiveAudioPlayer
import com.example.speech.MicCapture
import com.example.speech.OpenRouterSpeechRecognizer
import com.example.speech.SonioxSpeechRecognizer
import com.example.speech.VoiceAudioSession
import com.example.speech.VoiceOutputStore
import com.example.core.offline.HybridProtectedFallback
import com.example.core.offline.OfflineActionLogStore
import com.example.core.offline.OfflineAgentController
import com.example.core.offline.OfflineLlmEngine
import com.example.core.offline.OfflineModeStore
import com.example.core.offline.OfflineModelCatalog
import com.example.core.offline.TinyAsrCatalog
import com.example.core.offline.TinyAsrRecognizer
import com.example.core.offline.VoskCatalog
import com.example.core.offline.VoskOfflineRecognizer
import com.example.core.live.WritingStaticModelRouter
import com.example.core.protocol.AppVoiceAction
import com.example.core.protocol.AppVoiceCommandHandler
import com.example.core.tasks.StepExecutionResult
import com.example.ui.theme.AppThemeId
import com.example.ui.theme.AppThemeStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

enum class SessionLifecycle { IDLE, STARTING, RUNNING, STOPPING }

enum class EngineMode(val wire: String, val title: String) {
    GEMINI_LIVE("gemini_live", "Gemini 4 Live"),
    OPEN_ROUTER("open_router", "OpenRouter + STT"),
    CUSTOM_PROVIDER("custom_provider", "Custom AI Provider"),
    OFFLINE("offline", "Offline");

    companion object {
        fun fromWire(value: String?): EngineMode =
            entries.firstOrNull { it.wire == value } ?: GEMINI_LIVE
    }
}

data class SessionUiState(
    val lifecycle: SessionLifecycle = SessionLifecycle.IDLE,
    val status: AgentStatus = AgentStatus.Listening,
    val level: Float = 0f,
    val heard: String = "",
    val assistantCaption: String = "",
    val pendingConfirmation: String? = null,
    val utterances: List<String> = emptyList(),
    val problem: String = "",
    val engineMode: EngineMode = EngineMode.GEMINI_LIVE,
    val interactionMode: InteractionMode = InteractionMode.ACT,
    val liveAuthMode: LiveAuthMode = LiveAuthMode.FIREBASE_NO_KEY,
    val firebaseLiveAvailable: Boolean = true,
    val firebaseUnavailableReason: String = "",
    val geminiKeySaved: Boolean = false,
    val geminiModelCategory: GeminiModelCategory = GeminiModelCategory.LIVE,
    val geminiLiveModel: String = GEMINI_4_LIVE_MODEL,
    val geminiStaticModel: String = WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
    val liveBackendUrl: String = LiveBackendClient.DEFAULT_EMULATOR_BACKEND_URL,
    val liveBackendTokenSaved: Boolean = false,
    val customProviderConfig: CustomProviderConfig = CustomProviderConfig(),
    val customProviderKeySaved: Boolean = false,
    val actionChoice: ActionChoice = ActionChoice.DEFAULT,
    val voiceChoice: VoiceChoice = VoiceChoice.Automatic,
    val skipActionCountdowns: Boolean = false,
    val recentTaps: List<String> = emptyList(),
    val openRouterSaved: Boolean = false,
    val sonioxSaved: Boolean = false,
    val elevenLabsSaved: Boolean = false,
    val googleCloudTtsSaved: Boolean = false,
    val murfAiSaved: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val micPermissionGranted: Boolean = false,
    val overlayPermissionGranted: Boolean = false,
    val mediaProjectionReady: Boolean = false,
    val burstMediaProjectionEnabled: Boolean = false,
    val exactAlarmPermitted: Boolean = true,
    val phonePermissionGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val armedTaskCount: Int = 0,
    val waitingTaskCount: Int = 0,
    val watcherServiceRunning: Boolean = false,
    val notificationAccessEnabled: Boolean = false,
    val clipboardPermissionEnabled: Boolean = true,
    val monitoredAppNames: List<String> = emptyList(),
    val learnedLessonsCount: Int = 0,
    val neuralLearning: NeuralLearningSnapshot = NeuralLearningSnapshot(),
    val externalAssistantSettings: ExternalAssistantSettings = ExternalAssistantSettings(),
    val fetchedCapabilityModels: List<FetchedModelOption> = emptyList(),
    val installedAiAssistants: List<String> = emptyList(),
    val externalAiHelp: ExternalAiBridge.HelpAttemptState? = null,
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = "Hey Stardive",
    val wakeWordReady: Boolean = false,
    val wakeWordListening: Boolean = false,
    val wakeTriggerMode: WakeTriggerMode = WakeTriggerMode.OFFLINE_MIC,
    val autoStartOnExternalWake: Boolean = true,
    val zeroMicModeSupported: Boolean = false,
    val wakeWordWaitingForShake: Boolean = false,
    val wakeWordBurstListening: Boolean = false,
    val wakeWordLastError: String? = null,
    val personalizationEnabled: Boolean = false,
    val personalizationCount: Int = 0,
    val directSystemControlEnabled: Boolean = true,
    val activeVisualSummary: VisualSummary? = null,
) {
    val isRunning: Boolean get() = lifecycle == SessionLifecycle.RUNNING
    val isStarting: Boolean get() = lifecycle == SessionLifecycle.STARTING
    val isStopping: Boolean get() = lifecycle == SessionLifecycle.STOPPING
    val canConfigure: Boolean get() = lifecycle == SessionLifecycle.IDLE
}

class SessionController(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val secretStore = SecretStore(appContext)
    val catalog = ActionCatalog(appContext)
    private val customProviderStore = CustomProviderStore(appContext)
    private val customProviderClient = CustomProviderClient()
    private val workCompletionVerifier = WorkCompletionVerifier()
    private val apiAssistantRunner = AndroidExternalAssistantApiRunner(appContext)
    private val _navEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val navEvents: SharedFlow<String> = _navEvents.asSharedFlow()
    private var writingJob: Job? = null
    private var visualJob: Job? = null

    private val initialFirebaseStatus = checkFirebaseStatus()

    private val taskRepository = ScheduledTaskRepository.forContext(appContext)
    private val memoryRepository = AssistantMemoryRepository.forContext(appContext)
    private val stepLearningEngine = StepLearningEngine.forContext(appContext)
    val scheduledTasks: StateFlow<List<ScheduledTaskEntity>> = taskRepository.allTasks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )
    val taskLogs: StateFlow<List<TaskRunLogEntity>> = taskRepository.recentLogs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )
    val learnedLessons: StateFlow<List<LessonEntity>> = memoryRepository.allLessons.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )
    val activeDrafts: StateFlow<List<MessageDraftEntity>> = memoryRepository.activeDrafts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

    private val _uiState = MutableStateFlow(
        SessionUiState(
            engineMode = EngineMode.fromWire(prefs.getString(KEY_ENGINE_MODE, null)),
            interactionMode = InteractionMode.fromWire(prefs.getString(KEY_INTERACTION_MODE, null)),
            liveAuthMode = LiveAuthMode.fromWire(prefs.getString(KEY_LIVE_AUTH_MODE, null)),
            firebaseLiveAvailable = initialFirebaseStatus.first,
            firebaseUnavailableReason = initialFirebaseStatus.second,
            geminiKeySaved = secretStore.hasKey(SecretStore.Name.GEMINI),
            geminiModelCategory = GeminiModelCategory.fromWire(prefs.getString(KEY_GEMINI_MODEL_CATEGORY, null)),
            geminiLiveModel = prefs.getString(KEY_GEMINI_LIVE_MODEL, GEMINI_4_LIVE_MODEL)
                ?.takeIf { it.isNotBlank() }
                ?.let { GeminiModelCatalog.normalizeResourceId(it) }
                ?: GEMINI_4_LIVE_MODEL,
            geminiStaticModel = prefs.getString(KEY_GEMINI_STATIC_MODEL, WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN)
                ?.takeIf { it.isNotBlank() }
                ?.let { GeminiModelCatalog.bareId(it) }
                ?: WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
            liveBackendUrl = prefs.getString(KEY_LIVE_BACKEND_URL, LiveBackendClient.DEFAULT_EMULATOR_BACKEND_URL)
                ?.ifBlank { LiveBackendClient.DEFAULT_EMULATOR_BACKEND_URL }
                ?: LiveBackendClient.DEFAULT_EMULATOR_BACKEND_URL,
            liveBackendTokenSaved = secretStore.hasKey(SecretStore.Name.BACKEND_TOKEN),
            customProviderConfig = customProviderStore.load(),
            customProviderKeySaved = secretStore.hasKey(SecretStore.Name.CUSTOM_PROVIDER),
            actionChoice = ActionChoice.fromRaw(prefs.getString(KEY_ACTION_CHOICE, null)),
            voiceChoice = VoiceChoice.fromRaw(prefs.getString(KEY_VOICE_CHOICE, null)),
            skipActionCountdowns = prefs.getBoolean(KEY_SKIP_COUNTDOWNS, false),
            openRouterSaved = secretStore.hasKey(SecretStore.Name.OPENROUTER),
            sonioxSaved = secretStore.hasKey(SecretStore.Name.SONIOX),
            elevenLabsSaved = secretStore.hasKey(SecretStore.Name.ELEVENLABS),
            googleCloudTtsSaved = secretStore.hasKey(SecretStore.Name.GOOGLE_CLOUD_TTS),
            murfAiSaved = secretStore.hasKey(SecretStore.Name.MURF_AI),
            accessibilityConnected = StardiveAccessibilityService.instance.value != null,
            micPermissionGranted = hasMicPermission(),
            overlayPermissionGranted = Settings.canDrawOverlays(appContext),
            mediaProjectionReady = MediaProjectionCaptureService.isReady.value,
            burstMediaProjectionEnabled = MediaProjectionCaptureService.isReady.value &&
                MediaProjectionCaptureService.isBurstModeEnabled(appContext),
            exactAlarmPermitted = AlarmPlanner.canScheduleExactAlarms(appContext),
            phonePermissionGranted = hasPhonePermission(),
            notificationsGranted = hasNotificationPermission(),
            clipboardPermissionEnabled = ClipboardAccess.isEnabled(appContext),
            watcherServiceRunning = TriggerWatcherService.isRunning,
            notificationAccessEnabled = StardiveNotificationListenerService.isAccessEnabled(appContext),
            monitoredAppNames = StardiveNotificationListenerService.monitoredTargets.value.map { it.targetApp }.distinct(),
            externalAssistantSettings = ExternalAssistantPrefs.load(appContext),
            fetchedCapabilityModels = FetchedModelsStore.load(appContext),
            installedAiAssistants = ExternalAiBridge.discoverInstalled(appContext.packageManager),
            wakeWordEnabled = WakeWordStore.load(appContext).enabled,
            wakeWordPhrase = WakeWordStore.current(appContext).phrase,
            wakeWordReady = WakeWordStore.current(appContext).isReady,
            wakeWordListening = WakeWordService.isListening.value,
            wakeTriggerMode = WakeWordStore.current(appContext).triggerMode,
            autoStartOnExternalWake = WakeWordStore.current(appContext).autoStartOnExternalWake,
            zeroMicModeSupported = ZeroMicWakeHelper.isZeroMicModeSupported(appContext),
            wakeWordWaitingForShake = WakeWordService.isWaitingForShake.value,
            wakeWordBurstListening = WakeWordService.isBurstListening.value,
            personalizationEnabled = PersonalizationStore.load(appContext).enabled,
            personalizationCount = PersonalizationStore.current(appContext).items.size,
            directSystemControlEnabled = com.example.core.system.SystemControlModeStore.load(appContext),
        )
    )
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    // Dedicated lightweight flow for mic amplitude frames so HomeScreen doesn't recompose its entire tree.
    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    @Volatile
    private var lastLevelEmitMs: Long = 0L

    private fun emitAudioLevel(lvl: Float) {
        val clamped = lvl.coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        val prev = _audioLevel.value
        if (clamped == 0f && prev != 0f || kotlin.math.abs(clamped - prev) >= 0.015f || now - lastLevelEmitMs >= 32L) {
            lastLevelEmitMs = now
            _audioLevel.value = clamped
        }
    }

    @Volatile
    private var offlineStreamingActive = false

    private fun resetOfflineStreamingBubble() {
        offlineStreamingActive = false
    }

    private fun updateOfflineStreamingBubble(text: String, prefix: String = "Stardive: ") {
        val line = "$prefix$text"
        _uiState.update { s ->
            val updated = if (offlineStreamingActive && s.utterances.isNotEmpty() && s.utterances.last().startsWith(prefix)) {
                s.utterances.dropLast(1) + line
            } else {
                offlineStreamingActive = true
                (s.utterances + line).takeLast(40)
            }
            s.copy(assistantCaption = text, utterances = updated)
        }
    }

    private var activeLoop: AgentLoop? = null
    private var activeRecognizer: SpeechRecognizing? = null
    private var speechEventsJob: Job? = null
    private var micCapture: MicCapture? = null
    private var liveRunner: GeminiLiveSessionRunner? = null
    private var customRunner: CustomProviderSessionRunner? = null
    private val offlineLlmEngine = OfflineLlmEngine(appContext)
    private var offlineController: OfflineAgentController? = null
    private var offlineUtteranceJob: Job? = null
    private var ttsSpeaker: AndroidTtsSpeaker? = null
    private val voiceAudioSession = VoiceAudioSession(appContext)
    private var pendingConfirmDeferred: CompletableDeferred<Boolean>? = null
    private var scheduledOpenRouterCompletion: CompletableDeferred<StepExecutionResult>? = null
    private val sessionGeneration = AtomicLong(0L)

    init {
        VoiceOutputStore.load(appContext)
        OfflineModeStore.load(appContext)
        OfflineActionLogStore.load(appContext)
        StardiveSessionService.onStopRequested = {
            viewModelScope.launch { stopSession() }
        }
        StardiveSessionService.onConfirmDecision = { approved ->
            confirmPendingAction(approved)
        }
        StardiveSessionService.onInteractionModeChanged = { mode ->
            setInteractionMode(mode)
        }
        StardiveSessionService.onAiFeedbackDecision = { helpful ->
            if (helpful) {
                markExternalAiHelpful()
            } else {
                tryNextExternalAi()
            }
        }
        StardiveSessionService.onSelectExternalAi = { agentName ->
            selectExternalAi(agentName)
        }
        viewModelScope.launch {
            ExternalAiBridge.activeHelpSession.collect { attempt ->
                _uiState.update { it.copy(externalAiHelp = attempt) }
                if (attempt != null && (attempt.availableOptions.isNotEmpty() || attempt.nextAgentLabel.isNotBlank())) {
                    StardiveSessionService.showAiFeedback(appContext, attempt)
                } else {
                    StardiveSessionService.clearAiFeedback(appContext)
                }
            }
        }
        TaskExecutionCoordinator.liveListeningAiExecutor = { task, onConfirmRisk ->
            executeScheduledTaskWithListeningAi(task, onConfirmRisk)
        }
        TaskExecutionCoordinator.onRestRequested = {
            viewModelScope.launch {
                if (_uiState.value.isRunning || _uiState.value.isStarting) {
                    stopSession()
                }
            }
        }
        viewModelScope.launch {
            StardiveAccessibilityService.instance.collect { service ->
                _uiState.update { it.copy(accessibilityConnected = service != null) }
            }
        }
        if (!MediaProjectionCaptureService.isReady.value && MediaProjectionCaptureService.isBurstModeEnabled(appContext)) {
            MediaProjectionCaptureService.setBurstModeEnabled(appContext, false)
        }
        viewModelScope.launch {
            var previousReady = MediaProjectionCaptureService.isReady.value
            MediaProjectionCaptureService.isReady.collect { ready ->
                if (!ready && previousReady) {
                    MediaProjectionCaptureService.setBurstModeEnabled(appContext, false)
                    _uiState.update { it.copy(mediaProjectionReady = false, burstMediaProjectionEnabled = false) }
                } else {
                    _uiState.update { it.copy(mediaProjectionReady = ready) }
                }
                previousReady = ready
            }
        }
        viewModelScope.launch {
            MediaProjectionCaptureService.burstModeEnabled.collect { burst ->
                _uiState.update { it.copy(burstMediaProjectionEnabled = burst) }
            }
        }
        viewModelScope.launch {
            taskRepository.allTasks.collect { list ->
                val armed = list.count { TaskStatus.fromWire(it.status).keepsArmed }
                val waiting = list.count { TaskStatus.fromWire(it.status).isWaiting }
                _uiState.update {
                    it.copy(
                        armedTaskCount = armed,
                        waitingTaskCount = waiting,
                        watcherServiceRunning = TriggerWatcherService.isRunning,
                    )
                }
            }
        }
        viewModelScope.launch {
            StardiveNotificationListenerService.monitoredTargets.collect { targets ->
                _uiState.update {
                    it.copy(monitoredAppNames = targets.map { t -> t.targetApp }.filter { n -> n.isNotBlank() }.distinct())
                }
            }
        }
        viewModelScope.launch {
            memoryRepository.allLessons.collect { list ->
                _uiState.update { it.copy(learnedLessonsCount = list.size) }
            }
        }
        viewModelScope.launch {
            stepLearningEngine.snapshot.collect { snap ->
                _uiState.update { it.copy(neuralLearning = snap) }
            }
        }
        viewModelScope.launch {
            ExternalAssistantPrefs.state.collect { assistantPrefs ->
                _uiState.update { it.copy(externalAssistantSettings = assistantPrefs) }
            }
        }
        viewModelScope.launch {
            FetchedModelsStore.capabilityModels.collect { models ->
                _uiState.update { it.copy(fetchedCapabilityModels = models) }
            }
        }
        WakeWordService.onWakeWordTriggered = {
            viewModelScope.launch {
                if (_uiState.value.canConfigure) {
                    startSession()
                }
            }
        }
        viewModelScope.launch {
            WakeWordStore.state.collect { cfg ->
                _uiState.update {
                    it.copy(
                        wakeWordEnabled = cfg.enabled,
                        wakeWordPhrase = cfg.phrase,
                        wakeWordReady = cfg.isReady,
                        wakeTriggerMode = cfg.triggerMode,
                        autoStartOnExternalWake = cfg.autoStartOnExternalWake,
                    )
                }
            }
        }
        viewModelScope.launch {
            WakeWordService.isListening.collect { listening ->
                _uiState.update { it.copy(wakeWordListening = listening) }
            }
        }
        viewModelScope.launch {
            WakeWordService.isWaitingForShake.collect { waiting ->
                _uiState.update { it.copy(wakeWordWaitingForShake = waiting) }
            }
        }
        viewModelScope.launch {
            WakeWordService.isBurstListening.collect { burst ->
                _uiState.update { it.copy(wakeWordBurstListening = burst) }
            }
        }
        viewModelScope.launch {
            WakeWordService.lastError.collect { err ->
                _uiState.update { it.copy(wakeWordLastError = err) }
            }
        }
        viewModelScope.launch {
            PersonalizationStore.state.collect { cfg ->
                _uiState.update {
                    it.copy(
                        personalizationEnabled = cfg.enabled,
                        personalizationCount = cfg.items.size,
                    )
                }
            }
        }
        val initialWake = WakeWordStore.current(appContext)
        ZeroMicWakeHelper.syncDynamicWakeShortcut(appContext, initialWake.phrase)
        if (initialWake.usesBackgroundMic && hasMicPermission()) {
            WakeWordService.start(appContext)
        }
        viewModelScope.launch(Dispatchers.IO) {
            com.example.core.system.SafFileAccessStore.load(appContext)
            com.example.core.system.NotificationRulesStore.load(appContext)
            com.example.core.memory.AssistantContextJournal.load(appContext)
            com.example.core.memory.LongTermMemoryStore.load(appContext)
            AlarmPlanner.rescheduleAll(appContext)
            _uiState.update { it.copy(watcherServiceRunning = TriggerWatcherService.isRunning) }
        }
    }

    fun refreshEnvironmentState() {
        val (fbReady, fbReason) = checkFirebaseStatus()
        _uiState.update {
            it.copy(
                firebaseLiveAvailable = fbReady,
                firebaseUnavailableReason = fbReason,
                geminiKeySaved = secretStore.hasKey(SecretStore.Name.GEMINI),
                liveBackendTokenSaved = secretStore.hasKey(SecretStore.Name.BACKEND_TOKEN),
                customProviderConfig = customProviderStore.load(),
                customProviderKeySaved = secretStore.hasKey(SecretStore.Name.CUSTOM_PROVIDER),
                openRouterSaved = secretStore.hasKey(SecretStore.Name.OPENROUTER),
                sonioxSaved = secretStore.hasKey(SecretStore.Name.SONIOX),
                elevenLabsSaved = secretStore.hasKey(SecretStore.Name.ELEVENLABS),
                googleCloudTtsSaved = secretStore.hasKey(SecretStore.Name.GOOGLE_CLOUD_TTS),
                murfAiSaved = secretStore.hasKey(SecretStore.Name.MURF_AI),
                accessibilityConnected = StardiveAccessibilityService.instance.value != null,
                micPermissionGranted = hasMicPermission(),
                overlayPermissionGranted = Settings.canDrawOverlays(appContext),
                exactAlarmPermitted = AlarmPlanner.canScheduleExactAlarms(appContext),
                phonePermissionGranted = hasPhonePermission(),
                notificationsGranted = hasNotificationPermission(),
                watcherServiceRunning = TriggerWatcherService.isRunning,
                notificationAccessEnabled = StardiveNotificationListenerService.isAccessEnabled(appContext),
                monitoredAppNames = StardiveNotificationListenerService.monitoredTargets.value.map { it.targetApp }.filter { n -> n.isNotBlank() }.distinct(),
                installedAiAssistants = ExternalAiBridge.discoverInstalled(appContext.packageManager),
            )
        }
        if (Settings.canDrawOverlays(appContext)) {
            StardiveSessionService.ensureOverlayAttached(appContext)
        }
        val wakeCfg = WakeWordStore.current(appContext)
        if (wakeCfg.usesBackgroundMic && _uiState.value.canConfigure && hasMicPermission() && !WakeWordService.isListening.value) {
            WakeWordService.start(appContext)
        }
    }

    fun setEngineMode(mode: EngineMode) {
        if (!_uiState.value.canConfigure) return
        val prev = _uiState.value.engineMode
        if (mode == EngineMode.OFFLINE && prev != EngineMode.OFFLINE) {
            OfflineModeStore.rememberLastOnlineEngine(appContext, prev.wire)
        } else if (mode != EngineMode.OFFLINE) {
            OfflineModeStore.rememberLastOnlineEngine(appContext, mode.wire)
        }
        prefs.edit().putString(KEY_ENGINE_MODE, mode.wire).apply()
        _uiState.update { it.copy(engineMode = mode, problem = "") }
    }

    fun setLiveAuthMode(mode: LiveAuthMode) {
        if (!_uiState.value.canConfigure) return
        prefs.edit().putString(KEY_LIVE_AUTH_MODE, mode.wire).apply()
        _uiState.update { it.copy(liveAuthMode = mode, problem = "") }
    }

    fun setClipboardPermissionEnabled(enabled: Boolean) {
        ClipboardAccess.setEnabled(appContext, enabled)
        _uiState.update { it.copy(clipboardPermissionEnabled = enabled) }
    }

    fun setBurstMediaProjectionEnabled(enabled: Boolean) {
        MediaProjectionCaptureService.setBurstModeEnabled(appContext, enabled)
        _uiState.update { it.copy(burstMediaProjectionEnabled = enabled) }
    }

    fun setGeminiModelCategory(category: GeminiModelCategory) {
        prefs.edit().putString(KEY_GEMINI_MODEL_CATEGORY, category.wire).apply()
        _uiState.update { it.copy(geminiModelCategory = category) }
    }

    fun setGeminiLiveModel(modelId: String) {
        val normalized = GeminiModelCatalog.normalizeResourceId(modelId)
        prefs.edit().putString(KEY_GEMINI_LIVE_MODEL, normalized).apply()
        _uiState.update { it.copy(geminiLiveModel = normalized) }
    }

    fun setGeminiStaticModel(modelId: String) {
        val bare = GeminiModelCatalog.bareId(modelId).ifBlank { WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN }
        prefs.edit().putString(KEY_GEMINI_STATIC_MODEL, bare).apply()
        _uiState.update { it.copy(geminiStaticModel = bare) }
    }

    fun setAskApiFirst(enabled: Boolean) {
        val updated = ExternalAssistantPrefs.update(appContext) { it.copy(askApiFirst = enabled) }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setPreferredApiAssistant(option: ApiAssistantOption) {
        val updated = ExternalAssistantPrefs.update(appContext) {
            it.copy(preferredApiAssistant = option)
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setPreferredAppAssistant(appChoice: String) {
        val clean = appChoice.trim().ifBlank { "auto" }
        val updated = ExternalAssistantPrefs.update(appContext) {
            it.copy(preferredAppAssistant = clean)
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setAssistantFeatureEnabled(feature: AssistantFeature, enabled: Boolean) {
        val updated = ExternalAssistantPrefs.update(appContext) { cur ->
            cur.withFeatureEnabled(feature, enabled)
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun cycleAssistantFeatureRoute(feature: AssistantFeature) {
        val updated = ExternalAssistantPrefs.update(appContext) { cur ->
            val currentRoute = cur.routeFor(feature)
            val entries = FeatureRouteMode.entries
            val nextRoute = entries[(entries.indexOf(currentRoute) + 1) % entries.size]
            cur.withFeatureRoute(feature, nextRoute)
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setAssistantFeatureApiOverride(feature: AssistantFeature, apiOverride: ApiAssistantOption?) {
        val updated = ExternalAssistantPrefs.update(appContext) { cur ->
            cur.withFeatureApiOverride(feature, apiOverride)
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setAssistantFeatureAppOverride(feature: AssistantFeature, appOverride: String?) {
        val updated = ExternalAssistantPrefs.update(appContext) { cur ->
            cur.withFeatureAppOverride(feature, appOverride)
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setSpecificationEnabled(enabled: Boolean) {
        val updated = ExternalAssistantPrefs.update(appContext) { it.copy(specificationEnabled = enabled) }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setWakeTriggerMode(mode: WakeTriggerMode) {
        val resolvedMode = if (mode == WakeTriggerMode.NO_MIC_TRIGGERS &&
            !ZeroMicWakeHelper.isZeroMicModeSupported(appContext)
        ) {
            WakeTriggerMode.OFFLINE_MIC
        } else {
            mode
        }
        val updated = WakeWordStore.setTriggerMode(appContext, resolvedMode)
        if (updated.usesBackgroundMic && _uiState.value.canConfigure && hasMicPermission()) {
            WakeWordService.start(appContext)
        } else {
            WakeWordService.stop(appContext)
        }
    }

    fun setAutoStartOnExternalWake(autoStart: Boolean) {
        WakeWordStore.setAutoStartOnExternalWake(appContext, autoStart)
    }

    fun setAutoAmplifyEnabled(enabled: Boolean) {
        WakeWordStore.setAutoAmplifyEnabled(appContext, enabled)
    }

    fun setVoiceLockEnabled(enabled: Boolean) {
        WakeWordStore.setVoiceLockEnabled(appContext, enabled)
    }

    fun setShakeToListenEnabled(enabled: Boolean) {
        val updated = WakeWordStore.setShakeToListenEnabled(appContext, enabled)
        if (updated.usesBackgroundMic && _uiState.value.canConfigure && hasMicPermission()) {
            WakeWordService.refresh(appContext)
        }
    }

    fun setShakeListenSeconds(seconds: Int) {
        WakeWordStore.setShakeListenSeconds(appContext, seconds)
    }

    fun setShakeSensitivity(sensitivity: Float) {
        WakeWordStore.setShakeSensitivity(appContext, sensitivity)
    }

    fun setPersonalizationEnabled(enabled: Boolean) {
        PersonalizationStore.setEnabled(appContext, enabled)
    }

    fun addPersonalInfo(label: String, value: String, category: PersonalCategory) {
        PersonalizationStore.addItem(appContext, label, value, category)
    }

    fun updatePersonalInfo(id: String, label: String, value: String, category: PersonalCategory) {
        PersonalizationStore.updateItem(appContext, id, label, value, category)
    }

    fun deletePersonalInfo(id: String) {
        PersonalizationStore.deleteItem(appContext, id)
    }

    fun clearPersonalInfo() {
        PersonalizationStore.clearAll(appContext)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        if (enabled && WakeWordStore.current(appContext).triggerMode == WakeTriggerMode.NO_MIC_TRIGGERS) {
            WakeWordStore.setTriggerMode(appContext, WakeTriggerMode.OFFLINE_MIC)
        }
        val updated = WakeWordStore.setEnabled(appContext, enabled)
        if (updated.usesBackgroundMic && _uiState.value.canConfigure && hasMicPermission()) {
            WakeWordService.start(appContext)
        } else {
            WakeWordService.stop(appContext)
        }
    }

    fun setWakeWordPhrase(phrase: String) {
        val updated = WakeWordStore.setPhrase(appContext, phrase)
        ZeroMicWakeHelper.syncDynamicWakeShortcut(appContext, updated.phrase)
    }

    fun addCustomWakePhrase(phrase: String) {
        val updated = WakeWordStore.addCustomPhrase(appContext, phrase)
        ZeroMicWakeHelper.syncDynamicWakeShortcut(appContext, updated.phrase)
    }

    fun removeCustomWakePhrase(phrase: String) {
        val updated = WakeWordStore.removeCustomPhrase(appContext, phrase)
        ZeroMicWakeHelper.syncDynamicWakeShortcut(appContext, updated.phrase)
    }

    fun setWakeWordSensitivity(sensitivity: Float) {
        WakeWordStore.setSensitivity(appContext, sensitivity)
    }

    fun activateFromWakeWordIntent() {
        if (_uiState.value.canConfigure) {
            viewModelScope.launch { startSession() }
        }
    }

    fun activateFromZeroMicWake() {
        val cfg = WakeWordStore.current(appContext)
        if (cfg.autoStartOnExternalWake && _uiState.value.canConfigure) {
            viewModelScope.launch { startSession() }
        }
    }

    fun setAssistantFeatureNotNeeded(feature: AssistantFeature, notNeeded: Boolean) {
        val updated = ExternalAssistantPrefs.update(appContext) { cur ->
            cur.withFeatureConfig(feature) { cfg ->
                if (notNeeded) {
                    cfg.copy(enabled = false, modelOverride = null)
                } else {
                    cfg.copy(enabled = true)
                }
            }
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    fun setAssistantFeatureModelOverride(feature: AssistantFeature, modelOverride: String?) {
        val clean = modelOverride?.trim()?.takeIf { it.isNotEmpty() }
        val updated = ExternalAssistantPrefs.update(appContext) { cur ->
            cur.withFeatureConfig(feature) { cfg ->
                cfg.copy(enabled = true, modelOverride = clean)
            }
        }
        _uiState.update { it.copy(externalAssistantSettings = updated) }
    }

    /** Switches between Act (pointer) and Hint (encircle) modes live, even while talking. */
    fun setInteractionMode(mode: InteractionMode) {
        if (_uiState.value.interactionMode == mode) {
            StardiveSessionService.updateInteractionMode(appContext, mode)
            return
        }
        prefs.edit().putString(KEY_INTERACTION_MODE, mode.wire).apply()
        _uiState.update { it.copy(interactionMode = mode) }
        StardiveSessionService.updateInteractionMode(appContext, mode)
        if (mode == InteractionMode.ACT) {
            StardiveSessionService.clearVisuals()
        } else if (Settings.canDrawOverlays(appContext)) {
            StardiveSessionService.ensureOverlayAttached(appContext)
        }
    }

    private fun checkFirebaseStatus(): Pair<Boolean, String> = runCatching {
        val app = FirebaseApp.getApps(appContext).firstOrNull()
            ?: FirebaseApp.initializeApp(appContext)
        if (app != null) {
            true to ""
        } else {
            val hasAppId = appContext.resources.getIdentifier("google_app_id", "string", appContext.packageName) != 0
            val reason = if (!hasAppId) {
                "This APK was built without app/google-services.json. Add it and rebuild, or use your Gemini API key."
            } else {
                "Firebase failed to initialize on this device. Try your Gemini API key in Settings."
            }
            false to reason
        }
    }.getOrElse { e ->
        false to (e.localizedMessage ?: "Firebase failed to initialize (${e.javaClass.simpleName}).")
    }

    fun saveLiveBackendSettings(url: String, bearerToken: String?) {
        if (!_uiState.value.canConfigure) return
        val normalized = runCatching { LiveBackendClient.normalizedBaseUrl(url) }.getOrNull() ?: return
        prefs.edit().putString(KEY_LIVE_BACKEND_URL, normalized).apply()
        if (bearerToken != null) {
            if (bearerToken.isBlank()) {
                secretStore.remove(SecretStore.Name.BACKEND_TOKEN)
            } else {
                secretStore.set(bearerToken.trim(), SecretStore.Name.BACKEND_TOKEN)
            }
        }
        _uiState.update {
            it.copy(
                liveBackendUrl = normalized,
                liveBackendTokenSaved = secretStore.hasKey(SecretStore.Name.BACKEND_TOKEN),
                problem = "",
            )
        }
    }

    suspend fun testLiveBackend(url: String = _uiState.value.liveBackendUrl): Pair<Boolean, String> {
        val normalized = runCatching { LiveBackendClient.normalizedBaseUrl(url) }
            .getOrElse { return false to (it.localizedMessage ?: "Invalid backend URL") }
        val client = LiveBackendClient(
            backendBaseUrlProvider = { normalized },
            clientAuthTokenProvider = { secretStore.get(SecretStore.Name.BACKEND_TOKEN) },
        )
        return client.checkHealth()
    }

    fun saveCustomProviderConfig(
        config: CustomProviderConfig,
        apiKeyUpdate: String?,
        activateEngine: Boolean = false,
    ) {
        if (!_uiState.value.canConfigure) return
        customProviderStore.save(config)
        if (apiKeyUpdate != null) {
            if (apiKeyUpdate.isBlank()) {
                secretStore.remove(SecretStore.Name.CUSTOM_PROVIDER)
            } else {
                secretStore.set(apiKeyUpdate.trim(), SecretStore.Name.CUSTOM_PROVIDER)
            }
        }
        val nextEngine = if (activateEngine) EngineMode.CUSTOM_PROVIDER else _uiState.value.engineMode
        if (activateEngine) {
            prefs.edit().putString(KEY_ENGINE_MODE, EngineMode.CUSTOM_PROVIDER.wire).apply()
        }
        _uiState.update {
            it.copy(
                engineMode = nextEngine,
                customProviderConfig = customProviderStore.load(),
                customProviderKeySaved = secretStore.hasKey(SecretStore.Name.CUSTOM_PROVIDER),
                problem = "",
            )
        }
    }

    fun removeCustomProviderKey(): Boolean {
        val ok = secretStore.remove(SecretStore.Name.CUSTOM_PROVIDER)
        if (ok) refreshEnvironmentState()
        return ok
    }

    fun readCustomProviderKey(): String? = secretStore.get(SecretStore.Name.CUSTOM_PROVIDER)

    suspend fun testCustomProviderConnection(
        config: CustomProviderConfig,
        apiKeyOverride: String?,
    ): CustomProviderTestResult {
        val effectiveKey = apiKeyOverride?.trim()?.ifEmpty { null } ?: secretStore.get(SecretStore.Name.CUSTOM_PROVIDER)
        return customProviderClient.testConnection(config, effectiveKey)
    }

    suspend fun fetchCustomProviderModels(
        config: CustomProviderConfig,
        apiKeyOverride: String?,
    ): CustomProviderModelsResult {
        val effectiveKey = apiKeyOverride?.trim()?.ifEmpty { null } ?: secretStore.get(SecretStore.Name.CUSTOM_PROVIDER)
        return customProviderClient.fetchModels(config, effectiveKey)
    }

    fun sendTextCommand(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val state = _uiState.value
        if (LocalCommand.parse(trimmed) == LocalCommand.REST) {
            if (state.isRunning || state.isStarting) {
                viewModelScope.launch { stopSession() }
            }
            return true
        }
        // Strictly voice-only gate: typed text cannot modify app settings or theme.
        if (AppVoiceCommandHandler.parse(trimmed) != null) {
            val msg = "App changes are allowed by spoken voice command only."
            _uiState.update { s ->
                s.copy(
                    problem = "",
                    assistantCaption = msg,
                    utterances = (s.utterances + "You: $trimmed" + "Stardive: $msg").takeLast(40),
                )
            }
            return true
        }
        // Route writing commands to a free static model even when the assistant has not started.
        if (state.engineMode != EngineMode.OFFLINE && WritingStaticModelRouter.isWritingCommand(trimmed)) {
            runFreeStaticWritingCommand(trimmed)
            return true
        }
        // Fast local Gaming Mode / Level 1 touch gesture path (works in both Online & Offline modes without cloud latency).
        val gamingManager = com.example.core.gaming.GamingModeManager.shared(appContext)
        val quickGaming = gamingManager.fastParser.parse(trimmed, gamingModeActive = gamingManager.isEnabled())
        if (quickGaming !is com.example.core.gaming.ParsedGamingCommand.ComplexReasoning &&
            state.engineMode != EngineMode.OFFLINE
        ) {
            viewModelScope.launch {
                val outcome = gamingManager.handleCommand(trimmed, isOffline = false)
                if (outcome.handled) {
                    _uiState.update { s ->
                        s.copy(
                            problem = if (outcome.succeeded) "" else outcome.spokenMessage,
                            assistantCaption = outcome.spokenMessage,
                            utterances = (s.utterances + "You: $trimmed" + "Stardive: ${outcome.spokenMessage}").takeLast(40),
                        )
                    }
                }
            }
            return true
        }
        if (!state.isRunning) {
            _uiState.update { it.copy(problem = "Tap Talk first to start the assistant, then speak or type a command.") }
            return false
        }
        return when (state.engineMode) {
            EngineMode.GEMINI_LIVE -> sendLiveText(trimmed)
            EngineMode.CUSTOM_PROVIDER -> {
                val runner = customRunner ?: return false
                val phone = StardiveAccessibilityService.instance.value
                if (phone != null && HybridProtectedFallback.isAvailable(appContext)) {
                    viewModelScope.launch {
                        val reason = HybridProtectedFallback.currentScreenBlockReason(phone)
                        if (reason != null) {
                            runHybridProtectedOffline(trimmed, reason)
                        } else {
                            runner.submitUtterance(trimmed)
                        }
                    }
                    true
                } else {
                    runner.submitUtterance(trimmed)
                    true
                }
            }
            EngineMode.OPEN_ROUTER -> {
                activeLoop?.handleUtterance(trimmed)
                true
            }
            EngineMode.OFFLINE -> {
                val ctrl = offlineController ?: return false
                resetOfflineStreamingBubble()
                _uiState.update { s -> s.copy(utterances = (s.utterances + "You: $trimmed").takeLast(40)) }
                offlineUtteranceJob?.cancel()
                offlineUtteranceJob = viewModelScope.launch {
                    ctrl.handleUtterance(trimmed)
                }
                true
            }
        }
    }

    private fun runFreeStaticWritingCommand(prompt: String) {
        _uiState.update { s ->
            s.copy(
                problem = "",
                assistantCaption = "Drafting with free static model…",
                utterances = (s.utterances + "You: $prompt").takeLast(40),
                status = AgentStatus(AgentPhase.THINKING, "Writing…", "Free static model"),
            )
        }
        writingJob?.cancel()
        writingJob = viewModelScope.launch {
            val result = WritingStaticModelRouter.generate(
                context = appContext,
                prompt = prompt,
                secretStore = secretStore,
                catalog = catalog,
            )
            result.onSuccess { response ->
                val shortModel = response.modelLabel.substringAfterLast('/')
                _uiState.update { s ->
                    s.copy(
                        assistantCaption = response.text,
                        utterances = (s.utterances + "Stardive [Free Static · $shortModel]: ${response.text}").takeLast(40),
                        status = if (s.isRunning) AgentStatus.Listening else AgentStatus(AgentPhase.LISTENING, "Ready"),
                    )
                }
                if (VoiceOutputStore.current(appContext).speakRepliesInStaticModes) {
                    val speaker = ttsSpeaker ?: AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
                    speaker.speak(response.text.take(600))
                }
            }.onFailure { err ->
                val errMsg = err.localizedMessage ?: "Couldn't reach a free static writing model."
                _uiState.update { s ->
                    s.copy(
                        problem = errMsg,
                        assistantCaption = "",
                        status = if (s.isRunning) AgentStatus.Listening else AgentStatus(AgentPhase.ERROR, "Writing failed", errMsg),
                    )
                }
            }
        }
    }

    fun dismissVisualSummary() {
        _uiState.update { it.copy(activeVisualSummary = null) }
    }

    fun speakSlideText(text: String) {
        val speaker = ttsSpeaker ?: AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
        speaker.speak(text.take(600))
    }

    val gamingState: StateFlow<com.example.core.gaming.GamingModeState>
        get() = com.example.core.gaming.GamingModeManager.shared(appContext).state

    fun toggleGamingMode() {
        val manager = com.example.core.gaming.GamingModeManager.shared(appContext)
        if (manager.isEnabled()) {
            val out = manager.stopGamingMode()
            _uiState.update { it.copy(assistantCaption = out.spokenMessage) }
        } else {
            viewModelScope.launch {
                val obsPkg = runCatching {
                    StardiveAccessibilityService.instance.value?.observe(includeImage = false)?.appPackage
                }.getOrNull().orEmpty()
                val out = manager.startGamingMode(activePackage = obsPkg)
                manager.updateVoiceListening(_uiState.value.isRunning)
                _uiState.update { it.copy(assistantCaption = out.spokenMessage) }
            }
        }
    }

    fun exitGamingMode() {
        val out = com.example.core.gaming.GamingModeManager.shared(appContext).stopGamingMode()
        _uiState.update { it.copy(assistantCaption = out.spokenMessage) }
    }

    fun setGamingShortConfirmations(enabled: Boolean) {
        com.example.core.gaming.GamingModeManager.shared(appContext).setShortConfirmationsEnabled(enabled)
    }

    fun runQuickGamingGesture(type: com.example.core.gaming.GestureType) {
        viewModelScope.launch {
            val manager = com.example.core.gaming.GamingModeManager.shared(appContext)
            manager.updateVoiceListening(_uiState.value.isRunning)
            val outcome = manager.executeStructuredGesture(type = type)
            _uiState.update { s ->
                s.copy(
                    problem = if (outcome.succeeded) "" else outcome.spokenMessage,
                    assistantCaption = outcome.spokenMessage,
                )
            }
        }
    }

    fun runVisualWikipediaCommand(prompt: String) {
        _uiState.update { s ->
            s.copy(
                problem = "",
                assistantCaption = "Searching Wikipedia & visuals…",
                utterances = (s.utterances + "You: $prompt").takeLast(40),
                status = AgentStatus(AgentPhase.THINKING, "Searching…", "Wikipedia"),
            )
        }
        visualJob?.cancel()
        visualJob = viewModelScope.launch {
            val result = WikipediaVisualClient.fetchVisualSummary(prompt)
            result.onSuccess { summary ->
                _uiState.update { s ->
                    s.copy(
                        activeVisualSummary = summary,
                        assistantCaption = summary.slide1Extract,
                        utterances = (s.utterances + "Deepx: ${summary.fullTextResponse}").takeLast(40),
                        status = if (s.isRunning) AgentStatus.Listening else AgentStatus(AgentPhase.LISTENING, "Ready"),
                    )
                }
                if (VoiceOutputStore.current(appContext).speakRepliesInStaticModes) {
                    val speaker = ttsSpeaker ?: AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
                    speaker.speak(summary.slide1Extract.take(400))
                }
            }.onFailure { err ->
                val fallbackErr = err.localizedMessage ?: "Could not find Wikipedia summary for '$prompt'."
                _uiState.update { s ->
                    s.copy(
                        problem = fallbackErr,
                        assistantCaption = "",
                        status = if (s.isRunning) AgentStatus.Listening else AgentStatus(AgentPhase.ERROR, "Visual request failed", fallbackErr),
                    )
                }
            }
        }
    }

    /**
     * Executes an app-level modification ONLY for spoken voice utterances when the user
     * has enabled voice-only app modification permission.
     */
    private fun tryHandleVoiceAppCommand(spokenText: String): Boolean {
        val action = AppVoiceCommandHandler.parse(spokenText) ?: return false
        if (!OfflineModeStore.current(appContext).voiceModifyAppAllowed) {
            val msg = "Voice app changes are turned off in Settings."
            _uiState.update { s ->
                s.copy(
                    heard = "",
                    assistantCaption = msg,
                    utterances = (s.utterances + "You: $spokenText" + "Stardive: $msg").takeLast(40),
                )
            }
            return true
        }
        val confirmation = when (action) {
            is AppVoiceAction.ChangeTheme -> {
                val id = AppThemeId.fromWire(action.themeWire)
                AppThemeStore.selectTheme(appContext, id)
                "Changed app theme and logo to ${action.displayName}."
            }
            is AppVoiceAction.SwitchEngineMode -> {
                val target = if (action.engineWire == "online_restore") {
                    EngineMode.fromWire(OfflineModeStore.current(appContext).lastOnlineEngineWire)
                        .takeIf { it != EngineMode.OFFLINE } ?: EngineMode.GEMINI_LIVE
                } else {
                    EngineMode.fromWire(action.engineWire)
                }
                if (_uiState.value.canConfigure) {
                    setEngineMode(target)
                } else {
                    prefs.edit().putString(KEY_ENGINE_MODE, target.wire).apply()
                    _uiState.update { it.copy(engineMode = target) }
                    if (target == EngineMode.OFFLINE) {
                        OfflineModeStore.rememberLastOnlineEngine(appContext, _uiState.value.engineMode.wire)
                    } else {
                        OfflineModeStore.rememberLastOnlineEngine(appContext, target.wire)
                    }
                    viewModelScope.launch { stopSession() }
                }
                "Switched engine mode to ${target.title}."
            }
            is AppVoiceAction.SetSkipCountdowns -> {
                if (_uiState.value.engineMode == EngineMode.OFFLINE) {
                    OfflineModeStore.setSkipActionCountdowns(appContext, action.skip)
                } else {
                    setSkipActionCountdowns(action.skip)
                }
                if (action.skip) "Action countdowns are now skipped." else "Action countdowns are now enabled."
            }
            is AppVoiceAction.SetHybridProtectedFallback -> {
                OfflineModeStore.setHybridProtectedFallback(appContext, action.enabled)
                if (action.enabled) {
                    "Hybrid offline fallback enabled for protected screens."
                } else {
                    "Hybrid offline fallback disabled."
                }
            }
            is AppVoiceAction.SetSpeakReplies -> {
                VoiceOutputStore.setSpeakRepliesInStaticModes(appContext, action.enabled)
                if (action.enabled) "Voice replies turned on." else "Voice replies muted."
            }
            is AppVoiceAction.SetWifiOnlyDownloads -> {
                OfflineModeStore.setWifiOnlyDownloads(appContext, action.wifiOnly)
                if (action.wifiOnly) "Wi-Fi only downloads enabled." else "Wi-Fi only downloads turned off."
            }
            is AppVoiceAction.SetSpeechRate -> {
                VoiceOutputStore.setSpeechRate(appContext, action.rate)
                "Set speech speed to ${action.label}."
            }
            is AppVoiceAction.SetInteractionMode -> {
                setInteractionMode(action.mode)
                "Switched to ${action.mode.name.lowercase().replaceFirstChar { it.uppercase() }} mode."
            }
            is AppVoiceAction.NavigateTo -> {
                _navEvents.tryEmit(action.route)
                "Opening ${action.label}."
            }
        }
        OfflineActionLogStore.append(
            context = appContext,
            source = "VOICE_APP",
            action = "$spokenText → $confirmation",
            outcome = "OK",
        )
        _uiState.update { s ->
            s.copy(
                heard = "",
                assistantCaption = confirmation,
                utterances = (s.utterances + "You: $spokenText" + "Stardive: $confirmation").takeLast(40),
            )
        }
        if (VoiceOutputStore.current(appContext).speakRepliesInStaticModes) {
            val speaker = ttsSpeaker ?: AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
            speaker.speak(confirmation)
        }
        return true
    }

    fun pauseOrResumeTask(taskId: String, pause: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            taskRepository.setPaused(taskId, pause)
            AlarmPlanner.rescheduleAll(appContext)
            _uiState.update { it.copy(watcherServiceRunning = TriggerWatcherService.isRunning) }
        }
    }

    fun deleteScheduledTask(taskId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            AlarmPlanner.cancelTaskAlarm(appContext, taskId)
            TaskNotificationHelper.cancelAlert(appContext, taskId)
            taskRepository.deleteTask(taskId)
            AlarmPlanner.rescheduleAll(appContext)
            _uiState.update { it.copy(watcherServiceRunning = TriggerWatcherService.isRunning) }
        }
    }

    fun approveLateRun(taskId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            TaskNotificationHelper.cancelAlert(appContext, taskId)
            TaskExecutionCoordinator.executeTaskById(
                context = appContext,
                taskId = taskId,
                signal = TriggerEventSignal.ALARM_FIRED,
                isLateApproved = true,
            )
            refreshEnvironmentState()
        }
    }

    fun testFireTaskNow(taskId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            TaskExecutionCoordinator.executeTaskById(
                context = appContext,
                taskId = taskId,
                signal = TriggerEventSignal.MANUAL_TEST,
                isLateApproved = false,
            )
            refreshEnvironmentState()
        }
    }

    fun setNotificationTaskAllowGroups(taskId: String, allowGroups: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            taskRepository.setAllowGroupsForNotificationTask(taskId, allowGroups)
            AlarmPlanner.rescheduleAll(appContext)
        }
    }

    fun sendDraftReply(draft: MessageDraftEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val key = draft.notificationKey
            val sent = !key.isNullOrBlank() && StardiveNotificationListenerService.sendReplyNow(appContext, key, draft.draftText)
            if (sent) {
                memoryRepository.updateDraftStatus(draft.id, MessageDraftEntity.DRAFT_STATUS_SENT)
                TaskNotificationHelper.cancelDraftAlert(appContext, draft.id)
            } else {
                _uiState.update { it.copy(problem = "Couldn't send reply — the notification may have been dismissed.") }
            }
        }
    }

    fun discardDraft(draft: MessageDraftEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            memoryRepository.updateDraftStatus(draft.id, MessageDraftEntity.DRAFT_STATUS_DISCARDED)
            TaskNotificationHelper.cancelDraftAlert(appContext, draft.id)
        }
    }

    fun openSmsDraft(phoneNumber: String, messageBody: String, draftId: String? = null) {
        val opened = OfflineStepRunner.openPreFilledSms(appContext, phoneNumber, messageBody)
        if (!opened) {
            _uiState.update { it.copy(problem = "No SMS app found to open this pre-filled draft.") }
        }
        if (draftId != null && opened) {
            viewModelScope.launch(Dispatchers.IO) {
                memoryRepository.updateDraftStatus(draftId, MessageDraftEntity.DRAFT_STATUS_OPENED)
                TaskNotificationHelper.cancelDraftAlert(appContext, draftId)
            }
        }
    }

    fun deleteLesson(lessonId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            memoryRepository.deleteLesson(lessonId)
        }
    }

    fun clearAllLessons() {
        viewModelScope.launch(Dispatchers.IO) {
            memoryRepository.clearAllLessons()
        }
    }

    fun resetNeuralLearning() {
        viewModelScope.launch(Dispatchers.IO) {
            stepLearningEngine.reset()
        }
    }

    fun consolidateNeuralTraining() {
        viewModelScope.launch(Dispatchers.IO) {
            stepLearningEngine.consolidateTraining(maxSamples = 48)
        }
    }

    /**
     * Wakes Listening AI (either reusing an active session or starting from Rest)
     * and executes the scheduled task's full note as the command.
     * Returns null when hardware/foreground restrictions prevent starting Listening AI so
     * TaskExecutionCoordinator seamlessly falls back to AndroidHeadlessAiRunner.
     */
    private suspend fun executeScheduledTaskWithListeningAi(
        task: ScheduledTaskEntity,
        @Suppress("UNUSED_PARAMETER") onConfirmRisk: suspend (String) -> Boolean,
    ): StepExecutionResult? {
        var startedForTask = false
        var waitingStart = 0L
        while (_uiState.value.isStarting && waitingStart < 6_000L) {
            delay(100L)
            waitingStart += 100L
        }
        val initialLifecycle = _uiState.value.lifecycle
        if (initialLifecycle == SessionLifecycle.IDLE) {
            val prevProblem = _uiState.value.problem
            withContext(Dispatchers.Main.immediate) {
                startSession()
            }
            var waitReady = 0L
            while (_uiState.value.isStarting && waitReady < 10_000L) {
                delay(100L)
                waitReady += 100L
            }
            if (!_uiState.value.isRunning) {
                // Restore problem banner and let headless AI runner handle this execution.
                _uiState.update { it.copy(problem = prevProblem) }
                return null
            }
            startedForTask = true
        } else if (initialLifecycle != SessionLifecycle.RUNNING) {
            return null
        }

        val firedInstruction = TaskExecutionCoordinator.buildFiredInstruction(task)
        _uiState.update { s ->
            s.copy(utterances = (s.utterances + "Scheduled Task: $firedInstruction").takeLast(40))
        }

        return try {
            if (_uiState.value.engineMode == EngineMode.GEMINI_LIVE) {
                val runner = liveRunner ?: return null
                val completion = CompletableDeferred<StepExecutionResult>()
                runner.setScheduledTaskCompletionGuard(
                    instruction = task.fullInstruction,
                    requireToolCall = true,
                ) { tools, finalReply, error ->
                    if (!completion.isCompleted) {
                        if (error != null) {
                            completion.complete(StepExecutionResult(false, error))
                        } else {
                            val summaryMsg = finalReply.ifBlank {
                                "Executed (${tools.distinct().joinToString(", ")}): ${task.summary}"
                            }
                            completion.complete(StepExecutionResult(true, summaryMsg))
                        }
                    }
                }
                try {
                    val commandPrompt = buildString {
                        append(firedInstruction)
                        append("\n(Execute EVERY step right now using your tools and verify twice; do NOT reschedule with create_task.)")
                    }
                    if (!runner.sendText(commandPrompt)) {
                        return null
                    }
                    withTimeoutOrNull(90_000L) { completion.await() }
                        ?: StepExecutionResult(false, "Scheduled Listening AI task timed out.")
                } finally {
                    runner.clearScheduledTaskCompletionGuard()
                }
            } else if (_uiState.value.engineMode == EngineMode.CUSTOM_PROVIDER) {
                val runner = customRunner ?: return null
                withTimeoutOrNull(90_000L) {
                    runner.executeTurnAwait(
                        "$firedInstruction\n(Execute EVERY step right now using your tools; do NOT reschedule with create_task.)"
                    )
                } ?: StepExecutionResult(false, "Scheduled Custom Provider task timed out.")
            } else if (_uiState.value.engineMode == EngineMode.OFFLINE) {
                val ctrl = offlineController ?: return null
                ctrl.handleUtterance(firedInstruction)
                val msg = _uiState.value.assistantCaption.trim().ifBlank { "Offline task executed." }
                StepExecutionResult(true, msg)
            } else {
                val loop = activeLoop ?: return null
                val completion = CompletableDeferred<StepExecutionResult>()
                scheduledOpenRouterCompletion = completion
                try {
                    loop.handleUtterance(firedInstruction)
                    withTimeoutOrNull(90_000L) { completion.await() }
                        ?: StepExecutionResult(false, "Scheduled OpenRouter task timed out.")
                } finally {
                    if (scheduledOpenRouterCompletion === completion) {
                        scheduledOpenRouterCompletion = null
                    }
                }
            }
        } finally {
            if (startedForTask) {
                delay(450L)
                withContext(Dispatchers.Main.immediate) {
                    stopSession()
                }
            }
        }
    }

    private fun sendLiveText(text: String): Boolean {
        val phone = StardiveAccessibilityService.instance.value
        if (phone != null && HybridProtectedFallback.isAvailable(appContext)) {
            _uiState.update { s -> s.copy(utterances = (s.utterances + "You: $text").takeLast(40)) }
            viewModelScope.launch {
                val reason = HybridProtectedFallback.currentScreenBlockReason(phone)
                if (reason != null) {
                    runHybridProtectedOffline(text, reason)
                } else {
                    liveRunner?.sendText(text)
                }
            }
            return true
        }
        val sent = liveRunner?.sendText(text) == true
        if (sent) {
            _uiState.update { s -> s.copy(utterances = (s.utterances + "You: $text").takeLast(40)) }
        }
        return sent
    }

    private suspend fun runHybridProtectedOffline(instruction: String, reason: String): Boolean {
        val phone = StardiveAccessibilityService.instance.value ?: return false
        if (!HybridProtectedFallback.isAvailable(appContext)) return false
        return HybridProtectedFallback.runProtectedTask(
            context = appContext,
            phone = phone,
            llmEngine = offlineLlmEngine,
            instruction = instruction,
            privacyReason = reason,
            confirmAction = { prompt -> requestRiskConfirmation(prompt) },
            onSpeak = { spoken ->
                if (VoiceOutputStore.current(appContext).speakRepliesInStaticModes) {
                    val speaker = ttsSpeaker ?: AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
                    speaker.speak(spoken)
                }
            },
            onCaption = { caption ->
                resetOfflineStreamingBubble()
                _uiState.update { s ->
                    s.copy(
                        assistantCaption = caption,
                        utterances = (s.utterances + "Stardive (Offline): $caption").takeLast(40),
                    )
                }
            },
            onPartialCaption = { partial ->
                updateOfflineStreamingBubble(partial, prefix = "Stardive (Offline): ")
            },
            onStatus = { label, detail ->
                val status = AgentStatus(AgentPhase.ACTING, label, detail)
                _uiState.update { it.copy(status = status) }
                StardiveSessionService.updateStatus(appContext, status)
            },
        )
    }

    fun confirmPendingAction(approved: Boolean) {
        val deferred = pendingConfirmDeferred
        pendingConfirmDeferred = null
        _uiState.update { it.copy(pendingConfirmation = null) }
        StardiveSessionService.clearConfirmation(appContext)
        deferred?.complete(approved)
    }

    fun stopMediaProjectionFallback() {
        MediaProjectionCaptureService.setBurstModeEnabled(appContext, false)
        MediaProjectionCaptureService.stop(appContext)
        _uiState.update { it.copy(burstMediaProjectionEnabled = false) }
    }

    fun markExternalAiHelpful() {
        ExternalAiBridge.clearHelpSession()
        ExternalAiScreenshotSharer.cleanupTempScreenshot(appContext)
        StardiveSessionService.clearAiFeedback(appContext)
    }

    fun tryNextExternalAi() {
        val current = ExternalAiBridge.activeHelpSession.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = ExternalAiScreenshotSharer.retryWithNextAvailableAi(appContext)
            _uiState.update { s ->
                s.copy(
                    status = AgentStatus(
                        phase = if (outcome.launched) AgentPhase.DONE else AgentPhase.ERROR,
                        label = if (outcome.launched) "Switched to ${outcome.agentName}" else "Fallback unavailable",
                        detail = outcome.message.take(64),
                    ),
                    utterances = (s.utterances + "Stardive: ${outcome.message}").takeLast(40),
                )
            }
            if (!outcome.launched && current.nextAgentLabel.isNotBlank()) {
                ExternalAiBridge.clearHelpSession()
            }
        }
    }

    fun selectExternalAi(agentName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = ExternalAiScreenshotSharer.openWithChosenAgent(appContext, agentName)
            _uiState.update { s ->
                s.copy(
                    status = AgentStatus(
                        phase = if (outcome.launched) AgentPhase.DONE else AgentPhase.ERROR,
                        label = if (outcome.launched) "Opened ${outcome.agentName}" else "Unavailable",
                        detail = outcome.message.take(64),
                    ),
                    utterances = (s.utterances + "Stardive: ${outcome.message}").takeLast(40),
                )
            }
        }
    }

    private suspend fun requestRiskConfirmation(reason: String): Boolean {
        pendingConfirmDeferred?.complete(false)
        val deferred = CompletableDeferred<Boolean>()
        pendingConfirmDeferred = deferred
        _uiState.update {
            it.copy(
                pendingConfirmation = reason,
                status = AgentStatus(AgentPhase.CONFIRMING, "Confirm Action", reason),
            )
        }
        StardiveSessionService.showConfirmation(appContext, reason)
        return try {
            deferred.await()
        } finally {
            if (pendingConfirmDeferred === deferred) {
                pendingConfirmDeferred = null
                _uiState.update { it.copy(pendingConfirmation = null) }
                StardiveSessionService.clearConfirmation(appContext)
            }
        }
    }

    fun setActionChoice(choice: ActionChoice) {
        if (!_uiState.value.canConfigure) return
        prefs.edit().putString(KEY_ACTION_CHOICE, choice.rawValue).apply()
        _uiState.update { it.copy(actionChoice = choice, problem = "") }
    }

    fun setVoiceChoice(choice: VoiceChoice) {
        if (!_uiState.value.canConfigure) return
        prefs.edit().putString(KEY_VOICE_CHOICE, choice.rawValue).apply()
        _uiState.update { it.copy(voiceChoice = choice, problem = "") }
    }

    fun setSkipActionCountdowns(skip: Boolean) {
        prefs.edit().putBoolean(KEY_SKIP_COUNTDOWNS, skip).apply()
        _uiState.update { it.copy(skipActionCountdowns = skip) }
    }

    fun setDirectSystemControlEnabled(enabled: Boolean) {
        com.example.core.system.SystemControlModeStore.setDirectEnabled(appContext, enabled)
        _uiState.update { it.copy(directSystemControlEnabled = enabled) }
    }

    fun clearTaps() {
        _uiState.update { it.copy(recentTaps = emptyList()) }
    }

    fun saveApiKey(provider: KeyProvider, key: String): Boolean {
        val ok = secretStore.set(key, provider.account)
        if (ok) refreshEnvironmentState()
        return ok
    }

    fun removeApiKey(provider: KeyProvider): Boolean {
        val ok = secretStore.remove(provider.account)
        if (ok) {
            FetchedModelsStore.clearProvider(appContext, provider)
            if (provider == KeyProvider.SONIOX && _uiState.value.voiceChoice == VoiceChoice.Soniox) {
                setVoiceChoice(VoiceChoice.Automatic)
            }
            val removedCloudName = when (provider) {
                KeyProvider.ELEVENLABS -> "ElevenLabs"
                KeyProvider.GOOGLE_CLOUD_TTS -> "Google Cloud TTS"
                KeyProvider.MURF_AI -> "Murf AI"
                else -> null
            }
            if (removedCloudName != null &&
                VoiceOutputStore.current(appContext).cloudTtsProvider.equals(removedCloudName, ignoreCase = true)
            ) {
                VoiceOutputStore.setCloudTtsProvider(appContext, "None")
            }
            refreshEnvironmentState()
        }
        return ok
    }

    fun clearProblem() {
        _uiState.update { it.copy(problem = "") }
    }

    fun cancelActiveAction() {
        confirmPendingAction(false)
        activeLoop?.cancel("Cancelled")
        liveRunner?.cancelActiveTools()
        customRunner?.cancelActiveCommand()
        offlineController?.cancelActive()
        offlineUtteranceJob?.cancel()
        ttsSpeaker?.interrupt()
    }

    fun toggleSession() {
        val current = _uiState.value
        if (current.isRunning || current.isStarting) {
            viewModelScope.launch { stopSession() }
        } else if (current.canConfigure) {
            viewModelScope.launch { startSession() }
        }
    }

    private suspend fun startSession() {
        refreshEnvironmentState()
        val state = _uiState.value

        if (!hasMicPermission()) {
            _uiState.update { it.copy(problem = "Grant Microphone permission to listen for commands.") }
            return
        }
        val accessibility = StardiveAccessibilityService.instance.value
        if (accessibility == null) {
            _uiState.update { it.copy(problem = "Enable Stardive Voice Control in Android Accessibility Settings.") }
            return
        }

        // Release offline wake-word listener microphone before main AI engine captures audio
        WakeWordService.stop(appContext)

        if (state.engineMode == EngineMode.OFFLINE) {
            startOfflineSession(state, accessibility)
            return
        }
        if (state.engineMode == EngineMode.GEMINI_LIVE) {
            startGeminiLiveSession(state, accessibility)
            return
        }
        if (state.engineMode == EngineMode.CUSTOM_PROVIDER) {
            startCustomProviderSession(state, accessibility)
            return
        }

        val openRouterKey = secretStore.get(SecretStore.Name.OPENROUTER)
        if (openRouterKey.isNullOrBlank()) {
            _uiState.update { it.copy(problem = "Add an OpenRouter API key in Settings before tapping Talk.") }
            return
        }

        _uiState.update {
            it.copy(
                lifecycle = SessionLifecycle.STARTING,
                problem = "",
                heard = "",
                status = AgentStatus(AgentPhase.LISTENING, "Starting…"),
            )
        }

        val actionModel = buildActionModel(state.actionChoice, openRouterKey)
        val recognizer = buildSpeechRecognizer(state.voiceChoice, openRouterKey)
        if (recognizer == null) {
            _uiState.update {
                it.copy(
                    lifecycle = SessionLifecycle.IDLE,
                    problem = "Add a Soniox API key in Settings or switch Voice input to Automatic.",
                )
            }
            return
        }

        val openRouterSpeaker = if (VoiceOutputStore.current(appContext).speakRepliesInStaticModes) {
            AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
        } else {
            null
        }
        val loop = AgentLoop(
            phone = accessibility,
            model = actionModel,
            scope = viewModelScope,
            config = AgentLoopConfig(
                confirmationSeconds = if (state.skipActionCountdowns) 0 else 3,
            ),
            onStatus = { status ->
                _uiState.update { it.copy(status = status) }
                StardiveSessionService.updateStatus(appContext, status)
                when (status.phase) {
                    AgentPhase.DONE -> scheduledOpenRouterCompletion?.complete(
                        StepExecutionResult(true, status.detail.ifBlank { status.label })
                    )
                    AgentPhase.ERROR -> scheduledOpenRouterCompletion?.complete(
                        StepExecutionResult(false, status.detail.ifBlank { status.label })
                    )
                    else -> Unit
                }
            },
            onTapRecorded = { entry ->
                _uiState.update { s ->
                    s.copy(recentTaps = (listOf(entry) + s.recentTaps).take(20))
                }
            },
            onUtterance = { text ->
                _uiState.update { s ->
                    s.copy(utterances = (s.utterances + text).takeLast(40))
                }
            },
            onPartial = { partial ->
                _uiState.update { it.copy(heard = partial) }
            },
            onEnterRest = {
                viewModelScope.launch { stopSession() }
            },
            onConfirmRisk = { reason -> requestRiskConfirmation(reason) },
            workVerifier = { work -> workCompletionVerifier.captureAndVerify(work, accessibility) },
            stepLearner = stepLearningEngine,
            ttsSpeaker = openRouterSpeaker,
            onProtectedScreenFallback = { instruction, reason ->
                runHybridProtectedOffline(instruction, reason)
            },
        )
        activeLoop = loop
        activeRecognizer = recognizer

        StardiveSessionService.start(appContext, _uiState.value.interactionMode)
        speechEventsJob = viewModelScope.launch {
            recognizer.events.collect { event ->
                when (event) {
                    is SpeechEvent.Partial -> {
                        val awaiting = pendingConfirmDeferred?.let { !it.isCompleted } == true
                        val decision = if (awaiting) VoiceConfirmationParser.parse(event.text, isPartial = true) else null
                        if (decision != null) {
                            confirmPendingAction(decision == VoiceConfirmationParser.Decision.ACCEPT)
                        } else {
                            loop.handlePartial(event.text)
                        }
                    }
                    is SpeechEvent.Utterance -> {
                        val awaiting = pendingConfirmDeferred?.let { !it.isCompleted } == true
                        val decision = if (awaiting) VoiceConfirmationParser.parse(event.text, isPartial = false) else null
                        if (decision != null) {
                            _uiState.update { s -> s.copy(heard = "", utterances = (s.utterances + "You: ${event.text}").takeLast(40)) }
                            confirmPendingAction(decision == VoiceConfirmationParser.Decision.ACCEPT)
                        } else if (tryHandleVoiceAppCommand(event.text)) {
                            // Handled as voice-only app modification.
                        } else if (WikipediaVisualClient.isVisualOrKnowledgeQuery(event.text)) {
                            runVisualWikipediaCommand(event.text)
                        } else if (WritingStaticModelRouter.isWritingCommand(event.text)) {
                            runFreeStaticWritingCommand(event.text)
                        } else {
                            loop.handleUtterance(event.text)
                        }
                    }
                    is SpeechEvent.Failed -> {
                        _uiState.update { it.copy(problem = event.message) }
                        stopSession()
                    }
                }
            }
        }

        try {
            recognizer.start(16_000)
            if (needsMicCapturePcm(recognizer)) {
                val mic = MicCapture(
                    sampleRate = 16_000,
                    onPcm = { bytes -> recognizer.append(bytes) },
                    onLevel = { lvl -> emitAudioLevel(lvl) },
                )
                if (!mic.start(viewModelScope)) {
                    throw IllegalStateException("Couldn't open microphone for audio capture.")
                }
                micCapture = mic
            }

            val listening = AgentStatus.Listening
            _uiState.update {
                it.copy(lifecycle = SessionLifecycle.RUNNING, status = listening)
            }
            StardiveSessionService.updateStatus(appContext, listening)
        } catch (e: Exception) {
            _uiState.update {
                it.copy(problem = e.localizedMessage ?: "Couldn't start voice session.")
            }
            stopSession()
        }
    }

    /**
     * Builds a one-shot [LiveTransport] using the user's configured Gemini Live auth mode
     * so Settings → Voice Output can preview Gemini Live speaker voices with real audio.
     */
    fun createGeminiPreviewTransport(scope: kotlinx.coroutines.CoroutineScope): LiveTransport? {
        val state = _uiState.value
        val effective = LiveAuthMode.resolveEffective(
            selected = state.liveAuthMode,
            firebaseConfigured = state.firebaseLiveAvailable,
            userKeySaved = state.geminiKeySaved,
        )
        return when (effective) {
            LiveAuthMode.FIREBASE_NO_KEY -> {
                val (ready, _) = checkFirebaseStatus()
                when {
                    ready -> FirebaseGeminiLiveTransport(scope = scope)
                    secretStore.hasKey(SecretStore.Name.GEMINI) -> GeminiLiveClient(
                        tokenProvider = DirectGeminiKeyTokenProvider { secretStore.get(SecretStore.Name.GEMINI) },
                        scope = scope,
                    )
                    else -> null
                }
            }
            LiveAuthMode.USER_API_KEY -> {
                when {
                    secretStore.hasKey(SecretStore.Name.GEMINI) -> GeminiLiveClient(
                        tokenProvider = DirectGeminiKeyTokenProvider { secretStore.get(SecretStore.Name.GEMINI) },
                        scope = scope,
                    )
                    checkFirebaseStatus().first -> FirebaseGeminiLiveTransport(scope = scope)
                    else -> null
                }
            }
            LiveAuthMode.BACKEND_RELAY -> {
                val backendUrl = runCatching { LiveBackendClient.normalizedBaseUrl(state.liveBackendUrl) }
                    .getOrNull() ?: return null
                GeminiLiveClient(
                    tokenProvider = LiveBackendClient(
                        backendBaseUrlProvider = { backendUrl },
                        clientAuthTokenProvider = { secretStore.get(SecretStore.Name.BACKEND_TOKEN) },
                    ),
                    scope = scope,
                )
            }
        }
    }

    private suspend fun startGeminiLiveSession(
        state: SessionUiState,
        accessibility: StardiveAccessibilityService,
    ) {
        val initialEffective = LiveAuthMode.resolveEffective(
            selected = state.liveAuthMode,
            firebaseConfigured = state.firebaseLiveAvailable,
            userKeySaved = state.geminiKeySaved,
        )

        var activeEffectiveMode = initialEffective
        val liveTransport: LiveTransport = when (initialEffective) {
            LiveAuthMode.FIREBASE_NO_KEY -> {
                val (ready, reason) = checkFirebaseStatus()
                if (!ready) {
                    if (secretStore.hasKey(SecretStore.Name.GEMINI)) {
                        activeEffectiveMode = LiveAuthMode.USER_API_KEY
                        _uiState.update { s ->
                            s.copy(
                                firebaseLiveAvailable = false,
                                firebaseUnavailableReason = reason,
                            )
                        }
                        GeminiLiveClient(
                            tokenProvider = DirectGeminiKeyTokenProvider { secretStore.get(SecretStore.Name.GEMINI) },
                            scope = viewModelScope,
                        )
                    } else {
                        _uiState.update { s ->
                            s.copy(
                                firebaseLiveAvailable = false,
                                firebaseUnavailableReason = reason,
                                problem = "$reason Add a Gemini API key in Settings → API Keys to continue.",
                            )
                        }
                        return
                    }
                } else {
                    FirebaseGeminiLiveTransport(scope = viewModelScope)
                }
            }

            LiveAuthMode.USER_API_KEY -> {
                if (!secretStore.hasKey(SecretStore.Name.GEMINI)) {
                    val (ready, _) = checkFirebaseStatus()
                    if (ready) {
                        activeEffectiveMode = LiveAuthMode.FIREBASE_NO_KEY
                        FirebaseGeminiLiveTransport(scope = viewModelScope)
                    } else {
                        _uiState.update { s ->
                            s.copy(problem = "Add your Gemini API key in API Keys, or enable No API Key (Firebase).")
                        }
                        return
                    }
                } else {
                    GeminiLiveClient(
                        tokenProvider = DirectGeminiKeyTokenProvider { secretStore.get(SecretStore.Name.GEMINI) },
                        scope = viewModelScope,
                    )
                }
            }

            LiveAuthMode.BACKEND_RELAY -> {
                val backendUrl = runCatching { LiveBackendClient.normalizedBaseUrl(state.liveBackendUrl) }
                    .getOrElse {
                        _uiState.update { s -> s.copy(problem = "Set a valid Gemini Live backend URL in Gemini API Key setup.") }
                        return
                    }
                GeminiLiveClient(
                    tokenProvider = LiveBackendClient(
                        backendBaseUrlProvider = { backendUrl },
                        clientAuthTokenProvider = { secretStore.get(SecretStore.Name.BACKEND_TOKEN) },
                    ),
                    scope = viewModelScope,
                )
            }
        }

        val myGen = sessionGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                lifecycle = SessionLifecycle.STARTING,
                problem = "",
                heard = "",
                assistantCaption = "",
                status = AgentStatus(AgentPhase.LISTENING, "Connecting ${activeEffectiveMode.shortLabel}…"),
            )
        }

        val audioPlayer = LiveAudioPlayer()
        val liveModelLabel = GeminiModelCatalog.displayNameFor(
            rawId = state.geminiLiveModel,
            category = GeminiModelCategory.LIVE,
        )

        val runner = GeminiLiveSessionRunner(
            client = liveTransport,
            audioPlayer = audioPlayer,
            phone = accessibility,
            scope = viewModelScope,
            requireConfirmation = !state.skipActionCountdowns,
            onStatus = { status ->
                if (sessionGeneration.get() != myGen) return@GeminiLiveSessionRunner
                _uiState.update { it.copy(status = status) }
                StardiveSessionService.updateStatus(appContext, status)
            },
            onInputTranscript = { text, finished ->
                if (sessionGeneration.get() != myGen) return@GeminiLiveSessionRunner
                if (finished) {
                    if (tryHandleVoiceAppCommand(text)) {
                        // Handled as voice-only app modification.
                    } else if (WritingStaticModelRouter.isWritingCommand(text)) {
                        runFreeStaticWritingCommand(text)
                    } else {
                        _uiState.update { s ->
                            s.copy(
                                heard = "",
                                utterances = (s.utterances + "You: $text").takeLast(40),
                            )
                        }
                    }
                } else {
                    _uiState.update { it.copy(heard = text) }
                }
            },
            onOutputTranscript = { text, finished ->
                if (sessionGeneration.get() != myGen) return@GeminiLiveSessionRunner
                if (finished) {
                    val responder = liveRunner?.activeResponderLabel(liveModelLabel) ?: liveModelLabel
                    val entry = "Stardive [$responder]: $text"
                    _uiState.update { s ->
                        s.copy(
                            assistantCaption = "",
                            utterances = (s.utterances + entry).takeLast(40),
                        )
                    }
                    if (StardiveSessionService.floatingTextModeEnabled && text.isNotBlank()) {
                        StardiveSessionService.showFloatingText(
                            appContext,
                            StardiveSessionService.defaultFloatingTextStyle.copy(text = text),
                        )
                    }
                } else {
                    _uiState.update { it.copy(assistantCaption = text) }
                    if (StardiveSessionService.floatingTextModeEnabled && text.isNotBlank()) {
                        StardiveSessionService.showFloatingText(
                            appContext,
                            StardiveSessionService.defaultFloatingTextStyle.copy(text = text),
                        )
                    }
                }
            },
            onTapRecorded = { entry ->
                if (sessionGeneration.get() != myGen) return@GeminiLiveSessionRunner
                _uiState.update { s ->
                    s.copy(recentTaps = (listOf(entry) + s.recentTaps).take(20))
                }
            },
            onConfirmRisk = { reason -> requestRiskConfirmation(reason) },
            onFatalError = { message ->
                viewModelScope.launch {
                    if (sessionGeneration.get() != myGen) return@launch
                    val safeMessage = GeminiLiveProtocol.redactApiKey(message)
                    _uiState.update { it.copy(problem = safeMessage) }
                    stopSession()
                }
            },
            interactionModeProvider = { _uiState.value.interactionMode },
            canDrawHints = { Settings.canDrawOverlays(appContext) },
            onHintBoxes = { boxes ->
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.showHints(boxes)
                }
            },
            onHintSwipe = { sx, sy, ex, ey, lbl ->
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.showSwipeHint(sx, sy, ex, ey, lbl)
                }
            },
            onDrawShapes = { shapes, clearPrev, durationMs ->
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.showDrawingShapes(shapes, clearPrev, durationMs)
                } else {
                    false
                }
            },
            onClearDrawings = {
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.clearDrawings()
                }
            },
            resolveHintBox = { el, num, lbl ->
                accessibility.resolveHintBox(el, num, lbl)
            },
            onCreateTask = { args ->
                CreateTaskToolHandler.handleCreateTask(appContext, args).also {
                    _uiState.update { it.copy(watcherServiceRunning = TriggerWatcherService.isRunning) }
                }
            },
            onCustomTool = { name, args -> handleSharedCustomTool(name, args) },
            onEnterRest = {
                viewModelScope.launch { stopSession() }
            },
            onNotifyUser = { title, body ->
                TaskNotificationHelper.postCustomReminder(appContext, title, title, body)
            },
            isAwaitingConfirmation = {
                pendingConfirmDeferred?.let { !it.isCompleted } == true
            },
            onVoiceConfirmation = { approved ->
                confirmPendingAction(approved)
            },
            stepLearner = stepLearningEngine,
            externalAssistantSettingsProvider = { ExternalAssistantPrefs.current(appContext) },
            onAskApiAssistant = { req -> apiAssistantRunner.ask(req) },
            screenChanges = StardiveAccessibilityService.screenChanges,
            onProtectedScreenFallback = { instruction, reason ->
                runHybridProtectedOffline(instruction, reason)
            },
        )
        liveRunner = runner

        try {
            runner.start(
                LiveSetupConfig(
                    model = GeminiModelCatalog.normalizeResourceId(state.geminiLiveModel),
                    voiceName = VoiceOutputStore.current(appContext).geminiLiveVoice,
                    systemInstruction = LivePhoneTools.systemInstruction(
                        neuralGuidance = stepLearningEngine.buildPromptGuidance(null),
                        personalizationGuidance = buildEnrichedContextGuidance(),
                        replyLanguageGuidance = VoiceOutputStore.buildReplyLanguageGuidance(appContext),
                        directSystemControlEnabled = _uiState.value.directSystemControlEnabled,
                    ),
                    tools = LivePhoneTools.declarations(),
                )
            )
            if (sessionGeneration.get() != myGen || _uiState.value.lifecycle != SessionLifecycle.STARTING) {
                runner.stop()
                return
            }

            voiceAudioSession.activate()
            val mic = MicCapture(
                sampleRate = 16_000,
                useVoiceCommunicationSource = true,
                onPcm = { bytes -> runner.sendMicPcm(bytes) },
                onLevel = { lvl -> emitAudioLevel(lvl) },
                shouldSuppressChunk = runner::shouldSuppressMic,
            )
            if (!mic.start(viewModelScope)) {
                throw IllegalStateException("Couldn't open microphone for audio capture.")
            }
            if (sessionGeneration.get() != myGen || _uiState.value.lifecycle != SessionLifecycle.STARTING) {
                mic.stop()
                runner.stop()
                voiceAudioSession.release()
                return
            }
            micCapture = mic

            StardiveSessionService.start(appContext, _uiState.value.interactionMode)
            val listening = AgentStatus.Listening
            _uiState.update {
                it.copy(lifecycle = SessionLifecycle.RUNNING, status = listening)
            }
            StardiveSessionService.updateStatus(appContext, listening)
        } catch (ce: CancellationException) {
            if (sessionGeneration.get() == myGen) {
                stopSession()
            }
            throw ce
        } catch (e: Exception) {
            if (sessionGeneration.get() == myGen) {
                val safeMessage = GeminiLiveProtocol.redactApiKey(
                    e.localizedMessage ?: "Couldn't start Gemini Live session."
                )
                _uiState.update { it.copy(problem = safeMessage) }
                stopSession()
            }
        }
    }

    private suspend fun startCustomProviderSession(
        state: SessionUiState,
        accessibility: StardiveAccessibilityService,
    ) {
        val cfg = state.customProviderConfig
        if (!cfg.isConfigured) {
            _uiState.update {
                it.copy(problem = "Configure your Custom AI server URL and Model ID in Settings before tapping Talk.")
            }
            return
        }

        val myGen = sessionGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                lifecycle = SessionLifecycle.STARTING,
                problem = "",
                heard = "",
                assistantCaption = "",
                status = AgentStatus(AgentPhase.LISTENING, "Starting ${cfg.providerName}…"),
            )
        }

        val openRouterKey = secretStore.get(SecretStore.Name.OPENROUTER).orEmpty()
        val recognizer = buildSpeechRecognizer(
            choice = if (state.voiceChoice is VoiceChoice.OpenRouter && openRouterKey.isBlank()) {
                VoiceChoice.AndroidSpeech
            } else {
                state.voiceChoice
            },
            openRouterKey = openRouterKey,
        ) ?: AndroidSpeechRecognizer(appContext) { lvl -> emitAudioLevel(lvl) }

        val speaker = if (cfg.speakReplies && VoiceOutputStore.current(appContext).speakRepliesInStaticModes) {
            AndroidTtsSpeaker(appContext)
        } else {
            null
        }
        ttsSpeaker = speaker

        val runner = CustomProviderSessionRunner(
            config = cfg,
            apiKeyProvider = { secretStore.get(SecretStore.Name.CUSTOM_PROVIDER) },
            client = customProviderClient,
            phone = accessibility,
            scope = viewModelScope,
            ttsSpeaker = speaker,
            allowScheduleCreation = true,
            requireConfirmation = !cfg.unrestrictedMode && !state.skipActionCountdowns,
            interactionModeProvider = { _uiState.value.interactionMode },
            onStatus = { status ->
                if (sessionGeneration.get() != myGen) return@CustomProviderSessionRunner
                _uiState.update { it.copy(status = status) }
                StardiveSessionService.updateStatus(appContext, status)
            },
            onUtterance = { line ->
                if (sessionGeneration.get() != myGen) return@CustomProviderSessionRunner
                _uiState.update { s ->
                    s.copy(
                        heard = "",
                        utterances = (s.utterances + line).takeLast(40),
                    )
                }
                if (StardiveSessionService.floatingTextModeEnabled && line.startsWith("Stardive")) {
                    val replyBody = line.substringAfter(": ", line).trim()
                    if (replyBody.isNotBlank()) {
                        StardiveSessionService.showFloatingText(
                            appContext,
                            StardiveSessionService.defaultFloatingTextStyle.copy(text = replyBody),
                        )
                    }
                }
            },
            onPartialCaption = { partial ->
                if (sessionGeneration.get() != myGen) return@CustomProviderSessionRunner
                _uiState.update { it.copy(heard = partial) }
            },
            onTapRecorded = { entry ->
                if (sessionGeneration.get() != myGen) return@CustomProviderSessionRunner
                _uiState.update { s ->
                    s.copy(recentTaps = (listOf(entry) + s.recentTaps).take(20))
                }
            },
            onConfirmRisk = { reason -> requestRiskConfirmation(reason) },
            canDrawHints = { Settings.canDrawOverlays(appContext) },
            onHintBoxes = { boxes ->
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.showHints(boxes)
                }
            },
            onHintSwipe = { sx, sy, ex, ey, lbl ->
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.showSwipeHint(sx, sy, ex, ey, lbl)
                }
            },
            onDrawShapes = { shapes, clearPrev, durationMs ->
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.showDrawingShapes(shapes, clearPrev, durationMs)
                } else {
                    false
                }
            },
            onClearDrawings = {
                if (sessionGeneration.get() == myGen) {
                    StardiveSessionService.clearDrawings()
                }
            },
            resolveHintBox = { el, num, lbl -> accessibility.resolveHintBox(el, num, lbl) },
            onCreateTask = { args ->
                CreateTaskToolHandler.handleCreateTask(appContext, args).also {
                    _uiState.update { it.copy(watcherServiceRunning = TriggerWatcherService.isRunning) }
                }
            },
            onCustomTool = { name, args -> handleSharedCustomTool(name, args) },
            onEnterRest = {
                viewModelScope.launch { stopSession() }
            },
            onNotifyUser = { title, body ->
                TaskNotificationHelper.postCustomReminder(appContext, title, title, body)
            },
            stepLearner = stepLearningEngine,
            externalAssistantSettingsProvider = { ExternalAssistantPrefs.current(appContext) },
            onAskApiAssistant = { req -> apiAssistantRunner.ask(req) },
            personalizationGuidanceProvider = {
                buildEnrichedContextGuidance()
            },
            replyLanguageGuidanceProvider = {
                VoiceOutputStore.buildReplyLanguageGuidance(appContext)
            },
            onProtectedScreenFallback = { instruction, reason ->
                runHybridProtectedOffline(instruction, reason)
            },
        )
        customRunner = runner
        activeRecognizer = recognizer

        StardiveSessionService.start(appContext, _uiState.value.interactionMode)
        speechEventsJob = viewModelScope.launch {
            recognizer.events.collect { event ->
                if (sessionGeneration.get() != myGen) return@collect
                when (event) {
                    is SpeechEvent.Partial -> {
                        val awaiting = pendingConfirmDeferred?.let { !it.isCompleted } == true
                        val decision = if (awaiting) VoiceConfirmationParser.parse(event.text, isPartial = true) else null
                        if (decision != null) {
                            confirmPendingAction(decision == VoiceConfirmationParser.Decision.ACCEPT)
                        } else {
                            _uiState.update { it.copy(heard = event.text) }
                        }
                    }
                    is SpeechEvent.Utterance -> {
                        val awaiting = pendingConfirmDeferred?.let { !it.isCompleted } == true
                        val decision = if (awaiting) VoiceConfirmationParser.parse(event.text, isPartial = false) else null
                        if (decision != null) {
                            _uiState.update { s -> s.copy(heard = "", utterances = (s.utterances + "You: ${event.text}").takeLast(40)) }
                            confirmPendingAction(decision == VoiceConfirmationParser.Decision.ACCEPT)
                        } else if (tryHandleVoiceAppCommand(event.text)) {
                            // Handled as voice-only app modification.
                        } else if (WritingStaticModelRouter.isWritingCommand(event.text)) {
                            runFreeStaticWritingCommand(event.text)
                        } else {
                            runner.submitUtterance(event.text)
                        }
                    }
                    is SpeechEvent.Failed -> {
                        _uiState.update { it.copy(problem = event.message) }
                        stopSession()
                    }
                }
            }
        }

        try {
            recognizer.start(16_000)
            if (needsMicCapturePcm(recognizer)) {
                val mic = MicCapture(
                    sampleRate = 16_000,
                    onPcm = { bytes -> recognizer.append(bytes) },
                    onLevel = { lvl -> emitAudioLevel(lvl) },
                )
                if (!mic.start(viewModelScope)) {
                    throw IllegalStateException("Couldn't open microphone for audio capture.")
                }
                micCapture = mic
            }

            val listening = AgentStatus.Listening
            _uiState.update {
                it.copy(lifecycle = SessionLifecycle.RUNNING, status = listening)
            }
            StardiveSessionService.updateStatus(appContext, listening)
        } catch (e: Exception) {
            _uiState.update {
                it.copy(problem = e.localizedMessage ?: "Couldn't start custom AI voice session.")
            }
            stopSession()
        }
    }

    private suspend fun startOfflineSession(
        state: SessionUiState,
        accessibility: StardiveAccessibilityService,
    ) {
        val myGen = sessionGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                lifecycle = SessionLifecycle.STARTING,
                problem = "",
                heard = "",
                assistantCaption = "",
                status = AgentStatus(AgentPhase.LISTENING, "Starting Offline…"),
            )
        }

        val offlineSettings = OfflineModeStore.current(appContext)
        val installedVosk = VoskCatalog.installedModelIds(appContext)
        val installedTinyAsr = TinyAsrCatalog.installedModelIds(appContext)
        val sileroReady = TinyAsrCatalog.isSileroVadInstalled(appContext)
        val tinyAsrId = offlineSettings.activeTinyAsrModelId?.takeIf { installedTinyAsr.contains(it) }
            ?: installedTinyAsr.firstOrNull()
        val voskId = offlineSettings.activeVoskModelId?.takeIf { installedVosk.contains(it) }
            ?: installedVosk.firstOrNull()
        val useTinyAsr = (offlineSettings.useTinyAsrOffline && (tinyAsrId != null || sileroReady)) ||
            (voskId == null && (tinyAsrId != null || sileroReady))
        val hasModel = OfflineModelCatalog.downloadedModelIds(appContext).isNotEmpty()

        val speaker = AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
        val ctrl = OfflineAgentController(
            context = appContext,
            phone = accessibility,
            llmEngine = offlineLlmEngine,
            confirmAction = { reason -> requestRiskConfirmation(reason) },
            onSpeak = { msg -> speaker.speak(msg) },
            onCaption = { msg ->
                if (sessionGeneration.get() == myGen) {
                    resetOfflineStreamingBubble()
                    _uiState.update { s ->
                        s.copy(
                            assistantCaption = msg,
                            utterances = (s.utterances + "Stardive: $msg").takeLast(40),
                        )
                    }
                }
            },
            onPartialCaption = { partial ->
                if (sessionGeneration.get() == myGen) {
                    updateOfflineStreamingBubble(partial)
                }
            },
            onStatus = { label, detail ->
                if (sessionGeneration.get() == myGen) {
                    val status = AgentStatus(AgentPhase.ACTING, label, detail)
                    _uiState.update { it.copy(status = status) }
                    StardiveSessionService.updateStatus(appContext, status)
                }
            },
        )
        offlineController = ctrl
        StardiveSessionService.start(appContext, state.interactionMode)

        val recognizer: SpeechRecognizing? = when {
            useTinyAsr -> TinyAsrRecognizer(
                context = appContext,
                modelId = tinyAsrId,
                scope = viewModelScope,
                allowAndroidFallback = false,
                onLevel = { lvl -> emitAudioLevel(lvl) },
            )
            voskId != null -> VoskOfflineRecognizer(appContext, voskId)
            else -> null
        }
        activeRecognizer = recognizer

        if (recognizer != null) {
            speechEventsJob = viewModelScope.launch {
                recognizer.events.collect { event ->
                    if (sessionGeneration.get() != myGen) return@collect
                    when (event) {
                        is SpeechEvent.Partial -> {
                            val awaiting = pendingConfirmDeferred?.let { !it.isCompleted } == true
                            val decision = if (awaiting) VoiceConfirmationParser.parse(event.text, isPartial = true) else null
                            if (decision != null) {
                                confirmPendingAction(decision == VoiceConfirmationParser.Decision.ACCEPT)
                            } else {
                                _uiState.update { it.copy(heard = event.text) }
                            }
                        }
                        is SpeechEvent.Utterance -> {
                            val awaiting = pendingConfirmDeferred?.let { !it.isCompleted } == true
                            val decision = if (awaiting) VoiceConfirmationParser.parse(event.text, isPartial = false) else null
                            if (decision != null) {
                                _uiState.update { s ->
                                    s.copy(
                                        heard = "",
                                        utterances = (s.utterances + "You: ${event.text}").takeLast(40),
                                    )
                                }
                                confirmPendingAction(decision == VoiceConfirmationParser.Decision.ACCEPT)
                            } else if (tryHandleVoiceAppCommand(event.text)) {
                                // Handled as voice-only app modification.
                            } else {
                                resetOfflineStreamingBubble()
                                _uiState.update { s ->
                                    s.copy(
                                        heard = "",
                                        utterances = (s.utterances + "You: ${event.text}").takeLast(40),
                                    )
                                }
                                offlineUtteranceJob?.cancel()
                                offlineUtteranceJob = viewModelScope.launch {
                                    ctrl.handleUtterance(event.text)
                                }
                            }
                        }
                        is SpeechEvent.Failed -> {
                            OfflineActionLogStore.append(appContext, "SPEECH", event.message, "ERROR")
                            _uiState.update { it.copy(problem = "${event.message} You can still type offline commands.") }
                        }
                    }
                }
            }
            try {
                recognizer.start(16_000)
                if (needsMicCapturePcm(recognizer)) {
                    val mic = MicCapture(
                        sampleRate = 16_000,
                        onPcm = { bytes -> recognizer.append(bytes) },
                        onLevel = { lvl -> emitAudioLevel(lvl) },
                    )
                    if (!mic.start(viewModelScope)) {
                        throw IllegalStateException("Couldn't open microphone for offline capture.")
                    }
                    micCapture = mic
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Couldn't start offline speech microphone."
                OfflineActionLogStore.append(appContext, "SPEECH", msg, "ERROR")
                _uiState.update { it.copy(problem = "$msg Type commands below instead.") }
            }
        } else {
            _uiState.update {
                it.copy(
                    problem = "No TinyASR or Vosk speech model installed. Type commands below or download TinyASR / Vosk in Offline Setup.",
                )
            }
        }

        val readyStatus = AgentStatus(
            phase = AgentPhase.LISTENING,
            label = if (hasModel) "Offline Ready" else "Offline Rules Only",
            detail = when {
                recognizer is TinyAsrRecognizer -> "Listening with TinyASR"
                voskId != null -> "Listening with Vosk"
                else -> "Type a command"
            },
        )
        _uiState.update {
            it.copy(
                lifecycle = SessionLifecycle.RUNNING,
                status = readyStatus,
            )
        }
        StardiveSessionService.updateStatus(appContext, readyStatus)
    }

    suspend fun stopSession() {
        sessionGeneration.incrementAndGet()
        if (_uiState.value.lifecycle == SessionLifecycle.IDLE || _uiState.value.isStopping) return
        _uiState.update { it.copy(lifecycle = SessionLifecycle.STOPPING) }
        activeLoop?.cancel("Stopped")
        activeLoop = null
        offlineController?.cancelActive()
        offlineController = null
        offlineUtteranceJob?.cancel()
        offlineUtteranceJob = null
        resetOfflineStreamingBubble()
        // Keep GGUF model warm across turns on devices with >= 6 GB RAM to avoid cold reload delays.
        if (com.example.core.NativeMemoryCoordinator.isLowRamDevice(appContext)) {
            viewModelScope.launch(Dispatchers.IO) { offlineLlmEngine.unload() }
        }
        confirmPendingAction(false)
        micCapture?.stop()
        micCapture = null
        liveRunner?.stop()
        liveRunner = null
        customRunner?.stop()
        customRunner = null
        ttsSpeaker?.shutdown()
        ttsSpeaker = null
        activeLongTaskManager?.interrupt()
        voiceAudioSession.release()
        speechEventsJob?.cancel()
        speechEventsJob = null
        activeRecognizer?.stop()
        activeRecognizer = null
        StardiveSessionService.clearVisuals()
        StardiveSessionService.stop(appContext)
        if (_uiState.value.mediaProjectionReady) {
            stopMediaProjectionFallback()
        }
        viewModelScope.launch(Dispatchers.IO) {
            AlarmPlanner.rescheduleAll(appContext)
            _uiState.update { it.copy(watcherServiceRunning = TriggerWatcherService.isRunning) }
        }
        _audioLevel.value = 0f
        _uiState.update {
            it.copy(
                lifecycle = SessionLifecycle.IDLE,
                status = AgentStatus.Listening,
                level = 0f,
                heard = "",
                assistantCaption = "",
                pendingConfirmation = null,
            )
        }
        val wakeCfg = WakeWordStore.current(appContext)
        if (wakeCfg.usesBackgroundMic && hasMicPermission()) {
            WakeWordService.start(appContext)
        }
    }

    @Volatile
    private var activeLongTaskManager: com.example.core.execution.longtask.LongTaskManager? = null

    val taskCoordinator: com.example.core.execution.TaskCoordinator
        get() = com.example.core.execution.TaskCoordinator.shared(
            context = appContext,
            speakStatus = { text, interrupt ->
                val speaker = ttsSpeaker ?: AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
                if (interrupt) speaker.interrupt()
                speaker.speak(text)
            },
            onContentReadingActive = { activeLongTaskManager?.isReadingActive() == true },
        )

    fun getOrCreateLongTaskManager(): com.example.core.execution.longtask.LongTaskManager {
        activeLongTaskManager?.let { return it }
        val speaker = ttsSpeaker ?: AndroidTtsSpeaker(appContext).also { ttsSpeaker = it }
        val mgr = com.example.core.execution.longtask.LongTaskManager(
            ttsManager = com.example.core.execution.longtask.ContinuousTTSManager(
                com.example.core.execution.longtask.AndroidTtsPlaybackAdapter(speaker),
            ),
            progressManager = com.example.core.execution.longtask.ReadingProgressManager(appContext),
            voiceController = taskCoordinator.voiceController,
            stateManager = taskCoordinator.stateManager,
        )
        activeLongTaskManager = mgr
        return mgr
    }

    fun pauseLongReading() = activeLongTaskManager?.pause()
    fun stopLongReading() = activeLongTaskManager?.stop()
    fun nextReadingSection() = activeLongTaskManager?.jumpToNextSection()
    fun previousReadingSection() = activeLongTaskManager?.jumpToPreviousSection()

    private fun buildActionModel(choice: ActionChoice, apiKey: String): ActionModel {
        return ChatCompletionsActionModel.openRouterModel(
            id = choice.id,
            apiKey = apiKey,
            routing = catalog.routing.value,
            effort = catalog.effort(choice),
            providerTag = catalog.provider(choice),
            replyLanguageGuidanceProvider = {
                VoiceOutputStore.buildReplyLanguageGuidance(appContext)
            },
        )
    }

    private fun buildSpeechRecognizer(choice: VoiceChoice, openRouterKey: String): SpeechRecognizing? {
        val sonioxKey = secretStore.get(SecretStore.Name.SONIOX)
        return when (choice) {
            VoiceChoice.Automatic -> {
                if (!sonioxKey.isNullOrBlank()) {
                    SonioxSpeechRecognizer(sonioxKey)
                } else {
                    AndroidSpeechRecognizer(appContext) { lvl -> emitAudioLevel(lvl) }
                }
            }
            VoiceChoice.TinyAsr -> TinyAsrRecognizer(
                context = appContext,
                modelId = OfflineModeStore.current(appContext).activeTinyAsrModelId,
                scope = viewModelScope,
                allowAndroidFallback = true,
                onLevel = { lvl -> emitAudioLevel(lvl) },
            )
            VoiceChoice.Soniox -> sonioxKey?.takeIf { it.isNotBlank() }?.let { SonioxSpeechRecognizer(it) }
            VoiceChoice.AndroidSpeech ->
                AndroidSpeechRecognizer(appContext) { lvl -> emitAudioLevel(lvl) }
            is VoiceChoice.OpenRouter -> OpenRouterSpeechRecognizer(openRouterKey, choice.model, viewModelScope)
        }
    }

    private fun needsMicCapturePcm(recognizer: SpeechRecognizing): Boolean =
        recognizer !is AndroidSpeechRecognizer &&
            (recognizer !is TinyAsrRecognizer || recognizer.usesMicCapturePcm)

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasPhonePermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    private fun buildEnrichedContextGuidance(): String = buildString {
        val unifiedMemoryAndPersonal = com.example.core.memory.LongTermMemoryStore.buildUnifiedGuidance(appContext)
        val notif = com.example.core.system.NotificationRulesStore.buildPromptGuidance(
            com.example.core.system.NotificationRulesStore.current(appContext),
        )
        val journal = com.example.core.memory.AssistantContextJournal.buildPromptSummary(appContext, maxEntries = 16)
        val neural = stepLearningEngine.buildPromptGuidance(null)
        listOf(unifiedMemoryAndPersonal, notif, journal, neural)
            .filter { it.isNotBlank() }
            .forEachIndexed { idx, block ->
                if (idx > 0) append("\n        - ")
                append(block)
            }
    }

    private suspend fun handleSharedCustomTool(name: String, args: JSONObject): JSONObject? {
        return when (name) {
            "read_notifications" -> AssistantToolHandlers.handleReadNotifications(appContext, args)
            "reply_notification" -> AssistantToolHandlers.handleReplyNotification(appContext, args)
            "draft_sms" -> AssistantToolHandlers.handleDraftSms(appContext, args)
            "open_permission_settings" -> AssistantToolHandlers.handleOpenPermissionSettings(appContext, args)
            "ask_other_ai_screenshot" -> AssistantToolHandlers.handleAskOtherAiScreenshot(appContext, args)
            "save_lesson" -> AssistantToolHandlers.handleSaveLesson(appContext, args)
            "toggle_system_setting" -> AssistantToolHandlers.handleToggleSystemSetting(appContext, args)
            "update_assistant_setting" -> handleUpdateAssistantSetting(args)
            "search_granted_files" -> AssistantToolHandlers.handleSearchGrantedFiles(appContext, args)
            "read_granted_file" -> AssistantToolHandlers.handleReadGrantedFile(appContext, args)
            "manage_notifications" -> AssistantToolHandlers.handleManageNotifications(appContext, args)
            "save_memory" -> AssistantToolHandlers.handleSaveMemory(appContext, args)
            "recall_memory" -> AssistantToolHandlers.handleRecallMemory(appContext, args)
            "get_usage_insights" -> AssistantToolHandlers.handleGetUsageInsights(appContext, args)
            "read_action_journal" -> AssistantToolHandlers.handleReadActionJournal(appContext, args)
            "summarize_page" -> handleSummarizePage(args)
            "set_output_mode" -> handleSetOutputMode(args)
            "show_floating_text" -> handleShowFloatingText(args)
            "analyze_video_frames" -> handleAnalyzeVideoFrames(args)
            "read_wavy_canvas" -> {
                val accessibility = StardiveAccessibilityService.instance.value
                    ?: return JSONObject().put("status", "error").put("error", "Enable Accessibility Service to capture screen for canvas reading.")
                AssistantToolHandlers.handleReadWavyCanvas(
                    context = appContext,
                    phone = accessibility,
                    args = args,
                    isOffline = false,
                    voiceController = taskCoordinator.voiceController,
                )
            }
            "gaming_gesture" -> AssistantToolHandlers.handleGamingGesture(appContext, args)
            else -> null
        }
    }

    private suspend fun handleSummarizePage(args: JSONObject): JSONObject {
        val title = args.optString("title").trim().ifBlank { "Page Summary" }
        val summaryText = args.optString("summary").trim().ifBlank { "Summary of the current page." }
        val url = args.optString("url").trim()
        val keyPoints = buildList {
            args.optJSONArray("key_points")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
        val highlights = buildList {
            args.optJSONArray("highlights")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
        val hasCrop = args.has("crop_x1") && args.has("crop_y1") && args.has("crop_x2") && args.has("crop_y2")
        val cropNorm = if (hasCrop) {
            floatArrayOf(
                args.optDouble("crop_x1", 0.0).toFloat(),
                args.optDouble("crop_y1", 0.1).toFloat(),
                args.optDouble("crop_x2", 1.0).toFloat(),
                args.optDouble("crop_y2", 0.72).toFloat(),
            )
        } else {
            null
        }
        val accessibility = StardiveAccessibilityService.instance.value
        val jpegBytes = accessibility?.let { svc ->
            runCatching {
                val obs = com.example.core.safety.ScreenPrivacyGuard.sanitizeObservation(svc.observe(includeImage = true))
                if (obs.privacyBlockedReason == null) obs.jpegBytes else null
            }.getOrNull()
        }

        val visualSummary = com.example.core.visual.PageSummaryBuilder.build(
            context = appContext,
            title = title,
            summary = summaryText,
            keyPoints = keyPoints,
            highlights = highlights,
            url = url,
            jpegBytes = jpegBytes,
            cropNorm = cropNorm,
        )
        _uiState.update { s ->
            s.copy(
                activeVisualSummary = visualSummary,
                assistantCaption = visualSummary.slide1Extract,
                utterances = (s.utterances + "Stardive: ${visualSummary.fullTextResponse}").takeLast(40),
            )
        }
        com.example.core.memory.AssistantContextJournal.recordToolAction(appContext, "summarize_page", title, "OK")
        return JSONObject()
            .put("status", "shown")
            .put("title", visualSummary.topic)
            .put("hasTargetImage", !visualSummary.imageUrl.isNullOrBlank())
            .put("slides", 4)
            .put("message", "Displayed 4-slide visual popup summary with main target picture.")
    }

    private fun handleSetOutputMode(args: JSONObject): JSONObject {
        val mode = args.optString("mode").trim().lowercase()
        val enableText = mode == "floating_text" || mode == "both"
        val muteVoice = mode == "floating_text"
        val style = StardiveSessionService.Companion.FloatingTextConfig(
            text = "",
            bgColorHex = args.optString("bg_color").ifBlank { StardiveSessionService.defaultFloatingTextStyle.bgColorHex },
            bgAlpha = args.optDouble("bg_alpha", StardiveSessionService.defaultFloatingTextStyle.bgAlpha.toDouble()).toFloat().coerceIn(0.25f, 1.0f),
            textColorHex = args.optString("text_color").ifBlank { StardiveSessionService.defaultFloatingTextStyle.textColorHex },
            textSizeSp = args.optDouble("text_size_sp", StardiveSessionService.defaultFloatingTextStyle.textSizeSp.toDouble()).toFloat().coerceIn(11f, 26f),
            position = args.optString("position").ifBlank { StardiveSessionService.defaultFloatingTextStyle.position },
            durationMs = (args.optDouble("duration_seconds", 12.0) * 1000.0).toLong().coerceIn(0L, 120_000L),
        )
        StardiveSessionService.floatingTextModeEnabled = enableText
        StardiveSessionService.defaultFloatingTextStyle = style
        VoiceOutputStore.setSpeakRepliesInStaticModes(appContext, !muteVoice)
        if (!enableText) {
            StardiveSessionService.clearFloatingText(appContext)
        } else {
            val preview = "Switched to floating text mode."
            StardiveSessionService.showFloatingText(appContext, style.copy(text = preview, durationMs = 4_000L))
        }
        return JSONObject()
            .put("status", "updated")
            .put("mode", mode)
            .put("overlayPermissionGranted", Settings.canDrawOverlays(appContext))
            .put("message", "Output mode set to $mode.")
    }

    private fun handleShowFloatingText(args: JSONObject): JSONObject {
        if (args.optBoolean("clear", false)) {
            StardiveSessionService.clearFloatingText(appContext)
            return JSONObject().put("status", "cleared")
        }
        val text = args.optString("text").trim()
        if (text.isEmpty()) {
            return JSONObject().put("status", "error").put("error", "Provide text or set clear=true.")
        }
        val base = StardiveSessionService.defaultFloatingTextStyle
        val cfg = StardiveSessionService.Companion.FloatingTextConfig(
            text = text,
            bgColorHex = args.optString("bg_color").ifBlank { base.bgColorHex },
            bgAlpha = args.optDouble("bg_alpha", base.bgAlpha.toDouble()).toFloat().coerceIn(0.25f, 1.0f),
            textColorHex = args.optString("text_color").ifBlank { base.textColorHex },
            textSizeSp = args.optDouble("text_size_sp", base.textSizeSp.toDouble()).toFloat().coerceIn(11f, 26f),
            position = args.optString("position").ifBlank { base.position },
            durationMs = (args.optDouble("duration_seconds", 10.0) * 1000.0).toLong().coerceIn(0L, 120_000L),
        )
        StardiveSessionService.defaultFloatingTextStyle = cfg.copy(text = "")
        val shown = StardiveSessionService.showFloatingText(appContext, cfg)
        return JSONObject()
            .put("status", if (shown) "shown" else "overlay_permission_missing")
            .put("message", if (shown) "Floating text shown." else "Grant Display over other apps permission to show floating text.")
    }

    private suspend fun handleAnalyzeVideoFrames(args: JSONObject): JSONObject {
        val accessibility = StardiveAccessibilityService.instance.value
            ?: return JSONObject().put("status", "error").put("error", "Enable Accessibility Service to capture video frames.")
        val duration = args.optDouble("duration_seconds", 3.5)
        val count = args.optInt("frame_count", 4)
        val focus = args.optString("focus").trim()
        _uiState.update { it.copy(status = AgentStatus(AgentPhase.THINKING, "Analyzing video frames…", focus.take(40))) }
        val result = com.example.core.system.VideoFrameAnalyzer.captureFrames(
            context = appContext,
            phone = accessibility,
            durationSeconds = duration,
            frameCount = count,
            focus = focus,
            onFrameCaptured = { jpeg -> liveRunner?.sendVideoFrame(jpeg) },
        )
        com.example.core.memory.AssistantContextJournal.recordToolAction(
            appContext,
            "analyze_video_frames",
            "${result.frames.size} frames in ${result.foregroundPackage}",
            if (result.isMediaActive) "ACTIVE" else "STATIC",
        )
        val framesJson = org.json.JSONArray()
        result.frames.forEach { f ->
            framesJson.put(
                JSONObject()
                    .put("index", f.index)
                    .put("elapsedMs", f.elapsedMs)
                    .put("changeScore", f.changeScore)
                    .put("textDelta", f.textDelta)
            )
        }
        return JSONObject()
            .put("status", "ok")
            .put("isMediaActive", result.isMediaActive)
            .put("foregroundPackage", result.foregroundPackage)
            .put("frameCount", result.frames.size)
            .put("frames", framesJson)
            .put("summary", result.summary)
    }

    private fun handleUpdateAssistantSetting(args: JSONObject): JSONObject {
        val key = args.optString("setting").trim().lowercase().replace("-", "_").replace(" ", "_")
        val rawVal = args.optString("value").trim()
        val valLower = rawVal.lowercase()
        val asBool = valLower == "true" || valLower == "on" || valLower == "enable" || valLower == "enabled" || valLower == "yes" || valLower == "1"

        val message = when (key) {
            "theme", "app_theme", "color" -> {
                val id = AppThemeId.fromWire(valLower)
                AppThemeStore.selectTheme(appContext, id)
                "Updated app theme to ${id.name.lowercase().replaceFirstChar { it.uppercase() }}."
            }
            "engine_mode", "engine", "mode" -> {
                val target = EngineMode.fromWire(valLower)
                if (_uiState.value.canConfigure) {
                    setEngineMode(target)
                } else {
                    prefs.edit().putString(KEY_ENGINE_MODE, target.wire).apply()
                    _uiState.update { it.copy(engineMode = target) }
                }
                "Switched engine mode to ${target.title}."
            }
            "interaction_mode" -> {
                val mode = if (valLower.contains("hint")) InteractionMode.HINT else InteractionMode.ACT
                setInteractionMode(mode)
                "Switched interaction mode to ${mode.name.lowercase().replaceFirstChar { it.uppercase() }}."
            }
            "skip_countdowns", "skip_action_countdowns" -> {
                setSkipActionCountdowns(asBool)
                OfflineModeStore.setSkipActionCountdowns(appContext, asBool)
                if (asBool) "Action countdowns skipped." else "Action countdowns enabled."
            }
            "hybrid_fallback", "hybrid_protected_fallback" -> {
                OfflineModeStore.setHybridProtectedFallback(appContext, asBool)
                if (asBool) "Hybrid offline fallback enabled." else "Hybrid offline fallback disabled."
            }
            "system_control", "direct_system_control" -> {
                setDirectSystemControlEnabled(asBool)
                if (asBool) "Direct system control enabled." else "Direct system control disabled. Manual UI navigation will be used."
            }
            "speak_replies", "voice_replies" -> {
                VoiceOutputStore.setSpeakRepliesInStaticModes(appContext, asBool)
                if (asBool) "Spoken replies enabled." else "Spoken replies muted."
            }
            "wifi_only_downloads", "wifi_only" -> {
                OfflineModeStore.setWifiOnlyDownloads(appContext, asBool)
                if (asBool) "Wi-Fi only downloads enabled." else "Wi-Fi only downloads disabled."
            }
            "speech_rate", "voice_speed" -> {
                val rate = rawVal.removeSuffix("x").toFloatOrNull()?.coerceIn(0.6f, 1.8f)
                    ?: return JSONObject().put("status", "error").put("error", "speech_rate must be a number between 0.6 and 1.8.")
                VoiceOutputStore.setSpeechRate(appContext, rate)
                "Updated speech speed to ${rate}x."
            }
            "proactive_notifications", "notification_triage" -> {
                com.example.core.system.NotificationRulesStore.setEnabled(appContext, asBool)
                if (asBool) "Proactive notification management enabled." else "Proactive notification management disabled."
            }
            "personalization" -> {
                PersonalizationStore.setEnabled(appContext, asBool)
                if (asBool) "Personalization enabled." else "Personalization disabled."
            }
            "navigate", "open_screen", "screen" -> {
                val route = when {
                    valLower.contains("system") || valLower.contains("file") || valLower.contains("memory") || valLower.contains("journal") -> "system_access"
                    valLower.contains("permission") -> "permissions"
                    valLower.contains("task") -> "tasks"
                    valLower.contains("learning") -> "learning"
                    valLower.contains("personal") -> "personalization"
                    valLower.contains("voice") -> "voice_output"
                    valLower.contains("offline") -> "offline_mode/MODELS"
                    valLower.contains("wake") -> "wake_word"
                    valLower.contains("api") -> "api_setup"
                    valLower.contains("setting") -> "settings"
                    else -> "home"
                }
                _navEvents.tryEmit(route)
                "Opened $route."
            }
            else -> return JSONObject()
                .put("status", "unsupported_setting")
                .put("setting", key)
                .put("message", "Supported: theme, engine_mode, interaction_mode, skip_countdowns, hybrid_fallback, speak_replies, wifi_only_downloads, speech_rate, proactive_notifications, personalization, navigate.")
        }
        com.example.core.memory.AssistantContextJournal.recordToolAction(appContext, "update_assistant_setting", "$key=$rawVal", "OK")
        com.example.core.memory.LongTermMemoryStore.recordUsagePattern(appContext, "Setting: $key")
        return JSONObject()
            .put("status", "updated")
            .put("setting", key)
            .put("value", rawVal)
            .put("message", message)
    }

    override fun onCleared() {
        StardiveSessionService.onStopRequested = null
        StardiveSessionService.onConfirmDecision = null
        StardiveSessionService.onAiFeedbackDecision = null
        StardiveSessionService.onSelectExternalAi = null
        StardiveSessionService.onInteractionModeChanged = null
        TaskExecutionCoordinator.liveListeningAiExecutor = null
        TaskExecutionCoordinator.onRestRequested = null
        StardiveSessionService.clearVisuals()
        ExternalAiBridge.clearHelpSession()
        ExternalAiScreenshotSharer.cleanupTempScreenshot(appContext)
        micCapture?.stop()
        liveRunner?.stop()
        customRunner?.stop()
        ttsSpeaker?.shutdown()
        viewModelScope.launch(Dispatchers.IO) { offlineLlmEngine.unload() }
        voiceAudioSession.release()
        StardiveSessionService.stop(appContext)
        super.onCleared()
    }

    companion object {
        private const val PREFS_NAME = "stardive_prefs"
        private const val KEY_ENGINE_MODE = "engine_mode"
        private const val KEY_INTERACTION_MODE = "interaction_mode"
        private const val KEY_LIVE_AUTH_MODE = "live_auth_mode"
        private const val KEY_LIVE_BACKEND_URL = "live_backend_url"
        private const val KEY_GEMINI_MODEL_CATEGORY = "gemini_model_category"
        private const val KEY_GEMINI_LIVE_MODEL = "gemini_live_model"
        private const val KEY_GEMINI_STATIC_MODEL = "gemini_static_model"
        private const val KEY_ACTION_CHOICE = "action_choice"
        private const val KEY_VOICE_CHOICE = "voice_choice"
        private const val KEY_SKIP_COUNTDOWNS = "skip_countdowns"
    }
}
