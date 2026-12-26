package com.example.core.tasks

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledTaskDao {
    @Query("SELECT * FROM scheduled_tasks ORDER BY createdAtMs DESC")
    fun observeAllTasks(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM task_run_logs ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecentLogs(): Flow<List<TaskRunLogEntity>>

    @Query("SELECT * FROM scheduled_tasks ORDER BY createdAtMs DESC")
    suspend fun getAllTasks(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: String): ScheduledTaskEntity?

    @Query("SELECT * FROM scheduled_tasks WHERE status IN (:statuses)")
    suspend fun getTasksByStatuses(statuses: List<String>): List<ScheduledTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: ScheduledTaskEntity)

    @Query(
        "UPDATE scheduled_tasks " +
            "SET status = 'RUNNING', activeClaimToken = :claimToken " +
            "WHERE id = :id AND status IN (:allowedStatuses) AND (activeClaimToken IS NULL OR activeClaimToken = '')"
    )
    suspend fun tryClaimTask(id: String, claimToken: String, allowedStatuses: List<String>): Int

    @Query(
        "UPDATE scheduled_tasks " +
            "SET status = :newStatus, retryCount = :retryCount, nextTriggerAtMs = :nextTriggerAtMs, " +
            "lastTriggeredAtMs = :lastTriggeredAtMs, lastOutcome = :lastOutcome, activeClaimToken = NULL " +
            "WHERE id = :id AND activeClaimToken = :claimToken"
    )
    suspend fun finishClaim(
        id: String,
        claimToken: String,
        newStatus: String,
        retryCount: Int,
        nextTriggerAtMs: Long?,
        lastTriggeredAtMs: Long?,
        lastOutcome: String,
    ): Int

    @Query(
        "UPDATE scheduled_tasks SET status = :status, nextTriggerAtMs = :nextTriggerAtMs, activeClaimToken = NULL WHERE id = :id"
    )
    suspend fun updateStatusAndNextTrigger(id: String, status: String, nextTriggerAtMs: Long?)

    @Query("UPDATE scheduled_tasks SET triggerJson = :triggerJson WHERE id = :id")
    suspend fun updateTriggerJson(id: String, triggerJson: String)

    @Query("UPDATE scheduled_tasks SET status = 'ARMED', activeClaimToken = NULL WHERE status = 'RUNNING'")
    suspend fun recoverInterruptedRunningTasks()

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun deleteTaskById(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: TaskRunLogEntity)

    @Query("DELETE FROM task_run_logs WHERE id NOT IN (SELECT id FROM task_run_logs ORDER BY timestampMs DESC LIMIT 100)")
    suspend fun trimOldLogs()

    // --- Learned Lessons ---
    @Query("SELECT * FROM learned_lessons ORDER BY lastUsedAtMs DESC, hitCount DESC")
    fun observeLessons(): Flow<List<LessonEntity>>

    @Query("SELECT * FROM learned_lessons ORDER BY lastUsedAtMs DESC, hitCount DESC")
    suspend fun getAllLessons(): List<LessonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLesson(lesson: LessonEntity)

    @Query("UPDATE learned_lessons SET hitCount = hitCount + 1, lastUsedAtMs = :nowMs WHERE id = :id")
    suspend fun bumpLessonHit(id: String, nowMs: Long)

    @Query("DELETE FROM learned_lessons WHERE id = :id")
    suspend fun deleteLessonById(id: String)

    @Query("DELETE FROM learned_lessons")
    suspend fun deleteAllLessons()

    // --- Message Drafts (Notification Replies & Pre-filled Offline SMS) ---
    @Query("SELECT * FROM message_drafts WHERE status IN ('PENDING', 'SCHEDULED') ORDER BY createdAtMs DESC")
    fun observeActiveDrafts(): Flow<List<MessageDraftEntity>>

    @Query("SELECT * FROM message_drafts WHERE id = :id LIMIT 1")
    suspend fun getDraftById(id: String): MessageDraftEntity?

    @Query("SELECT * FROM message_drafts WHERE taskId = :taskId LIMIT 1")
    suspend fun getDraftByTaskId(taskId: String): MessageDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDraft(draft: MessageDraftEntity)

    @Query("UPDATE message_drafts SET status = :status WHERE id = :id")
    suspend fun updateDraftStatus(id: String, status: String)

    @Query("UPDATE message_drafts SET draftText = :newText, safetyBlockReason = :safetyReason WHERE id = :id")
    suspend fun updateDraftText(id: String, newText: String, safetyReason: String?)

    @Query("DELETE FROM message_drafts WHERE id = :id")
    suspend fun deleteDraftById(id: String)

    @Query("DELETE FROM message_drafts WHERE taskId = :taskId")
    suspend fun deleteDraftsByTaskId(taskId: String)

    // --- Notification Deduplication (only active while notification tasks are armed) ---
    @Query("SELECT COUNT(*) FROM processed_notifications WHERE dedupKey = :dedupKey")
    suspend fun countProcessedNotification(dedupKey: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProcessedNotification(entry: ProcessedNotificationEntity): Long

    @Query("DELETE FROM processed_notifications WHERE processedAtMs < :olderThanMs")
    suspend fun purgeOldProcessedNotifications(olderThanMs: Long)

    @Query("DELETE FROM processed_notifications")
    suspend fun clearAllProcessedNotifications()
}
