package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.actionmodels.VoiceChoice
import com.example.core.live.LiveAuthMode
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.InteractionMode
import com.example.core.tasks.MessageDraftEntity
import com.example.data.ActionCatalog
import com.example.speech.VoiceOutputStore
import com.example.ui.EngineMode
import com.example.ui.SessionUiState
import com.example.ui.components.GamingModeCard
import com.example.ui.components.LevelBar
import com.example.ui.components.ModelPickersCard
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassIconButton
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonPrimaryButton
import com.example.ui.components.NeonSegmentedToggle
import com.example.ui.components.StatusChip
import com.example.ui.components.VisualTopicSlidesCard
import com.example.ui.components.neonGlassSurface
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AppThemeId
import com.example.ui.theme.AppThemeStore
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalCrimsonContainer
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

@Composable
fun HomeScreen(
    state: SessionUiState,
    catalog: ActionCatalog,
    onTalkClick: () -> Unit,
    onSendTextCommand: (String) -> Boolean,
    onConfirmRiskDecision: (Boolean) -> Unit,
    onCancelConfirm: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectVoice: (VoiceChoice) -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenApiSetup: () -> Unit = {},
    onClearProblem: () -> Unit = {},
    onOpenOverlaySettings: () -> Unit = {},
    onSelectInteractionMode: (InteractionMode) -> Unit = {},
    onOpenTasks: () -> Unit = {},
    drafts: List<MessageDraftEntity> = emptyList(),
    onSendDraftReply: (MessageDraftEntity) -> Unit = {},
    onOpenSmsDraft: (MessageDraftEntity) -> Unit = {},
    onDiscardDraft: (MessageDraftEntity) -> Unit = {},
    onExternalAiHelpful: () -> Unit = {},
    onTryNextExternalAi: () -> Unit = {},
    onSelectExternalAi: (String) -> Unit = {},
    onOpenOfflineSpeech: () -> Unit = {},
    onOpenVoiceOutput: () -> Unit = {},
    onDismissVisualSummary: () -> Unit = {},
    onSpeakSlide: (String) -> Unit = {},
    gamingState: com.example.core.gaming.GamingModeState = com.example.core.gaming.GamingModeState(),
    onToggleGamingMode: () -> Unit = {},
    onExitGamingMode: () -> Unit = {},
    onToggleGamingShortConfirmations: (Boolean) -> Unit = {},
    onQuickGamingGesture: (com.example.core.gaming.GestureType) -> Unit = {},
    audioLevelFlow: StateFlow<Float>? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isKeyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val offlineSettings by com.example.core.offline.OfflineModeStore.state.collectAsState()
    val voiceOutputSettings by VoiceOutputStore.state.collectAsState()
    var installedVoskIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var installedTinyAsrIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(context, offlineSettings, state.engineMode) {
        withContext(Dispatchers.IO) {
            installedVoskIds = com.example.core.offline.VoskCatalog.installedModelIds(context)
            installedTinyAsrIds = com.example.core.offline.TinyAsrCatalog.installedModelIds(context)
        }
    }
    val voiceOutputLabel = remember(state.engineMode, voiceOutputSettings) {
        if (state.engineMode == EngineMode.OFFLINE) {
            voiceOutputSettings.activeVoiceLabel
        } else if (voiceOutputSettings.cloudTtsProvider != "None") {
            voiceOutputSettings.cloudTtsProvider
        } else {
            voiceOutputSettings.geminiLiveVoice
        }
    }
    var typedCommand by remember { mutableStateOf("") }
    val pulseTransition = rememberInfiniteTransition(label = "cta_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.50f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "cta_pulse_alpha",
    )

    NeonGlassBackground {
        // Atmospheric orbital horizon hero backdrop blended smoothly into the active theme canvas
        val isBlueTheme = AppThemeStore.currentThemeId == AppThemeId.BLUE
        Image(
            painter = painterResource(id = R.drawable.img_horizon),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp)
                .alpha(if (isBlueTheme) 0.45f else 0.24f)
                .align(Alignment.TopCenter),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(284.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        0.0f to (if (isBlueTheme) DeepSpace.copy(alpha = 0.28f) else NeonBlue.copy(alpha = 0.26f)),
                        0.55f to DeepSpace.copy(alpha = if (isBlueTheme) 0.68f else 0.78f),
                        1.0f to Color.Transparent,
                    ),
                ),
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding(),
        ) {
            // Top bar with glowing glass Tasks button, centered wordmark & Settings button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    NeonGlassIconButton(
                        onClick = onOpenTasks,
                        accent = if (state.waitingTaskCount > 0) SignalAmber else HorizonCyan,
                        modifier = Modifier.testTag("tasks_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = stringResource(R.string.action_tasks),
                            tint = if (state.waitingTaskCount > 0) SignalAmber
                            else if (state.armedTaskCount > 0) HorizonCyan
                            else StarlightWhite,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    val badgeCount = if (state.waitingTaskCount > 0) state.waitingTaskCount else state.armedTaskCount
                    if (badgeCount > 0) {
                        Surface(
                            color = if (state.waitingTaskCount > 0) SignalAmber else HorizonCyan,
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 2.dp, end = 2.dp)
                                .border(1.dp, Obsidian, CircleShape),
                        ) {
                            Text(
                                text = badgeCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Obsidian,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        com.example.ui.components.ThemedAppLogo(
                            cornerRadius = 10.dp,
                            contentDescription = "Stardive logo",
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineLarge,
                            color = StarlightWhite,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    val subtitle = when {
                        state.isRunning || state.isStarting -> {
                            val cd = state.status.countdown
                            if (cd != null) "${state.status.label} · ${cd}s" else state.status.label
                        }
                        state.armedTaskCount > 0 || state.waitingTaskCount > 0 -> {
                            buildString {
                                append("Resting · ")
                                if (state.armedTaskCount > 0) append("${state.armedTaskCount} armed")
                                if (state.waitingTaskCount > 0) {
                                    if (state.armedTaskCount > 0) append(" · ")
                                    append("${state.waitingTaskCount} waiting")
                                }
                            }
                        }
                        else -> stringResource(R.string.tagline_idle)
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            state.status.phase == AgentPhase.CONFIRMING || state.waitingTaskCount > 0 -> SignalAmber
                            state.status.phase == AgentPhase.ERROR -> SignalCrimson
                            state.isRunning || state.armedTaskCount > 0 -> HorizonCyan
                            else -> StarlightMuted
                        },
                        textAlign = TextAlign.Center,
                    )
                }

                NeonGlassIconButton(
                    onClick = onOpenSettings,
                    enabled = state.canConfigure,
                    accent = HorizonCyan,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .testTag("settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.action_settings),
                        tint = StarlightWhite,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }

            // Live neon waveform level bar (isolated scope avoids full-screen recompositions per audio frame)
            LiveLevelBar(
                audioLevelFlow = audioLevelFlow,
                fallbackLevel = state.level,
                active = state.isRunning,
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 36.dp, vertical = 8.dp),
            )

            // Readiness status glass chips (horizontally scrollable for narrow screens)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                when (state.engineMode) {
                    EngineMode.GEMINI_LIVE -> {
                        val effective = LiveAuthMode.resolveEffective(
                            selected = state.liveAuthMode,
                            firebaseConfigured = state.firebaseLiveAvailable,
                            userKeySaved = state.geminiKeySaved,
                        )
                        val chipLabel = when (effective) {
                            LiveAuthMode.FIREBASE_NO_KEY -> if (state.firebaseLiveAvailable) effective.shortLabel else "Add Gemini Key"
                            LiveAuthMode.USER_API_KEY -> if (state.geminiKeySaved) effective.shortLabel else "Add Gemini Key"
                            LiveAuthMode.BACKEND_RELAY -> effective.shortLabel
                        }
                        val chipReady = when (effective) {
                            LiveAuthMode.FIREBASE_NO_KEY -> state.firebaseLiveAvailable
                            LiveAuthMode.USER_API_KEY -> state.geminiKeySaved
                            LiveAuthMode.BACKEND_RELAY -> state.liveBackendUrl.isNotBlank()
                        }
                        val chipClick = when {
                            effective == LiveAuthMode.USER_API_KEY && !state.geminiKeySaved -> onOpenApiSetup
                            effective == LiveAuthMode.FIREBASE_NO_KEY && !state.firebaseLiveAvailable -> onOpenApiSetup
                            else -> onOpenSettings
                        }
                        StatusChip(
                            label = chipLabel,
                            ready = chipReady,
                            onClick = chipClick,
                            modifier = Modifier.testTag("status_key_chip"),
                        )
                    }
                    EngineMode.CUSTOM_PROVIDER -> {
                        val label = if (state.customProviderConfig.isConfigured) {
                            state.customProviderConfig.providerName.take(14).ifBlank { "Custom AI" }
                        } else {
                            "Setup Custom AI"
                        }
                        StatusChip(
                            label = label,
                            ready = state.customProviderConfig.isConfigured,
                            onClick = if (state.customProviderConfig.isConfigured) onOpenSettings else onOpenApiSetup,
                            modifier = Modifier.testTag("status_key_chip"),
                        )
                    }
                    EngineMode.OPEN_ROUTER -> {
                        StatusChip(
                            label = if (state.openRouterSaved) "API Key" else "Add Key",
                            ready = state.openRouterSaved,
                            onClick = if (state.openRouterSaved) onOpenSettings else onOpenApiSetup,
                            modifier = Modifier.testTag("status_key_chip"),
                        )
                    }
                    EngineMode.OFFLINE -> {
                        StatusChip(
                            label = "Offline Mode",
                            ready = true,
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("status_key_chip"),
                        )
                    }
                }
                StatusChip(
                    label = if (state.accessibilityConnected) "Control On" else "Enable Control",
                    ready = state.accessibilityConnected,
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.testTag("status_accessibility_chip"),
                )
                StatusChip(
                    label = if (state.micPermissionGranted) "Mic Ready" else "Allow Mic",
                    ready = state.micPermissionGranted,
                    onClick = onRequestMicPermission,
                    modifier = Modifier.testTag("status_mic_chip"),
                )
                StatusChip(
                    label = if (gamingState.enabled) "Gaming On" else "Gaming Mode",
                    ready = gamingState.enabled,
                    onClick = onToggleGamingMode,
                    modifier = Modifier.testTag("status_gaming_chip"),
                )
            }

            // Scrollable glass content feed
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (gamingState.enabled) {
                    item(key = "gaming_mode_card") {
                        GamingModeCard(
                            gamingState = gamingState.copy(voiceListening = state.isRunning),
                            onToggleShortConfirmations = onToggleGamingShortConfirmations,
                            onQuickGesture = onQuickGamingGesture,
                            onExitGamingMode = onExitGamingMode,
                        )
                    }
                }
                if (state.activeVisualSummary != null) {
                    item {
                        VisualTopicSlidesCard(
                            summary = state.activeVisualSummary,
                            onDismiss = onDismissVisualSummary,
                            onSpeakSlide = onSpeakSlide,
                        )
                    }
                }

                if (state.pendingConfirmation != null && !state.overlayPermissionGranted) {
                    item {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = SignalAmber,
                            highlighted = true,
                            fillTop = SignalAmberContainer,
                            fillBottom = DeepSpace.copy(alpha = 0.85f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("risk_confirmation_card"),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = SignalAmber,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Confirmation required",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = SignalAmber,
                                        )
                                        Text(
                                            text = "${state.pendingConfirmation}\nSay \"OK\" or \"Accepted\", or tap Allow.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = StarlightWhite,
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    TextButton(onClick = onOpenOverlaySettings) {
                                        Text("Enable Floating", color = SignalAmber, fontWeight = FontWeight.SemiBold)
                                    }
                                    TextButton(
                                        onClick = { onConfirmRiskDecision(false) },
                                        modifier = Modifier.testTag("risk_cancel_button"),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.action_cancel),
                                            color = StarlightWhite,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Button(
                                        onClick = { onConfirmRiskDecision(true) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SignalAmber,
                                            contentColor = Obsidian,
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.testTag("risk_allow_button"),
                                    ) {
                                        Text("Allow", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                } else if (state.status.phase == AgentPhase.CONFIRMING && state.status.countdown != null) {
                    item {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = SignalAmber,
                            highlighted = true,
                            fillTop = SignalAmberContainer,
                            fillBottom = DeepSpace.copy(alpha = 0.85f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = SignalAmber,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Running in ${state.status.countdown}s",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = SignalAmber,
                                    )
                                    Text(
                                        text = state.status.detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = StarlightWhite,
                                    )
                                }
                                TextButton(onClick = onCancelConfirm) {
                                    Text(
                                        text = stringResource(R.string.action_cancel),
                                        color = SignalAmber,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                if (drafts.isNotEmpty()) {
                    item {
                        PendingDraftsCard(
                            drafts = drafts,
                            onSendReply = onSendDraftReply,
                            onOpenSms = onOpenSmsDraft,
                            onDiscard = onDiscardDraft,
                        )
                    }
                }

                val activeHelp = state.externalAiHelp
                if (activeHelp != null && (activeHelp.availableOptions.isNotEmpty() || activeHelp.nextAgentLabel.isNotBlank())) {
                    item {
                        ExternalAiFeedbackCard(
                            help = activeHelp,
                            onHelpful = onExternalAiHelpful,
                            onTryNext = onTryNextExternalAi,
                            onSelectAgent = onSelectExternalAi,
                        )
                    }
                }

                if (state.engineMode == EngineMode.CUSTOM_PROVIDER) {
                    item {
                        CustomProviderSummaryCard(
                            providerName = state.customProviderConfig.providerName,
                            baseUrl = state.customProviderConfig.baseUrl,
                            modelId = state.customProviderConfig.modelId,
                            unrestricted = state.customProviderConfig.unrestrictedMode,
                            sendScreenshots = state.customProviderConfig.sendScreenshots,
                            speakReplies = state.customProviderConfig.speakReplies,
                            configured = state.customProviderConfig.isConfigured,
                            enabled = state.canConfigure,
                            onConfigure = onOpenApiSetup,
                        )
                    }
                } else {
                    item {
                        ModelPickersCard(
                            actionChoice = state.actionChoice,
                            voiceChoice = state.voiceChoice,
                            catalog = catalog,
                            enabled = state.canConfigure,
                            isRunning = state.isRunning,
                            engineMode = state.engineMode,
                            geminiModelCategory = state.geminiModelCategory,
                            geminiLiveModel = state.geminiLiveModel,
                            geminiStaticModel = state.geminiStaticModel,
                            sonioxSaved = state.sonioxSaved,
                            openRouterSaved = state.openRouterSaved,
                            offlineVoskModelId = offlineSettings.activeVoskModelId,
                            installedVoskModelIds = installedVoskIds,
                            offlineTinyAsrModelId = offlineSettings.activeTinyAsrModelId,
                            installedTinyAsrModelIds = installedTinyAsrIds,
                            useTinyAsrOffline = offlineSettings.useTinyAsrOffline,
                            voiceOutputLabel = voiceOutputLabel,
                            onSelectOfflineVosk = { modelId ->
                                com.example.core.offline.OfflineModeStore.selectVoskModel(context, modelId)
                            },
                            onSelectOfflineTinyAsr = { modelId ->
                                com.example.core.offline.OfflineModeStore.selectTinyAsrModel(context, modelId)
                            },
                            onOpenOfflineSpeech = onOpenOfflineSpeech,
                            onOpenVoiceOutput = onOpenVoiceOutput,
                            onSelectVoice = onSelectVoice,
                        )
                    }
                }

                if (state.utterances.isEmpty() && state.heard.isEmpty()) {
                    item {
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = NeonBlue,
                            glowEnabled = false,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(HorizonCyan.copy(alpha = 0.14f))
                                        .border(1.dp, HorizonCyan.copy(alpha = 0.35f), CircleShape),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MicOff,
                                        contentDescription = null,
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "Spoken and typed instructions appear here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StarlightMuted,
                                )
                            }
                        }
                    }
                }

                itemsIndexed(state.utterances.reversed()) { idx, text ->
                    val isLatest = idx == 0 && state.isRunning
                    val parsed = remember(text) { parseLogEntry(text) }
                    NeonGlassCard(
                        cornerRadius = 16.dp,
                        accent = if (isLatest) HorizonCyan else NeonBlue,
                        highlighted = isLatest,
                        glowEnabled = isLatest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            if (parsed.speaker != null || parsed.modelBadge != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    parsed.speaker?.let { sp ->
                                        Text(
                                            text = sp,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = when (sp) {
                                                "You" -> HorizonCyan
                                                "Verified", "Stardive", "Deepx" -> SignalEmerald
                                                "Photo check" -> SignalAmber
                                                else -> StarlightMuted
                                            },
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    parsed.modelBadge?.let { badge ->
                                        NeonGlowBadge(
                                            text = badge,
                                            accent = if (parsed.speaker == "Photo check") SignalAmber else HorizonCyan,
                                        )
                                    }
                                }
                            }
                            Text(
                                text = parsed.body,
                                style = MaterialTheme.typography.bodyLarge,
                                color = StarlightWhite,
                            )
                        }
                    }
                }

                if (state.isRunning && state.heard.isNotEmpty() && state.heard != state.utterances.lastOrNull()) {
                    item {
                        Text(
                            text = state.heard,
                            style = MaterialTheme.typography.bodyLarge,
                            color = HorizonCyan,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }

                if (state.isRunning && state.assistantCaption.isNotEmpty()) {
                    item {
                        Text(
                            text = "Stardive: ${state.assistantCaption}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = SignalEmerald,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }

                if (state.isRunning && state.status.detail.isNotEmpty() && state.status.phase == AgentPhase.ACTING) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(SignalEmerald),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${state.status.label} · ${state.status.detail}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalEmerald,
                            )
                        }
                    }
                }
            }

            // Problem banner with smooth reveal
            AnimatedVisibility(
                visible = state.problem.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                NeonGlassCard(
                    cornerRadius = 16.dp,
                    accent = SignalCrimson,
                    highlighted = true,
                    fillTop = SignalCrimsonContainer,
                    fillBottom = DeepSpace.copy(alpha = 0.86f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .testTag("problem_banner"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    ) {
                        Text(
                            text = state.problem,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SignalCrimson,
                            textAlign = TextAlign.Start,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 4.dp),
                        )
                        IconButton(
                            onClick = onClearProblem,
                            modifier = Modifier.testTag("dismiss_problem_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss error",
                                tint = SignalCrimson,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }



            // Frosted glass hybrid text command bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                OutlinedTextField(
                    value = typedCommand,
                    onValueChange = { typedCommand = it },
                    placeholder = {
                        Text("Ask Deepx anything…")
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = neonTextFieldColors(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("text_command_input"),
                )
                NeonGlassIconButton(
                    onClick = {
                        if (onSendTextCommand(typedCommand)) {
                            typedCommand = ""
                        }
                    },
                    enabled = typedCommand.isNotBlank(),
                    accent = HorizonCyan,
                    modifier = Modifier.testTag("send_text_command_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send command",
                        tint = if (typedCommand.isNotBlank()) HorizonCyan else StarlightMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Prompt for Display Over Other Apps when Hint mode needs overlay permission
            AnimatedVisibility(
                visible = !isKeyboardOpen && state.interactionMode == InteractionMode.HINT && !state.overlayPermissionGranted,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                NeonGlassCard(
                    cornerRadius = 16.dp,
                    accent = SignalAmber,
                    highlighted = true,
                    fillTop = SignalAmberContainer,
                    fillBottom = DeepSpace.copy(alpha = 0.86f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .testTag("hint_overlay_warning"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = SignalAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Allow overlay to see Hint circles & labels over apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightWhite,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onOpenOverlaySettings,
                            modifier = Modifier.testTag("enable_overlay_for_hints_button"),
                        ) {
                            Text("Enable", color = SignalAmber, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (!isKeyboardOpen) {
                // Swipeable Act / Hint segmented toggle with animated sliding glow pill
                NeonSegmentedToggle(
                    selectedIndex = if (state.interactionMode == InteractionMode.ACT) 0 else 1,
                    firstLabel = InteractionMode.ACT.label,
                    secondLabel = InteractionMode.HINT.label,
                    firstAccent = HorizonCyan,
                    secondAccent = SignalAmber,
                    onSelect = { idx ->
                        onSelectInteractionMode(if (idx == 0) InteractionMode.ACT else InteractionMode.HINT)
                    },
                    firstIcon = { color ->
                        Icon(
                            imageVector = Icons.Rounded.NearMe,
                            contentDescription = "Act mode with pointer",
                            tint = color,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    secondIcon = { color ->
                        Icon(
                            imageVector = Icons.Rounded.RadioButtonChecked,
                            contentDescription = "Hint mode with rings",
                            tint = color,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    firstTestTag = "mode_act_button",
                    secondTestTag = "mode_hint_button",
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .testTag("interaction_mode_selector"),
                )

                // Primary luminous neon Talk / Stop CTA with ambient pulse ring
                val buttonLabel = when {
                    state.isStarting -> stringResource(R.string.action_cancel)
                    state.isStopping -> stringResource(R.string.action_stopping)
                    state.isRunning -> stringResource(R.string.action_stop)
                    else -> stringResource(R.string.action_talk)
                }
                val activeSession = state.isRunning || state.isStarting
                val ctaStart = if (activeSession) SignalCrimson else HorizonCyan
                val ctaEnd = if (activeSession) AuroraIndigo else NeonBlue
                val ctaContent = if (activeSession) SignalCrimson else HorizonCyan

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .drawBehind {
                            if (activeSession || !state.isStopping) {
                                val cr = size.height / 2f
                                drawRoundRect(
                                    color = ctaStart.copy(alpha = if (activeSession) pulseAlpha else pulseAlpha * 0.55f),
                                    cornerRadius = CornerRadius(cr, cr),
                                    style = Stroke(width = if (activeSession) 10.dp.toPx() else 6.dp.toPx()),
                                )
                            }
                        },
                ) {
                    NeonPrimaryButton(
                        onClick = onTalkClick,
                        enabled = !state.isStopping,
                        startColor = ctaStart,
                        endColor = ctaEnd,
                        contentColor = ctaContent,
                        shape = CircleShape,
                        glowEnabled = true,
                        contentPadding = PaddingValues(vertical = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("talk_button"),
                    ) {
                        Icon(
                            imageVector = if (activeSession) Icons.Rounded.Stop else Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = buttonLabel,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun PendingDraftsCard(
    drafts: List<MessageDraftEntity>,
    onSendReply: (MessageDraftEntity) -> Unit,
    onOpenSms: (MessageDraftEntity) -> Unit,
    onDiscard: (MessageDraftEntity) -> Unit,
) {
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = HorizonCyan,
        highlighted = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_pending_drafts_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sms,
                    contentDescription = null,
                    tint = HorizonCyan,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Pending Drafts (${drafts.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = StarlightWhite,
                )
            }
            drafts.take(3).forEach { draft ->
                val isSms = draft.channel == MessageDraftEntity.CHANNEL_SMS
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .neonGlassSurface(
                            cornerRadius = 14.dp,
                            accent = if (isSms) SignalEmerald else NeonBlue,
                            glowEnabled = false,
                        )
                        .padding(12.dp)
                        .testTag("draft_item_${draft.id}"),
                ) {
                    Text(
                        text = if (isSms) "SMS · ${draft.recipient}" else "${draft.appName.ifBlank { "App" }} · ${draft.recipient}",
                        style = MaterialTheme.typography.labelMedium,
                        color = HorizonCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (draft.safetyBlockReason != null) {
                        Text(
                            text = "Approval required: ${draft.safetyBlockReason}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalAmber,
                        )
                    }
                    if (!isSms && draft.incomingSnippet.isNotBlank()) {
                        Text(
                            text = "From message: ${draft.incomingSnippet}",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                            maxLines = 2,
                        )
                    }
                    Text(
                        text = draft.draftText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StarlightWhite,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TextButton(
                            onClick = { onDiscard(draft) },
                            modifier = Modifier.testTag("discard_draft_${draft.id}"),
                        ) {
                            Text("Discard", color = StarlightMuted)
                        }
                        Button(
                            onClick = { if (isSms) onOpenSms(draft) else onSendReply(draft) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSms) SignalEmerald else HorizonCyan,
                                contentColor = Obsidian,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("send_draft_${draft.id}"),
                        ) {
                            Text(
                                text = if (isSms) stringResource(R.string.action_open_sms) else "Send",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalAiFeedbackCard(
    help: ExternalAiBridge.HelpAttemptState,
    onHelpful: () -> Unit,
    onTryNext: () -> Unit,
    onSelectAgent: (String) -> Unit,
) {
    val isChooser = help.choosingOnly || help.lastAgent.isBlank()
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = HorizonCyan,
        highlighted = true,
        glowEnabled = false,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("external_ai_feedback_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = HorizonCyan,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (isChooser) {
                        stringResource(R.string.ai_chooser_title)
                    } else {
                        stringResource(R.string.ai_feedback_title, help.lastAgent)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = StarlightWhite,
                )
                if (!isChooser && help.lastUsedWeb) {
                    NeonGlowBadge(text = "Web AI", accent = SignalAmber)
                }
            }
            if (!help.sourceUrl.isNullOrBlank()) {
                Text(
                    text = "URL included: ${help.sourceUrl}",
                    style = MaterialTheme.typography.bodySmall,
                    color = HorizonCyan,
                    maxLines = 2,
                )
            }
            if (help.triedAgents.size > 1) {
                Text(
                    text = "Tried: ${help.triedAgents.joinToString(" → ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = StarlightMuted,
                )
            }
            Text(
                text = if (isChooser) {
                    stringResource(R.string.ai_chooser_prompt)
                } else {
                    stringResource(R.string.ai_feedback_prompt)
                },
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
            )

            val untriedOptions = remember(help.availableOptions) {
                help.availableOptions.filter { !it.alreadyTried }
            }
            if (untriedOptions.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    untriedOptions.forEach { option ->
                        ExternalAiOptionChip(option = option, onSelect = { onSelectAgent(option.displayName) })
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth(),
            ) {
                NeonGlassOutlinedButton(
                    onClick = onHelpful,
                    accent = if (isChooser) StarlightMuted else SignalEmerald,
                    modifier = Modifier.testTag("external_ai_good_button"),
                ) {
                    if (!isChooser) {
                        Icon(
                            imageVector = Icons.Rounded.ThumbUp,
                            contentDescription = null,
                            tint = SignalEmerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (isChooser) {
                            stringResource(R.string.action_ai_dismiss)
                        } else {
                            stringResource(R.string.action_ai_good)
                        },
                        color = if (isChooser) StarlightMuted else SignalEmerald,
                    )
                }
                if (!isChooser && help.nextAgentLabel.isNotBlank()) {
                    Button(
                        onClick = onTryNext,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HorizonCyan,
                            contentColor = Obsidian,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("external_ai_try_next_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_ai_try_next, help.nextAgentLabel),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalAiOptionChip(
    option: ExternalAiBridge.AgentOption,
    onSelect: () -> Unit,
) {
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(14.dp),
        color = if (option.isInstalled) {
            HorizonCyan.copy(alpha = 0.16f)
        } else {
            DeepSpace.copy(alpha = 0.72f)
        },
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (option.isInstalled) HorizonCyan.copy(alpha = 0.65f) else NeonBlue.copy(alpha = 0.4f),
        ),
        modifier = Modifier
            .testTag("external_ai_option_${option.displayName.lowercase()}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = option.displayName,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = StarlightWhite,
            )
            Text(
                text = if (option.isInstalled) "App" else "Web",
                style = MaterialTheme.typography.labelSmall,
                color = if (option.isInstalled) HorizonCyan else StarlightMuted,
            )
        }
    }
}

@Composable
private fun CustomProviderSummaryCard(
    providerName: String,
    baseUrl: String,
    modelId: String,
    unrestricted: Boolean,
    sendScreenshots: Boolean,
    speakReplies: Boolean,
    configured: Boolean,
    enabled: Boolean,
    onConfigure: () -> Unit,
) {
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = if (configured) HorizonCyan else SignalAmber,
        highlighted = !configured,
        onClick = { if (enabled) onConfigure() },
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("custom_provider_summary_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (configured) HorizonCyan else SignalAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = providerName.ifBlank { stringResource(R.string.custom_provider_title) },
                        style = MaterialTheme.typography.titleSmall,
                        color = StarlightWhite,
                    )
                }
                Text(
                    text = if (configured) "API Setup" else "Setup",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (configured) HorizonCyan else SignalAmber,
                )
            }
            Text(
                text = if (configured) {
                    "$modelId · ${baseUrl.removePrefix("https://").removePrefix("http://")}"
                } else {
                    "Tap to configure your self-hosted or custom OpenAI-compatible AI endpoint."
                },
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
                maxLines = 2,
            )
            if (configured) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (unrestricted) NeonGlowBadge(text = "Unrestricted", accent = SignalEmerald)
                    if (sendScreenshots) NeonGlowBadge(text = "Vision", accent = HorizonCyan)
                    if (speakReplies) NeonGlowBadge(text = "Voice TTS", accent = AuroraIndigo)
                }
            }
        }
    }
}

private data class ParsedLogEntry(
    val speaker: String?,
    val modelBadge: String?,
    val body: String,
)

private fun parseLogEntry(raw: String): ParsedLogEntry {
    val trimmed = raw.trim()
    if (trimmed.startsWith("You:")) {
        return ParsedLogEntry(
            speaker = "You",
            modelBadge = null,
            body = trimmed.removePrefix("You:").trim(),
        )
    }
    if (trimmed.startsWith("Stardive [")) {
        val closeIdx = trimmed.indexOf("]:")
        if (closeIdx > "Stardive [".length) {
            val badge = trimmed.substring("Stardive [".length, closeIdx).trim().ifBlank { null }
            val body = trimmed.substring(closeIdx + 2).trim()
            return ParsedLogEntry(speaker = "Stardive", modelBadge = badge, body = body)
        }
    }
    if (trimmed.startsWith("Stardive:")) {
        return ParsedLogEntry(
            speaker = "Stardive",
            modelBadge = null,
            body = trimmed.removePrefix("Stardive:").trim(),
        )
    }
    if (trimmed.startsWith("Deepx:")) {
        return ParsedLogEntry(
            speaker = "Deepx",
            modelBadge = null,
            body = trimmed.removePrefix("Deepx:").trim(),
        )
    }
    if (trimmed.startsWith("Verified (")) {
        val closeIdx = trimmed.indexOf("):")
        if (closeIdx > "Verified (".length) {
            val badge = trimmed.substring("Verified (".length, closeIdx).trim().ifBlank { null }
            val body = trimmed.substring(closeIdx + 2).trim()
            return ParsedLogEntry(speaker = "Verified", modelBadge = badge, body = body)
        }
    }
    if (trimmed.startsWith("Photo check (")) {
        val closeIdx = trimmed.indexOf("):")
        if (closeIdx > "Photo check (".length) {
            val badge = trimmed.substring("Photo check (".length, closeIdx).trim().ifBlank { null }
            val body = trimmed.substring(closeIdx + 2).trim()
            return ParsedLogEntry(speaker = "Photo check", modelBadge = badge, body = body)
        }
    }
    return ParsedLogEntry(speaker = null, modelBadge = null, body = raw)
}

@Composable
private fun LiveLevelBar(
    audioLevelFlow: StateFlow<Float>?,
    fallbackLevel: Float,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val level = if (audioLevelFlow != null) {
        val collected by audioLevelFlow.collectAsState()
        collected
    } else {
        fallbackLevel
    }
    LevelBar(
        level = level,
        active = active,
        modifier = modifier,
    )
}
