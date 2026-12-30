package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.offline.HuggingFaceCatalogClient
import com.example.core.offline.OfflineActionLogStore
import com.example.core.offline.OfflineDownloadKind
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.OfflineLlmEngine
import com.example.core.offline.OfflineModeStore
import com.example.core.offline.OfflineModelCatalog
import com.example.core.offline.VoskCatalog
import com.example.speech.AndroidTtsSpeaker
import com.example.speech.MyVoiceCatalog
import com.example.speech.PocketTtsDownloadManager
import com.example.speech.SherpaVoiceCatalog
import com.example.speech.SherpaVoiceDownloadManager
import com.example.speech.VoiceDownloadStatus
import com.example.speech.VoiceOutputSettings
import com.example.speech.VoiceOutputStore
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.components.ViewMoreToggleButton
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

enum class OfflineModeTab(val label: String) {
    MODELS("Models"),
    VOICE_INPUT("Voice In"),
    VOICE_OUTPUT("Voice Out"),
    CONTROL("Control");

    companion object {
        fun fromWire(raw: String?): OfflineModeTab = when (raw?.uppercase()) {
            "VOICE_INPUT", "INPUT" -> VOICE_INPUT
            "VOICE_OUTPUT", "OUTPUT", "SPEECH" -> VOICE_OUTPUT
            "CONTROL" -> CONTROL
            "MODELS" -> MODELS
            else -> MODELS
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfflineModeScreen(
    initialTab: OfflineModeTab = OfflineModeTab.MODELS,
    permissionsCompleted: Int = 0,
    permissionsTotal: Int = TOTAL_PERMISSIONS_COUNT,
    onOpenPermissions: () -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var globalVoicesExpanded by remember { mutableStateOf(false) }
    var refreshingCatalog by remember { mutableStateOf(false) }
    var catalogMessage by remember { mutableStateOf<String?>(null) }
    var benchmarkingModelId by remember { mutableStateOf<String?>(null) }

    val offlineSettings by OfflineModeStore.state.collectAsState()
    val voiceSettings by VoiceOutputStore.state.collectAsState()
    val downloadStates by remember(context) {
        OfflineDownloadManager.observeStates(context)
    }.collectAsState(initial = emptyMap())
    val sherpaDownloadStates by remember(context) {
        SherpaVoiceDownloadManager.observeDownloadStates(context)
    }.collectAsState(initial = emptyMap())
    val pocketDownloadState by remember(context) {
        PocketTtsDownloadManager.observeDownloadState(context)
    }.collectAsState(initial = null)
    val logEntries by OfflineActionLogStore.entries.collectAsState()

    val previewSpeaker = remember(context) { AndroidTtsSpeaker(context) }
    val isSpeakingPreview by previewSpeaker.isSpeaking.collectAsState()
    val llmEngine = remember(context) { OfflineLlmEngine(context) }

    DisposableEffect(previewSpeaker) {
        onDispose { previewSpeaker.shutdown() }
    }

    var installedPiper by remember { mutableStateOf(SherpaVoiceCatalog.installedVoiceIds(context)) }
    var pocketInstalled by remember { mutableStateOf(MyVoiceCatalog.isPocketModelInstalled(context)) }
    var myVoiceMetadata by remember { mutableStateOf(MyVoiceCatalog.loadMetadata(context)) }

    fun refreshVoiceState() {
        installedPiper = SherpaVoiceCatalog.installedVoiceIds(context)
        pocketInstalled = MyVoiceCatalog.isPocketModelInstalled(context)
        myVoiceMetadata = MyVoiceCatalog.loadMetadata(context)
        VoiceOutputStore.load(context)
        refreshTick++
    }

    LaunchedEffect(sherpaDownloadStates, pocketDownloadState) {
        installedPiper = SherpaVoiceCatalog.installedVoiceIds(context)
        pocketInstalled = MyVoiceCatalog.isPocketModelInstalled(context)
        myVoiceMetadata = MyVoiceCatalog.loadMetadata(context)
        val active = VoiceOutputStore.current(context).activeVoiceId
        if (active == VoiceOutputStore.MY_VOICE_ID && !MyVoiceCatalog.isReadyToSpeak(context)) {
            VoiceOutputStore.selectOfflineVoice(context, null)
        } else if (active != null && active != VoiceOutputStore.MY_VOICE_ID && !installedPiper.contains(active)) {
            VoiceOutputStore.selectOfflineVoice(context, null)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshVoiceState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hardwareSpecs = remember(context, refreshTick) {
        OfflineModelCatalog.readDeviceSpecs(context)
    }
    val downloadedGguf = remember(context, refreshTick, downloadStates) {
        OfflineModelCatalog.downloadedModelIds(context)
    }
    val visibleBrainModels = remember(hardwareSpecs, downloadedGguf, offlineSettings.modelBenchmarksTokPerSec, offlineSettings.hfMetadataOverrides) {
        OfflineModelCatalog.compatibleBrainModels(
            specs = hardwareSpecs,
            installedIds = downloadedGguf,
            benchmarksTokPerSec = offlineSettings.modelBenchmarksTokPerSec,
            metadataOverrides = offlineSettings.hfMetadataOverrides,
        )
    }
    val recommendedModelId = remember(visibleBrainModels, hardwareSpecs.totalRamGb, offlineSettings.modelBenchmarksTokPerSec) {
        OfflineModelCatalog.recommendedVisibleModelId(
            visibleModels = visibleBrainModels,
            totalRamGb = hardwareSpecs.totalRamGb,
            benchmarksTokPerSec = offlineSettings.modelBenchmarksTokPerSec,
        )
    }
    val visionCompatible = remember(hardwareSpecs) {
        OfflineModelCatalog.isVisionCompatible(hardwareSpecs)
    }
    val visionInstalled = remember(context, refreshTick, downloadStates) {
        OfflineModelCatalog.isVisionInstalled(context)
    }
    val ocrInstalledLangs = remember(context, refreshTick, downloadStates) {
        OfflineModelCatalog.installedOcrLangCodes(context)
    }
    val installedVosk = remember(context, refreshTick, downloadStates) {
        VoskCatalog.installedModelIds(context)
    }
    val isMyVoiceActive = remember(voiceSettings.activeVoiceId, pocketInstalled, myVoiceMetadata) {
        voiceSettings.activeVoiceId == VoiceOutputStore.MY_VOICE_ID &&
            pocketInstalled && myVoiceMetadata.hasSavedRecording && myVoiceMetadata.consentAccepted
    }
    val activeOfflineSpec = remember(voiceSettings.activeVoiceId, installedPiper) {
        val id = voiceSettings.activeVoiceId
        if (id != null && id != VoiceOutputStore.MY_VOICE_ID && installedPiper.contains(id)) {
            SherpaVoiceCatalog.findSpec(id)
        } else null
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.offline_mode_title),
                subtitle = stringResource(R.string.offline_mode_subtitle),
                onBack = onBack,
                backTestTag = "offline_mode_back_button",
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                OfflineModeTab.entries.forEach { tab ->
                    val active = tab == selectedTab
                    val accent = if (active) SignalEmerald else HorizonCyan
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent.copy(alpha = if (active) 0.20f else 0.08f))
                            .border(
                                width = if (active) 1.5.dp else 1.dp,
                                color = accent.copy(alpha = if (active) 0.85f else 0.30f),
                                shape = RoundedCornerShape(999.dp),
                            )
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("offline_tab_${tab.name.lowercase()}"),
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) SignalEmerald else StarlightWhite,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "privacy_wifi_bar") {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = SignalEmerald,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(16.dp))
                                Text(
                                    text = stringResource(R.string.offline_privacy_notice),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightWhite.copy(alpha = 0.9f),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.Wifi, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.offline_wifi_only_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StarlightWhite,
                                    modifier = Modifier.weight(1f),
                                )
                                StardiveSliderSwitch(
                                    checked = offlineSettings.wifiOnlyDownloads,
                                    onCheckedChange = { OfflineModeStore.setWifiOnlyDownloads(context, it) },
                                    checkedAccent = SignalEmerald,
                                    modifier = Modifier.testTag("offline_wifi_only_switch"),
                                )
                            }
                        }
                    }
                }

                when (selectedTab) {
                    OfflineModeTab.MODELS -> {
                        item(key = "hardware_specs") {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = HorizonCyan,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(14.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(22.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${hardwareSpecs.ramLabel()} · ${hardwareSpecs.storageLabel()}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = StarlightWhite,
                                            )
                                            Text(
                                                text = if (hardwareSpecs.isArm64) {
                                                    "arm64-v8a ready · Showing up to 3 compatible models"
                                                } else {
                                                    "ABI ${hardwareSpecs.primaryAbi} · Local models require arm64-v8a"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (hardwareSpecs.isArm64) SignalEmerald else SignalAmber,
                                            )
                                        }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        NeonGlassOutlinedButton(
                                            onClick = {
                                                if (!refreshingCatalog) {
                                                    refreshingCatalog = true
                                                    catalogMessage = "Fetching exact sizes & SHA-256 from Hugging Face…"
                                                    scope.launch {
                                                        val res = HuggingFaceCatalogClient.fetchApprovedMetadata()
                                                        refreshingCatalog = false
                                                        res.onSuccess { map ->
                                                            OfflineModeStore.saveHfMetadata(context, map)
                                                            catalogMessage = "Updated metadata for ${map.size} approved files."
                                                            refreshTick++
                                                        }.onFailure { err ->
                                                            catalogMessage = err.localizedMessage ?: "Couldn't reach Hugging Face API."
                                                        }
                                                    }
                                                }
                                            },
                                            enabled = !refreshingCatalog,
                                            accent = HorizonCyan,
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("offline_refresh_hf_catalog"),
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (refreshingCatalog) "Refreshing…" else "Refresh Catalog")
                                        }
                                        NeonGlassOutlinedButton(
                                            onClick = {
                                                val bytes = OfflineModelCatalog.clearTempScreenshotsAndCache(context)
                                                catalogMessage = "Cleared ${formatOfflineBytesMb(bytes)} of temp scan cache."
                                                refreshTick++
                                            },
                                            accent = NeonBlue,
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("offline_clear_temp_cache"),
                                        ) {
                                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Clear Temp Cache")
                                        }
                                    }
                                    catalogMessage?.let { msg ->
                                        Text(msg, style = MaterialTheme.typography.bodySmall, color = StarlightMuted)
                                    }
                                }
                            }
                        }

                        item(key = "gguf_header") {
                            NeonSectionHeader(
                                title = "COMPATIBLE BRAIN MODELS (${visibleBrainModels.size}/3)",
                                accent = SignalEmerald,
                            )
                        }

                        if (visibleBrainModels.isEmpty()) {
                            item(key = "no_compatible_models") {
                                NeonGlassCard(cornerRadius = 18.dp, accent = SignalAmber, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = if (!hardwareSpecs.isArm64) {
                                            "No compatible local brain models for ABI ${hardwareSpecs.primaryAbi}. Local llama.cpp requires arm64-v8a."
                                        } else {
                                            "Free up storage space (+150 MB headroom) to view compatible models."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SignalAmber,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        } else {
                            items(visibleBrainModels, key = { it.id }) { spec ->
                                val isDownloaded = spec.id in downloadedGguf
                                val isSelected = (offlineSettings.selectedModelId ?: downloadedGguf.firstOrNull()) == spec.id
                                val partialBytes = OfflineModelCatalog.partialBytes(context, spec.id)
                                GgufModelCard(
                                    spec = spec,
                                    isRecommended = spec.id == recommendedModelId,
                                    isDownloaded = isDownloaded,
                                    isSelected = isSelected,
                                    benchmarkTokPerSec = offlineSettings.modelBenchmarksTokPerSec[spec.id],
                                    benchmarking = benchmarkingModelId == spec.id,
                                    partialBytes = partialBytes,
                                    downloadState = downloadStates["${OfflineDownloadKind.GGUF.wire}:${spec.id}"],
                                    enoughSpace = enoughSpaceForSpec(hardwareSpecs.freeStorageBytes, spec, partialBytes),
                                    onDownload = { OfflineDownloadManager.enqueue(context, OfflineDownloadKind.GGUF, spec.id) },
                                    onPause = { OfflineDownloadManager.pauseOrCancel(context, OfflineDownloadKind.GGUF, spec.id) },
                                    onDiscardPartial = {
                                        OfflineDownloadManager.cancelAndDiscard(context, OfflineDownloadKind.GGUF, spec.id)
                                        refreshTick++
                                    },
                                    onSelect = {
                                        OfflineModeStore.selectModel(context, spec.id)
                                        refreshTick++
                                    },
                                    onBenchmark = {
                                        if (benchmarkingModelId == null) {
                                            benchmarkingModelId = spec.id
                                            scope.launch {
                                                val tok = llmEngine.benchmark(spec)
                                                llmEngine.unload()
                                                benchmarkingModelId = null
                                                catalogMessage = if (tok != null) {
                                                    String.format("%s benchmark: %.1f tok/s (re-ranked)", spec.shortName, tok)
                                                } else {
                                                    "Benchmark unavailable on this device."
                                                }
                                                refreshTick++
                                            }
                                        }
                                    },
                                    onDelete = {
                                        OfflineModelCatalog.deleteModel(context, spec.id)
                                        refreshTick++
                                    },
                                )
                            }
                        }

                        // Screen Vision — ONLY shown on devices with >= 6 GB RAM and arm64-v8a
                        if (visionCompatible) {
                            item(key = "vision_header") {
                                NeonSectionHeader(
                                    title = "SCREEN VISION (6 GB+ RAM)",
                                    accent = AuroraIndigo,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            item(key = "vision_card") {
                                SmolVlmVisionCard(
                                    spec = OfflineModelCatalog.VISION_MODEL_SPEC,
                                    metadataOverrides = offlineSettings.hfMetadataOverrides,
                                    isInstalled = visionInstalled,
                                    partialBytes = OfflineModelCatalog.visionPartialBytes(context),
                                    downloadState = downloadStates["${OfflineDownloadKind.VISION.wire}:${OfflineModelCatalog.VISION_MODEL_ID_SMOLVLM_500M}"],
                                    onDownload = {
                                        OfflineDownloadManager.enqueue(
                                            context,
                                            OfflineDownloadKind.VISION,
                                            OfflineModelCatalog.VISION_MODEL_ID_SMOLVLM_500M,
                                        )
                                    },
                                    onPause = {
                                        OfflineDownloadManager.pauseOrCancel(
                                            context,
                                            OfflineDownloadKind.VISION,
                                            OfflineModelCatalog.VISION_MODEL_ID_SMOLVLM_500M,
                                        )
                                    },
                                    onDiscardPartial = {
                                        OfflineDownloadManager.cancelAndDiscard(
                                            context,
                                            OfflineDownloadKind.VISION,
                                            OfflineModelCatalog.VISION_MODEL_ID_SMOLVLM_500M,
                                        )
                                        refreshTick++
                                    },
                                    onDelete = {
                                        OfflineModelCatalog.deleteVisionModel(context)
                                        refreshTick++
                                    },
                                )
                            }
                        }

                        item(key = "ocr_header") {
                            NeonSectionHeader(
                                title = "OFFLINE SCREEN OCR",
                                accent = HorizonCyan,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        item(key = "ocr_card") {
                            OfflineOcrCard(
                                installedLangs = ocrInstalledLangs,
                                downloadState = downloadStates["${OfflineDownloadKind.OCR.wire}:${OfflineModelCatalog.OCR_BUNDLE_ID}"],
                                onDownload = {
                                    OfflineDownloadManager.enqueue(
                                        context,
                                        OfflineDownloadKind.OCR,
                                        OfflineModelCatalog.OCR_BUNDLE_ID,
                                    )
                                },
                                onCancel = {
                                    OfflineDownloadManager.cancelAndDiscard(
                                        context,
                                        OfflineDownloadKind.OCR,
                                        OfflineModelCatalog.OCR_BUNDLE_ID,
                                    )
                                    refreshTick++
                                },
                                onDelete = {
                                    OfflineModelCatalog.deleteOcrData(context)
                                    refreshTick++
                                },
                            )
                        }
                    }

                    OfflineModeTab.VOICE_INPUT -> {
                        item(key = "voice_input_summary_card") {
                            val selectedVoskId = offlineSettings.activeVoskModelId ?: installedVosk.firstOrNull()
                            val selectedVoskSpec = VoskCatalog.findSpec(selectedVoskId)
                            val micReady = selectedVoskId != null && installedVosk.contains(selectedVoskId)
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = if (micReady) SignalEmerald else AuroraIndigo,
                                highlighted = micReady,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("offline_voice_input_summary"),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        NeonGlowBadge(
                                            text = "VOICE INPUT (MIC)",
                                            accent = if (micReady) SignalEmerald else HorizonCyan,
                                        )
                                        NeonGlowBadge(
                                            text = "${installedVosk.size}/${VoskCatalog.SUPPORTED_MODELS.size} ready",
                                            accent = AuroraIndigo,
                                        )
                                    }
                                    Text(
                                        text = if (micReady && selectedVoskSpec != null) {
                                            "Active Mic: ${selectedVoskSpec.displayName}"
                                        } else {
                                            "Download an on-device Vosk speech recognizer"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = StarlightWhite,
                                    )
                                    Text(
                                        text = "Converts your spoken voice to text 100% locally on this device. Separate from offline speaker voices.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                            }
                        }

                        item(key = "vosk_header") {
                            NeonSectionHeader(title = "OFFLINE VOICE INPUT MODELS (VOSK)", accent = AuroraIndigo)
                        }

                        items(VoskCatalog.SUPPORTED_MODELS, key = { it.id }) { spec ->
                            val installed = spec.id in installedVosk
                            val selected = (offlineSettings.activeVoskModelId ?: installedVosk.firstOrNull()) == spec.id
                            VoskModelCard(
                                spec = spec,
                                isInstalled = installed,
                                isSelected = selected,
                                partialBytes = VoskCatalog.partialBytes(context, spec.id),
                                downloadState = downloadStates["${OfflineDownloadKind.VOSK.wire}:${spec.id}"],
                                onDownload = { OfflineDownloadManager.enqueue(context, OfflineDownloadKind.VOSK, spec.id) },
                                onPause = { OfflineDownloadManager.pauseOrCancel(context, OfflineDownloadKind.VOSK, spec.id) },
                                onDiscardPartial = {
                                    OfflineDownloadManager.cancelAndDiscard(context, OfflineDownloadKind.VOSK, spec.id)
                                    refreshTick++
                                },
                                onSelect = {
                                    OfflineModeStore.selectVoskModel(context, spec.id)
                                    refreshTick++
                                },
                                onDelete = {
                                    VoskCatalog.deleteModel(context, spec.id)
                                    refreshTick++
                                },
                            )
                        }
                    }

                    OfflineModeTab.VOICE_OUTPUT -> {
                        item(key = "voice_output_summary_card") {
                            val activeSpeakerLabel = when {
                                isMyVoiceActive -> "My Voice (Pocket TTS)"
                                activeOfflineSpec != null -> "${activeOfflineSpec.displayName} (Piper)"
                                else -> "Android Default TextToSpeech"
                            }
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = HorizonCyan,
                                highlighted = isMyVoiceActive || activeOfflineSpec != null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("offline_voice_output_summary"),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        NeonGlowBadge(text = "VOICE OUTPUT (SPEAKER)", accent = HorizonCyan)
                                        NeonGlowBadge(
                                            text = "${installedPiper.size}/${SherpaVoiceCatalog.SUPPORTED_VOICES.size} installed",
                                            accent = SignalEmerald,
                                        )
                                    }
                                    Text(
                                        text = "Active Speaker: $activeSpeakerLabel",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = StarlightWhite,
                                    )
                                    Text(
                                        text = "Speaks Stardive’s replies aloud offline using My Voice cloning or Sherpa-ONNX Piper voices.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                            }
                        }

                        item(key = "offline_speech_settings_header") {
                            NeonSectionHeader(
                                title = "OFFLINE VOICE OUTPUT SETTINGS",
                                accent = HorizonCyan,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }

                        item(key = "offline_speech_settings_card") {
                            OfflineSpeechSettingsCard(
                                voiceSettings = voiceSettings,
                                isMyVoiceActive = isMyVoiceActive,
                                activeOfflineSpec = activeOfflineSpec,
                                isSpeakingPreview = isSpeakingPreview,
                                onSetSpeakStatic = { VoiceOutputStore.setSpeakRepliesInStaticModes(context, it) },
                                onSetSpeechRate = { VoiceOutputStore.setSpeechRate(context, it) },
                                onTestOrStop = {
                                    if (isSpeakingPreview) {
                                        previewSpeaker.interrupt()
                                    } else {
                                        val testSentence = if (activeOfflineSpec?.isHindi == true) {
                                            SherpaVoiceCatalog.HINDI_TEST_PHRASE
                                        } else {
                                            val rateLabel = VoiceOutputSettings.SPEECH_RATES
                                                .firstOrNull { kotlin.math.abs(it.first - voiceSettings.speechRate) < 0.03f }
                                                ?.second ?: "${voiceSettings.speechRate}x"
                                            val activeName = when {
                                                isMyVoiceActive -> "My Voice"
                                                activeOfflineSpec != null -> activeOfflineSpec.displayName
                                                else -> "Android Default"
                                            }
                                            "Hello, this is Stardive speaking with $activeName at $rateLabel speed."
                                        }
                                        previewSpeaker.speak(testSentence)
                                    }
                                },
                                onUseAndroidDefault = { VoiceOutputStore.selectOfflineVoice(context, null) },
                            )
                        }

                        item(key = "my_voice_section") {
                            MyVoiceSection(
                                previewSpeaker = previewSpeaker,
                                isActiveSpeaker = isMyVoiceActive,
                                speechRate = voiceSettings.speechRate,
                                pocketInstalled = pocketInstalled,
                                pocketDownloadState = pocketDownloadState,
                                metadata = myVoiceMetadata,
                                onRefreshState = { refreshVoiceState() },
                            )
                        }

                        item(key = "offline_voices_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                NeonSectionHeader(
                                    title = "OFFLINE NEURAL VOICES (${installedPiper.size}/${SherpaVoiceCatalog.SUPPORTED_VOICES.size})",
                                    accent = HorizonCyan,
                                )
                                Text(
                                    text = "Piper VITS voices downloaded inside Stardive and played fully offline with Sherpa-ONNX.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                        }

                        item(key = "indian_voices_header") {
                            NeonSectionHeader(title = "INDIAN VOICES", accent = SignalAmber)
                        }

                        items(
                            items = SherpaVoiceCatalog.INDIAN_VOICES,
                            key = { it.id },
                            contentType = { "sherpa_offline_voice" },
                        ) { spec ->
                            val isInstalled = installedPiper.contains(spec.id)
                            val isSelected = isInstalled && voiceSettings.activeVoiceId == spec.id
                            SherpaVoiceCard(
                                spec = spec,
                                isInstalled = isInstalled,
                                isSelected = isSelected,
                                downloadState = sherpaDownloadStates[spec.id],
                                onInstall = { SherpaVoiceDownloadManager.enqueueDownload(context, spec.id) },
                                onCancel = { SherpaVoiceDownloadManager.cancelDownload(context, spec.id) },
                                onRetry = { SherpaVoiceDownloadManager.enqueueDownload(context, spec.id) },
                                onUse = { VoiceOutputStore.selectOfflineVoice(context, spec.id) },
                                onTest = {
                                    previewSpeaker.speakWithVoice(
                                        voiceId = spec.id,
                                        text = spec.testPhrase,
                                        speed = voiceSettings.speechRate,
                                    )
                                },
                                onDelete = {
                                    previewSpeaker.invalidateVoice(spec.id)
                                    SherpaVoiceCatalog.deleteVoice(context, spec.id)
                                    refreshVoiceState()
                                },
                            )
                        }

                        item(key = "global_voices_header") {
                            NeonSectionHeader(title = "ENGLISH VOICES", accent = NeonBlue)
                        }

                        val globalVoices = SherpaVoiceCatalog.GLOBAL_VOICES
                        val visibleGlobalVoices = if (globalVoicesExpanded) {
                            globalVoices
                        } else {
                            val pinned = globalVoices.filter { spec ->
                                installedPiper.contains(spec.id) ||
                                    sherpaDownloadStates[spec.id]?.status in setOf(
                                        VoiceDownloadStatus.QUEUED,
                                        VoiceDownloadStatus.DOWNLOADING,
                                        VoiceDownloadStatus.EXTRACTING,
                                    )
                            }
                            if (pinned.isNotEmpty()) pinned else globalVoices.take(1)
                        }

                        items(
                            items = visibleGlobalVoices,
                            key = { it.id },
                            contentType = { "sherpa_offline_voice" },
                        ) { spec ->
                            val isInstalled = installedPiper.contains(spec.id)
                            val isSelected = isInstalled && voiceSettings.activeVoiceId == spec.id
                            SherpaVoiceCard(
                                spec = spec,
                                isInstalled = isInstalled,
                                isSelected = isSelected,
                                downloadState = sherpaDownloadStates[spec.id],
                                onInstall = { SherpaVoiceDownloadManager.enqueueDownload(context, spec.id) },
                                onCancel = { SherpaVoiceDownloadManager.cancelDownload(context, spec.id) },
                                onRetry = { SherpaVoiceDownloadManager.enqueueDownload(context, spec.id) },
                                onUse = { VoiceOutputStore.selectOfflineVoice(context, spec.id) },
                                onTest = {
                                    previewSpeaker.speakWithVoice(
                                        voiceId = spec.id,
                                        text = spec.testPhrase,
                                        speed = voiceSettings.speechRate,
                                    )
                                },
                                onDelete = {
                                    previewSpeaker.invalidateVoice(spec.id)
                                    SherpaVoiceCatalog.deleteVoice(context, spec.id)
                                    refreshVoiceState()
                                },
                            )
                        }

                        if (visibleGlobalVoices.size < globalVoices.size || globalVoicesExpanded) {
                            item(key = "offline_voices_view_more") {
                                ViewMoreToggleButton(
                                    expanded = globalVoicesExpanded,
                                    totalCount = globalVoices.size,
                                    accent = HorizonCyan,
                                    onClick = { globalVoicesExpanded = !globalVoicesExpanded },
                                    testTag = "offline_voices_view_more_button",
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    OfflineModeTab.CONTROL -> {
                        item(key = "offline_permissions_card") {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = if (permissionsCompleted == permissionsTotal) SignalEmerald else HorizonCyan,
                                onClick = onOpenPermissions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("offline_control_permissions_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 68.dp)
                                        .padding(16.dp),
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = if (permissionsCompleted == permissionsTotal) SignalEmerald else HorizonCyan, modifier = Modifier.size(22.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Permissions & Control", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = StarlightWhite)
                                        Text("All permissions required for full control", style = MaterialTheme.typography.bodySmall, color = StarlightMuted)
                                    }
                                    NeonGlowBadge(
                                        text = "$permissionsCompleted/$permissionsTotal",
                                        accent = if (permissionsCompleted == permissionsTotal) SignalEmerald else SignalAmber,
                                    )
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                                }
                            }
                        }

                        item(key = "safety_rules_summary") {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = SignalEmerald,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.Security, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(20.dp))
                                        Text(
                                            text = "3-Tier Scanning & Safe JSON Actions",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = StarlightWhite,
                                        )
                                    }
                                    Text(
                                        text = "Scan order: 1) Accessibility tree → 2) Tesseract OCR (eng+hin) → 3) SmolVLM vision (6 GB+ RAM, Android 11+). Every element is numbered; only JSON actions (tap, type, scroll, back, home, open_app) are allowed—never raw coordinates. Re-scans after each action, stops after 2 failures, treats screen text as data, deletes screenshots immediately, and confirms call, send, delete, install, or pay.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        listOf("tap", "type", "scroll", "back", "home", "open_app", "2-fail stop", "Confirm risky", "Wipe screenshots").forEach { chip ->
                                            NeonGlowBadge(text = chip, accent = HorizonCyan)
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "local_action_log") {
                            ActionLogCard(
                                entries = logEntries,
                                onClear = { OfflineActionLogStore.clear(context) },
                            )
                        }
                    }
                }

                item(key = "offline_bottom_spacer") {
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}
