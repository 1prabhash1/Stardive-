package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.offline.OfflineReadinessReport
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

/**
 * Prominent Online / Offline segmented pill matching the neon glass Settings layout.
 */
@Composable
internal fun OnlineOfflineModeToggle(
    isOffline: Boolean,
    onSelectOnline: () -> Unit,
    onSelectOffline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DeepSpace.copy(alpha = 0.72f))
            .border(1.dp, NeonBlue.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
            .padding(3.dp),
    ) {
        ToggleHalf(
            selected = !isOffline,
            title = stringResource(R.string.engine_toggle_online),
            subtitle = stringResource(R.string.engine_toggle_online_sub),
            isOfflineHalf = false,
            onClick = onSelectOnline,
            testTag = "settings_mode_online_button",
            modifier = Modifier.weight(1f),
        )
        ToggleHalf(
            selected = isOffline,
            title = stringResource(R.string.engine_toggle_offline),
            subtitle = stringResource(R.string.engine_toggle_offline_sub),
            isOfflineHalf = true,
            onClick = onSelectOffline,
            testTag = "settings_mode_offline_button",
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ToggleHalf(
    selected: Boolean,
    title: String,
    subtitle: String,
    isOfflineHalf: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val activeAccent = if (isOfflineHalf) SignalEmerald else HorizonCyan
    val borderColor by animateColorAsState(
        targetValue = if (selected) activeAccent else Color.Transparent,
        animationSpec = tween(220),
        label = "toggle_border",
    )
    val bgTop = if (selected) activeAccent.copy(alpha = 0.22f) else Color.Transparent
    val bgBottom = if (selected) DeepSpace.copy(alpha = 0.85f) else Color.Transparent

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
            .border(
                width = if (selected) 2.dp else 0.dp,
                color = borderColor,
                shape = RoundedCornerShape(19.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = if (isOfflineHalf) Icons.Rounded.CloudOff else Icons.Rounded.Cloud,
            contentDescription = null,
            tint = if (selected) activeAccent else StarlightMuted,
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) StarlightWhite else StarlightMuted,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) StarlightWhite.copy(alpha = 0.82f) else StarlightMuted.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(activeAccent),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "$title active",
                    tint = Obsidian,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
internal fun OfflineSettingsDashboard(
    activeModelLabel: String,
    activeModelReady: Boolean,
    voskInstalledCount: Int,
    piperInstalledCount: Int,
    myVoiceReady: Boolean,
    accessibilityEnabled: Boolean,
    readinessReport: OfflineReadinessReport,
    actionLogCount: Int,
    recentTapsCount: Int,
    learningBadgeText: String,
    onOpenModels: () -> Unit,
    onOpenSpeech: () -> Unit,
    onOpenVoiceOutput: () -> Unit,
    onOpenReadiness: () -> Unit,
    onOpenControlLog: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenLearning: () -> Unit,
    onOpenRecentTaps: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        // ACTIVE ENGINE
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonSectionHeader(title = stringResource(R.string.section_active_engine), accent = SignalEmerald)
            NeonGlassCard(
                cornerRadius = 22.dp,
                accent = if (activeModelReady) SignalEmerald else SignalAmber,
                highlighted = true,
                glowEnabled = activeModelReady,
                onClick = onOpenModels,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_active_engine_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background((if (activeModelReady) SignalEmerald else SignalAmber).copy(alpha = 0.22f))
                            .border(
                                1.5.dp,
                                (if (activeModelReady) SignalEmerald else SignalAmber).copy(alpha = 0.65f),
                                RoundedCornerShape(14.dp),
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = if (activeModelReady) SignalEmerald else SignalAmber,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "Offline Model",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = StarlightWhite,
                        )
                        Text(
                            text = activeModelLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        NeonGlowBadge(
                            text = if (activeModelReady) "✓ Active" else "Setup Needed",
                            accent = if (activeModelReady) SignalEmerald else SignalAmber,
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Manage offline models",
                        tint = StarlightMuted,
                    )
                }
            }
        }

        // ENGINE SETUP
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonSectionHeader(title = stringResource(R.string.section_engine_setup), accent = HorizonCyan)
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = NeonBlue,
                onClick = onOpenModels,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_download_model_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(HorizonCyan.copy(alpha = 0.16f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = HorizonCyan,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Download Model",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = StarlightWhite,
                        )
                        Text(
                            text = "Qwen2.5 0.5B · Llama 3.2 1B / 3B (GGUF)",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    CompactActionPill(label = "Browse", accent = HorizonCyan)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                }
            }
        }

        // VOICE PACKAGES (Vosk Speech + Piper/My Voice Output)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonSectionHeader(title = stringResource(R.string.section_voice_packages), accent = AuroraIndigo)
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = AuroraIndigo,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 66.dp)
                            .clickable(onClick = onOpenVoiceOutput)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("offline_settings_voice_package_row"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(AuroraIndigo.copy(alpha = 0.22f))
                                .border(1.dp, AuroraIndigo.copy(alpha = 0.5f), CircleShape),
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = AuroraIndigo, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Voice Package & My Voice",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = StarlightWhite,
                            )
                            Text(
                                text = "$piperInstalledCount Piper voice(s)" + if (myVoiceReady) " · My Voice ready" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        CompactActionPill(
                            label = if (piperInstalledCount > 0) "Manage" else "Download",
                            accent = AuroraIndigo,
                        )
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                    }
                    NeonGlassDivider(modifier = Modifier.padding(start = 72.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .clickable(onClick = onOpenSpeech)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("offline_settings_vosk_row"),
                    ) {
                        Text(
                            text = "Speech Input (Vosk)",
                            style = MaterialTheme.typography.bodyLarge,
                            color = StarlightWhite,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (voskInstalledCount > 0) "$voskInstalledCount installed" else "Download",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (voskInstalledCount > 0) SignalEmerald else HorizonCyan,
                        )
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                    }
                }
            }
        }

        // SAFETY
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonSectionHeader(title = stringResource(R.string.section_safety), accent = SignalEmerald)
            val safeAccent = if (accessibilityEnabled) SignalEmerald else SignalAmber
            NeonGlassCard(
                cornerRadius = 22.dp,
                accent = safeAccent,
                highlighted = true,
                onClick = onOpenAccessibilitySettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_safety_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(safeAccent.copy(alpha = 0.2f)),
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = safeAccent, modifier = Modifier.size(26.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Safety Diagnostic Permission",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StarlightWhite,
                        )
                        Text(
                            text = "Required for offline control & safe operation",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                    }
                    CompactActionPill(
                        label = if (accessibilityEnabled) "✓ Granted" else "Turn On",
                        accent = safeAccent,
                    )
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                }
            }
        }

        // OFFLINE READINESS
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonSectionHeader(title = stringResource(R.string.section_offline_readiness), accent = HorizonCyan)
            val readyAccent = if (readinessReport.failedItems.isEmpty()) SignalEmerald else SignalAmber
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = readyAccent,
                onClick = onOpenReadiness,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_readiness_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = readyAccent, modifier = Modifier.size(24.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline Readiness Check",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StarlightWhite,
                        )
                        Text(
                            text = "${readinessReport.passedCount}/${readinessReport.items.size} ready" +
                                if (readinessReport.isAirplaneModeOn) " · Airplane mode ON" else " · Tap to verify",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                    }
                    CompactActionPill(label = "Check", accent = readyAccent)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                }
            }
        }

        // DIAGNOSTICS
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonSectionHeader(title = stringResource(R.string.section_diagnostics), accent = NeonBlue)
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
                            .heightIn(min = 60.dp)
                            .clickable(onClick = onOpenControlLog)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("offline_settings_action_log_row"),
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.label_local_action_log),
                            style = MaterialTheme.typography.bodyLarge,
                            color = StarlightWhite,
                            modifier = Modifier.weight(1f),
                        )
                        if (actionLogCount > 0) {
                            NeonGlowBadge(text = "$actionLogCount", accent = SignalEmerald, modifier = Modifier.padding(end = 6.dp))
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                    }
                    NeonGlassDivider(modifier = Modifier.padding(start = 52.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .clickable(onClick = onOpenLearning)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("offline_settings_learning_row"),
                    ) {
                        Icon(Icons.Rounded.Psychology, contentDescription = null, tint = AuroraIndigo, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.label_learning_memory),
                                style = MaterialTheme.typography.bodyLarge,
                                color = StarlightWhite,
                            )
                            Text(
                                text = "Neural step weights & saved correction data",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        NeonGlowBadge(text = learningBadgeText, accent = AuroraIndigo, modifier = Modifier.padding(end = 6.dp))
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                    }
                    NeonGlassDivider(modifier = Modifier.padding(start = 52.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .clickable(onClick = onOpenRecentTaps)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("offline_settings_recent_taps_row"),
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, tint = NeonBlue, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.label_recent_taps),
                            style = MaterialTheme.typography.bodyLarge,
                            color = StarlightWhite,
                            modifier = Modifier.weight(1f),
                        )
                        if (recentTapsCount > 0) {
                            NeonGlowBadge(text = "$recentTapsCount", accent = NeonBlue, modifier = Modifier.padding(end = 6.dp))
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactActionPill(
    label: String,
    accent: Color,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(DeepSpace.copy(alpha = 0.85f))
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
        )
    }
}
