package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.actionmodels.VoiceChoice
import com.example.core.appcontrol.AppLogoVariant
import com.example.core.appcontrol.StardiveAppController
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.LiveAuthMode
import com.example.core.protocol.AssistantFeature
import com.example.data.ActionCatalog
import com.example.core.wakeword.WakeTriggerMode
import com.example.data.KeyProvider
import com.example.speech.VoiceOutputStore
import com.example.ui.EngineMode
import com.example.ui.SessionUiState
import com.example.ui.components.ExternalAssistantFallbackCard
import com.example.ui.components.modelSpecificationSection
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    state: SessionUiState,
    catalog: ActionCatalog,
    onDone: () -> Unit,
    onSelectEngineMode: (EngineMode) -> Unit,
    onOpenKeyEditor: (KeyProvider) -> Unit,
    onSelectVoice: (VoiceChoice) -> Unit,
    onSetSkipCountdowns: (Boolean) -> Unit,
    onOpenRecentTaps: () -> Unit,
    onOpenLearning: () -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit = {},
    onSetClipboardEnabled: (Boolean) -> Unit = {},
    onOpenOverlaySettings: () -> Unit,
    onToggleMediaProjectionFallback: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenCustomProvider: () -> Unit = {},
    onOpenWakeWord: () -> Unit = {},
    onToggleWakeWord: (Boolean) -> Unit = {},
    onOpenPersonalization: () -> Unit = {},
    onTogglePersonalization: (Boolean) -> Unit = {},
    onOpenVoiceOutput: () -> Unit = {},
    onSelectAppAssistant: (String) -> Unit = {},
    onSetSpecificationEnabled: (Boolean) -> Unit = {},
    onSetAssistantFeatureNotNeeded: (AssistantFeature, Boolean) -> Unit = { _, _ -> },
    onSetAssistantFeatureModelOverride: (AssistantFeature, String?) -> Unit = { _, _ -> },
    onOpenOfflineMode: (OfflineModeTab) -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onOpenLiveCallTranslate: () -> Unit = {},
    onOpenHintTour: () -> Unit = {},
    onOpenVisualReader: () -> Unit = {},
    onSwitchAppLogo: (AppLogoVariant) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showingWarning by remember { mutableStateOf(false) }
    var specSearchQuery by remember { mutableStateOf("") }
    val voiceOutputSettings by VoiceOutputStore.state.collectAsState()
    val offlineSettings by com.example.core.offline.OfflineModeStore.state.collectAsState()
    val offlineLogEntries by com.example.core.offline.OfflineActionLogStore.entries.collectAsState()
    val scope = rememberCoroutineScope()

    val (activeEngineName, activeEngineIsLive) = remember(
        state.engineMode,
        state.geminiModelCategory,
        state.geminiLiveModel,
        state.geminiStaticModel,
        state.actionChoice,
        state.customProviderConfig,
    ) {
        when (state.engineMode) {
            EngineMode.GEMINI_LIVE -> {
                val isLive = state.geminiModelCategory == GeminiModelCategory.LIVE
                val raw = if (isLive) state.geminiLiveModel else state.geminiStaticModel
                GeminiModelCatalog.displayNameFor(raw, state.geminiModelCategory) to isLive
            }
            EngineMode.OPEN_ROUTER -> catalog.model(state.actionChoice.id).name to false
            EngineMode.CUSTOM_PROVIDER -> state.customProviderConfig.modelId.ifBlank { "Custom AI" } to false
            EngineMode.OFFLINE -> {
                val id = offlineSettings.selectedModelId
                    ?: com.example.core.offline.OfflineModelCatalog.downloadedModelIds(context).firstOrNull()
                (com.example.core.offline.OfflineModelCatalog.findSpec(id)?.shortName ?: "Offline Model") to false
            }
        }
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.action_settings),
                subtitle = "Engine, keys, permissions & safety",
                actions = {
                    TextButton(
                        onClick = onDone,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_done_button"),
                    ) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            tint = HorizonCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.action_done),
                            color = HorizonCyan,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(key = "online_offline_toggle", contentType = "mode_toggle") {
                    OnlineOfflineModeToggle(
                        isOffline = state.engineMode == EngineMode.OFFLINE,
                        onSelectOnline = {
                            if (state.engineMode == EngineMode.OFFLINE) {
                                val lastOnline = EngineMode.fromWire(offlineSettings.lastOnlineEngineWire)
                                    .takeIf { it != EngineMode.OFFLINE } ?: EngineMode.GEMINI_LIVE
                                onSelectEngineMode(lastOnline)
                            }
                        },
                        onSelectOffline = {
                            onSelectEngineMode(EngineMode.OFFLINE)
                        },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }

                if (state.engineMode == EngineMode.OFFLINE) {
                    item(key = "offline_dashboard", contentType = "offline_dashboard") {
                        val downloadedGguf = remember(context, offlineSettings) {
                            com.example.core.offline.OfflineModelCatalog.downloadedModelIds(context)
                        }
                        val activeId = offlineSettings.selectedModelId ?: downloadedGguf.firstOrNull()
                        val activeSpec = com.example.core.offline.OfflineModelCatalog.findSpec(activeId)
                        val activeLabel = if (activeSpec != null) {
                            "${activeSpec.shortName} (Downloaded)"
                        } else {
                            "No model downloaded yet"
                        }
                        val voskCount = remember(context, offlineSettings) {
                            com.example.core.offline.VoskCatalog.installedModelIds(context).size
                        }
                        val piperCount = remember(context, voiceOutputSettings) {
                            com.example.speech.SherpaVoiceCatalog.installedVoiceIds(context).size
                        }
                        val myVoiceReady = remember(context, voiceOutputSettings) {
                            com.example.speech.MyVoiceCatalog.isReadyToSpeak(context)
                        }
                        val permSummary = remember(state) { summarizePermissions(state) }
                        OfflineSettingsDashboard(
                            activeModelLabel = activeLabel,
                            activeModelReady = activeSpec != null,
                            voskInstalledCount = voskCount,
                            piperInstalledCount = piperCount,
                            myVoiceReady = myVoiceReady,
                            skipCountdowns = offlineSettings.skipActionCountdowns,
                            permissionsCompleted = permSummary.completed,
                            permissionsTotal = permSummary.total,
                            actionLogCount = offlineLogEntries.size,
                            onToggleSkipCountdowns = { skip ->
                                com.example.core.offline.OfflineModeStore.setSkipActionCountdowns(context, skip)
                            },
                            onOpenModels = { onOpenOfflineMode(OfflineModeTab.MODELS) },
                            onOpenSpeech = { onOpenOfflineMode(OfflineModeTab.SPEECH) },
                            onOpenPermissions = onOpenPermissions,
                            onOpenControlLog = { onOpenOfflineMode(OfflineModeTab.CONTROL) },
                        )
                    }
                } else {
                // Full-width dotless Engine Slider matching width of all other cards
                item(key = "engine_slider", contentType = "engine_slider") {
                    val engineModes = remember { EngineMode.entries.filter { it != EngineMode.OFFLINE } }
                    val initialEnginePage = engineModes.indexOf(state.engineMode).coerceAtLeast(0)
                    val enginePagerState = rememberPagerState(
                        initialPage = initialEnginePage,
                        pageCount = { engineModes.size },
                    )
                    LaunchedEffect(state.engineMode) {
                        val target = engineModes.indexOf(state.engineMode).coerceAtLeast(0)
                        if (enginePagerState.currentPage != target) {
                            enginePagerState.animateScrollToPage(target)
                        }
                    }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_live_engine),
                            accent = HorizonCyan,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 0.dp).padding(bottom = 8.dp),
                        )
                        Box(modifier = Modifier.fillMaxWidth()) {
                            // Full-width horizontal engine carousel with 20.dp contentPadding matching all cards
                            HorizontalPager(
                                state = enginePagerState,
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                pageSpacing = 12.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) { page ->
                                val mode = engineModes[page]
                                val selected = state.engineMode == mode
                                val accent = when (mode) {
                                        EngineMode.GEMINI_LIVE -> HorizonCyan
                                        EngineMode.OPEN_ROUTER -> NeonBlue
                                        EngineMode.CUSTOM_PROVIDER -> AuroraIndigo
                                        EngineMode.OFFLINE -> SignalEmerald
                                    }
                                    val selectedGeminiRaw = if (state.geminiModelCategory == GeminiModelCategory.LIVE) {
                                        state.geminiLiveModel
                                    } else {
                                        state.geminiStaticModel
                                    }
                                    val selectedGeminiBare = GeminiModelCatalog.bareId(selectedGeminiRaw)
                                    val selectedGeminiName = GeminiModelCatalog.displayNameFor(
                                        rawId = selectedGeminiRaw,
                                        category = state.geminiModelCategory,
                                    )
                                    val engineTitle = when (mode) {
                                        EngineMode.GEMINI_LIVE -> selectedGeminiName
                                        else -> mode.title
                                    }
                                    val shortDesc = when (mode) {
                                        EngineMode.GEMINI_LIVE -> "${state.geminiModelCategory.label} · $selectedGeminiBare"
                                        EngineMode.OPEN_ROUTER -> "Works with OpenRouter & Speech-to-Text"
                                        EngineMode.CUSTOM_PROVIDER -> if (state.customProviderConfig.isConfigured) {
                                            state.customProviderConfig.modelId
                                        } else {
                                            "Self-hosted OpenAI-compatible AI"
                                        }
                                        EngineMode.OFFLINE -> "Works completely offline"
                                    }
                                    val pillText = when {
                                        selected && mode == EngineMode.CUSTOM_PROVIDER && !state.customProviderConfig.isConfigured -> "Setup"
                                        selected -> "Active"
                                        else -> "Select"
                                    }

                                    NeonGlassCard(
                                        cornerRadius = 18.dp,
                                        accent = if (selected) NeonBlue else accent,
                                        secondaryAccent = if (selected) HorizonCyan else AuroraIndigo,
                                        highlighted = selected,
                                        onClick = {
                                            onSelectEngineMode(mode)
                                            if (mode == EngineMode.CUSTOM_PROVIDER && !state.customProviderConfig.isConfigured) {
                                                onOpenCustomProvider()
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 78.dp)
                                            .testTag("engine_mode_${mode.wire}"),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 78.dp)
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .align(Alignment.Center),
                                            ) {
                                                // Small green checkmark indicator when selected (top-left style)
                                                if (selected) {
                                                    NeonSelectedCheckmark(
                                                        contentDescription = "Active engine",
                                                        modifier = Modifier.size(22.dp),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.Bolt,
                                                    contentDescription = null,
                                                    tint = if (selected) StarGold else accent,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        text = engineTitle,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = StarlightWhite,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = shortDesc,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = StarlightMuted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                // Compact dark-blue pill action chip
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(DeepSpace.copy(alpha = 0.85f))
                                                        .border(
                                                            1.dp,
                                                            if (selected) SignalEmerald.copy(alpha = 0.7f) else HorizonCyan.copy(alpha = 0.6f),
                                                            RoundedCornerShape(999.dp),
                                                        )
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                ) {
                                                    Text(
                                                        text = pillText,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (selected) SignalEmerald else HorizonCyan,
                                                    )
                                                    if (!selected) {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                            contentDescription = null,
                                                            tint = HorizonCyan,
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                            // Slim left previous-engine arrow inside the 20.dp gutter
                            val canGoPrev = enginePagerState.currentPage > 0
                            if (canGoPrev) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .padding(start = 1.dp)
                                        .size(width = 18.dp, height = 56.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(DeepSpace.copy(alpha = 0.72f))
                                        .border(1.dp, NeonBlue.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                                        .clickable {
                                            scope.launch {
                                                enginePagerState.animateScrollToPage(enginePagerState.currentPage - 1)
                                            }
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                        contentDescription = "Previous engine",
                                        tint = StarlightWhite.copy(alpha = 0.9f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            // Slim right next-engine arrow inside the 20.dp gutter
                            val canGoNext = enginePagerState.currentPage < engineModes.lastIndex
                            if (canGoNext) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .padding(end = 1.dp)
                                        .size(width = 18.dp, height = 56.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(DeepSpace.copy(alpha = 0.72f))
                                        .border(1.dp, NeonBlue.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                                        .clickable {
                                            scope.launch {
                                                enginePagerState.animateScrollToPage(enginePagerState.currentPage + 1)
                                            }
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Next engine",
                                        tint = StarlightWhite.copy(alpha = 0.9f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // API Keys (Engine keys card + small gap + Voice key card)
                item(key = "api_keys_section", contentType = "api_keys") {
                    SectionBlock(
                        title = stringResource(R.string.section_api_keys),
                        accent = NeonBlue,
                        footer = stringResource(R.string.keys_stored_notice),
                        footerIcon = {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = StarlightMuted,
                                modifier = Modifier.size(13.dp),
                            )
                        },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            // Engine API keys
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = "ENGINE",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.2.sp,
                                    color = HorizonCyan.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                                NeonGlassCard(
                                    cornerRadius = 22.dp,
                                    accent = NeonBlue,
                                    secondaryAccent = AuroraIndigo,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        val isBackendMode = state.liveAuthMode == LiveAuthMode.BACKEND_RELAY &&
                                            state.liveBackendUrl.isNotBlank()
                                        val geminiSavedOrReady = state.geminiKeySaved ||
                                            isBackendMode ||
                                            state.firebaseLiveAvailable
                                        val geminiStatus = when {
                                            state.geminiKeySaved -> "Saved"
                                            isBackendMode -> "Backend"
                                            state.firebaseLiveAvailable -> "No Key"
                                            else -> "Add"
                                        }
                                        val selectedGeminiName = GeminiModelCatalog.displayNameFor(
                                            rawId = if (state.geminiModelCategory == GeminiModelCategory.LIVE) {
                                                state.geminiLiveModel
                                            } else {
                                                state.geminiStaticModel
                                            },
                                            category = state.geminiModelCategory,
                                        )
                                        val geminiSubtitle = when {
                                            state.geminiKeySaved -> "${state.geminiModelCategory.label} · $selectedGeminiName"
                                            isBackendMode -> "Using custom token backend"
                                            state.firebaseLiveAvailable -> "No API Key ready · Tap to add key"
                                            else -> "Key for $selectedGeminiName"
                                        }
                                        ProviderRow(
                                            provider = KeyProvider.GEMINI,
                                            saved = geminiSavedOrReady,
                                            statusText = geminiStatus,
                                            subtitleOverride = geminiSubtitle,
                                            onClick = { onOpenKeyEditor(KeyProvider.GEMINI) },
                                        )
                                        NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                        ProviderRow(
                                            provider = KeyProvider.OPEN_ROUTER,
                                            saved = state.openRouterSaved,
                                            onClick = { onOpenKeyEditor(KeyProvider.OPEN_ROUTER) },
                                        )
                                        NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                        // Custom / Self-Hosted AI Provider
                                        val customConfigured = state.customProviderConfig.isConfigured
                                        val customTitle = if (customConfigured) {
                                            state.customProviderConfig.providerName.ifBlank { stringResource(R.string.custom_provider_title) }
                                        } else {
                                            stringResource(R.string.custom_provider_title)
                                        }
                                        val customSubtitle = if (customConfigured) {
                                            val badge = if (state.customProviderConfig.unrestrictedMode) " · Unrestricted" else ""
                                            "${state.customProviderConfig.modelId}$badge"
                                        } else {
                                            stringResource(R.string.custom_provider_subtitle)
                                        }
                                        CustomProviderEngineRow(
                                            title = customTitle,
                                            subtitle = customSubtitle,
                                            configured = customConfigured,
                                            onClick = onOpenCustomProvider,
                                        )
                                    }
                                }
                            }

                            // Voice API key
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = "VOICE",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.2.sp,
                                    color = AuroraIndigo.copy(alpha = 0.9f),
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                                NeonGlassCard(
                                    cornerRadius = 22.dp,
                                    accent = AuroraIndigo,
                                    secondaryAccent = NeonBlue,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        ProviderRow(
                                            provider = KeyProvider.SONIOX,
                                            saved = state.sonioxSaved,
                                            onClick = { onOpenKeyEditor(KeyProvider.SONIOX) },
                                        )
                                        NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                        ProviderRow(
                                            provider = KeyProvider.ELEVENLABS,
                                            saved = state.elevenLabsSaved,
                                            onClick = { onOpenKeyEditor(KeyProvider.ELEVENLABS) },
                                        )
                                        NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                        ProviderRow(
                                            provider = KeyProvider.GOOGLE_CLOUD_TTS,
                                            saved = state.googleCloudTtsSaved,
                                            onClick = { onOpenKeyEditor(KeyProvider.GOOGLE_CLOUD_TTS) },
                                        )
                                        NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                        ProviderRow(
                                            provider = KeyProvider.MURF_AI,
                                            saved = state.murfAiSaved,
                                            onClick = { onOpenKeyEditor(KeyProvider.MURF_AI) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Permissions & Control (opens dedicated X/8 checklist page) + Online Voice Output
                item(key = "permissions_section", contentType = "permissions") {
                    val permSummary = remember(state) { summarizePermissions(state) }
                    val permAccent = if (permSummary.allComplete) SignalEmerald else SignalAmber
                    SectionBlock(
                        title = stringResource(R.string.section_system),
                        accent = permAccent,
                        footer = "Tap Permissions & Control to complete all 8 system & safety items.",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            NeonGlassCard(
                                cornerRadius = 20.dp,
                                accent = permAccent,
                                highlighted = !permSummary.allComplete,
                                onClick = onOpenPermissions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_permissions_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 68.dp)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(permAccent.copy(alpha = 0.18f)),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AccessibilityNew,
                                            contentDescription = null,
                                            tint = permAccent,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Permissions & Control",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = StarlightWhite,
                                        )
                                        Text(
                                            text = if (permSummary.allComplete) {
                                                "All permissions complete"
                                            } else {
                                                "${permSummary.total - permSummary.completed} incomplete item(s)"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                        )
                                    }
                                    NeonGlowBadge(
                                        text = permSummary.fractionLabel,
                                        accent = permAccent,
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Open Permissions & Control",
                                        tint = StarlightMuted,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            NeonGlassCard(
                                cornerRadius = 20.dp,
                                accent = HorizonCyan,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SystemRow(
                                    icon = Icons.Rounded.RecordVoiceOver,
                                    title = stringResource(R.string.label_voice_output),
                                    status = "Gemini Live · ${voiceOutputSettings.geminiLiveVoice}",
                                    ready = true,
                                    onClick = onOpenVoiceOutput,
                                    testTag = "settings_voice_output_row",
                                )
                            }
                        }
                    }
                }

                // Model Specification (lazy-recycled per capability; active engine only as Live + static models)
                modelSpecificationSection(
                    settings = state.externalAssistantSettings,
                    fetchedModels = state.fetchedCapabilityModels,
                    activeEngineName = activeEngineName,
                    activeEngineIsLive = activeEngineIsLive,
                    searchQuery = specSearchQuery,
                    onSearchQueryChange = { specSearchQuery = it },
                    onSetSpecificationEnabled = onSetSpecificationEnabled,
                    onSetFeatureNotNeeded = onSetAssistantFeatureNotNeeded,
                    onSetFeatureModelOverride = onSetAssistantFeatureModelOverride,
                )

                // External AI Fallback (separate from Model Specification)
                item(key = "external_fallback_section", contentType = "fallback") {
                    SectionBlock(
                        title = stringResource(R.string.section_external_assistants),
                        accent = NeonBlue,
                        footer = stringResource(R.string.external_assistants_footer),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        ExternalAssistantFallbackCard(
                            settings = state.externalAssistantSettings,
                            installedAppAgents = state.installedAiAssistants,
                            onSelectAppAssistant = onSelectAppAssistant,
                        )
                    }
                }

                // Safety
                item(key = "safety_section", contentType = "safety") {
                    SectionBlock(
                        title = stringResource(R.string.section_safety),
                        accent = SignalAmber,
                        footer = if (state.skipActionCountdowns) {
                            stringResource(R.string.countdown_off_hint)
                        } else {
                            stringResource(R.string.countdown_on_hint)
                        },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = if (state.skipActionCountdowns) SignalAmber else HorizonCyan,
                            highlighted = state.skipActionCountdowns,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 60.dp)
                                    .clickable {
                                        if (!state.skipActionCountdowns) {
                                            showingWarning = true
                                        } else {
                                            onSetSkipCountdowns(false)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.label_skip_countdowns),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = StarlightWhite,
                                    modifier = Modifier.weight(1f),
                                )
                                StardiveSliderSwitch(
                                    checked = state.skipActionCountdowns,
                                    onCheckedChange = { skip ->
                                        if (skip) showingWarning = true else onSetSkipCountdowns(false)
                                    },
                                    checkedAccent = SignalAmber,
                                    modifier = Modifier.testTag("skip_countdowns_switch"),
                                )
                            }
                        }
                    }
                }

                // Diagnostics
                item(key = "diagnostics_section", contentType = "diagnostics") {
                    SectionBlock(
                        title = stringResource(R.string.section_diagnostics),
                        accent = HorizonCyan,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = HorizonCyan,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 62.dp)
                                        .clickable { onOpenLearning() }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .testTag("settings_learning_row"),
                                ) {
                                    Icon(
                                        Icons.Rounded.Psychology,
                                        contentDescription = null,
                                        tint = AuroraIndigo,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.label_learning_memory),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = StarlightWhite,
                                        )
                                        Text(
                                            text = "Neural step weights & saved correction rules",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    val steps = state.neuralLearning.stepsTrained
                                    val rules = state.learnedLessonsCount
                                    val badgeText = when {
                                        steps > 0 && rules > 0 -> "$steps steps · $rules rules"
                                        steps > 0 -> "$steps steps"
                                        rules > 0 -> "$rules rules"
                                        else -> "Ready"
                                    }
                                    NeonGlowBadge(
                                        text = badgeText,
                                        accent = AuroraIndigo,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = StarlightMuted,
                                    )
                                }
                                NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 58.dp)
                                        .clickable { onOpenRecentTaps() }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .testTag("recent_taps_row"),
                                ) {
                                    Icon(
                                        Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = NeonBlue,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = stringResource(R.string.label_recent_taps),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = StarlightWhite,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (state.recentTaps.isNotEmpty()) {
                                        NeonGlowBadge(
                                            text = "${state.recentTaps.size}",
                                            accent = NeonBlue,
                                            modifier = Modifier.padding(end = 6.dp),
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = StarlightMuted,
                                    )
                                }
                            }
                        }
                    }
                }
                }
                item(key = "guides_tools_section", contentType = "guides_tools") {
                    SectionBlock(
                        title = "TOOLS & WALKTHROUGH",
                        accent = HorizonCyan,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = HorizonCyan,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                SystemRow(
                                    icon = Icons.Rounded.Call,
                                    title = "Live Call Translate",
                                    status = "Speakerphone",
                                    ready = true,
                                    onClick = onOpenLiveCallTranslate,
                                    testTag = "settings_live_call_translate_row",
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
                                SystemRow(
                                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                                    title = "Visual Request & PDF Reader",
                                    status = "Books",
                                    ready = true,
                                    onClick = onOpenVisualReader,
                                    testTag = "settings_visual_reader_row",
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
                                SystemRow(
                                    icon = Icons.Rounded.Explore,
                                    title = "Hint Tour",
                                    status = if (state.accessibilityConnected) "Guide" else "Setup",
                                    ready = state.accessibilityConnected,
                                    onClick = onOpenHintTour,
                                    testTag = "settings_hint_tour_row",
                                )
                            }
                        }
                    }
                }
                item(key = "floating_stop_style_section", contentType = "floating_stop_style") {
                    SectionBlock(
                        title = "FLOATING STOP BUTTON",
                        accent = HorizonCyan,
                        footer = "Choose the classic stop pill or a draggable 3D character orb (Aero 3D, Nova 3D, Lumi 3D).",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        FloatingStopStyleCard()
                    }
                }
                item(key = "optional_permissions_settings_section", contentType = "optional_permissions") {
                    SectionBlock(
                        title = "OPTIONAL PERMISSIONS",
                        accent = AuroraIndigo,
                        footer = "Enable only what you need. Media sharing uses Android's zero-permission folder picker (no broad storage access).",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        OptionalPermissionsCard()
                    }
                }
                item(key = "ota_updates_section", contentType = "ota_updates") {
                    SectionBlock(
                        title = "SMALL PACKAGE UPDATES",
                        accent = SignalEmerald,
                        footer = "Data-only updates verified via SHA-256 (no APK reinstall needed). Say \"check whether you have any update\" to Stardive anytime.",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        OtaUpdatesCard()
                    }
                }
                item(key = "app_logo_section", contentType = "app_logo") {
                    val activeLogo by StardiveAppController.currentLogo.collectAsState()
                    SectionBlock(
                        title = "APP ICON & APPEARANCE",
                        accent = AuroraIndigo,
                        footer = "Switch Stardive's home screen launcher icon anytime (or ask Stardive by voice).",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = AuroraIndigo,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                AppLogoVariant.entries.forEachIndexed { index, variant ->
                                    if (index > 0) {
                                        NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
                                    }
                                    val selected = activeLogo == variant
                                    val swatchColor = when (variant) {
                                        AppLogoVariant.DEFAULT -> HorizonCyan
                                        AppLogoVariant.SOLAR -> StarGold
                                        AppLogoVariant.EMERALD -> SignalEmerald
                                        AppLogoVariant.CRIMSON -> SignalCrimson
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 58.dp)
                                            .clickable { onSwitchAppLogo(variant) }
                                            .padding(horizontal = 16.dp, vertical = 10.dp)
                                            .testTag("settings_logo_${variant.wire}"),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(swatchColor.copy(alpha = 0.22f))
                                                .border(1.dp, swatchColor.copy(alpha = 0.65f), RoundedCornerShape(10.dp)),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Palette,
                                                contentDescription = null,
                                                tint = swatchColor,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = variant.label,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                color = StarlightWhite,
                                            )
                                            Text(
                                                text = variant.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (selected) {
                                            NeonSelectedCheckmark(contentDescription = "${variant.label} active")
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        CustomGalleryIconCard()
                    }
                }
                item(key = "bottom_spacer") { Spacer(Modifier.height(10.dp)) }
            }
        }
    }

    if (showingWarning) {
        AlertDialog(
            onDismissRequest = { showingWarning = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.skip_warning_title), color = StarlightWhite) },
            text = { Text(stringResource(R.string.skip_warning_body), color = StarlightMuted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showingWarning = false
                        onSetSkipCountdowns(true)
                    },
                ) {
                    Text(
                        stringResource(R.string.skip_warning_confirm),
                        color = SignalCrimson,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showingWarning = false }) {
                    Text(stringResource(R.string.action_cancel), color = StarlightWhite)
                }
            },
        )
    }
}

@Composable
private fun SectionBlock(
    title: String,
    accent: Color = HorizonCyan,
    footer: String? = null,
    footerIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        NeonSectionHeader(
            title = title,
            accent = accent,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        content()
        if (footer != null) {
            Spacer(Modifier.height(7.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                footerIcon?.invoke()
                Text(
                    text = footer,
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                )
            }
        }
    }
}

@Composable
private fun ProviderRow(
    provider: KeyProvider,
    saved: Boolean,
    statusText: String? = null,
    subtitleOverride: String? = null,
    onClick: () -> Unit,
) {
    val badgeColor = when (provider) {
        KeyProvider.GEMINI -> SignalEmerald
        KeyProvider.OPEN_ROUTER -> HorizonCyan
        KeyProvider.SONIOX -> AuroraIndigo
        KeyProvider.ELEVENLABS -> NeonBlue
        KeyProvider.GOOGLE_CLOUD_TTS -> HorizonCyan
        KeyProvider.MURF_AI -> StarGold
    }
    val icon = when (provider) {
        KeyProvider.GEMINI -> Icons.Rounded.AutoAwesome
        KeyProvider.OPEN_ROUTER -> Icons.AutoMirrored.Rounded.AltRoute
        KeyProvider.SONIOX -> Icons.Rounded.GraphicEq
        KeyProvider.ELEVENLABS,
        KeyProvider.GOOGLE_CLOUD_TTS,
        KeyProvider.MURF_AI -> Icons.Rounded.RecordVoiceOver
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("provider_row_${provider.name.lowercase()}"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    Brush.linearGradient(
                        listOf(badgeColor.copy(alpha = 0.28f), badgeColor.copy(alpha = 0.12f)),
                    ),
                )
                .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(provider.displayName, style = MaterialTheme.typography.titleMedium, color = StarlightWhite)
            Text(
                text = subtitleOverride ?: provider.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (saved) {
            NeonGlowBadge(text = statusText ?: "Saved", accent = SignalEmerald)
        } else {
            Text(statusText ?: "Add", style = MaterialTheme.typography.labelLarge, color = HorizonCyan)
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = StarlightMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun CustomProviderEngineRow(
    title: String,
    subtitle: String,
    configured: Boolean,
    onClick: () -> Unit,
) {
    val badgeColor = if (configured) SignalEmerald else AuroraIndigo
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("settings_custom_provider_row"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    Brush.linearGradient(
                        listOf(badgeColor.copy(alpha = 0.28f), badgeColor.copy(alpha = 0.12f)),
                    ),
                )
                .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
        ) {
            Icon(
                imageVector = Icons.Rounded.Public,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = StarlightWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (configured) {
            NeonGlowBadge(text = "Saved", accent = SignalEmerald)
        } else {
            Text("Setup", style = MaterialTheme.typography.labelLarge, color = HorizonCyan)
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = StarlightMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SystemRow(
    icon: ImageVector,
    title: String,
    status: String,
    ready: Boolean,
    onClick: () -> Unit,
    testTag: String,
    highlighted: Boolean = false,
) {
    val rowBg = if (highlighted) HorizonCyan.copy(alpha = 0.12f) else Color.Transparent
    val iconTint = if (ready) SignalEmerald else if (highlighted) HorizonCyan else SignalAmber
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .heightIn(min = 58.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconTint.copy(alpha = 0.16f)),
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            color = StarlightWhite,
            modifier = Modifier.weight(1f),
        )
        if (highlighted) {
            NeonSelectedCheckmark(contentDescription = "Active")
            Spacer(Modifier.width(6.dp))
        } else if (status.isNotBlank()) {
            Text(
                status,
                style = MaterialTheme.typography.labelLarge,
                color = if (ready) SignalEmerald else HorizonCyan,
            )
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = StarlightMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun FallbackCaptureRow(
    captureReady: Boolean,
    onToggleCapture: () -> Unit,
) {
    val iconTint = if (captureReady) SignalEmerald else SignalAmber
    val subtitle = if (captureReady) {
        "Screen share active · Toggle off anytime"
    } else {
        "Screen share off · Turn on for fallback capture"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClick = onToggleCapture)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("settings_mediaprojection_row"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconTint.copy(alpha = 0.16f)),
        ) {
            Icon(
                imageVector = Icons.Rounded.Screenshot,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Fallback Screen Capture",
                style = MaterialTheme.typography.bodyLarge,
                color = StarlightWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (captureReady) SignalEmerald else StarlightMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        StardiveSliderSwitch(
            checked = captureReady,
            onCheckedChange = { wantOn ->
                if (wantOn != captureReady) onToggleCapture()
            },
            checkedAccent = SignalEmerald,
            modifier = Modifier.testTag("settings_mediaprojection_switch"),
        )
    }
}

@Composable
private fun PermissionToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    rowTestTag: String,
    switchTestTag: String,
) {
    val iconTint = if (enabled) SignalEmerald else StarlightMuted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable { onToggle(!enabled) }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(rowTestTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconTint.copy(alpha = 0.16f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = StarlightWhite,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        StardiveSliderSwitch(
            checked = enabled,
            onCheckedChange = onToggle,
            checkedAccent = SignalEmerald,
            modifier = Modifier.testTag(switchTestTag),
        )
    }
}

@Composable
private fun CustomWakeWordSettingsRow(
    enabled: Boolean,
    status: String,
    ready: Boolean,
    onRowClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val iconTint = if (ready) SignalEmerald else StarlightMuted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClick = onRowClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("settings_wake_word_row"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconTint.copy(alpha = 0.16f)),
        ) {
            Icon(
                imageVector = Icons.Rounded.RecordVoiceOver,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.label_custom_wake_word),
                style = MaterialTheme.typography.bodyLarge,
                color = StarlightWhite,
            )
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = if (ready) SignalEmerald else StarlightMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        StardiveSliderSwitch(
            checked = enabled,
            onCheckedChange = onToggle,
            checkedAccent = SignalEmerald,
            modifier = Modifier.testTag("settings_wake_word_switch"),
        )
    }
}

@Composable
private fun PersonalizationSettingsRow(
    enabled: Boolean,
    count: Int,
    onRowClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val iconTint = if (enabled) SignalEmerald else StarlightMuted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClick = onRowClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("settings_personalization_row"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconTint.copy(alpha = 0.16f)),
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.label_personalization),
                style = MaterialTheme.typography.bodyLarge,
                color = StarlightWhite,
            )
            Text(
                text = when {
                    enabled && count > 0 -> "On · $count details (asks before use)"
                    enabled -> "On · Tap to add details"
                    count > 0 -> "Off · $count saved locally"
                    else -> "Off · Save name & preferences"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) SignalEmerald else StarlightMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        StardiveSliderSwitch(
            checked = enabled,
            onCheckedChange = onToggle,
            checkedAccent = SignalEmerald,
            modifier = Modifier.testTag("settings_personalization_switch"),
        )
    }
}


