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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.speech.MyVoiceClonerEngine
import com.example.speech.MyVoiceCrypto
import com.example.speech.MyVoiceMetadata
import com.example.speech.MyVoiceRecorder
import com.example.speech.PocketTtsDownloadManager
import com.example.speech.RecordedVoiceTake
import com.example.speech.VoiceDownloadState
import com.example.speech.VoiceDownloadStatus
import com.example.speech.VoiceOutputStore
import com.example.speech.ZipVoiceDownloadManager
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
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyVoiceSection(
    previewSpeaker: AndroidTtsSpeaker,
    isActiveSpeaker: Boolean,
    speechRate: Float,
    pocketInstalled: Boolean,
    pocketDownloadState: VoiceDownloadState?,
    metadata: MyVoiceMetadata,
    onRefreshState: () -> Unit,
    zipVoiceSupported: Boolean = false,
    zipVoiceInstalled: Boolean = false,
    zipVoiceDownloadState: VoiceDownloadState? = null,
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
    var recordingImproveIndex by remember { mutableIntStateOf(-1) }
    var showImproveSamples by remember { mutableStateOf(false) }
    var compareStage by remember { mutableStateOf<MyVoiceClonerEngine?>(null) }
    var testSentence by remember { mutableStateOf(MyVoiceCatalog.DEFAULT_TEST_SENTENCE) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var alsoDeleteModelOnConfirm by remember { mutableStateOf(false) }

    DisposableEffect(recorder, clipPlayer) {
        onDispose {
            recorder.release()
            clipPlayer.stop()
            MyVoiceCrypto.zeroOut(draftTake?.wavBytes)
        }
    }

    LaunchedEffect(pocketInstalled, zipVoiceInstalled) {
        if (!pocketInstalled && !zipVoiceInstalled && isActiveSpeaker) {
            onRefreshState()
        }
    }

    fun startRecordingInternal(improveIndex: Int) {
        errorMessage = null
        statusMessage = null
        clipPlayer.stop()
        previewSpeaker.interrupt()
        MyVoiceCrypto.zeroOut(draftTake?.wavBytes)
        draftTake = null
        recordingImproveIndex = improveIndex
        recorder.start(
            scope = scope,
            onFinished = { take ->
                if (improveIndex in MyVoiceCatalog.IMPROVE_SAMPLE_SENTENCES.indices) {
                    val saved = MyVoiceCatalog.saveImproveSample(
                        context = context,
                        sampleIndex = improveIndex,
                        wavBytes = take.wavBytes,
                        durationSeconds = take.quality.durationSeconds,
                        sampleRate = take.sampleRate,
                    )
                    MyVoiceCrypto.zeroOut(take.wavBytes)
                    recordingImproveIndex = -1
                    if (saved) {
                        statusMessage = "Saved sample ${improveIndex + 1}/5. Play to preview or tap Use Best."
                        onRefreshState()
                    } else {
                        errorMessage = "Could not save sample ${improveIndex + 1}."
                    }
                } else {
                    recordingImproveIndex = -1
                    draftTake = take
                    statusMessage = "Recorded ${String.format(Locale.US, "%.1f", take.quality.durationSeconds)}s mono WAV. Review and tap Save."
                }
            },
            onError = { msg ->
                recordingImproveIndex = -1
                errorMessage = msg
            },
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startRecordingInternal(recordingImproveIndex)
        } else {
            recordingImproveIndex = -1
            errorMessage = "Microphone permission is required to record your voice sample."
        }
    }

    fun onRecordPressed(improveIndex: Int = -1) {
        if (!consentChecked) {
            errorMessage = "Please check the consent box before recording."
            return
        }
        recordingImproveIndex = improveIndex
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startRecordingInternal(improveIndex)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val pocketDownloading = pocketDownloadState?.status in setOf(
        VoiceDownloadStatus.QUEUED,
        VoiceDownloadStatus.DOWNLOADING,
        VoiceDownloadStatus.EXTRACTING,
    )
    val pocketFailed = !pocketInstalled && pocketDownloadState?.status in setOf(
        VoiceDownloadStatus.FAILED,
        VoiceDownloadStatus.CANCELLED,
    )
    val zipDownloading = zipVoiceDownloadState?.status in setOf(
        VoiceDownloadStatus.QUEUED,
        VoiceDownloadStatus.DOWNLOADING,
        VoiceDownloadStatus.EXTRACTING,
    )
    val zipFailed = !zipVoiceInstalled && zipVoiceDownloadState?.status in setOf(
        VoiceDownloadStatus.FAILED,
        VoiceDownloadStatus.CANCELLED,
    )
    val anyClonerInstalled = pocketInstalled || (zipVoiceSupported && zipVoiceInstalled)
    val canUseMyVoice = anyClonerInstalled && metadata.hasSavedRecording && metadata.consentAccepted
    val testHasDevanagari = remember(testSentence) { MyVoiceCatalog.containsDevanagari(testSentence) }
    val recordedSamplesCount = metadata.improveSamples.count { it.hasRecording }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NeonSectionHeader(
            title = stringResource(R.string.my_voice_title),
            accent = if (isActiveSpeaker) SignalEmerald else AuroraIndigo,
        )

        NeonGlassCard(
            cornerRadius = 14.dp,
            accent = when {
                isActiveSpeaker -> SignalEmerald
                canUseMyVoice -> HorizonCyan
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
                modifier = Modifier.padding(12.dp),
            ) {
                // Header row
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
                            .background((if (isActiveSpeaker) SignalEmerald else AuroraIndigo).copy(alpha = 0.18f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (isActiveSpeaker) SignalEmerald else AuroraIndigo,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.my_voice_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StarlightWhite,
                        )
                        Text(
                            text = stringResource(R.string.my_voice_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                    }
                    if (isActiveSpeaker) {
                        NeonSelectedCheckmark(contentDescription = "My Voice is active")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NeonGlowBadge(text = "Pocket TTS ${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL}", accent = AuroraIndigo)
                    if (zipVoiceSupported) {
                        NeonGlowBadge(
                            text = if (zipVoiceInstalled && metadata.zipVoiceSpeedSeconds > 0.0) {
                                String.format(Locale.US, "ZipVoice · %.1fs", metadata.zipVoiceSpeedSeconds)
                            } else {
                                "ZipVoice ${MyVoiceCatalog.ZIPVOICE_APPROX_SIZE_LABEL}"
                            },
                            accent = HorizonCyan,
                        )
                    }
                    NeonGlowBadge(text = "English only", accent = NeonBlue)
                    if (isActiveSpeaker) {
                        NeonGlowBadge(text = "Active", accent = SignalEmerald)
                    }
                }

                // Privacy notice banner
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DeepSpace.copy(alpha = 0.65f))
                        .border(1.dp, SignalEmerald.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(15.dp))
                    Text(
                        text = stringResource(R.string.my_voice_privacy_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }

                // ── Setup / Download Pocket TTS ──
                when {
                    pocketDownloading && pocketDownloadState != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { pocketDownloadState.progressPercent.coerceIn(0, 100) / 100f },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                color = AuroraIndigo,
                                trackColor = DeepSpace.copy(alpha = 0.8f),
                            )
                            Text(
                                text = if (pocketDownloadState.status == VoiceDownloadStatus.EXTRACTING) {
                                    "Extracting Pocket TTS… ${pocketDownloadState.progressPercent}%"
                                } else {
                                    "Downloading Pocket TTS… ${pocketDownloadState.progressPercent}%"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = HorizonCyan,
                            )
                            NeonGlassOutlinedButton(
                                onClick = { PocketTtsDownloadManager.cancelDownload(context) },
                                accent = SignalCrimson,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("my_voice_cancel_download_button"),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    pocketFailed && pocketDownloadState != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(pocketDownloadState.errorMessage ?: "Download interrupted.", style = MaterialTheme.typography.bodySmall, color = SignalAmber)
                            NeonGlassOutlinedButton(
                                onClick = { PocketTtsDownloadManager.enqueueDownload(context) },
                                accent = SignalAmber,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("my_voice_retry_download_button"),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry Pocket TTS (${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL})", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    !pocketInstalled -> {
                        NeonGlassOutlinedButton(
                            onClick = { PocketTtsDownloadManager.enqueueDownload(context) },
                            accent = AuroraIndigo,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("my_voice_install_button"),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Install Pocket TTS (${MyVoiceCatalog.POCKET_TTS_APPROX_SIZE_LABEL})", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // ── Setup / Download ZipVoice (ONLY shown on 8 GB+ RAM) ──
                if (zipVoiceSupported) {
                    when {
                        zipDownloading && zipVoiceDownloadState != null -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                LinearProgressIndicator(
                                    progress = { zipVoiceDownloadState.progressPercent.coerceIn(0, 100) / 100f },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                    color = HorizonCyan,
                                    trackColor = DeepSpace.copy(alpha = 0.8f),
                                )
                                Text(
                                    text = if (zipVoiceDownloadState.status == VoiceDownloadStatus.EXTRACTING) {
                                        "Extracting ZipVoice & testing speed… ${zipVoiceDownloadState.progressPercent}%"
                                    } else {
                                        "Downloading ZipVoice + vocoder… ${zipVoiceDownloadState.progressPercent}%"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HorizonCyan,
                                )
                                NeonGlassOutlinedButton(
                                    onClick = { ZipVoiceDownloadManager.cancelDownload(context) },
                                    accent = SignalCrimson,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("zipvoice_cancel_download_button"),
                                ) {
                                    Text("Cancel ZipVoice", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        zipFailed && zipVoiceDownloadState != null -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(zipVoiceDownloadState.errorMessage ?: "ZipVoice download interrupted.", style = MaterialTheme.typography.bodySmall, color = SignalAmber)
                                NeonGlassOutlinedButton(
                                    onClick = { ZipVoiceDownloadManager.enqueueDownload(context) },
                                    accent = SignalAmber,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("zipvoice_retry_download_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Retry ZipVoice (${MyVoiceCatalog.ZIPVOICE_APPROX_SIZE_LABEL})", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        !zipVoiceInstalled -> {
                            NeonGlassOutlinedButton(
                                onClick = { ZipVoiceDownloadManager.enqueueDownload(context) },
                                accent = HorizonCyan,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("zipvoice_install_button"),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Install ZipVoice (8 GB+ RAM · ${MyVoiceCatalog.ZIPVOICE_APPROX_SIZE_LABEL})", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // Active Cloner Selector (Pocket vs ZipVoice) when both or ZipVoice is installed
                    if (pocketInstalled && zipVoiceInstalled) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            MyVoiceClonerEngine.entries.forEach { engine ->
                                val selected = metadata.preferredCloner == engine
                                NeonGlassOutlinedButton(
                                    onClick = {
                                        MyVoiceCatalog.setPreferredCloner(context, engine)
                                        onRefreshState()
                                        statusMessage = "Preferred cloner saved: ${engine.label}"
                                    },
                                    accent = if (selected) SignalEmerald else BorderSubtle,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("my_voice_prefer_${engine.wire}"),
                                ) {
                                    if (selected) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text(engine.label, color = if (selected) SignalEmerald else StarlightWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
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
                        .clip(RoundedCornerShape(10.dp))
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

                // ── Primary Recording Prompt & Controls ──
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DeepSpace.copy(alpha = 0.72f))
                        .border(1.dp, BorderSubtle.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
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
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightWhite,
                    )

                    if (isRecording && recordingImproveIndex < 0) {
                        LinearProgressIndicator(
                            progress = { micLevel.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = SignalEmerald,
                            trackColor = BorderSubtle.copy(alpha = 0.35f),
                        )
                        Text(
                            text = String.format(Locale.US, "Recording… %.1fs / %.0fs", elapsedSeconds, MyVoiceCatalog.MAX_RECORDING_SECONDS),
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalEmerald,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (isRecording && recordingImproveIndex < 0) {
                            NeonGlassOutlinedButton(
                                onClick = { recorder.stop() },
                                accent = SignalCrimson,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("my_voice_stop_recording_button"),
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop Recording", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            NeonGlassOutlinedButton(
                                onClick = { onRecordPressed(-1) },
                                accent = if (consentChecked) HorizonCyan else BorderSubtle,
                                enabled = consentChecked && !isRecording,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("my_voice_record_button"),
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
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SignalAmber.copy(alpha = 0.12f))
                                        .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                        .padding(10.dp)
                                        .testTag("my_voice_quality_warnings"),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                                        Text("Recording quality warning", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = SignalAmber)
                                    }
                                    take.quality.warnings.forEach { warning ->
                                        Text("• $warning", style = MaterialTheme.typography.bodySmall, color = StarlightWhite)
                                    }
                                }
                            } else {
                                Text(
                                    text = String.format(Locale.US, "Quality looks good (%.1fs · %d kHz mono).", take.quality.durationSeconds, take.sampleRate / 1000),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SignalEmerald,
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                NeonGlassOutlinedButton(
                                    onClick = {
                                        if (isPlayingClip) clipPlayer.stop()
                                        else {
                                            previewSpeaker.interrupt()
                                            clipPlayer.playWav(scope, take.wavBytes)
                                        }
                                    },
                                    accent = NeonBlue,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("my_voice_play_draft_button"),
                                ) {
                                    Icon(if (isPlayingClip) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isPlayingClip) "Stop" else "Play", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                                }
                                NeonGlassOutlinedButton(
                                    onClick = { onRecordPressed(-1) },
                                    accent = SignalAmber,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("my_voice_rerecord_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Re-record", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                                }
                                NeonGlassOutlinedButton(
                                    onClick = {
                                        clipPlayer.stop()
                                        val saved = MyVoiceCatalog.saveEncryptedRecording(
                                            context = context,
                                            wavBytes = take.wavBytes,
                                            durationSeconds = take.quality.durationSeconds,
                                            sampleRate = take.sampleRate,
                                            referenceText = MyVoiceCatalog.RECORDING_PROMPT_SENTENCE,
                                        )
                                        if (saved) {
                                            MyVoiceCrypto.zeroOut(take.wavBytes)
                                            draftTake = null
                                            previewSpeaker.invalidateMyVoice()
                                            statusMessage = "Voice encrypted & saved privately on device."
                                            errorMessage = null
                                            onRefreshState()
                                        } else {
                                            errorMessage = "Could not encrypt and save your voice recording."
                                        }
                                    },
                                    accent = SignalEmerald,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("my_voice_save_button"),
                                ) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Save", color = StarlightWhite, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // ── "Improve my voice" (5 short samples, play preview from each, choose the best; never called "training") ──
                NeonGlassOutlinedButton(
                    onClick = { showImproveSamples = !showImproveSamples },
                    accent = AuroraIndigo,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("my_voice_improve_toggle"),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Improve my voice ($recordedSamplesCount/5 samples)",
                        color = StarlightWhite,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (showImproveSamples) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = StarlightMuted,
                    )
                }

                AnimatedVisibility(visible = showImproveSamples) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DeepSpace.copy(alpha = 0.72f))
                            .border(1.dp, AuroraIndigo.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = "Record up to 5 short samples, preview each take, and pick the clearest one as your active voice.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                        metadata.improveSamples.forEach { sample ->
                            val isRecordingThis = isRecording && recordingImproveIndex == sample.index
                            val isActiveSample = metadata.hasSavedRecording && metadata.referenceText == sample.promptSentence
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(DeepSpace.copy(alpha = 0.85f))
                                    .border(
                                        1.dp,
                                        if (isActiveSample) SignalEmerald.copy(alpha = 0.7f) else BorderSubtle.copy(alpha = 0.35f),
                                        RoundedCornerShape(10.dp),
                                    )
                                    .padding(10.dp)
                                    .testTag("improve_sample_card_${sample.index}"),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Sample ${sample.index + 1}" + if (sample.hasRecording) String.format(Locale.US, " · %.1fs", sample.durationSeconds) else "",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isActiveSample) SignalEmerald else HorizonCyan,
                                    )
                                    if (isActiveSample) {
                                        NeonGlowBadge(text = "Best Selected", accent = SignalEmerald)
                                    }
                                }
                                Text(
                                    text = "“${sample.promptSentence}”",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightWhite.copy(alpha = 0.9f),
                                )
                                if (isRecordingThis) {
                                    LinearProgressIndicator(
                                        progress = { micLevel.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                        color = SignalEmerald,
                                        trackColor = BorderSubtle.copy(alpha = 0.3f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    NeonGlassOutlinedButton(
                                        onClick = {
                                            if (isRecordingThis) recorder.stop()
                                            else onRecordPressed(sample.index)
                                        },
                                        enabled = consentChecked && (!isRecording || isRecordingThis),
                                        accent = if (isRecordingThis) SignalCrimson else HorizonCyan,
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("improve_sample_record_${sample.index}"),
                                    ) {
                                        Text(
                                            text = if (isRecordingThis) "Stop" else if (sample.hasRecording) "Redo" else "Record",
                                            color = StarlightWhite,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    if (sample.hasRecording) {
                                        NeonGlassOutlinedButton(
                                            onClick = {
                                                if (isPlayingClip) clipPlayer.stop()
                                                else {
                                                    val wav = MyVoiceCatalog.loadDecryptedImproveSample(context, sample.index)
                                                    if (wav != null) {
                                                        previewSpeaker.interrupt()
                                                        clipPlayer.playWav(scope, wav)
                                                    } else {
                                                        errorMessage = "Couldn't read sample ${sample.index + 1}."
                                                    }
                                                }
                                            },
                                            accent = NeonBlue,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("improve_sample_play_${sample.index}"),
                                        ) {
                                            Text(if (isPlayingClip) "Stop" else "Preview", color = StarlightWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        NeonGlassOutlinedButton(
                                            onClick = {
                                                if (MyVoiceCatalog.selectBestImproveSample(context, sample.index)) {
                                                    previewSpeaker.invalidateMyVoice()
                                                    statusMessage = "Sample ${sample.index + 1} chosen as best reference."
                                                    onRefreshState()
                                                } else {
                                                    errorMessage = "Couldn't activate sample ${sample.index + 1}."
                                                }
                                            },
                                            accent = SignalEmerald,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("improve_sample_choose_${sample.index}"),
                                        ) {
                                            Text(if (isActiveSample) "Active" else "Use Best", color = if (isActiveSample) SignalEmerald else StarlightWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Saved Recording Actions & Test / Compare My Voice ──
                if (metadata.hasSavedRecording) {
                    NeonGlassDivider()

                    Text(
                        text = String.format(
                            Locale.US,
                            "Saved sample · %.1fs · %d kHz · Encrypted · %s",
                            metadata.durationSeconds,
                            metadata.sampleRate / 1000,
                            metadata.preferredCloner.label,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = SignalEmerald,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        NeonGlassOutlinedButton(
                            onClick = {
                                if (VoiceOutputStore.selectMyVoice(context)) {
                                    statusMessage = "My Voice is now active for English speech."
                                    onRefreshState()
                                } else {
                                    errorMessage = "Install Pocket TTS or ZipVoice and accept consent to use My Voice."
                                }
                            },
                            accent = if (isActiveSpeaker) SignalEmerald else HorizonCyan,
                            enabled = canUseMyVoice,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("my_voice_use_button"),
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
                                    val decrypted = MyVoiceCatalog.loadDecryptedRecording(context)
                                    if (decrypted != null) {
                                        previewSpeaker.interrupt()
                                        clipPlayer.playWav(scope, decrypted)
                                    } else {
                                        errorMessage = "Unable to decrypt saved recording."
                                    }
                                }
                            },
                            accent = NeonBlue,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("my_voice_play_saved_button"),
                        ) {
                            Icon(if (isPlayingClip) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPlayingClip) "Stop" else "Play", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OutlinedTextField(
                        value = testSentence,
                        onValueChange = { testSentence = it },
                        label = { Text("Sentence to speak") },
                        singleLine = false,
                        maxLines = 2,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HorizonCyan,
                            unfocusedBorderColor = BorderSubtle.copy(alpha = 0.6f),
                            focusedTextColor = StarlightWhite,
                            unfocusedTextColor = StarlightWhite,
                            focusedLabelColor = HorizonCyan,
                            unfocusedLabelColor = StarlightMuted,
                            cursorColor = HorizonCyan,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("my_voice_test_input"),
                    )

                    if (testHasDevanagari) {
                        Text(
                            text = stringResource(R.string.my_voice_hindi_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                            enabled = anyClonerInstalled && testSentence.isNotBlank(),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("my_voice_test_button"),
                        ) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.my_voice_test_button), color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                        }

                        if (zipVoiceSupported && pocketInstalled && zipVoiceInstalled) {
                            NeonGlassOutlinedButton(
                                onClick = {
                                    errorMessage = null
                                    clipPlayer.stop()
                                    previewSpeaker.compareMyVoiceEngines(
                                        text = testSentence,
                                        speed = speechRate,
                                        onStage = { stage -> compareStage = stage },
                                        onError = { msg -> errorMessage = msg },
                                    )
                                },
                                accent = AuroraIndigo,
                                enabled = testSentence.isNotBlank() && !testHasDevanagari,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("my_voice_compare_button"),
                            ) {
                                Icon(Icons.Rounded.CompareArrows, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = when (compareStage) {
                                        MyVoiceClonerEngine.POCKET -> "Playing Pocket…"
                                        MyVoiceClonerEngine.ZIPVOICE -> "Playing ZipVoice…"
                                        null -> "Compare"
                                    },
                                    color = StarlightWhite,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        if (isSpeakingTts) {
                            NeonGlassOutlinedButton(
                                onClick = {
                                    compareStage = null
                                    previewSpeaker.interrupt()
                                },
                                accent = SignalCrimson,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("my_voice_stop_tts_button"),
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                statusMessage?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = SignalEmerald)
                }
                errorMessage?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = SignalAmber)
                }

                if (metadata.hasSavedRecording || recordedSamplesCount > 0 || draftTake != null || anyClonerInstalled) {
                    NeonGlassOutlinedButton(
                        onClick = {
                            alsoDeleteModelOnConfirm = false
                            showDeleteDialog = true
                        },
                        accent = SignalCrimson,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("my_voice_delete_button"),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.my_voice_delete_button), color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = DeepSpace,
            title = { Text("Delete my voice?", color = StarlightWhite, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "This permanently removes your encrypted voice recording, all 5 improve samples, consent preference, and all temporary files from this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StarlightMuted,
                    )
                    if (anyClonerInstalled) {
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
                                colors = CheckboxDefaults.colors(checkedColor = SignalCrimson, uncheckedColor = StarlightMuted),
                            )
                            Text(
                                text = "Also remove downloaded cloning models (Pocket TTS / ZipVoice)",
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
                        recorder.stop()
                        clipPlayer.stop()
                        previewSpeaker.interrupt()
                        previewSpeaker.invalidateMyVoice()
                        MyVoiceCrypto.zeroOut(draftTake?.wavBytes)
                        draftTake = null
                        MyVoiceCatalog.deleteMyVoiceData(context, alsoDeleteModel = alsoDeleteModelOnConfirm)
                        consentChecked = false
                        statusMessage = "Voice recording, samples, and temporary files deleted."
                        errorMessage = null
                        onRefreshState()
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("my_voice_delete_confirm_button"),
                ) {
                    Text("Delete", color = SignalCrimson, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel", color = StarlightMuted)
                }
            },
        )
    }
}
