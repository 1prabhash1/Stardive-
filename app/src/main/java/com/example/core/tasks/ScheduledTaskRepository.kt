package com.example.core.tasks

import android.content.Context
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class ScheduledTaskRepository(
    private val dao: ScheduledTaskDao,
    private val onScheduleChanged: () -> Unit = {},
) {
    val allTasks: Flow<List<ScheduledTaskEntity>> = dao.observeAllTasks()
    val recentLogs: Flow<List<TaskRunLogEntity>> = dao.observeRecentLogs()

    suspend fun createTask(
        summary: String,
        fullInstruction: String,
        trigger: TriggerNode,
        repeatMode: RepeatMode = RepeatMode.NONE,
        repeatIntervalMinutes: Long = 0L,
        actionSteps: List<SavedActionStep> = emptyList(),
        needsInternet: Boolean = true,
        isRetrySafe: Boolean = false,
        expiresAtMs: Long? = null,
        systemNextAlarmMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): ScheduledTaskEntity {
        val normalizedTrigger = if (trigger is TriggerNode.NextAlarm && trigger.capturedAlarmAtMs == null && systemNextAlarmMs != null) {
            trigger.copy(capturedAlarmAtMs = systemNextAlarmMs)
        } else {
            trigger
        }
        val nextAtMs = TriggerEvaluator.nextTimedTriggerMs(normalizedTrigger, systemNextAlarmMs)
        val task = ScheduledTaskEntity(
            id = UUID.randomUUID().toString(),
            summary = summary.trim().take(120),
            fullInstruction = fullInstruction.trim(),
            triggerJson = TriggerCodec.toJson(normalizedTrigger).toString(),
            repeatMode = repeatMode.wire,
            repeatIntervalMinutes = repeatIntervalMinutes.coerceAtLeast(0L),
            actionStepsJson = TriggerCodec.stepsToJson(actionSteps),
            needsInternet = needsInternet,
            isRetrySafe = isRetrySafe,
            retryCount = 0,
            status = TaskStatus.ARMED.name,
            createdAtMs = nowMs,
            nextTriggerAtMs = nextAtMs,
            expiresAtMs = expiresAtMs,
            lastOutcome = "Armed (${TriggerEvaluator.formatSummary(normalizedTrigger)})",
        )
        dao.upsertTask(task)
        onScheduleChanged()
        return task
    }

    suspend fun getAllTasks(): List<ScheduledTaskEntity> = dao.getAllTasks()

    suspend fun getTaskById(id: String): ScheduledTaskEntity? = dao.getTaskById(id)

    suspend fun getActiveWatcherTasks(): List<ScheduledTaskEntity> = dao.getTasksByStatuses(
        listOf(
            TaskStatus.ARMED.name,
            TaskStatus.WAITING_ONLINE.name,
            TaskStatus.WAITING_UNLOCK.name,
            TaskStatus.WAITING_CALL.name,
        )
    )

    suspend fun recoverInterruptedRuns() {
        dao.recoverInterruptedRunningTasks()
    }

    suspend fun tryClaim(taskId: String, allowLateApproval: Boolean = false): String? {
        val allowed = buildList {
            add(TaskStatus.ARMED.name)
            add(TaskStatus.WAITING_ONLINE.name)
            add(TaskStatus.WAITING_UNLOCK.name)
            add(TaskStatus.WAITING_CALL.name)
            if (allowLateApproval) add(TaskStatus.WAITING_LATE_APPROVAL.name)
        }
        val token = UUID.randomUUID().toString()
        val updated = dao.tryClaimTask(taskId, token, allowed)
        return if (updated == 1) token else null
    }

    suspend fun finishClaim(
        taskId: String,
        claimToken: String,
        newStatus: TaskStatus,
        retryCount: Int,
        nextTriggerAtMs: Long?,
        lastTriggeredAtMs: Long?,
        lastOutcome: String,
    ) {
        dao.finishClaim(
            id = taskId,
            claimToken = claimToken,
            newStatus = newStatus.name,
            retryCount = retryCount,
            nextTriggerAtMs = nextTriggerAtMs,
            lastTriggeredAtMs = lastTriggeredAtMs,
            lastOutcome = lastOutcome.take(300),
        )
        onScheduleChanged()
    }

    suspend fun setPaused(taskId: String, paused: Boolean) {
        val existing = dao.getTaskById(taskId) ?: return
        val newStatus = if (paused) TaskStatus.PAUSED else TaskStatus.ARMED
        dao.updateStatusAndNextTrigger(taskId, newStatus.name, existing.nextTriggerAtMs)
        onScheduleChanged()
    }

    suspend fun setAllowGroupsForNotificationTask(taskId: String, allowGroups: Boolean) {
        val existing = dao.getTaskById(taskId) ?: return
        val trigger = TriggerCodec.decodeJsonString(existing.triggerJson, existing.createdAtMs) ?: return
        val updated = updateAllowGroups(trigger, allowGroups)
        dao.updateTriggerJson(taskId, TriggerCodec.toJson(updated).toString())
        onScheduleChanged()
    }

    private fun updateAllowGroups(node: TriggerNode, allowGroups: Boolean): TriggerNode = when (node) {
        is TriggerNode.NotificationMessage -> node.copy(allowGroups = allowGroups)
        is TriggerNode.AllOf -> node.copy(conditions = node.conditions.map { updateAllowGroups(it, allowGroups) })
        else -> node
    }

    suspend fun updateNextTrigger(taskId: String, status: TaskStatus, nextTriggerAtMs: Long?) {
        dao.updateStatusAndNextTrigger(taskId, status.name, nextTriggerAtMs)
        onScheduleChanged()
    }

    suspend fun deleteTask(taskId: String) {
        dao.deleteDraftsByTaskId(taskId)
        dao.deleteTaskById(taskId)
        onScheduleChanged()
    }

    suspend fun recordLog(
        task: ScheduledTaskEntity,
        outcomeStatus: TaskStatus,
        message: String,
        snapshotSummary: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        dao.insertLog(
            TaskRunLogEntity(
                taskId = task.id,
                taskSummary = task.summary,
                timestampMs = nowMs,
                outcomeStatus = outcomeStatus.name,
                message = message.take(300),
                snapshotSummary = snapshotSummary.take(240),
            )
        )
        dao.trimOldLogs()
    }

    companion object {
        fun forContext(context: Context, onScheduleChanged: () -> Unit = {}): ScheduledTaskRepository =
            ScheduledTaskRepository(
                dao = StardiveDatabase.getInstance(context).scheduledTaskDao(),
                onScheduleChanged = onScheduleChanged,
            )
    }
}
