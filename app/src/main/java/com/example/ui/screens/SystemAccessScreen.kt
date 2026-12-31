package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.memory.AssistantContextJournal
import com.example.core.memory.LongTermMemoryStore
import com.example.core.system.NotificationRuleAction
import com.example.core.system.NotificationRulesStore
import com.example.core.system.SafFileAccessStore
import com.example.core.system.SystemControlHelper
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SystemAccessScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val grantedFiles by SafFileAccessStore.entries.collectAsState()
    val notifConfig by NotificationRulesStore.config.collectAsState()
    val digest by NotificationRulesStore.digest.collectAsState()
    val memoryFacts by LongTermMemoryStore.facts.collectAsState()
    val usageInsights by LongTermMemoryStore.usageInsights.collectAsState()
    val journalEntries by AssistantContextJournal.entries.collectAsState()

    var deviceStatus by remember { mutableStateOf(SystemControlHelper.readDeviceStatus(context)) }
    var lastToggleFeedback by remember { mutableStateOf("") }
    var showAddRuleDialog by remember { mutableStateOf(false) }
    var showAddMemoryDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        SafFileAccessStore.load(context)
        NotificationRulesStore.load(context)
        LongTermMemoryStore.load(context)
        AssistantContextJournal.load(context)
        deviceStatus = SystemControlHelper.readDeviceStatus(context)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            SafFileAccessStore.grantFolder(context, uri)
            lastToggleFeedback = "Folder granted via system picker."
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            SafFileAccessStore.grantDocument(context, uri)
            lastToggleFeedback = "File granted via system picker."
        }
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.system_access_screen_title),
                subtitle = stringResource(R.string.system_access_screen_subtitle),
                onBack = onBack,
                backTestTag = "system_access_back_button",
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "local_status_note") {
                    NeonGlassCard(
                        cornerRadius = 16.dp,
                        accent = HorizonCyan,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(14.dp),
                        ) {
                            Text(
                                text = "Device: Battery ${if (deviceStatus.batteryPercent >= 0) "${deviceStatus.batteryPercent}%" else "—"} · Vol ${deviceStatus.mediaVolumePercent}% · Brightness ${deviceStatus.brightnessPercent}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = StarlightWhite,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(R.string.label_local_only_sync_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                            )
                            if (lastToggleFeedback.isNotBlank()) {
                                Text(
                                    text = lastToggleFeedback,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SignalEmerald,
                                )
                            }
                        }
                    }
                }

                // Quick System Controls
                item(key = "quick_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_quick_system_controls),
                            accent = HorizonCyan,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            QuickToggleChip(
                                icon = Icons.Rounded.Wifi,
                                label = "Wi-Fi",
                                active = deviceStatus.wifiConnected,
                                testTag = "quick_toggle_wifi",
                            ) {
                                val res = SystemControlHelper.executeToggle(context, "wifi")
                                lastToggleFeedback = res.optString("message")
                                deviceStatus = SystemControlHelper.readDeviceStatus(context)
                            }
                            QuickToggleChip(
                                icon = Icons.Rounded.Bluetooth,
                                label = "Bluetooth",
                                active = deviceStatus.bluetoothEnabled,
                                testTag = "quick_toggle_bluetooth",
                            ) {
                                val res = SystemControlHelper.executeToggle(context, "bluetooth")
                                lastToggleFeedback = res.optString("message")
                                deviceStatus = SystemControlHelper.readDeviceStatus(context)
                            }
                            QuickToggleChip(
                                icon = Icons.Rounded.DoNotDisturbOn,
                                label = "DND",
                                active = deviceStatus.dndEnabled,
                                testTag = "quick_toggle_dnd",
                            ) {
                                val res = SystemControlHelper.executeToggle(context, "dnd")
                                lastToggleFeedback = res.optString("message")
                                deviceStatus = SystemControlHelper.readDeviceStatus(context)
                            }
                            QuickToggleChip(
                                icon = Icons.Rounded.FlashlightOn,
                                label = "Torch",
                                active = false,
                                testTag = "quick_toggle_torch",
                            ) {
                                val res = SystemControlHelper.executeToggle(context, "flashlight")
                                lastToggleFeedback = res.optString("message")
                            }
                            QuickToggleChip(
                                icon = Icons.Rounded.VolumeUp,
                                label = "Volume",
                                active = deviceStatus.mediaVolumePercent > 0,
                                testTag = "quick_toggle_volume",
                            ) {
                                val res = SystemControlHelper.executeToggle(context, "volume", action = "panel")
                                lastToggleFeedback = res.optString("message")
                                deviceStatus = SystemControlHelper.readDeviceStatus(context)
                            }
                            QuickToggleChip(
                                icon = Icons.Rounded.BrightnessHigh,
                                label = "Display",
                                active = false,
                                testTag = "quick_toggle_display",
                            ) {
                                val res = SystemControlHelper.executeToggle(context, "display")
                                lastToggleFeedback = res.optString("message")
                            }
                        }
                    }
                }

                // SAF Files & Folders
                item(key = "saf_files") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_granted_files),
                            accent = NeonBlue,
                        )
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = NeonBlue,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(14.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.saf_privacy_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    NeonGlassOutlinedButton(
                                        onClick = { folderPicker.launch(null) },
                                        accent = HorizonCyan,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("grant_folder_button"),
                                    ) {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.action_grant_folder), maxLines = 1)
                                    }
                                    NeonGlassOutlinedButton(
                                        onClick = { filePicker.launch(arrayOf("text/*", "application/json", "application/xml")) },
                                        accent = NeonBlue,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("grant_file_button"),
                                    ) {
                                        Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.action_grant_file), maxLines = 1)
                                    }
                                }
                                if (grantedFiles.isEmpty()) {
                                    Text(
                                        text = "No folders or files granted yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                } else {
                                    grantedFiles.forEachIndexed { idx, entry ->
                                        if (idx > 0) NeonGlassDivider()
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(
                                                imageVector = if (entry.isTree) Icons.Rounded.FolderOpen else Icons.Rounded.Description,
                                                contentDescription = null,
                                                tint = HorizonCyan,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = entry.displayName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = StarlightWhite,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = if (entry.isTree) "Folder access" else "Single file access",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = StarlightMuted,
                                                )
                                            }
                                            IconButton(
                                                onClick = { SafFileAccessStore.revoke(context, entry.uriString) },
                                                modifier = Modifier.testTag("revoke_saf_$idx"),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Revoke ${entry.displayName}",
                                                    tint = SignalCrimson,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Proactive Notifications
                item(key = "proactive_notifications") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_proactive_notifications),
                            accent = SignalAmber,
                        )
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = if (notifConfig.enabled) SignalAmber else NeonBlue,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(14.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = SignalAmber,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Proactive triage & rules",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = StarlightWhite,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = stringResource(R.string.proactive_notif_note),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                        )
                                    }
                                    StardiveSliderSwitch(
                                        checked = notifConfig.enabled,
                                        onCheckedChange = { NotificationRulesStore.setEnabled(context, it) },
                                        checkedAccent = SignalAmber,
                                        modifier = Modifier.testTag("proactive_notif_switch"),
                                    )
                                }
                                NeonGlassOutlinedButton(
                                    onClick = { showAddRuleDialog = true },
                                    accent = SignalAmber,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("add_notif_rule_button"),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_add_rule))
                                }
                                if (notifConfig.rules.isNotEmpty()) {
                                    notifConfig.rules.forEachIndexed { idx, rule ->
                                        if (idx > 0) NeonGlassDivider()
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "\"${rule.keyword}\"" + if (rule.appFilter.isNotBlank()) " in ${rule.appFilter}" else "",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = StarlightWhite,
                                                )
                                            }
                                            NeonGlowBadge(
                                                text = rule.action.label,
                                                accent = when (rule.action) {
                                                    NotificationRuleAction.PRIORITY -> SignalEmerald
                                                    NotificationRuleAction.SNOOZE -> SignalAmber
                                                    NotificationRuleAction.MUTE_DISMISS -> SignalCrimson
                                                },
                                            )
                                            IconButton(onClick = { NotificationRulesStore.removeRule(context, rule.id) }) {
                                                Icon(
                                                    Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete rule ${rule.keyword}",
                                                    tint = SignalCrimson,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (digest.isNotEmpty()) {
                                    NeonGlassDivider()
                                    Text(
                                        text = "Recent digest (${digest.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = HorizonCyan,
                                    )
                                    digest.take(4).forEach { entry ->
                                        Text(
                                            text = "[${entry.triage}] ${entry.appName}: ${entry.sender} — ${entry.snippet.take(65)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Long-Term Memory
                item(key = "long_term_memory") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_long_term_memory),
                            accent = AuroraIndigo,
                        )
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = AuroraIndigo,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(14.dp),
                            ) {
                                NeonGlassOutlinedButton(
                                    onClick = { showAddMemoryDialog = true },
                                    accent = AuroraIndigo,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("add_memory_fact_button"),
                                ) {
                                    Icon(Icons.Rounded.Psychology, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_add_memory))
                                }
                                if (memoryFacts.isEmpty()) {
                                    Text(
                                        text = "No long-term facts saved yet. Tell the assistant \"remember that...\" or add one above.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                } else {
                                    memoryFacts.take(15).forEachIndexed { idx, fact ->
                                        if (idx > 0) NeonGlassDivider()
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = fact.key,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = StarlightWhite,
                                                )
                                                Text(
                                                    text = fact.value,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = StarlightMuted,
                                                )
                                            }
                                            IconButton(onClick = { LongTermMemoryStore.deleteFact(context, fact.id) }) {
                                                Icon(
                                                    Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete memory ${fact.key}",
                                                    tint = SignalCrimson,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Adaptive Usage Patterns
                item(key = "usage_insights") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_usage_insights),
                            accent = SignalEmerald,
                        )
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = SignalEmerald,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(14.dp),
                            ) {
                                if (usageInsights.isEmpty()) {
                                    Text(
                                        text = "Usage patterns build automatically as you run commands across morning, afternoon, evening, and night.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                } else {
                                    usageInsights.take(8).forEach { insight ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Insights,
                                                contentDescription = null,
                                                tint = SignalEmerald,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = insight.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = StarlightWhite,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            NeonGlowBadge(
                                                text = "${insight.count}x · ${insight.timeBucket}",
                                                accent = SignalEmerald,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Action Journal
                item(key = "action_journal") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            NeonSectionHeader(
                                title = stringResource(R.string.section_action_journal),
                                accent = HorizonCyan,
                            )
                            if (journalEntries.isNotEmpty()) {
                                TextButton(
                                    onClick = { AssistantContextJournal.clear(context) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("clear_action_journal_button"),
                                ) {
                                    Text(stringResource(R.string.action_clear_journal), color = SignalCrimson)
                                }
                            }
                        }
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = HorizonCyan,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(14.dp),
                            ) {
                                if (journalEntries.isEmpty()) {
                                    Text(
                                        text = "Recent actions and exchanges appear here so the AI never forgets what it did earlier.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                } else {
                                    journalEntries.asReversed().take(20).forEach { entry ->
                                        val tint = when (entry.kind) {
                                            "USER" -> HorizonCyan
                                            "ASSISTANT" -> SignalEmerald
                                            else -> AuroraIndigo
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(
                                                Icons.Rounded.History,
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = "[${timeFmt.format(Date(entry.timestampMs))}] ${entry.label}: ${entry.detail}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightWhite,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddRuleDialog) {
        var keyword by remember { mutableStateOf("") }
        var appFilter by remember { mutableStateOf("") }
        var selectedAction by remember { mutableStateOf(NotificationRuleAction.PRIORITY) }
        AlertDialog(
            onDismissRequest = { showAddRuleDialog = false },
            title = { Text("Add notification rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("Keyword or sender") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = appFilter,
                        onValueChange = { appFilter = it },
                        label = { Text("App filter (optional)") },
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NotificationRuleAction.entries.forEach { action ->
                            val picked = selectedAction == action
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (picked) HorizonCyan.copy(alpha = 0.25f) else Color.Transparent)
                                    .border(1.dp, if (picked) HorizonCyan else StarlightMuted.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                    .clickable { selectedAction = action }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(action.label, style = MaterialTheme.typography.labelSmall, color = StarlightWhite)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        NotificationRulesStore.addRule(context, keyword, appFilter, selectedAction)
                        showAddRuleDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddRuleDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showAddMemoryDialog) {
        var key by remember { mutableStateOf("") }
        var value by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddMemoryDialog = false },
            title = { Text("Save long-term fact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text("Label (e.g. Home airport)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("Value") },
                        maxLines = 3,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        LongTermMemoryStore.saveFact(context, key, value)
                        showAddMemoryDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddMemoryDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun QuickToggleChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val accent = if (active) SignalEmerald else HorizonCyan
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = if (active) 0.22f else 0.12f))
            .border(1.dp, accent.copy(alpha = if (active) 0.7f else 0.35f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = StarlightWhite,
            maxLines = 1,
        )
    }
}
