package com.example.ui.screens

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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.LiveAuthMode
import com.example.data.KeyProvider
import com.example.ui.SessionUiState
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.SettingsRectangleHeight
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

@Composable
fun ApiSetupScreen(
    state: SessionUiState,
    onOpenKeyEditor: (KeyProvider) -> Unit,
    onOpenCustomProvider: () -> Unit,
    onBack: () -> Unit,
) {
    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.api_key_setup_screen_title),
                subtitle = stringResource(R.string.api_key_setup_subtitle),
                onBack = onBack,
                backTestTag = "api_setup_back_button",
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // ENGINE API KEYS
                item(key = "api_setup_engine") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = "Engine API Keys",
                            accent = NeonBlue,
                        )
                        Text(
                            text = "ENGINE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.2.sp,
                            color = HorizonCyan.copy(alpha = 0.85f),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                        NeonGlassCard(
                            cornerRadius = 22.dp,
                            accent = NeonBlue,
                            secondaryAccent = AuroraIndigo,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                val isBackendMode = state.liveAuthMode == LiveAuthMode.BACKEND_RELAY &&
                                    state.liveBackendUrl.isNotBlank()
                                val geminiSavedOrReady = state.geminiKeySaved ||
                                    isBackendMode ||
                                    state.firebaseLiveAvailable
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
                                val geminiSubtitle = when {
                                    state.geminiKeySaved -> "${state.geminiModelCategory.label} · $selectedGeminiName"
                                    isBackendMode -> "Using custom token backend"
                                    state.firebaseLiveAvailable -> "No API Key ready · Tap to add key"
                                    else -> "Key for $selectedGeminiName"
                                }
                                ApiProviderRow(
                                    provider = KeyProvider.GEMINI,
                                    saved = geminiSavedOrReady,
                                    statusText = geminiStatus,
                                    subtitleOverride = geminiSubtitle,
                                    onClick = { onOpenKeyEditor(KeyProvider.GEMINI) },
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                ApiProviderRow(
                                    provider = KeyProvider.OPEN_ROUTER,
                                    saved = state.openRouterSaved,
                                    onClick = { onOpenKeyEditor(KeyProvider.OPEN_ROUTER) },
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                val customConfigured = state.customProviderConfig.isConfigured
                                val customTitle = if (customConfigured) {
                                    state.customProviderConfig.providerName.ifBlank {
                                        stringResource(R.string.custom_provider_title)
                                    }
                                } else {
                                    stringResource(R.string.custom_provider_title)
                                }
                                val customSubtitle = if (customConfigured) {
                                    val badge = if (state.customProviderConfig.unrestrictedMode) " · Unrestricted" else ""
                                    "${state.customProviderConfig.modelId}$badge"
                                } else {
                                    stringResource(R.string.custom_provider_subtitle)
                                }
                                ApiCustomProviderRow(
                                    title = customTitle,
                                    subtitle = customSubtitle,
                                    configured = customConfigured,
                                    onClick = onOpenCustomProvider,
                                )
                            }
                        }
                    }
                }

                // INPUT VOICE API KEYS (Speech-to-Text)
                item(key = "api_setup_input_voice") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_input_voice_api),
                            accent = HorizonCyan,
                        )
                        Text(
                            text = "INPUT VOICE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.2.sp,
                            color = HorizonCyan.copy(alpha = 0.85f),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                        NeonGlassCard(
                            cornerRadius = 22.dp,
                            accent = HorizonCyan,
                            secondaryAccent = NeonBlue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_setup_input_voice_card"),
                        ) {
                            Column {
                                ApiProviderRow(
                                    provider = KeyProvider.SONIOX,
                                    saved = state.sonioxSaved,
                                    onClick = { onOpenKeyEditor(KeyProvider.SONIOX) },
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.input_voice_openrouter_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }

                // OUTPUT VOICE API KEYS (Text-to-Speech)
                item(key = "api_setup_output_voice") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonSectionHeader(
                            title = stringResource(R.string.section_output_voice_api),
                            accent = AuroraIndigo,
                        )
                        Text(
                            text = "OUTPUT VOICE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.2.sp,
                            color = AuroraIndigo.copy(alpha = 0.9f),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                        NeonGlassCard(
                            cornerRadius = 22.dp,
                            accent = AuroraIndigo,
                            secondaryAccent = NeonBlue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_setup_output_voice_card"),
                        ) {
                            Column {
                                ApiProviderRow(
                                    provider = KeyProvider.ELEVENLABS,
                                    saved = state.elevenLabsSaved,
                                    onClick = { onOpenKeyEditor(KeyProvider.ELEVENLABS) },
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                ApiProviderRow(
                                    provider = KeyProvider.GOOGLE_CLOUD_TTS,
                                    saved = state.googleCloudTtsSaved,
                                    onClick = { onOpenKeyEditor(KeyProvider.GOOGLE_CLOUD_TTS) },
                                )
                                NeonGlassDivider(modifier = Modifier.padding(start = 66.dp))
                                ApiProviderRow(
                                    provider = KeyProvider.MURF_AI,
                                    saved = state.murfAiSaved,
                                    onClick = { onOpenKeyEditor(KeyProvider.MURF_AI) },
                                )
                            }
                        }
                    }
                }

                item(key = "api_setup_footer") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = StarlightMuted,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(R.string.keys_stored_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                    }
                }

                item(key = "api_setup_bottom_spacer") {
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun ApiProviderRow(
    provider: KeyProvider,
    saved: Boolean,
    statusText: String? = null,
    subtitleOverride: String? = null,
    onClick: () -> Unit,
) {
    val badgeColor = when (provider) {
        KeyProvider.GEMINI -> SignalEmerald
        KeyProvider.OPEN_ROUTER -> HorizonCyan
        KeyProvider.SONIOX -> AuroraIndigo
        KeyProvider.ELEVENLABS -> NeonBlue
        KeyProvider.GOOGLE_CLOUD_TTS -> HorizonCyan
        KeyProvider.MURF_AI -> StarGold
    }
    val icon = when (provider) {
        KeyProvider.GEMINI -> Icons.Rounded.AutoAwesome
        KeyProvider.OPEN_ROUTER -> Icons.AutoMirrored.Rounded.AltRoute
        KeyProvider.SONIOX -> Icons.Rounded.GraphicEq
        KeyProvider.ELEVENLABS,
        KeyProvider.GOOGLE_CLOUD_TTS,
        KeyProvider.MURF_AI -> Icons.Rounded.RecordVoiceOver
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(SettingsRectangleHeight)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("provider_row_${provider.name.lowercase()}"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    Brush.linearGradient(
                        listOf(badgeColor.copy(alpha = 0.28f), badgeColor.copy(alpha = 0.12f)),
                    ),
                )
                .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = provider.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = StarlightWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitleOverride ?: provider.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (saved) {
            NeonGlowBadge(text = statusText ?: "Saved", accent = SignalEmerald)
        } else {
            Text(statusText ?: "Add", style = MaterialTheme.typography.labelLarge, color = HorizonCyan)
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = StarlightMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ApiCustomProviderRow(
    title: String,
    subtitle: String,
    configured: Boolean,
    onClick: () -> Unit,
) {
    val badgeColor = if (configured) SignalEmerald else AuroraIndigo
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(SettingsRectangleHeight)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("settings_custom_provider_row"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    Brush.linearGradient(
                        listOf(badgeColor.copy(alpha = 0.28f), badgeColor.copy(alpha = 0.12f)),
                    ),
                )
                .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
        ) {
            Icon(
                imageVector = Icons.Rounded.Public,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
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
        }
        if (configured) {
            NeonGlowBadge(text = "Saved", accent = SignalEmerald)
        } else {
            Text("Setup", style = MaterialTheme.typography.labelLarge, color = HorizonCyan)
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = StarlightMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}
