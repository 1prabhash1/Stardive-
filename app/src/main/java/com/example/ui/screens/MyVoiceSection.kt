package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.speech.AndroidTtsSpeaker
import com.example.speech.MyVoiceCatalog
import com.example.speech.MyVoiceClipPlayer
import com.example.speech.MyVoiceCrypto
import com.example.speech.MyVoiceMetadata
import com.example.speech.MyVoiceRecorder
import com.example.speech.PocketTtsDownloadManager
import com.example.speech.RecordedVoiceTake
import com.example.speech.VoiceDownloadState
import com.example.speech.VoiceDownloadStatus
import com.example.speech.VoiceOutputStore
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.NeonSelectedCheckmark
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun MyVoiceSection(
    previewSpeaker: AndroidTtsSpeaker,
    isActiveSpeaker: Boolean,
    speechRate: Float,
    pocketInstalled: Boolean,
    pocketDownloadState: VoiceDownloadState?,
    metadata: MyVoiceMetadata,
    onRefreshState: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val recorder = remember { MyVoiceRecorder() }
    val clipPlayer = remember { MyVoiceClipPlayer() }

    val isRecording by recorder.isRecording.collectAsState()
    val micLevel by recorder.level.collectAsState()
    val elapsedSeconds by recorder.elapsedSeconds.collectAsState()
    val isPlayingClip by clipPlayer.isPlaying.collectAsState()
    val isSpeakingTts by previewSpeaker.isSpeaking.collectAsState()

    var consentChecked by remember(metadata.consentAccepted) { mutableStateOf(metadata.consentAccepted) }
    var draftTake by remember { mutableStateOf<RecordedVoiceTake?>(null) }
    var testSentence by remember { mutableStateOf(MyVoiceCatalog.DEFAULT_TEST_SENTENCE) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var alsoDeleteModelOnConfirm by remember { mutableStateOf(false) }
    var isSavingTake by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }

    DisposableEffect(recorder, clipPlayer) {
        onDispose {
            recorder.release()
            clipPlayer.stop()
        }
    }

    LaunchedEffect(pocketInstalled) {
        if (!pocketInstalled && isActiveSpeaker) {
            onRefreshState()
        }
    }

    fun startRecordingInternal() {
        errorMessage = null
        statusMessage = null
        clipPlayer.stop()
        previewSpeaker.interrupt()
        MyVoiceCrypto.zeroOut(draftTake?.wavBytes)
        draftTake = null
        recorder.start(
            scope = scope,
            onFinished = { take ->
                draftTake = take
                statusMessage = "Recorded ${String.format(Locale.US, "%.1f", take.quality.durationSeconds)}s mono WAV. Review and tap Save."
            },
            onError = { msg -> errorMessage = msg },
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startRecordingInternal()
        } else {
            errorMessage = "Microphone permission is required to record your voice sample."
        }
    }

    fun onRecordPressed() {
        if (!consentChecked) {
            errorMessage = "Please check the consent box before recording."
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startRecordingInternal()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val isDownloading = pocketDownloadState?.status in setOf(
        VoiceDownloadStatus.QUEUED,
        VoiceDownloadStatus.DOWNLOADING,
        VoiceDownloadStatus.EXTRACTING,
    )
    val isFailedOrCancelled = !pocketInstalled && pocketDownloadState?.status in setOf(
        VoiceDownloadStatus.FAILED,
        VoiceDownloadStatus.CANCELLED,
    )
    val canUseMyVoice = pocketInstalled && metadata.hasSavedRecording && metadata.consentAccepted
    val testHasDevanagari = remember(testSentence) { MyVoiceCatalog.containsDevanagari(testSentence) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NeonGlassCard(
            cornerRadius = 16.dp,
            accent = when {
                isActiveSpeaker -> HorizonCyan
                canUseMyVoice -> NeonBlue
                else -> AuroraIndigo
            },
            secondaryAccent = NeonBlue,
            highlighted = isActiveSpeaker,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("my_voice_card"),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                // Compact single-row horizontal header (tap to expand/collapse controls)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clickable { expanded = !expanded }
                        .testTag("my_voice_expand_row"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background((if (isActiveSpeaker) HorizonCyan else AuroraIndigo).copy(alpha = 0.16f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (isActiveSpeaker) HorizonCyan else AuroraIndigo,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.my_voice_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = StarlightWhite,
                            maxLines = 1,
                        )
                        val meta = when {
                            isDownloading && pocketDownloadState != null ->
                                "Downloading ${pocketDownloadState.progressPercent}%"
                            isActiveSpeaker -> "Pocket TTS · English"
                            pocketInstalled -> "Installed · EN only"
                            else -> "Pocket TTS · ${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL} · EN"
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDownloading) HorizonCyan else StarlightMuted,
                            maxLines = 1,
                        )
                    }
                    if (isActiveSpeaker) {
                        NeonSelectedCheckmark(
                            accent = SignalEmerald,
                            contentDescription = "My Voice selected",
                            modifier = Modifier.size(22.dp),
                        )
                    } else if (!pocketInstalled && !isDownloading) {
                        CompactRowActionChip(
                            label = if (isFailedOrCancelled) "Retry" else "Install",
                            accent = if (isFailedOrCancelled) SignalAmber else HorizonCyan,
                            icon = if (isFailedOrCancelled) Icons.Rounded.Refresh else Icons.Rounded.Download,
                            onClick = { PocketTtsDownloadManager.enqueueDownload(context) },
                            testTag = "my_voice_quick_install_button",
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse My Voice" else "Expand My Voice",
                        tint = StarlightMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }

                AnimatedVisibility(visible = expanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(bottom = 10.dp),
                    ) {
                // Privacy notice banner
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DeepSpace.copy(alpha = 0.65f))
                        .border(1.dp, SignalEmerald.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = SignalEmerald,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.my_voice_privacy_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }

                // ── Setup / Download Pocket TTS ──
                when {
                    isDownloading && pocketDownloadState != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (pocketDownloadState.status == VoiceDownloadStatus.QUEUED) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = AuroraIndigo,
                                    trackColor = DeepSpace.copy(alpha = 0.8f),
                                )
                                Text(
                                    text = "Waiting for network to download Pocket TTS (${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL})…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HorizonCyan,
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { pocketDownloadState.progressPercent.coerceIn(0, 100) / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = AuroraIndigo,
                                    trackColor = DeepSpace.copy(alpha = 0.8f),
                                )
                                val detail = when {
                                    pocketDownloadState.status == VoiceDownloadStatus.EXTRACTING ->
                                        "Extracting Pocket TTS… ${pocketDownloadState.progressPercent}%"
                                    pocketDownloadState.totalBytes > 0L ->
                                        "Downloading Pocket TTS… ${pocketDownloadState.progressPercent}% (${formatBytesMb(pocketDownloadState.bytesRead)} / ${formatBytesMb(pocketDownloadState.totalBytes)})"
                                    else -> "Downloading Pocket TTS… ${pocketDownloadState.progressPercent}%"
                                }
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HorizonCyan,
                                )
                            }
                            NeonGlassOutlinedButton(
                                onClick = { PocketTtsDownloadManager.cancelDownload(context) },
                                accent = SignalCrimson,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("my_voice_cancel_download_button"),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    isFailedOrCancelled && pocketDownloadState != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = pocketDownloadState.errorMessage ?: "Download interrupted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalAmber,
                            )
                            NeonGlassOutlinedButton(
                                onClick = { PocketTtsDownloadManager.enqueueDownload(context) },
                                accent = SignalAmber,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("my_voice_retry_download_button"),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry Install (${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL})", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    !pocketInstalled -> {
                        NeonGlassOutlinedButton(
                            onClick = { PocketTtsDownloadManager.enqueueDownload(context) },
                            accent = AuroraIndigo,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("my_voice_install_button"),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Install Pocket TTS (${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL})",
                                color = StarlightWhite,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                NeonGlassDivider()

                // ── Consent Checkbox ──
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            val next = !consentChecked
                            consentChecked = next
                            MyVoiceCatalog.saveConsent(context, next)
                            if (next) errorMessage = null
                            onRefreshState()
                        }
                        .padding(end = 8.dp)
                        .testTag("my_voice_consent_row"),
                ) {
                    Checkbox(
                        checked = consentChecked,
                        onCheckedChange = { checked ->
                            consentChecked = checked
                            MyVoiceCatalog.saveConsent(context, checked)
                            if (checked) errorMessage = null
                            onRefreshState()
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = SignalEmerald,
                            uncheckedColor = StarlightMuted,
                            checkmarkColor = DeepSpace,
                        ),
                        modifier = Modifier.testTag("my_voice_consent_checkbox"),
                    )
                    Text(
                        text = stringResource(R.string.my_voice_consent_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StarlightWhite,
                    )
                }

                // ── Recording Prompt & Controls ──
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DeepSpace.copy(alpha = 0.72f))
                        .border(1.dp, BorderSubtle.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        text = "READ ALOUD FOR ~10 SECONDS (MONO WAV)",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.0.sp,
                        color = HorizonCyan,
                    )
                    Text(
                        text = "“${stringResource(R.string.my_voice_prompt_sentence)}”",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StarlightWhite,
                    )

                    if (isRecording) {
                        LinearProgressIndicator(
                            progress = { micLevel.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = SignalEmerald,
                            trackColor = BorderSubtle.copy(alpha = 0.35f),
                        )
                        Text(
                            text = String.format(Locale.US, "Recording… %.1fs / %.0fs", elapsedSeconds, MyVoiceCatalog.MAX_RECORDING_SECONDS),
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalEmerald,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isRecording) {
                            NeonGlassOutlinedButton(
                                onClick = { recorder.stop() },
                                accent = SignalCrimson,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("my_voice_stop_recording_button"),
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop Recording", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            NeonGlassOutlinedButton(
                                onClick = { onRecordPressed() },
                                accent = if (consentChecked) HorizonCyan else BorderSubtle,
                                enabled = consentChecked,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("my_voice_record_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = null,
                                    tint = if (consentChecked) HorizonCyan else StarlightMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (draftTake != null || metadata.hasSavedRecording) "Re-record" else "Record My Voice",
                                    color = if (consentChecked) StarlightWhite else StarlightMuted,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                // ── Quality warnings & Draft Review (Play, Re-record, Save) ──
                val take = draftTake
                AnimatedVisibility(visible = take != null) {
                    if (take != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (take.quality.hasWarnings) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SignalAmber.copy(alpha = 0.12f))
                                        .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                        .padding(12.dp)
                                        .testTag("my_voice_quality_warnings"),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = "Recording quality warning",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SignalAmber,
                                        )
                                    }
                                    take.quality.warnings.forEach { warning ->
                                        Text(
                                            text = "• $warning",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightWhite,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Quality looks good (%.1fs · %d kHz mono).",
                                        take.quality.durationSeconds,
                                        take.sampleRate / 1000,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SignalEmerald,
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                NeonGlassOutlinedButton(
                                    onClick = {
                                        if (isPlayingClip) {
                                            clipPlayer.stop()
                                        } else {
                                            previewSpeaker.interrupt()
                                            clipPlayer.playWav(scope, take.wavBytes)
                                        }
                                    },
                                    accent = NeonBlue,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("my_voice_play_draft_button"),
                                ) {
                                    Icon(
                                        imageVector = if (isPlayingClip) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isPlayingClip) "Stop" else "Play", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                                }
                                NeonGlassOutlinedButton(
                                    onClick = { onRecordPressed() },
                                    accent = SignalAmber,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("my_voice_rerecord_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Re-record", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                                }
                                NeonGlassOutlinedButton(
                                    onClick = {
                                        if (isSavingTake) return@NeonGlassOutlinedButton
                                        isSavingTake = true
                                        clipPlayer.stop()
                                        val wavCopy = take.wavBytes.copyOf()
                                        scope.launch {
                                            val saved = withContext(Dispatchers.IO) {
                                                try {
                                                    MyVoiceCatalog.saveEncryptedRecording(
                                                        context = context,
                                                        wavBytes = wavCopy,
                                                        durationSeconds = take.quality.durationSeconds,
                                                        sampleRate = take.sampleRate,
                                                    )
                                                } finally {
                                                    MyVoiceCrypto.zeroOut(wavCopy)
                                                }
                                            }
                                            isSavingTake = false
                                            if (saved) {
                                                MyVoiceCrypto.zeroOut(take.wavBytes)
                                                draftTake = null
                                                previewSpeaker.invalidateMyVoice()
                                                statusMessage = "Voice encrypted & saved privately on device."
                                                errorMessage = null
                                                onRefreshState()
                                            } else {
                                                errorMessage = "Could not encrypt and save your voice recording. Please try again."
                                            }
                                        }
                                    },
                                    enabled = !isSavingTake,
                                    accent = SignalEmerald,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("my_voice_save_button"),
                                ) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isSavingTake) "Saving…" else "Save", color = StarlightWhite, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // ── Saved Recording Actions & Test My Voice ──
                if (metadata.hasSavedRecording) {
                    NeonGlassDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Saved sample · %.1fs · %d kHz · Encrypted",
                                metadata.durationSeconds,
                                metadata.sampleRate / 1000,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalEmerald,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        NeonGlassOutlinedButton(
                            onClick = {
                                if (VoiceOutputStore.selectMyVoice(context)) {
                                    statusMessage = "My Voice is now active for English speech."
                                    onRefreshState()
                                } else {
                                    errorMessage = "Install Pocket TTS and accept consent to use My Voice."
                                }
                            },
                            accent = if (isActiveSpeaker) SignalEmerald else HorizonCyan,
                            enabled = canUseMyVoice,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("my_voice_use_button"),
                        ) {
                            if (isActiveSpeaker) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = if (isActiveSpeaker) "Active" else "Use My Voice",
                                color = if (canUseMyVoice) StarlightWhite else StarlightMuted,
                                fontWeight = if (isActiveSpeaker) FontWeight.Bold else FontWeight.SemiBold,
                            )
                        }

                        NeonGlassOutlinedButton(
                            onClick = {
                                if (isPlayingClip) {
                                    clipPlayer.stop()
                                } else {
                                    scope.launch {
                                        val decrypted = withContext(Dispatchers.IO) {
                                            MyVoiceCatalog.loadDecryptedRecording(context)
                                        }
                                        if (decrypted != null) {
                                            previewSpeaker.interrupt()
                                            clipPlayer.playWav(scope, decrypted, zeroBytesOnFinish = true)
                                        } else {
                                            errorMessage = "Unable to decrypt saved recording. Please re-record and save again."
                                        }
                                    }
                                }
                            },
                            accent = NeonBlue,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("my_voice_play_saved_button"),
                        ) {
                            Icon(
                                imageVector = if (isPlayingClip) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = HorizonCyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPlayingClip) "Stop" else "Play", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Test My Voice typed sentence
                    OutlinedTextField(
                        value = testSentence,
                        onValueChange = { testSentence = it },
                        label = { Text("Sentence to speak") },
                        singleLine = false,
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HorizonCyan,
                            unfocusedBorderColor = BorderSubtle.copy(alpha = 0.6f),
                            focusedTextColor = StarlightWhite,
                            unfocusedTextColor = StarlightWhite,
                            focusedLabelColor = HorizonCyan,
                            unfocusedLabelColor = StarlightMuted,
                            cursorColor = HorizonCyan,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("my_voice_test_input"),
                    )

                    if (testHasDevanagari) {
                        Text(
                            text = stringResource(R.string.my_voice_hindi_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        NeonGlassOutlinedButton(
                            onClick = {
                                errorMessage = null
                                clipPlayer.stop()
                                previewSpeaker.speakWithMyVoice(
                                    text = testSentence,
                                    speed = speechRate,
                                    onError = { msg -> errorMessage = msg },
                                )
                            },
                            accent = SignalEmerald,
                            enabled = pocketInstalled && testSentence.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("my_voice_test_button"),
                        ) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.my_voice_test_button), color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }

                        if (isSpeakingTts) {
                            NeonGlassOutlinedButton(
                                onClick = { previewSpeaker.interrupt() },
                                accent = SignalCrimson,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("my_voice_stop_tts_button"),
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // Feedback messages
                statusMessage?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = SignalEmerald)
                }
                errorMessage?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = SignalAmber)
                }

                // Delete my voice button (always visible if any recording, draft, consent, or model exists)
                if (metadata.hasSavedRecording || draftTake != null || pocketInstalled) {
                    NeonGlassOutlinedButton(
                        onClick = {
                            alsoDeleteModelOnConfirm = false
                            showDeleteDialog = true
                        },
                        accent = SignalCrimson,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("my_voice_delete_button"),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.my_voice_delete_button), color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                    }
                }
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = DeepSpace,
            title = {
                Text("Delete my voice?", color = StarlightWhite, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "This permanently removes your encrypted voice recording, consent preference, and all temporary files from this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StarlightMuted,
                    )
                    if (pocketInstalled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { alsoDeleteModelOnConfirm = !alsoDeleteModelOnConfirm },
                        ) {
                            Checkbox(
                                checked = alsoDeleteModelOnConfirm,
                                onCheckedChange = { alsoDeleteModelOnConfirm = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = SignalCrimson,
                                    uncheckedColor = StarlightMuted,
                                ),
                            )
                            Text(
                                text = "Also remove Pocket TTS model (${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL})",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightWhite,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        val deleteModel = alsoDeleteModelOnConfirm
                        recorder.stop()
                        clipPlayer.stop()
                        previewSpeaker.interrupt()
                        previewSpeaker.invalidateMyVoice()
                        val oldDraft = draftTake
                        draftTake = null
                        MyVoiceCrypto.zeroOut(oldDraft?.wavBytes)
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                MyVoiceCatalog.deleteMyVoiceData(context, alsoDeleteModel = deleteModel)
                            }
                            consentChecked = false
                            statusMessage = if (deleteModel) {
                                "Voice recording, temporary files, and Pocket TTS model deleted."
                            } else {
                                "Voice recording and all temporary files deleted."
                            }
                            errorMessage = null
                            onRefreshState()
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("my_voice_delete_confirm_button"),
                ) {
                    Text("Delete", color = SignalCrimson, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = StarlightMuted)
                }
            },
        )
    }
}

private fun formatBytesMb(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
