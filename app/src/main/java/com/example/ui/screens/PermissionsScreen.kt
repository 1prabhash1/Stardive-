package com.example.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.wakeword.WakeTriggerMode
import com.example.ui.SessionUiState
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

const val TOTAL_PERMISSIONS_COUNT = 8

data class PermissionSummary(
    val completed: Int,
    val total: Int = TOTAL_PERMISSIONS_COUNT,
    val accessibility: Boolean,
    val microphone: Boolean,
    val overlay: Boolean,
    val mediaProjection: Boolean,
    val notificationAccess: Boolean,
    val clipboard: Boolean,
    val wakeWord: Boolean,
    val personalization: Boolean,
) {
    val fractionLabel: String get() = "$completed/$total"
    val allComplete: Boolean get() = completed == total
}

fun summarizePermissions(state: SessionUiState): PermissionSummary {
    val wakeReady = (state.wakeTriggerMode == WakeTriggerMode.NO_MIC_TRIGGERS && state.zeroMicModeSupported) ||
        (state.wakeWordEnabled && (state.wakeWordListening || state.wakeWordReady))
    val flags = listOf(
        state.accessibilityConnected,
        state.micPermissionGranted,
        state.overlayPermissionGranted,
        state.mediaProjectionReady,
        state.notificationAccessEnabled,
        state.clipboardPermissionEnabled,
        wakeReady,
        state.personalizationEnabled,
    )
    return PermissionSummary(
        completed = flags.count { it },
        total = TOTAL_PERMISSIONS_COUNT,
        accessibility = state.accessibilityConnected,
        microphone = state.micPermissionGranted,
        overlay = state.overlayPermissionGranted,
        mediaProjection = state.mediaProjectionReady,
        notificationAccess = state.notificationAccessEnabled,
        clipboard = state.clipboardPermissionEnabled,
        wakeWord = wakeReady,
        personalization = state.personalizationEnabled,
    )
}

/**
 * Dedicated Permissions & Control page shared by Online and Offline modes.
 * Shows ONLY the 8 required/optional permissions with Complete/Incomplete marks and live `X/8` progress.
 */
