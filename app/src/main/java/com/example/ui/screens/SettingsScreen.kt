package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.actionmodels.ActionChoice
import com.example.core.actionmodels.VoiceChoice
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.LiveAuthMode
import com.example.core.offline.OfflineModelCatalog
import com.example.core.offline.OfflineModeStore
import com.example.core.protocol.AssistantFeature
import com.example.data.ActionCatalog
import com.example.speech.VoiceOutputStore
import com.example.ui.EngineMode
import com.example.ui.SessionUiState
import com.example.ui.components.StardiveSliderSwitch

/**
 * Clean, minimal Solar-themed Settings screen.
 * Both Online and Offline modes share identical 18.dp rectangle geometry and show ONLY the
 * currently selected item per section; full setup choices live on separate pages.
 */
@Composable
fun SettingsScreen(
    state: SessionUiState,
    catalog: ActionCatalog,
    onDone: () -> Unit,
    onSelectEngineMode: (EngineMode) -> Unit,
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
    onOpenModelSpecification: () -> Unit = {},
    onOpenEngineSetup: () -> Unit = {},
    onOpenVoicePackageSetup: () -> Unit = {},
    onSelectGeminiModelCategory: (GeminiModelCategory) -> Unit = {},
    onSelectGeminiLiveModel: (String) -> Unit = {},
    onSelectGeminiStaticModel: (String) -> Unit = {},
    onSelectActionChoice: (ActionChoice) -> Unit = {},
) {
    val context = LocalContext.current
    var showingWarning by remember { mutableStateOf(false) }
    val voiceOutputSettings by VoiceOutputStore.state.collectAsState()
    val offlineSettings by OfflineModeStore.state.collectAsState()
    val offlineLogEntries by com.example.core.offline.OfflineActionLogStore.entries.collectAsState()
    val openRouterModels by catalog.models.collectAsState()
    val openRouterFavorites by catalog.favorites.collectAsState()
    val specEnabled = state.externalAssistantSettings.specificationEnabled

    SolarCosmosBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            SolarSettingsTopBar(
                title = stringResource(R.string.action_settings),
                subtitle = "Clean controls · Tap any item to configure",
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
                            tint = SolarPalette.SolarOrange,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.action_done),
                            color = SolarPalette.SolarOrange,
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
                // Online / Offline mode toggle (18.dp rectangle matching every card)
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
                        val hardwareSpecs = remember(context) {
                            OfflineModelCatalog.readDeviceSpecs(context)
                        }
                        val downloadedGguf = remember(context, offlineSettings) {
                            OfflineModelCatalog.downloadedModelIds(context)
                        }
                        val compatibleModels = remember(
                            hardwareSpecs,
                            downloadedGguf,
                            offlineSettings.modelBenchmarksTokPerSec,
                            offlineSettings.hfMetadataOverrides,
                        ) {
                            val compatible = OfflineModelCatalog.compatibleBrainModels(
                                specs = hardwareSpecs,
                                installedIds = downloadedGguf,
                                benchmarksTokPerSec = offlineSettings.modelBenchmarksTokPerSec,
                                metadataOverrides = offlineSettings.hfMetadataOverrides,
                            )
                            val extras = downloadedGguf
                                .filter { id -> compatible.none { it.id == id } }
                                .mapNotNull { OfflineModelCatalog.findSpec(it, offlineSettings.hfMetadataOverrides) }
                            compatible + extras
                        }
                        val activeId = offlineSettings.selectedModelId?.takeIf { it in downloadedGguf }
                        val activeSpec = OfflineModelCatalog.findSpec(activeId, offlineSettings.hfMetadataOverrides)
                        val voskIds = remember(context, offlineSettings) {
                            com.example.core.offline.VoskCatalog.installedModelIds(context)
                        }
                        val activeVoskId = offlineSettings.activeVoskModelId?.takeIf { voskIds.contains(it) } ?: voskIds.firstOrNull()
                        val activeVoskSpec = com.example.core.offline.VoskCatalog.findSpec(activeVoskId)
                        val activeVoskLabel = if (activeVoskSpec != null) {
                            "${activeVoskSpec.displayName} (${voskIds.size} installed)"
                        } else {
                            "Download an offline speech input model"
                        }
                        val installedPiperIds = remember(context, voiceOutputSettings) {
                            com.example.speech.SherpaVoiceCatalog.installedVoiceIds(context)
                        }
                        val piperCount = installedPiperIds.size
                        val myVoiceReady = remember(context, voiceOutputSettings) {
                            com.example.speech.MyVoiceCatalog.isReadyToSpeak(context)
                        }
                        val activeOutputSpec = remember(voiceOutputSettings.activeVoiceId, installedPiperIds) {
                            val id = voiceOutputSettings.activeVoiceId
                            if (id != null && id != VoiceOutputStore.MY_VOICE_ID && installedPiperIds.contains(id)) {
                                com.example.speech.SherpaVoiceCatalog.findSpec(id)
                            } else null
                        }
                        val activeOutputLabel = when {
                            voiceOutputSettings.activeVoiceId == VoiceOutputStore.MY_VOICE_ID && myVoiceReady -> "Active: My Voice (Pocket TTS)"
                            activeOutputSpec != null -> "Active: ${activeOutputSpec.displayName}"
                            piperCount > 0 -> "Android Default ($piperCount Piper installed)"
                            else -> "Android Default TTS · Tap to install Piper"
                        }
                        val permSummary = remember(state) { summarizePermissions(state) }
                        OfflineSettingsDashboard(
                            activeModelReady = activeSpec != null,
                            availableModels = compatibleModels,
                            downloadedModelIds = downloadedGguf,
                            activeModelId = activeId,
                            onSelectOfflineModel = { modelId ->
                                OfflineModeStore.selectModel(context, modelId)
                            },
                            activeVoskLabel = activeVoskLabel,
                            activeOutputLabel = activeOutputLabel,
                            useOfflineForProtectedScreens = offlineSettings.useOfflineForProtectedScreens,
                            skipCountdowns = offlineSettings.skipActionCountdowns,
                            permissionsCompleted = permSummary.completed,
                            permissionsTotal = permSummary.total,
                            actionLogCount = offlineLogEntries.size,
                            onToggleProtectedScreenHybrid = { enabled ->
                                OfflineModeStore.setUseOfflineForProtectedScreens(context, enabled)
                            },
                            onToggleSkipCountdowns = { skip ->
                                OfflineModeStore.setSkipActionCountdowns(context, skip)
                            },
                            onOpenModels = { onOpenOfflineMode(OfflineModeTab.MODELS) },
                            onOpenVoiceInput = { onOpenOfflineMode(OfflineModeTab.VOICE_INPUT) },
                            onOpenVoiceOutput = { onOpenOfflineMode(OfflineModeTab.VOICE_OUTPUT) },
                            onOpenPermissions = onOpenPermissions,
                            onOpenControlLog = { onOpenOfflineMode(OfflineModeTab.CONTROL) },
                        )
                    }
                } else {
                    val selectedGeminiRaw = if (state.geminiModelCategory == GeminiModelCategory.LIVE) {
                        state.geminiLiveModel
                    } else {
                        state.geminiStaticModel
                    }
                    val selectedGeminiName = GeminiModelCatalog.displayNameFor(
                        rawId = selectedGeminiRaw,
                        category = state.geminiModelCategory,
                    )
                    val openRouterModelName = catalog.model(state.actionChoice.id).name
                    val setupReady = when (state.engineMode) {
                        EngineMode.GEMINI_LIVE -> state.geminiKeySaved ||
                            state.firebaseLiveAvailable ||
                            (state.liveAuthMode == LiveAuthMode.BACKEND_RELAY && state.liveBackendUrl.isNotBlank())
                        EngineMode.OPEN_ROUTER -> state.openRouterSaved
                        EngineMode.CUSTOM_PROVIDER -> state.customProviderConfig.isConfigured
                        EngineMode.OFFLINE -> false
                    }
                    val setupStatus = when (state.engineMode) {
                        EngineMode.GEMINI_LIVE -> when {
                            state.geminiKeySaved -> "Saved"
                            state.liveAuthMode == LiveAuthMode.BACKEND_RELAY && state.liveBackendUrl.isNotBlank() -> "Backend"
                            state.firebaseLiveAvailable -> "Ready"
                            else -> "Setup"
                        }
                        EngineMode.OPEN_ROUTER -> if (state.openRouterSaved) "Saved" else "Setup"
                        EngineMode.CUSTOM_PROVIDER -> if (state.customProviderConfig.isConfigured) "Saved" else "Setup"
                        EngineMode.OFFLINE -> "Setup"
                    }

                    // 1. ACTIVE ENGINE (full-width sliding 3-engine carousel + model options slider + Model Specification)
                    item(key = "online_active_engine") {
                        SolarSettingsSectionBlock(
                            title = stringResource(R.string.section_active_engine),
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                ActiveEngineCarousel(
                                    activeEngineMode = state.engineMode,
                                    geminiCategory = state.geminiModelCategory,
                                    geminiModelName = selectedGeminiName,
                                    openRouterModelName = openRouterModelName,
                                    customProviderConfig = state.customProviderConfig,
                                    onSelectEngineMode = onSelectEngineMode,
                                )

                                SolarGlassCard(
                                    cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                                    accent = SolarPalette.SolarOrange,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        OnlineEngineOptionsSlider(
                                            engineMode = state.engineMode,
                                            geminiCategory = state.geminiModelCategory,
                                            selectedGeminiLiveModel = state.geminiLiveModel,
                                            selectedGeminiStaticModel = state.geminiStaticModel,
                                            selectedActionChoice = state.actionChoice,
                                            openRouterModels = openRouterModels,
                                            openRouterFavorites = openRouterFavorites,
                                            customProviderConfig = state.customProviderConfig,
                                            onSelectGeminiCategory = onSelectGeminiModelCategory,
                                            onSelectGeminiLiveModel = onSelectGeminiLiveModel,
                                            onSelectGeminiStaticModel = onSelectGeminiStaticModel,
                                            onSelectActionChoice = onSelectActionChoice,
                                            onOpenEngineSetup = onOpenEngineSetup,
                                            modifier = Modifier.padding(top = 12.dp),
                                        )
                                        SolarGlassDivider(modifier = Modifier.padding(start = 62.dp))
                                        ActiveEngineSpecRow(
                                            specificationEnabled = specEnabled,
                                            onToggleSpecification = onSetSpecificationEnabled,
                                            onOpenModelSpecification = onOpenModelSpecification,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. ENGINE SETUP (ONE clean row → opens dedicated EngineSetupScreen)
                    item(key = "engine_setup_section") {
                        SolarSettingsSectionBlock(
                            title = stringResource(R.string.section_engine_setup),
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        ) {
                            SolarGlassCard(
                                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                                accent = if (setupReady) SolarPalette.ReadyGreen else SolarPalette.SolarOrange,
                                onClick = onOpenEngineSetup,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_engine_setup_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 68.dp)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    SolarIconBadge(
                                        icon = Icons.Rounded.Key,
                                        accent = if (setupReady) SolarPalette.ReadyGreen else SolarPalette.SolarOrange,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "API Setup & Keys",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SolarPalette.TextWhite,
                                        )
                                        Text(
                                            text = "AI engines, voice input & voice output keys",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SolarPalette.TextWarmMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    SolarBadgePill(
                                        text = setupStatus,
                                        accent = if (setupReady) SolarPalette.ReadyGreen else SolarPalette.AmberGlow,
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = SolarPalette.TextDim,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 3. VOICE PACKAGE (ONLY selected Voice Input + selected Voice Output)
                    item(key = "voice_package_section") {
                        SolarSettingsSectionBlock(
                            title = stringResource(R.string.section_voice_packages),
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        ) {
                            SolarGlassCard(
                                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                                accent = SolarPalette.SolarOrange,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                            .clickable(onClick = onOpenVoicePackageSetup)
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .testTag("settings_voice_input_row"),
                                    ) {
                                        SolarIconBadge(
                                            icon = Icons.Rounded.Mic,
                                            accent = SolarPalette.SolarOrange,
                                            size = 36.dp,
                                            iconSize = 18.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Voice Input",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = SolarPalette.TextWhite,
                                            )
                                            Text(
                                                text = state.voiceChoice.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SolarPalette.TextWarmMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = "Setup voice input",
                                            tint = SolarPalette.TextDim,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    SolarGlassDivider(modifier = Modifier.padding(start = 64.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                            .clickable(onClick = onOpenVoiceOutput)
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .testTag("settings_voice_output_row"),
                                    ) {
                                        SolarIconBadge(
                                            icon = Icons.Rounded.RecordVoiceOver,
                                            accent = SolarPalette.AmberGlow,
                                            size = 36.dp,
                                            iconSize = 18.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Voice Output",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = SolarPalette.TextWhite,
                                            )
                                            Text(
                                                text = "Gemini Live · ${voiceOutputSettings.geminiLiveVoice}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SolarPalette.TextWarmMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = "Setup voice output",
                                            tint = SolarPalette.TextDim,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. PERMISSIONS & CONTROL (identical 18.dp card to Offline mode)
                    item(key = "permissions_section") {
                        val permSummary = remember(state) { summarizePermissions(state) }
                        val permAccent = if (permSummary.allComplete) SolarPalette.ReadyGreen else SolarPalette.WarningAmber
                        SolarSettingsSectionBlock(
                            title = stringResource(R.string.section_system),
                            accent = permAccent,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        ) {
                            SolarGlassCard(
                                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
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
                                    SolarIconBadge(icon = Icons.Rounded.VerifiedUser, accent = permAccent)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Permissions & Control",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = SolarPalette.TextWhite,
                                        )
                                        Text(
                                            text = if (permSummary.allComplete) "All complete" else "${permSummary.total - permSummary.completed} remaining",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SolarPalette.TextWarmMuted,
                                        )
                                    }
                                    SolarBadgePill(text = permSummary.fractionLabel, accent = permAccent)
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Open Permissions & Control",
                                        tint = SolarPalette.TextDim,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 5. SAFETY (identical 18.dp card to Offline mode)
                    item(key = "safety_section") {
                        val safeAccent = if (state.skipActionCountdowns) SolarPalette.WarningAmber else SolarPalette.SolarOrange
                        SolarSettingsSectionBlock(
                            title = stringResource(R.string.section_safety),
                            accent = safeAccent,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        ) {
                            SolarGlassCard(
                                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                                accent = safeAccent,
                                highlighted = state.skipActionCountdowns,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                        .clickable {
                                            if (!state.skipActionCountdowns) {
                                                showingWarning = true
                                            } else {
                                                onSetSkipCountdowns(false)
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    SolarIconBadge(icon = Icons.Rounded.Shield, accent = safeAccent, size = 36.dp, iconSize = 19.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.label_skip_countdowns),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = SolarPalette.TextWhite,
                                        )
                                        Text(
                                            text = if (state.skipActionCountdowns) "Runs immediately" else "Shows countdown first",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SolarPalette.TextWarmMuted,
                                        )
                                    }
                                    StardiveSliderSwitch(
                                        checked = state.skipActionCountdowns,
                                        onCheckedChange = { skip ->
                                            if (skip) showingWarning = true else onSetSkipCountdowns(false)
                                        },
                                        checkedAccent = SolarPalette.WarningAmber,
                                        uncheckedAccent = SolarPalette.TextDim,
                                        modifier = Modifier.testTag("skip_countdowns_switch"),
                                    )
                                }
                            }
                        }
                    }

                    // 6. DIAGNOSTICS
                    item(key = "diagnostics_section") {
                        SolarSettingsSectionBlock(
                            title = stringResource(R.string.section_diagnostics),
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        ) {
                            SolarGlassCard(
                                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                                accent = SolarPalette.SolarOrange,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                            .clickable(onClick = onOpenLearning)
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .testTag("settings_learning_row"),
                                    ) {
                                        SolarIconBadge(
                                            icon = Icons.Rounded.Psychology,
                                            accent = SolarPalette.AmberGlow,
                                            size = 36.dp,
                                            iconSize = 18.dp,
                                        )
                                        Text(
                                            text = stringResource(R.string.label_learning_memory),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = SolarPalette.TextWhite,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = SolarPalette.TextDim,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    SolarGlassDivider(modifier = Modifier.padding(start = 64.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                            .clickable(onClick = onOpenRecentTaps)
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .testTag("recent_taps_row"),
                                    ) {
                                        SolarIconBadge(
                                            icon = Icons.Rounded.History,
                                            accent = SolarPalette.SolarOrange,
                                            size = 36.dp,
                                            iconSize = 18.dp,
                                        )
                                        Text(
                                            text = stringResource(R.string.label_recent_taps),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = SolarPalette.TextWhite,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (state.recentTaps.isNotEmpty()) {
                                            SolarBadgePill(text = "${state.recentTaps.size}", accent = SolarPalette.SolarOrange)
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = SolarPalette.TextDim,
                                            modifier = Modifier.size(18.dp),
                                        )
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
            containerColor = SolarPalette.CardSurfaceElevated,
            shape = RoundedCornerShape(SOLAR_SETTINGS_CARD_RADIUS),
            title = { Text(stringResource(R.string.skip_warning_title), color = SolarPalette.TextWhite) },
            text = { Text(stringResource(R.string.skip_warning_body), color = SolarPalette.TextWarmMuted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showingWarning = false
                        onSetSkipCountdowns(true)
                    },
                ) {
                    Text(
                        stringResource(R.string.skip_warning_confirm),
                        color = SolarPalette.CrimsonStop,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showingWarning = false }) {
                    Text(stringResource(R.string.action_cancel), color = SolarPalette.TextWhite)
                }
            },
        )
    }
}

