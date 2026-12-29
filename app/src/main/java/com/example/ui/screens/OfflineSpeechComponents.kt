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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.speech.SherpaVoiceSpec
import com.example.speech.VoiceDownloadState
import com.example.speech.VoiceDownloadStatus
import com.example.speech.VoiceOutputSettings
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

@Composable
internal fun OfflineSpeechSettingsCard(
    voiceSettings: VoiceOutputSettings,
    isMyVoiceActive: Boolean,
    activeOfflineSpec: SherpaVoiceSpec?,
    isSpeakingPreview: Boolean,
    onSetSpeakStatic: (Boolean) -> Unit,
    onSetSpeechRate: (Float) -> Unit,
    onTestOrStop: () -> Unit,
    onUseAndroidDefault: () -> Unit,
) {
    NeonGlassCard(
        cornerRadius = 14.dp,
        accent = AuroraIndigo,
        secondaryAccent = NeonBlue,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable { onSetSpeakStatic(!voiceSettings.speakRepliesInStaticModes) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("voice_speak_static_row"),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Speak replies aloud",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = StarlightWhite,
                    )
                    Text(
                        text = "Use active offline voice in Offline, OpenRouter & Custom AI",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                StardiveSliderSwitch(
                    checked = voiceSettings.speakRepliesInStaticModes,
                    onCheckedChange = onSetSpeakStatic,
                    checkedAccent = SignalEmerald,
                    modifier = Modifier.testTag("voice_speak_static_switch"),
                )
            }

            NeonGlassDivider(modifier = Modifier.padding(horizontal = 12.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "SPEECH SPEED",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.0.sp,
                    color = AuroraIndigo,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    VoiceOutputSettings.SPEECH_RATES.forEach { (rate, label) ->
                        val selected = kotlin.math.abs(voiceSettings.speechRate - rate) < 0.03f
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) AuroraIndigo.copy(alpha = 0.22f)
                                    else DeepSpace.copy(alpha = 0.72f),
                                )
                                .border(
                                    1.dp,
                                    if (selected) AuroraIndigo else BorderSubtle.copy(alpha = 0.45f),
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { onSetSpeechRate(rate) }
                                .testTag("voice_rate_$label"),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) StarlightWhite else StarlightMuted,
                            )
                        }
                    }
                }
            }

            NeonGlassDivider(modifier = Modifier.padding(horizontal = 12.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(12.dp),
            ) {
                Column {
                    Text(
                        text = "ACTIVE SPEAKER",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.0.sp,
                        color = HorizonCyan,
                    )
                    Text(
                        text = when {
                            isMyVoiceActive -> "My Voice (On-Device Clone)"
                            activeOfflineSpec != null -> activeOfflineSpec.displayName
                            else -> "Android Default TextToSpeech"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = StarlightWhite,
                    )
                    Text(
                        text = when {
                            isMyVoiceActive -> "Cloned voice · English only (Hindi uses Piper)"
                            activeOfflineSpec != null && activeOfflineSpec.isHindi ->
                                "Hindi (Devanagari) · ${activeOfflineSpec.id}"
                            activeOfflineSpec != null ->
                                "Sherpa-ONNX offline · ${activeOfflineSpec.id}"
                            else -> "Fallback when no offline voice is selected"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    NeonGlassOutlinedButton(
                        onClick = onTestOrStop,
                        accent = if (isSpeakingPreview) SignalCrimson else SignalEmerald,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("test_voice_button"),
                    ) {
                        Icon(
                            imageVector = if (isSpeakingPreview) Icons.Rounded.Close else Icons.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = if (isSpeakingPreview) SignalCrimson else SignalEmerald,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isSpeakingPreview) "Stop" else "Test voice",
                            color = StarlightWhite,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (activeOfflineSpec != null || isMyVoiceActive) {
                        NeonGlassOutlinedButton(
                            onClick = onUseAndroidDefault,
                            accent = NeonBlue,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("use_android_default_tts_button"),
                        ) {
                            Text(
                                text = "Android Default",
                                color = StarlightWhite,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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

    NeonGlassCard(
        cornerRadius = 14.dp,
        accent = when {
            isSelected -> SignalEmerald
            isInstalled -> HorizonCyan
            isFailedOrCancelled -> SignalAmber
            else -> NeonBlue
        },
        secondaryAccent = if (isSelected) HorizonCyan else AuroraIndigo,
        highlighted = isSelected,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_voice_card_${spec.id}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            (if (isSelected) SignalEmerald else HorizonCyan).copy(alpha = 0.16f),
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RecordVoiceOver,
                        contentDescription = null,
                        tint = if (isSelected) SignalEmerald else HorizonCyan,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${spec.languageLabel} · ${spec.approxSizeLabel} · ${spec.qualityLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isSelected) {
                    NeonSelectedCheckmark(contentDescription = "Active voice")
                } else if (isInstalled) {
                    NeonGlowBadge(text = "Installed", accent = SignalEmerald)
                } else {
                    NeonGlowBadge(text = spec.accentTag, accent = HorizonCyan)
                }
            }

            when {
                isInProgress && downloadState != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { (downloadState.progressPercent.coerceIn(0, 100)) / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = HorizonCyan,
                            trackColor = DeepSpace.copy(alpha = 0.8f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (downloadState.status == VoiceDownloadStatus.EXTRACTING) {
                                    "Extracting… ${downloadState.progressPercent}%"
                                } else {
                                    "Downloading… ${downloadState.progressPercent}%"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = HorizonCyan,
                            )
                            NeonGlassOutlinedButton(
                                onClick = onCancel,
                                accent = SignalCrimson,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("offline_voice_cancel_${spec.id}"),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                isInstalled -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        NeonGlassOutlinedButton(
                            onClick = onUse,
                            accent = if (isSelected) SignalEmerald else HorizonCyan,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_use_${spec.id}"),
                        ) {
                            if (isSelected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(if (isSelected) "Active" else "Use", color = StarlightWhite, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold)
                        }
                        NeonGlassOutlinedButton(
                            onClick = onTest,
                            accent = NeonBlue,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_test_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDelete,
                            accent = SignalCrimson,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_delete_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                isFailedOrCancelled && downloadState != null -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = downloadState.errorMessage ?: "Interrupted",
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        NeonGlassOutlinedButton(
                            onClick = onRetry,
                            accent = SignalAmber,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_retry_${spec.id}"),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                else -> {
                    NeonGlassOutlinedButton(
                        onClick = onInstall,
                        accent = HorizonCyan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("offline_voice_install_${spec.id}"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Install (${spec.approxSizeLabel})", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
