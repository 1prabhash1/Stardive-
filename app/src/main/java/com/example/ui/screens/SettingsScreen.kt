package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.actionmodels.OpenRouterSpeechModel
import com.example.core.actionmodels.VoiceChoice
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.LiveAuthMode
import com.example.data.ActionCatalog
import com.example.speech.VoiceOutputStore
import com.example.ui.EngineMode
import com.example.ui.SessionUiState
import com.example.ui.components.ExternalAssistantFallbackCard
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.SettingsRectangleHeight
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AppThemeId
import com.example.ui.theme.AppThemeStore
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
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
    onOpenApiSetup: () -> Unit = {},
    onSelectVoice: (VoiceChoice) -> Unit,
    onSetSkipCountdowns: (Boolean) -> Unit,
    onOpenRecentTaps: () -> Unit,
    onOpenLearning: () -> Unit = {},
    onOpenVoiceOutput: () -> Unit = {},
    onSelectAppAssistant: (String) -> Unit = {},
    onOpenModelSpecification: () -> Unit = {},
    onOpenOfflineMode: (OfflineModeTab) -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onOpenSystemAccess: () -> Unit = {},
    onSetDirectSystemControl: (Boolean) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showingWarning by remember { mutableStateOf(false) }
    val voiceOutputSettings by VoiceOutputStore.state.collectAsState()
    val offlineSettings by com.example.core.offline.OfflineModeStore.state.collectAsState()
    val offlineLogEntries by com.example.core.offline.OfflineActionLogStore.entries.collectAsState()
    val scope = rememberCoroutineScope()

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
                        val downloadedSpecs = remember(context, offlineSettings) {
                            val ids = com.example.core.offline.OfflineModelCatalog.downloadedModelIds(context)
                            ids.mapNotNull { id ->
                                com.example.core.offline.OfflineModelCatalog.findSpec(
                                    id,
                                    offlineSettings.hfMetadataOverrides,
                                )
                            }
                        }
                        val activeId = offlineSettings.selectedModelId ?: downloadedSpecs.firstOrNull()?.id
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
                            downloadedModels = downloadedSpecs,
                            selectedModelId = activeId,
                            voskInstalledCount = voskCount,
                            piperInstalledCount = piperCount,
                            myVoiceReady = myVoiceReady,
                            skipCountdowns = offlineSettings.skipActionCountdowns,
                            permissionsCompleted = permSummary.completed,
                            permissionsTotal = permSummary.total,
                            actionLogCount = offlineLogEntries.size,
                            onSelectOfflineModel = { modelId ->
                                com.example.core.offline.OfflineModeStore.selectModel(context, modelId)
                            },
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
                                    val isBackendMode = state.liveAuthMode == LiveAuthMode.BACKEND_RELAY &&
                                        state.liveBackendUrl.isNotBlank()
                                    val geminiReady = state.geminiKeySaved || isBackendMode || state.firebaseLiveAvailable
                                    val shortDesc = when (mode) {
                                        EngineMode.GEMINI_LIVE -> if (geminiReady) {
                                            "${state.geminiModelCategory.label} · $selectedGeminiBare"
                                        } else {
                                            "Add Gemini key in API Key Setup"
                                        }
                                        EngineMode.OPEN_ROUTER -> if (state.openRouterSaved) {
                                            catalog.model(state.actionChoice.id).name
                                        } else {
                                            "Add OpenRouter key in API Key Setup"
                                        }
                                        EngineMode.CUSTOM_PROVIDER -> if (state.customProviderConfig.isConfigured) {
                                            state.customProviderConfig.modelId
                                        } else {
                                            "Configure server in API Key Setup"
                                        }
                                        EngineMode.OFFLINE -> "Works completely offline"
                                    }

                                    NeonGlassCard(
                                        cornerRadius = 18.dp,
                                        accent = if (selected) NeonBlue else accent,
                                        secondaryAccent = if (selected) HorizonCyan else AuroraIndigo,
                                        highlighted = selected,
                                        onClick = {
                                            if (selected) onOpenModelSpecification() else onSelectEngineMode(mode)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(SettingsRectangleHeight)
                                            .testTag("engine_mode_${mode.wire}"),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(SettingsRectangleHeight)
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .clip(RoundedCornerShape(11.dp))
                                                        .background((if (selected) StarGold else accent).copy(alpha = 0.16f))
                                                        .border(1.dp, (if (selected) StarGold else accent).copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Memory,
                                                        contentDescription = null,
                                                        tint = if (selected) StarGold else accent,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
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
                                                // Selected shows only tick on the left + subtle chevron for Model Specification
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                        contentDescription = "Open Model Specification",
                                                        tint = HorizonCyan,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                } else {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(DeepSpace.copy(alpha = 0.85f))
                                                            .border(
                                                                1.dp,
                                                                HorizonCyan.copy(alpha = 0.6f),
                                                                RoundedCornerShape(999.dp),
                                                            )
                                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    ) {
                                                        Text(
                                                            text = "Select",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = HorizonCyan,
                                                        )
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

                // Centralized API Key Setup (all Engine & Voice keys live here)
                item(key = "api_key_setup_section", contentType = "api_key_setup") {
                    val isBackendMode = state.liveAuthMode == LiveAuthMode.BACKEND_RELAY &&
                        state.liveBackendUrl.isNotBlank()
                    val geminiReady = state.geminiKeySaved || isBackendMode || state.firebaseLiveAvailable
                    val configuredCount = remember(
                        geminiReady,
                        state.openRouterSaved,
                        state.customProviderConfig.isConfigured,
                        state.sonioxSaved,
                        state.elevenLabsSaved,
                        state.googleCloudTtsSaved,
                        state.murfAiSaved,
                    ) {
                        listOf(
                            geminiReady,
                            state.openRouterSaved,
                            state.customProviderConfig.isConfigured,
                            state.sonioxSaved,
                            state.elevenLabsSaved,
                            state.googleCloudTtsSaved,
                            state.murfAiSaved,
                        ).count { it }
                    }
                    SectionBlock(
                        title = stringResource(R.string.section_api_key_setup),
                        accent = NeonBlue,
                        footer = stringResource(R.string.api_key_setup_footer),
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
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = NeonBlue,
                            secondaryAccent = AuroraIndigo,
                            onClick = onOpenApiSetup,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SettingsRectangleHeight)
                                .testTag("settings_api_setup_row"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(SettingsRectangleHeight)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(
                                            Brush.linearGradient(
                                                listOf(NeonBlue.copy(alpha = 0.28f), HorizonCyan.copy(alpha = 0.14f)),
                                            ),
                                        )
                                        .border(1.dp, NeonBlue.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.section_api_key_setup),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = StarlightWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.api_key_setup_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                NeonGlowBadge(
                                    text = if (configuredCount > 0) "$configuredCount/7 Ready" else "Setup",
                                    accent = if (configuredCount > 0) SignalEmerald else HorizonCyan,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "Open API Key Setup",
                                    tint = StarlightMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                // Voice Input & Output (placed directly below API Key Setup)
                item(key = "voice_input_output_section", contentType = "voice_input_output") {
                    var showVoiceInputMenu by remember { mutableStateOf(false) }
                    val voiceInputSubtitle = remember(state.voiceChoice) {
                        when (state.voiceChoice) {
                            VoiceChoice.Automatic -> "Uses Soniox when configured, else Android Speech"
                            VoiceChoice.TinyAsr -> "TinyASR neural Silero VAD + on-device recognition"
                            VoiceChoice.AndroidSpeech -> "On-device Android recognition"
                            VoiceChoice.Soniox -> "Live streaming transcription"
                            is VoiceChoice.OpenRouter -> if (state.voiceChoice.model.isLive) {
                                "OpenRouter Realtime (Alpha)"
                            } else {
                                "OpenRouter after pause"
                            }
                        }
                    }
                    val voiceOutputStatus = remember(voiceOutputSettings) {
                        val cloud = voiceOutputSettings.cloudTtsProvider
                        if (cloud != "None") {
                            cloud
                        } else {
                            "Gemini Live · ${voiceOutputSettings.geminiLiveVoice}"
                        }
                    }
                    SectionBlock(
                        title = stringResource(R.string.section_voice_input_output),
                        accent = AuroraIndigo,
                        footer = stringResource(R.string.voice_input_output_footer),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = AuroraIndigo,
                            secondaryAccent = HorizonCyan,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Box {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(SettingsRectangleHeight)
                                            .clickable { showVoiceInputMenu = true }
                                            .padding(horizontal = 16.dp, vertical = 10.dp)
                                            .testTag("settings_voice_input_row"),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(AuroraIndigo.copy(alpha = 0.18f)),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.GraphicEq,
                                                contentDescription = null,
                                                tint = AuroraIndigo,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.label_voice_input),
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = StarlightWhite,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = voiceInputSubtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = state.voiceChoice.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = AuroraIndigo,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = "Choose voice input",
                                            tint = StarlightMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = showVoiceInputMenu,
                                        onDismissRequest = { showVoiceInputMenu = false },
                                        containerColor = SurfaceElevated,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.border(1.dp, BorderSubtle, RoundedCornerShape(16.dp)),
                                    ) {
                                        val primaries = buildList {
                                            add(VoiceChoice.Automatic)
                                            add(VoiceChoice.TinyAsr)
                                            if (state.sonioxSaved || state.voiceChoice == VoiceChoice.Soniox) {
                                                add(VoiceChoice.Soniox)
                                            }
                                            add(VoiceChoice.AndroidSpeech)
                                        }
                                        primaries.forEach { choice ->
                                            SettingsVoiceMenuItem(
                                                label = choice.title,
                                                selected = choice == state.voiceChoice,
                                                onClick = {
                                                    onSelectVoice(choice)
                                                    showVoiceInputMenu = false
                                                },
                                            )
                                        }
                                        if (state.openRouterSaved || state.voiceChoice is VoiceChoice.OpenRouter) {
                                            HorizontalDivider(
                                                color = HorizonCyan.copy(alpha = 0.18f),
                                                modifier = Modifier.padding(vertical = 4.dp),
                                            )
                                            Text(
                                                text = "OPENROUTER · LIVE (ALPHA)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = StarlightMuted,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                            )
                                            OpenRouterSpeechModel.entries.filter { it.isLive }.forEach { model ->
                                                val choice = VoiceChoice.OpenRouter(model)
                                                SettingsVoiceMenuItem(
                                                    label = choice.title,
                                                    selected = choice == state.voiceChoice,
                                                    onClick = {
                                                        onSelectVoice(choice)
                                                        showVoiceInputMenu = false
                                                    },
                                                )
                                            }
                                            HorizontalDivider(
                                                color = HorizonCyan.copy(alpha = 0.18f),
                                                modifier = Modifier.padding(vertical = 4.dp),
                                            )
                                            Text(
                                                text = "OPENROUTER · AFTER A PAUSE",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = StarlightMuted,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                            )
                                            OpenRouterSpeechModel.entries.filter { !it.isLive }.forEach { model ->
                                                val choice = VoiceChoice.OpenRouter(model)
                                                SettingsVoiceMenuItem(
                                                    label = choice.title,
                                                    selected = choice == state.voiceChoice,
                                                    onClick = {
                                                        onSelectVoice(choice)
                                                        showVoiceInputMenu = false
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))

                                SystemRow(
                                    icon = Icons.Rounded.RecordVoiceOver,
                                    title = stringResource(R.string.label_voice_output),
                                    status = voiceOutputStatus,
                                    ready = true,
                                    onClick = onOpenVoiceOutput,
                                    testTag = "settings_voice_output_row",
                                )
                            }
                        }
                    }
                }

                // Permissions & Control (opens dedicated X/8 checklist page)
                item(key = "permissions_section", contentType = "permissions") {
                    val permSummary = remember(state) { summarizePermissions(state) }
                    val permAccent = if (permSummary.allComplete) SignalEmerald else SignalAmber
                    SectionBlock(
                        title = stringResource(R.string.section_system),
                        accent = HorizonCyan,
                        footer = "Tap Permissions & Control to complete all 8 system & safety items.",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = if (permSummary.allComplete) HorizonCyan else NeonBlue,
                            highlighted = false,
                            onClick = onOpenPermissions,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SettingsRectangleHeight)
                                .testTag("settings_permissions_card"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(SettingsRectangleHeight)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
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
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (permSummary.allComplete) {
                                            "All permissions complete"
                                        } else {
                                            "${permSummary.total - permSummary.completed} incomplete item(s)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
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
                        Spacer(Modifier.height(10.dp))
                        val directSysOn = state.directSystemControlEnabled
                        val directAccent = if (directSysOn) SignalEmerald else SignalAmber
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = directAccent,
                            highlighted = directSysOn,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = SettingsRectangleHeight)
                                    .clickable { onSetDirectSystemControl(!directSysOn) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("direct_system_control_row"),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(directAccent.copy(alpha = 0.16f))
                                        .border(1.dp, directAccent.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = "Direct System Control",
                                        tint = directAccent,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "System Control",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = StarlightWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (directSysOn) {
                                            "ON: Direct system APIs + verification"
                                        } else {
                                            "OFF: Manual UI navigation via Quick Settings"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                StardiveSliderSwitch(
                                    checked = directSysOn,
                                    onCheckedChange = onSetDirectSystemControl,
                                    checkedAccent = SignalEmerald,
                                    modifier = Modifier.testTag("direct_system_control_switch"),
                                )
                            }
                        }
                    }
                }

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
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(SettingsRectangleHeight)
                                    .clickable {
                                        if (!state.skipActionCountdowns) {
                                            showingWarning = true
                                        } else {
                                            onSetSkipCountdowns(false)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                val safetyTint = if (state.skipActionCountdowns) SignalAmber else HorizonCyan
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(safetyTint.copy(alpha = 0.16f))
                                        .border(1.dp, safetyTint.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shield,
                                        contentDescription = "Safety",
                                        tint = safetyTint,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.label_skip_countdowns),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = StarlightWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                        Spacer(Modifier.height(10.dp))
                        val hasOfflineModel = remember(context, offlineSettings) {
                            com.example.core.offline.OfflineModelCatalog.downloadedModelIds(context).isNotEmpty()
                        }
                        val hybridOn = offlineSettings.hybridProtectedFallback
                        val hybridAccent = if (hybridOn && hasOfflineModel) HorizonCyan else NeonBlue
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = hybridAccent,
                            highlighted = hybridOn && hasOfflineModel,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(SettingsRectangleHeight)
                                    .clickable {
                                        com.example.core.offline.OfflineModeStore.setHybridProtectedFallback(context, !hybridOn)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("hybrid_protected_fallback_row"),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(hybridAccent.copy(alpha = 0.16f))
                                        .border(1.dp, hybridAccent.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Protected screen offline mode",
                                        tint = hybridAccent,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.label_hybrid_protected_fallback),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = StarlightWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (hasOfflineModel) {
                                            "Secure offline fallback ready"
                                        } else {
                                            stringResource(R.string.hybrid_protected_fallback_needs_model)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                StardiveSliderSwitch(
                                    checked = hybridOn,
                                    onCheckedChange = { enabled ->
                                        com.example.core.offline.OfflineModeStore.setHybridProtectedFallback(context, enabled)
                                    },
                                    checkedAccent = HorizonCyan,
                                    modifier = Modifier.testTag("hybrid_protected_fallback_switch"),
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
                                        .height(SettingsRectangleHeight)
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
                                        .height(SettingsRectangleHeight)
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
                item(key = "app_theme_section", contentType = "app_theme") {
                    val activeTheme = AppThemeStore.currentThemeId
                    SectionBlock(
                        title = stringResource(R.string.section_app_theme),
                        accent = HorizonCyan,
                        footer = stringResource(R.string.app_theme_footer),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = HorizonCyan,
                            secondaryAccent = NeonBlue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_app_theme_card"),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp),
                                ) {
                                    com.example.ui.components.ThemedAppLogo(
                                        themeId = activeTheme,
                                        cornerRadius = 11.dp,
                                        contentDescription = "${activeTheme.displayName} Stardive logo",
                                        modifier = Modifier.size(38.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${activeTheme.displayName} Theme",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = StarlightWhite,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = stringResource(R.string.app_theme_logo_preview_label),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 14.dp),
                                ) {
                                AppThemeId.entries.forEach { theme ->
                                    val isSelected = theme == activeTheme
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (isSelected) theme.swatchPrimary.copy(alpha = 0.22f)
                                                else DeepSpace.copy(alpha = 0.55f),
                                            )
                                            .border(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) theme.swatchSecondary else BorderSubtle.copy(alpha = 0.6f),
                                                shape = RoundedCornerShape(14.dp),
                                            )
                                            .clickable { AppThemeStore.selectTheme(context, theme) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                            .testTag("theme_option_${theme.wire}"),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(theme.swatchPrimary, theme.swatchSecondary),
                                                    ),
                                                )
                                                .border(
                                                    1.dp,
                                                    StarlightWhite.copy(alpha = if (isSelected) 0.85f else 0.25f),
                                                    CircleShape,
                                                ),
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = "${theme.displayName} theme selected",
                                                    tint = Obsidian,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = theme.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) StarlightWhite else StarlightMuted,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            }
                        }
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
private fun SettingsVoiceMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) HorizonCyan else StarlightWhite,
            )
        },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = HorizonCyan,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else null,
        onClick = onClick,
    )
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
            .height(SettingsRectangleHeight)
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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


