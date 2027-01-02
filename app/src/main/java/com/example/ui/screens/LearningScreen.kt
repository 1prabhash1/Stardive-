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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.neural.ActionMastery
import com.example.core.neural.LearnedStepEvent
import com.example.core.neural.NeuralLearningSnapshot
import com.example.core.tasks.LessonEntity
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.neonTextFieldColors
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

private enum class LearningTab(val label: String) {
    ALL("All"),
    NEURAL("Neural"),
    RULES("Rules"),
    MEMORY("Memory & Profile"),
}

@Composable
fun LearningScreen(
    snapshot: NeuralLearningSnapshot,
    lessons: List<LessonEntity>,
    onDeleteLesson: (String) -> Unit,
    onClearAllLessons: () -> Unit,
    onResetNeuralWeights: () -> Unit,
    onConsolidateTraining: () -> Unit = {},
    onBack: () -> Unit,
    onOpenPersonalization: () -> Unit = {},
) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        com.example.core.memory.LongTermMemoryStore.load(context)
        com.example.core.memory.AssistantContextJournal.load(context)
        com.example.core.personalization.PersonalizationStore.load(context)
    }
    val memoryFacts by com.example.core.memory.LongTermMemoryStore.facts.collectAsState()
    val usageInsights by com.example.core.memory.LongTermMemoryStore.usageInsights.collectAsState()
    val personalConfig by com.example.core.personalization.PersonalizationStore.state.collectAsState()
    var journalRefreshTick by remember { mutableStateOf(0) }
    val journalEntries = remember(journalRefreshTick) {
        com.example.core.memory.AssistantContextJournal.current(context).asReversed().take(30)
    }
    var newMemoryKey by remember { mutableStateOf("") }
    var newMemoryValue by remember { mutableStateOf("") }
    var showAddMemoryDialog by remember { mutableStateOf(false) }

    var activeTab by remember { mutableStateOf(LearningTab.ALL) }
    var query by remember { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }

    val filteredLessons = remember(lessons, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            lessons
        } else {
            lessons.filter {
                it.scopeKey.lowercase().contains(q) ||
                    it.mistakeSummary.lowercase().contains(q) ||
                    it.lessonRule.lowercase().contains(q)
            }
        }
    }

    val hasAnyData = snapshot.stepsTrained > 0 || lessons.isNotEmpty()

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.learning_screen_title),
                subtitle = "${snapshot.stepsTrained} steps trained · ${lessons.size} saved rule(s)",
                onBack = onBack,
                backTestTag = "learning_back_button",
                actions = {
                    if (hasAnyData) {
                        TextButton(
                            onClick = { showResetDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("learning_reset_button"),
                        ) {
                            Text("Reset", color = SignalCrimson, fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
            )

            // Filter tabs
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                LearningTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val label = when (tab) {
                        LearningTab.ALL -> "All"
                        LearningTab.NEURAL -> "Neural (${snapshot.stepsTrained})"
                        LearningTab.RULES -> "Rules (${lessons.size})"
                        LearningTab.MEMORY -> "Memory (${memoryFacts.size})"
                    }
                    val accent = when (tab) {
                        LearningTab.ALL -> HorizonCyan
                        LearningTab.NEURAL -> AuroraIndigo
                        LearningTab.RULES -> SignalEmerald
                        LearningTab.MEMORY -> NeonBlue
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) {
                                    Brush.horizontalGradient(listOf(accent.copy(alpha = 0.28f), NeonBlue.copy(alpha = 0.16f)))
                                } else {
                                    Brush.horizontalGradient(listOf(DeepSpace.copy(alpha = 0.72f), DeepSpace.copy(alpha = 0.55f)))
                                },
                            )
                            .border(
                                width = if (selected) 1.3.dp else 1.dp,
                                color = if (selected) accent.copy(alpha = 0.88f) else accent.copy(alpha = 0.26f),
                                shape = RoundedCornerShape(999.dp),
                            )
                            .clickable { activeTab = tab }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("learning_tab_${tab.name.lowercase()}"),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) StarlightWhite else StarlightMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (activeTab == LearningTab.ALL || activeTab == LearningTab.NEURAL) {
                    item {
                        UnifiedMetricsCard(
                            snapshot = snapshot,
                            lessonCount = lessons.size,
                            onConsolidateTraining = onConsolidateTraining,
                        )
                    }

                    if (snapshot.topInsights.isNotEmpty()) {
                        item {
                            NeonSectionHeader(
                                title = "Neural Advisories",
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
                                        if (index > 0) NeonGlassDivider()
                                        UnifiedMasteryRow(mastery = mastery)
                                    }
                                }
                            }
                        }
                    }
                }

                if (activeTab == LearningTab.ALL || activeTab == LearningTab.RULES) {
                    item {
                        NeonSectionHeader(
                            title = "Saved Advisory Rules (${lessons.size})",
                            accent = SignalEmerald,
                        )
                    }
                    if (lessons.isNotEmpty()) {
                        item {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = { Text("Filter saved rules by app or rule…") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = neonTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("learning_rules_search_input"),
                            )
                        }
                    }

                    if (filteredLessons.isEmpty()) {
                        item {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = HorizonCyan,
                                glowEnabled = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("learning_rules_empty_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lightbulb,
                                        contentDescription = null,
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = if (query.isBlank()) {
                                            stringResource(R.string.lessons_empty)
                                        } else {
                                            "No rules matched \"$query\"."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredLessons, key = { "lesson_${it.id}" }) { lesson ->
                            val dismissState = rememberSwipeToDismissBoxState()
                            LaunchedEffect(dismissState.currentValue) {
                                if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                    onDeleteLesson(lesson.id)
                                }
                            }
                            SwipeToDismissBox(
                                state = dismissState,
                                enableDismissFromStartToEnd = false,
                                backgroundContent = {
                                    Box(
                                        contentAlignment = Alignment.CenterEnd,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(Color.Transparent, SignalCrimson.copy(alpha = 0.35f)),
                                                ),
                                            )
                                            .border(1.dp, SignalCrimson.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                                            .padding(horizontal = 24.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete rule",
                                            tint = SignalCrimson,
                                        )
                                    }
                                },
                            ) {
                                UnifiedLessonCard(
                                    lesson = lesson,
                                    onDelete = { onDeleteLesson(lesson.id) },
                                )
                            }
                        }
                    }
                }

                if (activeTab == LearningTab.ALL || activeTab == LearningTab.NEURAL) {
                    if (snapshot.recentEvents.isEmpty()) {
                        item {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = AuroraIndigo,
                                glowEnabled = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("learning_neural_empty_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Psychology,
                                        contentDescription = null,
                                        tint = AuroraIndigo,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = "No neural training steps recorded yet. Run commands and Stardive trains automatically after every tap, scroll, type, or navigation.",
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
                        items(snapshot.recentEvents, key = { "step_${it.id}" }) { event ->
                            UnifiedStepEventCard(event = event)
                        }
                    }
                }

                if (activeTab == LearningTab.ALL || activeTab == LearningTab.MEMORY) {
                    item(key = "merged_personalization_card") {
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = if (personalConfig.enabled) SignalEmerald else HorizonCyan,
                            highlighted = personalConfig.enabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("learning_merged_personalization_card"),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Personalization & Memory",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = StarlightWhite,
                                        )
                                        Text(
                                            text = if (personalConfig.enabled) {
                                                "${personalConfig.items.size} profile detail(s) · Always asks before using"
                                            } else {
                                                "Profile sharing off · ${personalConfig.items.size} saved detail(s)"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StarlightMuted,
                                        )
                                    }
                                    com.example.ui.components.StardiveSliderSwitch(
                                        checked = personalConfig.enabled,
                                        onCheckedChange = { enabled ->
                                            com.example.core.personalization.PersonalizationStore.setEnabled(context, enabled)
                                        },
                                        checkedAccent = SignalEmerald,
                                        modifier = Modifier.testTag("merged_personalization_switch"),
                                    )
                                }
                                if (personalConfig.items.isNotEmpty()) {
                                    NeonGlassDivider()
                                    personalConfig.items.take(6).forEach { item ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = item.label,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = HorizonCyan,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.widthIn(min = 84.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = item.value,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StarlightWhite,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            IconButton(
                                                onClick = {
                                                    com.example.core.personalization.PersonalizationStore.deleteItem(context, item.id)
                                                },
                                                modifier = Modifier.testTag("delete_merged_personal_${item.id}"),
                                            ) {
                                                Icon(
                                                    imageVector = androidx.compose.material.icons.Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete ${item.label}",
                                                    tint = StarlightMuted,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                                TextButton(
                                    onClick = onOpenPersonalization,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .align(Alignment.End)
                                        .testTag("learning_manage_personalization_button"),
                                ) {
                                    Text(
                                        text = "Manage Profile Details",
                                        color = HorizonCyan,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            NeonSectionHeader(
                                title = "Long-Term Memory (${memoryFacts.size})",
                                accent = NeonBlue,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = { showAddMemoryDialog = true },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("learning_add_memory_button"),
                                ) {
                                    Icon(androidx.compose.material.icons.Icons.Rounded.Add, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_add_memory), color = HorizonCyan, fontWeight = FontWeight.SemiBold)
                                }
                                if (memoryFacts.isNotEmpty()) {
                                    TextButton(
                                        onClick = { com.example.core.memory.LongTermMemoryStore.clearFacts(context) },
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("learning_clear_memory_button"),
                                    ) {
                                        Text("Clear", color = SignalCrimson)
                                    }
                                }
                            }
                        }
                    }

                    if (memoryFacts.isEmpty()) {
                        item {
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = NeonBlue,
                                glowEnabled = false,
                                modifier = Modifier.fillMaxWidth().testTag("learning_memory_empty_card"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Icon(androidx.compose.material.icons.Icons.Rounded.Memory, contentDescription = null, tint = NeonBlue, modifier = Modifier.size(20.dp))
                                    Text(
                                        text = "No saved long-term facts yet. Ask Stardive to remember preferences, or save one manually.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                    )
                                }
                            }
                        }
                    } else {
                        items(memoryFacts, key = { "mem_${it.id}" }) { fact ->
                            NeonGlassCard(
                                cornerRadius = 16.dp,
                                accent = NeonBlue,
                                glowEnabled = false,
                                modifier = Modifier.fillMaxWidth().testTag("memory_fact_${fact.id}"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(fact.key, style = MaterialTheme.typography.titleSmall, color = HorizonCyan, fontWeight = FontWeight.SemiBold)
                                        Text(fact.value, style = MaterialTheme.typography.bodySmall, color = StarlightWhite)
                                    }
                                    IconButton(
                                        onClick = { com.example.core.memory.LongTermMemoryStore.deleteFact(context, fact.id) },
                                        modifier = Modifier.testTag("delete_memory_${fact.id}"),
                                    ) {
                                        Icon(androidx.compose.material.icons.Icons.Rounded.DeleteOutline, contentDescription = "Delete memory", tint = StarlightMuted, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }

                    if (usageInsights.isNotEmpty()) {
                        item {
                            NeonSectionHeader(
                                title = "Adaptive Usage Patterns (${usageInsights.size})",
                                accent = AuroraIndigo,
                            )
                            Spacer(Modifier.height(6.dp))
                            NeonGlassCard(
                                cornerRadius = 18.dp,
                                accent = AuroraIndigo,
                                glowEnabled = false,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
                                    usageInsights.take(10).forEachIndexed { idx, insight ->
                                        if (idx > 0) NeonGlassDivider()
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                            Text(insight.label, style = MaterialTheme.typography.bodySmall, color = StarlightWhite, modifier = Modifier.weight(1f))
                                            NeonGlowBadge(text = "${insight.timeBucket} · ${insight.count}×", accent = AuroraIndigo)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            NeonSectionHeader(
                                title = "Recent Action Journal (${journalEntries.size})",
                                accent = HorizonCyan,
                            )
                            if (journalEntries.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        com.example.core.memory.AssistantContextJournal.clear(context)
                                        journalRefreshTick++
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("learning_clear_journal_button"),
                                ) {
                                    Text("Clear", color = SignalCrimson)
                                }
                            }
                        }
                    }

                    if (journalEntries.isEmpty()) {
                        item {
                            NeonGlassCard(
                                cornerRadius = 16.dp,
                                accent = HorizonCyan,
                                glowEnabled = false,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Icon(androidx.compose.material.icons.Icons.Rounded.History, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(18.dp))
                                    Text("No recent commands or actions logged yet.", style = MaterialTheme.typography.bodySmall, color = StarlightMuted)
                                }
                            }
                        }
                    } else {
                        items(journalEntries.size, key = { "journal_$it" }) { idx ->
                            val item = journalEntries[idx]
                            val timeStr = remember(item.timestampMs) {
                                SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(item.timestampMs))
                            }
                            NeonGlassCard(
                                cornerRadius = 14.dp,
                                accent = HorizonCyan,
                                glowEnabled = false,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        NeonGlowBadge(text = item.kind.uppercase(), accent = if (item.kind == "tool") SignalEmerald else HorizonCyan)
                                        Spacer(Modifier.weight(1f))
                                        Text(timeStr, style = MaterialTheme.typography.labelSmall, color = StarlightMuted)
                                    }
                                    Text(
                                        text = "${item.label}: ${item.detail}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightWhite,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(10.dp)) }
            }
        }
    }

    if (showAddMemoryDialog) {
        AlertDialog(
            onDismissRequest = { showAddMemoryDialog = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.action_add_memory), color = StarlightWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newMemoryKey,
                        onValueChange = { newMemoryKey = it },
                        label = { Text("Label (e.g. Favorite Browser)") },
                        singleLine = true,
                        colors = neonTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("memory_key_input"),
                    )
                    OutlinedTextField(
                        value = newMemoryValue,
                        onValueChange = { newMemoryValue = it },
                        label = { Text("Fact or preference") },
                        minLines = 2,
                        colors = neonTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("memory_value_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newMemoryKey.isNotBlank() && newMemoryValue.isNotBlank()) {
                            com.example.core.memory.LongTermMemoryStore.saveFact(context, newMemoryKey.trim(), newMemoryValue.trim())
                            newMemoryKey = ""
                            newMemoryValue = ""
                            showAddMemoryDialog = false
                        }
                    },
                    modifier = Modifier.testTag("memory_save_button"),
                ) {
                    Text("Save", color = HorizonCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddMemoryDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = StarlightWhite)
                }
            },
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Reset Learning & Memory?", color = StarlightWhite) },
            text = {
                Text(
                    "Choose whether to reset neural network weights, clear saved rules, or clear both.",
                    color = StarlightMuted,
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (snapshot.stepsTrained > 0) {
                        TextButton(
                            onClick = {
                                showResetDialog = false
                                onResetNeuralWeights()
                            },
                            modifier = Modifier.testTag("learning_reset_neural_button"),
                        ) {
                            Text("Neural Only", color = SignalAmber, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (lessons.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                showResetDialog = false
                                onClearAllLessons()
                            },
                            modifier = Modifier.testTag("learning_clear_rules_button"),
                        ) {
                            Text("Rules Only", color = SignalAmber, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    TextButton(
                        onClick = {
                            showResetDialog = false
                            if (snapshot.stepsTrained > 0) onResetNeuralWeights()
                            if (lessons.isNotEmpty()) onClearAllLessons()
                        },
                        modifier = Modifier.testTag("learning_reset_all_button"),
                    ) {
                        Text("Reset Both", color = SignalCrimson, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = StarlightWhite)
                }
            },
        )
    }
}

@Composable
private fun UnifiedMetricsCard(
    snapshot: NeuralLearningSnapshot,
    lessonCount: Int,
    onConsolidateTraining: () -> Unit,
) {
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = AuroraIndigo,
        secondaryAccent = HorizonCyan,
        glowEnabled = false,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("learning_metrics_card"),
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
                    text = "Unified Learning Hub",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StarlightWhite,
                    modifier = Modifier.weight(1f),
                )
                NeonGlowBadge(
                    text = "28→32→16→4 MLP · v2",
                    accent = AuroraIndigo,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                UnifiedMetricTile(
                    label = "Accuracy",
                    value = if (snapshot.stepsTrained > 0) "${(snapshot.accuracy * 100f).roundToInt()}%" else "—",
                    accent = SignalEmerald,
                    modifier = Modifier.weight(1f),
                )
                UnifiedMetricTile(
                    label = "Avg Loss",
                    value = if (snapshot.stepsTrained > 0) String.format(Locale.US, "%.3f", snapshot.avgLoss) else "—",
                    accent = HorizonCyan,
                    modifier = Modifier.weight(1f),
                )
                UnifiedMetricTile(
                    label = "Saved Rules",
                    value = lessonCount.toString(),
                    accent = AuroraIndigo,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                UnifiedMetricTile(
                    label = "Error Rate",
                    value = if (snapshot.stepsTrained > 0) "${(snapshot.errorRate * 100f).roundToInt()}%" else "—",
                    accent = if (snapshot.errorRate <= 0.25f) SignalEmerald else SignalAmber,
                    modifier = Modifier.weight(1f),
                )
                UnifiedMetricTile(
                    label = "Replay Mem",
                    value = "${snapshot.replayCount}/512",
                    accent = NeonBlue,
                    modifier = Modifier.weight(1f),
                )
                UnifiedMetricTile(
                    label = "Train Rounds",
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
                    text = "More training = less error. Auto-replays hardest failures across online, custom & offline modes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                    modifier = Modifier.weight(1f),
                )
                if (snapshot.replayCount > 0) {
                    TextButton(
                        onClick = onConsolidateTraining,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("learning_consolidate_button"),
                    ) {
                        Text(
                            text = "Train Deeper",
                            color = HorizonCyan,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnifiedMetricTile(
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
private fun UnifiedMasteryRow(mastery: ActionMastery) {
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
private fun UnifiedLessonCard(
    lesson: LessonEntity,
    onDelete: () -> Unit,
) {
    val dateLabel = remember(lesson.lastUsedAtMs) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(lesson.lastUsedAtMs))
    }
    val sourceAccent = if (lesson.source.equals("correction", ignoreCase = true)) HorizonCyan else SignalAmber
    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = sourceAccent,
        glowEnabled = false,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lesson_card_${lesson.id}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                NeonGlowBadge(text = lesson.scopeKey, accent = AuroraIndigo)
                NeonGlowBadge(text = lesson.source.replaceFirstChar { it.uppercase() }, accent = sourceAccent)
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_lesson_${lesson.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete rule",
                        tint = StarlightMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Text(
                text = lesson.lessonRule,
                style = MaterialTheme.typography.bodyLarge,
                color = StarlightWhite,
            )

            if (lesson.mistakeSummary.isNotBlank() && lesson.mistakeSummary != lesson.lessonRule) {
                Text(
                    text = "From: ${lesson.mistakeSummary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                )
            }

            Text(
                text = "$dateLabel · Seen ${lesson.hitCount}×",
                style = MaterialTheme.typography.labelSmall,
                color = StarlightMuted,
            )
        }
    }
}

@Composable
private fun UnifiedStepEventCard(event: LearnedStepEvent) {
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

            val predPct = (event.predictedSuccess * 100f).roundToInt()
            val outcomeMark = if (event.actualSucceeded) "Succeeded" else "Failed"
            Text(
                text = "Pred $predPct% → $outcomeMark · Loss ${String.format(Locale.US, "%.3f", event.loss)}",
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
            )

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
