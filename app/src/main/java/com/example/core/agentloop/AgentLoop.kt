package com.example.core.agentloop

import com.example.core.live.GeminiLiveSessionRunner
import com.example.core.live.WorkCompletionVerifier
import com.example.core.neural.StepLearningEngine
import com.example.core.protocol.Action
import com.example.core.protocol.ActionModel
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.AgentStatus
import com.example.core.protocol.CompletedStep
import com.example.core.protocol.ModelEvent
import com.example.core.protocol.ModelRequest
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenLoadingDetector
import com.example.core.protocol.ScrollDirection
import com.example.core.protocol.ScrollNavigationGuard
import com.example.core.protocol.SwipeDirection
import com.example.core.protocol.TapGroundingGuard
import com.example.speech.AndroidTtsSpeaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

data class AgentLoopConfig(
    val maxActions: Int = 25,
    val maxModelCalls: Int = 12,
    val confirmationSeconds: Int = 3,
    val outcomePauseMs: Long = 1200L,
    val correctionWindowMs: Long = 5000L,
    val staleScreenMs: Long = 2000L,
    val startsWhileSpeaking: Boolean = true,
    val maxEarlyModelCalls: Int = 2,
)

class AgentLoop(
    private val phone: PhoneControl,
    private val model: ActionModel,
    private val scope: CoroutineScope,
    private val config: AgentLoopConfig = AgentLoopConfig(),
    private val onStatus: (AgentStatus) -> Unit,
    private val onTapRecorded: (String) -> Unit,
    private val onUtterance: (String) -> Unit,
    private val onPartial: (String) -> Unit,
    private val onEnterRest: (() -> Unit)? = null,
    private val onConfirmRisk: (suspend (String) -> Boolean)? = null,
    private val workVerifier: (suspend (work: String) -> WorkCompletionVerifier.Outcome)? = null,
    private val stepLearner: StepLearningEngine? = null,
    private val ttsSpeaker: AndroidTtsSpeaker? = null,
    private val onProtectedScreenFallback: (suspend (instruction: String, reason: String) -> Boolean)? = null,
) {
    private var currentTask: Job? = null
    private var lastInstruction: String? = null
    private var lastTaskEndedMs: Long = 0L
    private var lastPartialRequested: String = ""
    private var earlyCallsMade: Int = 0
    private var lastCoordinateTap: Triple<Double, Double, Int>? = null
    private var repeatedNoChangeCount: Int = 0

    fun handlePartial(text: String) {
        val trimmed = text.trim()
        onPartial(trimmed)
        if (!config.startsWhileSpeaking || currentTask?.isActive == true) return
        if (earlyCallsMade >= config.maxEarlyModelCalls) return
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2 || trimmed.equals(lastPartialRequested, ignoreCase = true)) return
        if (LocalCommand.parse(trimmed) != null) return

        lastPartialRequested = trimmed
        earlyCallsMade++
        startTask(trimmed, unfinished = true)
    }

    fun handleUtterance(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        onUtterance(trimmed)
        onPartial("")
        earlyCallsMade = 0
        lastPartialRequested = ""

        when (LocalCommand.parse(trimmed)) {
            LocalCommand.STOP -> {
                cancelTask(haltedLabel = "Stopped", detail = trimmed)
                return
            }
            LocalCommand.REST -> {
                cancelTask(haltedLabel = "Resting", detail = trimmed)
                onEnterRest?.invoke()
                return
            }
            LocalCommand.HOME -> {
                cancelCurrentQuietly()
                scope.launch {
                    runLocalAction(Action.Home, trimmed)
                }
                return
            }
            LocalCommand.BACK -> {
                cancelCurrentQuietly()
                scope.launch {
                    runLocalAction(Action.Back, trimmed)
                }
                return
            }
            LocalCommand.SCROLL_DOWN -> {
                cancelCurrentQuietly()
                scope.launch {
                    runLocalAction(Action.Scroll(ScrollDirection.DOWN), trimmed)
                }
                return
            }
            LocalCommand.SCROLL_UP -> {
                cancelCurrentQuietly()
                scope.launch {
                    runLocalAction(Action.Scroll(ScrollDirection.UP), trimmed)
                }
                return
            }
            null -> Unit
        }

        val now = System.currentTimeMillis()
        val instruction = if (lastInstruction != null && (now - lastTaskEndedMs) <= config.correctionWindowMs) {
            "${lastInstruction}\n$trimmed"
        } else {
            trimmed
        }

        cancelCurrentQuietly()
        startTask(instruction, unfinished = false)
    }

    fun cancel(label: String = "Cancelled") {
        cancelTask(haltedLabel = label, detail = "")
    }

    private fun cancelCurrentQuietly() {
        currentTask?.cancel()
        currentTask = null
    }

    private fun cancelTask(haltedLabel: String, detail: String) {
        currentTask?.cancel()
        currentTask = null
        onStatus(AgentStatus.halted(haltedLabel, detail))
        scope.launch {
            delay(config.outcomePauseMs)
            if (currentTask?.isActive != true) {
                onStatus(AgentStatus.Listening)
            }
        }
    }

    private suspend fun runLocalAction(action: Action, detail: String) {
        onStatus(AgentStatus.acting(action, detail))
        var obs: Observation? = null
        try {
            obs = phone.observe(includeImage = false)
            phone.perform(action, obs)
            recordNeuralAction(
                action = action,
                obs = obs,
                command = detail,
                succeeded = true,
                screenChanged = true,
                errorDetected = false,
            )
            onStatus(AgentStatus.done(action.statusLabel))
            delay(config.outcomePauseMs)
            if (currentTask?.isActive != true) onStatus(AgentStatus.Listening)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            recordNeuralAction(
                action = action,
                obs = obs,
                command = detail,
                succeeded = false,
                screenChanged = false,
                errorDetected = true,
            )
            onStatus(AgentStatus.failed("Phone Error", describeError(e)))
            delay(config.outcomePauseMs)
            if (currentTask?.isActive != true) onStatus(AgentStatus.Listening)
        }
    }

    private fun startTask(instruction: String, unfinished: Boolean) {
        lastInstruction = if (unfinished) lastInstruction else instruction
        repeatedNoChangeCount = 0
        lastCoordinateTap = null

        currentTask = scope.launch {
            val history = mutableListOf<CompletedStep>()
            var actionsTaken = 0
            var modelCalls = 0
            var pendingConfirm: String? = null
            var postWorkChecks = 0
            var postWorkContinuations = 0
            var instructionalNudges = 0
            var saidInTask = false

            try {
                while (modelCalls < config.maxModelCalls && actionsTaken < config.maxActions) {
                    onStatus(AgentStatus.thinking(instruction))
                    var observation = phone.observe(includeImage = true)
                    val blockedReason = observation.privacyBlockedReason
                    if (blockedReason != null && onProtectedScreenFallback != null) {
                        val handledLocally = onProtectedScreenFallback.invoke(instruction, blockedReason)
                        if (handledLocally) {
                            onStatus(AgentStatus.done("Handled offline (protected screen)"))
                            return@launch
                        }
                    }
                    val loadingHint = ScreenLoadingDetector.isLoadingOrFetching(observation)
                    if (loadingHint != null && observation.privacyBlockedReason == null) {
                        var elapsed = 0L
                        var latest = observation
                        while (elapsed < 8_000L) {
                            onStatus(AgentStatus(AgentPhase.THINKING, "Waiting for website…", loadingHint.take(40)))
                            delay(750L)
                            elapsed += 750L
                            val polled = phone.observe(includeImage = false)
                            latest = polled
                            if (ScreenLoadingDetector.isLoadingOrFetching(polled) == null ||
                                ScreenLoadingDetector.hasMeaningfulChange(observation, polled)
                            ) {
                                val burst = phone.captureBurstImages(count = 3, intervalMs = 160L)
                                val burstBytes = burst.lastOrNull()
                                observation = if (burstBytes != null) {
                                    phone.observe(includeImage = false).copy(jpegBytes = burstBytes)
                                } else {
                                    phone.observe(includeImage = true)
                                }
                                break
                            }
                        }
                        if (ScreenLoadingDetector.isLoadingOrFetching(latest) != null && observation === latest) {
                            observation = phone.observe(includeImage = true)
                        }
                    }
                    modelCalls++

                    val planned = mutableListOf<Action>()
                    model.actions(
                        ModelRequest(
                            instruction = instruction,
                            observation = observation,
                            history = history.toList(),
                            sentenceUnfinished = unfinished,
                        )
                    ).collect { event ->
                        if (event is ModelEvent.ActionEmitted) {
                            planned += event.action
                        }
                    }

                    if (planned.isEmpty()) {
                        if (!unfinished && actionsTaken > 0 && workVerifier != null && postWorkChecks < 2) {
                            postWorkChecks++
                            onStatus(AgentStatus(AgentPhase.THINKING, "Checking work photo…", instruction.take(40)))
                            when (val outcome = workVerifier.invoke(instruction)) {
                                is WorkCompletionVerifier.Outcome.NeedsNextStep -> {
                                    if (postWorkContinuations < 1) {
                                        postWorkContinuations++
                                        history += CompletedStep(
                                            action = Action.Wait(0.0),
                                            target = "Photo check (${outcome.modelUsed})",
                                            outcome = "what should I do next for $instruction -> ${outcome.nextStep}",
                                        )
                                        continue
                                    }
                                    val honest = "Not done yet: ${outcome.summary} Next: ${outcome.nextStep}"
                                    onUtterance("Photo check (${outcome.modelUsed}): ${outcome.summary} Next: ${outcome.nextStep}")
                                    onStatus(AgentStatus.failed("Not Done", honest.take(48)))
                                    break
                                }
                                is WorkCompletionVerifier.Outcome.VerifiedComplete -> {
                                    onUtterance("Verified (${outcome.modelUsed}): ${outcome.summary}")
                                }
                                is WorkCompletionVerifier.Outcome.Failed -> {
                                    onUtterance("Work check failed: ${outcome.errorMessage}")
                                }
                                is WorkCompletionVerifier.Outcome.Skipped -> Unit
                            }
                        }
                        onStatus(AgentStatus.done("Nothing to do"))
                        break
                    }

                    val passiveOnly = planned.all { it is Action.Say || it is Action.Done || it is Action.Wait }
                    val deflectingSay = if (passiveOnly) {
                        planned.filterIsInstance<Action.Say>().firstOrNull {
                            GeminiLiveSessionRunner.shouldNudgeInstructionalDeflection(
                                assistantReply = it.text,
                                executedTools = emptyList(),
                                lastToolBlockedOrDeclined = false,
                            )
                        }
                    } else {
                        null
                    }
                    if (!unfinished && deflectingSay != null && instructionalNudges < 1) {
                        instructionalNudges++
                        history += CompletedStep(
                            action = deflectingSay,
                            target = "Blocked verbal instruction",
                            outcome = "blocked: Do NOT tell the user what to tap or open. Emit tap/scroll/type actions yourself now.",
                        )
                        continue
                    }

                    var finished = false
                    var continueWithVerifierStep = false
                    var i = 0
                    while (i < planned.size) {
                        val action = planned[i]

                        if (action is Action.Confirm) {
                            pendingConfirm = action.what.ifEmpty { "Perform risky action" }
                            i++
                            continue
                        }
                        if (action is Action.Say) {
                            saidInTask = true
                            onStatus(AgentStatus.acting(action, action.text))
                            onUtterance("Stardive [${model.name}]: ${action.text}")
                            ttsSpeaker?.speak(action.text)
                            delay(900L)
                            i++
                            continue
                        }
                        if (action is Action.Done) {
                            var verificationIncomplete: String? = null
                            val shouldCheckDone = !unfinished &&
                                workVerifier != null &&
                                postWorkChecks < 2 &&
                                (actionsTaken > 0 || GeminiLiveSessionRunner.claimsWorkDone(action.summary))
                            if (shouldCheckDone) {
                                postWorkChecks++
                                onStatus(AgentStatus(AgentPhase.THINKING, "Checking work photo…", instruction.take(40)))
                                when (val outcome = workVerifier.invoke(instruction)) {
                                    is WorkCompletionVerifier.Outcome.NeedsNextStep -> {
                                        if (postWorkContinuations < 1) {
                                            postWorkContinuations++
                                            history += CompletedStep(
                                                action = Action.Wait(0.0),
                                                target = "Photo check (${outcome.modelUsed})",
                                                outcome = "what should I do next for $instruction -> ${outcome.nextStep}",
                                            )
                                            continueWithVerifierStep = true
                                            break
                                        }
                                        verificationIncomplete = "Not done yet: ${outcome.summary} Next: ${outcome.nextStep}"
                                        onUtterance("Photo check (${outcome.modelUsed}): ${outcome.summary} Next: ${outcome.nextStep}")
                                    }
                                    is WorkCompletionVerifier.Outcome.VerifiedComplete -> {
                                        onUtterance("Verified (${outcome.modelUsed}): ${outcome.summary}")
                                    }
                                    is WorkCompletionVerifier.Outcome.Failed -> {
                                        onUtterance("Work check failed: ${outcome.errorMessage}")
                                    }
                                    is WorkCompletionVerifier.Outcome.Skipped -> Unit
                                }
                            }
                            if (verificationIncomplete != null) {
                                onUtterance("Stardive [${model.name}]: $verificationIncomplete")
                                onStatus(AgentStatus.failed("Not Done", verificationIncomplete.take(48)))
                            } else {
                                if (!unfinished && !saidInTask && action.summary.isNotBlank()) {
                                    onUtterance("Stardive [${model.name}]: ${action.summary}")
                                }
                                onStatus(AgentStatus.done(action.summary.ifEmpty { instruction }))
                            }
                            finished = true
                            break
                        }

                        // During unfinished early-start, execute only safe non-typing steps.
                        if (unfinished && (action is Action.Type || action is Action.Enter ||
                                RiskGate.risk(action, observation) != null || pendingConfirm != null)
                        ) {
                            finished = true
                            break
                        }

                        val riskReason = pendingConfirm
                            ?: RiskGate.risk(action, observation)
                            ?: if (action is Action.Type) {
                                val target = action.element?.let { observation.element(it) }
                                RiskGate.typingRisk(action.text, target, observation, instruction)
                            } else {
                                null
                            }
                        pendingConfirm = null
                        if (riskReason != null && config.confirmationSeconds > 0) {
                            if (onConfirmRisk != null) {
                                onStatus(AgentStatus(AgentPhase.CONFIRMING, "Confirm Action", riskReason))
                                val approved = onConfirmRisk.invoke(riskReason)
                                if (!approved) {
                                    onStatus(AgentStatus.halted("Cancelled", riskReason))
                                    finished = true
                                    break
                                }
                            } else {
                                for (sec in config.confirmationSeconds downTo 1) {
                                    onStatus(AgentStatus.confirming(riskReason, sec))
                                    delay(1000L)
                                }
                            }
                        }

                        // Recheck screen age before tapping stale snapshots.
                        var obsForAction = observation
                        if (action.isTap && (System.currentTimeMillis() - observation.capturedAtMs) >= config.staleScreenMs) {
                            obsForAction = phone.observe(includeImage = action is Action.TapPoint)
                        }

                        if (action.isTap) {
                            val grounding = TapGroundingGuard.validateTap(
                                action = action,
                                observation = obsForAction,
                                hasObservedScreen = true,
                                userUtterance = instruction,
                            )
                            if (grounding is TapGroundingGuard.ValidationResult.Blocked) {
                                recordNeuralAction(
                                    action = action,
                                    obs = obsForAction,
                                    command = instruction,
                                    succeeded = false,
                                    screenChanged = false,
                                    errorDetected = true,
                                    repeatedFailures = repeatedNoChangeCount + 1,
                                )
                                onStatus(AgentStatus.failed("Target not found", grounding.reason))
                                onUtterance("Stardive: ${grounding.reason}")
                                finished = true
                                break
                            }
                        }

                        // Group consecutive safe taps (e.g. keypad digits) into one dispatch.
                        if (action.isTap && riskReason == null) {
                            val tapGroup = mutableListOf(action)
                            var j = i + 1
                            while (j < planned.size && tapGroup.size < 8) {
                                val next = planned[j]
                                if (next.isTap &&
                                    RiskGate.risk(next, obsForAction) == null &&
                                    TapGroundingGuard.validateTap(
                                        action = next,
                                        observation = obsForAction,
                                        hasObservedScreen = true,
                                        userUtterance = instruction,
                                    ) is TapGroundingGuard.ValidationResult.Allowed
                                ) {
                                    tapGroup += next
                                    j++
                                } else {
                                    break
                                }
                            }

                            if (tapGroup.size > 1) {
                                onStatus(AgentStatus.acting(action, instruction))
                                try {
                                    phone.performTaps(tapGroup, obsForAction)
                                    tapGroup.forEach { tap ->
                                        recordTap(tap, obsForAction)
                                        recordNeuralAction(
                                            action = tap,
                                            obs = obsForAction,
                                            command = instruction,
                                            succeeded = true,
                                            screenChanged = true,
                                            errorDetected = false,
                                        )
                                        history += CompletedStep(
                                            action = tap,
                                            target = describeTarget(tap, obsForAction),
                                            outcome = "ok",
                                        )
                                        actionsTaken++
                                    }
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    recordNeuralAction(
                                        action = action,
                                        obs = obsForAction,
                                        command = instruction,
                                        succeeded = false,
                                        screenChanged = false,
                                        errorDetected = true,
                                    )
                                    throw e
                                }
                                i = j
                                continue
                            }
                        }

                        // Guard against repeating the same coordinate tap with no UI change.
                        if (action is Action.TapPoint) {
                            val prev = lastCoordinateTap
                            val sig = obsForAction.elements.hashCode()
                            val isKeyboard = obsForAction.targetOf(action)?.isKeypadOrKeyboard == true
                            if (!isKeyboard && prev != null &&
                                abs(prev.first - action.x) < 24 &&
                                abs(prev.second - action.y) < 24 &&
                                prev.third == sig
                            ) {
                                repeatedNoChangeCount++
                                if (repeatedNoChangeCount >= 2) {
                                    recordNeuralAction(
                                        action = action,
                                        obs = obsForAction,
                                        command = instruction,
                                        succeeded = false,
                                        screenChanged = false,
                                        errorDetected = true,
                                        repeatedFailures = repeatedNoChangeCount,
                                    )
                                    onStatus(AgentStatus.failed("Stopped", "Screen didn't change after repeated taps."))
                                    finished = true
                                    break
                                }
                            } else {
                                repeatedNoChangeCount = 0
                            }
                            lastCoordinateTap = Triple(action.x, action.y, sig)
                        } else {
                            repeatedNoChangeCount = 0
                        }

                        if (action is Action.Swipe &&
                            action.direction == SwipeDirection.DOWN &&
                            ScrollNavigationGuard.shouldBlockSwipeDownAsAccidentalReload(obsForAction, instruction)
                        ) {
                            recordNeuralAction(
                                action = action,
                                obs = obsForAction,
                                command = instruction,
                                succeeded = false,
                                screenChanged = false,
                                errorDetected = true,
                            )
                            history += CompletedStep(
                                action = action,
                                target = "",
                                outcome = "blocked: swipe down at top of page triggers Pull-to-Refresh reload. Use scroll down instead.",
                            )
                            break
                        }

                        onStatus(AgentStatus.acting(action, instruction))
                        if (action is Action.Wait) {
                            delay((action.seconds * 1000.0).toLong().coerceIn(0L, 5000L))
                        } else {
                            try {
                                phone.perform(action, obsForAction)
                                recordNeuralAction(
                                    action = action,
                                    obs = obsForAction,
                                    command = instruction,
                                    succeeded = true,
                                    screenChanged = repeatedNoChangeCount == 0,
                                    errorDetected = false,
                                )
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                recordNeuralAction(
                                    action = action,
                                    obs = obsForAction,
                                    command = instruction,
                                    succeeded = false,
                                    screenChanged = false,
                                    errorDetected = true,
                                    repeatedFailures = repeatedNoChangeCount + 1,
                                )
                                throw e
                            }
                        }

                        if (action.isTap) recordTap(action, obsForAction)
                        history += CompletedStep(
                            action = action,
                            target = describeTarget(action, obsForAction),
                            outcome = "ok",
                        )
                        actionsTaken++
                        i++

                        // After navigation actions, observe fresh screen before continuing.
                        if (action is Action.Open || action is Action.Home || action is Action.Back || action is Action.Swipe || action is Action.Scroll) {
                            delay(350L)
                            break
                        }
                    }

                    if (continueWithVerifierStep) {
                        delay(280L)
                        continue
                    }
                    if (finished) break
                    delay(280L)
                }

                if (actionsTaken >= config.maxActions || modelCalls >= config.maxModelCalls) {
                    onStatus(AgentStatus.failed("Step Limit", "Reached max steps for this command."))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                onStatus(AgentStatus.failed("Error", describeError(e)))
            } finally {
                lastTaskEndedMs = System.currentTimeMillis()
                scope.launch {
                    delay(config.outcomePauseMs)
                    if (currentTask?.isActive != true) {
                        onStatus(AgentStatus.Listening)
                    }
                }
            }
        }
    }

    private fun recordTap(action: Action, obs: Observation) {
        val (x, y) = obs.pointOf(action) ?: (0.0 to 0.0)
        val ageMs = (System.currentTimeMillis() - obs.capturedAtMs).coerceAtLeast(0L)
        val target = describeTarget(action, obs).ifEmpty { "point" }
        val entry = "$target  (${x.roundToInt()}, ${y.roundToInt()})  ·  ${"%.1f".format(ageMs / 1000.0)}s"
        onTapRecorded(entry)
    }

    private fun describeTarget(action: Action, obs: Observation): String {
        val el = obs.targetOf(action) ?: return ""
        return el.label.ifEmpty { el.identifier }.take(40)
    }

    private fun recordNeuralAction(
        action: Action,
        obs: Observation?,
        command: String,
        succeeded: Boolean,
        screenChanged: Boolean,
        errorDetected: Boolean,
        repeatedFailures: Int = 0,
    ) {
        val learner = stepLearner ?: return
        if (!action.touchesPhone || action is Action.Wait) return
        val toolName = when (action) {
            is Action.Tap, is Action.TapPoint -> "tap"
            is Action.Type, Action.Enter -> "type_text"
            is Action.Scroll -> "scroll"
            is Action.Swipe -> "swipe"
            is Action.Open -> "open_app"
            Action.Back -> "back"
            Action.Home -> "home"
            is Action.DrawPath -> "draw_shape"
            else -> return
        }
        val targetKey = when (action) {
            is Action.Tap, is Action.TapPoint -> obs?.let { describeTarget(action, it) }.orEmpty().ifBlank { "tap" }
            is Action.Type -> action.text.take(24)
            is Action.Open -> action.app
            is Action.Scroll -> action.direction.wire
            is Action.Swipe -> action.direction.wire
            else -> toolName
        }
        learner.learnFromStep(
            toolName = toolName,
            targetKey = targetKey,
            beforeObs = obs,
            afterObs = null,
            command = command,
            succeeded = succeeded,
            screenChanged = screenChanged,
            errorDetected = errorDetected,
            repeatedFailures = repeatedFailures,
        )
    }

    private fun describeError(error: Throwable): String {
        val text = error.localizedMessage ?: error::class.simpleName ?: "Unknown error"
        val line = text.lineSequence().firstOrNull().orEmpty().ifEmpty { "Unknown error" }
        return if (line.length > 120) line.take(119) + "…" else line
    }
}
