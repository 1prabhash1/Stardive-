package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.speech.SherpaVoiceSpec
import com.example.speech.VoiceDownloadState
import com.example.speech.VoiceDownloadStatus
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

/**
 * Compact single-row horizontal card for offline Piper voice output packages.
 */
@Composable
internal fun SherpaVoiceCard(
    spec: SherpaVoiceSpec,
    isInstalled: Boolean,
    isSelected: Boolean,
    downloadState: VoiceDownloadState?,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onUse: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
) {
    val activeStatus = downloadState?.status
    val isInProgress = activeStatus == VoiceDownloadStatus.QUEUED ||
        activeStatus == VoiceDownloadStatus.DOWNLOADING ||
        activeStatus == VoiceDownloadStatus.EXTRACTING
    val isFailedOrCancelled = !isInstalled && (
        activeStatus == VoiceDownloadStatus.FAILED ||
            activeStatus == VoiceDownloadStatus.CANCELLED
        )
    val accent = when {
        isSelected -> SignalEmerald
        isInstalled -> SignalEmerald
        isFailedOrCancelled -> SignalAmber
        else -> SignalEmerald
    }

    NeonGlassCard(
        cornerRadius = 16.dp,
        accent = accent,
        secondaryAccent = if (isSelected) NeonBlue else AuroraIndigo,
        highlighted = isSelected,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_voice_card_${spec.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RecordVoiceOver,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = when {
                        isInProgress && downloadState != null ->
                            if (downloadState.status == VoiceDownloadStatus.QUEUED) "Queued…"
                            else if (downloadState.status == VoiceDownloadStatus.EXTRACTING) "Extracting ${downloadState.progressPercent}%"
                            else "${downloadState.progressPercent}%"
                        isFailedOrCancelled -> "Interrupted"
                        else -> "${spec.accentTag} · ${spec.approxSizeLabel}"
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isInProgress -> HorizonCyan
                            isFailedOrCancelled -> SignalAmber
                            else -> StarlightMuted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    isInProgress -> {
                        CompactRowActionChip(
                            label = "Cancel",
                            accent = SignalCrimson,
                            onClick = onCancel,
                            testTag = "offline_voice_cancel_${spec.id}",
                        )
                    }

                    isInstalled -> {
                        if (isSelected) {
                            NeonSelectedCheckmark(
                                accent = SignalEmerald,
                                contentDescription = "Selected voice",
                                modifier = Modifier.size(22.dp),
                            )
                        } else {
                            CompactRowActionChip(
                                label = "Use",
                                accent = HorizonCyan,
                                onClick = onUse,
                                testTag = "offline_voice_use_${spec.id}",
                            )
                        }
                        IconButton(
                            onClick = onTest,
                            modifier = Modifier.testTag("offline_voice_test_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Test ${spec.displayName}",
                                tint = HorizonCyan,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("offline_voice_delete_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete ${spec.displayName}",
                                tint = SignalCrimson,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    isFailedOrCancelled -> {
                        CompactRowActionChip(
                            label = "Retry",
                            accent = SignalAmber,
                            icon = Icons.Rounded.Refresh,
                            onClick = onRetry,
                            testTag = "offline_voice_retry_${spec.id}",
                        )
                    }

                    else -> {
                        CompactRowActionChip(
                            label = "Install",
                            accent = HorizonCyan,
                            icon = Icons.Rounded.Download,
                            onClick = onInstall,
                            testTag = "offline_voice_install_${spec.id}",
                        )
                    }
                }
            }

            if (isInProgress && downloadState != null) {
                if (downloadState.status == VoiceDownloadStatus.QUEUED) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = HorizonCyan,
                        trackColor = DeepSpace.copy(alpha = 0.8f),
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { (downloadState.progressPercent.coerceIn(0, 100)) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = HorizonCyan,
                        trackColor = DeepSpace.copy(alpha = 0.8f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun CompactRowActionChip(
    label: String,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f))
                .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = StarlightWhite,
                maxLines = 1,
            )
        }
    }
}
