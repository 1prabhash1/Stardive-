package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.actionmodels.OpenRouterSpeechModel
import com.example.core.actionmodels.VoiceChoice
import com.example.ui.SessionUiState

/**
 * Selection-only Voice Input screen.
 * Displays configured Speech Input engines for selection; all API key setup
 * lives centrally inside EngineSetupScreen ("API Setup & Keys").
 */
@Composable
fun VoicePackageSetupScreen(
    state: SessionUiState,
    onSelectVoice: (VoiceChoice) -> Unit,
    onOpenEngineSetup: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val choices = buildList {
        add(VoiceChoice.Automatic)
        if (state.sonioxSaved || state.voiceChoice == VoiceChoice.Soniox) {
            add(VoiceChoice.Soniox)
        }
        add(VoiceChoice.AndroidSpeech)
        if (state.openRouterSaved || state.voiceChoice is VoiceChoice.OpenRouter) {
            OpenRouterSpeechModel.entries.forEach { add(VoiceChoice.OpenRouter(it)) }
        }
    }

    SolarCosmosBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            SolarSettingsTopBar(
                title = "Voice Input",
                subtitle = "Active: ${state.voiceChoice.title}",
                onBack = onBack,
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(key = "voice_input_choices") {
                    SolarSettingsSectionBlock(
                        title = "Select Speech Input Engine",
                        accent = SolarPalette.SolarOrange,
                        footer = "Only ready speech input engines are listed here for selection.",
                    ) {
                        SolarGlassCard(
                            cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                choices.forEachIndexed { idx, choice ->
                                    val selected = choice == state.voiceChoice
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                            .clickable { onSelectVoice(choice) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .testTag("voice_input_choice_${choice.title.lowercase().replace(' ', '_')}"),
                                    ) {
                                        SolarIconBadge(
                                            icon = Icons.Rounded.Mic,
                                            accent = if (selected) SolarPalette.SolarOrange else SolarPalette.TextDim,
                                            size = 36.dp,
                                            iconSize = 18.dp,
                                        )
                                        Text(
                                            text = choice.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            color = SolarPalette.TextWhite,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "Selected",
                                                tint = SolarPalette.ReadyGreen,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    if (idx < choices.lastIndex) {
                                        SolarGlassDivider(modifier = Modifier.padding(start = 64.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "voice_api_setup_link") {
                    val cloudSttConfigured = state.sonioxSaved || state.openRouterSaved
                    SolarGlassCard(
                        cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                        accent = if (cloudSttConfigured) SolarPalette.ReadyGreen else SolarPalette.AmberGlow,
                        onClick = onOpenEngineSetup,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_input_open_api_setup"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            SolarIconBadge(
                                icon = Icons.Rounded.Key,
                                accent = if (cloudSttConfigured) SolarPalette.ReadyGreen else SolarPalette.AmberGlow,
                                size = 36.dp,
                                iconSize = 18.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Manage API Keys in API Setup",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SolarPalette.TextWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (cloudSttConfigured) {
                                        "Soniox & OpenRouter keys configured centrally"
                                    } else {
                                        "Add Soniox or OpenRouter keys in API Setup to unlock more engines"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SolarPalette.TextWarmMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open API Setup",
                                tint = SolarPalette.TextDim,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
