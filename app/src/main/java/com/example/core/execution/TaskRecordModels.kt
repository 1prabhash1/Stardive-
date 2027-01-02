package com.example.core.execution

import com.example.core.system.SystemExecutionMethod
import java.util.UUID

/**
 * Shared lifecycle states across ExecutionController, SelfCheckController,
 * LongTaskManager, and TaskCoordinator.
 */
enum class ExecutionTaskStatus {
    PENDING,
    RUNNING,
    PAUSED,
    INTERRUPTED,
    RESUMING,
    PROVISIONAL_COMPLETE,
    VERIFYING,
    VERIFIED_SUCCESS,
    INCOMPLETE,
    VERIFICATION_FAILED,
    PARTIALLY_COMPLETED,
    FAILED,
    WAITING_FOR_USER,
    CANCELLED,
}

enum class VerificationVerdict {
    VERIFYING,
    VERIFIED_SUCCESS,
    INCOMPLETE,
    VERIFICATION_FAILED,
    WAITING_FOR_USER,
}

data class TaskExecutionResult(
    val succeeded: Boolean,
    val outputSummary: String = "",
    val errorInfo: String? = null,
    val timedOut: Boolean = false,
    val screenChanged: Boolean = false,
    val requiresUserIntervention: Boolean = false,
    val executionMethod: SystemExecutionMethod = SystemExecutionMethod.MANUAL_UI,
    val completedAtMs: Long = System.currentTimeMillis(),
)

