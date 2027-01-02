package com.example.core.execution

import com.example.core.system.SystemExecutionMethod
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Controller 1 of 3 — EXECUTION CONTROLLER.
 *
 * Responsibility: Perform requested operations through an ordered queue using the active
 * System Control method (DIRECT_API vs MANUAL_UI), handle retries/timeouts/idempotency,
 * and report strictly `PENDING -> RUNNING -> PROVISIONAL_COMPLETE` (or `FAILED` / `WAITING_FOR_USER`).
 *
 * NEVER independently announces final task completion.
 */
class ExecutionController(
    private val stateManager: TaskStateManager,
    private val queue: ExecutionQueue = ExecutionQueue(stateManager),
    private val executionMethodProvider: () -> SystemExecutionMethod = { SystemExecutionMethod.MANUAL_UI },
    private val onEvent: (VoiceEvent) -> Unit = {},
) {
    /**
     * Breaks a user command into unique [TaskExecutionRecord]s using [MultiStepTaskPlanner]
     * and enqueues them in order.
     */
    fun planAndEnqueue(
        userRequest: String,
        sourceMode: String = "online",
        targetComponentHint: String = "",
        batchId: String = java.util.UUID.randomUUID().toString().take(8),
    ): List<TaskExecutionRecord> {
        val decomposed = MultiStepTaskPlanner.decompose(userRequest)
        val method = executionMethodProvider()
        val created = decomposed.tasks.map { sub ->
            val uniqueId = "${batchId}_${sub.id}"
            val idemKey = buildIdempotencyKey(userRequest, sub.kind, sub.targetKey.ifBlank { sub.description })
            val rec = TaskExecutionRecord(
                taskId = uniqueId,
                originalRequest = userRequest,
                operation = sub.description,
                targetComponent = targetComponentHint.ifBlank { sub.targetKey },
                kind = sub.kind,
                executionMethod = if (sub.kind == "system_setting") method else SystemExecutionMethod.MANUAL_UI,
                status = ExecutionTaskStatus.PENDING,
                idempotencyKey = idemKey,
                sourceMode = sourceMode,
            )
            stateManager.put(rec)
            rec
        }
        queue.enqueueAll(created.map { it.taskId })
        stateManager.logEvent(
            controller = "ExecutionController",
            taskId = batchId,
            state = "QUEUED",
            message = "Planned ${created.size} task(s) via $sourceMode (method=${method.wire})",
        )
        onEvent(VoiceEvent.TaskStarted(batchId, userRequest))
        return created
    }

    fun enqueueExisting(taskIds: List<String>, allowRetry: Boolean = false): Int =
        queue.enqueueAll(taskIds, allowRetryFromIncomplete = allowRetry)

    /**
     * Executes all currently queued tasks sequentially.
     * Each task is guarded by idempotency, retry limits, and timeout protection.
     * Never marks a task `VERIFIED_SUCCESS` — only `PROVISIONAL_COMPLETE`.
     */
    suspend fun executeQueued(
        timeoutMs: Long = DEFAULT_EXECUTION_TIMEOUT_MS,
        alreadySucceededCheck: (TaskExecutionRecord) -> Boolean = { false },
        executor: suspend (TaskExecutionRecord) -> TaskExecutionResult,
    ): List<TaskExecutionRecord> {
        val processed = mutableListOf<TaskExecutionRecord>()
        while (true) {
            val next = queue.poll() ?: break
            val result = executeSingle(next, timeoutMs, alreadySucceededCheck, executor)
            processed += result
        }
        return processed
    }

    suspend fun executeSingle(
        task: TaskExecutionRecord,
        timeoutMs: Long = DEFAULT_EXECUTION_TIMEOUT_MS,
        alreadySucceededCheck: (TaskExecutionRecord) -> Boolean = { false },
        executor: suspend (TaskExecutionRecord) -> TaskExecutionResult,
    ): TaskExecutionRecord {
        val current = stateManager.get(task.taskId) ?: task
        // Duplicate / idempotency protection: never repeat already-verified or succeeded work.
        if (current.status == ExecutionTaskStatus.VERIFIED_SUCCESS) {
            stateManager.logEvent("ExecutionController", current.taskId, "SKIPPED_VERIFIED", "Already verified")
            return current
        }
        if (current.status == ExecutionTaskStatus.PROVISIONAL_COMPLETE && current.executionResult?.succeeded == true) {
            stateManager.logEvent("ExecutionController", current.taskId, "SKIPPED_DUPLICATE", "Already provisionally complete")
            return current
        }
        if (current.idempotencyKey.isNotBlank() && stateManager.hasCompletedByIdempotencyKey(current.idempotencyKey)) {
            val prior = stateManager.findByIdempotencyKey(current.idempotencyKey)
            if (prior != null && prior.taskId != current.taskId) {
                val deduped = stateManager.update(current.taskId) {
                    it.copy(
                        status = ExecutionTaskStatus.PROVISIONAL_COMPLETE,
                        executionResult = prior.executionResult,
                        errorInfo = null,
                    )
                } ?: current
                stateManager.logEvent("ExecutionController", current.taskId, "SKIPPED_IDEMPOTENT", "Matched completed ${prior.taskId}")
                return deduped
            }
        }
        if (current.retryCount > current.maxRetries) {
            val exhausted = stateManager.update(current.taskId) {
                it.copy(
                    status = ExecutionTaskStatus.FAILED,
                    errorInfo = it.errorInfo ?: "Maximum retry limit (${it.maxRetries}) reached.",
                )
            } ?: current
            stateManager.logEvent("ExecutionController", current.taskId, "FAILED_MAX_RETRIES", exhausted.errorInfo.orEmpty())
            return exhausted
        }

        // Before retrying, confirm the original operation didn't already succeed asynchronously.
        if (current.retryCount > 0 && runCatching { alreadySucceededCheck(current) }.getOrDefault(false)) {
            val recovered = stateManager.update(current.taskId) {
                it.copy(
                    status = ExecutionTaskStatus.PROVISIONAL_COMPLETE,
                    executionResult = TaskExecutionResult(
                        succeeded = true,
                        outputSummary = "Already completed before retry",
                        executionMethod = it.executionMethod,
                    ),
                    errorInfo = null,
                )
            } ?: current
            stateManager.logEvent("ExecutionController", current.taskId, "RECOVERED_PRE_RETRY", "Already completed — skipped duplicate retry")
            return recovered
        }

        val activeMethod = if (current.kind == "system_setting") executionMethodProvider() else current.executionMethod
        val running = stateManager.update(current.taskId) {
            it.copy(
                status = ExecutionTaskStatus.RUNNING,
                executionMethod = activeMethod,
                retryCount = if (it.status == ExecutionTaskStatus.INCOMPLETE || it.status == ExecutionTaskStatus.FAILED) {
                    it.retryCount + 1
                } else {
                    it.retryCount
                },
            )
        } ?: current

        stateManager.logEvent(
            controller = "ExecutionController",
            taskId = running.taskId,
            state = "RUNNING",
            message = "${running.operation} (attempt=${running.retryCount + 1}, method=${activeMethod.wire})",
        )
        onEvent(VoiceEvent.StepActivity(running.taskId, running.operation))

        val execResult = try {
            withTimeoutOrNull(timeoutMs) {
                executor(running)
            } ?: TaskExecutionResult(
                succeeded = false,
                errorInfo = "Execution timed out after ${timeoutMs}ms.",
                timedOut = true,
                executionMethod = activeMethod,
            )
        } catch (t: Throwable) {
            TaskExecutionResult(
                succeeded = false,
                errorInfo = t.localizedMessage ?: "Execution error.",
                executionMethod = activeMethod,
            )
        }

        val nextStatus = when {
            execResult.requiresUserIntervention -> ExecutionTaskStatus.WAITING_FOR_USER
            execResult.succeeded -> ExecutionTaskStatus.PROVISIONAL_COMPLETE
            else -> ExecutionTaskStatus.FAILED
        }
        val finalized = stateManager.update(running.taskId) {
            it.copy(
                status = nextStatus,
                executionResult = execResult,
                errorInfo = execResult.errorInfo,
                requiresUserIntervention = execResult.requiresUserIntervention,
            )
        } ?: running

        stateManager.logEvent(
            controller = "ExecutionController",
            taskId = finalized.taskId,
            state = nextStatus.name,
            message = execResult.errorInfo ?: execResult.outputSummary.ifBlank { "Finished execution step" },
        )
        if (nextStatus == ExecutionTaskStatus.PROVISIONAL_COMPLETE) {
            onEvent(VoiceEvent.ProvisionalComplete(finalized.taskId, finalized.operation))
        }
        return finalized
    }

    fun pendingQueueSize(): Int = queue.size()

    fun cancelPending() {
        queue.clear()
    }

    private fun buildIdempotencyKey(request: String, kind: String, target: String): String {
        val normReq = request.trim().lowercase(Locale.US).replace(Regex("""\s+"""), " ")
        val normTarget = target.trim().lowercase(Locale.US).replace(Regex("""\s+"""), " ")
        return "$normReq|$kind|$normTarget"
    }

    companion object {
        const val DEFAULT_EXECUTION_TIMEOUT_MS = 12_000L
    }
}
