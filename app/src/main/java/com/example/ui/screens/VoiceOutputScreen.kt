package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.live.GEMINI_4_LIVE_MODEL
import com.example.core.live.GeminiLiveVoicePreview
import com.example.core.live.GeminiVoicePreviewStatus
import com.example.core.live.LiveTransport
import com.example.speech.VoiceOutputSettings
import com.example.speech.VoiceOutputStore
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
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
import kotlinx.coroutines.CoroutineScope

@Composable
fun VoiceOutputScreen(
    elevenLabsSaved: Boolean = false,
    googleCloudTtsSaved: Boolean = false,
    murfAiSaved: Boolean = false,
    geminiAvailable: Boolean = true,
    previewLiveModelId: String = GEMINI_4_LIVE_MODEL,
    previewTransportFactory: (CoroutineScope) -> LiveTransport? = { null },
    onOpenApiSetup: () -> Unit = {},
    onOpenOfflineSpeech: () -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val voiceSettings by VoiceOutputStore.state.collectAsState()

    val geminiPreview = remember(previewLiveModelId) {
        GeminiLiveVoicePreview(
            transportFactory = previewTransportFactory,
            modelIdProvider = { previewLiveModelId },
        )
    }
    val previewState by geminiPreview.state.collectAsState()

    DisposableEffect(geminiPreview) {
        onDispose { geminiPreview.shutdown() }
    }

    LaunchedEffect(Unit) {
        VoiceOutputStore.load(context)
    }

    val configuredCloudProviders = remember(elevenLabsSaved, googleCloudTtsSaved, murfAiSaved) {
        buildList {
            if (elevenLabsSaved) add("ElevenLabs")
            if (googleCloudTtsSaved) add("Google Cloud TTS")
            if (murfAiSaved) add("Murf AI")
        }
    }

    LaunchedEffect(configuredCloudProviders, voiceSettings.cloudTtsProvider) {
        val currentCloud = voiceSettings.cloudTtsProvider
        if (currentCloud != "None" && configuredCloudProviders.none { it.equals(currentCloud, ignoreCase = true) }) {
            VoiceOutputStore.setCloudTtsProvider(context, "None")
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
                title = stringResource(R.string.voice_output_screen_title),
                subtitle = "Online Gemini Live & Cloud TTS voices",
                onBack = onBack,
                backTestTag = "voice_output_back_button",
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val isCloudActive = voiceSettings.cloudTtsProvider != "None" &&
                    configuredCloudProviders.any { it.equals(voiceSettings.cloudTtsProvider, ignoreCase = true) }

                // Gemini Live voice selection + real live Test Voice preview
                item(key = "gemini_live_voices") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NeonSectionHeader(
                                title = "Gemini Live Voice",
                                accent = HorizonCyan,
                                modifier = Modifier.weight(1f),
                            )
                            if (!isCloudActive) {
                                NeonSelectedCheckmark(
                                    contentDescription = "Gemini Live Voice selected",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = if (geminiAvailable) HorizonCyan else SignalAmber,
                            highlighted = !isCloudActive,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                if (!geminiAvailable) {
                                    Text(
                                        text = "Configure Gemini in Settings → API Key Setup (or enable Firebase No-Key) to choose and preview Gemini Live voices.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                    NeonGlassOutlinedButton(
                                        onClick = onOpenApiSetup,
                                        accent = HorizonCyan,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("voice_setup_gemini_key_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Key,
                                            contentDescription = null,
                                            tint = HorizonCyan,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Open API Key Setup",
                                            color = StarlightWhite,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                } else {
                                    val orderedGeminiVoices = remember(voiceSettings.geminiLiveVoice) {
                                        val all = VoiceOutputSettings.GEMINI_LIVE_VOICES
                                        val selected = all.firstOrNull {
                                            it.first.equals(voiceSettings.geminiLiveVoice, ignoreCase = true)
                                        }
                                        if (selected != null) listOf(selected) + all.filterNot { it.first == selected.first } else all
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = HorizonCyan,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Voice used when Gemini Live speaks",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                    ) {
                                        orderedGeminiVoices.forEach { (voiceName, tone) ->
                                            GeminiLiveVoiceChip(
                                                voiceName = voiceName,
                                                tone = tone,
                                                selected = !isCloudActive && voiceSettings.geminiLiveVoice.equals(voiceName, ignoreCase = true),
                                                onClick = {
                                                    VoiceOutputStore.setCloudTtsProvider(context, "None")
                                                    VoiceOutputStore.setGeminiLiveVoice(context, voiceName)
                                                    if (previewState.status != GeminiVoicePreviewStatus.IDLE) {
                                                        geminiPreview.stop()
                                                    }
                                                },
                                            )
                                        }
                                    }

                                    val isConnecting = previewState.status == GeminiVoicePreviewStatus.CONNECTING
                                    val isPlaying = previewState.status == GeminiVoicePreviewStatus.PLAYING
                                    val isBusy = isConnecting || isPlaying

                                    NeonGlassOutlinedButton(
                                        onClick = {
                                            if (isBusy) {
                                                geminiPreview.stop()
                                            } else {
                                                geminiPreview.preview(voiceSettings.geminiLiveVoice)
                                            }
                                        },
                                        accent = when {
                                            isPlaying -> SignalCrimson
                                            isConnecting -> HorizonCyan
                                            else -> SignalEmerald
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("gemini_live_test_voice_button"),
                                    ) {
                                        when {
                                            isConnecting -> {
                                                CircularProgressIndicator(
                                                    strokeWidth = 2.dp,
                                                    color = HorizonCyan,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "Connecting ${voiceSettings.geminiLiveVoice}… (Tap to cancel)",
                                                    color = StarlightWhite,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                            isPlaying -> {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = null,
                                                    tint = SignalCrimson,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "Stop preview",
                                                    color = StarlightWhite,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                            else -> {
                                                Icon(
                                                    imageVector = Icons.Rounded.VolumeUp,
                                                    contentDescription = null,
                                                    tint = SignalEmerald,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "Test voice (${voiceSettings.geminiLiveVoice})",
                                                    color = StarlightWhite,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }

                                    if (previewState.status == GeminiVoicePreviewStatus.ERROR &&
                                        !previewState.errorMessage.isNullOrBlank()
                                    ) {
                                        Text(
                                            text = previewState.errorMessage.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SignalCrimson,
                                            modifier = Modifier.testTag("gemini_live_preview_error"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Cloud TTS Providers (Only configured APIs are selectable)
                item(key = "cloud_tts_providers") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NeonSectionHeader(
                                title = "Cloud TTS Providers",
                                accent = NeonBlue,
                                modifier = Modifier.weight(1f),
                            )
                            if (isCloudActive) {
                                NeonSelectedCheckmark(
                                    contentDescription = "Cloud TTS Provider selected",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = NeonBlue,
                            highlighted = isCloudActive,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                if (configuredCloudProviders.isEmpty()) {
                                    Text(
                                        text = "Configure ElevenLabs, Google Cloud TTS, or Murf AI in Settings → API Key Setup to unlock Cloud TTS providers.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                    NeonGlassOutlinedButton(
                                        onClick = onOpenApiSetup,
                                        accent = HorizonCyan,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("voice_open_api_setup_cloud_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Key,
                                            contentDescription = null,
                                            tint = HorizonCyan,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Open API Key Setup",
                                            color = StarlightWhite,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                } else {
                                    val selectableCloudProviders = remember(configuredCloudProviders, voiceSettings.cloudTtsProvider) {
                                        val selected = configuredCloudProviders.firstOrNull {
                                            it.equals(voiceSettings.cloudTtsProvider, ignoreCase = true)
                                        }
                                        if (selected != null) listOf(selected) + configuredCloudProviders.filterNot { it == selected } else configuredCloudProviders
                                    }
                                    Text(
                                        text = "Tap a provider to use it instead of Gemini Live voice (manage keys in API Key Setup):",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                    ) {
                                        selectableCloudProviders.forEach { provider ->
                                            CloudProviderChip(
                                                provider = provider,
                                                selected = isCloudActive && voiceSettings.cloudTtsProvider.equals(provider, ignoreCase = true),
                                                onClick = {
                                                    VoiceOutputStore.setCloudTtsProvider(context, provider)
                                                    if (previewState.status != GeminiVoicePreviewStatus.IDLE) {
                                                        geminiPreview.stop()
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Shortcut card pointing to Offline Mode Speech
                item(key = "offline_speech_redirect") {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = AuroraIndigo,
                        secondaryAccent = SignalEmerald,
                        onClick = onOpenOfflineSpeech,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_offline_speech_from_voice_output"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 68.dp)
                                .padding(16.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(SignalEmerald.copy(alpha = 0.16f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = SignalEmerald,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Offline speech moved to Offline Mode",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StarlightWhite,
                                )
                                Text(
                                    text = "Manage Vosk, Piper Hindi/English voices & My Voice inside Offline Mode → Speech.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open Offline Speech",
                                tint = StarlightMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                item(key = "voice_bottom_spacer") {
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun GeminiLiveVoiceChip(
    voiceName: String,
    tone: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) HorizonCyan.copy(alpha = 0.16f)
                else DeepSpace.copy(alpha = 0.72f),
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) HorizonCyan else BorderSubtle.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("gemini_live_voice_$voiceName"),
    ) {
        Column {
            Text(
                text = voiceName,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) StarlightWhite else StarlightMuted,
            )
            Text(
                text = tone,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) HorizonCyan else StarlightMuted.copy(alpha = 0.8f),
            )
        }
        if (selected) {
            NeonSelectedCheckmark(contentDescription = "Selected")
        }
    }
}

@Composable
private fun CloudProviderChip(
    provider: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) NeonBlue.copy(alpha = 0.2f)
                else DeepSpace.copy(alpha = 0.72f),
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) NeonBlue else BorderSubtle.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("cloud_tts_provider_$provider"),
    ) {
        Text(
            text = provider,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) StarlightWhite else StarlightMuted,
        )
        if (selected) {
            NeonSelectedCheckmark(
                contentDescription = "Selected",
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
