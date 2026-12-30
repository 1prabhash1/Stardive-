package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.LiveAuthMode
import com.example.data.KeyProvider
import com.example.ui.SessionUiState

/**
 * Single centralized Solar-themed API Setup page where all API keys & provider
 * endpoints are configured and distributed cleanly by property:
 *   1. AI Engines (Gemini, OpenRouter, Custom AI Server)
 *   2. Voice Input / Speech-to-Text (Soniox)
 *   3. Voice Output / Cloud TTS (ElevenLabs, Google Cloud TTS, Murf AI)
 *
 * All other Settings & Voice screens only select from configured options for use.
 */
@Composable
fun EngineSetupScreen(
    state: SessionUiState,
    onOpenKeyEditor: (KeyProvider) -> Unit,
    onOpenCustomProvider: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    SolarCosmosBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            SolarSettingsTopBar(
                title = "API Setup",
                subtitle = "All API keys organized by property",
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
                // 1. AI Engines & Reasoning
                item(key = "engine_keys_section") {
                    SolarSettingsSectionBlock(
                        title = "AI Engines · Reasoning & Vision",
                        accent = SolarPalette.SolarOrange,
                        footer = "Configure model keys and endpoints here, then select your active engine in Settings.",
                    ) {
                        SolarGlassCard(
                            cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_setup_section_ai_engines"),
                        ) {
                            Column {
                                val isBackendMode = state.liveAuthMode == LiveAuthMode.BACKEND_RELAY &&
                                    state.liveBackendUrl.isNotBlank()
                                val geminiReady = state.geminiKeySaved || isBackendMode || state.firebaseLiveAvailable
                                val geminiStatus = when {
                                    state.geminiKeySaved -> "Saved"
                                    isBackendMode -> "Backend"
                                    state.firebaseLiveAvailable -> "No Key"
                                    else -> "Add"
                                }
                                val selectedGeminiName = GeminiModelCatalog.displayNameFor(
                                    rawId = if (state.geminiModelCategory == GeminiModelCategory.LIVE) {
                                        state.geminiLiveModel
                                    } else {
                                        state.geminiStaticModel
                                    },
                                    category = state.geminiModelCategory,
                                )
                                SetupKeyRow(
                                    icon = Icons.Rounded.AutoAwesome,
                                    title = KeyProvider.GEMINI.displayName,
                                    subtitle = when {
                                        state.geminiKeySaved -> "${state.geminiModelCategory.label} · $selectedGeminiName"
                                        isBackendMode -> "Using custom token backend"
                                        state.firebaseLiveAvailable -> "No API Key ready · Tap to add key"
                                        else -> "Key for $selectedGeminiName"
                                    },
                                    ready = geminiReady,
                                    statusText = geminiStatus,
                                    onClick = { onOpenKeyEditor(KeyProvider.GEMINI) },
                                    testTag = "provider_row_gemini",
                                )
                                SolarGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                SetupKeyRow(
                                    icon = Icons.AutoMirrored.Rounded.AltRoute,
                                    title = KeyProvider.OPEN_ROUTER.displayName,
                                    subtitle = KeyProvider.OPEN_ROUTER.subtitle,
                                    ready = state.openRouterSaved,
                                    statusText = if (state.openRouterSaved) "Saved" else "Add",
                                    onClick = { onOpenKeyEditor(KeyProvider.OPEN_ROUTER) },
                                    testTag = "provider_row_open_router",
                                )
                                SolarGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                val customConfigured = state.customProviderConfig.isConfigured
                                SetupKeyRow(
                                    icon = Icons.Rounded.Public,
                                    title = if (customConfigured) {
                                        state.customProviderConfig.providerName.ifBlank { stringResource(R.string.custom_provider_title) }
                                    } else {
                                        stringResource(R.string.custom_provider_title)
                                    },
                                    subtitle = if (customConfigured) {
                                        val badge = if (state.customProviderConfig.unrestrictedMode) " · Unrestricted" else ""
                                        "${state.customProviderConfig.modelId}$badge"
                                    } else {
                                        stringResource(R.string.custom_provider_subtitle)
                                    },
                                    ready = customConfigured,
                                    statusText = if (customConfigured) "Saved" else "Setup",
                                    onClick = onOpenCustomProvider,
                                    testTag = "settings_custom_provider_row",
                                )
                            }
                        }
                    }
                }

                // 2. Voice Input · Speech-to-Text
                item(key = "voice_input_keys_section") {
                    SolarSettingsSectionBlock(
                        title = "Voice Input · Speech-to-Text",
                        accent = SolarPalette.AmberGlow,
                        footer = "Saving OpenRouter above also unlocks OpenRouter speech models in Voice Input.",
                    ) {
                        SolarGlassCard(
                            cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                            accent = SolarPalette.AmberGlow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_setup_section_voice_input"),
                        ) {
                            Column {
                                SetupKeyRow(
                                    icon = Icons.Rounded.GraphicEq,
                                    title = KeyProvider.SONIOX.displayName,
                                    subtitle = KeyProvider.SONIOX.subtitle,
                                    ready = state.sonioxSaved,
                                    statusText = if (state.sonioxSaved) "Saved" else "Add",
                                    onClick = { onOpenKeyEditor(KeyProvider.SONIOX) },
                                    testTag = "provider_row_soniox",
                                )
                            }
                        }
                    }
                }

                // 3. Voice Output · Cloud TTS
                item(key = "voice_output_keys_section") {
                    SolarSettingsSectionBlock(
                        title = "Voice Output · Cloud TTS",
                        accent = SolarPalette.SolarOrange,
                        footer = stringResource(R.string.keys_stored_notice),
                        footerIcon = {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = SolarPalette.TextDim,
                                modifier = Modifier.size(13.dp),
                            )
                        },
                    ) {
                        SolarGlassCard(
                            cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                            accent = SolarPalette.SolarOrange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_setup_section_voice_output"),
                        ) {
                            Column {
                                SetupKeyRow(
                                    icon = Icons.Rounded.RecordVoiceOver,
                                    title = KeyProvider.ELEVENLABS.displayName,
                                    subtitle = KeyProvider.ELEVENLABS.subtitle,
                                    ready = state.elevenLabsSaved,
                                    statusText = if (state.elevenLabsSaved) "Saved" else "Add",
                                    onClick = { onOpenKeyEditor(KeyProvider.ELEVENLABS) },
                                    testTag = "provider_row_elevenlabs",
                                )
                                SolarGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                SetupKeyRow(
                                    icon = Icons.Rounded.RecordVoiceOver,
                                    title = KeyProvider.GOOGLE_CLOUD_TTS.displayName,
                                    subtitle = KeyProvider.GOOGLE_CLOUD_TTS.subtitle,
                                    ready = state.googleCloudTtsSaved,
                                    statusText = if (state.googleCloudTtsSaved) "Saved" else "Add",
                                    onClick = { onOpenKeyEditor(KeyProvider.GOOGLE_CLOUD_TTS) },
                                    testTag = "provider_row_google_cloud_tts",
                                )
                                SolarGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                SetupKeyRow(
                                    icon = Icons.Rounded.RecordVoiceOver,
                                    title = KeyProvider.MURF_AI.displayName,
                                    subtitle = KeyProvider.MURF_AI.subtitle,
                                    ready = state.murfAiSaved,
                                    statusText = if (state.murfAiSaved) "Saved" else "Add",
                                    onClick = { onOpenKeyEditor(KeyProvider.MURF_AI) },
                                    testTag = "provider_row_murf_ai",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SetupKeyRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    ready: Boolean,
    statusText: String,
    onClick: () -> Unit,
    testTag: String,
) {
    val accent = if (ready) SolarPalette.ReadyGreen else SolarPalette.SolarOrange
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
    ) {
        SolarIconBadge(icon = icon, accent = accent)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = SolarPalette.TextWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SolarPalette.TextWarmMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (ready) {
            SolarBadgePill(text = statusText, accent = SolarPalette.ReadyGreen)
        } else {
            Text(statusText, style = MaterialTheme.typography.labelLarge, color = SolarPalette.AmberGlow)
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = SolarPalette.TextDim,
            modifier = Modifier.size(18.dp),
        )
    }
}
