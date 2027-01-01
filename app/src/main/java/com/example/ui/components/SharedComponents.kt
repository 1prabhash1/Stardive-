package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.actionmodels.ActionChoice
import com.example.core.actionmodels.OpenRouterSpeechModel
import com.example.core.actionmodels.VoiceChoice
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.offline.TinyAsrCatalog
import com.example.core.offline.VoskCatalog
import com.example.data.ActionCatalog
import com.example.ui.EngineMode
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated

@Composable
fun LevelBar(
    level: Float,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val animatedLevel by animateFloatAsState(
        targetValue = if (active) level.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 90),
        label = "mic_level",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.5.dp, HorizonCyan.copy(alpha = if (active) 0.55f else 0.22f), CircleShape),
    ) {
        val fraction = if (active) maxOf(0.05f, animatedLevel) else 0.0f
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(listOf(NeonBlue, HorizonCyan, SignalEmerald)),
                    ),
            )
        }
    }
}

@Composable
fun ModelPickersCard(
    actionChoice: ActionChoice,
    voiceChoice: VoiceChoice,
    catalog: ActionCatalog,
    enabled: Boolean,
    isRunning: Boolean,
    engineMode: EngineMode = EngineMode.GEMINI_LIVE,
    geminiModelCategory: GeminiModelCategory = GeminiModelCategory.LIVE,
    geminiLiveModel: String = "",
    geminiStaticModel: String = "",
    sonioxSaved: Boolean = false,
    openRouterSaved: Boolean = false,
    offlineVoskModelId: String? = null,
    installedVoskModelIds: Set<String> = emptySet(),
    offlineTinyAsrModelId: String? = null,
    installedTinyAsrModelIds: Set<String> = emptySet(),
    useTinyAsrOffline: Boolean = false,
    voiceOutputLabel: String = "Puck",
    onSelectOfflineVosk: (String) -> Unit = {},
    onSelectOfflineTinyAsr: (String) -> Unit = {},
    onOpenOfflineSpeech: () -> Unit = {},
    onOpenVoiceOutput: () -> Unit = {},
    onSelectVoice: (VoiceChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val engineLabel = when (engineMode) {
        EngineMode.GEMINI_LIVE -> "Active Engine · ${geminiModelCategory.label}"
        EngineMode.OPEN_ROUTER -> "Active Engine · OpenRouter"
        EngineMode.CUSTOM_PROVIDER -> "Active Engine · Custom"
        EngineMode.OFFLINE -> "Active Engine · Offline"
    }
    val engineDisplay = when (engineMode) {
        EngineMode.GEMINI_LIVE -> {
            val raw = if (geminiModelCategory == GeminiModelCategory.LIVE) {
                geminiLiveModel
            } else {
                geminiStaticModel
            }
            GeminiModelCatalog.displayNameFor(rawId = raw, category = geminiModelCategory)
        }
        EngineMode.OPEN_ROUTER -> catalog.model(actionChoice.id).name
        EngineMode.CUSTOM_PROVIDER -> "Custom AI"
        EngineMode.OFFLINE -> "Local GGUF + Fixed Rules"
    }
    val isOffline = engineMode == EngineMode.OFFLINE
    val activeTinyAsrSpec = remember(offlineTinyAsrModelId, installedTinyAsrModelIds) {
        val chosen = offlineTinyAsrModelId?.takeIf { installedTinyAsrModelIds.contains(it) }
            ?: installedTinyAsrModelIds.firstOrNull()
        TinyAsrCatalog.findSpec(chosen)
    }
    val activeVoskSpec = remember(offlineVoskModelId, installedVoskModelIds) {
        val chosen = offlineVoskModelId?.takeIf { installedVoskModelIds.contains(it) }
            ?: installedVoskModelIds.firstOrNull()
        VoskCatalog.findSpec(chosen)
    }
    val offlineSpeechReady = activeTinyAsrSpec != null || activeVoskSpec != null
    val voiceInputLabel = if (isOffline) {
        when {
            useTinyAsrOffline && activeTinyAsrSpec != null -> activeTinyAsrSpec.displayName
            activeVoskSpec != null -> "Vosk · ${activeVoskSpec.displayName}"
            activeTinyAsrSpec != null -> activeTinyAsrSpec.displayName
            else -> "Install TinyASR / Vosk"
        }
    } else {
        voiceChoice.title
    }
    var showVoiceMenu by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        NeonGlassCard(
            cornerRadius = 22.dp,
            accent = HorizonCyan,
            secondaryAccent = AuroraIndigo,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("action_model_row"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HorizonCyan.copy(alpha = 0.16f))
                        .border(1.dp, HorizonCyan.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = if (enabled) HorizonCyan else StarlightMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = engineLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = engineDisplay,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                NeonSelectedCheckmark(
                    accent = SignalEmerald,
                    contentDescription = "Selected engine",
                    modifier = Modifier.size(24.dp),
                )
            }

            NeonGlassDivider(modifier = Modifier.padding(start = 62.dp, end = 16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .clickable(enabled = enabled) { showVoiceMenu = true }
                            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)
                            .testTag("voice_model_row"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(HorizonCyan.copy(alpha = 0.14f))
                                .border(1.dp, HorizonCyan.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Voice input",
                                tint = if (enabled) HorizonCyan else StarlightMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Voice input",
                                style = MaterialTheme.typography.labelSmall,
                                color = StarlightMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = voiceInputLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    !enabled -> StarlightMuted
                                    isOffline && !offlineSpeechReady -> SignalAmber
                                    isOffline -> SignalEmerald
                                    else -> StarlightWhite
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showVoiceMenu,
                        onDismissRequest = { showVoiceMenu = false },
                        containerColor = SurfaceElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.border(1.dp, BorderSubtle, RoundedCornerShape(16.dp)),
                    ) {
                    if (isOffline) {
                        val installedTinySpecs = TinyAsrCatalog.allPacks().filter { installedTinyAsrModelIds.contains(it.id) }
                        if (installedTinySpecs.isNotEmpty()) {
                            Text(
                                text = "TINYASR · SILERO VAD + MULTILINGUAL",
                                style = MaterialTheme.typography.labelSmall,
                                color = HorizonCyan,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            installedTinySpecs.forEach { spec ->
                                VoiceMenuItem(
                                    label = spec.displayName,
                                    selected = useTinyAsrOffline && spec.id == activeTinyAsrSpec?.id,
                                    onClick = {
                                        onSelectOfflineTinyAsr(spec.id)
                                        showVoiceMenu = false
                                    },
                                )
                            }
                            HorizontalDivider(color = HorizonCyan.copy(alpha = 0.18f), modifier = Modifier.padding(vertical = 4.dp))
                        }
                        Text(
                            text = "OFFLINE VOICE INPUT (VOSK)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                        val installedSpecs = VoskCatalog.SUPPORTED_MODELS.filter { installedVoskModelIds.contains(it.id) }
                        if (installedSpecs.isEmpty() && installedTinySpecs.isEmpty()) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "No offline speech model installed",
                                        color = StarlightMuted,
                                    )
                                },
                                onClick = {
                                    showVoiceMenu = false
                                    onOpenOfflineSpeech()
                                },
                            )
                        } else {
                            installedSpecs.forEach { spec ->
                                VoiceMenuItem(
                                    label = "${spec.displayName} (${spec.languageCode})",
                                    selected = !useTinyAsrOffline && spec.id == activeVoskSpec?.id,
                                    onClick = {
                                        onSelectOfflineVosk(spec.id)
                                        showVoiceMenu = false
                                    },
                                )
                            }
                        }
                        HorizontalDivider(color = HorizonCyan.copy(alpha = 0.18f), modifier = Modifier.padding(vertical = 4.dp))
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Manage TinyASR & Vosk speech →",
                                    fontWeight = FontWeight.SemiBold,
                                    color = HorizonCyan,
                                )
                            },
                            onClick = {
                                showVoiceMenu = false
                                onOpenOfflineSpeech()
                            },
                        )
                    } else {
                        val primaries = buildList {
                            add(VoiceChoice.Automatic)
                            add(VoiceChoice.TinyAsr)
                            if (sonioxSaved || voiceChoice == VoiceChoice.Soniox) {
                                add(VoiceChoice.Soniox)
                            }
                            add(VoiceChoice.AndroidSpeech)
                        }
                        primaries.forEach { choice ->
                            VoiceMenuItem(
                                label = choice.title,
                                selected = choice == voiceChoice,
                                onClick = {
                                    onSelectVoice(choice)
                                    showVoiceMenu = false
                                },
                            )
                        }
                        if (openRouterSaved || voiceChoice is VoiceChoice.OpenRouter) {
                            HorizontalDivider(color = HorizonCyan.copy(alpha = 0.18f), modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "OPENROUTER · LIVE (ALPHA)",
                                style = MaterialTheme.typography.labelSmall,
                                color = StarlightMuted,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            OpenRouterSpeechModel.entries.filter { it.isLive }.forEach { model ->
                                val choice = VoiceChoice.OpenRouter(model)
                                VoiceMenuItem(
                                    label = choice.title,
                                    selected = choice == voiceChoice,
                                    onClick = {
                                        onSelectVoice(choice)
                                        showVoiceMenu = false
                                    },
                                )
                            }
                            HorizontalDivider(color = HorizonCyan.copy(alpha = 0.18f), modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "OPENROUTER · AFTER A PAUSE",
                                style = MaterialTheme.typography.labelSmall,
                                color = StarlightMuted,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                            OpenRouterSpeechModel.entries.filter { !it.isLive }.forEach { model ->
                                val choice = VoiceChoice.OpenRouter(model)
                                VoiceMenuItem(
                                    label = choice.title,
                                    selected = choice == voiceChoice,
                                    onClick = {
                                        onSelectVoice(choice)
                                        showVoiceMenu = false
                                    },
                                )
                            }
                        }
                    }
                    }
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(34.dp)
                        .background(BorderSubtle.copy(alpha = 0.75f)),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp)
                        .clickable(enabled = enabled) {
                            if (isOffline) onOpenOfflineSpeech() else onOpenVoiceOutput()
                        }
                        .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
                        .testTag("voice_output_row"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NeonBlue.copy(alpha = 0.16f))
                            .border(1.dp, NeonBlue.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = "Voice output",
                            tint = if (enabled) NeonBlue else StarlightMuted,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Voice output",
                            style = MaterialTheme.typography.labelSmall,
                            color = StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = voiceOutputLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (enabled) StarlightWhite else StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Choose voice output",
                        tint = StarlightMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        val hint = if (isRunning) {
            "Stop the session to change models."
        } else if (isOffline) {
            when {
                useTinyAsrOffline && activeTinyAsrSpec != null ->
                    "Using offline TinyASR (${activeTinyAsrSpec.displayName}) + Silero VAD."
                activeVoskSpec != null ->
                    "Using offline Vosk (${activeVoskSpec.displayName}). No audio leaves your phone."
                activeTinyAsrSpec != null ->
                    "Using offline TinyASR (${activeTinyAsrSpec.displayName})."
                else ->
                    "Tap Voice input to install TinyASR or Hindi / English (India) Vosk offline."
            }
        } else {
            when (voiceChoice) {
                VoiceChoice.Automatic -> "Automatic uses Soniox when a key is available, otherwise Android Speech."
                VoiceChoice.TinyAsr -> "TinyASR neural Silero VAD + on-device speech recognition."
                VoiceChoice.AndroidSpeech -> "Android Speech uses on-device recognition when available."
                VoiceChoice.Soniox -> "Live streaming transcription with your Soniox key."
                is VoiceChoice.OpenRouter -> if (voiceChoice.model.isLive) {
                    "Live audio goes to OpenRouter. Requires Realtime alpha access and bills while connected."
                } else {
                    "OpenRouter transcribes each command after you pause. Use Stop for an immediate halt."
                }
            }
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.bodyMedium,
            color = StarlightMuted,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun VoiceMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) HorizonCyan else StarlightWhite,
            )
        },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = HorizonCyan,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else null,
        onClick = onClick,
    )
}

@Composable
fun StatusChip(
    label: String,
    ready: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor by animateColorAsState(
        targetValue = if (ready) SignalEmerald else SignalAmber,
        animationSpec = tween(220),
        label = "chip_dot",
    )
    val accentColor by animateColorAsState(
        targetValue = if (ready) HorizonCyan else SignalAmber,
        animationSpec = tween(220),
        label = "chip_accent",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "chip_scale",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .scale(scale)
            .heightIn(min = 40.dp)
            .neonGlassSurface(
                cornerRadius = 999.dp,
                accent = accentColor,
                highlighted = !ready,
                glowEnabled = false,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = accentColor.copy(alpha = 0.30f)),
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = StarlightWhite,
            maxLines = 1,
        )
    }
}

@Composable
fun ViewMoreToggleButton(
    expanded: Boolean,
    totalCount: Int? = null,
    accent: Color = HorizonCyan,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val label = when {
        expanded -> "Show less"
        totalCount != null -> "View more ($totalCount)"
        else -> "View more"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = if (expanded) 0.14f else 0.08f))
            .border(
                width = 1.dp,
                color = accent.copy(alpha = if (expanded) 0.55f else 0.35f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
        )
    }
}

