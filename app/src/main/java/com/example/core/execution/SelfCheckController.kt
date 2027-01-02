package com.example.core.execution

import android.content.Context
import com.example.core.diagnostics.SelfCheckEngine
import com.example.core.protocol.Observation
import com.example.core.protocol.ScreenProgressGuard

/**
 * Reliable independent source adapter for [SelfCheckController].
 * Default implementation delegates to [SelfCheckEngine] and real Android state/UI checks.
 */
fun interface ResultVerifier {
    suspend fun verifyTask(
        record: TaskExecutionRecord,
        observation: Observation?,
    ): TaskVerificationResult
}

/**
 * Controller 2 of 3 — SELF-CHECK CONTROLLER.
 *
 * Responsibility: Independently verify actual task results against real system state,
 * updated screen observations, and task records.
 *
 * - Never trusts an AI-generated success claim as proof.
 * - Never executes arbitrary UI actions itself; returns only missing task IDs to TaskCoordinator.
 * - Outputs strictly: VERIFYING, VERIFIED_SUCCESS, INCOMPLETE, VERIFICATION_FAILED, or WAITING_FOR_USER.
 */
class SelfCheckController(
    private val stateManager: TaskStateManager,
    private val contextProvider: (() -> Context?) = { null },
    private val customVerifier: ResultVerifier? = null,
    private val onEvent: (VoiceEvent) -> Unit = {},
) {
    /**
     * Verifies all tasks belonging to a single request batch.
     * Preserves already-verified records and returns only missing/incomplete task IDs.
     */
    suspend fun verifyBatch(
        batchTaskIds: List<String>,
        observation: Observation? = null,
        expectedSettingKey: String? = null,
        expectedSettingOn: Boolean? = null,
        expectedSettingPercent: Int? = null,
        requireDraftCleared: Boolean = false,
        verificationUnavailableReason: String? = null,
    ): TaskVerificationResult {
        if (batchTaskIds.isEmpty()) {
            return TaskVerificationResult(
                verdict = VerificationVerdict.VERIFICATION_FAILED,
                reason = "No task records were provided for verification.",
            )
        }

        val batchKey = batchTaskIds.first()
        onEvent(VoiceEvent.SelfChecking(batchKey))
        stateManager.logEvent("SelfCheckController", batchKey, "VERIFYING", "Verifying ${batchTaskIds.size} task(s)")

        if (!verificationUnavailableReason.isNullOrBlank()) {
            batchTaskIds.forEach { id ->
                stateManager.update(id) { rec ->
                    if (rec.status == ExecutionTaskStatus.VERIFIED_SUCCESS) rec
                    else rec.copy(
                        status = ExecutionTaskStatus.VERIFICATION_FAILED,
                        verificationResult = TaskVerificationResult(
                            verdict = VerificationVerdict.VERIFICATION_FAILED,
                            reason = verificationUnavailableReason,
                        ),
                        errorInfo = verificationUnavailableReason,
                    )
                }
            }
            return TaskVerificationResult(
                verdict = VerificationVerdict.VERIFICATION_FAILED,
                reason = verificationUnavailableReason,
                uncertainTaskIds = batchTaskIds,
            )
        }

        val missingIds = mutableListOf<String>()
        val uncertainIds = mutableListOf<String>()
        val reasons = mutableListOf<String>()
        var waitingForUser = false

        val errorOnScreen = observation?.let { ScreenProgressGuard.detectErrorText(it) }
        if (errorOnScreen != null) {
            reasons += "Updated screen displays error: \"$errorOnScreen\""
        }

        for (taskId in batchTaskIds) {
            val rec = stateManager.get(taskId)
            if (rec == null) {
                uncertainIds += taskId
                reasons += "Missing task record for $taskId"
                continue
            }
            if (rec.status == ExecutionTaskStatus.VERIFIED_SUCCESS) {
                continue
            }
            if (rec.status == ExecutionTaskStatus.WAITING_FOR_USER || rec.requiresUserIntervention) {
                waitingForUser = true
                missingIds += taskId
                reasons += "Waiting for user action on \"${rec.operation}\""
                continue
            }

            stateManager.update(taskId) { it.copy(status = ExecutionTaskStatus.VERIFYING) }

            val itemResult = when {
                customVerifier != null -> customVerifier.verifyTask(rec, observation)
                else -> verifyDefault(
                    rec = rec,
                    observation = observation,
                    expectedSettingKey = expectedSettingKey?.takeIf { rec.kind == "system_setting" },
                    expectedSettingOn = expectedSettingOn,
                    expectedSettingPercent = expectedSettingPercent,
                    requireDraftCleared = requireDraftCleared && rec.kind == "message",
                )
            }

            when (itemResult.verdict) {
                VerificationVerdict.VERIFIED_SUCCESS -> {
                    stateManager.update(taskId) {
                        it.copy(
                            status = ExecutionTaskStatus.VERIFIED_SUCCESS,
                            verificationResult = itemResult,
                            errorInfo = null,
                        )
                    }
                    stateManager.logEvent("SelfCheckController", taskId, "VERIFIED_SUCCESS", itemResult.reason)
                }
                VerificationVerdict.WAITING_FOR_USER -> {
                    waitingForUser = true
                    missingIds += taskId
                    reasons += itemResult.reason
                    stateManager.update(taskId) {
                        it.copy(
                            status = ExecutionTaskStatus.WAITING_FOR_USER,
                            verificationResult = itemResult,
                            requiresUserIntervention = true,
                        )
                    }
                }
                VerificationVerdict.VERIFICATION_FAILED -> {
                    uncertainIds += taskId
                    reasons += itemResult.reason
                    stateManager.update(taskId) {
                        it.copy(
                            status = ExecutionTaskStatus.VERIFICATION_FAILED,
                            verificationResult = itemResult,
                            errorInfo = itemResult.reason,
                        )
                    }
                }
                VerificationVerdict.INCOMPLETE, VerificationVerdict.VERIFYING -> {
                    missingIds += taskId
                    reasons += itemResult.reason
                    stateManager.update(taskId) {
                        it.copy(
                            status = ExecutionTaskStatus.INCOMPLETE,
                            verificationResult = itemResult,
                            errorInfo = itemResult.reason,
                        )
                    }
                    stateManager.logEvent("SelfCheckController", taskId, "INCOMPLETE", itemResult.reason)
                }
            }
        }

        return when {
            waitingForUser -> TaskVerificationResult(
                verdict = VerificationVerdict.WAITING_FOR_USER,
                reason = reasons.joinToString("; "),
                missingTaskIds = missingIds,
                uncertainTaskIds = uncertainIds,
                requiresUserIntervention = true,
            )
            missingIds.isEmpty() && uncertainIds.isEmpty() && errorOnScreen == null -> TaskVerificationResult(
                verdict = VerificationVerdict.VERIFIED_SUCCESS,
                reason = "All ${batchTaskIds.size} operation(s) independently verified.",
            )
            uncertainIds.isNotEmpty() && missingIds.isEmpty() -> TaskVerificationResult(
                verdict = VerificationVerdict.VERIFICATION_FAILED,
                reason = reasons.joinToString("; ").ifBlank { "Unable to verify task outcome." },
                uncertainTaskIds = uncertainIds,
            )
            else -> TaskVerificationResult(
                verdict = VerificationVerdict.INCOMPLETE,
                reason = reasons.joinToString("; ").ifBlank { "Some requested operations are incomplete." },
                missingTaskIds = missingIds,
                uncertainTaskIds = uncertainIds,
            )
        }
    }

    private fun verifyDefault(
        rec: TaskExecutionRecord,
        observation: Observation?,
        expectedSettingKey: String?,
        expectedSettingOn: Boolean?,
        expectedSettingPercent: Int?,
        requireDraftCleared: Boolean,
    ): TaskVerificationResult {
        val exec = rec.executionResult
        if (exec == null || !exec.succeeded) {
            return TaskVerificationResult(
                verdict = VerificationVerdict.INCOMPLETE,
                reason = exec?.errorInfo ?: "Operation \"${rec.operation}\" did not execute successfully.",
                missingTaskIds = listOf(rec.taskId),
            )
        }
        val engineRes = SelfCheckEngine.verifyTaskCompletion(
            context = contextProvider(),
            plan = null,
            observation = observation,
            expectedSettingKey = expectedSettingKey,
            expectedSettingOn = expectedSettingOn,
            expectedSettingPercent = expectedSettingPercent,
            requireDraftCleared = requireDraftCleared,
        )
        return when (engineRes.verdict) {
            SelfCheckEngine.SelfCheckVerdict.VERIFIED_SUCCESS -> TaskVerificationResult(
                verdict = VerificationVerdict.VERIFIED_SUCCESS,
                reason = engineRes.reason,
            )
            SelfCheckEngine.SelfCheckVerdict.INCOMPLETE,
            SelfCheckEngine.SelfCheckVerdict.MAX_RETRIES_REACHED -> TaskVerificationResult(
                verdict = VerificationVerdict.INCOMPLETE,
                reason = engineRes.reason,
                missingTaskIds = listOf(rec.taskId),
            )
        }
    }
}
