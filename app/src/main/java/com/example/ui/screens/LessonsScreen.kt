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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lightbulb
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.tasks.LessonEntity
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LessonsScreen(
    lessons: List<LessonEntity>,
    onDeleteLesson: (String) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    val filtered = remember(lessons, query) {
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

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.lessons_screen_title),
                subtitle = "${lessons.size} saved advisory hint(s)",
                onBack = onBack,
                backTestTag = "lessons_back_button",
                actions = {
                    if (lessons.isNotEmpty()) {
                        TextButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.testTag("lessons_clear_all_button"),
                        ) {
                            Text("Clear All", color = SignalCrimson, fontWeight = FontWeight.SemiBold)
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = SignalEmerald,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(16.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = SignalEmerald,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = "Lessons load before similar scheduled tasks as read-only tips. They can never override safety checks, privacy guards, OTP/money blocks, or confirmations.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                            )
                        }
                    }
                }

                if (lessons.isNotEmpty()) {
                    item {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Filter by app or rule…") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = neonTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lessons_search_input"),
                        )
                    }
                }

                if (filtered.isEmpty()) {
                    item {
                        NeonGlassCard(
                            cornerRadius = 20.dp,
                            accent = HorizonCyan,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lessons_empty_card"),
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
                                        imageVector = Icons.Rounded.Lightbulb,
                                        contentDescription = null,
                                        tint = HorizonCyan,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Text(
                                        text = if (query.isBlank()) "No lessons yet" else "No matching lessons",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = StarlightWhite,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.lessons_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                            }
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { lesson ->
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
                                        contentDescription = "Delete lesson",
                                        tint = SignalCrimson,
                                    )
                                }
                            },
                        ) {
                            LessonItemCard(
                                lesson = lesson,
                                onDelete = { onDeleteLesson(lesson.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.lessons_clear), color = StarlightWhite) },
            text = { Text("Remove all saved lessons? Future scheduled tasks will start fresh.", color = StarlightMuted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        onClearAll()
                    },
                    modifier = Modifier.testTag("lessons_confirm_clear_button"),
                ) {
                    Text("Clear All", color = SignalCrimson, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.action_cancel), color = StarlightWhite)
                }
            },
        )
    }
}

@Composable
private fun LessonItemCard(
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
                        contentDescription = "Delete lesson",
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

            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$dateLabel · Seen ${lesson.hitCount}×",
                    style = MaterialTheme.typography.labelSmall,
                    color = StarlightMuted,
                )
                Spacer(Modifier.width(4.dp))
            }
        }
    }
}
