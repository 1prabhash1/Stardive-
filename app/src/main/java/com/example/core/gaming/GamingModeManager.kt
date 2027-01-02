package com.example.core.gaming

import android.content.Context
import com.example.core.execution.TaskCoordinator
import com.example.core.execution.VoiceController
import com.example.core.execution.VoiceEvent
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.vision.wavy.GrayscaleSurface
import com.example.service.StardiveAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Central Gaming Mode + Advanced AI Touch Controller manager integrating:
 * - [FastResponseEngine] (3-level low-latency command parser)
 * - [CoordinateMappingEngine] (rotation/scaling/window-safe mapping)
 * - [TouchGestureController] (long press, double tap, 3-finger screenshot, 2-finger pinch zoom)
 * - [GameScreenPerceptionEngine] (lightweight cached HUD/change detection)
 * - [GamingVerificationController] (action-appropriate verification before voice response)
 * - Existing [TaskCoordinator] / [VoiceController] / [StardiveAccessibilityService]
 *
 * Strictly zero interference with normal phone operation when Gaming Mode is disabled.
 * Level 1 & Level 2 commands work identically in BOTH Online and Offline modes with zero cloud latency.
 */
class GamingModeManager(
    private val context: Context? = null,
    val coordinateMapper: CoordinateMappingEngine = CoordinateMappingEngine(),
    val perceptionEngine: GameScreenPerceptionEngine = GameScreenPerceptionEngine(),
    val fastParser: FastResponseEngine = FastResponseEngine(),
    val verifier: GamingVerificationController = GamingVerificationController(),
    private val backendProvider: () -> TouchGestureBackend? = {
        StardiveAccessibilityService.instance.value?.asTouchGestureBackend()
    },
    private val phoneProvider: () -> PhoneControl? = {
        StardiveAccessibilityService.instance.value
    },
    private val voiceControllerProvider: () -> VoiceController? = {
        context?.let { TaskCoordinator.shared(it).voiceController }
    },
) {
    val touchController: TouchGestureController = TouchGestureController(
        coordinateMapper = coordinateMapper,
        backendProvider = backendProvider,
    )

    private val _state = MutableStateFlow(GamingModeState())
    val state: StateFlow<GamingModeState> = _state.asStateFlow()

    @Volatile
    private var lastCapturedScreenshotBytes: ByteArray? = null

    private var cumulativeLatencyMs: Long = 0L

    data class GamingCommandOutcome(
        val handled: Boolean,
        val level: ProcessingLevel,
        val succeeded: Boolean,
        val spokenMessage: String,
        val gestureResult: GestureDispatchResult? = null,
        val verification: GamingVerificationResult? = null,
        val screenshotBytes: ByteArray? = null,
    )

    fun isEnabled(): Boolean = _state.value.enabled

    fun lastCapturedScreenshot(): ByteArray? = lastCapturedScreenshotBytes

    fun setShortConfirmationsEnabled(enabled: Boolean) {
        _state.update { it.copy(shortConfirmationsEnabled = enabled) }
    }

    fun updateVoiceListening(listening: Boolean) {
        _state.update { it.copy(voiceListening = listening) }
    }

    fun refreshStatus(activePackageOverride: String? = null) {
        val phone = phoneProvider()
        val ready = touchController.isReady()
        val note = touchController.statusNote()
        _state.update { cur ->
            val pkg = activePackageOverride?.takeIf { it.isNotBlank() } ?: cur.activePackage
            cur.copy(
                activePackage = pkg,
                activeGameLabel = friendlyAppLabel(pkg),
                touchControllerReady = ready,
                touchControllerNote = note,
                screenPerceptionReady = phone != null,
            )
        }
    }

    fun startGamingMode(
        activePackage: String = "",
        gameHint: String = "",
        autoDetected: Boolean = false,
        silent: Boolean = false,
    ): GamingCommandOutcome {
        val resolvedPkg = activePackage.ifBlank {
            perceptionEngine.currentSnapshot()?.packageName.orEmpty()
        }
        val label = gameHint.ifBlank { friendlyAppLabel(resolvedPkg) }.ifBlank { "Active game" }
        _state.update {
            it.copy(
                enabled = true,
                activePackage = resolvedPkg,
                activeGameLabel = label,
                touchControllerReady = touchController.isReady(),
                touchControllerNote = touchController.statusNote(),
                screenPerceptionReady = phoneProvider() != null,
                currentTask = if (autoDetected) "" else "Monitoring $label",
                autoDetected = autoDetected,
                lastError = null,
            )
        }
        val msg = if (autoDetected) "Detected $label." else "Gaming Mode on for $label."
        if (!silent) speakShort(msg, taskId = "gaming_mode_on", verified = true)
        return GamingCommandOutcome(
            handled = true,
            level = ProcessingLevel.LEVEL_1_IMMEDIATE,
            succeeded = true,
            spokenMessage = msg,
        )
    }

    /**
     * Automatically inspects the active screen/package and silently turns Gaming Mode ON
     * when a game is detected (or OFF if the user switched away from a game).
     */
    suspend fun detectAndAutoSync(
        observationOverride: Observation? = null,
        explicitUserRequest: Boolean = false,
    ): GameDetectionResult {
        val obs = observationOverride ?: runCatching { phoneProvider()?.observe(includeImage = false) }.getOrNull()
        val snap = perceptionEngine.analyze(obs, screenRevision = phoneProvider()?.screenRevision() ?: 0L)
        val detection = GameAutoDetector.detect(
            context = context,
            observation = obs,
            snapshot = snap,
            explicitUserRequestedGame = explicitUserRequest,
        )
        if (detection.isGame) {
            startGamingMode(
                activePackage = detection.packageName,
                gameHint = detection.gameLabel,
                autoDetected = true,
                silent = true,
            )
        } else if (_state.value.autoDetected && _state.value.currentTask.isBlank()) {
            perceptionEngine.clearCache()
            _state.update { it.copy(enabled = false, autoDetected = false, activePackage = "", activeGameLabel = "") }
        }
        return detection
    }

    /**
     * Autonomous Observe -> Understand -> Act -> Verify -> Repeat loop that plays the game
     * present on screen until [GameAutoDetector] or [planner] confirms completion, the task
     * is cancelled, the screen is protected, or repeated failures indicate it is stuck.
     */
    suspend fun solveGameOnScreen(
        goal: String,
        planner: GamePlayPlanner,
        maxSteps: Int = DEFAULT_MAX_AUTOPLAY_STEPS,
        includeImages: Boolean = true,
        isCancelled: () -> Boolean = { false },
    ): GamingCommandOutcome {
        val cmdStartMs = System.currentTimeMillis()
        val initialObs = runCatching { phoneProvider()?.observe(includeImage = includeImages) }.getOrNull()
        if (initialObs?.privacyBlockedReason != null || backendProvider()?.isProtectedScreen() == true) {
            val reason = "Cannot play this game automatically because the screen is protected."
            speakShort(reason, taskId = "gaming_autoplay_blocked", verified = false)
            return GamingCommandOutcome(
                handled = true,
                level = ProcessingLevel.LEVEL_3_REASONING,
                succeeded = false,
                spokenMessage = reason,
            )
        }

        val detection = detectAndAutoSync(observationOverride = initialObs, explicitUserRequest = true)
        val history = mutableListOf<String>()
        var lastFailedSignature = ""
        var repeatedFailures = 0
        var completedSummary: String? = null
        var stoppedReason: String? = null
        var stepsDone = 0
        var lastDispatch: GestureDispatchResult? = null
        var lastVerification: GamingVerificationResult? = null

        _state.update {
            it.copy(
                currentTask = "Solving ${detection.gameLabel}",
                autoPlayStepsCompleted = 0,
                lastError = null,
            )
        }

        for (stepIdx in 0 until maxSteps.coerceIn(1, 60)) {
            if (isCancelled()) {
                stoppedReason = "Stopped playing ${detection.gameLabel}."
                break
            }
            val obs = if (stepIdx == 0 && initialObs != null) {
                initialObs
            } else {
                runCatching { phoneProvider()?.observe(includeImage = includeImages) }.getOrNull()
            }
            if (obs?.privacyBlockedReason != null || backendProvider()?.isProtectedScreen() == true) {
                stoppedReason = "Stopped because a protected screen appeared."
                break
            }
            val snap = perceptionEngine.analyze(obs, screenRevision = phoneProvider()?.screenRevision() ?: 0L, forceRefresh = stepIdx > 0)
            val stepDetection = GameAutoDetector.detect(
                context = context,
                observation = obs,
                snapshot = snap,
                explicitUserRequestedGame = true,
            )
            if (stepDetection.gameCompleted && stepIdx > 0) {
                completedSummary = "Completed ${stepDetection.gameLabel} in $stepsDone steps."
                break
            }

            val next = planner.decideNextStep(
                goal = goal,
                observation = obs,
                snapshot = snap,
                detection = stepDetection,
                history = history.toList(),
                stepIndex = stepIdx,
            )
            when (next) {
                is GameAutoPlayStep.Completed -> {
                    completedSummary = next.summary.ifBlank { "Completed ${stepDetection.gameLabel} in $stepsDone steps." }
                    break
                }
                is GameAutoPlayStep.NeedHelp -> {
                    stoppedReason = next.reason.ifBlank { "Could not complete ${stepDetection.gameLabel}." }
                    break
                }
                is GameAutoPlayStep.WaitForAnimation -> {
                    history += "Step ${stepIdx + 1}: wait ${next.delayMs}ms${if (next.reasoning.isNotBlank()) " (${next.reasoning})" else ""}"
                    kotlinx.coroutines.delay(next.delayMs.coerceIn(50L, 3_000L))
                }
                is GameAutoPlayStep.ExecuteGesture -> {
                    val geom = resolveGeometry()
                    val beforeRev = phoneProvider()?.screenRevision() ?: 0L
                    val dispatch = touchController.execute(next.spec, geom)
                    val afterRev = phoneProvider()?.screenRevision() ?: 0L
                    val screenChanged = afterRev != beforeRev && beforeRev > 0L
                    val verification = verifier.verify(next.spec, dispatch, screenChanged = screenChanged)
                    lastDispatch = dispatch
                    lastVerification = verification
                    val desc = "${next.spec.type.label}${if (next.spec.targetLabel.isNotBlank()) " '${next.spec.targetLabel}'" else ""}"
                    if (verification.verified) {
                        stepsDone++
                        repeatedFailures = 0
                        lastFailedSignature = ""
                        history += "Step ${stepIdx + 1}: $desc -> OK"
                        _state.update {
                            it.copy(
                                autoPlayStepsCompleted = stepsDone,
                                lastCompletedAction = desc,
                            )
                        }
                    } else {
                        val sig = "${next.spec.type.name}:${next.spec.target.x.toInt() / 20}:${next.spec.target.y.toInt() / 20}"
                        if (sig == lastFailedSignature) repeatedFailures++ else {
                            lastFailedSignature = sig
                            repeatedFailures = 1
                        }
                        history += "Step ${stepIdx + 1}: $desc -> failed (${verification.reason})"
                        if (repeatedFailures >= MAX_REPEATED_FAILURES) {
                            stoppedReason = "Stopped after $repeatedFailures repeated failed moves on $desc."
                            break
                        }
                    }
                }
            }
        }

        val elapsed = (System.currentTimeMillis() - cmdStartMs).coerceAtLeast(0L)
        val ok = completedSummary != null
        val finalMessage = completedSummary
            ?: stoppedReason
            ?: "Reached step limit after $stepsDone moves in ${detection.gameLabel}."

        _state.update {
            it.copy(
                currentTask = "",
                lastCompletedAction = if (ok) "Solved (${elapsed}ms)" else it.lastCompletedAction,
                lastVerificationOk = ok,
                lastError = if (ok) null else finalMessage,
            )
        }
        speakShort(finalMessage, taskId = "gaming_autoplay_done_${System.currentTimeMillis() / 1000}", verified = ok)
        return GamingCommandOutcome(
            handled = true,
            level = ProcessingLevel.LEVEL_3_REASONING,
            succeeded = ok,
            spokenMessage = finalMessage,
            gestureResult = lastDispatch,
            verification = lastVerification,
        )
    }

    fun stopGamingMode(): GamingCommandOutcome {
        perceptionEngine.clearCache()
        _state.update {
            it.copy(
                enabled = false,
                currentTask = "",
                lastError = null,
            )
        }
        val msg = "Gaming Mode off."
        speakShort(msg, taskId = "gaming_mode_off", verified = true)
        return GamingCommandOutcome(
            handled = true,
            level = ProcessingLevel.LEVEL_1_IMMEDIATE,
            succeeded = true,
            spokenMessage = msg,
        )
    }

    /**
     * Main entry point shared by Online mode, Offline mode, and voice/text input.
     * Returns `handled = false` when the command belongs to Level 3 (full AI planner)
     * or normal phone mode so existing behavior stays 100% untouched.
     */
    suspend fun handleCommand(
        rawText: String,
        isOffline: Boolean = false,
    ): GamingCommandOutcome {
        val cmdStartMs = System.currentTimeMillis()
        val parsed = fastParser.parse(rawText, gamingModeActive = _state.value.enabled)
        return when (parsed) {
            is ParsedGamingCommand.ToggleGamingMode -> {
                if (parsed.enable) {
                    val obsPkg = runCatching { phoneProvider()?.observe(includeImage = false)?.appPackage }.getOrNull().orEmpty()
                    startGamingMode(activePackage = obsPkg, gameHint = parsed.gameHint)
                } else {
                    stopGamingMode()
                }
            }

            is ParsedGamingCommand.SingleGesture -> {
                executeSingleParsedGesture(parsed, cmdStartMs, isOffline)
            }

            is ParsedGamingCommand.GestureSequence -> {
                executeSequence(parsed, cmdStartMs, isOffline)
            }

            is ParsedGamingCommand.PerceptionQuery -> {
                val obs = runCatching { phoneProvider()?.observe(includeImage = false) }.getOrNull()
                val snap = perceptionEngine.analyze(
                    observation = obs,
                    screenRevision = phoneProvider()?.screenRevision() ?: 0L,
                )
                val target = if (parsed.focus.isNotBlank()) snap.findTarget(parsed.focus) else null
                val msg = when {
                    target != null -> "${target.label} is at (${target.center.x.toInt()}, ${target.center.y.toInt()})."
                    snap.summary.isNotBlank() -> "On screen: ${snap.summary}."
                    else -> "Game screen active. Enable Accessibility or screenshot access for detailed HUD reading."
                }
                _state.update {
                    it.copy(
                        activePackage = snap.packageName.ifBlank { it.activePackage },
                        activeGameLabel = friendlyAppLabel(snap.packageName.ifBlank { it.activePackage }),
                        lastCompletedAction = "Inspected game screen",
                        metrics = it.metrics.copy(
                            estimatedPerceptionBytes = perceptionEngine.estimatedMemoryBytes(),
                        ),
                    )
                }
                speakShort(msg, taskId = "gaming_perception", verified = true)
                GamingCommandOutcome(
                    handled = true,
                    level = ProcessingLevel.LEVEL_2_PERCEPTION,
                    succeeded = true,
                    spokenMessage = msg,
                )
            }

            is ParsedGamingCommand.AutoPlayGame -> {
                // Auto-detect game and silently activate Gaming Mode, then let the active Online/Offline AI planner play it!
                detectAndAutoSync(explicitUserRequest = true)
                GamingCommandOutcome(
                    handled = false,
                    level = ProcessingLevel.LEVEL_3_REASONING,
                    succeeded = false,
                    spokenMessage = "",
                )
            }

            is ParsedGamingCommand.ComplexReasoning -> {
                // Delegate cleanly to existing Online or Offline AI planner without interfering.
                GamingCommandOutcome(
                    handled = false,
                    level = ProcessingLevel.LEVEL_3_REASONING,
                    succeeded = false,
                    spokenMessage = "",
                )
            }
        }
    }

    /** Direct structured gesture execution used by UI controls and the `gaming_gesture` tool. */
    suspend fun executeStructuredGesture(
        type: GestureType,
        normalizedX: Float = 0.5f,
        normalizedY: Float = 0.5f,
        holdDurationMs: Long = GestureSpec.DEFAULT_LONG_PRESS_MS,
        doubleTapIntervalMs: Long = GestureSpec.DEFAULT_DOUBLE_TAP_INTERVAL_MS,
        gestureDurationMs: Long = GestureSpec.DEFAULT_PINCH_DURATION_MS,
        zoomDistancePx: Float = GestureSpec.DEFAULT_ZOOM_DISTANCE_PX,
        targetLabel: String = "",
        requireScreenChange: Boolean = false,
        geometryOverride: DisplayGeometry? = null,
    ): GamingCommandOutcome {
        val cmdStartMs = System.currentTimeMillis()
        val geometry = geometryOverride ?: resolveGeometry()
        val target = coordinateMapper.mapNormalizedToTouch(TouchPoint(normalizedX, normalizedY), geometry)
        val spec = GestureSpec(
            type = type,
            target = target,
            holdDurationMs = holdDurationMs,
            doubleTapIntervalMs = doubleTapIntervalMs,
            gestureDurationMs = gestureDurationMs,
            zoomDistancePx = zoomDistancePx,
            targetLabel = targetLabel,
            requireScreenChange = requireScreenChange,
        )
        return executeAndVerify(spec, geometry, cmdStartMs)
    }

    private suspend fun executeSingleParsedGesture(
        parsed: ParsedGamingCommand.SingleGesture,
        cmdStartMs: Long,
        @Suppress("UNUSED_PARAMETER") isOffline: Boolean,
    ): GamingCommandOutcome {
        val geometry = resolveGeometry()
        val obs = if (parsed.targetHint.isNotBlank() && parsed.normalizedTarget == null) {
            runCatching { phoneProvider()?.observe(includeImage = false) }.getOrNull()
        } else {
            null
        }
        val target = resolveTargetPoint(parsed, obs, geometry)
        val spec = GestureSpec(
            type = parsed.type,
            target = target,
            holdDurationMs = parsed.durationMs ?: GestureSpec.DEFAULT_LONG_PRESS_MS,
            zoomDistancePx = parsed.zoomDistancePx ?: GestureSpec.DEFAULT_ZOOM_DISTANCE_PX,
            targetLabel = parsed.targetHint,
            requireScreenChange = parsed.type == GestureType.TAP && parsed.targetHint.isNotBlank(),
        )
        return executeAndVerify(spec, geometry, cmdStartMs)
    }

    /** Executes multi-step sequences (e.g., "Open the map, zoom in, and take a screenshot") with per-step verification. */
    private suspend fun executeSequence(
        seq: ParsedGamingCommand.GestureSequence,
        cmdStartMs: Long,
        isOffline: Boolean,
    ): GamingCommandOutcome {
        val results = mutableListOf<String>()
        var allOk = true
        var lastShot: ByteArray? = null
        var lastDispatch: GestureDispatchResult? = null
        var lastVerif: GamingVerificationResult? = null

        _state.update { it.copy(currentTask = seq.rawText.take(60)) }
        for ((idx, step) in seq.steps.withIndex()) {
            val outcome = executeSingleParsedGesture(step, cmdStartMs, isOffline)
            lastDispatch = outcome.gestureResult
            lastVerif = outcome.verification
            if (outcome.screenshotBytes != null) lastShot = outcome.screenshotBytes
            val stepLabel = step.targetHint.ifBlank { step.type.label }
            if (outcome.succeeded) {
                results += "$stepLabel OK"
            } else {
                allOk = false
                results += "$stepLabel failed (${outcome.verification?.reason ?: outcome.spokenMessage})"
                // Stop sequence honestly when a prerequisite step fails (e.g. map failed to open).
                if (idx < seq.steps.lastIndex && step.type == GestureType.TAP) break
            }
        }
        val summary = if (allOk) {
            "Completed: ${results.joinToString(", ")}."
        } else {
            "Partial sequence: ${results.joinToString(", ")}."
        }
        speakShort(summary, taskId = "gaming_seq_${seq.steps.size}", verified = true)
        return GamingCommandOutcome(
            handled = true,
            level = ProcessingLevel.LEVEL_1_IMMEDIATE,
            succeeded = allOk,
            spokenMessage = summary,
            gestureResult = lastDispatch,
            verification = lastVerif,
            screenshotBytes = lastShot,
        )
    }

    private suspend fun executeAndVerify(
        spec: GestureSpec,
        geometry: DisplayGeometry,
        cmdStartMs: Long,
    ): GamingCommandOutcome {
        _state.update {
            it.copy(
                currentTask = "${spec.type.label}${if (spec.targetLabel.isNotBlank()) " · ${spec.targetLabel}" else ""}",
                lastGestureType = spec.type,
                lastError = null,
            )
        }

        val beforeRev = phoneProvider()?.screenRevision() ?: 0L
        val dispatch = touchController.execute(spec, geometry)
        val afterRev = phoneProvider()?.screenRevision() ?: 0L
        val screenChanged = afterRev != beforeRev && beforeRev > 0L

        if (dispatch.screenshotBytes != null && dispatch.screenshotBytes.isNotEmpty()) {
            lastCapturedScreenshotBytes = dispatch.screenshotBytes
        }

        val verification = verifier.verify(spec, dispatch, screenChanged = screenChanged)
        val totalLatency = (System.currentTimeMillis() - cmdStartMs).coerceAtLeast(0L)
        cumulativeLatencyMs += totalLatency

        _state.update { cur ->
            val newTotal = cur.metrics.totalGestures + 1
            val newVerified = cur.metrics.verifiedGestures + if (verification.verified) 1 else 0
            val newFailed = cur.metrics.failedGestures + if (!verification.verified) 1 else 0
            val newShots = cur.metrics.screenshotsCaptured + if (dispatch.screenshotCaptured && verification.verified) 1 else 0
            cur.copy(
                touchControllerReady = touchController.isReady(),
                touchControllerNote = touchController.statusNote(),
                currentTask = "",
                lastCompletedAction = if (verification.verified) "${spec.type.label} (${totalLatency}ms)" else "",
                lastVerificationOk = verification.verified,
                lastError = if (verification.verified) null else verification.reason,
                metrics = cur.metrics.copy(
                    lastCommandToActionMs = totalLatency,
                    averageCommandToActionMs = cumulativeLatencyMs / newTotal,
                    totalGestures = newTotal,
                    verifiedGestures = newVerified,
                    failedGestures = newFailed,
                    screenshotsCaptured = newShots,
                    estimatedPerceptionBytes = perceptionEngine.estimatedMemoryBytes(),
                ),
            )
        }

        // Only announce concise success AFTER verification passed!
        val spoken = if (verification.verified) {
            shortSuccessAnnouncement(spec.type)
        } else {
            verification.reason
        }
        speakShort(spoken, taskId = "gaming_${spec.type.name}_${System.currentTimeMillis() / 1000}", verified = verification.verified)

        return GamingCommandOutcome(
            handled = true,
            level = ProcessingLevel.LEVEL_1_IMMEDIATE,
            succeeded = verification.verified,
            spokenMessage = spoken,
            gestureResult = dispatch,
            verification = verification,
            screenshotBytes = dispatch.screenshotBytes,
        )
    }

    private fun resolveTargetPoint(
        parsed: ParsedGamingCommand.SingleGesture,
        obs: Observation?,
        geometry: DisplayGeometry,
    ): TouchPoint {
        parsed.normalizedTarget?.let { return coordinateMapper.mapNormalizedToTouch(it, geometry) }
        if (parsed.targetHint.isNotBlank()) {
            val snap = perceptionEngine.analyze(obs, screenRevision = phoneProvider()?.screenRevision() ?: 0L)
            snap.findTarget(parsed.targetHint)?.let { hud ->
                return coordinateMapper.clampToWindow(hud.center, geometry)
            }
            // Also check raw Accessibility labels directly if present.
            obs?.elements?.firstOrNull {
                it.label.contains(parsed.targetHint, ignoreCase = true)
            }?.let { el ->
                val rawCenter = TouchPoint((el.x + el.width * 0.5).toFloat(), (el.y + el.height * 0.5).toFloat())
                return coordinateMapper.clampToWindow(rawCenter, geometry)
            }
        }
        return coordinateMapper.mapNormalizedToTouch(TouchPoint(0.5f, 0.5f), geometry)
    }

    private fun resolveGeometry(): DisplayGeometry {
        val ctx = context
        return if (ctx != null) {
            coordinateMapper.readDisplayGeometry(ctx)
        } else {
            DisplayGeometry(1080, 1920)
        }
    }

    private fun shortSuccessAnnouncement(type: GestureType): String = when (type) {
        GestureType.TAP -> "Tapped."
        GestureType.DOUBLE_TAP -> "Double tapped."
        GestureType.LONG_PRESS -> "Long press done."
        GestureType.PINCH_ZOOM_IN -> "Zoomed in."
        GestureType.PINCH_ZOOM_OUT -> "Zoomed out."
        GestureType.THREE_FINGER_SCREENSHOT -> "Screenshot captured."
        GestureType.SWIPE -> "Swiped."
    }

    private fun speakShort(text: String, taskId: String, verified: Boolean) {
        if (!_state.value.shortConfirmationsEnabled) return
        val vc = voiceControllerProvider() ?: return
        if (verified) {
            vc.handleEvent(VoiceEvent.FinalVerifiedCompletion(taskId, text))
        } else {
            vc.handleEvent(VoiceEvent.BlockingError(taskId, text))
        }
    }

    private fun friendlyAppLabel(pkg: String): String {
        if (pkg.isBlank()) return ""
        return pkg.substringAfterLast('.')
            .replace('_', ' ')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }

    companion object {
        const val DEFAULT_MAX_AUTOPLAY_STEPS = 20
        private const val MAX_REPEATED_FAILURES = 3

        @Volatile
        private var sharedInstance: GamingModeManager? = null

        fun shared(context: Context): GamingModeManager {
            val appCtx = context.applicationContext
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: GamingModeManager(context = appCtx).also { sharedInstance = it }
            }
        }
    }
}
