package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.example.core.offline.OfflineDownloadStatus
import com.example.core.offline.OfflineLlmEngine
import com.example.core.offline.OfflineModeStore
import com.example.core.offline.OfflineModelCatalog
import com.example.core.offline.OfflineModelFamily
import com.example.core.offline.TinyAsrCatalog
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
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OfflineModeTab(val label: String) {
    MODELS("Models"),
    SPEECH("Speech"),
    CONTROL("Control"),
}

private enum class OfflineSpeechSubTab(val label: String) {
    INPUT("Input (TinyASR & Vosk)"),
    OUTPUT("Voice Output (Piper)"),
}

private data class OfflineScreenSnapshot(
    val installedPiper: Set<String>,
    val pocketInstalled: Boolean,
    val myVoiceMetadata: com.example.speech.MyVoiceMetadata,
    val hardwareSpecs: com.example.core.offline.DeviceHardwareSpecs,
    val downloadedGguf: Set<String>,
    val visionInstalled: Boolean,
    val ocrInstalledLangs: List<String>,
    val installedVosk: Set<String>,
    val installedTinyAsr: Set<String>,
    val sileroVadInstalled: Boolean,
)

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
    var selectedSpeechSubTab by remember { mutableStateOf(OfflineSpeechSubTab.INPUT) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var modelsSearchQuery by remember { mutableStateOf("") }
    var tinyAsrSearchQuery by remember { mutableStateOf("") }
    var voskSearchQuery by remember { mutableStateOf("") }
    var indianVoicesSearchQuery by remember { mutableStateOf("") }
    var globalVoicesSearchQuery by remember { mutableStateOf("") }
    var modelsExpanded by remember { mutableStateOf(false) }
    var tinyAsrExpanded by remember { mutableStateOf(false) }
    var voskExpanded by remember { mutableStateOf(false) }
    var indianVoicesExpanded by remember { mutableStateOf(false) }
    var globalVoicesExpanded by remember { mutableStateOf(false) }
    var refreshingCatalog by remember { mutableStateOf(false) }
    var refreshingTinyAsrCatalog by remember { mutableStateOf(false) }
    var catalogMessage by remember { mutableStateOf<String?>(null) }
    var tinyAsrCatalogMessage by remember { mutableStateOf<String?>(null) }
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

    var installedPiper by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pocketInstalled by remember { mutableStateOf(false) }
    var myVoiceMetadata by remember { mutableStateOf(com.example.speech.MyVoiceMetadata()) }
    var hardwareSpecs by remember {
        mutableStateOf(
            com.example.core.offline.DeviceHardwareSpecs(
                totalRamBytes = 0L,
                availableRamBytes = 0L,
                freeStorageBytes = 0L,
                isArm64 = android.os.Build.SUPPORTED_ABIS.any { it.equals("arm64-v8a", ignoreCase = true) },
                primaryAbi = android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" },
            ),
        )
    }
    var downloadedGguf by remember { mutableStateOf<Set<String>>(emptySet()) }
    var visionInstalled by remember { mutableStateOf(false) }
    var ocrInstalledLangs by remember { mutableStateOf<List<String>>(emptyList()) }
    var installedVosk by remember { mutableStateOf<Set<String>>(emptySet()) }
    var installedTinyAsr by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sileroVadInstalled by remember { mutableStateOf(false) }

    fun refreshVoiceState() {
        SherpaVoiceCatalog.invalidateCache()
        MyVoiceCatalog.invalidateCache()
        OfflineModelCatalog.invalidateDownloadedCache()
        refreshTick++
    }

    LaunchedEffect(refreshTick, downloadStates, sherpaDownloadStates, pocketDownloadState) {
        val snapshot = withContext(Dispatchers.IO) {
            OfflineScreenSnapshot(
                installedPiper = SherpaVoiceCatalog.installedVoiceIds(context),
                pocketInstalled = MyVoiceCatalog.isPocketModelInstalled(context),
                myVoiceMetadata = MyVoiceCatalog.loadMetadata(context),
                hardwareSpecs = OfflineModelCatalog.readDeviceSpecs(context),
                downloadedGguf = OfflineModelCatalog.downloadedModelIds(context),
                visionInstalled = OfflineModelCatalog.isVisionInstalled(context),
                ocrInstalledLangs = OfflineModelCatalog.installedOcrLangCodes(context),
                installedVosk = VoskCatalog.installedModelIds(context),
                installedTinyAsr = TinyAsrCatalog.installedModelIds(context),
                sileroVadInstalled = TinyAsrCatalog.isSileroVadInstalled(context),
            )
        }
        installedPiper = snapshot.installedPiper
        pocketInstalled = snapshot.pocketInstalled
        myVoiceMetadata = snapshot.myVoiceMetadata
        hardwareSpecs = snapshot.hardwareSpecs
        downloadedGguf = snapshot.downloadedGguf
        visionInstalled = snapshot.visionInstalled
        ocrInstalledLangs = snapshot.ocrInstalledLangs
        installedVosk = snapshot.installedVosk
        installedTinyAsr = snapshot.installedTinyAsr
        sileroVadInstalled = snapshot.sileroVadInstalled

        val active = VoiceOutputStore.current(context).activeVoiceId
        if (active == VoiceOutputStore.MY_VOICE_ID &&
            !(snapshot.pocketInstalled && snapshot.myVoiceMetadata.hasSavedRecording && snapshot.myVoiceMetadata.consentAccepted)
        ) {
            VoiceOutputStore.selectOfflineVoice(context, null)
        } else if (active != null && active != VoiceOutputStore.MY_VOICE_ID && !snapshot.installedPiper.contains(active)) {
            VoiceOutputStore.selectOfflineVoice(context, null)
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == OfflineModeTab.MODELS && !refreshingCatalog && offlineSettings.lastCatalogRefreshMs == 0L) {
            refreshingCatalog = true
            val res = HuggingFaceCatalogClient.fetchApprovedMetadata()
            refreshingCatalog = false
            res.onSuccess { map ->
                OfflineModeStore.saveHfMetadata(context, map)
                catalogMessage = "Synced ${map.size} files from Hugging Face."
                refreshTick++
            }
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
                            color = if (active) StarlightWhite else StarlightMuted,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(
                    horizontal = 20.dp,
                    vertical = if (selectedTab == OfflineModeTab.SPEECH) 8.dp else 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    if (selectedTab == OfflineModeTab.SPEECH) 8.dp else 14.dp,
                ),
            ) {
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
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(RoundedCornerShape(11.dp))
                                                .background(HorizonCyan.copy(alpha = 0.16f))
                                                .border(1.dp, HorizonCyan.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                                        ) {
                                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(20.dp))
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${hardwareSpecs.ramLabel()} · ${hardwareSpecs.storageLabel()}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = StarlightWhite,
                                            )
                                            Text(
                                                text = if (hardwareSpecs.isArm64) {
                                                    "arm64-v8a ready · Showing all ${visibleBrainModels.size} models (Recommended first)"
                                                } else {
                                                    "ABI ${hardwareSpecs.primaryAbi} · Showing all ${visibleBrainModels.size} models"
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

                        val modelsQuery = if (modelsExpanded) modelsSearchQuery.trim() else ""
                        val filteredBrainModels = if (modelsQuery.isBlank()) {
                            visibleBrainModels
                        } else {
                            visibleBrainModels.filter { spec ->
                                spec.displayName.contains(modelsQuery, ignoreCase = true) ||
                                    spec.shortName.contains(modelsQuery, ignoreCase = true) ||
                                    spec.expectedAbility.contains(modelsQuery, ignoreCase = true) ||
                                    spec.ramTierLabel.contains(modelsQuery, ignoreCase = true) ||
                                    spec.license.contains(modelsQuery, ignoreCase = true) ||
                                    spec.repoId.contains(modelsQuery, ignoreCase = true)
                            }
                        }
                        val displayedBrainModels = if (modelsExpanded) {
                            filteredBrainModels
                        } else {
                            val pinned = visibleBrainModels.filter { spec ->
                                spec.id in downloadedGguf ||
                                    spec.id == recommendedModelId ||
                                    spec.family == OfflineModelFamily.SARVAM ||
                                    downloadStates["${OfflineDownloadKind.GGUF.wire}:${spec.id}"]?.status in setOf(
                                        OfflineDownloadStatus.QUEUED,
                                        OfflineDownloadStatus.DOWNLOADING,
                                        OfflineDownloadStatus.VERIFYING,
                                    )
                            }
                            (pinned + visibleBrainModels).distinctBy { it.id }.take(3)
                        }

                        item(key = "gguf_header") {
                            NeonSectionHeader(
                                title = "ALL HUGGING FACE MODELS (${filteredBrainModels.size})",
                                accent = SignalEmerald,
                            )
                        }

                        if (modelsExpanded && visibleBrainModels.isNotEmpty()) {
                            item(key = "offline_models_search") {
                                OfflineSectionSearchBar(
                                    query = modelsSearchQuery,
                                    onQueryChange = { modelsSearchQuery = it },
                                    placeholder = "Search models, Hindi, RAM tier…",
                                    accent = SignalEmerald,
                                    testTag = "offline_models_search_input",
                                )
                            }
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
                        } else if (filteredBrainModels.isEmpty()) {
                            item(key = "no_search_models") {
                                NeonGlassCard(cornerRadius = 18.dp, accent = NeonBlue, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "No matching models for \"$modelsQuery\".",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        } else {
                            items(displayedBrainModels, key = { it.id }) { spec ->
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

                        if (visibleBrainModels.isNotEmpty() && (displayedBrainModels.size < visibleBrainModels.size || modelsExpanded)) {
                            item(key = "offline_models_view_more") {
                                ViewMoreToggleButton(
                                    expanded = modelsExpanded,
                                    totalCount = visibleBrainModels.size,
                                    accent = HorizonCyan,
                                    onClick = {
                                        if (modelsExpanded) modelsSearchQuery = ""
                                        modelsExpanded = !modelsExpanded
                                    },
                                    testTag = "offline_models_view_more_button",
                                    modifier = Modifier.fillMaxWidth(),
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

                    OfflineModeTab.SPEECH -> {
                        item(key = "speech_io_switcher") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                OfflineSpeechSubTab.entries.forEach { sub ->
                                    val active = selectedSpeechSubTab == sub
                                    val accent = if (sub == OfflineSpeechSubTab.INPUT) AuroraIndigo else SignalEmerald
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(accent.copy(alpha = if (active) 0.22f else 0.08f))
                                            .border(
                                                width = if (active) 1.5.dp else 1.dp,
                                                color = accent.copy(alpha = if (active) 0.85f else 0.30f),
                                                shape = RoundedCornerShape(14.dp),
                                            )
                                            .clickable { selectedSpeechSubTab = sub }
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                            .testTag("offline_speech_subtab_${sub.name.lowercase()}"),
                                    ) {
                                        Text(
                                            text = sub.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) StarlightWhite else StarlightMuted,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        if (selectedSpeechSubTab == OfflineSpeechSubTab.INPUT) {
                            val tinyAsrPacks = TinyAsrCatalog.allPacks()
                            val tinyAsrQuery = if (tinyAsrExpanded) tinyAsrSearchQuery.trim() else ""
                            val filteredTinyAsrPacks = if (tinyAsrQuery.isBlank()) {
                                tinyAsrPacks
                            } else {
                                tinyAsrPacks.filter { spec ->
                                    spec.displayName.contains(tinyAsrQuery, ignoreCase = true) ||
                                        spec.languageLabel.contains(tinyAsrQuery, ignoreCase = true) ||
                                        spec.languageCodes.any { it.contains(tinyAsrQuery, ignoreCase = true) }
                                }
                            }
                            val activeTinyAsrId = offlineSettings.activeTinyAsrModelId ?: installedTinyAsr.firstOrNull()
                            val displayedTinyAsrPacks = if (tinyAsrExpanded) {
                                filteredTinyAsrPacks
                            } else {
                                val pinned = tinyAsrPacks.filter { spec ->
                                    spec.id in installedTinyAsr ||
                                        spec.id == activeTinyAsrId ||
                                        spec.id == TinyAsrCatalog.MODEL_ID_HI_MR_UR ||
                                        spec.id == TinyAsrCatalog.MODEL_ID_EN_RU_UK ||
                                        downloadStates["${OfflineDownloadKind.TINYASR.wire}:${spec.id}"]?.status in setOf(
                                            OfflineDownloadStatus.QUEUED,
                                            OfflineDownloadStatus.DOWNLOADING,
                                            OfflineDownloadStatus.EXTRACTING,
                                        )
                                }
                                (pinned + tinyAsrPacks).distinctBy { it.id }.take(3)
                            }

                            item(key = "tinyasr_header") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        NeonSectionHeader(
                                            title = stringResource(R.string.section_tinyasr_input) + " (${filteredTinyAsrPacks.size})",
                                            accent = HorizonCyan,
                                        )
                                    }
                                    NeonGlassOutlinedButton(
                                        onClick = {
                                            if (!refreshingTinyAsrCatalog) {
                                                refreshingTinyAsrCatalog = true
                                                scope.launch {
                                                    val res = withContext(Dispatchers.IO) { TinyAsrCatalog.refreshRemoteCatalog() }
                                                    refreshingTinyAsrCatalog = false
                                                    tinyAsrCatalogMessage = res.fold(
                                                        onSuccess = { list -> "Synced ${list.size} TinyASR language packs." },
                                                        onFailure = { err -> err.message ?: "TinyASR catalog refresh failed." },
                                                    )
                                                    refreshTick++
                                                }
                                            }
                                        },
                                        accent = HorizonCyan,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("offline_tinyasr_refresh_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Refresh TinyASR language packs",
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (refreshingTinyAsrCatalog) "Syncing…" else "Refresh")
                                    }
                                }
                            }

                            tinyAsrCatalogMessage?.let { msg ->
                                item(key = "tinyasr_catalog_message") {
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HorizonCyan,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                }
                            }

                            item(key = "tinyasr_silero_vad") {
                                val vadSpec = TinyAsrCatalog.SILERO_VAD_SPEC
                                TinyAsrModelCard(
                                    spec = vadSpec,
                                    isInstalled = sileroVadInstalled,
                                    isSelected = sileroVadInstalled,
                                    partialBytes = TinyAsrCatalog.partialBytes(context, vadSpec.id),
                                    downloadState = downloadStates["${OfflineDownloadKind.TINYASR.wire}:${vadSpec.id}"],
                                    onDownload = { OfflineDownloadManager.enqueue(context, OfflineDownloadKind.TINYASR, vadSpec.id) },
                                    onPause = { OfflineDownloadManager.pauseOrCancel(context, OfflineDownloadKind.TINYASR, vadSpec.id) },
                                    onDiscardPartial = {
                                        OfflineDownloadManager.cancelAndDiscard(context, OfflineDownloadKind.TINYASR, vadSpec.id)
                                        refreshTick++
                                    },
                                    onSelect = {
                                        OfflineModeStore.setUseTinyAsrOffline(context, true)
                                        refreshTick++
                                    },
                                    onDelete = {
                                        TinyAsrCatalog.deleteModel(context, vadSpec.id)
                                        refreshTick++
                                    },
                                )
                            }

                            if (tinyAsrExpanded) {
                                item(key = "offline_tinyasr_search") {
                                    OfflineSectionSearchBar(
                                        query = tinyAsrSearchQuery,
                                        onQueryChange = { tinyAsrSearchQuery = it },
                                        placeholder = "Search TinyASR packs…",
                                        accent = HorizonCyan,
                                        testTag = "offline_tinyasr_search_input",
                                    )
                                }
                            }

                            items(displayedTinyAsrPacks, key = { "tinyasr_${it.id}" }) { spec ->
                                val installed = spec.id in installedTinyAsr
                                val selected = offlineSettings.useTinyAsrOffline && activeTinyAsrId == spec.id
                                TinyAsrModelCard(
                                    spec = spec,
                                    isInstalled = installed,
                                    isSelected = selected,
                                    partialBytes = TinyAsrCatalog.partialBytes(context, spec.id),
                                    downloadState = downloadStates["${OfflineDownloadKind.TINYASR.wire}:${spec.id}"],
                                    onDownload = { OfflineDownloadManager.enqueue(context, OfflineDownloadKind.TINYASR, spec.id) },
                                    onPause = { OfflineDownloadManager.pauseOrCancel(context, OfflineDownloadKind.TINYASR, spec.id) },
                                    onDiscardPartial = {
                                        OfflineDownloadManager.cancelAndDiscard(context, OfflineDownloadKind.TINYASR, spec.id)
                                        refreshTick++
                                    },
                                    onSelect = {
                                        OfflineModeStore.selectTinyAsrModel(context, spec.id)
                                        OfflineModeStore.setUseTinyAsrOffline(context, true)
                                        refreshTick++
                                    },
                                    onDelete = {
                                        TinyAsrCatalog.deleteModel(context, spec.id)
                                        refreshTick++
                                    },
                                )
                            }

                            if (displayedTinyAsrPacks.size < tinyAsrPacks.size || tinyAsrExpanded) {
                                item(key = "offline_tinyasr_view_more") {
                                    ViewMoreToggleButton(
                                        expanded = tinyAsrExpanded,
                                        totalCount = tinyAsrPacks.size,
                                        accent = HorizonCyan,
                                        onClick = {
                                            if (tinyAsrExpanded) tinyAsrSearchQuery = ""
                                            tinyAsrExpanded = !tinyAsrExpanded
                                        },
                                        testTag = "offline_tinyasr_view_more_button",
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            val voskQuery = if (voskExpanded) voskSearchQuery.trim() else ""
                            val filteredVoskModels = if (voskQuery.isBlank()) {
                                VoskCatalog.SUPPORTED_MODELS
                            } else {
                                VoskCatalog.SUPPORTED_MODELS.filter { spec ->
                                    spec.displayName.contains(voskQuery, ignoreCase = true) ||
                                        spec.languageLabel.contains(voskQuery, ignoreCase = true) ||
                                        spec.languageCode.contains(voskQuery, ignoreCase = true)
                                }
                            }
                            val displayedVoskModels = if (voskExpanded) {
                                filteredVoskModels
                            } else {
                                val activeVoskId = offlineSettings.activeVoskModelId ?: installedVosk.firstOrNull()
                                val pinned = VoskCatalog.SUPPORTED_MODELS.filter { spec ->
                                    spec.id in installedVosk ||
                                        spec.id == activeVoskId ||
                                        spec.id == VoskCatalog.MODEL_ID_HI ||
                                        spec.id == VoskCatalog.MODEL_ID_EN_IN ||
                                        downloadStates["${OfflineDownloadKind.VOSK.wire}:${spec.id}"]?.status in setOf(
                                            OfflineDownloadStatus.QUEUED,
                                            OfflineDownloadStatus.DOWNLOADING,
                                            OfflineDownloadStatus.EXTRACTING,
                                        )
                                }
                                (pinned + VoskCatalog.SUPPORTED_MODELS).distinctBy { it.id }.take(4)
                            }

                            item(key = "vosk_header") {
                                NeonSectionHeader(
                                    title = stringResource(R.string.section_speech_input_offline) + " (${filteredVoskModels.size} LANGUAGES)",
                                    accent = AuroraIndigo,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }

                            if (voskExpanded) {
                                item(key = "offline_vosk_search") {
                                    OfflineSectionSearchBar(
                                        query = voskSearchQuery,
                                        onQueryChange = { voskSearchQuery = it },
                                        placeholder = "Search languages…",
                                        accent = AuroraIndigo,
                                        testTag = "offline_vosk_search_input",
                                    )
                                }
                            }

                            if (filteredVoskModels.isEmpty()) {
                                item(key = "no_search_vosk") {
                                    NeonGlassCard(cornerRadius = 18.dp, accent = NeonBlue, modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "No matching voice input languages for \"$voskQuery\".",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                            modifier = Modifier.padding(16.dp),
                                        )
                                    }
                                }
                            } else {
                                items(displayedVoskModels, key = { it.id }) { spec ->
                                    val installed = spec.id in installedVosk
                                    val selected = !offlineSettings.useTinyAsrOffline &&
                                        (offlineSettings.activeVoskModelId ?: installedVosk.firstOrNull()) == spec.id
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

                            if (displayedVoskModels.size < VoskCatalog.SUPPORTED_MODELS.size || voskExpanded) {
                                item(key = "offline_vosk_view_more") {
                                    ViewMoreToggleButton(
                                        expanded = voskExpanded,
                                        totalCount = VoskCatalog.SUPPORTED_MODELS.size,
                                        accent = AuroraIndigo,
                                        onClick = {
                                            if (voskExpanded) voskSearchQuery = ""
                                            voskExpanded = !voskExpanded
                                        },
                                        testTag = "offline_vosk_view_more_button",
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        } else {
                            val indianQuery = if (indianVoicesExpanded) indianVoicesSearchQuery.trim() else ""
                            val filteredIndianVoices = if (indianQuery.isBlank()) {
                                SherpaVoiceCatalog.INDIAN_VOICES
                            } else {
                                SherpaVoiceCatalog.INDIAN_VOICES.filter { spec ->
                                    spec.displayName.contains(indianQuery, ignoreCase = true) ||
                                        spec.accentTag.contains(indianQuery, ignoreCase = true) ||
                                        spec.languageLabel.contains(indianQuery, ignoreCase = true)
                                }
                            }
                            val globalQuery = if (globalVoicesExpanded) globalVoicesSearchQuery.trim() else ""
                            val filteredGlobalVoices = if (globalQuery.isBlank()) {
                                SherpaVoiceCatalog.GLOBAL_VOICES
                            } else {
                                SherpaVoiceCatalog.GLOBAL_VOICES.filter { spec ->
                                    spec.displayName.contains(globalQuery, ignoreCase = true) ||
                                        spec.accentTag.contains(globalQuery, ignoreCase = true) ||
                                        spec.languageLabel.contains(globalQuery, ignoreCase = true)
                                }
                            }

                            item(key = "offline_voices_header") {
                                NeonSectionHeader(
                                    title = stringResource(R.string.section_speech_output_offline) + " (${installedPiper.size}/${SherpaVoiceCatalog.SUPPORTED_VOICES.size})",
                                    accent = SignalEmerald,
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

                            if (SherpaVoiceCatalog.INDIAN_VOICES.isNotEmpty()) {
                                item(key = "indian_voices_header") {
                                    NeonSectionHeader(title = "INDIAN VOICES (${filteredIndianVoices.size})", accent = SignalAmber)
                                }

                                if (indianVoicesExpanded) {
                                    item(key = "offline_indian_voices_search") {
                                        OfflineSectionSearchBar(
                                            query = indianVoicesSearchQuery,
                                            onQueryChange = { indianVoicesSearchQuery = it },
                                            placeholder = "Search Indian voices…",
                                            accent = SignalAmber,
                                            testTag = "offline_indian_voices_search_input",
                                        )
                                    }
                                }

                                val displayedIndianVoices = if (indianVoicesExpanded) {
                                    filteredIndianVoices
                                } else {
                                    val pinned = SherpaVoiceCatalog.INDIAN_VOICES.filter { spec ->
                                        installedPiper.contains(spec.id) ||
                                            voiceSettings.activeVoiceId == spec.id ||
                                            sherpaDownloadStates[spec.id]?.status in setOf(
                                                VoiceDownloadStatus.QUEUED,
                                                VoiceDownloadStatus.DOWNLOADING,
                                                VoiceDownloadStatus.EXTRACTING,
                                            )
                                    }
                                    (pinned + SherpaVoiceCatalog.INDIAN_VOICES).distinctBy { it.id }.take(3)
                                }

                                if (filteredIndianVoices.isEmpty()) {
                                    item(key = "no_search_indian_voices") {
                                        NeonGlassCard(cornerRadius = 18.dp, accent = NeonBlue, modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                text = "No matching Indian voices for \"$indianQuery\".",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightMuted,
                                                modifier = Modifier.padding(16.dp),
                                            )
                                        }
                                    }
                                } else {
                                    items(
                                        items = displayedIndianVoices,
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
                                }

                                if (displayedIndianVoices.size < SherpaVoiceCatalog.INDIAN_VOICES.size || indianVoicesExpanded) {
                                    item(key = "offline_indian_voices_view_more") {
                                        ViewMoreToggleButton(
                                            expanded = indianVoicesExpanded,
                                            totalCount = SherpaVoiceCatalog.INDIAN_VOICES.size,
                                            accent = SignalAmber,
                                            onClick = {
                                                if (indianVoicesExpanded) indianVoicesSearchQuery = ""
                                                indianVoicesExpanded = !indianVoicesExpanded
                                            },
                                            testTag = "offline_indian_voices_view_more_button",
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }

                            if (SherpaVoiceCatalog.GLOBAL_VOICES.isNotEmpty()) {
                                item(key = "global_voices_header") {
                                    NeonSectionHeader(title = "GLOBAL VOICES (${filteredGlobalVoices.size})", accent = SignalEmerald)
                                }

                                if (globalVoicesExpanded) {
                                    item(key = "offline_global_voices_search") {
                                        OfflineSectionSearchBar(
                                            query = globalVoicesSearchQuery,
                                            onQueryChange = { globalVoicesSearchQuery = it },
                                            placeholder = "Search English & global voices…",
                                            accent = SignalEmerald,
                                            testTag = "offline_voices_search_input",
                                        )
                                    }
                                }

                                val visibleGlobalVoices = if (globalVoicesExpanded) {
                                    filteredGlobalVoices
                                } else {
                                    val pinned = SherpaVoiceCatalog.GLOBAL_VOICES.filter { spec ->
                                        installedPiper.contains(spec.id) ||
                                            voiceSettings.activeVoiceId == spec.id ||
                                            sherpaDownloadStates[spec.id]?.status in setOf(
                                                VoiceDownloadStatus.QUEUED,
                                                VoiceDownloadStatus.DOWNLOADING,
                                                VoiceDownloadStatus.EXTRACTING,
                                            )
                                    }
                                    (pinned + SherpaVoiceCatalog.GLOBAL_VOICES).distinctBy { it.id }.take(3)
                                }

                                if (filteredGlobalVoices.isEmpty()) {
                                    item(key = "no_search_global_voices") {
                                        NeonGlassCard(cornerRadius = 18.dp, accent = NeonBlue, modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                text = "No matching English voices for \"$globalQuery\".",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightMuted,
                                                modifier = Modifier.padding(16.dp),
                                            )
                                        }
                                    }
                                } else {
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
                                }

                                if (visibleGlobalVoices.size < SherpaVoiceCatalog.GLOBAL_VOICES.size || globalVoicesExpanded) {
                                    item(key = "offline_voices_view_more") {
                                        ViewMoreToggleButton(
                                            expanded = globalVoicesExpanded,
                                            totalCount = SherpaVoiceCatalog.GLOBAL_VOICES.size,
                                            accent = SignalEmerald,
                                            onClick = {
                                                if (globalVoicesExpanded) globalVoicesSearchQuery = ""
                                                globalVoicesExpanded = !globalVoicesExpanded
                                            },
                                            testTag = "offline_voices_view_more_button",
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OfflineModeTab.CONTROL -> {
                        item(key = "offline_permissions_card") {
                            NeonGlassCard(
                                cornerRadius = 20.dp,
                                accent = if (permissionsCompleted == permissionsTotal) SignalEmerald else HorizonCyan,
                                onClick = onOpenPermissions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("offline_control_permissions_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    val permAccent = if (permissionsCompleted == permissionsTotal) SignalEmerald else SignalAmber
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(permAccent.copy(alpha = 0.18f)),
                                    ) {
                                        Icon(Icons.Rounded.AccessibilityNew, contentDescription = "Permissions", tint = permAccent, modifier = Modifier.size(20.dp))
                                    }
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
                                cornerRadius = 20.dp,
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
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(SignalEmerald.copy(alpha = 0.16f))
                                                .border(1.dp, SignalEmerald.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                                        ) {
                                            Icon(Icons.Rounded.Shield, contentDescription = "Safety", tint = SignalEmerald, modifier = Modifier.size(19.dp))
                                        }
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

@Composable
private fun OfflineSectionSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    accent: androidx.compose.ui.graphics.Color,
    testTag: String,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = StarlightMuted,
                maxLines = 1,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Search",
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.testTag("${testTag}_clear"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = StarlightMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = accent,
            unfocusedBorderColor = accent.copy(alpha = 0.35f),
            focusedContainerColor = DeepSpace.copy(alpha = 0.80f),
            unfocusedContainerColor = DeepSpace.copy(alpha = 0.62f),
            focusedTextColor = StarlightWhite,
            unfocusedTextColor = StarlightWhite,
            cursorColor = accent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    )
}
