package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.core.neural.ActionMastery
import com.example.core.neural.LearnedStepEvent
import com.example.core.neural.NeuralLearningSnapshot
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun NeuralLearningScreen(
    snapshot: NeuralLearningSnapshot,
    onResetWeights: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmReset by remember { mutableStateOf(false) }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.neural_screen_title),
                subtitle = "28→32→16→4 MLP · v2 · Prioritized Replay",
                onBack = onBack,
                backTestTag = "neural_back_button",
                actions = {
                    if (snapshot.stepsTrained > 0) {
                        TextButton(
                            onClick = { confirmReset = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("neural_reset_button"),
                        ) {
                            Text("Reset", color = SignalCrimson, fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    NeonGlassCard(
                        cornerRadius = 20.dp,
                        accent = AuroraIndigo,
                        secondaryAccent = HorizonCyan,
                        glowEnabled = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("neural_metrics_card"),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Psychology,
                                    contentDescription = null,
                                    tint = HorizonCyan,
                                    modifier = Modifier.size(22.dp),
                                )
                                Text(
                                    text = "On-Device Step Model",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = StarlightWhite,
                                    modifier = Modifier.weight(1f),
                                )
                                NeonGlowBadge(
                                    text = "${snapshot.stepsTrained} steps",
                                    accent = AuroraIndigo,
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                MetricTile(
                                    label = "Accuracy",
                                    value = if (snapshot.stepsTrained > 0) "${(snapshot.accuracy * 100f).roundToInt()}%" else "—",
                                    accent = SignalEmerald,
                                    modifier = Modifier.weight(1f),
                                )
                                MetricTile(
                                    label = "Avg Loss",
                                    value = if (snapshot.stepsTrained > 0) String.format(Locale.US, "%.3f", snapshot.avgLoss) else "—",
                                    accent = HorizonCyan,
                                    modifier = Modifier.weight(1f),
                                )
                                MetricTile(
                                    label = "Confidence",
                                    value = if (snapshot.stepsTrained > 0) "${(snapshot.avgConfidence * 100f).roundToInt()}%" else "—",
                                    accent = NeonBlue,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                MetricTile(
                                    label = "Error Rate",
                                    value = if (snapshot.stepsTrained > 0) "${(snapshot.errorRate * 100f).roundToInt()}%" else "—",
                                    accent = if (snapshot.errorRate <= 0.25f) SignalEmerald else SignalAmber,
                                    modifier = Modifier.weight(1f),
                                )
                                MetricTile(
                                    label = "Replay Mem",
                                    value = "${snapshot.replayCount}/512",
                                    accent = NeonBlue,
                                    modifier = Modifier.weight(1f),
                                )
                                MetricTile(
                                    label = "Rounds",
                                    value = snapshot.consolidationRounds.toString(),
                                    accent = HorizonCyan,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = SignalEmerald,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "More training = less error. Continuously learns and replays hard errors across online, custom, and offline modes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                        }
                    }
                }

                if (snapshot.topInsights.isNotEmpty()) {
                    item {
                        NeonSectionHeader(
                            title = "Learned Advisories",
                            accent = HorizonCyan,
                        )
                        Spacer(Modifier.height(6.dp))
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = HorizonCyan,
                            glowEnabled = false,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                snapshot.topInsights.forEach { line ->
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = HorizonCyan,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(16.dp),
                                        )
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightWhite,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (snapshot.actionMasteries.isNotEmpty()) {
                    item {
                        NeonSectionHeader(
                            title = "Action Mastery",
                            accent = SignalEmerald,
                        )
                        Spacer(Modifier.height(6.dp))
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = SignalEmerald,
                            glowEnabled = false,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                snapshot.actionMasteries.forEachIndexed { index, mastery ->
                                    if (index > 0) {
                                        NeonGlassDivider()
                                    }
                                    ActionMasteryRow(mastery = mastery)
                                }
                            }
                        }
                    }
                }

                if (snapshot.recentEvents.isEmpty()) {
                    item {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = HorizonCyan,
                            glowEnabled = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("neural_empty_card"),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(20.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Psychology,
                                        contentDescription = null,
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Text(
                                        text = "No training steps recorded yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = StarlightWhite,
                                    )
                                }
                                Text(
                                    text = "Run voice commands with Stardive and the on-device neural network will train automatically after every tap, scroll, type, or navigation step.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                        }
                    }
                } else {
                    item {
                        NeonSectionHeader(
                            title = "Recent Training Steps",
                            accent = NeonBlue,
                        )
                    }
                    items(snapshot.recentEvents, key = { it.id }) { event ->
                        LearnedStepEventCard(event = event)
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.neural_reset_title), color = StarlightWhite) },
            text = { Text(stringResource(R.string.neural_reset_body), color = StarlightMuted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        onResetWeights()
                    },
                    modifier = Modifier.testTag("neural_confirm_reset_button"),
                ) {
                    Text(
                        stringResource(R.string.neural_reset_confirm),
                        color = SignalCrimson,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text(stringResource(R.string.action_cancel), color = StarlightWhite)
                }
            },
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(DeepSpace.copy(alpha = 0.72f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = StarlightMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActionMasteryRow(mastery: ActionMastery) {
    val empPct = (mastery.empiricalRate * 100f).roundToInt()
    val predPct = (mastery.predictedRate * 100f).roundToInt()
    val accent = when {
        empPct >= 75 -> SignalEmerald
        empPct >= 45 -> SignalAmber
        else -> SignalCrimson
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = mastery.actionCategory,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = StarlightWhite,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${mastery.successes}/${mastery.attempts} ok · pred $predPct% · actual $empPct%",
                style = MaterialTheme.typography.labelSmall,
                color = StarlightMuted,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(mastery.empiricalRate.coerceIn(0.04f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(NeonBlue, accent))),
            )
        }
    }
}

@Composable
private fun LearnedStepEventCard(event: LearnedStepEvent) {
    val dateLabel = remember(event.timestampMs) {
        SimpleDateFormat("h:mm:ss a", Locale.getDefault()).format(Date(event.timestampMs))
    }
    val accent = if (event.actualSucceeded && !event.errorDetected) SignalEmerald else SignalCrimson
    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = accent,
        glowEnabled = false,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("neural_event_${event.id}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = if (event.actualSucceeded && !event.errorDetected) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.ErrorOutline
                    },
                    contentDescription = if (event.actualSucceeded) "Step succeeded" else "Step failed",
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
                NeonGlowBadge(text = event.actionCategory, accent = HorizonCyan)
                Text(
                    text = event.packageName.substringAfterLast('.').ifBlank { event.packageName },
                    style = MaterialTheme.typography.labelSmall,
                    color = StarlightMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = StarlightMuted,
                )
            }

            Text(
                text = event.targetLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = StarlightWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val predPct = (event.predictedSuccess * 100f).roundToInt()
                val outcomeMark = if (event.actualSucceeded) "Succeeded" else "Failed"
                Text(
                    text = "Pred $predPct% → $outcomeMark · Loss ${String.format(Locale.US, "%.3f", event.loss)}",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                )
            }

            if (!event.recommendedAlternative.isNullOrBlank()) {
                Text(
                    text = "Suggested fallback: ${event.recommendedAlternative}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalAmber,
                )
            }
        }
    }
}