data class TaskVerificationResult(
    val verdict: VerificationVerdict,
    val reason: String,
    val missingTaskIds: List<String> = emptyList(),
    val uncertainTaskIds: List<String> = emptyList(),
    val requiresUserIntervention: Boolean = false,
    val verifiedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Common structured task record shared by all three controllers and the TaskCoordinator.
 * Every operation receives a unique [taskId] and optional [idempotencyKey] so completed
 * work is preserved and never silently repeated.
 */
data class TaskExecutionRecord(
    val taskId: String = UUID.randomUUID().toString().take(12),
    val originalRequest: String,
    val operation: String,
    val targetComponent: String = "",
    val kind: String = "action",
    val executionMethod: SystemExecutionMethod = SystemExecutionMethod.MANUAL_UI,
    val status: ExecutionTaskStatus = ExecutionTaskStatus.PENDING,
    val executionResult: TaskExecutionResult? = null,
    val verificationResult: TaskVerificationResult? = null,
    val retryCount: Int = 0,
    val maxRetries: Int = DEFAULT_MAX_RETRIES,
    val errorInfo: String? = null,
    val requiresUserIntervention: Boolean = false,
    val idempotencyKey: String = "",
    val sourceMode: String = "online",
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val isTerminalSuccess: Boolean
        get() = status == ExecutionTaskStatus.VERIFIED_SUCCESS

    val isDoneExecuting: Boolean
        get() = status == ExecutionTaskStatus.PROVISIONAL_COMPLETE ||
            status == ExecutionTaskStatus.VERIFIED_SUCCESS

    companion object {
        const val DEFAULT_MAX_RETRIES = 2
    }
}

data class StructuredTaskEvent(
    val controller: String,
    val taskId: String,
    val state: String,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Thread-safe shared state store preserving successful task records across partial failures
 * and tracking bounded structured execution logs for debugging and recovery.
 */
class TaskStateManager(
    private val maxLogEntries: Int = DEFAULT_MAX_LOG_ENTRIES,
) {
    private val recordsById = LinkedHashMap<String, TaskExecutionRecord>()
    private val idempotencyIndex = HashMap<String, String>()
    private val eventLog = ArrayDeque<StructuredTaskEvent>()

    @Synchronized
    fun put(record: TaskExecutionRecord) {
        val existing = recordsById[record.taskId]
        // Never downgrade a VERIFIED_SUCCESS record back to a failure/pending state.
        if (existing?.status == ExecutionTaskStatus.VERIFIED_SUCCESS &&
            record.status != ExecutionTaskStatus.VERIFIED_SUCCESS
        ) {
            return
        }
        recordsById[record.taskId] = record.copy(updatedAtMs = System.currentTimeMillis())
        if (record.idempotencyKey.isNotBlank()) {
            val prevId = idempotencyIndex[record.idempotencyKey]
            val prevDone = prevId != null && recordsById[prevId]?.isDoneExecuting == true
            if (!prevDone || record.isDoneExecuting) {
                idempotencyIndex[record.idempotencyKey] = record.taskId
            }
        }
    }

    @Synchronized
    fun get(taskId: String): TaskExecutionRecord? = recordsById[taskId]

    @Synchronized
    fun allRecords(): List<TaskExecutionRecord> = recordsById.values.toList()

    @Synchronized
    fun update(taskId: String, transform: (TaskExecutionRecord) -> TaskExecutionRecord): TaskExecutionRecord? {
        val cur = recordsById[taskId] ?: return null
        val next = transform(cur).copy(updatedAtMs = System.currentTimeMillis())
        if (cur.status == ExecutionTaskStatus.VERIFIED_SUCCESS &&
            next.status != ExecutionTaskStatus.VERIFIED_SUCCESS
        ) {
            return cur
        }
        recordsById[taskId] = next
        if (next.idempotencyKey.isNotBlank()) {
            val prevId = idempotencyIndex[next.idempotencyKey]
            val prevDone = prevId != null && recordsById[prevId]?.isDoneExecuting == true
            if (!prevDone || next.isDoneExecuting) {
                idempotencyIndex[next.idempotencyKey] = next.taskId
            }
        }
        return next
    }

    @Synchronized
    fun findByIdempotencyKey(key: String): TaskExecutionRecord? {
        if (key.isBlank()) return null
        val id = idempotencyIndex[key] ?: return null
        return recordsById[id]
    }

    @Synchronized
    fun hasCompletedByIdempotencyKey(key: String): Boolean =
        findByIdempotencyKey(key)?.isDoneExecuting == true

    @Synchronized
    fun recordsForRequest(originalRequest: String): List<TaskExecutionRecord> =
        recordsById.values.filter { it.originalRequest == originalRequest }

    @Synchronized
    fun logEvent(controller: String, taskId: String, state: String, message: String) {
        eventLog.addLast(
            StructuredTaskEvent(
                controller = controller,
                taskId = taskId,
                state = state,
                message = message,
            )
        )
        while (eventLog.size > maxLogEntries) {
            eventLog.removeFirst()
        }
    }

    @Synchronized
    fun recentLogs(limit: Int = 60): List<StructuredTaskEvent> =
        eventLog.toList().takeLast(limit.coerceIn(1, maxLogEntries))

    @Synchronized
    fun clearRequest(originalRequest: String) {
        val ids = recordsById.values
            .filter { it.originalRequest == originalRequest }
            .map { it.taskId }
        ids.forEach { id ->
            val rec = recordsById.remove(id)
            if (rec != null && rec.idempotencyKey.isNotBlank()) {
                idempotencyIndex.remove(rec.idempotencyKey)
            }
        }
    }

    @Synchronized
    fun clearAll() {
        recordsById.clear()
        idempotencyIndex.clear()
        eventLog.clear()
    }

    companion object {
        const val DEFAULT_MAX_LOG_ENTRIES = 200
    }
}

/**
 * Ordered execution queue with duplicate protection.
 * Refuses to enqueue tasks that are already queued or already executed/verified.
 */
class ExecutionQueue(
    private val stateManager: TaskStateManager,
) {
    private val queue = ArrayDeque<String>()
    private val queuedIds = HashSet<String>()

    @Synchronized
    fun enqueue(taskId: String, allowRetryFromIncomplete: Boolean = false): Boolean {
        if (taskId in queuedIds) return false
        val rec = stateManager.get(taskId) ?: return false
        if (rec.status == ExecutionTaskStatus.VERIFIED_SUCCESS) return false
        if (!allowRetryFromIncomplete && rec.status == ExecutionTaskStatus.PROVISIONAL_COMPLETE) {
            return false
        }
        queue.addLast(taskId)
        queuedIds.add(taskId)
        return true
    }

    @Synchronized
    fun enqueueAll(taskIds: List<String>, allowRetryFromIncomplete: Boolean = false): Int {
        var added = 0
        for (id in taskIds) {
            if (enqueue(id, allowRetryFromIncomplete)) added++
        }
        return added
    }

    @Synchronized
    fun poll(): TaskExecutionRecord? {
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            queuedIds.remove(id)
            val rec = stateManager.get(id) ?: continue
            if (rec.status != ExecutionTaskStatus.VERIFIED_SUCCESS) {
                return rec
            }
        }
        return null
    }

    @Synchronized
    fun size(): Int = queue.size

    @Synchronized
    fun isEmpty(): Boolean = queue.isEmpty()

    @Synchronized
    fun clear() {
        queue.clear()
        queuedIds.clear()
    }
}