@Composable
fun PermissionsScreen(
    state: SessionUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onToggleMediaProjectionFallback: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onSetClipboardEnabled: (Boolean) -> Unit,
    onOpenWakeWord: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onOpenPersonalization: () -> Unit,
    onTogglePersonalization: (Boolean) -> Unit,
    onRequestBluetoothPermission: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    onRequestBatteryOptimization: () -> Unit = {},
    onGrantAllAiRuntimePermissions: () -> Unit = onRequestMicPermission,
    onBack: () -> Unit,
) {
    val summary = summarizePermissions(state)
    val accent = if (summary.allComplete) SignalEmerald else HorizonCyan

    val nextAction: Pair<String, () -> Unit>? = when {
        !summary.accessibility -> "Enable Accessibility Control" to onOpenAccessibilitySettings
        !summary.microphone -> "Allow Microphone" to onRequestMicPermission
        !summary.overlay -> "Enable Floating Stop Button" to onOpenOverlaySettings
        !summary.mediaProjection -> "Enable Fallback Screen Capture" to onToggleMediaProjectionFallback
        !summary.notificationAccess -> "Enable Notification Access" to onOpenNotificationAccessSettings
        !summary.clipboard -> "Enable Clipboard Access" to { onSetClipboardEnabled(true) }
        !summary.wakeWord -> "Set Up Wake Word" to onOpenWakeWord
        !summary.personalization -> "Enable Personalization" to { onTogglePersonalization(true) }
        else -> null
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.section_system),
                subtitle = "${summary.fractionLabel} complete",
                onBack = onBack,
                backTestTag = "permissions_back_button",
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "permissions_progress") {
                    NeonGlassCard(
                        cornerRadius = 22.dp,
                        accent = accent,
                        highlighted = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("permissions_progress_card"),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (summary.allComplete) "All permissions complete" else "Permissions checklist",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = StarlightWhite,
                                    )
                                    Text(
                                        text = if (summary.allComplete) {
                                            "Both Online and Offline control are fully ready."
                                        } else {
                                            "${summary.total - summary.completed} incomplete item(s) remaining."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                                NeonGlowBadge(
                                    text = summary.fractionLabel,
                                    accent = accent,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (summary.completed.toFloat() / summary.total.toFloat()).coerceIn(0f, 1f) },
                                color = accent,
                                trackColor = DeepSpace.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                            if (nextAction != null) {
                                NeonGlassOutlinedButton(
                                    onClick = nextAction.second,
                                    accent = SignalAmber,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("permissions_fix_next_button"),
                                ) {
                                    Text(
                                        text = "Next: ${nextAction.first}",
                                        color = StarlightWhite,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowForward,
                                        contentDescription = null,
                                        tint = SignalAmber,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "permissions_list") {
                    NeonGlassCard(
                        cornerRadius = 22.dp,
                        accent = accent,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            ChecklistNavRow(
                                icon = Icons.Rounded.AccessibilityNew,
                                title = "Accessibility Control",
                                subtitle = "Read screen, tap, type & scroll in any app",
                                complete = summary.accessibility,
                                onClick = onOpenAccessibilitySettings,
                                testTag = "perm_row_accessibility",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                            ChecklistNavRow(
                                icon = Icons.Rounded.Mic,
                                title = "Microphone",
                                subtitle = "Capture voice commands online & offline (TinyASR / Vosk)",
                                complete = summary.microphone,
                                onClick = onRequestMicPermission,
                                testTag = "perm_row_microphone",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                            ChecklistNavRow(
                                icon = Icons.Rounded.Layers,
                                title = "Floating Stop Button",
                                subtitle = "Overlay button & Hint rings over other apps",
                                complete = summary.overlay,
                                onClick = onOpenOverlaySettings,
                                testTag = "perm_row_overlay",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                            ChecklistToggleRow(
                                icon = Icons.Rounded.Screenshot,
                                title = "Fallback Screen Capture",
                                subtitle = "MediaProjection screen capture when needed",
                                complete = summary.mediaProjection,
                                checked = state.mediaProjectionReady,
                                onToggle = { wantOn ->
                                    if (wantOn != state.mediaProjectionReady) onToggleMediaProjectionFallback()
                                },
                                onRowClick = onToggleMediaProjectionFallback,
                                testTag = "perm_row_mediaprojection",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                            ChecklistNavRow(
                                icon = Icons.Rounded.NotificationsActive,
                                title = stringResource(R.string.label_notification_access),
                                subtitle = "Read & draft replies to incoming messages",
                                complete = summary.notificationAccess,
                                onClick = onOpenNotificationAccessSettings,
                                testTag = "perm_row_notification_access",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                            ChecklistToggleRow(
                                icon = Icons.Rounded.ContentPaste,
                                title = stringResource(R.string.label_clipboard_access),
                                subtitle = stringResource(R.string.desc_clipboard_access),
                                complete = summary.clipboard,
                                checked = state.clipboardPermissionEnabled,
                                onToggle = onSetClipboardEnabled,
                                onRowClick = { onSetClipboardEnabled(!state.clipboardPermissionEnabled) },
                                testTag = "perm_row_clipboard",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                            ChecklistToggleRow(
                                icon = Icons.Rounded.RecordVoiceOver,
                                title = stringResource(R.string.label_custom_wake_word),
                                subtitle = when {
                                    state.wakeTriggerMode == WakeTriggerMode.NO_MIC_TRIGGERS && state.zeroMicModeSupported ->
                                        "Zero-mic · Hey Google"
                                    state.wakeWordReady -> "Phrase \"${state.wakeWordPhrase}\""
                                    else -> "Tap to record wake phrase"
                                },
                                complete = summary.wakeWord,
                                checked = state.wakeWordEnabled && state.wakeTriggerMode == WakeTriggerMode.OFFLINE_MIC,
                                onToggle = { wantOn ->
                                    if (wantOn && !state.wakeWordReady) onOpenWakeWord()
                                    else onToggleWakeWord(wantOn)
                                },
                                onRowClick = onOpenWakeWord,
                                testTag = "perm_row_wake_word",
                            )
                            NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                            ChecklistToggleRow(
                                icon = Icons.Rounded.Person,
                                title = stringResource(R.string.label_personalization),
                                subtitle = if (state.personalizationCount > 0) {
                                    "${state.personalizationCount} saved detail(s) locally"
                                } else {
                                    "Save name & preferences locally"
                                },
                                complete = summary.personalization,
                                checked = state.personalizationEnabled,
                                onToggle = onTogglePersonalization,
                                onRowClick = onOpenPersonalization,
                                testTag = "perm_row_personalization",
                            )
                        }
                    }
                }

                item(key = "system_automation_access") {
                    val ctx = LocalContext.current
                    val nm = ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                    val dndGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        runCatching { nm?.isNotificationPolicyAccessGranted == true }.getOrDefault(false)
                    } else true
                    val writeSettingsGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        runCatching { android.provider.Settings.System.canWrite(ctx) }.getOrDefault(false)
                    } else true
                    val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                    val batteryUnrestricted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        runCatching { pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true }.getOrDefault(false)
                    } else true
                    val btConnectGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_CONNECT) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED &&
                            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_SCAN) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                    } else true
                    val notifPostGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                    } else true
                    val phoneStateGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                        ctx,
                        android.Manifest.permission.READ_PHONE_STATE,
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    val allRuntimeGranted = summary.microphone && btConnectGranted && notifPostGranted && phoneStateGranted

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.label_system_automation_access),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = HorizonCyan,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                        if (!allRuntimeGranted) {
                            NeonGlassOutlinedButton(
                                onClick = onGrantAllAiRuntimePermissions,
                                accent = HorizonCyan,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("permissions_grant_all_runtime_button"),
                            ) {
                                Text(
                                    text = "Grant AI Runtime Permissions (Mic, Bluetooth, Alerts, Phone)",
                                    color = StarlightWhite,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        NeonGlassCard(
                            cornerRadius = 22.dp,
                            accent = HorizonCyan,
                            glowEnabled = false,
                            modifier = Modifier.fillMaxWidth().testTag("permissions_system_automation_card"),
                        ) {
                            Column {
                                ChecklistNavRow(
                                    icon = Icons.Rounded.DoNotDisturbOn,
                                    title = "Do Not Disturb Control",
                                    subtitle = "Let the assistant toggle DND mode",
                                    complete = dndGranted,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    },
                                    testTag = "perm_row_dnd",
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                                ChecklistNavRow(
                                    icon = Icons.Rounded.Settings,
                                    title = "Modify System Settings",
                                    subtitle = "Adjust screen brightness and ringtone settings",
                                    complete = writeSettingsGranted,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    },
                                    testTag = "perm_row_write_settings",
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                                ChecklistNavRow(
                                    icon = Icons.Rounded.Schedule,
                                    title = "Exact Alarms & Cron Jobs",
                                    subtitle = "Run scheduled & cron tasks on time",
                                    complete = state.exactAlarmPermitted,
                                    onClick = {
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                                            runCatching {
                                                ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }
                                        }
                                    },
                                    testTag = "perm_row_exact_alarm",
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                                ChecklistNavRow(
                                    icon = Icons.Rounded.Bluetooth,
                                    title = "Bluetooth Connect & Scan",
                                    subtitle = "Inspect & manage Bluetooth audio and devices",
                                    complete = btConnectGranted,
                                    onClick = onRequestBluetoothPermission,
                                    testTag = "perm_row_bluetooth",
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                                ChecklistNavRow(
                                    icon = Icons.Rounded.NotificationsActive,
                                    title = "Post Reminders & Alerts",
                                    subtitle = "Show floating AI alerts & scheduled task results",
                                    complete = notifPostGranted,
                                    onClick = onRequestNotificationPermission,
                                    testTag = "perm_row_post_notifications",
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 60.dp))
                                ChecklistNavRow(
                                    icon = Icons.Rounded.BatteryChargingFull,
                                    title = "Background Battery Exemption",
                                    subtitle = "Keep scheduled tasks & watchers reliable",
                                    complete = batteryUnrestricted,
                                    onClick = onRequestBatteryOptimization,
                                    testTag = "perm_row_battery_opt",
                                )
                            }
                        }
                    }
                }

                item(key = "permissions_bottom_spacer") {
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun ChecklistNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    complete: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val tint = if (complete) SignalEmerald else SignalAmber
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.16f)),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = StarlightWhite)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StarlightMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        CompletionPill(complete = complete)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ChecklistToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    complete: Boolean,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    onRowClick: () -> Unit,
    testTag: String,
) {
    val tint = if (complete) SignalEmerald else SignalAmber
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .clickable(onClick = onRowClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.16f)),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = StarlightWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = if (complete) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (complete) "Complete" else "Incomplete",
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StarlightMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        StardiveSliderSwitch(
            checked = checked,
            onCheckedChange = onToggle,
            checkedAccent = SignalEmerald,
            modifier = Modifier.testTag("${testTag}_switch"),
        )
    }
}

@Composable
private fun CompletionPill(complete: Boolean) {
    val tint = if (complete) SignalEmerald else SignalAmber
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.16f))
            .border(1.dp, tint.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Icon(
            imageVector = if (complete) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = if (complete) "Complete" else "Incomplete",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
        )
    }
}
