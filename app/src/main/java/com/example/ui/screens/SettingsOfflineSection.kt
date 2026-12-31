package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.offline.OfflineModelSpec
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.SettingsRectangleHeight
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarGold
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

/**
 * Prominent Online / Offline segmented pill matching the unified neon glass Settings theme.
 */
@Composable
internal fun OnlineOfflineModeToggle(
    isOffline: Boolean,
    onSelectOnline: () -> Unit,
    onSelectOffline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(SettingsRectangleHeight)
            .clip(RoundedCornerShape(22.dp))
            .background(DeepSpace.copy(alpha = 0.72f))
            .border(1.dp, NeonBlue.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
            .padding(3.dp),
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
    val activeAccent = HorizonCyan
    val borderColor by animateColorAsState(
        targetValue = if (selected) activeAccent else Color.Transparent,
        animationSpec = tween(220),
        label = "toggle_border",
    )
    val bgTop = if (selected) activeAccent.copy(alpha = 0.22f) else Color.Transparent
    val bgBottom = if (selected) DeepSpace.copy(alpha = 0.85f) else Color.Transparent

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(19.dp))
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
            .border(
                width = if (selected) 2.dp else 0.dp,
                color = borderColor,
                shape = RoundedCornerShape(19.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = if (isOfflineHalf) Icons.Rounded.CloudOff else Icons.Rounded.Cloud,
            contentDescription = null,
            tint = if (selected) activeAccent else StarlightMuted,
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) StarlightWhite else StarlightMuted,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) StarlightWhite.copy(alpha = 0.82f) else StarlightMuted.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(activeAccent),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "$title active",
                    tint = Obsidian,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
internal fun OfflineSettingsDashboard(
    downloadedModels: List<OfflineModelSpec>,
    selectedModelId: String?,
    voskInstalledCount: Int,
    piperInstalledCount: Int,
    myVoiceReady: Boolean,
    skipCountdowns: Boolean,
    permissionsCompleted: Int,
    permissionsTotal: Int,
    actionLogCount: Int,
    onSelectOfflineModel: (String) -> Unit,
    onToggleSkipCountdowns: (Boolean) -> Unit,
    onOpenModels: () -> Unit,
    onOpenSpeech: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenControlLog: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    Column(
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // ACTIVE ENGINE — horizontal slider for all downloaded offline models (same theme as Online)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            NeonSectionHeader(
                title = stringResource(R.string.section_active_engine),
                accent = HorizonCyan,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            if (downloadedModels.isEmpty()) {
                NeonGlassCard(
                    cornerRadius = 18.dp,
                    accent = NeonBlue,
                    secondaryAccent = HorizonCyan,
                    highlighted = false,
                    onClick = onOpenModels,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(SettingsRectangleHeight)
                        .testTag("offline_settings_active_engine_card"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(SettingsRectangleHeight)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(HorizonCyan.copy(alpha = 0.16f))
                                .border(1.dp, HorizonCyan.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = HorizonCyan,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = "Offline Model",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = StarlightWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "No model downloaded yet",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        NeonGlowBadge(
                            text = "Setup",
                            accent = SignalAmber,
                        )
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Manage offline models",
                            tint = StarlightMuted,
                        )
                    }
                }
            } else {
                val activeId = selectedModelId?.takeIf { id -> downloadedModels.any { it.id == id } }
                    ?: downloadedModels.first().id
                val initialPage = downloadedModels.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
                val pagerState = rememberPagerState(
                    initialPage = initialPage,
                    pageCount = { downloadedModels.size },
                )
                LaunchedEffect(activeId, downloadedModels.size) {
                    val target = downloadedModels.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
                    if (pagerState.currentPage != target && target in downloadedModels.indices) {
                        pagerState.animateScrollToPage(target)
                    }
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    HorizontalPager(
                        state = pagerState,
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        pageSpacing = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("offline_engine_slider"),
                    ) { page ->
                        val spec = downloadedModels[page]
                        val selected = spec.id == activeId
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = if (selected) NeonBlue else HorizonCyan,
                            secondaryAccent = if (selected) HorizonCyan else AuroraIndigo,
                            highlighted = selected,
                            onClick = {
                                if (selected) onOpenModels() else onSelectOfflineModel(spec.id)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SettingsRectangleHeight)
                                .testTag("offline_model_slide_${spec.id}"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(SettingsRectangleHeight)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                if (selected) {
                                    NeonSelectedCheckmark(
                                        accent = SignalEmerald,
                                        contentDescription = "Selected offline model",
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background((if (selected) StarGold else HorizonCyan).copy(alpha = 0.16f))
                                        .border(1.dp, (if (selected) StarGold else HorizonCyan).copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Memory,
                                        contentDescription = null,
                                        tint = if (selected) StarGold else HorizonCyan,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = spec.shortName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = StarlightWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${spec.ramTierLabel} · Downloaded",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Manage offline models",
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else {
                                    CompactActionPill(
                                        label = "Select",
                                        accent = HorizonCyan,
                                    )
                                }
                            }
                        }
                    }

                    if (downloadedModels.size > 1 && pagerState.currentPage > 0) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 1.dp)
                                .size(width = 18.dp, height = 56.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(DeepSpace.copy(alpha = 0.72f))
                                .border(1.dp, NeonBlue.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                                .clickable {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = "Previous offline model",
                                tint = StarlightWhite.copy(alpha = 0.9f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    if (downloadedModels.size > 1 && pagerState.currentPage < downloadedModels.lastIndex) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 1.dp)
                                .size(width = 18.dp, height = 56.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(DeepSpace.copy(alpha = 0.72f))
                                .border(1.dp, NeonBlue.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                                .clickable {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Next offline model",
                                tint = StarlightWhite.copy(alpha = 0.9f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        // ENGINE SETUP
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp),
        ) {
            NeonSectionHeader(title = stringResource(R.string.section_engine_setup), accent = HorizonCyan)
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = NeonBlue,
                onClick = onOpenModels,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SettingsRectangleHeight)
                    .testTag("offline_settings_download_model_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SettingsRectangleHeight)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(NeonBlue.copy(alpha = 0.28f), HorizonCyan.copy(alpha = 0.14f)),
                                ),
                            )
                            .border(1.dp, NeonBlue.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = HorizonCyan,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Download Model",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = StarlightWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Approved Hugging Face catalog, Vision & OCR",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    CompactActionPill(label = "Browse", accent = HorizonCyan)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                }
            }
        }

        // VOICE INPUT & OUTPUT (matching Online order, names, and icon colors)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp),
        ) {
            NeonSectionHeader(title = stringResource(R.string.section_voice_input_output), accent = AuroraIndigo)
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = AuroraIndigo,
                secondaryAccent = HorizonCyan,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(SettingsRectangleHeight)
                            .clickable(onClick = onOpenSpeech)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("offline_settings_vosk_row"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(AuroraIndigo.copy(alpha = 0.18f)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Offline voice input",
                                tint = AuroraIndigo,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Voice Input (Offline Vosk)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = StarlightWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (voskInstalledCount > 0) "$voskInstalledCount model(s) installed" else "Download voice recognition",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = if (voskInstalledCount > 0) "Manage" else "Download",
                            style = MaterialTheme.typography.labelLarge,
                            color = AuroraIndigo,
                        )
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                    }
                    NeonGlassDivider(modifier = Modifier.padding(start = 58.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(SettingsRectangleHeight)
                            .clickable(onClick = onOpenSpeech)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("offline_settings_voice_package_row"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(SignalEmerald.copy(alpha = 0.16f)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RecordVoiceOver,
                                contentDescription = "Offline voice output",
                                tint = SignalEmerald,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Voice Output (Offline Piper)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = StarlightWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "$piperInstalledCount Piper voice(s)" + if (myVoiceReady) " · My Voice ready" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        CompactActionPill(
                            label = if (piperInstalledCount > 0) "Manage" else "Download",
                            accent = SignalEmerald,
                        )
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                    }
                }
            }
        }

        // PERMISSIONS (unified theme matching Online mode)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp),
        ) {
            NeonSectionHeader(title = stringResource(R.string.section_system), accent = HorizonCyan)
            val permDone = permissionsCompleted == permissionsTotal
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = if (permDone) HorizonCyan else NeonBlue,
                onClick = onOpenPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SettingsRectangleHeight)
                    .testTag("offline_settings_permissions_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SettingsRectangleHeight)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    val permAccent = if (permDone) SignalEmerald else SignalAmber
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(permAccent.copy(alpha = 0.18f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccessibilityNew,
                            contentDescription = "Permissions",
                            tint = permAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Permissions & Control",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StarlightWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Complete all required permissions for offline control",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    CompactActionPill(
                        label = "$permissionsCompleted/$permissionsTotal",
                        accent = if (permDone) HorizonCyan else SignalAmber,
                    )
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                }
            }
        }

        // SAFETY (matching Online mode theme)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp),
        ) {
            NeonSectionHeader(title = stringResource(R.string.section_safety), accent = SignalAmber)
            val safeAccent = if (skipCountdowns) SignalAmber else HorizonCyan
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = safeAccent,
                highlighted = skipCountdowns,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SettingsRectangleHeight)
                    .testTag("offline_settings_safety_card"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SettingsRectangleHeight)
                        .clickable { onToggleSkipCountdowns(!skipCountdowns) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(safeAccent.copy(alpha = 0.16f))
                            .border(1.dp, safeAccent.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = "Safety", tint = safeAccent, modifier = Modifier.size(19.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Safety Diagnostic Permission",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StarlightWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (skipCountdowns) "Action countdown skipped · Runs immediately" else "Skip action countdown before offline steps",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StardiveSliderSwitch(
                        checked = skipCountdowns,
                        onCheckedChange = onToggleSkipCountdowns,
                        checkedAccent = SignalAmber,
                        modifier = Modifier.testTag("offline_skip_countdowns_switch"),
                    )
                }
            }
        }

        // DIAGNOSTICS (matching Online mode theme)
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp),
        ) {
            NeonSectionHeader(title = stringResource(R.string.section_diagnostics), accent = HorizonCyan)
            NeonGlassCard(
                cornerRadius = 20.dp,
                accent = HorizonCyan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SettingsRectangleHeight),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SettingsRectangleHeight)
                        .clickable(onClick = onOpenControlLog)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("offline_settings_action_log_row"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NeonBlue.copy(alpha = 0.16f))
                            .border(1.dp, NeonBlue.copy(alpha = 0.42f), RoundedCornerShape(10.dp)),
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = "Local action log", tint = NeonBlue, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.label_local_action_log),
                        style = MaterialTheme.typography.bodyLarge,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (actionLogCount > 0) {
                        NeonGlowBadge(text = "$actionLogCount", accent = HorizonCyan, modifier = Modifier.padding(end = 6.dp))
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = StarlightMuted)
                }
            }
        }
    }
}

@Composable
private fun CompactActionPill(
    label: String,
    accent: Color,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(DeepSpace.copy(alpha = 0.85f))
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
        )
    }
}
