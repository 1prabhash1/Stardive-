package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.wakeword.WakeTriggerMode
import com.example.core.wakeword.ZeroMicCapabilities
import com.example.core.wakeword.ZeroMicWakeHelper
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.ScrollableRectMinHeight
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

@Composable
internal fun WakeModeSelectorCard(
    selectedMode: WakeTriggerMode,
    onSelectMode: (WakeTriggerMode) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NeonSectionHeader(title = "Wake Mode", accent = HorizonCyan)
        NeonGlassCard(cornerRadius = 18.dp, accent = HorizonCyan) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(8.dp),
            ) {
                ModeOptionRow(
                    icon = Icons.Rounded.MicOff,
                    title = "Zero-Mic Mode (Hey Google & Triggers)",
                    subtitle = "No background mic. Google’s chip or quick triggers wake Stardive.",
                    selected = selectedMode == WakeTriggerMode.NO_MIC_TRIGGERS,
                    accent = SignalEmerald,
                    onClick = { onSelectMode(WakeTriggerMode.NO_MIC_TRIGGERS) },
                    testTag = "wake_mode_zero_mic_option",
                )
                NeonGlassDivider(modifier = Modifier.padding(horizontal = 8.dp))
                ModeOptionRow(
                    icon = Icons.Rounded.RecordVoiceOver,
                    title = "On-Device Custom Phrase",
                    subtitle = "Low-power offline listener locked to your own voice & words.",
                    selected = selectedMode == WakeTriggerMode.OFFLINE_MIC,
                    accent = HorizonCyan,
                    onClick = { onSelectMode(WakeTriggerMode.OFFLINE_MIC) },
                    testTag = "wake_mode_offline_mic_option",
                )
            }
        }
    }
}

