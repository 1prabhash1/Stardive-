package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.firebase.configureAppCheck
import com.example.core.wakeword.ZeroMicWakeHelper
import com.example.data.KeyProvider
import com.example.service.MediaProjectionCaptureService
import com.example.service.WakeWordService
import com.example.service.tasks.TaskNotificationHelper
import com.example.ui.SessionController
import com.example.ui.screens.CustomProviderScreen
import com.example.ui.screens.EngineSetupScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.KeyEditorScreen
import com.example.ui.screens.LearningScreen
import com.example.ui.screens.ModelSpecificationScreen
import com.example.ui.screens.OfflineModeScreen
import com.example.ui.screens.OfflineModeTab
import com.example.ui.screens.PermissionsScreen
import com.example.ui.screens.PersonalizationScreen
import com.example.ui.screens.ProviderPickerScreen
import com.example.ui.screens.RecentTapsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.screens.VoiceOutputScreen
import com.example.ui.screens.VoicePackageSetupScreen
import com.example.ui.screens.WakeWordScreen
import com.example.ui.screens.summarizePermissions
import com.example.ui.theme.StardiveTheme

class MainActivity : ComponentActivity() {
    private val session: SessionController by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        when {
            intent?.action == WakeWordService.ACTION_WAKE_WORD_TRIGGERED ->
                session.activateFromWakeWordIntent()
            ZeroMicWakeHelper.isZeroMicWakeIntent(intent) ->
                session.activateFromZeroMicWake()
        }

