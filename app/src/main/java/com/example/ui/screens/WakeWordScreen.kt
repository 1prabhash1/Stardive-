package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.wakeword.MelFeatureExtractor
import com.example.core.wakeword.WakeTriggerMode
import com.example.core.wakeword.WakeWordClassifier
import com.example.core.wakeword.WakeWordConfig
import com.example.core.wakeword.WakeWordMatch
import com.example.core.wakeword.WakeWordRecorder
import com.example.core.wakeword.WakeWordStore
import com.example.service.WakeWordService
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.components.neonTextFieldColors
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
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun WakeWordScreen(
    onBack: () -> Unit,
    onSetTriggerMode: (WakeTriggerMode) -> Unit,
    onSetAutoStartOnExternalWake: (Boolean) -> Unit,
    onSetEnabled: (Boolean) -> Unit,
    onSetPhrase: (String) -> Unit,
    onAddCustomPhrase: (String) -> Unit,
    onRemoveCustomPhrase: (String) -> Unit,
    onSetSensitivity: (Float) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val config by WakeWordStore.state.collectAsState()
    val serviceListening by WakeWordService.isListening.collectAsState()
    val liveLevel by WakeWordService.liveLevel.collectAsState()

    var phraseDraft by remember(config.phrase) { mutableStateOf(config.phrase) }
    var isRecordingSample by remember { mutableStateOf(false) }
    var isTestingPhrase by remember { mutableStateOf(false) }
    var recordLevel by remember { mutableFloatStateOf(0f) }
    var trainerMessage by remember { mutableStateOf<String?>(null) }
    var trainerIsError by remember { mutableStateOf(false) }
    var lastTestResult by remember { mutableStateOf<WakeWordMatch?>(null) }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
        if (!granted) {
            trainerMessage = "Microphone permission is required to train or listen offline."
            trainerIsError = true
        }
    }

    LaunchedEffect(Unit) {
        WakeWordStore.load(context)
    }

    fun recordEnrollmentSample() {
        if (isRecordingSample || isTestingPhrase) return
        if (!hasMicPermission) {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val wasListening = serviceListening
        if (wasListening) WakeWordService.stop(context)
        isRecordingSample = true
        trainerMessage = "Speak \"${phraseDraft.trim().ifBlank { config.phrase }}\" clearly now…"
        trainerIsError = false
        lastTestResult = null

        scope.launch {
            val pcm = WakeWordRecorder.recordClip(onLevel = { recordLevel = it })
            isRecordingSample = false
            recordLevel = 0f
            if (pcm == null) {
                trainerMessage = "Couldn’t capture audio. Please try again."
                trainerIsError = true
            } else {
                val template = WakeWordClassifier.enrollSample(
                    id = UUID.randomUUID().toString().take(8),
                    pcmSamples = pcm,
                )
                if (template == null) {
                    trainerMessage = "Audio was too quiet or short. Speak clearly near the mic."
                    trainerIsError = true
                } else {
                    WakeWordStore.addTemplate(context, template)
                    val count = WakeWordStore.current(context).templates.size
                    trainerMessage = if (count < 3) {
                        "Saved sample $count. Record ${3 - count} more for better accuracy."
                    } else {
                        "Sample $count saved! You’re ready to test or turn on listening."
                    }
                    trainerIsError = false
                }
            }
            if (wasListening && WakeWordStore.current(context).enabled) {
                WakeWordService.start(context)
            }
        }
    }

    fun runOfflineTest() {
        if (isRecordingSample || isTestingPhrase || !config.isReady) return
        if (!hasMicPermission) {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val wasListening = serviceListening
        if (wasListening) WakeWordService.stop(context)
        isTestingPhrase = true
        trainerMessage = "Say \"${config.phrase}\" to test offline detection…"
        trainerIsError = false
        lastTestResult = null

        scope.launch {
            val pcm = WakeWordRecorder.recordClip(onLevel = { recordLevel = it })
            isTestingPhrase = false
            recordLevel = 0f
            if (pcm == null) {
                trainerMessage = "Couldn’t capture test audio."
                trainerIsError = true
            } else {
                val frames = MelFeatureExtractor.extract(pcm, trim = true)
                if (frames == null) {
                    trainerMessage = "Too quiet to evaluate. Try speaking a bit louder."
                    trainerIsError = true
                } else {
                    val match = WakeWordClassifier.evaluate(
                        candidateFrames = frames,
                        templates = config.templates,
                        sensitivity = config.sensitivity,
                    )
                    lastTestResult = match
                    trainerMessage = if (match.matched) {
                        "Wake word detected offline! (${(match.score * 100).roundToInt()}%)"
                    } else {
                        "No match (${(match.score * 100).roundToInt()}% vs ${(match.threshold * 100).roundToInt()}% needed)."
                    }
                    trainerIsError = !match.matched
                }
            }
            if (wasListening && WakeWordStore.current(context).enabled) {
                WakeWordService.start(context)
            }
        }
    }

    val latestHeatmap = remember(config.templates) {
        config.templates.lastOrNull()?.let { MelFeatureExtractor.toHeatmap(it.frames) }
            ?: emptyList()
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            val isZeroMic = config.triggerMode == WakeTriggerMode.NO_MIC_TRIGGERS
            NeonGlassTopBar(
                title = stringResource(R.string.wake_word_screen_title),
                subtitle = if (isZeroMic) {
                    "Zero background mic · Hey Google & triggers"
                } else {
                    "On-device · No internet required"
                },
                onBack = onBack,
                backTestTag = "wake_word_back_button",
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 600.dp)
                    .fillMaxWidth(),
            ) {
                item {
                    WakeModeSelectorCard(
                        selectedMode = config.triggerMode,
                        onSelectMode = { mode ->
                            if (mode == WakeTriggerMode.NO_MIC_TRIGGERS) {
                                WakeWordService.stop(context)
                            }
                            onSetTriggerMode(mode)
                        },
                    )
                }

                item {
                    CustomWakeWordsPickerCard(
                        activePhrase = config.phrase,
                        customPhrases = config.customPhrases,
                        onSelectPhrase = { word ->
                            val changed = !word.equals(config.phrase, ignoreCase = true)
                            phraseDraft = word
                            onSetPhrase(word)
                            if (changed && !isZeroMic && config.templates.isNotEmpty()) {
                                trainerMessage = "Phrase switched to \"$word\". Re-record samples for best accuracy."
                                trainerIsError = false
                            }
                        },
                        onAddPhrase = { word ->
                            val changed = !word.equals(config.phrase, ignoreCase = true)
                            phraseDraft = word
                            onAddCustomPhrase(word)
                            if (changed && !isZeroMic && config.templates.isNotEmpty()) {
                                trainerMessage = "Added \"$word\". Re-record samples below to match it."
                                trainerIsError = false
                            }
                        },
                        onRemovePhrase = { word ->
                            onRemoveCustomPhrase(word)
                        },
                        helperNote = if (isZeroMic) {
                            "Your chosen wake word updates the Android shortcut label used for quick launch & Hey Google."
                        } else {
                            "Tap a preset or add your own custom words, then record 3 short voice clips below."
                        },
                    )
                }

                if (isZeroMic) {
                    item {
                        ZeroMicWakeSection(
                            activePhrase = config.phrase,
                            autoStartOnExternalWake = config.autoStartOnExternalWake,
                            onSetAutoStartOnExternalWake = onSetAutoStartOnExternalWake,
                        )
                    }
                } else {
                // Master enable card
                item {
                    val accent = if (config.enabled && serviceListening) SignalEmerald else HorizonCyan
                    NeonGlassCard(
                        cornerRadius = 22.dp,
                        accent = accent,
                        highlighted = config.enabled && serviceListening,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable {
                                        if (!config.isReady) {
                                            trainerMessage = "Record at least 1 voice sample below first."
                                            trainerIsError = true
                                        } else if (!config.enabled && !hasMicPermission) {
                                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            onSetEnabled(!config.enabled)
                                        }
                                    },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(accent.copy(alpha = 0.16f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RecordVoiceOver,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Offline Wake-Word Listening",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = StarlightWhite,
                                    )
                                    Text(
                                        text = when {
                                            config.enabled && serviceListening ->
                                                "Listening offline for \"${config.phrase}\""
                                            config.enabled -> "Starting listener…"
                                            !config.isReady -> "Record voice samples below to enable"
                                            else -> "Off · Main AI stays asleep until woken"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (config.enabled && serviceListening) SignalEmerald else StarlightMuted,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                StardiveSliderSwitch(
                                    checked = config.enabled,
                                    onCheckedChange = { wantOn ->
                                        if (wantOn && !config.isReady) {
                                            trainerMessage = "Record at least 1 voice sample below first."
                                            trainerIsError = true
                                        } else if (wantOn && !hasMicPermission) {
                                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            onSetEnabled(wantOn)
                                        }
                                    },
                                    checkedAccent = SignalEmerald,
                                    modifier = Modifier.testTag("wake_word_master_switch"),
                                )
                            }

                            AnimatedVisibility(visible = config.enabled && serviceListening) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LinearProgressIndicator(
                                        progress = { liveLevel },
                                        color = SignalEmerald,
                                        trackColor = DeepSpace,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                    )
                                    Text(
                                        text = "Silence gate active — DSP classifier only runs when speech is heard.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StarlightMuted,
                                    )
                                }
                            }
                        }
                    }
                }

                // Hardware honesty note (Hey Google DSP vs third-party Android app)
                item {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = AuroraIndigo,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = AuroraIndigo,
                                modifier = Modifier.size(18.dp).padding(top = 2.dp),
                            )
                            Text(
                                text = "Android restricts the zero-mic-dot hardware DSP chip (\"Hey Google\") to the built-in system assistant. Stardive uses the lowest-power offline alternative: a silence-gated on-device Mel-spectrogram detector. No audio leaves your phone, and the main AI engine starts only after your phrase is matched.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                            )
                        }
                    }
                }

                // Voice Sample Enrollment + Mel Spectrogram Preview
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        NeonSectionHeader(
                            title = "Voice Samples (${config.templates.size}/${WakeWordStore.MAX_TEMPLATES})",
                            accent = NeonBlue,
                        )
                        NeonGlassCard(cornerRadius = 20.dp, accent = NeonBlue) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Text(
                                    text = "Record 3 short clips saying \"${config.phrase}\" in a normal voice. Only compact frequency heatmaps are saved on-device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )

                                // Mel Spectrogram Heatmap Visualization (Hello Edge pipeline)
                                SpectrogramHeatmap(
                                    heatmap = latestHeatmap,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(84.dp),
                                )

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Button(
                                        onClick = { recordEnrollmentSample() },
                                        enabled = !isRecordingSample && !isTestingPhrase,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = HorizonCyan,
                                            contentColor = DeepSpace,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("wake_word_record_sample_button"),
                                    ) {
                                        if (isRecordingSample) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = DeepSpace,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("Listening…")
                                        } else {
                                            Icon(
                                                Icons.Rounded.Mic,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Record Sample")
                                        }
                                    }

                                    if (config.templates.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = {
                                                WakeWordStore.clearTemplates(context)
                                                WakeWordService.stop(context)
                                                lastTestResult = null
                                                trainerMessage = "Cleared all voice samples."
                                                trainerIsError = false
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("wake_word_clear_samples_button"),
                                        ) {
                                            Text("Clear", color = SignalCrimson)
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = isRecordingSample || isTestingPhrase) {
                                    LinearProgressIndicator(
                                        progress = { recordLevel },
                                        color = HorizonCyan,
                                        trackColor = DeepSpace,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                    )
                                }

                                AnimatedVisibility(visible = trainerMessage != null) {
                                    trainerMessage?.let { msg ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (trainerIsError) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = if (trainerIsError) SignalAmber else SignalEmerald,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = msg,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (trainerIsError) SignalAmber else SignalEmerald,
                                            )
                                        }
                                    }
                                }

                                if (config.templates.isNotEmpty()) {
                                    NeonGlassDivider()
                                    config.templates.forEachIndexed { idx, tpl ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.GraphicEq,
                                                contentDescription = null,
                                                tint = HorizonCyan,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Sample ${idx + 1}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = StarlightWhite,
                                                )
                                                Text(
                                                    text = "${tpl.frames.size} Mel frames · ${(tpl.durationMs / 100f).roundToInt() / 10f}s",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    color = StarlightMuted,
                                                )
                                            }
                                            IconButton(
                                                onClick = { WakeWordStore.removeTemplate(context, tpl.id) },
                                                modifier = Modifier.testTag("wake_word_delete_sample_$idx"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete sample ${idx + 1}",
                                                    tint = StarlightMuted,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Sensitivity & Offline Test
                item {
                    val thresholdPct = (WakeWordClassifier.thresholdForSensitivity(config.sensitivity) * 100).roundToInt()
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        NeonSectionHeader(title = "Sensitivity & Offline Test", accent = SignalEmerald)
                        NeonGlassCard(cornerRadius = 20.dp, accent = SignalEmerald) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = when {
                                            config.sensitivity < 0.35f -> "Strict (fewer false wakes)"
                                            config.sensitivity > 0.72f -> "Sensitive (easier wake)"
                                            else -> "Balanced"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = StarlightWhite,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "Match ≥ $thresholdPct%",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = HorizonCyan,
                                    )
                                }
                                Slider(
                                    value = config.sensitivity,
                                    onValueChange = onSetSensitivity,
                                    valueRange = 0.05f..0.95f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = HorizonCyan,
                                        activeTrackColor = HorizonCyan,
                                        inactiveTrackColor = DeepSpace,
                                    ),
                                    modifier = Modifier.testTag("wake_word_sensitivity_slider"),
                                )

                                OutlinedButton(
                                    onClick = { runOfflineTest() },
                                    enabled = config.isReady && !isRecordingSample && !isTestingPhrase,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("wake_word_test_button"),
                                ) {
                                    if (isTestingPhrase) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = SignalEmerald,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Checking offline…", color = SignalEmerald)
                                    } else {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = if (config.isReady) SignalEmerald else StarlightMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Test Wake Word Offline",
                                            color = if (config.isReady) SignalEmerald else StarlightMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                lastTestResult?.let { match ->
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        LinearProgressIndicator(
                                            progress = { match.score },
                                            color = if (match.matched) SignalEmerald else SignalAmber,
                                            trackColor = DeepSpace,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(3.dp)),
                                        )
                                        Text(
                                            text = "Score: ${(match.score * 100).roundToInt()}% · Threshold: ${(match.threshold * 100).roundToInt()}%",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = if (match.matched) SignalEmerald else SignalAmber,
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
}

@Composable
private fun SpectrogramHeatmap(
    heatmap: List<FloatArray>,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DeepSpace)
            .border(1.dp, BorderSubtle.copy(alpha = 0.6f), RoundedCornerShape(12.dp)),
    ) {
        if (heatmap.isEmpty()) {
            Text(
                text = "Mel-spectrogram preview appears after recording",
                style = MaterialTheme.typography.labelSmall,
                color = StarlightMuted,
            )
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
            ) {
                val cols = heatmap.size
                val rows = heatmap.firstOrNull()?.size ?: return@Canvas
                val cellW = size.width / cols
                val cellH = size.height / rows
                for (c in 0 until cols) {
                    val col = heatmap[c]
                    for (r in 0 until rows) {
                        val v = col[r].coerceIn(0f, 1f)
                        val color = when {
                            v < 0.35f -> lerp(DeepSpace, AuroraIndigo, v / 0.35f)
                            v < 0.7f -> lerp(AuroraIndigo, HorizonCyan, (v - 0.35f) / 0.35f)
                            else -> lerp(HorizonCyan, SignalEmerald, (v - 0.7f) / 0.3f)
                        }
                        // Higher frequencies at top
                        val top = size.height - (r + 1) * cellH
                        drawRect(
                            color = color,
                            topLeft = Offset(c * cellW, top),
                            size = Size(cellW + 0.5f, cellH + 0.5f),
                        )
                    }
                }
            }
        }
    }
}