@Composable
private fun ModeOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
) {
    val bg = if (selected) accent.copy(alpha = 0.14f) else Color.Transparent
    val borderColor = if (selected) accent.copy(alpha = 0.55f) else Color.Transparent
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ScrollableRectMinHeight)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (selected) accent.copy(alpha = 0.22f) else DeepSpace),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else StarlightMuted,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = StarlightWhite,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Selected",
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun ZeroMicWakeSection(
    activePhrase: String,
    capabilities: ZeroMicCapabilities,
    autoStartOnExternalWake: Boolean,
    onSetAutoStartOnExternalWake: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // Active zero-mic confirmation banner
        NeonGlassCard(
            cornerRadius = 18.dp,
            accent = SignalEmerald,
            highlighted = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SignalEmerald.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MicOff,
                        contentDescription = null,
                        tint = SignalEmerald,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Background Microphone Off",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SignalEmerald,
                    )
                    Text(
                        text = "Stardive uses 0% background mic. No green mic dot while idle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }
            }
        }

        // Hey Google handoff card (only when Google Assistant / Gemini is installed on this device)
        if (capabilities.heyGoogleAvailable) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NeonSectionHeader(title = "Hey Google Handoff", accent = AuroraIndigo)
                NeonGlassCard(cornerRadius = 18.dp, accent = AuroraIndigo) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text(
                            text = "Direct command that opens Stardive right away:",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                        PhraseChip(text = "“Hey Google, open Stardive”")

                        NeonGlassDivider()
                        Text(
                            text = "Want to use “$activePhrase” instead?",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = StarlightWhite,
                        )
                        Text(
                            text = "Saying “Hey Google, $activePhrase” by itself searches Google because Assistant only matches app names directly. To trigger Stardive with your custom word:",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PhraseChip(text = "1. Open Google Assistant → Routines → + New")
                            PhraseChip(text = "2. Starter: “$activePhrase” → Action: Open Stardive")
                        }
                        OutlinedButton(
                            onClick = {
                                val ok = ZeroMicWakeHelper.openGoogleAssistant(context)
                                feedbackMessage = if (ok) {
                                    "Create a Routine: Starter “$activePhrase” → Action “Open Stardive”."
                                } else {
                                    "Couldn’t open Google Assistant on this device."
                                }
                                feedbackIsError = !ok
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AuroraIndigo),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("wake_open_google_assistant_button"),
                        ) {
                            Text("Open Google Assistant / Gemini", maxLines = 1)
                        }

                        NeonGlassDivider()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ScrollableRectMinHeight)
                                .clickable { onSetAutoStartOnExternalWake(!autoStartOnExternalWake) },
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-start AI on wake launch",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = StarlightWhite,
                                )
                                Text(
                                    text = if (autoStartOnExternalWake) {
                                        "Starts the session right when woken."
                                    } else {
                                        "Opens Home quietly (no mic until you tap Talk or type)."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StardiveSliderSwitch(
                                checked = autoStartOnExternalWake,
                                onCheckedChange = onSetAutoStartOnExternalWake,
                                checkedAccent = SignalEmerald,
                                modifier = Modifier.testTag("wake_zero_mic_autostart_switch"),
                            )
                        }
                    }
                }
            }
        }

        // Instant zero-mic triggers — show only what this device actually supports
        val hasAnyInstantTrigger = capabilities.quickSettingsTileAvailable ||
            capabilities.pinShortcutAvailable ||
            capabilities.assistantSettingsAvailable
        if (hasAnyInstantTrigger) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NeonSectionHeader(title = "Instant Zero-Mic Triggers", accent = NeonBlue)
                NeonGlassCard(cornerRadius = 18.dp, accent = NeonBlue) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        var shownAny = false
                        if (capabilities.quickSettingsTileAvailable) {
                            shownAny = true
                            TriggerActionRow(
                                icon = Icons.Rounded.DashboardCustomize,
                                title = "Quick Settings Tile",
                                subtitle = "Swipe down from any app or lock screen to wake Stardive.",
                                buttonLabel = "Add Tile",
                                accent = HorizonCyan,
                                onClick = {
                                    ZeroMicWakeHelper.requestAddQuickSettingsTile(context) { msg, isErr ->
                                        feedbackMessage = msg
                                        feedbackIsError = isErr
                                    }
                                },
                                testTag = "wake_add_qs_tile_button",
                            )
                        }
                        if (capabilities.pinShortcutAvailable) {
                            if (shownAny) NeonGlassDivider(modifier = Modifier.padding(vertical = 8.dp))
                            shownAny = true
                            TriggerActionRow(
                                icon = Icons.Rounded.AddToHomeScreen,
                                title = "Home Screen Shortcut",
                                subtitle = "One-tap icon to wake Stardive with zero background listening.",
                                buttonLabel = "Pin",
                                accent = NeonBlue,
                                onClick = {
                                    val (msg, isErr) = ZeroMicWakeHelper.pinHomeScreenShortcut(context, activePhrase)
                                    feedbackMessage = msg
                                    feedbackIsError = isErr
                                },
                                testTag = "wake_pin_shortcut_button",
                            )
                        }
                        if (capabilities.assistantSettingsAvailable) {
                            if (shownAny) NeonGlassDivider(modifier = Modifier.padding(vertical = 8.dp))
                            TriggerActionRow(
                                icon = Icons.Rounded.PowerSettingsNew,
                                title = "Power Button / Assistant",
                                subtitle = "Set Stardive as your default digital assistant gesture.",
                                buttonLabel = "Settings",
                                accent = AuroraIndigo,
                                onClick = {
                                    val ok = ZeroMicWakeHelper.openDigitalAssistantSettings(context)
                                    feedbackMessage = if (ok) {
                                        "Select Stardive under Digital assistant app if desired."
                                    } else {
                                        "Open Android Settings → Apps → Default apps → Digital assistant."
                                    }
                                    feedbackIsError = !ok
                                },
                                testTag = "wake_open_assistant_settings_button",
                            )
                        }

                        AnimatedVisibility(visible = feedbackMessage != null) {
                            feedbackMessage?.let { msg ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (feedbackIsError) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = if (feedbackIsError) SignalAmber else SignalEmerald,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (feedbackIsError) SignalAmber else SignalEmerald,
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

@Composable
private fun PhraseChip(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DeepSpace)
            .border(1.dp, BorderSubtle.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            color = HorizonCyan,
        )
    }
}

@Composable
private fun TriggerActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    buttonLabel: String,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ScrollableRectMinHeight),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(accent.copy(alpha = 0.16f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = StarlightWhite,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
            )
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = onClick,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(testTag),
        ) {
            Text(buttonLabel, maxLines = 1)
        }
    }
}
