package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.example.core.tasks.MessageDraftEntity
import com.example.core.tasks.RepeatMode
import com.example.core.tasks.SavedActionStep
import com.example.core.tasks.ScheduledTaskEntity
import com.example.core.tasks.TaskRunLogEntity
import com.example.core.tasks.TaskStatus
import com.example.core.tasks.TriggerCodec
import com.example.core.tasks.TriggerEvaluator
import com.example.ui.SessionUiState
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSegmentedToggle
import com.example.ui.components.neonGlassSurface
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.Obsidian
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalCrimsonContainer
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TaskFilter(val label: String) {
    ALL("All"),
    ARMED("Armed"),
    WAITING("Waiting"),
    HISTORY("History"),
}

@Composable
fun TasksScreen(
    state: SessionUiState,
    tasks: List<ScheduledTaskEntity>,
    logs: List<TaskRunLogEntity>,
    drafts: List<MessageDraftEntity> = emptyList(),
    onBack: () -> Unit,
    onPauseResume: (taskId: String, pause: Boolean) -> Unit,
    onDeleteTask: (taskId: String) -> Unit,
    onApproveLateRun: (taskId: String) -> Unit,
    onTestFireNow: (taskId: String) -> Unit,
    onSetAllowGroups: (taskId: String, allowGroups: Boolean) -> Unit = { _, _ -> },
    onOpenSmsDraft: (phoneNumber: String, messageBody: String) -> Unit = { _, _ -> },
    onRequestExactAlarm: () -> Unit,
    onRequestPhonePermission: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationAccess: () -> Unit = {},
) {
    var filter by remember { mutableStateOf(TaskFilter.ALL) }
    var showLogs by remember { mutableStateOf(false) }

    val filtered = remember(tasks, filter) {
        when (filter) {
            TaskFilter.ALL -> tasks
            TaskFilter.ARMED -> tasks.filter { TaskStatus.fromWire(it.status).keepsArmed }
            TaskFilter.WAITING -> tasks.filter { TaskStatus.fromWire(it.status).isWaiting }
            TaskFilter.HISTORY -> tasks.filter {
                val s = TaskStatus.fromWire(it.status)
                s == TaskStatus.COMPLETED || s == TaskStatus.FAILED || s == TaskStatus.EXPIRED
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
                title = stringResource(R.string.tasks_screen_title),
                subtitle = if (state.watcherServiceRunning) {
                    "Watcher active · ${state.armedTaskCount} armed"
                } else if (state.armedTaskCount > 0) {
                    "Alarms armed · ${state.armedTaskCount} task(s)"
                } else {
                    "Resting · Zero background watchers"
                },
                subtitleColor = if (state.watcherServiceRunning) HorizonCyan else StarlightMuted,
                onBack = onBack,
                backTestTag = "tasks_back_button",
                actions = {
                    TextButton(
                        onClick = { showLogs = !showLogs },
                        modifier = Modifier.testTag("tasks_toggle_logs_button"),
                    ) {
                        Text(
                            text = if (showLogs) "Tasks" else "Logs (${logs.size})",
                            color = HorizonCyan,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                NeonSegmentedToggle(
                    selectedIndex = if (showLogs) 1 else 0,
                    firstLabel = "Tasks (${tasks.size})",
                    secondLabel = "Logs (${logs.size})",
                    firstAccent = HorizonCyan,
                    secondAccent = AuroraIndigo,
                    swipeEnabled = false,
                    onSelect = { idx -> showLogs = idx == 1 },
                    firstIcon = { color ->
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = color, modifier = Modifier.size(17.dp))
                    },
                    secondIcon = { color ->
                        Icon(Icons.Rounded.History, contentDescription = null, tint = color, modifier = Modifier.size(17.dp))
                    },
                )
            }

            AnimatedContent(
                targetState = showLogs,
                transitionSpec = {
                    fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(150))
                },
                label = "tasks_logs_content",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
            ) { viewingLogs ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        MonitorScopeBanner(
                            monitoredAppNames = state.monitoredAppNames,
                            notificationAccessEnabled = state.notificationAccessEnabled,
                            onOpenNotificationAccess = onOpenNotificationAccess,
                        )
                    }

                    if (!state.exactAlarmPermitted || !state.phonePermissionGranted || !state.notificationsGranted) {
                        item {
                            PermissionReadinessCard(
                                exactAlarmPermitted = state.exactAlarmPermitted,
                                phonePermissionGranted = state.phonePermissionGranted,
                                notificationsGranted = state.notificationsGranted,
                                onRequestExactAlarm = onRequestExactAlarm,
                                onRequestPhonePermission = onRequestPhonePermission,
                                onRequestNotifications = onRequestNotifications,
                            )
                        }
                    }

                    if (!viewingLogs) {
                        item {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                items(TaskFilter.entries) { entry ->
                                    NeonFilterChip(
                                        label = entry.label,
                                        selected = filter == entry,
                                        onClick = { filter = entry },
                                        modifier = Modifier.testTag("tasks_filter_${entry.name.lowercase()}"),
                                    )
                                }
                            }
                        }

                        if (filtered.isEmpty()) {
                            item { EmptyTasksCard() }
                        } else {
                            items(filtered, key = { it.id }) { task ->
                                val dismissState = rememberSwipeToDismissBoxState()
                                LaunchedEffect(dismissState.currentValue) {
                                    if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                        onDeleteTask(task.id)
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
                                                .clip(RoundedCornerShape(20.dp))
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(Color.Transparent, SignalCrimson.copy(alpha = 0.35f)),
                                                    ),
                                                )
                                                .border(1.dp, SignalCrimson.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                                                .padding(horizontal = 24.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.action_delete_task),
                                                tint = SignalCrimson,
                                            )
                                        }
                                    },
                                ) {
                                    TaskItemCard(
                                        task = task,
                                        linkedDraft = drafts.firstOrNull { it.taskId == task.id },
                                        onPauseResume = onPauseResume,
                                        onDeleteTask = onDeleteTask,
                                        onApproveLateRun = onApproveLateRun,
                                        onTestFireNow = onTestFireNow,
                                        onSetAllowGroups = onSetAllowGroups,
                                        onOpenSmsDraft = onOpenSmsDraft,
                                    )
                                }
                            }
                        }
                    } else {
                        if (logs.isEmpty()) {
                            item {
                                NeonGlassCard(
                                    cornerRadius = 18.dp,
                                    accent = NeonBlue,
                                    glowEnabled = false,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "No scheduled task runs recorded yet.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = StarlightMuted,
                                        modifier = Modifier.padding(18.dp),
                                    )
                                }
                            }
                        } else {
                            items(logs, key = { it.id }) { log ->
                                RunLogCard(log)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(10.dp)) }
                }
            }
        }
    }
}

