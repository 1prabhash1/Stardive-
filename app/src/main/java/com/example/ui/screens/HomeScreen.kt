package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.actionmodels.OpenRouterSpeechModel
import com.example.core.actionmodels.VoiceChoice
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.LiveAuthMode
import com.example.core.offline.VoskCatalog
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.InteractionMode
import com.example.core.tasks.MessageDraftEntity
import com.example.data.ActionCatalog
import com.example.speech.MyVoiceCatalog
import com.example.speech.SherpaVoiceCatalog
import com.example.speech.VoiceOutputStore
import com.example.ui.EngineMode
import com.example.ui.SessionUiState
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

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
    onOpenOpenRouterKey: () -> Unit,
    onOpenGeminiKey: () -> Unit,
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
    onOpenCustomProvider: () -> Unit = {},
    onOpenOfflineVoiceInput: () -> Unit = {},
    onOpenOfflineVoiceOutput: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onOpenVoiceOutput: () -> Unit = {},
) {
    val context = LocalContext.current
    val offlineSettings by com.example.core.offline.OfflineModeStore.state.collectAsState()
    val voiceOutputSettings by VoiceOutputStore.state.collectAsState()
    val installedVoskIds = remember(context, offlineSettings, state.engineMode) {
        VoskCatalog.installedModelIds(context)
    }
    var typedCommand by remember { mutableStateOf("") }
    var showVoiceMenu by remember { mutableStateOf(false) }
    var selectedAgentId by remember { mutableStateOf(HomeAgentStore.loadSelectedId(context)) }
    var selectedAgentColor by remember { mutableStateOf(HomeAgentStore.loadSelectedColor(context)) }

    val activeSession = state.isRunning || state.isStarting
    val isOffline = state.engineMode == EngineMode.OFFLINE
    val activeVoskSpec = remember(offlineSettings.activeVoskModelId, installedVoskIds) {
        val chosen = offlineSettings.activeVoskModelId?.takeIf { installedVoskIds.contains(it) }
            ?: installedVoskIds.firstOrNull()
        VoskCatalog.findSpec(chosen)
    }

    // Compute live readiness status for the 3-permission tile
    val (keyReady, keyClick) = remember(
        state.engineMode,
        state.liveAuthMode,
        state.firebaseLiveAvailable,
        state.geminiKeySaved,
        state.liveBackendUrl,
        state.customProviderConfig.isConfigured,
        state.openRouterSaved,
    ) {
        when (state.engineMode) {
            EngineMode.GEMINI_LIVE -> {
                val effective = LiveAuthMode.resolveEffective(
                    selected = state.liveAuthMode,
                    firebaseConfigured = state.firebaseLiveAvailable,
                    userKeySaved = state.geminiKeySaved,
                )
                val ready = when (effective) {
                    LiveAuthMode.FIREBASE_NO_KEY -> state.firebaseLiveAvailable
                    LiveAuthMode.USER_API_KEY -> state.geminiKeySaved
                    LiveAuthMode.BACKEND_RELAY -> state.liveBackendUrl.isNotBlank()
                }
                val click = when {
                    effective == LiveAuthMode.USER_API_KEY && !state.geminiKeySaved -> onOpenGeminiKey
                    effective == LiveAuthMode.FIREBASE_NO_KEY && !state.firebaseLiveAvailable -> onOpenGeminiKey
                    else -> onOpenSettings
                }
                ready to click
            }
            EngineMode.CUSTOM_PROVIDER -> state.customProviderConfig.isConfigured to onOpenCustomProvider
            EngineMode.OPEN_ROUTER -> state.openRouterSaved to onOpenOpenRouterKey
            EngineMode.OFFLINE -> true to onOpenSettings
        }
    }

    val engineDisplay = remember(
        state.engineMode,
        state.geminiModelCategory,
        state.geminiLiveModel,
        state.geminiStaticModel,
        state.actionChoice,
        state.customProviderConfig.providerName,
    ) {
        when (state.engineMode) {
            EngineMode.GEMINI_LIVE -> {
                val raw = if (state.geminiModelCategory == GeminiModelCategory.LIVE) {
                    state.geminiLiveModel
                } else {
                    state.geminiStaticModel
                }
                GeminiModelCatalog.displayNameFor(rawId = raw, category = state.geminiModelCategory)
            }
            EngineMode.OPEN_ROUTER -> catalog.model(state.actionChoice.id).name
            EngineMode.CUSTOM_PROVIDER -> state.customProviderConfig.providerName.ifBlank { "Custom AI" }
            EngineMode.OFFLINE -> "Offline Mode"
        }
    }

    val voiceDisplay = if (isOffline) {
        activeVoskSpec?.displayName ?: "Install Vosk"
    } else {
        state.voiceChoice.title
    }
    val voiceOutputDisplay = remember(isOffline, voiceOutputSettings, context) {
        if (isOffline) {
            when {
                MyVoiceCatalog.isReadyToSpeak(context) -> "My Voice"
                SherpaVoiceCatalog.installedVoiceIds(context).isNotEmpty() -> "Piper"
                else -> "System TTS"
            }
        } else {
            voiceOutputSettings.geminiLiveVoice.ifBlank { "Default" }
        }
    }

    val hasConversation = state.utterances.isNotEmpty() || state.heard.isNotEmpty() || state.assistantCaption.isNotEmpty()
    val isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to SolarPalette.DeepCosmos,
                    0.35f to SolarPalette.VoidBlack,
                    1.0f to Color.Black,
                ),
            ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding(),
        ) {
            // Top bar: Orbital Mascot Avatar + "Stardive" wordmark | glowing ember Settings gear
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    StardiveMascotAvatar(
                        selectedAgentId = selectedAgentId,
                        selectedColor = selectedAgentColor,
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 23.sp,
                        letterSpacing = (-0.4).sp,
                        color = SolarPalette.TextWhite,
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SolarPalette.CardSurfaceElevated)
                        .border(1.dp, SolarPalette.CardBorder, RoundedCornerShape(14.dp))
                        .clickable(enabled = state.canConfigure, onClick = onOpenSettings)
                        .testTag("settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.action_settings),
                        tint = if (state.canConfigure) SolarPalette.SolarOrange else SolarPalette.TextDim,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            // Scrollable cosmic hero + live feed
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Hero Orbital Robot Mascot & Planet Horizon + Hello! greeting
                item(key = "solar_hero") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (!hasConversation) {
                            SolarAgentCarouselHero(
                                selectedAgentId = selectedAgentId,
                                onSelectAgent = { newId ->
                                    selectedAgentId = newId
                                    HomeAgentStore.saveSelectedId(context, newId)
                                },
                                selectedColor = selectedAgentColor,
                                onSelectColor = { newColor ->
                                    selectedAgentColor = newColor
                                    HomeAgentStore.saveSelectedColor(context, newColor)
                                },
                                agentPhase = state.status.phase,
                                statusLabel = state.status.label,
                                activeSession = activeSession,
                                isRunning = state.isRunning,
                                assistantCaption = state.assistantCaption,
                                audioLevel = state.level,
                            )
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.offset(y = (-8).dp),
                            ) {
                                Text(
                                    text = if (activeSession) state.status.label else "Hello!",
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 36.sp,
                                    letterSpacing = (-0.8).sp,
                                    color = SolarPalette.TextWhite,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = when {
                                        activeSession && state.status.countdown != null ->
                                            "Running action in ${state.status.countdown}s…"
                                        activeSession && state.status.detail.isNotBlank() ->
                                            state.status.detail
                                        activeSession ->
                                            "Listening to your voice command…"
                                        state.waitingTaskCount > 0 ->
                                            "${state.waitingTaskCount} scheduled task waiting for approval."
                                        else ->
                                            "I’m Stardive, your AI assistant.\nHow can I help you today?"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = when {
                                        state.status.phase == AgentPhase.CONFIRMING || state.waitingTaskCount > 0 -> SolarPalette.WarningAmber
                                        state.status.phase == AgentPhase.ERROR -> SolarPalette.CrimsonStop
                                        else -> SolarPalette.TextWarmMuted
                                    },
                                    textAlign = TextAlign.Center,
                                    lineHeight = 22.sp,
                                )
                                Spacer(Modifier.height(10.dp))
                                // Subtle active engine pill
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(SolarPalette.CardSurface)
                                        .border(1.dp, SolarPalette.CardBorder, CircleShape)
                                        .clickable(enabled = state.canConfigure) {
                                            if (state.engineMode == EngineMode.CUSTOM_PROVIDER) onOpenCustomProvider()
                                            else onOpenSettings()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                        .testTag("action_model_row"),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (keyReady) SolarPalette.SolarOrange else SolarPalette.WarningAmber),
                                    )
                                    Text(
                                        text = engineDisplay,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SolarPalette.TextWarmMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                // Compact horizontal Voice In / Voice Out row directly below selected model
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(SolarPalette.CardSurface.copy(alpha = 0.85f))
                                                .border(1.dp, SolarPalette.CardBorder, CircleShape)
                                                .clickable(enabled = state.canConfigure) { showVoiceMenu = true }
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                                .testTag("home_voice_in_chip"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Mic,
                                                contentDescription = "Voice input",
                                                tint = SolarPalette.SolarOrange,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = "In: $voiceDisplay",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SolarPalette.TextWarmMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showVoiceMenu,
                                            onDismissRequest = { showVoiceMenu = false },
                                            containerColor = SolarPalette.CardSurfaceElevated,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.border(1.dp, SolarPalette.CardBorder, RoundedCornerShape(16.dp)),
                                        ) {
                                            if (isOffline) {
                                                Text(
                                                    text = "OFFLINE VOICE (VOSK)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = SolarPalette.AmberGlow,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                                )
                                                val installedSpecs = VoskCatalog.SUPPORTED_MODELS.filter { installedVoskIds.contains(it.id) }
                                                if (installedSpecs.isEmpty()) {
                                                    DropdownMenuItem(
                                                        text = { Text("No offline model installed", color = SolarPalette.TextWarmMuted) },
                                                        onClick = {
                                                            showVoiceMenu = false
                                                            onOpenOfflineVoiceInput()
                                                        },
                                                    )
                                                } else {
                                                    installedSpecs.forEach { spec ->
                                                        SolarVoiceMenuItem(
                                                            label = "${spec.displayName} (${spec.languageCode})",
                                                            selected = spec.id == activeVoskSpec?.id,
                                                            onClick = {
                                                                com.example.core.offline.OfflineModeStore.selectVoskModel(context, spec.id)
                                                                showVoiceMenu = false
                                                            },
                                                        )
                                                    }
                                                }
                                                HorizontalDivider(color = SolarPalette.CardBorder, modifier = Modifier.padding(vertical = 4.dp))
                                                DropdownMenuItem(
                                                    text = { Text("Manage offline voice input →", color = SolarPalette.SolarOrange, fontWeight = FontWeight.SemiBold) },
                                                    onClick = {
                                                        showVoiceMenu = false
                                                        onOpenOfflineVoiceInput()
                                                    },
                                                )
                                            } else {
                                                val primaries = buildList {
                                                    add(VoiceChoice.Automatic)
                                                    if (state.sonioxSaved || state.voiceChoice == VoiceChoice.Soniox) {
                                                        add(VoiceChoice.Soniox)
                                                    }
                                                    add(VoiceChoice.AndroidSpeech)
                                                }
                                                primaries.forEach { choice ->
                                                    SolarVoiceMenuItem(
                                                        label = choice.title,
                                                        selected = choice == state.voiceChoice,
                                                        onClick = {
                                                            onSelectVoice(choice)
                                                            showVoiceMenu = false
                                                        },
                                                    )
                                                }
                                                if (state.openRouterSaved || state.voiceChoice is VoiceChoice.OpenRouter) {
                                                    HorizontalDivider(color = SolarPalette.CardBorder, modifier = Modifier.padding(vertical = 4.dp))
                                                    OpenRouterSpeechModel.entries.forEach { model ->
                                                        val choice = VoiceChoice.OpenRouter(model)
                                                        SolarVoiceMenuItem(
                                                            label = choice.title,
                                                            selected = choice == state.voiceChoice,
                                                            onClick = {
                                                                onSelectVoice(choice)
                                                                showVoiceMenu = false
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(SolarPalette.CardSurface.copy(alpha = 0.85f))
                                            .border(1.dp, SolarPalette.CardBorder, CircleShape)
                                            .clickable(enabled = state.canConfigure) {
                                                if (isOffline) onOpenOfflineVoiceOutput() else onOpenVoiceOutput()
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                            .testTag("home_voice_out_chip"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.RecordVoiceOver,
                                            contentDescription = "Voice output",
                                            tint = SolarPalette.AmberGlow,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = "Out: $voiceOutputDisplay",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SolarPalette.TextWarmMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        } else {
                            // Compact banner when chatting so transcripts stay spacious
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                            ) {
                                LiveAgentSprite(
                                    agentId = selectedAgentId,
                                    color = selectedAgentColor,
                                    mood = resolveAgentMood(
                                        activeSession = activeSession,
                                        isRunning = state.isRunning,
                                        phase = state.status.phase,
                                        statusLabel = state.status.label,
                                        assistantCaption = state.assistantCaption,
                                        audioLevel = state.level,
                                    ),
                                    isActive = true,
                                    audioLevel = state.level,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (activeSession) SolarPalette.SolarOrange else SolarPalette.ReadyGreen,
                                        ),
                                )
                                Text(
                                    text = if (activeSession) {
                                        val cd = state.status.countdown
                                        if (cd != null) "${state.status.label} · ${cd}s" else state.status.label
                                    } else {
                                        engineDisplay
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = SolarPalette.TextWhite,
                                )
                            }
                        }
                    }
                }

                // Live risk confirmation or countdown card
                if (state.pendingConfirmation != null && !state.overlayPermissionGranted) {
                    item(key = "risk_confirmation") {
                        SolarGlassCard(
                            accent = SolarPalette.WarningAmber,
                            highlighted = true,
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
                                        tint = SolarPalette.WarningAmber,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Confirmation required",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = SolarPalette.WarningAmber,
                                        )
                                        Text(
                                            text = "${state.pendingConfirmation}\nSay \"OK\" or tap Allow.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SolarPalette.TextWhite,
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    TextButton(onClick = onOpenOverlaySettings) {
                                        Text("Enable Overlay", color = SolarPalette.AmberGlow, fontWeight = FontWeight.Medium)
                                    }
                                    TextButton(
                                        onClick = { onConfirmRiskDecision(false) },
                                        modifier = Modifier.testTag("risk_cancel_button"),
                                    ) {
                                        Text(stringResource(R.string.action_cancel), color = SolarPalette.TextWarmMuted)
                                    }
                                    Button(
                                        onClick = { onConfirmRiskDecision(true) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SolarPalette.SolarOrange,
                                            contentColor = Color.Black,
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.testTag("risk_allow_button"),
                                    ) {
                                        Text("Allow", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                } else if (state.status.phase == AgentPhase.CONFIRMING && state.status.countdown != null) {
                    item(key = "confirm_countdown") {
                        SolarGlassCard(
                            accent = SolarPalette.WarningAmber,
                            highlighted = true,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = SolarPalette.WarningAmber,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Running in ${state.status.countdown}s",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = SolarPalette.WarningAmber,
                                    )
                                    Text(
                                        text = state.status.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SolarPalette.TextWhite,
                                    )
                                }
                                TextButton(onClick = onCancelConfirm) {
                                    Text(stringResource(R.string.action_cancel), color = SolarPalette.AmberGlow, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (drafts.isNotEmpty()) {
                    item(key = "pending_drafts") {
                        SolarPendingDraftsCard(
                            drafts = drafts,
                            onSendReply = onSendDraftReply,
                            onOpenSms = onOpenSmsDraft,
                            onDiscard = onDiscardDraft,
                        )
                    }
                }

                val activeHelp = state.externalAiHelp
                if (activeHelp != null && (activeHelp.availableOptions.isNotEmpty() || activeHelp.nextAgentLabel.isNotBlank())) {
                    item(key = "external_ai_help") {
                        SolarExternalAiFeedbackCard(
                            help = activeHelp,
                            onHelpful = onExternalAiHelpful,
                            onTryNext = onTryNextExternalAi,
                            onSelectAgent = onSelectExternalAi,
                        )
                    }
                }

                // Live conversation feed
                if (hasConversation) {
                    itemsIndexed(state.utterances.reversed()) { idx, text ->
                        val isLatest = idx == 0 && state.isRunning
                        val parsed = remember(text) { parseSolarLogEntry(text) }
                        SolarGlassCard(
                            cornerRadius = 16.dp,
                            accent = if (isLatest) SolarPalette.SolarOrange else SolarPalette.CardBorder,
                            highlighted = isLatest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                                    "You" -> SolarPalette.AmberGlow
                                                    "Verified", "Stardive" -> SolarPalette.ReadyGreen
                                                    "Photo check" -> SolarPalette.WarningAmber
                                                    else -> SolarPalette.TextWarmMuted
                                                },
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        parsed.modelBadge?.let { badge ->
                                            Text(
                                                text = badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SolarPalette.AmberBright,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(SolarPalette.SolarOrange.copy(alpha = 0.16f))
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = parsed.body,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = SolarPalette.TextWhite,
                                )
                            }
                        }
                    }

                    if (state.isRunning && state.heard.isNotEmpty() && state.heard != state.utterances.lastOrNull()) {
                        item(key = "live_heard") {
                            Text(
                                text = state.heard,
                                style = MaterialTheme.typography.bodyLarge,
                                color = SolarPalette.AmberGlow,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }

                    if (state.isRunning && state.assistantCaption.isNotEmpty()) {
                        item(key = "live_caption") {
                            Text(
                                text = "Stardive: ${state.assistantCaption}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = SolarPalette.ReadyGreen,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            // Problem banner
            AnimatedVisibility(
                visible = state.problem.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                SolarGlassCard(
                    cornerRadius = 14.dp,
                    accent = SolarPalette.CrimsonStop,
                    highlighted = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .testTag("problem_banner"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    ) {
                        Text(
                            text = state.problem,
                            style = MaterialTheme.typography.bodySmall,
                            color = SolarPalette.CrimsonStop,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onClearProblem,
                            modifier = Modifier.testTag("dismiss_problem_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss error",
                                tint = SolarPalette.CrimsonStop,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Overlay notice when Hint mode needs overlay permission (hidden while typing)
            AnimatedVisibility(
                visible = !isKeyboardOpen && state.interactionMode == InteractionMode.HINT && !state.overlayPermissionGranted,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                SolarGlassCard(
                    cornerRadius = 14.dp,
                    accent = SolarPalette.WarningAmber,
                    highlighted = true,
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
                            tint = SolarPalette.WarningAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Allow overlay to see Hint rings over apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SolarPalette.TextWhite,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onOpenOverlaySettings,
                            modifier = Modifier.testTag("enable_overlay_for_hints_button"),
                        ) {
                            Text("Enable", color = SolarPalette.AmberGlow, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Bottom Dock: 2×2 Solar Bento Grid + Command Pill + Signature "Tap to Talk" Capsule
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 8.dp),
            ) {
                // Row 1: 3 Permissions (Key / Control / Mic) + Tasks (collapsed when keyboard opens)
                AnimatedVisibility(
                    visible = !isKeyboardOpen,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                    // 3 Permissions quick-readiness tile:
                    // When all 3/3 are ready, clicking opens the Permissions & Control page directly.
                    // Otherwise each mini icon runs its own setup action.
                    val readyCount = listOf(keyReady, state.accessibilityConnected, state.micPermissionGranted).count { it }
                    val allThreeReady = readyCount == 3
                    SolarGlassCard(
                        cornerRadius = 18.dp,
                        onClick = if (allThreeReady) onOpenPermissions else null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 74.dp)
                            .testTag("home_permissions_card"),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "$readyCount/3 Ready",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (allThreeReady) SolarPalette.ReadyGreen else SolarPalette.TextWarmMuted,
                                fontSize = 10.sp,
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                MiniPermissionButton(
                                    icon = Icons.Rounded.Key,
                                    label = "Key",
                                    ready = keyReady,
                                    onClick = if (allThreeReady) onOpenPermissions else keyClick,
                                    testTag = "status_key_chip",
                                )
                                MiniPermissionButton(
                                    icon = Icons.Rounded.Tune,
                                    label = "Control",
                                    ready = state.accessibilityConnected,
                                    onClick = if (allThreeReady) onOpenPermissions else onOpenAccessibilitySettings,
                                    testTag = "status_accessibility_chip",
                                )
                                MiniPermissionButton(
                                    icon = Icons.Rounded.Mic,
                                    label = "Mic",
                                    ready = state.micPermissionGranted,
                                    onClick = if (allThreeReady) onOpenPermissions else onRequestMicPermission,
                                    testTag = "status_mic_chip",
                                )
                            }
                        }
                    }

                    // Tasks tile
                    val taskSubtitle = when {
                        state.waitingTaskCount > 0 -> "${state.waitingTaskCount} waiting"
                        state.armedTaskCount > 0 -> "${state.armedTaskCount} armed"
                        else -> "Schedule & logs"
                    }
                    SolarBentoActionTile(
                        icon = Icons.Rounded.Schedule,
                        title = "Tasks",
                        subtitle = taskSubtitle,
                        accent = if (state.waitingTaskCount > 0) SolarPalette.WarningAmber else SolarPalette.SolarOrange,
                        highlighted = state.waitingTaskCount > 0,
                        badgeDot = when {
                            state.waitingTaskCount > 0 -> SolarPalette.WarningAmber
                            state.armedTaskCount > 0 -> SolarPalette.ReadyGreen
                            else -> null
                        },
                        onClick = onOpenTasks,
                        testTag = "tasks_button",
                        modifier = Modifier.weight(1f),
                    )
                    }
                }

                // Full-width animated Act / Hint mode slider (stays visible with textbox when keyboard opens)
                SolarActHintSlider(
                    mode = state.interactionMode,
                    onSelectMode = onSelectInteractionMode,
                    needsOverlayHint = state.interactionMode == InteractionMode.HINT && !state.overlayPermissionGranted,
                )

                // Compact obsidian text command pill
                val canSend = typedCommand.isNotBlank()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(SolarPalette.CardSurfaceElevated)
                        .border(1.dp, SolarPalette.CardBorder, CircleShape)
                        .padding(start = 18.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.weight(1f)) {
                        if (typedCommand.isEmpty()) {
                            Text(
                                text = "Or type a command…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SolarPalette.TextDim,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = typedCommand,
                            onValueChange = { typedCommand = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = InterFontFamily,
                                fontSize = 14.sp,
                                color = SolarPalette.TextWhite,
                            ),
                            cursorBrush = SolidColor(SolarPalette.AmberGlow),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (typedCommand.isNotBlank() && onSendTextCommand(typedCommand)) {
                                        typedCommand = ""
                                    }
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .testTag("text_command_input"),
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (canSend) SolarPalette.SolarOrange else SolarPalette.DeepEmber)
                            .clickable(enabled = canSend) {
                                if (onSendTextCommand(typedCommand)) {
                                    typedCommand = ""
                                }
                            }
                            .testTag("send_text_command_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Send command",
                            tint = if (canSend) Color.White else SolarPalette.TextWarmMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Signature glowing "Tap to Talk" capsule with sonic ripples (collapsed when keyboard opens)
                AnimatedVisibility(
                    visible = !isKeyboardOpen,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    val buttonLabel = when {
                        state.isStarting -> stringResource(R.string.action_cancel)
                        state.isStopping -> stringResource(R.string.action_stopping)
                        state.isRunning -> stringResource(R.string.action_stop)
                        else -> "Tap to Talk"
                    }
                    SolarTapToTalkButton(
                        label = buttonLabel,
                        activeSession = activeSession,
                        isStopping = state.isStopping,
                        audioLevel = state.level,
                        onClick = onTalkClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPermissionButton(
    icon: ImageVector,
    label: String,
    ready: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val tint = if (ready) SolarPalette.SolarOrange else SolarPalette.TextDim
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (ready) FontWeight.Medium else FontWeight.Normal,
            color = if (ready) SolarPalette.TextWarmMuted else SolarPalette.TextDim,
            maxLines = 1,
        )
    }
}

@Composable
private fun SolarActHintSlider(
    mode: InteractionMode,
    onSelectMode: (InteractionMode) -> Unit,
    needsOverlayHint: Boolean,
) {
    val isHint = mode == InteractionMode.HINT
    val thumbAccent by animateColorAsState(
        targetValue = if (isHint) SolarPalette.AmberGlow else SolarPalette.SolarOrange,
        animationSpec = tween(durationMillis = 240),
        label = "act_hint_thumb_accent",
    )
    val actTint by animateColorAsState(
        targetValue = if (!isHint) SolarPalette.TextWhite else SolarPalette.TextWarmMuted,
        animationSpec = tween(durationMillis = 200),
        label = "act_mode_content_tint",
    )
    val hintTint by animateColorAsState(
        targetValue = if (isHint) SolarPalette.TextWhite else SolarPalette.TextWarmMuted,
        animationSpec = tween(durationMillis = 200),
        label = "hint_mode_content_tint",
    )
    val containerShape = RoundedCornerShape(18.dp)
    val thumbShape = RoundedCornerShape(14.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(SolarPalette.CardSurface)
            .border(1.dp, SolarPalette.CardBorder, containerShape)
            .padding(4.dp)
            .testTag("interaction_mode_selector"),
    ) {
        val halfWidth = maxWidth / 2f
        val thumbOffset by animateDpAsState(
            targetValue = if (isHint) halfWidth else 0.dp,
            animationSpec = spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "act_hint_thumb_offset",
        )

        // Sliding glowing thumb
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(halfWidth)
                .height(48.dp)
                .clip(thumbShape)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            thumbAccent.copy(alpha = 0.28f),
                            thumbAccent.copy(alpha = 0.16f),
                        ),
                    ),
                )
                .border(1.dp, thumbAccent.copy(alpha = 0.75f), thumbShape),
        )

        // Interactive labels sitting over the sliding thumb
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(thumbShape)
                    .clickable { onSelectMode(InteractionMode.ACT) }
                    .testTag("interaction_mode_act"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.NearMe,
                    contentDescription = "Act Mode",
                    tint = actTint,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Act Mode",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (!isHint) FontWeight.SemiBold else FontWeight.Medium,
                    color = actTint,
                    maxLines = 1,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(thumbShape)
                    .clickable { onSelectMode(InteractionMode.HINT) }
                    .testTag("interaction_mode_hint"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RadioButtonChecked,
                    contentDescription = "Hint Mode",
                    tint = hintTint,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Hint Mode",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isHint) FontWeight.SemiBold else FontWeight.Medium,
                    color = hintTint,
                    maxLines = 1,
                )
                if (needsOverlayHint) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(SolarPalette.WarningAmber),
                    )
                }
            }
        }
    }
}

@Composable
private fun SolarVoiceMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) SolarPalette.SolarOrange else SolarPalette.TextWhite,
            )
        },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = SolarPalette.SolarOrange,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else null,
        onClick = onClick,
    )
}

@Composable
private fun SolarPendingDraftsCard(
    drafts: List<MessageDraftEntity>,
    onSendReply: (MessageDraftEntity) -> Unit,
    onOpenSms: (MessageDraftEntity) -> Unit,
    onDiscard: (MessageDraftEntity) -> Unit,
) {
    SolarGlassCard(
        accent = SolarPalette.SolarOrange,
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
                    tint = SolarPalette.SolarOrange,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Pending Drafts (${drafts.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = SolarPalette.TextWhite,
                )
            }
            drafts.take(3).forEach { draft ->
                val isSms = draft.channel == MessageDraftEntity.CHANNEL_SMS
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SolarPalette.VoidBlack.copy(alpha = 0.65f))
                        .border(1.dp, SolarPalette.CardBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("draft_item_${draft.id}"),
                ) {
                    Text(
                        text = if (isSms) "SMS · ${draft.recipient}" else "${draft.appName.ifBlank { "App" }} · ${draft.recipient}",
                        style = MaterialTheme.typography.labelMedium,
                        color = SolarPalette.AmberGlow,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (draft.safetyBlockReason != null) {
                        Text(
                            text = "Approval required: ${draft.safetyBlockReason}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SolarPalette.WarningAmber,
                        )
                    }
                    if (!isSms && draft.incomingSnippet.isNotBlank()) {
                        Text(
                            text = "From message: ${draft.incomingSnippet}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SolarPalette.TextWarmMuted,
                            maxLines = 2,
                        )
                    }
                    Text(
                        text = draft.draftText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SolarPalette.TextWhite,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TextButton(
                            onClick = { onDiscard(draft) },
                            modifier = Modifier.testTag("discard_draft_${draft.id}"),
                        ) {
                            Text("Discard", color = SolarPalette.TextWarmMuted)
                        }
                        Button(
                            onClick = { if (isSms) onOpenSms(draft) else onSendReply(draft) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SolarPalette.SolarOrange,
                                contentColor = Color.Black,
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
private fun SolarExternalAiFeedbackCard(
    help: ExternalAiBridge.HelpAttemptState,
    onHelpful: () -> Unit,
    onTryNext: () -> Unit,
    onSelectAgent: (String) -> Unit,
) {
    val isChooser = help.choosingOnly || help.lastAgent.isBlank()
    SolarGlassCard(
        accent = SolarPalette.SolarOrange,
        highlighted = true,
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
                    tint = SolarPalette.SolarOrange,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (isChooser) {
                        stringResource(R.string.ai_chooser_title)
                    } else {
                        stringResource(R.string.ai_feedback_title, help.lastAgent)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = SolarPalette.TextWhite,
                )
            }
            if (!help.sourceUrl.isNullOrBlank()) {
                Text(
                    text = "URL included: ${help.sourceUrl}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SolarPalette.AmberGlow,
                    maxLines = 2,
                )
            }
            Text(
                text = if (isChooser) {
                    stringResource(R.string.ai_chooser_prompt)
                } else {
                    stringResource(R.string.ai_feedback_prompt)
                },
                style = MaterialTheme.typography.bodySmall,
                color = SolarPalette.TextWarmMuted,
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
                        Surface(
                            onClick = { onSelectAgent(option.displayName) },
                            shape = RoundedCornerShape(12.dp),
                            color = SolarPalette.VoidBlack.copy(alpha = 0.7f),
                            border = BorderStroke(
                                1.dp,
                                if (option.isInstalled) SolarPalette.SolarOrange.copy(alpha = 0.65f) else SolarPalette.CardBorder,
                            ),
                            modifier = Modifier.testTag("external_ai_option_${option.displayName.lowercase()}"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text(option.displayName, style = MaterialTheme.typography.labelLarge, color = SolarPalette.TextWhite)
                                Text(
                                    text = if (option.isInstalled) "App" else "Web",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (option.isInstalled) SolarPalette.AmberGlow else SolarPalette.TextDim,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onHelpful,
                    border = BorderStroke(1.dp, SolarPalette.CardBorder),
                    shape = CircleShape,
                    modifier = Modifier.testTag("external_ai_good_button"),
                ) {
                    if (!isChooser) {
                        Icon(Icons.Rounded.ThumbUp, contentDescription = null, tint = SolarPalette.ReadyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (isChooser) stringResource(R.string.action_ai_dismiss) else stringResource(R.string.action_ai_good),
                        color = if (isChooser) SolarPalette.TextWarmMuted else SolarPalette.ReadyGreen,
                    )
                }
                if (!isChooser && help.nextAgentLabel.isNotBlank()) {
                    Button(
                        onClick = onTryNext,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SolarPalette.SolarOrange,
                            contentColor = Color.Black,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("external_ai_try_next_button"),
                    ) {
                        Text(stringResource(R.string.action_ai_try_next, help.nextAgentLabel), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private data class SolarParsedLogEntry(
    val speaker: String?,
    val modelBadge: String?,
    val body: String,
)

private fun parseSolarLogEntry(raw: String): SolarParsedLogEntry {
    val trimmed = raw.trim()
    if (trimmed.startsWith("You:")) {
        return SolarParsedLogEntry("You", null, trimmed.removePrefix("You:").trim())
    }
    if (trimmed.startsWith("Stardive [")) {
        val closeIdx = trimmed.indexOf("]:")
        if (closeIdx > "Stardive [".length) {
            return SolarParsedLogEntry(
                "Stardive",
                trimmed.substring("Stardive [".length, closeIdx).trim().ifBlank { null },
                trimmed.substring(closeIdx + 2).trim(),
            )
        }
    }
    if (trimmed.startsWith("Stardive:")) {
        return SolarParsedLogEntry("Stardive", null, trimmed.removePrefix("Stardive:").trim())
    }
    if (trimmed.startsWith("Verified (")) {
        val closeIdx = trimmed.indexOf("):")
        if (closeIdx > "Verified (".length) {
            return SolarParsedLogEntry(
                "Verified",
                trimmed.substring("Verified (".length, closeIdx).trim().ifBlank { null },
                trimmed.substring(closeIdx + 2).trim(),
            )
        }
    }
    if (trimmed.startsWith("Photo check (")) {
        val closeIdx = trimmed.indexOf("):")
        if (closeIdx > "Photo check (".length) {
            return SolarParsedLogEntry(
                "Photo check",
                trimmed.substring("Photo check (".length, closeIdx).trim().ifBlank { null },
                trimmed.substring(closeIdx + 2).trim(),
            )
        }
    }
    return SolarParsedLogEntry(null, null, raw)
}
