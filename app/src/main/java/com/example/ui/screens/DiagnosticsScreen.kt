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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.diagnostics.SelfCheckEngine
import com.example.core.diagnostics.SelfCheckEngine.DiagnosticCategoryResult
import com.example.core.diagnostics.SelfCheckEngine.DiagnosticStatus
import com.example.ui.SessionUiState
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

@Composable
fun DiagnosticsScreen(
    state: SessionUiState,
    onBack: () -> Unit,
    onNavigateRoute: (String) -> Unit,
) {
    val context = LocalContext.current
    var runCount by remember { mutableStateOf(0) }
    val results = remember(state, runCount) {
        SelfCheckEngine.runDiagnostics(context, state)
    }

    val greenCount = results.count { it.status == DiagnosticStatus.GREEN }
    val yellowCount = results.count { it.status == DiagnosticStatus.YELLOW }
    val redCount = results.count { it.status == DiagnosticStatus.RED }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = "Self-Check Diagnostics",
                subtitle = "$greenCount working · $yellowCount limited · $redCount failed",
                onBack = onBack,
                backTestTag = "diagnostics_back_button",
                actions = {
                    IconButton(
                        onClick = { runCount++ },
                        modifier = Modifier.testTag("diagnostics_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Re-run diagnostics",
                            tint = HorizonCyan,
                        )
                    }
                },
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .testTag("diagnostics_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "summary_card") {
                    val overallAccent = when {
                        redCount > 0 -> SignalCrimson
                        yellowCount > 0 -> SignalAmber
                        else -> SignalEmerald
                    }
                    NeonGlassCard(
                        cornerRadius = 20.dp,
                        accent = overallAccent,
                        highlighted = true,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Icon(
                                imageVector = when {
                                    redCount > 0 -> Icons.Rounded.ErrorOutline
                                    yellowCount > 0 -> Icons.Rounded.WarningAmber
                                    else -> Icons.Rounded.CheckCircle
                                },
                                contentDescription = "Overall diagnostic health",
                                tint = overallAccent,
                                modifier = Modifier.size(28.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        redCount > 0 -> "Action needed on $redCount category(s)"
                                        yellowCount > 0 -> "Operational with $yellowCount limitation(s)"
                                        else -> "All 7 subsystems verified working"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StarlightWhite,
                                )
                                Text(
                                    text = "Live check against real device permissions, services, and settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                        }
                    }
                }

                items(results, key = { it.id }) { item ->
                    DiagnosticCategoryCard(
                        item = item,
                        onOpenRoute = { onNavigateRoute(item.settingsRoute) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCategoryCard(
    item: DiagnosticCategoryResult,
    onOpenRoute: () -> Unit,
) {
    val accent: Color = when (item.status) {
        DiagnosticStatus.GREEN -> SignalEmerald
        DiagnosticStatus.YELLOW -> SignalAmber
        DiagnosticStatus.RED -> SignalCrimson
        DiagnosticStatus.GREY -> StarlightMuted
    }
    val icon: ImageVector = when (item.id) {
        "ai_engine" -> Icons.Rounded.AutoAwesome
        "permissions" -> Icons.Rounded.Security
        "system_control" -> Icons.Rounded.SettingsSuggest
        "automation" -> Icons.Rounded.TouchApp
        "screen_observation" -> Icons.Rounded.RemoveRedEye
        "voice" -> Icons.Rounded.Mic
        "task_execution" -> Icons.Rounded.TaskAlt
        else -> Icons.Rounded.HelpOutline
    }

    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = accent,
        highlighted = item.status == DiagnosticStatus.RED,
        onClick = onOpenRoute,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .testTag("diagnostic_card_${item.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = item.title,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = StarlightWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    NeonGlowBadge(
                        text = item.status.label.uppercase(),
                        accent = accent,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightWhite.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Open settings for ${item.title}",
                tint = StarlightMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
