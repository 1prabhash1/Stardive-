package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.offline.OfflineDownloadStatus
import com.example.core.offline.OfflineModeStore
import com.example.core.translate.CallSpeaker
import com.example.core.translate.CallSttDownloadState
import com.example.core.translate.CallTranslateBubble
import com.example.core.translate.CallTranslateLanguage
import com.example.core.translate.LiveCallTranscriptStore
import com.example.core.translate.LiveCallTranslateCatalog
import com.example.core.translate.LiveCallTranslateController
import com.example.core.translate.LiveCallTranslateDownloads
import com.example.core.translate.SavedCallTranscript
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveCallTranslateScreen(
    micPermissionGranted: Boolean,
    overlayPermissionGranted: Boolean,
    onRequestMicPermission: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by LiveCallTranslateController.state.collectAsState()
    val savedTranscripts by LiveCallTranscriptStore.transcripts.collectAsState()
    val sttDownloadStates by remember(context) {
        LiveCallTranslateDownloads.observeSttStates(context)
    }.collectAsState(initial = emptyMap())
    val mlKitDownloaded by LiveCallTranslateDownloads.downloadedMlKitLangs.collectAsState()
    val mlKitActiveDownloads by LiveCallTranslateDownloads.activeMlKitDownloads.collectAsState()
    val mlKitError by LiveCallTranslateDownloads.mlKitError.collectAsState()
    val offlineSettings by OfflineModeStore.state.collectAsState()

    var showDownloadsDialog by remember { mutableStateOf(false) }
    var editingBubble by remember { mutableStateOf<CallTranslateBubble?>(null) }
    var editingDraftText by remember { mutableStateOf("") }
    var viewingTranscript by remember { mutableStateOf<SavedCallTranscript?>(null) }

    LaunchedEffect(context) {
        LiveCallTranslateController.init(context)
    }
    LaunchedEffect(sttDownloadStates, mlKitDownloaded) {
        LiveCallTranslateController.refreshReadiness(context)
    }

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.bubbles.size) {
        if (uiState.bubbles.isNotEmpty()) {
            listState.animateScrollToItem(index = 0)
        }
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = "Live Call Translate",
                subtitle = "2nd phone on speaker · 100% on-device mic",
                onBack = onBack,
                backTestTag = "live_call_translate_back",
                actions = {
                    IconButton(
                        onClick = { showDownloadsDialog = true },
                        modifier = Modifier.testTag("live_call_translate_downloads_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Language & speech downloads",
                            tint = HorizonCyan,
                        )
                    }
                },
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Prominent accuracy & financial warning
                item(key = "disclaimer") {
                    NeonGlassCard(
                        cornerRadius = 16.dp,
                        accent = SignalAmber,
                        highlighted = true,
                        fillTop = SignalAmberContainer,
                        fillBottom = DeepSpace.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = LiveCallTranslateCatalog.ACCURACY_DISCLAIMER,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = StarlightWhite,
                            )
                        }
                    }
                }

                // Setup, consent, language pair, speaker switch & Start/Stop
                item(key = "setup_card") {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = if (uiState.isRunning) SignalEmerald else HorizonCyan,
                        highlighted = uiState.isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = null,
                                    tint = HorizonCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Put the phone or WhatsApp call on speaker on a second phone. Audio never leaves this device and is never saved.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            // Languages + Swap
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                LanguageDropdownBox(
                                    label = "Their language",
                                    selected = uiState.theirLanguage,
                                    enabled = !uiState.isRunning,
                                    onSelect = { LiveCallTranslateController.setTheirLanguage(it) },
                                    modifier = Modifier.weight(1f).testTag("their_language_picker"),
                                )
                                IconButton(
                                    onClick = { LiveCallTranslateController.swapLanguages() },
                                    modifier = Modifier.testTag("swap_call_languages_btn"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapHoriz,
                                        contentDescription = "Swap languages",
                                        tint = HorizonCyan,
                                    )
                                }
                                LanguageDropdownBox(
                                    label = "My language",
                                    selected = uiState.myLanguage,
                                    enabled = !uiState.isRunning,
                                    onSelect = { LiveCallTranslateController.setMyLanguage(it) },
                                    modifier = Modifier.weight(1f).testTag("my_language_picker"),
                                )
                            }

                            if (uiState.myLanguage == CallTranslateLanguage.TELUGU ||
                                uiState.theirLanguage == CallTranslateLanguage.TELUGU
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable {
                                            LiveCallTranslateController.setPreferWhisperForTelugu(!uiState.preferWhisperForTelugu)
                                        },
                                ) {
                                    Text(
                                        text = "Use Whisper Small (Experimental) for Telugu instead of Vosk",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        modifier = Modifier.weight(1f),
                                    )
                                    StardiveSliderSwitch(
                                        checked = uiState.preferWhisperForTelugu,
                                        onCheckedChange = { LiveCallTranslateController.setPreferWhisperForTelugu(it) },
                                        checkedAccent = HorizonCyan,
                                    )
                                }
                            }

                            // Readiness + quick download row
                            val ready = uiState.readiness
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = if (ready.allReady) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = if (ready.allReady) SignalEmerald else SignalAmber,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (ready.allReady) {
                                        "Offline speech & translation ready for ${uiState.theirLanguage.displayName} ↔ ${uiState.myLanguage.displayName}"
                                    } else {
                                        "Needed: ${ready.missingItems.joinToString(", ")}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ready.allReady) SignalEmerald else SignalAmber,
                                    modifier = Modifier.weight(1f),
                                )
                                NeonGlassOutlinedButton(
                                    onClick = {
                                        if (ready.allReady) {
                                            showDownloadsDialog = true
                                        } else {
                                            enqueueMissingForCurrentPair(
                                                context = context,
                                                scope = scope,
                                                myLang = uiState.myLanguage,
                                                theirLang = uiState.theirLanguage,
                                                preferWhisperTe = uiState.preferWhisperForTelugu,
                                                wifiOnly = offlineSettings.wifiOnlyDownloads,
                                            )
                                            showDownloadsDialog = true
                                        }
                                    },
                                    accent = HorizonCyan,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("call_translate_packs_btn"),
                                ) {
                                    Text(if (ready.allReady) "Packs" else "Download")
                                }
                            }

                            // Speaker switch (OFF by default, disabled when no offline voice matches)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(enabled = uiState.speakerVoiceAvailable) {
                                        LiveCallTranslateController.setSpeakerSwitchEnabled(!uiState.speakerSwitchEnabled)
                                    }
                                    .testTag("speaker_switch_row"),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Speak translation aloud",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (uiState.speakerVoiceAvailable) StarlightWhite else StarlightMuted,
                                    )
                                    Text(
                                        text = "${uiState.speakerVoiceDescription} · Pauses mic while speaking",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                                StardiveSliderSwitch(
                                    checked = uiState.speakerSwitchEnabled && uiState.speakerVoiceAvailable,
                                    enabled = uiState.speakerVoiceAvailable,
                                    onCheckedChange = { LiveCallTranslateController.setSpeakerSwitchEnabled(it) },
                                    checkedAccent = SignalEmerald,
                                    modifier = Modifier.testTag("speaker_switch_toggle"),
                                )
                            }

                            // Consent checkbox (required before Start)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(enabled = !uiState.isRunning) {
                                        LiveCallTranslateController.setConsentChecked(!uiState.consentChecked)
                                    }
                                    .testTag("call_consent_row"),
                            ) {
                                Checkbox(
                                    checked = uiState.consentChecked,
                                    onCheckedChange = if (!uiState.isRunning) {
                                        { LiveCallTranslateController.setConsentChecked(it) }
                                    } else {
                                        null
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = SignalEmerald,
                                        checkmarkColor = Obsidian,
                                    ),
                                    modifier = Modifier.testTag("call_consent_checkbox"),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = LiveCallTranslateCatalog.CONSENT_CHECKBOX_LABEL,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightWhite,
                                )
                            }

                            if (!micPermissionGranted) {
                                NeonGlassOutlinedButton(
                                    onClick = onRequestMicPermission,
                                    accent = SignalAmber,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Text("Allow Microphone Permission")
                                }
                            }

                            // Primary Start / Pause / Stop / Popup buttons
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (!uiState.isRunning) {
                                    Button(
                                        onClick = {
                                            LiveCallTranslateController.startSession(context, micPermissionGranted)
                                        },
                                        enabled = uiState.consentChecked && micPermissionGranted && ready.allReady,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SignalEmerald,
                                            contentColor = Obsidian,
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("live_call_start_btn"),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Start", fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    NeonGlassOutlinedButton(
                                        onClick = { LiveCallTranslateController.togglePause() },
                                        accent = SignalAmber,
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("live_call_pause_btn"),
                                    ) {
                                        Icon(
                                            if (uiState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (uiState.isPaused) "Resume" else "Pause")
                                    }
                                    Button(
                                        onClick = { LiveCallTranslateController.stopSession() },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SignalCrimson,
                                            contentColor = StarlightWhite,
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("live_call_stop_btn"),
                                    ) {
                                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Stop", fontWeight = FontWeight.Bold)
                                    }
                                }

                                NeonGlassOutlinedButton(
                                    onClick = {
                                        if (overlayPermissionGranted) {
                                            LiveCallTranslateController.showOverlay(context)
                                        } else {
                                            onOpenOverlaySettings()
                                        }
                                    },
                                    accent = HorizonCyan,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("live_call_popup_btn"),
                                ) {
                                    Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (overlayPermissionGranted) "Floating Popup" else "Enable Popup")
                                }
                            }

                            uiState.errorMessage?.let { err ->
                                Text(text = err, style = MaterialTheme.typography.bodySmall, color = SignalCrimson)
                            }
                            uiState.savedTranscriptNotice?.let { ok ->
                                Text(text = ok, style = MaterialTheme.typography.bodySmall, color = SignalEmerald)
                            }
                        }
                    }
                }

                // Live Chat Window (Active Speaker toggle, partial preview, bubbles, Copy/Clear/Save)
                item(key = "live_chat_window") {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = HorizonCyan,
                        modifier = Modifier.fillMaxWidth().testTag("live_call_chat_card"),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Live Conversation",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = StarlightWhite,
                                )
                                NeonGlowBadge(
                                    text = when {
                                        uiState.isSpeakingTts -> "Speaking…"
                                        uiState.isRunning && !uiState.isPaused -> "Live"
                                        uiState.isPaused -> "Paused"
                                        else -> "Idle"
                                    },
                                    accent = if (uiState.isRunning && !uiState.isPaused) SignalEmerald else HorizonCyan,
                                )
                            }

                            // Big Speaker Selector Buttons
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                val otherActive = uiState.activeSpeaker == CallSpeaker.OTHER_PERSON
                                Button(
                                    onClick = { LiveCallTranslateController.setActiveSpeaker(CallSpeaker.OTHER_PERSON) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (otherActive) HorizonCyan else DeepSpace,
                                        contentColor = if (otherActive) Obsidian else StarlightWhite,
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .testTag("other_speaking_btn"),
                                ) {
                                    Text(
                                        text = "Other is speaking\n(${uiState.theirLanguage.displayName})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                Button(
                                    onClick = { LiveCallTranslateController.setActiveSpeaker(CallSpeaker.YOU) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (!otherActive) SignalEmerald else DeepSpace,
                                        contentColor = if (!otherActive) Obsidian else StarlightWhite,
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .testTag("i_am_speaking_btn"),
                                ) {
                                    Text(
                                        text = "I am speaking\n(${uiState.myLanguage.displayName})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }

                            // Live partial text
                            if (uiState.livePartialText.isNotBlank() || uiState.isRunning) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(DeepSpace.copy(alpha = 0.7f))
                                        .border(1.dp, HorizonCyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                        .padding(10.dp),
                                ) {
                                    Text(
                                        text = if (uiState.livePartialText.isNotBlank()) {
                                            "Hearing: ${uiState.livePartialText}"
                                        } else {
                                            uiState.statusNote
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = HorizonCyan,
                                    )
                                }
                            }

                            // Chat bubbles
                            if (uiState.bubbles.isEmpty()) {
                                Text(
                                    text = "Spoken sentences appear here as chat bubbles (Other on the left, You on the right). Tap any bubble to edit and retranslate.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    uiState.bubbles.forEach { bubble ->
                                        CallBubbleItem(
                                            bubble = bubble,
                                            onClick = {
                                                editingBubble = bubble
                                                editingDraftText = bubble.originalText
                                            },
                                        )
                                    }
                                }
                            }

                            // Clear / Copy / Save actions
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                NeonGlassOutlinedButton(
                                    onClick = { LiveCallTranslateController.clearSessionBubbles() },
                                    enabled = uiState.bubbles.isNotEmpty(),
                                    accent = StarlightMuted,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("live_call_clear_btn"),
                                ) {
                                    Icon(Icons.Rounded.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Clear")
                                }
                                NeonGlassOutlinedButton(
                                    onClick = { LiveCallTranslateController.copyAllToClipboard(context) },
                                    enabled = uiState.bubbles.isNotEmpty(),
                                    accent = HorizonCyan,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("live_call_copy_btn"),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy")
                                }
                                NeonGlassOutlinedButton(
                                    onClick = { LiveCallTranslateController.saveEncryptedTranscript(context) },
                                    enabled = uiState.bubbles.isNotEmpty(),
                                    accent = SignalEmerald,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("live_call_save_btn"),
                                ) {
                                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Save")
                                }
                            }
                        }
                    }
                }

                // Saved Encrypted Transcripts
                if (savedTranscripts.isNotEmpty()) {
                    item(key = "saved_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        ) {
                            Text(
                                text = "Saved Transcripts (Encrypted)",
                                style = MaterialTheme.typography.titleSmall,
                                color = StarlightWhite,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(
                                onClick = { LiveCallTranscriptStore.deleteAllTranscripts(context) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Delete All", color = SignalCrimson)
                            }
                        }
                    }
                    items(savedTranscripts, key = { it.id }) { transcript ->
                        NeonGlassCard(
                            cornerRadius = 14.dp,
                            accent = AuroraIndigo,
                            onClick = { viewingTranscript = transcript },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = transcript.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = StarlightWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${transcript.bubbles.size} message(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val export = LiveCallTranscriptStore.formatPlainTextExport(transcript)
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, transcript.title)
                                            putExtra(Intent.EXTRA_TEXT, export)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Export Transcript"))
                                    },
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Export transcript", tint = HorizonCyan)
                                }
                                IconButton(
                                    onClick = { LiveCallTranscriptStore.deleteTranscript(context, transcript.id) },
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete transcript", tint = SignalCrimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Edit & Retranslate bubble dialog
    val activeEdit = editingBubble
    if (activeEdit != null) {
        AlertDialog(
            onDismissRequest = { editingBubble = null },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Edit & Retranslate", color = StarlightWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Original (${activeEdit.sourceLanguage.displayName}) → ${activeEdit.targetLanguage.displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                    OutlinedTextField(
                        value = editingDraftText,
                        onValueChange = { editingDraftText = it },
                        colors = neonTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("edit_bubble_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        LiveCallTranslateController.editBubbleAndRetranslate(activeEdit.id, editingDraftText)
                        editingBubble = null
                    },
                ) {
                    Text("Retranslate", color = HorizonCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBubble = null }) {
                    Text("Cancel", color = StarlightMuted)
                }
            },
        )
    }

    // View saved transcript dialog
    val viewTr = viewingTranscript
    if (viewTr != null) {
        val text = remember(viewTr) { LiveCallTranscriptStore.formatPlainTextExport(viewTr) }
        AlertDialog(
            onDismissRequest = { viewingTranscript = null },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(20.dp),
            title = { Text(viewTr.title, color = StarlightWhite) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    item {
                        Text(text = text, style = MaterialTheme.typography.bodySmall, color = StarlightWhite)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText(viewTr.title, text))
                        viewingTranscript = null
                    },
                ) {
                    Text("Copy", color = HorizonCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewingTranscript = null }) {
                    Text("Close", color = StarlightMuted)
                }
            },
        )
    }

    // Downloads Manager Dialog
    if (showDownloadsDialog) {
        LiveCallDownloadsDialog(
            myLanguage = uiState.myLanguage,
            theirLanguage = uiState.theirLanguage,
            sttStates = sttDownloadStates,
            mlKitDownloaded = mlKitDownloaded,
            mlKitActive = mlKitActiveDownloads,
            mlKitError = mlKitError,
            wifiOnly = offlineSettings.wifiOnlyDownloads,
            onDismiss = { showDownloadsDialog = false },
            onDownloadMlKit = { lang ->
                scope.launch {
                    LiveCallTranslateDownloads.downloadMlKitLanguage(lang, offlineSettings.wifiOnlyDownloads)
                }
            },
            onDeleteMlKit = { lang ->
                scope.launch { LiveCallTranslateDownloads.deleteMlKitLanguage(lang) }
            },
        )
    }
}

