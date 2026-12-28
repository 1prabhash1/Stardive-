package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.KeyProvider
import com.example.speech.AndroidTtsSpeaker
import com.example.speech.MyVoiceCatalog
import com.example.speech.PocketTtsDownloadManager
import com.example.speech.SherpaVoiceCatalog
import com.example.speech.SherpaVoiceDownloadManager
import com.example.speech.SherpaVoiceSpec
import com.example.speech.VoiceDownloadState
import com.example.speech.VoiceDownloadStatus
import com.example.speech.VoiceOutputSettings
import com.example.speech.VoiceOutputStore
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassIconButton
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.components.ViewMoreToggleButton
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceOutputScreen(
    elevenLabsSaved: Boolean = false,
    googleCloudTtsSaved: Boolean = false,
    murfAiSaved: Boolean = false,
    geminiAvailable: Boolean = true,
    onOpenKeyEditor: (KeyProvider) -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val voiceSettings by VoiceOutputStore.state.collectAsState()
    val downloadStates by remember(context) {
        SherpaVoiceDownloadManager.observeDownloadStates(context)
    }.collectAsState(initial = emptyMap())
    val pocketDownloadState by remember(context) {
        PocketTtsDownloadManager.observeDownloadState(context)
    }.collectAsState(initial = null)

    var installedVoiceIds by remember {
        mutableStateOf(SherpaVoiceCatalog.installedVoiceIds(context))
    }
    var pocketInstalled by remember {
        mutableStateOf(MyVoiceCatalog.isPocketModelInstalled(context))
    }
    var myVoiceMetadata by remember {
        mutableStateOf(MyVoiceCatalog.loadMetadata(context))
    }
    var globalVoicesExpanded by remember { mutableStateOf(false) }

    val previewSpeaker = remember(context) { AndroidTtsSpeaker(context) }
    val isSpeakingPreview by previewSpeaker.isSpeaking.collectAsState()
    DisposableEffect(previewSpeaker) {
        onDispose { previewSpeaker.shutdown() }
    }

    fun refreshInstalledVoices() {
        installedVoiceIds = SherpaVoiceCatalog.installedVoiceIds(context)
        pocketInstalled = MyVoiceCatalog.isPocketModelInstalled(context)
        myVoiceMetadata = MyVoiceCatalog.loadMetadata(context)
        VoiceOutputStore.load(context)
    }

    LaunchedEffect(Unit) {
        refreshInstalledVoices()
    }

    // Re-check installed voices when download states update (e.g. a WorkManager download finishes).
    LaunchedEffect(downloadStates, pocketDownloadState) {
        installedVoiceIds = SherpaVoiceCatalog.installedVoiceIds(context)
        pocketInstalled = MyVoiceCatalog.isPocketModelInstalled(context)
        myVoiceMetadata = MyVoiceCatalog.loadMetadata(context)
        val active = VoiceOutputStore.current(context).activeVoiceId
        if (active == VoiceOutputStore.MY_VOICE_ID && !MyVoiceCatalog.isReadyToSpeak(context)) {
            VoiceOutputStore.selectOfflineVoice(context, null)
        } else if (active != null && active != VoiceOutputStore.MY_VOICE_ID && !installedVoiceIds.contains(active)) {
            VoiceOutputStore.selectOfflineVoice(context, null)
        }
    }

    // Re-check installed voices whenever returning to this screen.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshInstalledVoices()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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

    val isMyVoiceActive = remember(voiceSettings.activeVoiceId, pocketInstalled, myVoiceMetadata) {
        voiceSettings.activeVoiceId == VoiceOutputStore.MY_VOICE_ID &&
            pocketInstalled && myVoiceMetadata.hasSavedRecording && myVoiceMetadata.consentAccepted
    }
    val activeOfflineSpec = remember(voiceSettings.activeVoiceId, installedVoiceIds) {
        val id = voiceSettings.activeVoiceId
        if (id != null && id != VoiceOutputStore.MY_VOICE_ID && installedVoiceIds.contains(id)) {
            SherpaVoiceCatalog.findSpec(id)
        } else null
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
                subtitle = "Install & manage in-app offline voices",
                onBack = onBack,
                backTestTag = "voice_output_back_button",
                actions = {
                    NeonGlassIconButton(
                        onClick = { refreshInstalledVoices() },
                        accent = HorizonCyan,
                        modifier = Modifier.testTag("voice_output_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh installed voices",
                            tint = StarlightWhite,
                        )
                    }
                },
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Gemini Live voice selection (shown only when Gemini Live is configured)
                item(key = "gemini_live_voices") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = "Gemini Live Voice",
                            accent = HorizonCyan,
                        )
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = if (geminiAvailable) HorizonCyan else SignalAmber,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                if (!geminiAvailable) {
                                    Text(
                                        text = "Add a Gemini API key in Settings → API Keys to choose Gemini Live speaker voices.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                    NeonGlassOutlinedButton(
                                        onClick = { onOpenKeyEditor(KeyProvider.GEMINI) },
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
                                        Text("Setup Gemini API Key", color = StarlightWhite, fontWeight = FontWeight.SemiBold)
                                    }
                                } else {
                                    val orderedGeminiVoices = remember(voiceSettings.geminiLiveVoice) {
                                        val all = VoiceOutputSettings.GEMINI_LIVE_VOICES
                                        val selected = all.firstOrNull { it.first.equals(voiceSettings.geminiLiveVoice, ignoreCase = true) }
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
                                                selected = voiceSettings.geminiLiveVoice.equals(voiceName, ignoreCase = true),
                                                onClick = { VoiceOutputStore.setGeminiLiveVoice(context, voiceName) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Cloud TTS Providers (Only configured APIs are selectable; unconfigured providers prompt setup in API Keys -> Voice)
                item(key = "cloud_tts_providers") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = "Cloud TTS Providers",
                            accent = NeonBlue,
                        )
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = NeonBlue,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                if (configuredCloudProviders.isEmpty()) {
                                    Text(
                                        text = "Add a voice API key in Settings → API Keys → Voice to unlock Cloud TTS providers:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        listOf(
                                            KeyProvider.ELEVENLABS,
                                            KeyProvider.GOOGLE_CLOUD_TTS,
                                            KeyProvider.MURF_AI,
                                        ).forEach { provider ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(DeepSpace.copy(alpha = 0.72f))
                                                    .border(1.dp, BorderSubtle.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                                    .clickable { onOpenKeyEditor(provider) }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                                    .testTag("setup_cloud_tts_${provider.name.lowercase()}"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Key,
                                                    contentDescription = null,
                                                    tint = HorizonCyan,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                                Text(
                                                    text = "Setup ${provider.displayName}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = StarlightWhite,
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    val selectableCloudProviders = remember(configuredCloudProviders, voiceSettings.cloudTtsProvider) {
                                        val all = listOf("None") + configuredCloudProviders
                                        val selected = all.firstOrNull { it.equals(voiceSettings.cloudTtsProvider, ignoreCase = true) }
                                        if (selected != null) listOf(selected) + all.filterNot { it == selected } else all
                                    }
                                    Text(
                                        text = "Configured Cloud TTS providers (manage keys in API Keys → Voice):",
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
                                                selected = voiceSettings.cloudTtsProvider.equals(provider, ignoreCase = true),
                                                onClick = { VoiceOutputStore.setCloudTtsProvider(context, provider) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Speech Playback Settings & Speed
                item(key = "tts_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = "Offline Speech Settings",
                            accent = AuroraIndigo,
                        )
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = AuroraIndigo,
                            secondaryAccent = NeonBlue,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 62.dp)
                                        .clickable {
                                            VoiceOutputStore.setSpeakRepliesInStaticModes(
                                                context,
                                                !voiceSettings.speakRepliesInStaticModes,
                                            )
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .testTag("voice_speak_static_row"),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Speak replies aloud",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = StarlightWhite,
                                        )
                                        Text(
                                            text = "Use active offline voice in OpenRouter & Custom AI mode",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    StardiveSliderSwitch(
                                        checked = voiceSettings.speakRepliesInStaticModes,
                                        onCheckedChange = {
                                            VoiceOutputStore.setSpeakRepliesInStaticModes(context, it)
                                        },
                                        checkedAccent = SignalEmerald,
                                        modifier = Modifier.testTag("voice_speak_static_switch"),
                                    )
                                }

                                NeonGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))

                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Text(
                                        text = "SPEECH SPEED",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 1.1.sp,
                                        color = AuroraIndigo,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        VoiceOutputSettings.SPEECH_RATES.forEach { (rate, label) ->
                                            val selected = kotlin.math.abs(voiceSettings.speechRate - rate) < 0.03f
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (selected) AuroraIndigo.copy(alpha = 0.22f)
                                                        else DeepSpace.copy(alpha = 0.72f),
                                                    )
                                                    .border(
                                                        1.dp,
                                                        if (selected) AuroraIndigo else BorderSubtle.copy(alpha = 0.45f),
                                                        RoundedCornerShape(12.dp),
                                                    )
                                                    .clickable { VoiceOutputStore.setSpeechRate(context, rate) }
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

                                NeonGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))

                                Column(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "ACTIVE SPEAKER",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 1.1.sp,
                                                color = HorizonCyan,
                                            )
                                            Text(
                                                text = when {
                                                    isMyVoiceActive -> "My Voice (Pocket TTS)"
                                                    activeOfflineSpec != null -> activeOfflineSpec.displayName
                                                    else -> "Android Default TextToSpeech"
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = StarlightWhite,
                                            )
                                            Text(
                                                text = when {
                                                    isMyVoiceActive -> "Cloned voice on-device · English only (Hindi uses Piper)"
                                                    activeOfflineSpec != null && activeOfflineSpec.isHindi ->
                                                        "Hindi (Devanagari) · AI replies in हिन्दी (${activeOfflineSpec.id})"
                                                    activeOfflineSpec != null ->
                                                        "Speaking in-app with Sherpa-ONNX (${activeOfflineSpec.id})"
                                                    else -> "Fallback when no offline voice is selected or installed"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightMuted,
                                            )
                                        }
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        NeonGlassOutlinedButton(
                                            onClick = {
                                                if (isSpeakingPreview) {
                                                    previewSpeaker.interrupt()
                                                } else {
                                                    val testSentence = if (activeOfflineSpec?.isHindi == true) {
                                                        SherpaVoiceCatalog.HINDI_TEST_PHRASE
                                                    } else {
                                                        val rateLabel = VoiceOutputSettings.SPEECH_RATES
                                                            .firstOrNull { kotlin.math.abs(it.first - voiceSettings.speechRate) < 0.03f }
                                                            ?.second ?: "${voiceSettings.speechRate}x"
                                                        val activeName = when {
                                                            isMyVoiceActive -> "My Voice"
                                                            activeOfflineSpec != null -> activeOfflineSpec.displayName
                                                            else -> "Android Default"
                                                        }
                                                        "Hello, this is Stardive speaking with $activeName at $rateLabel speed."
                                                    }
                                                    previewSpeaker.speak(testSentence)
                                                }
                                            },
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
                                                onClick = {
                                                    VoiceOutputStore.selectOfflineVoice(context, null)
                                                },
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
                }

                // On-device Voice Cloning ("My Voice", Pocket TTS, English only)
                item(key = "my_voice_section") {
                    MyVoiceSection(
                        previewSpeaker = previewSpeaker,
                        isActiveSpeaker = isMyVoiceActive,
                        speechRate = voiceSettings.speechRate,
                        pocketInstalled = pocketInstalled,
                        pocketDownloadState = pocketDownloadState,
                        metadata = myVoiceMetadata,
                        onRefreshState = { refreshInstalledVoices() },
                    )
                }

                // In-App Offline Voices (Sherpa-ONNX Piper VITS)
                item(key = "offline_voices_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        NeonSectionHeader(
                            title = "Offline Neural Voices (${installedVoiceIds.size}/${SherpaVoiceCatalog.SUPPORTED_VOICES.size} Installed)",
                            accent = HorizonCyan,
                        )
                        Text(
                            text = "Downloaded inside Stardive using WorkManager and played offline with Sherpa-ONNX.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                    }
                }

                // Indian voices section at the top of the Offline Neural Voices list
                item(key = "indian_voices_header") {
                    NeonSectionHeader(
                        title = "Indian voices",
                        accent = SignalAmber,
                    )
                }

                items(
                    items = SherpaVoiceCatalog.INDIAN_VOICES,
                    key = { it.id },
                    contentType = { "sherpa_offline_voice" },
                ) { spec ->
                    val isInstalled = installedVoiceIds.contains(spec.id)
                    val isSelected = isInstalled && voiceSettings.activeVoiceId == spec.id
                    val downloadState = downloadStates[spec.id]
                    SherpaVoiceCard(
                        spec = spec,
                        isInstalled = isInstalled,
                        isSelected = isSelected,
                        downloadState = downloadState,
                        onInstall = {
                            SherpaVoiceDownloadManager.enqueueDownload(context, spec.id)
                        },
                        onCancel = {
                            SherpaVoiceDownloadManager.cancelDownload(context, spec.id)
                        },
                        onRetry = {
                            SherpaVoiceDownloadManager.enqueueDownload(context, spec.id)
                        },
                        onUse = {
                            VoiceOutputStore.selectOfflineVoice(context, spec.id)
                        },
                        onTest = {
                            previewSpeaker.speakWithVoice(
                                voiceId = spec.id,
                                text = spec.testPhrase,
                                speed = voiceSettings.speechRate,
                            )
                        },
                        onDelete = {
                            previewSpeaker.invalidateVoice(spec.id)
                            SherpaVoiceCatalog.deleteVoice(context, spec.id)
                            refreshInstalledVoices()
                        },
                    )
                }

                item(key = "global_voices_header") {
                    NeonSectionHeader(
                        title = "English voices",
                        accent = NeonBlue,
                    )
                }

                val globalVoices = SherpaVoiceCatalog.GLOBAL_VOICES
                val visibleGlobalVoices = if (globalVoicesExpanded) {
                    globalVoices
                } else {
                    val pinned = globalVoices.filter { spec ->
                        installedVoiceIds.contains(spec.id) ||
                            downloadStates[spec.id]?.status in setOf(
                                VoiceDownloadStatus.QUEUED,
                                VoiceDownloadStatus.DOWNLOADING,
                                VoiceDownloadStatus.EXTRACTING,
                            )
                    }
                    if (pinned.isNotEmpty()) pinned else globalVoices.take(1)
                }

                items(
                    items = visibleGlobalVoices,
                    key = { it.id },
                    contentType = { "sherpa_offline_voice" },
                ) { spec ->
                    val isInstalled = installedVoiceIds.contains(spec.id)
                    val isSelected = isInstalled && voiceSettings.activeVoiceId == spec.id
                    val downloadState = downloadStates[spec.id]
                    SherpaVoiceCard(
                        spec = spec,
                        isInstalled = isInstalled,
                        isSelected = isSelected,
                        downloadState = downloadState,
                        onInstall = {
                            SherpaVoiceDownloadManager.enqueueDownload(context, spec.id)
                        },
                        onCancel = {
                            SherpaVoiceDownloadManager.cancelDownload(context, spec.id)
                        },
                        onRetry = {
                            SherpaVoiceDownloadManager.enqueueDownload(context, spec.id)
                        },
                        onUse = {
                            VoiceOutputStore.selectOfflineVoice(context, spec.id)
                        },
                        onTest = {
                            previewSpeaker.speakWithVoice(
                                voiceId = spec.id,
                                text = spec.testPhrase,
                                speed = voiceSettings.speechRate,
                            )
                        },
                        onDelete = {
                            previewSpeaker.invalidateVoice(spec.id)
                            SherpaVoiceCatalog.deleteVoice(context, spec.id)
                            refreshInstalledVoices()
                        },
                    )
                }

                if (visibleGlobalVoices.size < globalVoices.size || globalVoicesExpanded) {
                    item(key = "offline_voices_view_more") {
                        ViewMoreToggleButton(
                            expanded = globalVoicesExpanded,
                            totalCount = globalVoices.size,
                            accent = HorizonCyan,
                            onClick = { globalVoicesExpanded = !globalVoicesExpanded },
                            testTag = "offline_voices_view_more_button",
                            modifier = Modifier.fillMaxWidth(),
                        )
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
private fun SherpaVoiceCard(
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
        cornerRadius = 18.dp,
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            (if (isSelected) SignalEmerald else HorizonCyan).copy(alpha = 0.16f),
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RecordVoiceOver,
                        contentDescription = null,
                        tint = if (isSelected) SignalEmerald else HorizonCyan,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${spec.id} · ${spec.languageLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NeonGlowBadge(text = spec.accentTag, accent = HorizonCyan)
                        NeonGlowBadge(text = spec.qualityLabel, accent = AuroraIndigo)
                        NeonGlowBadge(text = spec.approxSizeLabel, accent = NeonBlue)
                        if (isSelected) {
                            NeonGlowBadge(text = "Active", accent = SignalEmerald)
                        } else if (isInstalled) {
                            NeonGlowBadge(text = "Installed", accent = SignalEmerald)
                        }
                    }
                }

                if (isSelected) {
                    NeonSelectedCheckmark(contentDescription = "Active voice")
                }
            }

            when {
                isInProgress && downloadState != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (downloadState.status == VoiceDownloadStatus.QUEUED) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = HorizonCyan,
                                trackColor = DeepSpace.copy(alpha = 0.8f),
                            )
                            Text(
                                text = "Waiting for network to start download…",
                                style = MaterialTheme.typography.bodySmall,
                                color = HorizonCyan,
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { (downloadState.progressPercent.coerceIn(0, 100)) / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = HorizonCyan,
                                trackColor = DeepSpace.copy(alpha = 0.8f),
                            )
                            val detailText = if (downloadState.status == VoiceDownloadStatus.EXTRACTING) {
                                "Extracting voice files… ${downloadState.progressPercent}%"
                            } else if (downloadState.totalBytes > 0L) {
                                "Downloading… ${downloadState.progressPercent}% (${formatMb(downloadState.bytesRead)} / ${formatMb(downloadState.totalBytes)})"
                            } else {
                                "Downloading… ${downloadState.progressPercent}%"
                            }
                            Text(
                                text = detailText,
                                style = MaterialTheme.typography.bodySmall,
                                color = HorizonCyan,
                            )
                        }
                        NeonGlassOutlinedButton(
                            onClick = onCancel,
                            accent = SignalCrimson,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_cancel_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = SignalCrimson,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Cancel",
                                color = StarlightWhite,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                isInstalled -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = SignalEmerald,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = "Use",
                                color = StarlightWhite,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            )
                        }
                        NeonGlassOutlinedButton(
                            onClick = onTest,
                            accent = NeonBlue,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_test_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = HorizonCyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Test",
                                color = StarlightWhite,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        NeonGlassOutlinedButton(
                            onClick = onDelete,
                            accent = SignalCrimson,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_delete_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = null,
                                tint = SignalCrimson,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Delete",
                                color = StarlightWhite,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                isFailedOrCancelled && downloadState != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = downloadState.errorMessage ?: "Download interrupted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber,
                        )
                        NeonGlassOutlinedButton(
                            onClick = onRetry,
                            accent = SignalAmber,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("offline_voice_retry_${spec.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Retry",
                                color = StarlightWhite,
                                fontWeight = FontWeight.SemiBold,
                            )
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
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = HorizonCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Install",
                            color = StarlightWhite,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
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
    Box(
        contentAlignment = Alignment.Center,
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
    }
}
