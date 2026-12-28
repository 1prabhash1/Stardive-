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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.core.offline.OfflineActionLogStore
import com.example.core.offline.OfflineDownloadKind
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.OfflineModeStore
import com.example.core.offline.OfflineModelCatalog
import com.example.core.offline.OfflineReadinessChecker
import com.example.core.offline.VoskCatalog
import com.example.speech.MyVoiceCatalog
import com.example.speech.SherpaVoiceCatalog
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassIconButton
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

enum class OfflineModeTab(val label: String) {
    MODELS("Models"),
    SPEECH("Speech"),
    CONTROL("Control"),
    READINESS("Checks"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfflineModeScreen(
    initialTab: OfflineModeTab = OfflineModeTab.MODELS,
    onOpenVoiceOutput: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val offlineSettings by OfflineModeStore.state.collectAsState()
    val downloadStates by remember(context) {
        OfflineDownloadManager.observeStates(context)
    }.collectAsState(initial = emptyMap())
    val logEntries by OfflineActionLogStore.entries.collectAsState()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hardwareSpecs = remember(context, refreshTick) {
        OfflineModelCatalog.readDeviceSpecs(context)
    }
    val recommendedModelId = remember(hardwareSpecs.totalRamGb) {
        OfflineModelCatalog.recommendModelId(hardwareSpecs.totalRamGb)
    }
    val downloadedGguf = remember(context, refreshTick, downloadStates) {
        OfflineModelCatalog.downloadedModelIds(context)
    }
    val installedVosk = remember(context, refreshTick, downloadStates) {
        VoskCatalog.installedModelIds(context)
    }
    val installedPiper = remember(context, refreshTick) {
        SherpaVoiceCatalog.installedVoiceIds(context)
    }
    val myVoiceReady = remember(context, refreshTick) {
        MyVoiceCatalog.isReadyToSpeak(context)
    }
    val readinessReport = remember(context, refreshTick, downloadStates, offlineSettings) {
        OfflineReadinessChecker.check(context)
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

            // Tab selector strip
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
                // Always-visible Privacy & Wi-Fi download bar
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(14.dp),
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
                                                "arm64-v8a ready · Local llama.cpp GGUF"
                                            } else {
                                                "ABI ${hardwareSpecs.primaryAbi} · Local llama.cpp needs arm64-v8a"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (hardwareSpecs.isArm64) SignalEmerald else SignalAmber,
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "gguf_header") {
                            NeonSectionHeader(
                                title = "OFFLINE AI MODELS (GGUF)",
                                accent = SignalEmerald,
                            )
                        }

                        items(OfflineModelCatalog.SUPPORTED_MODELS, key = { it.id }) { spec ->
                            val isDownloaded = spec.id in downloadedGguf
                            val isSelected = (offlineSettings.selectedModelId ?: downloadedGguf.firstOrNull()) == spec.id
                            val partialBytes = OfflineModelCatalog.partialBytes(context, spec.id)
                            GgufModelCard(
                                spec = spec,
                                isRecommended = spec.id == recommendedModelId,
                                isDownloaded = isDownloaded,
                                isSelected = isSelected,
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
                                onDelete = {
                                    OfflineModelCatalog.deleteModel(context, spec.id)
                                    refreshTick++
                                },
                            )
                        }
                    }

                    OfflineModeTab.SPEECH -> {
                        item(key = "vosk_header") {
                            NeonSectionHeader(title = "SPEECH INPUT (VOSK)", accent = AuroraIndigo)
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

                        item(key = "voice_output_link") {
                            NeonSectionHeader(
                                title = "VOICE OUTPUT & MY VOICE",
                                accent = HorizonCyan,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            NeonGlassCard(
                                cornerRadius = 20.dp,
                                accent = HorizonCyan,
                                onClick = onOpenVoiceOutput,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("offline_open_voice_output_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(24.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Piper Neural Voices & My Voice",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = StarlightWhite,
                                        )
                                        Text(
                                            text = buildString {
                                                append("${installedPiper.size} Piper voice(s)")
                                                if (myVoiceReady) append(" · My Voice ready (EN)")
                                                append(" · Android offline fallback")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Open Voice Output",
                                        tint = StarlightMuted,
                                    )
                                }
                            }
                        }
                    }

                    OfflineModeTab.CONTROL -> {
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
                                        Icon(Icons.Rounded.Security, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(20.dp))
                                        Text(
                                            text = "Fixed Rules & Safety Guard",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = StarlightWhite,
                                        )
                                    }
                                    Text(
                                        text = "Fixed rules run locally first; the GGUF model handles everything else. Calls, sends, deletes, and payments always ask confirmation. Passwords & OTPs are never read or typed.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        listOf("Open app", "Call (confirm)", "Alarm", "Torch", "Volume", "Home", "Back", "Scroll", "Read screen", "Stop").forEach { chip ->
                                            NeonGlowBadge(text = chip, accent = HorizonCyan)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        NeonGlassOutlinedButton(
                                            onClick = onOpenAccessibilitySettings,
                                            accent = SignalEmerald,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("offline_control_a11y_button"),
                                        ) {
                                            Text("Accessibility")
                                        }
                                        NeonGlassOutlinedButton(
                                            onClick = onRequestMicPermission,
                                            accent = NeonBlue,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("offline_control_mic_button"),
                                        ) {
                                            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Microphone")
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

                    OfflineModeTab.READINESS -> {
                        item(key = "readiness_summary") {
                            ReadinessSummaryCard(
                                report = readinessReport,
                                onRunTest = { refreshTick++ },
                            )
                        }
                        item(key = "readiness_tip") {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = HorizonCyan,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(14.dp),
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Tip: Enable Airplane mode and tap Run Offline Check, then return Home and test \"Turn on torch\", \"Read screen\", and a short local question.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                            }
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