@Composable
private fun LanguageDropdownBox(
    label: String,
    selected: CallTranslateLanguage,
    enabled: Boolean,
    onSelect: (CallTranslateLanguage) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            onClick = { if (enabled) expanded = true },
            shape = RoundedCornerShape(14.dp),
            color = DeepSpace.copy(alpha = 0.72f),
            border = androidx.compose.foundation.BorderStroke(1.dp, HorizonCyan.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = StarlightMuted)
                Text(
                    text = "${selected.displayName} (${selected.nativeLabel})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = StarlightWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            CallTranslateLanguage.entries.forEach { lang ->
                DropdownMenuItem(
                    text = {
                        val badge = if (lang.voskModelId != null) "Vosk" else "Whisper Exp."
                        Text("${lang.displayName} · ${lang.nativeLabel} ($badge)")
                    },
                    onClick = {
                        expanded = false
                        onSelect(lang)
                    },
                )
            }
        }
    }
}

@Composable
private fun CallBubbleItem(
    bubble: CallTranslateBubble,
    onClick: () -> Unit,
) {
    val isOther = bubble.speaker == CallSpeaker.OTHER_PERSON
    val timeStr = remember(bubble.timestampMs) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(bubble.timestampMs))
    }
    Column(
        horizontalAlignment = if (isOther) Alignment.Start else Alignment.End,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            color = if (isOther) DeepSpace.copy(alpha = 0.88f) else SignalEmerald.copy(alpha = 0.16f),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isOther) NeonBlue.copy(alpha = 0.45f) else SignalEmerald.copy(alpha = 0.55f),
            ),
            modifier = Modifier
                .widthIn(max = 310.dp)
                .testTag("call_bubble_${bubble.id}"),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (isOther) "Other person" else "You",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isOther) HorizonCyan else SignalEmerald,
                    )
                    Text(
                        text = timeStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = StarlightMuted,
                    )
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit and retranslate",
                        tint = StarlightMuted,
                        modifier = Modifier.size(12.dp),
                    )
                }
                Text(
                    text = bubble.translatedText,
                    style = MaterialTheme.typography.titleSmall,
                    color = StarlightWhite,
                )
                Text(
                    text = "${bubble.sourceLanguage.displayName}: ${bubble.originalText}",
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveCallDownloadsDialog(
    myLanguage: CallTranslateLanguage,
    theirLanguage: CallTranslateLanguage,
    sttStates: Map<String, CallSttDownloadState>,
    mlKitDownloaded: Set<String>,
    mlKitActive: Set<String>,
    mlKitError: String?,
    wifiOnly: Boolean,
    onDismiss: () -> Unit,
    onDownloadMlKit: (CallTranslateLanguage) -> Unit,
    onDeleteMlKit: (CallTranslateLanguage) -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        shape = RoundedCornerShape(22.dp),
        title = { Text("Live Call Translate Downloads", color = StarlightWhite) },
        text = {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 420.dp),
            ) {
                item(key = "stt_header") {
                    Text(
                        text = "SPEECH RECOGNITION MODELS",
                        style = MaterialTheme.typography.labelMedium,
                        color = HorizonCyan,
                        fontWeight = FontWeight.Bold,
                    )
                }
                items(LiveCallTranslateCatalog.STT_PACKS, key = { it.id }) { pack ->
                    val installed = LiveCallTranslateCatalog.isSttPackInstalled(context, pack.id)
                    val dlState = sttStates[pack.id]
                    val partial = LiveCallTranslateCatalog.sttPartialBytes(context, pack.id)
                    val active = dlState?.status in setOf(
                        OfflineDownloadStatus.QUEUED,
                        OfflineDownloadStatus.DOWNLOADING,
                        OfflineDownloadStatus.EXTRACTING,
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DeepSpace.copy(alpha = 0.7f))
                            .padding(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pack.title, style = MaterialTheme.typography.labelLarge, color = StarlightWhite)
                                Text("${pack.approxSizeLabel} · ${pack.subtitle}", style = MaterialTheme.typography.bodySmall, color = StarlightMuted)
                            }
                            if (installed) {
                                TextButton(onClick = { LiveCallTranslateCatalog.deleteSttPack(context, pack.id) }) {
                                    Text("Delete", color = SignalCrimson)
                                }
                            } else if (active) {
                                TextButton(onClick = { LiveCallTranslateDownloads.pauseStt(context, pack.id) }) {
                                    Text("Pause", color = SignalAmber)
                                }
                            } else {
                                TextButton(onClick = { LiveCallTranslateDownloads.enqueueStt(context, pack.id, wifiOnly) }) {
                                    Text(if (partial > 0L) "Resume" else "Download", color = HorizonCyan)
                                }
                            }
                        }
                        if (active && dlState != null) {
                            LinearProgressIndicator(
                                progress = { (dlState.progressPercent / 100f).coerceIn(0f, 1f) },
                                color = HorizonCyan,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        dlState?.errorMessage?.takeIf { !active && !installed }?.let { err ->
                            Text(err, style = MaterialTheme.typography.labelSmall, color = SignalCrimson)
                        }
                    }
                }

                item(key = "mlkit_header") {
                    NeonGlassDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "ON-DEVICE TRANSLATION PACKS (~30 MB EACH)",
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalEmerald,
                        fontWeight = FontWeight.Bold,
                    )
                    mlKitError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = SignalCrimson)
                    }
                }
                items(CallTranslateLanguage.entries, key = { "ml_${it.code}" }) { lang ->
                    val installed = lang.mlKitCode in mlKitDownloaded
                    val busy = lang.mlKitCode in mlKitActive
                    val chosen = lang == myLanguage || lang == theirLanguage
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${lang.displayName} (${lang.nativeLabel})" + if (chosen) " · Selected" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (chosen) HorizonCyan else StarlightWhite,
                            )
                            Text(
                                text = when {
                                    installed -> "Downloaded on-device"
                                    busy -> "Downloading…"
                                    else -> "~30 MB · On-device"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (installed) SignalEmerald else StarlightMuted,
                            )
                        }
                        if (installed) {
                            TextButton(onClick = { onDeleteMlKit(lang) }) {
                                Text("Delete", color = SignalCrimson)
                            }
                        } else if (!busy) {
                            TextButton(onClick = { onDownloadMlKit(lang) }) {
                                Text("Download", color = HorizonCyan)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = HorizonCyan, fontWeight = FontWeight.Bold)
            }
        },
    )
}

private fun enqueueMissingForCurrentPair(
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    myLang: CallTranslateLanguage,
    theirLang: CallTranslateLanguage,
    preferWhisperTe: Boolean,
    wifiOnly: Boolean,
) {
    listOf(myLang, theirLang).distinct().forEach { lang ->
        val backend = LiveCallTranslateCatalog.preferredBackendFor(context, lang, preferWhisperTe)
        val packId = if (backend == com.example.core.translate.CallSttBackend.VOSK) {
            lang.voskModelId
        } else {
            LiveCallTranslateCatalog.WHISPER_SMALL_ID
        }
        if (packId != null && !LiveCallTranslateCatalog.isSttPackInstalled(context, packId)) {
            LiveCallTranslateDownloads.enqueueStt(context, packId, wifiOnly)
        }
        if (lang.mlKitCode !in LiveCallTranslateDownloads.downloadedMlKitLangs.value) {
            scope.launch { LiveCallTranslateDownloads.downloadMlKitLanguage(lang, wifiOnly) }
        }
    }
}
