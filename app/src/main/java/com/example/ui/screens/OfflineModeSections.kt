package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.offline.OfflineActionLogEntry
import com.example.core.offline.OfflineDownloadState
import com.example.core.offline.OfflineDownloadStatus
import com.example.core.offline.OfflineModelCatalog
import com.example.core.offline.OfflineModelSpec
import com.example.core.offline.OfflineReadinessReport
import com.example.core.offline.ReadinessItem
import com.example.core.offline.ReadinessStatus
import com.example.core.offline.VoskModelSpec
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

internal fun formatOfflineBytesMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format("%.2f GB", mb / 1024.0) else String.format("%.1f MB", mb)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GgufModelCard(
    spec: OfflineModelSpec,
    isRecommended: Boolean,
    isDownloaded: Boolean,
    isSelected: Boolean,
    partialBytes: Long,
    downloadState: OfflineDownloadState?,
    enoughSpace: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDiscardPartial: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = downloadState?.status in setOf(
        OfflineDownloadStatus.QUEUED,
        OfflineDownloadStatus.DOWNLOADING,
        OfflineDownloadStatus.VERIFYING,
        OfflineDownloadStatus.EXTRACTING,
    )
    val accent = when {
        isSelected && isDownloaded -> SignalEmerald
        isRecommended -> HorizonCyan
        else -> NeonBlue
    }
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = accent,
        highlighted = isSelected || isRecommended,
        glowEnabled = isSelected,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_gguf_card_${spec.id}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${spec.approxSizeLabel} · ${spec.license} · ${spec.ramTierLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }
                if (isSelected && isDownloaded) {
                    NeonSelectedCheckmark(contentDescription = "Active offline model")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isRecommended) {
                    NeonGlowBadge(text = "Recommended", accent = SignalEmerald)
                }
                if (spec.isChecksumAvailable) {
                    NeonGlowBadge(text = "SHA-256 Verified", accent = HorizonCyan)
                }
                if (isDownloaded) {
                    NeonGlowBadge(text = "Installed", accent = SignalEmerald)
                }
            }

            Text(
                text = spec.expectedAbility,
                style = MaterialTheme.typography.bodyMedium,
                color = StarlightWhite.copy(alpha = 0.9f),
            )
            Text(
                text = spec.disclaimer,
                style = MaterialTheme.typography.bodySmall,
                color = SignalAmber.copy(alpha = 0.9f),
            )

            if (active && downloadState != null) {
                val stageText = when (downloadState.status) {
                    OfflineDownloadStatus.QUEUED -> "Waiting for network…"
                    OfflineDownloadStatus.VERIFYING -> "Verifying SHA-256 checksum…"
                    OfflineDownloadStatus.EXTRACTING -> "Extracting…"
                    else -> "Downloading ${downloadState.progressPercent}% (${formatOfflineBytesMb(downloadState.bytesRead)} / ${formatOfflineBytesMb(spec.exactSizeBytes)})"
                }
                Text(
                    text = stageText,
                    style = MaterialTheme.typography.labelMedium,
                    color = HorizonCyan,
                )
                LinearProgressIndicator(
                    progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = HorizonCyan,
                    trackColor = DeepSpace.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            } else if (downloadState?.status == OfflineDownloadStatus.FAILED ||
                downloadState?.status == OfflineDownloadStatus.CANCELLED
            ) {
                Text(
                    text = downloadState.errorMessage ?: "Download paused.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (downloadState.status == OfflineDownloadStatus.FAILED) SignalCrimson else SignalAmber,
                )
            } else if (!isDownloaded && partialBytes > 0L) {
                Text(
                    text = "Paused at ${formatOfflineBytesMb(partialBytes)} — ready to resume.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalAmber,
                )
            }

            if (!isDownloaded && !active && !enoughSpace) {
                Text(
                    text = "Low storage: needs ${spec.approxSizeLabel} + 150 MB free headroom.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalCrimson,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                when {
                    isDownloaded -> {
                        if (!isSelected) {
                            NeonGlassOutlinedButton(
                                onClick = onSelect,
                                accent = SignalEmerald,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("offline_use_gguf_${spec.id}"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Use")
                            }
                        } else {
                            NeonGlowBadge(text = "Active Brain", accent = SignalEmerald)
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDelete,
                            accent = SignalCrimson,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_delete_gguf_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                    active -> {
                        NeonGlassOutlinedButton(
                            onClick = onPause,
                            accent = SignalAmber,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_pause_gguf_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause")
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDiscardPartial,
                            accent = SignalCrimson,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_cancel_gguf_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    }
                    else -> {
                        val hasPartial = partialBytes > 0L
                        val failed = downloadState?.status == OfflineDownloadStatus.FAILED
                        NeonGlassOutlinedButton(
                            onClick = onDownload,
                            enabled = enoughSpace,
                            accent = if (failed) SignalAmber else HorizonCyan,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_dl_gguf_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = if (failed) Icons.Rounded.Refresh else Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                when {
                                    failed -> "Retry"
                                    hasPartial -> "Resume"
                                    else -> "Download"
                                },
                            )
                        }
                        if (hasPartial) {
                            NeonGlassOutlinedButton(
                                onClick = onDiscardPartial,
                                accent = SignalCrimson,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("offline_discard_gguf_${spec.id}"),
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Discard")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoskModelCard(
    spec: VoskModelSpec,
    isInstalled: Boolean,
    isSelected: Boolean,
    partialBytes: Long,
    downloadState: OfflineDownloadState?,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDiscardPartial: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = downloadState?.status in setOf(
        OfflineDownloadStatus.QUEUED,
        OfflineDownloadStatus.DOWNLOADING,
        OfflineDownloadStatus.EXTRACTING,
    )
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = if (isSelected && isInstalled) SignalEmerald else AuroraIndigo,
        highlighted = isSelected && isInstalled,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_vosk_card_${spec.id}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = StarlightWhite,
                    )
                    Text(
                        text = "${spec.languageLabel} · ${spec.approxSizeLabel} · ${spec.license}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }
                if (isSelected && isInstalled) {
                    NeonSelectedCheckmark(contentDescription = "Active Vosk speech model")
                }
            }

            if (active && downloadState != null) {
                val label = when (downloadState.status) {
                    OfflineDownloadStatus.QUEUED -> "Waiting for network…"
                    OfflineDownloadStatus.EXTRACTING -> "Extracting speech files…"
                    else -> "Downloading ${downloadState.progressPercent}% (${formatOfflineBytesMb(downloadState.bytesRead)} / ${formatOfflineBytesMb(spec.exactSizeBytes)})"
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = HorizonCyan)
                LinearProgressIndicator(
                    progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = AuroraIndigo,
                    trackColor = DeepSpace.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            } else if (downloadState?.status == OfflineDownloadStatus.FAILED ||
                downloadState?.status == OfflineDownloadStatus.CANCELLED
            ) {
                Text(
                    text = downloadState.errorMessage ?: "Download paused.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (downloadState.status == OfflineDownloadStatus.FAILED) SignalCrimson else SignalAmber,
                )
            } else if (!isInstalled && partialBytes > 0L) {
                Text(
                    text = "Paused at ${formatOfflineBytesMb(partialBytes)} — ready to resume.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalAmber,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    isInstalled -> {
                        if (!isSelected) {
                            NeonGlassOutlinedButton(
                                onClick = onSelect,
                                accent = SignalEmerald,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("offline_use_vosk_${spec.id}"),
                            ) {
                                Text("Use")
                            }
                        } else {
                            NeonGlowBadge(text = "Active Mic", accent = SignalEmerald)
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDelete,
                            accent = SignalCrimson,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_delete_vosk_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                    active -> {
                        NeonGlassOutlinedButton(
                            onClick = onPause,
                            accent = SignalAmber,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_pause_vosk_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause")
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDiscardPartial,
                            accent = SignalCrimson,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_cancel_vosk_${spec.id}"),
                        ) {
                            Text("Cancel")
                        }
                    }
                    else -> {
                        val failed = downloadState?.status == OfflineDownloadStatus.FAILED
                        val hasPartial = partialBytes > 0L
                        NeonGlassOutlinedButton(
                            onClick = onDownload,
                            accent = if (failed) SignalAmber else AuroraIndigo,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_dl_vosk_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = if (failed) Icons.Rounded.Refresh else Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                when {
                                    failed -> "Retry"
                                    hasPartial -> "Resume"
                                    else -> "Download"
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReadinessSummaryCard(
    report: OfflineReadinessReport,
    onRunTest: () -> Unit,
) {
    val accent = when {
        report.failedItems.isNotEmpty() -> SignalCrimson
        report.isAirplaneModeOn && !report.isNetworkConnected -> SignalEmerald
        else -> HorizonCyan
    }
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = accent,
        highlighted = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_readiness_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(
                        imageVector = if (report.isAirplaneModeOn) Icons.Rounded.AirplanemodeActive else Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (report.failedItems.isEmpty()) "Ready for Offline Mode" else "${report.failedItems.size} check(s) failed",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = StarlightWhite,
                    )
                    Text(
                        text = "${report.passedCount}/${report.items.size} passed · " +
                            if (report.isAirplaneModeOn) "Airplane mode ON" else "Airplane mode OFF",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }
            }

            report.items.forEachIndexed { idx, item ->
                ReadinessItemRow(item)
                if (idx < report.items.lastIndex) {
                    NeonGlassDivider(modifier = Modifier.padding(start = 34.dp))
                }
            }

            NeonGlassOutlinedButton(
                onClick = onRunTest,
                accent = accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("offline_run_readiness_test_button"),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Run Offline Check")
            }
        }
    }
}

@Composable
private fun ReadinessItemRow(item: ReadinessItem) {
    val (icon, tint) = when (item.status) {
        ReadinessStatus.PASS -> Icons.Rounded.CheckCircle to SignalEmerald
        ReadinessStatus.WARN -> Icons.Rounded.WarningAmber to SignalAmber
        ReadinessStatus.FAIL -> Icons.Rounded.ErrorOutline to SignalCrimson
    }
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = item.status.name,
            tint = tint,
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = StarlightWhite,
            )
            Text(
                text = item.detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (item.status == ReadinessStatus.FAIL) SignalCrimson else StarlightMuted,
            )
        }
    }
}

@Composable
internal fun ActionLogCard(
    entries: List<OfflineActionLogEntry>,
    onClear: () -> Unit,
) {
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = NeonBlue,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_action_log_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = NeonBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Local Action Log (${entries.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = StarlightWhite,
                    modifier = Modifier.weight(1f),
                )
                if (entries.isNotEmpty()) {
                    NeonGlassOutlinedButton(
                        onClick = onClear,
                        accent = SignalCrimson,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("offline_clear_log_button"),
                    ) {
                        Text("Clear")
                    }
                }
            }
            if (entries.isEmpty()) {
                Text(
                    text = "No offline actions recorded yet. Every fixed-rule, model, and safety block stays locally on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                )
            } else {
                entries.take(25).forEachIndexed { idx, entry ->
                    val outcomeColor: Color = when (entry.outcome) {
                        "OK" -> SignalEmerald
                        "BLOCKED", "ERROR" -> SignalCrimson
                        "CANCELLED" -> SignalAmber
                        else -> StarGold
                    }
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Text(
                            text = entry.formattedTime(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = StarlightMuted,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.action,
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightWhite,
                            )
                            Text(
                                text = "${entry.source} · ${entry.outcome}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = outcomeColor,
                            )
                        }
                    }
                    if (idx < minOf(entries.size, 25) - 1) {
                        NeonGlassDivider()
                    }
                }
            }
        }
    }
}

internal fun enoughSpaceForSpec(freeBytes: Long, spec: OfflineModelSpec, partialBytes: Long): Boolean {
    val remaining = (spec.exactSizeBytes - partialBytes).coerceAtLeast(0L)
    return OfflineModelCatalog.hasEnoughSpaceFor(freeBytes, remaining)
}
