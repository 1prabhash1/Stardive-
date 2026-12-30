package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.offline.OfflineModelSpec
import com.example.ui.components.StardiveSliderSwitch

/**
 * Solar obsidian/amber Online / Offline sliding toggle rectangle matching every other Settings card.
 * Supports both horizontal swipe drag and tap selection.
 */
@Composable
internal fun OnlineOfflineModeToggle(
    isOffline: Boolean,
    onSelectOnline: () -> Unit,
    onSelectOffline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeAccent = SolarPalette.SolarOrange
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SOLAR_SETTINGS_CARD_RADIUS))
            .background(SolarPalette.CardSurface)
            .border(1.dp, SolarPalette.CardBorder, RoundedCornerShape(SOLAR_SETTINGS_CARD_RADIUS))
            .padding(4.dp)
            .testTag("settings_mode_slider"),
    ) {
        val segmentWidth = maxWidth / 2f
        val segmentWidthPx = with(density) { segmentWidth.toPx() }.coerceAtLeast(1f)
        var dragX by remember { mutableFloatStateOf(0f) }

        val thumbOffset by animateDpAsState(
            targetValue = if (isOffline) segmentWidth else 0.dp,
            animationSpec = spring(
                dampingRatio = 0.74f,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "online_offline_thumb_offset",
        )
        val thumbBorder by animateColorAsState(
            targetValue = activeAccent.copy(alpha = 0.85f),
            animationSpec = tween(220),
            label = "online_offline_thumb_border",
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(isOffline) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> dragX = offset.x },
                        onHorizontalDrag = { _, dragAmount ->
                            dragX += dragAmount
                            val targetOffline = dragX >= segmentWidthPx
                            if (targetOffline != isOffline) {
                                if (targetOffline) onSelectOffline() else onSelectOnline()
                            }
                        },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(segmentWidth)
                    .height(SOLAR_SCROLL_RECT_MIN_HEIGHT)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                activeAccent.copy(alpha = 0.22f),
                                SolarPalette.CardSurfaceElevated,
                            ),
                        ),
                    )
                    .border(1.5.dp, thumbBorder, RoundedCornerShape(14.dp)),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ToggleHalf(
                    selected = !isOffline,
                    title = stringResource(R.string.engine_toggle_online),
                    subtitle = stringResource(R.string.engine_toggle_online_sub),
                    isOfflineHalf = false,
                    onClick = onSelectOnline,
                    testTag = "settings_mode_online_button",
                    modifier = Modifier.weight(1f),
                )
                ToggleHalf(
                    selected = isOffline,
                    title = stringResource(R.string.engine_toggle_offline),
                    subtitle = stringResource(R.string.engine_toggle_offline_sub),
                    isOfflineHalf = true,
                    onClick = onSelectOffline,
                    testTag = "settings_mode_offline_button",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ToggleHalf(
    selected: Boolean,
    title: String,
    subtitle: String,
    isOfflineHalf: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val activeAccent = SolarPalette.SolarOrange

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = if (isOfflineHalf) Icons.Rounded.CloudOff else Icons.Rounded.Cloud,
            contentDescription = null,
            tint = if (selected) activeAccent else SolarPalette.TextDim,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) SolarPalette.TextWhite else SolarPalette.TextWarmMuted,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) SolarPalette.TextWarmMuted else SolarPalette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(SolarPalette.ReadyGreen),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "$title active",
                    tint = SolarPalette.VoidBlack,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

/**
 * Shared Model Specification toggle row placed inside the Active Engine card
 * in BOTH Online and Offline modes.
 */
