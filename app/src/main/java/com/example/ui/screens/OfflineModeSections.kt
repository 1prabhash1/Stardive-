package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.offline.HfFileMetadata
import com.example.core.offline.OfflineActionLogEntry
import com.example.core.offline.OfflineDownloadState
import com.example.core.offline.OfflineDownloadStatus
import com.example.core.offline.OfflineModelCatalog
import com.example.core.offline.OfflineModelSpec
import com.example.core.offline.OfflineVisionModelSpec
import com.example.core.offline.TinyAsrModelSpec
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
import java.util.Locale

internal fun formatOfflineBytesMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format(Locale.US, "%.2f GB", mb / 1024.0)
    else String.format(Locale.US, "%.1f MB", mb)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GgufModelCard(
    spec: OfflineModelSpec,
    isRecommended: Boolean,
    isDownloaded: Boolean,
    isSelected: Boolean,
    benchmarkTokPerSec: Float?,
    benchmarking: Boolean,
    partialBytes: Long,
    downloadState: OfflineDownloadState?,
    enoughSpace: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDiscardPartial: () -> Unit,
    onSelect: () -> Unit,
    onBenchmark: () -> Unit,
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
            .heightIn(min = 64.dp)
            .testTag("offline_gguf_card_${spec.id}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background((if (isSelected && isDownloaded) StarGold else accent).copy(alpha = 0.16f))
                        .border(1.dp, (if (isSelected && isDownloaded) StarGold else accent).copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = if (isSelected && isDownloaded) StarGold else accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${spec.approxSizeLabel} · ${spec.license} · ${spec.ramTierLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isSelected && isDownloaded) {
                    NeonSelectedCheckmark(contentDescription = "Active offline model")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isRecommended) {
                    NeonGlowBadge(text = "Recommended", accent = SignalEmerald)
                }
                if (spec.family == com.example.core.offline.OfflineModelFamily.SARVAM) {
                    NeonGlowBadge(text = "Hindi / Indic", accent = SignalAmber)
                } else if (spec.expectedAbility.contains("Hindi", ignoreCase = true)) {
                    NeonGlowBadge(text = "Hindi", accent = AuroraIndigo)
                }
                if (spec.isChecksumAvailable) {
                    NeonGlowBadge(text = "SHA-256", accent = HorizonCyan)
                }
                if (isDownloaded) {
                    NeonGlowBadge(text = "Installed", accent = SignalEmerald)
                }
                if (benchmarkTokPerSec != null && benchmarkTokPerSec > 0f) {
                    NeonGlowBadge(
                        text = String.format(Locale.US, "%.1f tok/s", benchmarkTokPerSec),
                        accent = AuroraIndigo,
                    )
                }
            }

            Text(
                text = spec.expectedAbility,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightWhite.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (active && downloadState != null) {
                val stageText = when (downloadState.status) {
                    OfflineDownloadStatus.QUEUED -> "Waiting for network…"
                    OfflineDownloadStatus.VERIFYING -> "Verifying SHA-256 checksum…"
                    OfflineDownloadStatus.EXTRACTING -> "Extracting…"
                    else -> "Downloading ${downloadState.progressPercent}% (${formatOfflineBytesMb(downloadState.bytesRead)} / ${formatOfflineBytesMb(spec.exactSizeBytes)})"
                }
                Text(stageText, style = MaterialTheme.typography.labelMedium, color = HorizonCyan)
                LinearProgressIndicator(
                    progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = HorizonCyan,
                    trackColor = DeepSpace.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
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
                                modifier = Modifier.heightIn(min = 48.dp).testTag("offline_use_gguf_${spec.id}"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Use")
                            }
                        } else {
                            NeonGlowBadge(text = "Active Brain", accent = SignalEmerald)
                        }
                        NeonGlassOutlinedButton(
                            onClick = onBenchmark,
                            enabled = !benchmarking,
                            accent = AuroraIndigo,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("offline_bench_gguf_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (benchmarking) "Testing…" else "Benchmark")
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDelete,
                            accent = SignalCrimson,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("offline_delete_gguf_${spec.id}"),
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
                            modifier = Modifier.heightIn(min = 48.dp).testTag("offline_pause_gguf_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause")
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDiscardPartial,
                            accent = SignalCrimson,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("offline_cancel_gguf_${spec.id}"),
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
                            modifier = Modifier.heightIn(min = 48.dp).testTag("offline_dl_gguf_${spec.id}"),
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
                                modifier = Modifier.heightIn(min = 48.dp).testTag("offline_discard_gguf_${spec.id}"),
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
internal fun SmolVlmVisionCard(
    spec: OfflineVisionModelSpec,
    metadataOverrides: Map<String, HfFileMetadata>,
    isInstalled: Boolean,
    partialBytes: Long,
    downloadState: OfflineDownloadState?,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDiscardPartial: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = downloadState?.status in setOf(
        OfflineDownloadStatus.QUEUED,
        OfflineDownloadStatus.DOWNLOADING,
        OfflineDownloadStatus.VERIFYING,
    )
    val totalBytes = spec.totalSizeBytes(metadataOverrides)
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = if (isInstalled) SignalEmerald else AuroraIndigo,
        highlighted = isInstalled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag("offline_vision_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val visionAccent = if (isInstalled) SignalEmerald else AuroraIndigo
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(visionAccent.copy(alpha = 0.16f))
                        .border(1.dp, visionAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                ) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = visionAccent, modifier = Modifier.size(19.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(spec.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = StarlightWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${spec.approxSizeLabel(metadataOverrides)} · 2 files (model + mmproj) · ${spec.license}", style = MaterialTheme.typography.bodySmall, color = StarlightMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (isInstalled) NeonGlowBadge(text = "Installed", accent = SignalEmerald)
            }
            Text(spec.description, style = MaterialTheme.typography.bodySmall, color = StarlightWhite.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)

            if (active && downloadState != null) {
                Text(
                    text = if (downloadState.status == OfflineDownloadStatus.VERIFYING) "Verifying SHA-256…"
                    else "Downloading ${downloadState.progressPercent}% (${formatOfflineBytesMb(downloadState.bytesRead)} / ${formatOfflineBytesMb(totalBytes)})",
                    style = MaterialTheme.typography.labelMedium,
                    color = HorizonCyan,
                )
                LinearProgressIndicator(
                    progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = AuroraIndigo,
                    trackColor = DeepSpace.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                )
            } else if (downloadState?.status == OfflineDownloadStatus.FAILED || downloadState?.status == OfflineDownloadStatus.CANCELLED) {
                Text(
                    text = downloadState.errorMessage ?: "Download paused.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (downloadState.status == OfflineDownloadStatus.FAILED) SignalCrimson else SignalAmber,
                )
            } else if (!isInstalled && partialBytes > 0L) {
                Text("Paused at ${formatOfflineBytesMb(partialBytes)} — ready to resume.", style = MaterialTheme.typography.bodySmall, color = SignalAmber)
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    isInstalled -> NeonGlassOutlinedButton(
                        onClick = onDelete,
                        accent = SignalCrimson,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("offline_delete_vision"),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete")
                    }
                    active -> {
                        NeonGlassOutlinedButton(onClick = onPause, accent = SignalAmber, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Pause")
                        }
                        NeonGlassOutlinedButton(onClick = onDiscardPartial, accent = SignalCrimson, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Cancel")
                        }
                    }
                    else -> NeonGlassOutlinedButton(
                        onClick = onDownload,
                        accent = AuroraIndigo,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("offline_dl_vision"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (partialBytes > 0L) "Resume" else "Download Vision")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineOcrCard(
    installedLangs: List<String>,
    downloadState: OfflineDownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val isInstalled = installedLangs.containsAll(listOf("eng", "hin"))
    val active = downloadState?.status in setOf(OfflineDownloadStatus.QUEUED, OfflineDownloadStatus.DOWNLOADING)
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = if (isInstalled) SignalEmerald else HorizonCyan,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag("offline_ocr_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val ocrAccent = if (isInstalled) SignalEmerald else HorizonCyan
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ocrAccent.copy(alpha = 0.16f))
                        .border(1.dp, ocrAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                ) {
                    Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = ocrAccent, modifier = Modifier.size(19.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline OCR (Tesseract4Android)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = StarlightWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("English + Hindi (eng + hin) · ~5 MB downloaded in-app", style = MaterialTheme.typography.bodySmall, color = StarlightMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (isInstalled) NeonGlowBadge(text = "Ready", accent = SignalEmerald)
            }
            Text(
                text = "Runs automatically when Accessibility labels are missing. Screenshots are wiped immediately after OCR.",
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (active && downloadState != null) {
                LinearProgressIndicator(
                    progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = HorizonCyan,
                    trackColor = DeepSpace.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                )
                Text("Downloading OCR languages… ${downloadState.progressPercent}%", style = MaterialTheme.typography.labelMedium, color = HorizonCyan)
            } else if (downloadState?.status == OfflineDownloadStatus.FAILED) {
                Text(downloadState.errorMessage ?: "OCR download failed.", style = MaterialTheme.typography.bodySmall, color = SignalCrimson)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    isInstalled -> NeonGlassOutlinedButton(
                        onClick = onDelete,
                        accent = SignalCrimson,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("offline_delete_ocr"),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete OCR")
                    }
                    active -> NeonGlassOutlinedButton(onClick = onCancel, accent = SignalAmber, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Cancel")
                    }
                    else -> NeonGlassOutlinedButton(
                        onClick = onDownload,
                        accent = HorizonCyan,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("offline_dl_ocr"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Download eng + hin")
                    }
                }
            }
        }
    }
}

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
    val failed = downloadState?.status == OfflineDownloadStatus.FAILED
    val hasPartial = !isInstalled && partialBytes > 0L
    val accent = when {
        isSelected && isInstalled -> SignalEmerald
        failed -> SignalAmber
        else -> AuroraIndigo
    }
    NeonGlassCard(
        cornerRadius = 16.dp,
        accent = accent,
        secondaryAccent = NeonBlue,
        highlighted = isSelected && isInstalled,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_vosk_card_${spec.id}"),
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
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected && isInstalled) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = when {
                        active && downloadState != null -> when (downloadState.status) {
                            OfflineDownloadStatus.QUEUED -> "Queued…"
                            OfflineDownloadStatus.EXTRACTING -> "Extracting…"
                            else -> "${downloadState.progressPercent}% (${formatOfflineBytesMb(downloadState.bytesRead)})"
                        }
                        failed -> "Interrupted · Tap Retry"
                        hasPartial -> "Paused at ${formatOfflineBytesMb(partialBytes)}"
                        else -> "${spec.languageLabel} · ${spec.approxSizeLabel}"
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            active -> HorizonCyan
                            failed || hasPartial -> SignalAmber
                            else -> StarlightMuted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    isInstalled -> {
                        if (isSelected) {
                            NeonSelectedCheckmark(
                                accent = SignalEmerald,
                                contentDescription = "Selected Vosk speech model",
                                modifier = Modifier.size(22.dp),
                            )
                        } else {
                            CompactRowActionChip(
                                label = "Use",
                                accent = HorizonCyan,
                                onClick = onSelect,
                                testTag = "offline_use_vosk_${spec.id}",
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("offline_delete_vosk_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete ${spec.displayName}",
                                tint = SignalCrimson,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    active -> {
                        CompactRowActionChip(
                            label = "Pause",
                            accent = SignalAmber,
                            icon = Icons.Rounded.Pause,
                            onClick = onPause,
                            testTag = "offline_pause_vosk_${spec.id}",
                        )
                        IconButton(
                            onClick = onDiscardPartial,
                            modifier = Modifier.testTag("offline_cancel_vosk_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel ${spec.displayName}",
                                tint = SignalCrimson,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    else -> {
                        CompactRowActionChip(
                            label = when {
                                failed -> "Retry"
                                hasPartial -> "Resume"
                                else -> "Download"
                            },
                            accent = if (failed) SignalAmber else HorizonCyan,
                            icon = if (failed) Icons.Rounded.Refresh else Icons.Rounded.Download,
                            onClick = onDownload,
                            testTag = "offline_dl_vosk_${spec.id}",
                        )
                    }
                }
            }

            if (active && downloadState != null) {
                LinearProgressIndicator(
                    progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = HorizonCyan,
                    trackColor = DeepSpace.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

@Composable
internal fun TinyAsrModelCard(
    spec: TinyAsrModelSpec,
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
    val failed = downloadState?.status == OfflineDownloadStatus.FAILED
    val hasPartial = !isInstalled && partialBytes > 0L
    val accent = when {
        isSelected && isInstalled -> SignalEmerald
        spec.isVadHelper && isInstalled -> SignalEmerald
        failed -> SignalAmber
        else -> HorizonCyan
    }
    NeonGlassCard(
        cornerRadius = 16.dp,
        accent = accent,
        secondaryAccent = AuroraIndigo,
        highlighted = isInstalled && (isSelected || spec.isVadHelper),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_tinyasr_card_${spec.id}"),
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
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected && isInstalled) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = when {
                        active && downloadState != null -> when (downloadState.status) {
                            OfflineDownloadStatus.QUEUED -> "Queued…"
                            OfflineDownloadStatus.EXTRACTING -> "Decompressing…"
                            else -> "${downloadState.progressPercent}% (${formatOfflineBytesMb(downloadState.bytesRead)})"
                        }
                        failed -> "Interrupted · Tap Retry"
                        hasPartial -> "Paused at ${formatOfflineBytesMb(partialBytes)}"
                        else -> "${spec.languageLabel} · ${spec.approxSizeLabel}"
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            active -> HorizonCyan
                            failed || hasPartial -> SignalAmber
                            else -> StarlightMuted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    isInstalled -> {
                        if (spec.isVadHelper) {
                            NeonGlowBadge(text = "Active", accent = SignalEmerald)
                        } else if (isSelected) {
                            NeonSelectedCheckmark(
                                accent = SignalEmerald,
                                contentDescription = "Selected TinyASR voice input model",
                                modifier = Modifier.size(22.dp),
                            )
                        } else {
                            CompactRowActionChip(
                                label = "Use",
                                accent = HorizonCyan,
                                onClick = onSelect,
                                testTag = "offline_use_tinyasr_${spec.id}",
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("offline_delete_tinyasr_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete ${spec.displayName}",
                                tint = SignalCrimson,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    active -> {
                        CompactRowActionChip(
                            label = "Pause",
                            accent = SignalAmber,
                            icon = Icons.Rounded.Pause,
                            onClick = onPause,
                            testTag = "offline_pause_tinyasr_${spec.id}",
                        )
                        IconButton(
                            onClick = onDiscardPartial,
                            modifier = Modifier.testTag("offline_cancel_tinyasr_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel ${spec.displayName}",
                                tint = SignalCrimson,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    else -> {
                        CompactRowActionChip(
                            label = when {
                                failed -> "Retry"
                                hasPartial -> "Resume"
                                else -> "Download"
                            },
                            accent = if (failed) SignalAmber else HorizonCyan,
                            icon = if (failed) Icons.Rounded.Refresh else Icons.Rounded.Download,
                            onClick = onDownload,
                            testTag = "offline_dl_tinyasr_${spec.id}",
                        )
                    }
                }
            }

            if (active && downloadState != null) {
                LinearProgressIndicator(
                    progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = HorizonCyan,
                    trackColor = DeepSpace.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
            }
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
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NeonBlue.copy(alpha = 0.16f))
                        .border(1.dp, NeonBlue.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                ) {
                    Icon(Icons.Rounded.History, contentDescription = "Local action log", tint = NeonBlue, modifier = Modifier.size(18.dp))
                }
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
                        modifier = Modifier.heightIn(min = 48.dp).testTag("offline_clear_log_button"),
                    ) {
                        Text("Clear")
                    }
                }
            }
            if (entries.isEmpty()) {
                Text(
                    text = "No offline actions recorded yet. Every fixed-rule, JSON model, OCR, and safety block stays locally on this device.",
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
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Text(
                            text = entry.formattedTime(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = StarlightMuted,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.action, style = MaterialTheme.typography.bodySmall, color = StarlightWhite)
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
