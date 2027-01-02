package com.example.core.execution

import android.content.Context
import com.example.core.protocol.Observation
import com.example.core.system.SystemControlModeStore
import com.example.core.system.SystemExecutionMethod
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Central coordinator uniting the three independent controllers with zero circular dependencies:
 *
 *   USER COMMAND -> PLANNER -> TaskCoordinator -> ExecutionController -> SelfCheckController -> VoiceController
 *
 * Both Online and Offline modes share the exact same coordinator pipeline so task tracking,
 * verification, loop protection, and voice announcement rules remain identical everywhere.
 */
class TaskCoordinator(
    val stateManager: TaskStateManager = TaskStateManager(),
    val executionQueue: ExecutionQueue = ExecutionQueue(stateManager),
    private val executionMethodProvider: () -> SystemExecutionMethod = { SystemExecutionMethod.MANUAL_UI },
    private val contextProvider: () -> Context? = { null },
    private val customVerifier: ResultVerifier? = null,
    private val speakStatus: (text: String, interrupt: Boolean) -> Unit = { _, _ -> },
    private val onContentReadingActive: () -> Boolean = { false },
) {
    val voiceController: VoiceController = VoiceController(
        speakStatus = speakStatus,
        onContentReadingActive = onContentReadingActive,
    )

    val executionController: ExecutionController = ExecutionController(
        stateManager = stateManager,
        queue = executionQueue,
        executionMethodProvider = executionMethodProvider,
        onEvent = { event -> voiceController.handleEvent(event) },
    )

    val selfCheckController: SelfCheckController = SelfCheckController(
        stateManager = stateManager,
        contextProvider = contextProvider,
        customVerifier = customVerifier,
        onEvent = { event -> voiceController.handleEvent(event) },
    )

    private val _overallStatus = MutableStateFlow(ExecutionTaskStatus.PENDING)
    val overallStatus: StateFlow<ExecutionTaskStatus> = _overallStatus.asStateFlow()

    private val _activeMode = MutableStateFlow("online")
    val activeMode: StateFlow<String> = _activeMode.asStateFlow()

    data class CoordinatedOutcome(
        val batchId: String,
        val finalStatus: ExecutionTaskStatus,
        val records: List<TaskExecutionRecord>,
        val verification: TaskVerificationResult,
        val finalSummary: String,
        val roundsUsed: Int,
        val announcementSpoken: Boolean,
    )

    /**
     * Full coordinated lifecycle:
     *   Plan -> Execute -> Self-Check -> (if INCOMPLETE, re-run ONLY missing items) -> Voice Controller
     */
    suspend fun runCommand(
        userRequest: String,
        mode: String = "online",
        maxVerificationRounds: Int = DEFAULT_MAX_VERIFICATION_ROUNDS,
        executionTimeoutMs: Long = ExecutionController.DEFAULT_EXECUTION_TIMEOUT_MS,
        expectedSettingKey: String? = null,
        expectedSettingOn: Boolean? = null,
        expectedSettingPercent: Int? = null,
        requireDraftCleared: Boolean = false,
        verificationUnavailableReason: String? = null,
        observationProvider: suspend () -> Observation? = { null },
        alreadySucceededCheck: (TaskExecutionRecord) -> Boolean = { false },
        executor: suspend (TaskExecutionRecord) -> TaskExecutionResult,
    ): CoordinatedOutcome {
        val batchId = UUID.randomUUID().toString().take(8)
        _activeMode.value = mode
        _overallStatus.value = ExecutionTaskStatus.RUNNING
        voiceController.resetTask(batchId)

        val planned = executionController.planAndEnqueue(
            userRequest = userRequest,
            sourceMode = mode,
            batchId = batchId,
        )
        val batchIds = planned.map { it.taskId }
        var round = 0
        var lastVerification = TaskVerificationResult(
            verdict = VerificationVerdict.VERIFYING,
            reason = "Not verified yet.",
        )

        while (round < maxVerificationRounds) {
            round++
            executionController.executeQueued(
                timeoutMs = executionTimeoutMs,
                alreadySucceededCheck = alreadySucceededCheck,
                executor = executor,
            )

            _overallStatus.value = ExecutionTaskStatus.VERIFYING
            val freshObs = runCatching { observationProvider() }.getOrNull()
            lastVerification = selfCheckController.verifyBatch(
                batchTaskIds = batchIds,
                observation = freshObs,
                expectedSettingKey = expectedSettingKey,
                expectedSettingOn = expectedSettingOn,
                expectedSettingPercent = expectedSettingPercent,
                requireDraftCleared = requireDraftCleared,
                verificationUnavailableReason = verificationUnavailableReason,
            )

            when (lastVerification.verdict) {
                VerificationVerdict.VERIFIED_SUCCESS,
                VerificationVerdict.VERIFICATION_FAILED,
                VerificationVerdict.WAITING_FOR_USER -> break
                VerificationVerdict.INCOMPLETE,
                VerificationVerdict.VERIFYING -> {
                    val missingIds = lastVerification.missingTaskIds.filter { id ->
                        val rec = stateManager.get(id)
                        rec != null && rec.status != ExecutionTaskStatus.VERIFIED_SUCCESS &&
                            rec.retryCount < rec.maxRetries
                    }
                    if (missingIds.isEmpty() || round >= maxVerificationRounds) break
                    voiceController.handleEvent(
                        VoiceEvent.AutoRetrying(batchId, "Retrying ${missingIds.size} missing operation(s)")
                    )
                    stateManager.logEvent(
                        controller = "TaskCoordinator",
                        taskId = batchId,
                        state = "RETRY_MISSING",
                        message = "Re-queuing only missing task(s): ${missingIds.joinToString(",")}",
                    )
                    executionController.enqueueExisting(missingIds, allowRetry = true)
                }
            }
        }

        val finalRecords = batchIds.mapNotNull { stateManager.get(it) }
        val verifiedCount = finalRecords.count { it.status == ExecutionTaskStatus.VERIFIED_SUCCESS }
        val totalCount = finalRecords.size

        val finalStatus = when {
            lastVerification.verdict == VerificationVerdict.VERIFIED_SUCCESS &&
                totalCount > 0 && verifiedCount == totalCount -> ExecutionTaskStatus.VERIFIED_SUCCESS
            lastVerification.verdict == VerificationVerdict.WAITING_FOR_USER -> ExecutionTaskStatus.WAITING_FOR_USER
            lastVerification.verdict == VerificationVerdict.VERIFICATION_FAILED -> ExecutionTaskStatus.VERIFICATION_FAILED
            verifiedCount in 1 until totalCount -> ExecutionTaskStatus.PARTIALLY_COMPLETED
            else -> ExecutionTaskStatus.FAILED
        }
        _overallStatus.value = finalStatus

        val finalSummary = buildFinalSummary(finalStatus, finalRecords, verifiedCount, totalCount, lastVerification.reason)
        val voiceEvent = when (finalStatus) {
            ExecutionTaskStatus.VERIFIED_SUCCESS -> VoiceEvent.FinalVerifiedCompletion(batchId, finalSummary)
            ExecutionTaskStatus.WAITING_FOR_USER -> VoiceEvent.UserInterventionNeeded(batchId, finalSummary)
            else -> VoiceEvent.FinalPartialOrFailure(batchId, finalSummary)
        }
        val decision = voiceController.handleEvent(voiceEvent)

        stateManager.logEvent(
            controller = "TaskCoordinator",
            taskId = batchId,
            state = finalStatus.name,
            message = finalSummary,
        )

        return CoordinatedOutcome(
            batchId = batchId,
            finalStatus = finalStatus,
            records = finalRecords,
            verification = lastVerification,
            finalSummary = finalSummary,
            roundsUsed = round,
            announcementSpoken = decision.speak,
        )
    }

    private fun buildFinalSummary(
        status: ExecutionTaskStatus,
        records: List<TaskExecutionRecord>,
        verifiedCount: Int,
        totalCount: Int,
        reason: String,
    ): String = when (status) {
        ExecutionTaskStatus.VERIFIED_SUCCESS -> if (totalCount == 1) {
            "Completed and verified: ${records.first().operation}."
        } else {
            "All $totalCount tasks completed and verified."
        }
        ExecutionTaskStatus.WAITING_FOR_USER ->
            "Action required: $reason"
        ExecutionTaskStatus.VERIFICATION_FAILED ->
            "Could not verify completion: $reason"
        ExecutionTaskStatus.PARTIALLY_COMPLETED -> {
            val missing = records.filter { it.status != ExecutionTaskStatus.VERIFIED_SUCCESS }
                .joinToString(", ") { it.targetComponent.ifBlank { it.operation } }
            "$verifiedCount out of $totalCount completed successfully. $missing could not be completed ($reason)."
        }
        else -> "0 out of $totalCount completed. $reason"
    }

    fun cancelAll() {
        executionController.cancelPending()
        _overallStatus.value = ExecutionTaskStatus.CANCELLED
    }

    companion object {
        const val DEFAULT_MAX_VERIFICATION_ROUNDS = 2

        @Volatile
        private var sharedInstance: TaskCoordinator? = null

        /** Shared singleton coordinator used by both Online and Offline modes. */
        fun shared(
            context: Context,
            speakStatus: ((String, Boolean) -> Unit)? = null,
            onContentReadingActive: () -> Boolean = { false },
        ): TaskCoordinator {
            val appCtx = context.applicationContext
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: TaskCoordinator(
                    executionMethodProvider = { SystemControlModeStore.activeMethod(appCtx) },
                    contextProvider = { appCtx },
                    speakStatus = speakStatus ?: { _, _ -> },
                    onContentReadingActive = onContentReadingActive,
                ).also { sharedInstance = it }
            }
        }
    }
}
