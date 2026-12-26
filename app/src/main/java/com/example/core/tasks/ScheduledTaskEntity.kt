package com.example.core.tasks

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey val id: String,
    val summary: String,
    val fullInstruction: String,
    val triggerJson: String,
    val repeatMode: String = RepeatMode.NONE.wire,
    val repeatIntervalMinutes: Long = 0L,
    val actionStepsJson: String = "[]",
    val needsInternet: Boolean = true,
    val isRetrySafe: Boolean = false,
    val retryCount: Int = 0,
    val status: String = TaskStatus.ARMED.name,
    val createdAtMs: Long,
    val nextTriggerAtMs: Long? = null,
    val expiresAtMs: Long? = null,
    val lastTriggeredAtMs: Long? = null,
    val lastOutcome: String = "",
    val activeClaimToken: String? = null,
)

@Entity(tableName = "task_run_logs")
data class TaskRunLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: String,
    val taskSummary: String,
    val timestampMs: Long,
    val outcomeStatus: String,
    val message: String,
    val snapshotSummary: String,
)

@Entity(tableName = "learned_lessons")
data class LessonEntity(
    @PrimaryKey val id: String,
    val scopeKey: String,
    val mistakeSummary: String,
    val lessonRule: String,
    val source: String = "failure", // "failure" | "correction" | "manual"
    val hitCount: Int = 1,
    val createdAtMs: Long,
    val lastUsedAtMs: Long = createdAtMs,
)

@Entity(tableName = "message_drafts")
data class MessageDraftEntity(
    @PrimaryKey val id: String,
    val channel: String, // "notification" | "sms"
    val appName: String = "",
    val recipient: String, // sender display name (notification) or phone number (SMS)
    val incomingSnippet: String = "",
    val draftText: String,
    val status: String = DRAFT_STATUS_PENDING, // PENDING | SENT | OPENED | DISCARDED | SCHEDULED
    val safetyBlockReason: String? = null,
    val notificationKey: String? = null,
    val dedupKey: String = "",
    val isGroupChat: Boolean = false,
    val taskId: String? = null,
    val createdAtMs: Long,
) {
    companion object {
        const val CHANNEL_NOTIFICATION = "notification"
        const val CHANNEL_SMS = "sms"
        const val DRAFT_STATUS_PENDING = "PENDING"
        const val DRAFT_STATUS_SENT = "SENT"
        const val DRAFT_STATUS_OPENED = "OPENED"
        const val DRAFT_STATUS_DISCARDED = "DISCARDED"
        const val DRAFT_STATUS_SCHEDULED = "SCHEDULED"
    }
}

@Entity(tableName = "processed_notifications")
data class ProcessedNotificationEntity(
    @PrimaryKey val dedupKey: String,
    val packageName: String,
    val processedAtMs: Long,
)
