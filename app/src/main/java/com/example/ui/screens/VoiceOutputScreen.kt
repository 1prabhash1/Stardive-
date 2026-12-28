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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.speech.AndroidTtsSpeaker
import com.example.speech.InstalledVoiceOption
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
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

@Composable
fun VoiceOutputScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val voiceSettings by VoiceOutputStore.state.collectAsState()
    var installedVoices by remember { mutableStateOf<List<InstalledVoiceOption>>(emptyList()) }
    var loadingVoices by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var launchNotice by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val previewSpeaker = remember(context) { AndroidTtsSpeaker(context) }
    DisposableEffect(previewSpeaker) {
        onDispose { previewSpeaker.shutdown() }
    }

    fun reloadVoices() {
        loadingVoices = true
        loadError = null
        scope.launch {
            VoiceOutputStore.loadInstalledVoices(context)
                .onSuccess { list ->
                    installedVoices = list
                    loadingVoices = false
                }
                .onFailure { err ->
                    loadError = err.localizedMessage ?: "Couldn’t load installed TTS voices."
                    loadingVoices = false
                }
        }
    }

    LaunchedEffect(Unit) {
        VoiceOutputStore.load(context)
        reloadVoices()
    }

    // Automatically refresh installed voice packages when user returns from Android TTS installer.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reloadVoices()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val filteredVoices = remember(installedVoices, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            installedVoices
        } else {
            installedVoices.filter {
                it.displayName.lowercase().contains(q) ||
                    it.languageLabel.lowercase().contains(q) ||
                    it.localeTag.lowercase().contains(q) ||
                    it.name.lowercase().contains(q)
            }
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
                subtitle = "Choose speaker voice & download voice packages",
                onBack = onBack,
                backTestTag = "voice_output_back_button",
                actions = {
                    NeonGlassIconButton(
                        onClick = { reloadVoices() },
                        enabled = !loadingVoices,
                        accent = HorizonCyan,
                        modifier = Modifier.testTag("voice_output_refresh_button"),
                    ) {
                        if (loadingVoices) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = HorizonCyan,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh voices",
                                tint = StarlightWhite,
                            )
                        }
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
                // Gemini Live voice selection
                item(key = "gemini_live_voices") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = "Gemini Live Voice",
                            accent = HorizonCyan,
                        )
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = HorizonCyan,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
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
                                    VoiceOutputSettings.GEMINI_LIVE_VOICES.forEach { (voiceName, tone) ->
                                        val selected = voiceSettings.geminiLiveVoice.equals(voiceName, ignoreCase = true)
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
                                                .clickable { VoiceOutputStore.setGeminiLiveVoice(context, voiceName) }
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
                                }
                            }
                        }
                    }
                }

                // Device Voice Output Controls & Package Download
                item(key = "tts_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = "Device Voice Package (TTS)",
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
                                            text = "Use chosen voice in OpenRouter & Custom AI mode",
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
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    NeonGlassOutlinedButton(
                                        onClick = {
                                            val launched = VoiceOutputStore.launchDownloadVoicePackage(context)
                                            launchNotice = if (launched) {
                                                "Download a voice package in system settings, then return here."
                                            } else {
                                                "Could not open Android TTS voice installer on this device."
                                            }
                                        },
                                        accent = HorizonCyan,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("download_voice_package_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = null,
                                            tint = HorizonCyan,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.action_download_voice_package),
                                            color = StarlightWhite,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    if (launchNotice != null) {
                                        Text(
                                            text = launchNotice!!,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HorizonCyan,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Voice search & installed voices list
                item(key = "voice_search_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        NeonSectionHeader(
                            title = "Choose Installed Voice (${installedVoices.size})",
                            accent = NeonBlue,
                        )
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search voices or languages…") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = StarlightMuted,
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.testTag("voice_search_clear"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search",
                                            tint = StarlightMuted,
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = neonTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("voice_search_input"),
                        )
                    }
                }

                item(key = "voice_system_default") {
                    val selected = voiceSettings.voiceName == null
                    VoiceOptionRowCard(
                        title = "System Default Voice",
                        subtitle = "Follows device language & TTS default",
                        badges = listOf("Auto" to HorizonCyan),
                        selected = selected,
                        onSelect = {
                            VoiceOutputStore.selectTtsVoice(context, null)
                            previewSpeaker.speak("System default voice selected for Stardive.")
                        },
                        onPreview = {
                            VoiceOutputStore.selectTtsVoice(context, null)
                            previewSpeaker.speak("Hello, this is Stardive using your system default voice.")
                        },
                        testTag = "voice_option_default",
                    )
                }

                if (loadingVoices && installedVoices.isEmpty()) {
                    item(key = "voice_loading") {
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = NeonBlue,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = HorizonCyan,
                                )
                                Text(
                                    text = "Loading installed voice packages…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StarlightMuted,
                                )
                            }
                        }
                    }
                } else if (loadError != null && installedVoices.isEmpty()) {
                    item(key = "voice_error") {
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = SignalAmber,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = loadError!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SignalAmber,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else if (filteredVoices.isEmpty()) {
                    item(key = "voice_empty") {
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = NeonBlue,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (searchQuery.isBlank()) {
                                    "No extra voices found yet. Tap Download Voice Package above to install voice packs."
                                } else {
                                    "No matching voices for \"$searchQuery\"."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = StarlightMuted,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else {
                    items(
                        items = filteredVoices,
                        key = { it.name },
                        contentType = { "voice_option_row" },
                    ) { voice ->
                        val selected = voiceSettings.voiceName == voice.name
                        val networkLabel = if (voice.isNetworkRequired) "Online" else "Offline"
                        val networkColor = if (voice.isNetworkRequired) SignalAmber else SignalEmerald
                        VoiceOptionRowCard(
                            title = voice.displayName,
                            subtitle = "${voice.languageLabel} · ${voice.localeTag}",
                            badges = listOf(
                                networkLabel to networkColor,
                                voice.qualityLabel to HorizonCyan,
                            ),
                            selected = selected,
                            onSelect = {
                                VoiceOutputStore.selectTtsVoice(context, voice)
                                previewSpeaker.speak("Hi, this is Stardive speaking with ${voice.displayName}.")
                            },
                            onPreview = {
                                VoiceOutputStore.selectTtsVoice(context, voice)
                                previewSpeaker.speak("Hi, this is Stardive speaking with ${voice.displayName}.")
                            },
                            testTag = "voice_option_${voice.name.replace(' ', '_')}",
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
private fun VoiceOptionRowCard(
    title: String,
    subtitle: String,
    badges: List<Pair<String, androidx.compose.ui.graphics.Color>>,
    selected: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit,
    testTag: String,
) {
    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = if (selected) SignalEmerald else NeonBlue,
        secondaryAccent = if (selected) HorizonCyan else AuroraIndigo,
        highlighted = selected,
        onClick = onSelect,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp)
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        (if (selected) SignalEmerald else HorizonCyan).copy(alpha = 0.16f),
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    tint = if (selected) SignalEmerald else HorizonCyan,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = StarlightWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    badges.forEach { (badgeText, badgeColor) ->
                        NeonGlowBadge(text = badgeText, accent = badgeColor)
                    }
                }
            }
            if (selected) {
                NeonSelectedCheckmark(
                    contentDescription = "Selected voice",
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            IconButton(
                onClick = onPreview,
                modifier = Modifier.testTag("${testTag}_preview"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Preview $title",
                    tint = HorizonCyan,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