        setContent {
            StardiveTheme {
                val navController = rememberNavController()
                val state by session.uiState.collectAsStateWithLifecycle()

                var pendingEnableWakeWordAfterPermission by rememberSaveable { mutableStateOf(false) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                ) { results ->
                    session.refreshEnvironmentState()
                    if (pendingEnableWakeWordAfterPermission) {
                        pendingEnableWakeWordAfterPermission = false
                        if (results[Manifest.permission.RECORD_AUDIO] == true) {
                            session.setWakeWordEnabled(true)
                        }
                    }
                }

                var pendingBurstConsent by rememberSaveable { mutableStateOf(false) }

                val mediaProjectionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult(),
                ) { result ->
                    val data = result.data
                    if (result.resultCode == Activity.RESULT_OK && data != null) {
                        if (pendingBurstConsent) {
                            session.setBurstMediaProjectionEnabled(true)
                            pendingBurstConsent = false
                        }
                        MediaProjectionCaptureService.startWithConsent(this@MainActivity, result.resultCode, data)
                    } else if (pendingBurstConsent) {
                        pendingBurstConsent = false
                        session.setBurstMediaProjectionEnabled(false)
                    }
                }

                val launchMediaProjectionConsent = { forBurst: Boolean ->
                    pendingBurstConsent = forBurst
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
                }

                val toggleMediaProjectionFallback = {
                    if (state.mediaProjectionReady) {
                        session.stopMediaProjectionFallback()
                    } else {
                        launchMediaProjectionConsent(false)
                    }
                }

                val requestPermissions = {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    permissionLauncher.launch(perms.toTypedArray())
                }

                val tasks by session.scheduledTasks.collectAsStateWithLifecycle()
                val taskLogs by session.taskLogs.collectAsStateWithLifecycle()
                val lessons by session.learnedLessons.collectAsStateWithLifecycle()
                val activeDrafts by session.activeDrafts.collectAsStateWithLifecycle()

                val requestPhonePermission = {
                    permissionLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
                }
                val requestNotificationPermission = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    }
                }

                // Automatically exit secondary screens if a session begins.
                LaunchedEffect(state.canConfigure) {
                    if (!state.canConfigure && navController.currentDestination?.route != ROUTE_HOME) {
                        navController.popBackStack(ROUTE_HOME, inclusive = false)
                    }
                }
                LaunchedEffect(intent) {
                    if (intent?.getBooleanExtra(TaskNotificationHelper.EXTRA_OPEN_TASKS, false) == true) {
                        navController.navigate(ROUTE_TASKS) {
                            launchSingleTop = true
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HOME,
                    enterTransition = {
                        slideInHorizontally(
                            animationSpec = tween(280, easing = FastOutSlowInEasing),
                            initialOffsetX = { fullWidth -> fullWidth / 4 },
                        ) + fadeIn(animationSpec = tween(240))
                    },
                    exitTransition = {
                        slideOutHorizontally(
                            animationSpec = tween(260, easing = FastOutSlowInEasing),
                            targetOffsetX = { fullWidth -> -fullWidth / 8 },
                        ) + fadeOut(animationSpec = tween(180))
                    },
                    popEnterTransition = {
                        slideInHorizontally(
                            animationSpec = tween(260, easing = FastOutSlowInEasing),
                            initialOffsetX = { fullWidth -> -fullWidth / 8 },
                        ) + fadeIn(animationSpec = tween(220))
                    },
                    popExitTransition = {
                        slideOutHorizontally(
                            animationSpec = tween(260, easing = FastOutSlowInEasing),
                            targetOffsetX = { fullWidth -> fullWidth / 4 },
                        ) + fadeOut(animationSpec = tween(180))
                    },
                ) {
                    composable(ROUTE_HOME) {
                        HomeScreen(
                            state = state,
                            catalog = session.catalog,
                            onTalkClick = {
                                if (!state.micPermissionGranted && state.canConfigure) {
                                    requestPermissions()
                                } else {
                                    session.toggleSession()
                                }
                            },
                            onSendTextCommand = { text -> session.sendTextCommand(text) },
                            onConfirmRiskDecision = { approved -> session.confirmPendingAction(approved) },
                            onCancelConfirm = { session.cancelActiveAction() },
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                            onSelectVoice = { session.setVoiceChoice(it) },
                            onRequestMicPermission = requestPermissions,
                            onOpenAccessibilitySettings = { openAccessibilitySettings() },
                            onOpenOpenRouterKey = {
                                navController.navigate(ROUTE_ENGINE_SETUP)
                            },
                            onOpenGeminiKey = {
                                navController.navigate(ROUTE_ENGINE_SETUP)
                            },
                            onClearProblem = { session.clearProblem() },
                            onOpenOverlaySettings = { openOverlaySettings() },
                            onSelectInteractionMode = { session.setInteractionMode(it) },
                            onOpenTasks = { navController.navigate(ROUTE_TASKS) },
                            drafts = activeDrafts,
                            onSendDraftReply = { draft -> session.sendDraftReply(draft) },
                            onOpenSmsDraft = { draft -> session.openSmsDraft(draft.recipient, draft.draftText, draft.id) },
                            onDiscardDraft = { draft -> session.discardDraft(draft) },
                            onExternalAiHelpful = { session.markExternalAiHelpful() },
                            onTryNextExternalAi = { session.tryNextExternalAi() },
                            onSelectExternalAi = { agentName -> session.selectExternalAi(agentName) },
                            onOpenCustomProvider = { navController.navigate(ROUTE_ENGINE_SETUP) },
                            onOpenOfflineVoiceInput = {
                                navController.navigate("$ROUTE_OFFLINE_MODE/${OfflineModeTab.VOICE_INPUT.name}")
                            },
                            onOpenOfflineVoiceOutput = {
                                navController.navigate("$ROUTE_OFFLINE_MODE/${OfflineModeTab.VOICE_OUTPUT.name}")
                            },
                            onOpenPermissions = { navController.navigate(ROUTE_PERMISSIONS) },
                            onOpenVoiceOutput = { navController.navigate(ROUTE_VOICE_OUTPUT) },
                        )
                    }

                    composable(ROUTE_TASKS) {
                        TasksScreen(
                            state = state,
                            tasks = tasks,
                            logs = taskLogs,
                            drafts = activeDrafts,
                            onBack = { navController.popBackStack() },
                            onPauseResume = { id, pause -> session.pauseOrResumeTask(id, pause) },
                            onDeleteTask = { id -> session.deleteScheduledTask(id) },
                            onApproveLateRun = { id -> session.approveLateRun(id) },
                            onTestFireNow = { id -> session.testFireTaskNow(id) },
                            onSetAllowGroups = { id, allow -> session.setNotificationTaskAllowGroups(id, allow) },
                            onOpenSmsDraft = { num, body -> session.openSmsDraft(num, body) },
                            onRequestExactAlarm = { openExactAlarmSettings() },
                            onRequestPhonePermission = requestPhonePermission,
                            onRequestNotifications = requestNotificationPermission,
                            onOpenNotificationAccess = { openNotificationListenerSettings() },
                        )
                    }

                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(
                            state = state,
                            catalog = session.catalog,
                            onDone = { navController.popBackStack() },
                            onSelectEngineMode = { session.setEngineMode(it) },
                            onSelectVoice = { session.setVoiceChoice(it) },
                            onSetSkipCountdowns = { session.setSkipActionCountdowns(it) },
                            onOpenRecentTaps = { navController.navigate(ROUTE_RECENT_TAPS) },
                            onOpenLearning = { navController.navigate(ROUTE_LEARNING) },
                            onOpenAccessibilitySettings = { openAccessibilitySettings() },
                            onOpenNotificationAccessSettings = { openNotificationListenerSettings() },
                            onSetClipboardEnabled = { session.setClipboardPermissionEnabled(it) },
                            onOpenOverlaySettings = { openOverlaySettings() },
                            onToggleMediaProjectionFallback = toggleMediaProjectionFallback,
                            onRequestMicPermission = requestPermissions,
                            onOpenWakeWord = { navController.navigate(ROUTE_WAKE_WORD) },
                            onToggleWakeWord = { enabled ->
                                if (enabled && !state.micPermissionGranted) {
                                    pendingEnableWakeWordAfterPermission = true
                                    requestPermissions()
                                } else {
                                    session.setWakeWordEnabled(enabled)
                                }
                            },
                            onOpenPersonalization = { navController.navigate(ROUTE_PERSONALIZATION) },
                            onTogglePersonalization = { session.setPersonalizationEnabled(it) },
                            onOpenVoiceOutput = { navController.navigate(ROUTE_VOICE_OUTPUT) },
                            onSelectAppAssistant = { session.setPreferredAppAssistant(it) },
                            onSetSpecificationEnabled = { session.setSpecificationEnabled(it) },
                            onSetAssistantFeatureNotNeeded = { feature, notNeeded ->
                                session.setAssistantFeatureNotNeeded(feature, notNeeded)
                            },
                            onSetAssistantFeatureModelOverride = { feature, model ->
                                session.setAssistantFeatureModelOverride(feature, model)
                            },
                            onOpenOfflineMode = { tab ->
                                navController.navigate("$ROUTE_OFFLINE_MODE/${tab.name}")
                            },
                            onOpenPermissions = { navController.navigate(ROUTE_PERMISSIONS) },
                            onOpenModelSpecification = { navController.navigate(ROUTE_MODEL_SPECIFICATION) },
                            onOpenEngineSetup = { navController.navigate(ROUTE_ENGINE_SETUP) },
                            onOpenVoicePackageSetup = { navController.navigate(ROUTE_VOICE_PACKAGE_SETUP) },
                            onSelectGeminiModelCategory = { session.setGeminiModelCategory(it) },
                            onSelectGeminiLiveModel = { session.setGeminiLiveModel(it) },
                            onSelectGeminiStaticModel = { session.setGeminiStaticModel(it) },
                            onSelectActionChoice = { session.setActionChoice(it) },
                        )
                    }

                    composable(ROUTE_ENGINE_SETUP) {
                        EngineSetupScreen(
                            state = state,
                            onOpenKeyEditor = { provider ->
                                navController.navigate("key_editor/${provider.name}")
                            },
                            onOpenCustomProvider = { navController.navigate(ROUTE_CUSTOM_PROVIDER) },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(ROUTE_VOICE_PACKAGE_SETUP) {
                        VoicePackageSetupScreen(
                            state = state,
                            onSelectVoice = { session.setVoiceChoice(it) },
                            onOpenEngineSetup = { navController.navigate(ROUTE_ENGINE_SETUP) },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(ROUTE_MODEL_SPECIFICATION) {
                        val offlineSettings = com.example.core.offline.OfflineModeStore.state.collectAsStateWithLifecycle().value
                        val activeEnginePair = when (state.engineMode) {
                            com.example.ui.EngineMode.GEMINI_LIVE -> {
                                val isLive = state.geminiModelCategory == com.example.core.live.GeminiModelCategory.LIVE
                                val raw = if (isLive) state.geminiLiveModel else state.geminiStaticModel
                                com.example.core.live.GeminiModelCatalog.displayNameFor(raw, state.geminiModelCategory) to isLive
                            }
                            com.example.ui.EngineMode.OPEN_ROUTER -> session.catalog.model(state.actionChoice.id).name to false
                            com.example.ui.EngineMode.CUSTOM_PROVIDER -> state.customProviderConfig.modelId.ifBlank { "Custom AI" } to false
                            com.example.ui.EngineMode.OFFLINE -> {
                                val id = offlineSettings.selectedModelId
                                    ?: com.example.core.offline.OfflineModelCatalog.downloadedModelIds(this@MainActivity).firstOrNull()
                                (com.example.core.offline.OfflineModelCatalog.findSpec(id)?.shortName ?: "Offline Model") to false
                            }
                        }
                        ModelSpecificationScreen(
                            settings = state.externalAssistantSettings,
                            fetchedModels = state.fetchedCapabilityModels,
                            activeEngineName = activeEnginePair.first,
                            activeEngineIsLive = activeEnginePair.second,
                            onSetSpecificationEnabled = { session.setSpecificationEnabled(it) },
                            onSetFeatureNotNeeded = { feature, notNeeded ->
                                session.setAssistantFeatureNotNeeded(feature, notNeeded)
                            },
                            onSetFeatureModelOverride = { feature, model ->
                                session.setAssistantFeatureModelOverride(feature, model)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(ROUTE_PERMISSIONS) {
                        PermissionsScreen(
                            state = state,
                            onOpenAccessibilitySettings = { openAccessibilitySettings() },
                            onRequestMicPermission = requestPermissions,
                            onOpenOverlaySettings = { openOverlaySettings() },
                            onToggleMediaProjectionFallback = toggleMediaProjectionFallback,
                            onOpenNotificationAccessSettings = { openNotificationListenerSettings() },
                            onSetClipboardEnabled = { session.setClipboardPermissionEnabled(it) },
                            onOpenWakeWord = { navController.navigate(ROUTE_WAKE_WORD) },
                            onToggleWakeWord = { enabled ->
                                if (enabled && !state.micPermissionGranted) {
                                    pendingEnableWakeWordAfterPermission = true
                                    requestPermissions()
                                } else {
                                    session.setWakeWordEnabled(enabled)
                                }
                            },
                            onOpenPersonalization = { navController.navigate(ROUTE_PERSONALIZATION) },
                            onTogglePersonalization = { session.setPersonalizationEnabled(it) },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = "key_editor/{provider}",
                        arguments = listOf(navArgument("provider") { type = NavType.StringType }),
                    ) { entry ->
                        val providerName = entry.arguments?.getString("provider") ?: KeyProvider.OPEN_ROUTER.name
                        val provider = runCatching { KeyProvider.valueOf(providerName) }
                            .getOrDefault(KeyProvider.OPEN_ROUTER)
                        val saved = when (provider) {
                            KeyProvider.GEMINI -> state.geminiKeySaved
                            KeyProvider.OPEN_ROUTER -> state.openRouterSaved
                            KeyProvider.SONIOX -> state.sonioxSaved
                            KeyProvider.ELEVENLABS -> state.elevenLabsSaved
                            KeyProvider.GOOGLE_CLOUD_TTS -> state.googleCloudTtsSaved
                            KeyProvider.MURF_AI -> state.murfAiSaved
                        }
                        KeyEditorScreen(
                            provider = provider,
                            initiallySaved = saved,
                            readExistingKey = { session.secretStore.get(provider.account) },
                            onSaveKey = { key -> session.saveApiKey(provider, key) },
                            onRemoveKey = { session.removeApiKey(provider) },
                            onBack = { navController.popBackStack() },
                            liveAuthMode = state.liveAuthMode,
                            firebaseLiveAvailable = state.firebaseLiveAvailable,
                            firebaseUnavailableReason = state.firebaseUnavailableReason,
                            liveBackendUrl = state.liveBackendUrl,
                            onSelectLiveAuthMode = { session.setLiveAuthMode(it) },
                            onSaveLiveBackend = { url, token -> session.saveLiveBackendSettings(url, token) },
                            onTestLiveBackend = { url -> session.testLiveBackend(url) },
                            geminiModelCategory = state.geminiModelCategory,
                            geminiLiveModel = state.geminiLiveModel,
                            geminiStaticModel = state.geminiStaticModel,
                            onSelectGeminiModelCategory = { session.setGeminiModelCategory(it) },
                            onSelectGeminiLiveModel = { session.setGeminiLiveModel(it) },
                            onSelectGeminiStaticModel = { session.setGeminiStaticModel(it) },
                            catalog = session.catalog,
                            currentActionChoice = state.actionChoice,
                            onSelectActionChoice = { session.setActionChoice(it) },
                            onOpenProviderPicker = { navController.navigate(ROUTE_PROVIDERS) },
                        )
                    }

                    composable(ROUTE_PROVIDERS) {
                        ProviderPickerScreen(
                            catalog = session.catalog,
                            choice = state.actionChoice,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(ROUTE_RECENT_TAPS) {
                        RecentTapsScreen(
                            taps = state.recentTaps,
                            onClear = { session.clearTaps() },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(ROUTE_LEARNING) {
                        LearningScreen(
                            snapshot = state.neuralLearning,
                            lessons = lessons,
                            onDeleteLesson = { id -> session.deleteLesson(id) },
                            onClearAllLessons = { session.clearAllLessons() },
                            onResetNeuralWeights = { session.resetNeuralLearning() },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(ROUTE_CUSTOM_PROVIDER) {
                        CustomProviderScreen(
                            initialConfig = state.customProviderConfig,
                            initiallyKeySaved = state.customProviderKeySaved,
                            readExistingKey = { session.readCustomProviderKey() },
                            onTestConnection = { config, key -> session.testCustomProviderConnection(config, key) },
                            onFetchModels = { config, key -> session.fetchCustomProviderModels(config, key) },
                            onSaveAndActivate = { config, key, activate ->
                                session.saveCustomProviderConfig(config, key, activate)
                            },
                            onRemoveKey = { session.removeCustomProviderKey() },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(ROUTE_WAKE_WORD) {
                        WakeWordScreen(
                            onBack = { navController.popBackStack() },
                            onSetTriggerMode = { session.setWakeTriggerMode(it) },
                            onSetAutoStartOnExternalWake = { session.setAutoStartOnExternalWake(it) },
                            onSetEnabled = { session.setWakeWordEnabled(it) },
                            onSetPhrase = { session.setWakeWordPhrase(it) },
                            onAddCustomPhrase = { session.addCustomWakePhrase(it) },
                            onRemoveCustomPhrase = { session.removeCustomWakePhrase(it) },
                            onSetSensitivity = { session.setWakeWordSensitivity(it) },
                            onSetAutoAmplifyEnabled = { session.setAutoAmplifyEnabled(it) },
                            onSetVoiceLockEnabled = { session.setVoiceLockEnabled(it) },
                            onSetShakeToListenEnabled = { session.setShakeToListenEnabled(it) },
                            onSetShakeListenSeconds = { session.setShakeListenSeconds(it) },
                            onSetShakeSensitivity = { session.setShakeSensitivity(it) },
                        )
                    }

                    composable(ROUTE_PERSONALIZATION) {
                        PersonalizationScreen(
                            onBack = { navController.popBackStack() },
                            onSetEnabled = { session.setPersonalizationEnabled(it) },
                            onAddItem = { label, value, cat -> session.addPersonalInfo(label, value, cat) },
                            onUpdateItem = { id, label, value, cat ->
                                session.updatePersonalInfo(id, label, value, cat)
                            },
                            onDeleteItem = { id -> session.deletePersonalInfo(id) },
                            onClearAll = { session.clearPersonalInfo() },
                        )
                    }

                    composable(ROUTE_VOICE_OUTPUT) {
                        VoiceOutputScreen(
                            elevenLabsSaved = state.elevenLabsSaved,
                            googleCloudTtsSaved = state.googleCloudTtsSaved,
                            murfAiSaved = state.murfAiSaved,
                            geminiAvailable = state.geminiKeySaved || state.firebaseLiveAvailable ||
                                (state.liveAuthMode == com.example.core.live.LiveAuthMode.BACKEND_RELAY && state.liveBackendUrl.isNotBlank()),
                            previewLiveModelId = state.geminiLiveModel,
                            previewTransportFactory = { scope -> session.createGeminiPreviewTransport(scope) },
                            onOpenEngineSetup = { navController.navigate(ROUTE_ENGINE_SETUP) },
                            onOpenOfflineSpeech = {
                                navController.navigate("$ROUTE_OFFLINE_MODE/${OfflineModeTab.VOICE_OUTPUT.name}")
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = "$ROUTE_OFFLINE_MODE/{tab}",
                        arguments = listOf(navArgument("tab") { type = NavType.StringType }),
                    ) { entry ->
                        val rawTab = entry.arguments?.getString("tab")
                        val initialTab = OfflineModeTab.fromWire(rawTab)
                        val permSummary = summarizePermissions(state)
                        OfflineModeScreen(
                            initialTab = initialTab,
                            permissionsCompleted = permSummary.completed,
                            permissionsTotal = permSummary.total,
                            onOpenPermissions = { navController.navigate(ROUTE_PERMISSIONS) },
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when {
            intent.action == WakeWordService.ACTION_WAKE_WORD_TRIGGERED ->
                session.activateFromWakeWordIntent()
            ZeroMicWakeHelper.isZeroMicWakeIntent(intent) ->
                session.activateFromZeroMicWake()
        }
    }

    override fun onResume() {
        super.onResume()
        session.refreshEnvironmentState()
    }

    private fun openAccessibilitySettings() {
        startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:$packageName"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(intent) }
        }
    }

    private fun openNotificationListenerSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    companion object {
        const val ROUTE_HOME = "home"
        const val ROUTE_TASKS = "tasks"
        const val ROUTE_SETTINGS = "settings"
        const val ROUTE_PROVIDERS = "providers"
        const val ROUTE_RECENT_TAPS = "recent_taps"
        const val ROUTE_LEARNING = "learning"
        const val ROUTE_CUSTOM_PROVIDER = "custom_provider"
        const val ROUTE_WAKE_WORD = "wake_word"
        const val ROUTE_PERSONALIZATION = "personalization"
        const val ROUTE_VOICE_OUTPUT = "voice_output"
        const val ROUTE_OFFLINE_MODE = "offline_mode"
        const val ROUTE_PERMISSIONS = "permissions"
        const val ROUTE_MODEL_SPECIFICATION = "model_specification"
        const val ROUTE_ENGINE_SETUP = "engine_setup"
        const val ROUTE_VOICE_PACKAGE_SETUP = "voice_package_setup"
    }
}