@Composable
internal fun ActiveEngineSpecRow(
    specificationEnabled: Boolean,
    onToggleSpecification: (Boolean) -> Unit,
    onOpenModelSpecification: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
            .clickable(onClick = onOpenModelSpecification)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("settings_model_spec_row"),
    ) {
        SolarIconBadge(
            icon = Icons.Rounded.Tune,
            accent = if (specificationEnabled) SolarPalette.SolarOrange else SolarPalette.TextDim,
            size = 34.dp,
            iconSize = 18.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Model Specification",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = SolarPalette.TextWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (specificationEnabled) "Custom routing on · Tap to edit" else "Assign models per task",
                style = MaterialTheme.typography.bodySmall,
                color = if (specificationEnabled) SolarPalette.AmberGlow else SolarPalette.TextWarmMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        StardiveSliderSwitch(
            checked = specificationEnabled,
            onCheckedChange = onToggleSpecification,
            checkedAccent = SolarPalette.SolarOrange,
            uncheckedAccent = SolarPalette.TextDim,
            modifier = Modifier.testTag("active_engine_spec_switch"),
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "Open Model Specification",
            tint = SolarPalette.TextDim,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun OfflineSettingsDashboard(
    activeModelReady: Boolean,
    availableModels: List<OfflineModelSpec>,
    downloadedModelIds: Set<String>,
    activeModelId: String?,
    onSelectOfflineModel: (String?) -> Unit,
    activeVoskLabel: String,
    activeOutputLabel: String,
    useOfflineForProtectedScreens: Boolean,
    skipCountdowns: Boolean,
    permissionsCompleted: Int,
    permissionsTotal: Int,
    actionLogCount: Int,
    onToggleProtectedScreenHybrid: (Boolean) -> Unit,
    onToggleSkipCountdowns: (Boolean) -> Unit,
    onOpenModels: () -> Unit,
    onOpenVoiceInput: () -> Unit,
    onOpenVoiceOutput: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenControlLog: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        // 1. ACTIVE ENGINE (identical full-width sliding carousel + options card to Online mode)
        SolarSettingsSectionBlock(
            title = stringResource(R.string.section_active_engine),
            accent = SolarPalette.SolarOrange,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OfflineEngineCarousel(
                    availableModels = availableModels,
                    downloadedModelIds = downloadedModelIds,
                    activeModelId = activeModelId,
                    onSelectOfflineModel = onSelectOfflineModel,
                    onOpenModels = onOpenModels,
                )

                SolarGlassCard(
                    cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                    accent = SolarPalette.SolarOrange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("offline_settings_active_engine_card"),
                ) {
                    Column {
                        OfflineEngineOptionsSlider(
                            availableModels = availableModels,
                            downloadedModelIds = downloadedModelIds,
                            activeModelId = activeModelId,
                            onSelectOfflineModel = onSelectOfflineModel,
                            onOpenModels = onOpenModels,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        SolarGlassDivider(modifier = Modifier.padding(start = 62.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                                .clickable { onToggleProtectedScreenHybrid(!useOfflineForProtectedScreens) }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag("offline_protected_hybrid_row"),
                        ) {
                            SolarIconBadge(
                                icon = Icons.Rounded.VisibilityOff,
                                accent = if (useOfflineForProtectedScreens) SolarPalette.SolarOrange else SolarPalette.TextDim,
                                size = 34.dp,
                                iconSize = 18.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Use with Online (Protected)",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = SolarPalette.TextWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when {
                                        useOfflineForProtectedScreens && activeModelReady ->
                                            "Active — offline model views protected screens"
                                        useOfflineForProtectedScreens ->
                                            "Download an offline model or use glassy privacy"
                                        else ->
                                            "Let offline model safely handle protected screens"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (useOfflineForProtectedScreens) SolarPalette.AmberGlow else SolarPalette.TextWarmMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StardiveSliderSwitch(
                                checked = useOfflineForProtectedScreens,
                                onCheckedChange = onToggleProtectedScreenHybrid,
                                checkedAccent = SolarPalette.SolarOrange,
                                uncheckedAccent = SolarPalette.TextDim,
                                modifier = Modifier.testTag("offline_protected_hybrid_switch"),
                            )
                        }
                    }
                }
            }
        }

        // 2. ENGINE SETUP (mirrors Online API Setup & Keys card)
        SolarSettingsSectionBlock(
            title = stringResource(R.string.section_engine_setup),
            accent = SolarPalette.SolarOrange,
        ) {
            SolarGlassCard(
                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                accent = if (activeModelReady) SolarPalette.ReadyGreen else SolarPalette.SolarOrange,
                onClick = onOpenModels,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_download_model_card"),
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
                        icon = Icons.Rounded.Download,
                        accent = if (activeModelReady) SolarPalette.ReadyGreen else SolarPalette.SolarOrange,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Download Model",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = SolarPalette.TextWhite,
                        )
                        Text(
                            text = "Approved Hugging Face catalog, Vision & OCR",
                            style = MaterialTheme.typography.bodySmall,
                            color = SolarPalette.TextWarmMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SolarBadgePill(
                        text = if (activeModelReady) "Ready" else "Browse",
                        accent = if (activeModelReady) SolarPalette.ReadyGreen else SolarPalette.AmberGlow,
                    )
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = SolarPalette.TextDim,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 3. VOICE PACKAGE (identical 2-row 18.dp card to Online mode)
        SolarSettingsSectionBlock(
            title = stringResource(R.string.section_voice_packages),
            accent = SolarPalette.SolarOrange,
        ) {
            SolarGlassCard(
                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                accent = SolarPalette.SolarOrange,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                            .clickable(onClick = onOpenVoiceInput)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("offline_settings_vosk_row"),
                    ) {
                        SolarIconBadge(
                            icon = Icons.Rounded.Mic,
                            accent = SolarPalette.SolarOrange,
                            size = 36.dp,
                            iconSize = 18.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Voice Input",
                                style = MaterialTheme.typography.bodyLarge,
                                color = SolarPalette.TextWhite,
                            )
                            Text(
                                text = activeVoskLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = SolarPalette.TextWarmMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Configure offline voice input",
                            tint = SolarPalette.TextDim,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    SolarGlassDivider(modifier = Modifier.padding(start = 64.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                            .clickable(onClick = onOpenVoiceOutput)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("offline_settings_voice_package_row"),
                    ) {
                        SolarIconBadge(
                            icon = Icons.Rounded.RecordVoiceOver,
                            accent = SolarPalette.AmberGlow,
                            size = 36.dp,
                            iconSize = 18.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Voice Output",
                                style = MaterialTheme.typography.bodyLarge,
                                color = SolarPalette.TextWhite,
                            )
                            Text(
                                text = activeOutputLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = SolarPalette.TextWarmMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Configure offline voice output",
                            tint = SolarPalette.TextDim,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // 4. PERMISSIONS & CONTROL (identical 18.dp card to Online mode)
        val permDone = permissionsCompleted == permissionsTotal
        val permAccent = if (permDone) SolarPalette.ReadyGreen else SolarPalette.WarningAmber
        SolarSettingsSectionBlock(
            title = stringResource(R.string.section_system),
            accent = permAccent,
        ) {
            SolarGlassCard(
                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                accent = permAccent,
                highlighted = !permDone,
                onClick = onOpenPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_permissions_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SolarIconBadge(icon = Icons.Rounded.VerifiedUser, accent = permAccent)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Permissions & Control",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = SolarPalette.TextWhite,
                        )
                        Text(
                            text = if (permDone) "All complete" else "${permissionsTotal - permissionsCompleted} remaining",
                            style = MaterialTheme.typography.bodySmall,
                            color = SolarPalette.TextWarmMuted,
                        )
                    }
                    SolarBadgePill(text = "$permissionsCompleted/$permissionsTotal", accent = permAccent)
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Open Permissions & Control",
                        tint = SolarPalette.TextDim,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 5. SAFETY (identical 18.dp card to Online mode)
        val safeAccent = if (skipCountdowns) SolarPalette.WarningAmber else SolarPalette.SolarOrange
        SolarSettingsSectionBlock(
            title = stringResource(R.string.section_safety),
            accent = safeAccent,
        ) {
            SolarGlassCard(
                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                accent = safeAccent,
                highlighted = skipCountdowns,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_safety_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                        .clickable { onToggleSkipCountdowns(!skipCountdowns) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SolarIconBadge(icon = Icons.Rounded.Shield, accent = safeAccent, size = 36.dp, iconSize = 19.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.label_skip_countdowns),
                            style = MaterialTheme.typography.bodyLarge,
                            color = SolarPalette.TextWhite,
                        )
                        Text(
                            text = if (skipCountdowns) "Runs immediately" else "Shows countdown first",
                            style = MaterialTheme.typography.bodySmall,
                            color = SolarPalette.TextWarmMuted,
                        )
                    }
                    StardiveSliderSwitch(
                        checked = skipCountdowns,
                        onCheckedChange = onToggleSkipCountdowns,
                        checkedAccent = SolarPalette.WarningAmber,
                        uncheckedAccent = SolarPalette.TextDim,
                        modifier = Modifier.testTag("offline_skip_countdowns_switch"),
                    )
                }
            }
        }

        // 6. DIAGNOSTICS (identical Solar card to Online mode)
        SolarSettingsSectionBlock(
            title = stringResource(R.string.section_diagnostics),
            accent = SolarPalette.SolarOrange,
        ) {
            SolarGlassCard(
                cornerRadius = SOLAR_SETTINGS_CARD_RADIUS,
                accent = SolarPalette.SolarOrange,
                onClick = onOpenControlLog,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("offline_settings_action_log_row"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SOLAR_SCROLL_RECT_MIN_HEIGHT)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SolarIconBadge(icon = Icons.Rounded.GraphicEq, accent = SolarPalette.AmberGlow, size = 36.dp, iconSize = 18.dp)
                    Text(
                        text = stringResource(R.string.label_local_action_log),
                        style = MaterialTheme.typography.bodyLarge,
                        color = SolarPalette.TextWhite,
                        modifier = Modifier.weight(1f),
                    )
                    if (actionLogCount > 0) {
                        SolarBadgePill(text = "$actionLogCount", accent = SolarPalette.SolarOrange)
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = SolarPalette.TextDim,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
