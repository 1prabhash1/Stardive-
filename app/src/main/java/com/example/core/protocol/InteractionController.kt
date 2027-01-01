package com.example.core.protocol

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reliable 7-step UI interaction cycle controller:
 *   1. Analyze current screen
 *   2. Identify next action
 *   3. Execute action with timeout protection
 *   4. Wait for interface update (screenRevision / short settle)
 *   5. Observe updated screen
 *   6. Verify action result
 *   7. Continue or trigger strategy shift on stuck/unexpected state
 */
class InteractionController(
    private val phone: PhoneControl,
    private val progressGuard: ScreenProgressGuard,
    private val observationPipeline: ScreenObservationPipeline,
    private val onStatus: (AgentStatus) -> Unit = {},
) {
    data class StepResult(
        val succeeded: Boolean,
        val screenChanged: Boolean,
        val timedOut: Boolean = false,
        val beforeObservation: Observation,
        val afterObservation: Observation,
        val diagnosis: ScreenProgressGuard.StuckDiagnosis? = null,
        val recoveryHint: String? = null,
        val elapsedMs: Long = 0L,
    )

    suspend fun executeStep(
        toolName: String,
        targetKey: String,
        expectedPackage: String = "",
        timeoutMs: Long = ScreenProgressGuard.DEFAULT_ACTION_TIMEOUT_MS,
        settleMaxWaitMs: Long = 700L,
        pollIntervalMs: Long = 90L,
        includeImageAfter: Boolean = false,
        action: suspend (Observation) -> Unit,
        verifier: (Observation, Observation) -> Boolean = { before, after ->
            observationPipeline.signatureOf(before) != observationPipeline.signatureOf(after)
        },
    ): StepResult {
        val startedAt = System.currentTimeMillis()
        onStatus(AgentStatus.observing("Reading screen"))
        val before = observationPipeline.observeFresh(includeImage = false)
        val revBefore = phone.screenRevision()
        val sigBefore = observationPipeline.signatureOf(before)

        onStatus(AgentStatus.executing(toolName.replaceFirstChar { it.uppercase() }, targetKey))
        val timedOut = withTimeoutOrNull(timeoutMs) {
            action(before)
            true
        } == null

        if (timedOut) {
            val diag = progressGuard.checkActionTimeout(
                toolName = toolName,
                startedAtMs = startedAt,
                timeoutMs = timeoutMs,
                observation = before,
            )
            progressGuard.recordStrategyShift()
            return StepResult(
                succeeded = false,
                screenChanged = false,
                timedOut = true,
                beforeObservation = before,
                afterObservation = before,
                diagnosis = diag,
                recoveryHint = "Action timed out — try a different control or press Back.",
                elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
            )
        }

        // Wait until the accessibility revision advances or settleMaxWaitMs elapses.
        var waited = 0L
        if (revBefore > 0L) {
            while (waited < settleMaxWaitMs && phone.screenRevision() == revBefore) {
                delay(pollIntervalMs)
                waited += pollIntervalMs
            }
        } else {
            delay(minOf(240L, settleMaxWaitMs))
        }

        onStatus(AgentStatus.verifying("Checking update"))
        val after = observationPipeline.observeFresh(includeImage = includeImageAfter)
        val sigAfter = observationPipeline.signatureOf(after)
        val screenChanged = sigBefore != sigAfter
        val verified = verifier(before, after)

        val unexpectedDiag = if (expectedPackage.isNotBlank()) {
            progressGuard.detectUnexpectedScreen(expectedPackage, after)
        } else {
            null
        }
        val stepDiag = unexpectedDiag ?: progressGuard.recordStep(
            toolName = toolName,
            targetKey = targetKey,
            observation = after,
            screenSignature = sigAfter,
            actionSucceeded = verified,
        )

        val recoveryHint = when {
            stepDiag == null -> null
            progressGuard.shouldShiftStrategy(toolName, targetKey, sigAfter) -> {
                progressGuard.recordStrategyShift()
                "Strategy shift required: ${stepDiag.reason} Try: ${stepDiag.alternatives.firstOrNull().orEmpty()}"
            }
            else -> stepDiag.alternatives.firstOrNull()
        }

        return StepResult(
            succeeded = verified && unexpectedDiag == null,
            screenChanged = screenChanged,
            beforeObservation = before,
            afterObservation = after,
            diagnosis = stepDiag,
            recoveryHint = recoveryHint,
            elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
        )
    }
}