@Composable
private fun NeonFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent by animateColorAsState(
        targetValue = if (selected) HorizonCyan else StarlightMuted,
        animationSpec = tween(200),
        label = "filter_chip_accent",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(HorizonCyan.copy(alpha = 0.28f), NeonBlue.copy(alpha = 0.18f)))
                } else {
                    Brush.horizontalGradient(listOf(DeepSpace.copy(alpha = 0.7f), DeepSpace.copy(alpha = 0.55f)))
                },
            )
            .border(
                width = if (selected) 1.3.dp else 1.dp,
                color = if (selected) HorizonCyan.copy(alpha = 0.85f) else HorizonCyan.copy(alpha = 0.26f),
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) StarlightWhite else accent,
        )
    }
}

@Composable
private fun PermissionReadinessCard(
    exactAlarmPermitted: Boolean,
    phonePermissionGranted: Boolean,
    notificationsGranted: Boolean,
    onRequestExactAlarm: () -> Unit,
    onRequestPhonePermission: () -> Unit,
    onRequestNotifications: () -> Unit,
) {
    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = SignalAmber,
        highlighted = true,
        fillTop = SignalAmberContainer,
        fillBottom = DeepSpace.copy(alpha = 0.84f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tasks_permissions_banner"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(20.dp))
                Text(
                    text = "Trigger Permissions",
                    style = MaterialTheme.typography.titleSmall,
                    color = StarlightWhite,
                )
            }
            if (!notificationsGranted) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Allow Notifications for reminders & late-run prompts",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRequestNotifications, modifier = Modifier.testTag("grant_notifications_button")) {
                        Text("Allow", color = SignalAmber, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (!exactAlarmPermitted) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Enable Exact Alarms for precise time & delay tasks",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRequestExactAlarm, modifier = Modifier.testTag("grant_exact_alarm_button")) {
                        Text("Enable", color = SignalAmber, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (!phonePermissionGranted) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Allow Phone State to detect incoming & ended calls",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRequestPhonePermission, modifier = Modifier.testTag("grant_phone_state_button")) {
                        Text("Allow", color = SignalAmber, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyTasksCard() {
    NeonGlassCard(
        cornerRadius = 22.dp,
        accent = HorizonCyan,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tasks_empty_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(24.dp))
                Text(
                    text = "No scheduled tasks yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = StarlightWhite,
                )
            }
            Text(
                text = "Tap Talk and ask Stardive to run an action later or on a trigger:",
                style = MaterialTheme.typography.bodyMedium,
                color = StarlightMuted,
            )
            Text(
                text = "• \"After 10 minutes, open my notes app.\"\n• \"When battery reaches 20%, remind me to charge.\"\n• \"At 9 PM, message Ravi that I'm home.\"",
                style = MaterialTheme.typography.bodySmall,
                color = HorizonCyan,
            )
        }
    }
}

@Composable
private fun MonitorScopeBanner(
    monitoredAppNames: List<String>,
    notificationAccessEnabled: Boolean,
    onOpenNotificationAccess: () -> Unit,
) {
    val active = monitoredAppNames.isNotEmpty()
    val accent = when {
        active && !notificationAccessEnabled -> SignalAmber
        active -> HorizonCyan
        else -> SignalEmerald
    }
    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = accent,
        highlighted = active,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tasks_monitor_scope_banner"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (active) {
                        "Monitoring: ${monitoredAppNames.joinToString(", ")}"
                    } else {
                        "Monitoring Off — no armed notification tasks"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = StarlightWhite,
                )
                Text(
                    text = if (active && !notificationAccessEnabled) {
                        "Turn on Notification Access so Stardive can detect messages for these tasks."
                    } else if (active) {
                        "Only the app(s) listed above are watched. All other apps are ignored."
                    } else {
                        "Zero background notification monitoring until you arm a notification task."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = StarlightMuted,
                )
            }
            if (active && !notificationAccessEnabled) {
                TextButton(
                    onClick = onOpenNotificationAccess,
                    modifier = Modifier.testTag("tasks_enable_notification_access_button"),
                ) {
                    Text("Enable", color = SignalAmber, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun TaskItemCard(
    task: ScheduledTaskEntity,
    linkedDraft: MessageDraftEntity?,
    onPauseResume: (String, Boolean) -> Unit,
    onDeleteTask: (String) -> Unit,
    onApproveLateRun: (String) -> Unit,
    onTestFireNow: (String) -> Unit,
    onSetAllowGroups: (String, Boolean) -> Unit,
    onOpenSmsDraft: (String, String) -> Unit,
) {
    val status = TaskStatus.fromWire(task.status)
    val trigger = remember(task.triggerJson, task.createdAtMs) {
        TriggerCodec.decodeJsonString(task.triggerJson, task.createdAtMs)
    }
    val steps = remember(task.actionStepsJson) {
        TriggerCodec.stepsFromJson(task.actionStepsJson)
    }
    val notifNodes = remember(trigger) {
        trigger?.let { TriggerEvaluator.extractNotificationNodes(it) }.orEmpty()
    }
    val smsStep = remember(steps) {
        steps.filterIsInstance<SavedActionStep.SmsDraftStep>().firstOrNull()
    }
    val triggerSummary = trigger?.let { TriggerEvaluator.formatSummary(it) } ?: "Custom trigger"
    val repeat = RepeatMode.fromWire(task.repeatMode)
    var expanded by remember { mutableStateOf(false) }

    val badgeColor = when (status) {
        TaskStatus.ARMED, TaskStatus.RUNNING -> HorizonCyan
        TaskStatus.COMPLETED -> SignalEmerald
        TaskStatus.WAITING_LATE_APPROVAL, TaskStatus.WAITING_UNLOCK, TaskStatus.WAITING_CALL, TaskStatus.WAITING_ONLINE -> SignalAmber
        TaskStatus.FAILED, TaskStatus.EXPIRED -> SignalCrimson
        TaskStatus.PAUSED -> StarlightMuted
    }

    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = badgeColor,
        highlighted = status == TaskStatus.RUNNING || status.isWaiting,
        onClick = { expanded = !expanded },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("task_card_${task.id}"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonGlowBadge(text = status.label, accent = badgeColor)
                Text(
                    text = triggerSummary,
                    style = MaterialTheme.typography.labelMedium,
                    color = StarlightMuted,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onDeleteTask(task.id) },
                    modifier = Modifier.testTag("delete_task_${task.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete_task),
                        tint = StarlightMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Text(
                text = task.summary,
                style = MaterialTheme.typography.titleMedium,
                color = StarlightWhite,
            )

            Text(
                text = task.fullInstruction,
                style = MaterialTheme.typography.bodySmall,
                color = StarlightMuted,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NeonGlowBadge(text = repeat.label, accent = AuroraIndigo)
                NeonGlowBadge(
                    text = if (task.needsInternet) "Needs Internet" else "Offline Ready",
                    accent = if (task.needsInternet) HorizonCyan else SignalEmerald,
                )
                if (task.retryCount > 0) {
                    NeonGlowBadge(text = "Retry ${task.retryCount}/2", accent = SignalAmber)
                }
            }

            if (notifNodes.isNotEmpty()) {
                val groupsAllowed = notifNodes.any { it.allowGroups }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Allow group chats",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = groupsAllowed,
                        onCheckedChange = { checked -> onSetAllowGroups(task.id, checked) },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = HorizonCyan,
                            checkedThumbColor = Obsidian,
                        ),
                        modifier = Modifier.testTag("allow_groups_switch_${task.id}"),
                    )
                }
            }

            if (smsStep != null || (linkedDraft != null && linkedDraft.channel == MessageDraftEntity.CHANNEL_SMS)) {
                val phoneNum = smsStep?.phoneNumber ?: linkedDraft?.recipient.orEmpty()
                val msgBody = smsStep?.messageBody ?: linkedDraft?.draftText.orEmpty()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .neonGlassSurface(
                            cornerRadius = 14.dp,
                            accent = SignalEmerald,
                            glowEnabled = false,
                        )
                        .padding(12.dp)
                        .testTag("sms_draft_preview_${task.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sms,
                        contentDescription = null,
                        tint = SignalEmerald,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SMS to $phoneNum",
                            style = MaterialTheme.typography.labelMedium,
                            color = StarlightWhite,
                        )
                        Text(
                            text = msgBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                    }
                    TextButton(
                        onClick = { onOpenSmsDraft(phoneNum, msgBody) },
                        modifier = Modifier.testTag("open_sms_task_${task.id}"),
                    ) {
                        Text(stringResource(R.string.action_open_sms), color = SignalEmerald, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded || task.lastOutcome.isNotBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                if (task.lastOutcome.isNotBlank()) {
                    Text(
                        text = "Last check: ${task.lastOutcome}",
                        style = MaterialTheme.typography.bodySmall,
                        color = badgeColor,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (status == TaskStatus.WAITING_LATE_APPROVAL || status == TaskStatus.WAITING_UNLOCK) {
                    Button(
                        onClick = { onApproveLateRun(task.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = SignalAmber, contentColor = Obsidian),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("approve_late_${task.id}"),
                    ) {
                        Text("Run Now", fontWeight = FontWeight.Bold)
                    }
                }
                if (status == TaskStatus.ARMED || status == TaskStatus.PAUSED || status.isWaiting) {
                    val isPaused = status == TaskStatus.PAUSED
                    NeonGlassOutlinedButton(
                        onClick = { onPauseResume(task.id, !isPaused) },
                        accent = if (isPaused) SignalEmerald else HorizonCyan,
                        modifier = Modifier.testTag("pause_resume_${task.id}"),
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isPaused) "Resume" else "Pause")
                    }
                }
                if (status == TaskStatus.ARMED || status == TaskStatus.PAUSED) {
                    TextButton(
                        onClick = { onTestFireNow(task.id) },
                        modifier = Modifier.testTag("test_fire_${task.id}"),
                    ) {
                        Text("Test Fire", color = HorizonCyan, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun RunLogCard(log: TaskRunLogEntity) {
    val timeText = remember(log.timestampMs) {
        SimpleDateFormat("MMM d, h:mm:ss a", Locale.getDefault()).format(Date(log.timestampMs))
    }
    val status = TaskStatus.fromWire(log.outcomeStatus)
    val accent = when (status) {
        TaskStatus.COMPLETED -> SignalEmerald
        TaskStatus.FAILED, TaskStatus.EXPIRED -> SignalCrimson
        TaskStatus.WAITING_LATE_APPROVAL, TaskStatus.WAITING_UNLOCK, TaskStatus.WAITING_CALL -> SignalAmber
        else -> HorizonCyan
    }
    NeonGlassCard(
        cornerRadius = 16.dp,
        accent = accent,
        glowEnabled = false,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(log.taskSummary, style = MaterialTheme.typography.titleSmall, color = StarlightWhite)
                NeonGlowBadge(text = status.label, accent = accent)
            }
            Text(log.message, style = MaterialTheme.typography.bodySmall, color = StarlightMuted)
            Text("$timeText · ${log.snapshotSummary}", style = MaterialTheme.typography.labelSmall, color = StarlightMuted)
        }
    }
}
