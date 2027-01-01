package com.example.core.live

import com.example.core.agentloop.LocalCommand
import com.example.core.neural.StepLearningEngine
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.AgentStatus
import com.example.core.protocol.ExternalAssistantSettings
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.Observation
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenChangeEvent
import com.example.core.protocol.ScreenDrawingShape
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenHintBox
import com.example.core.protocol.ScreenProgressGuard
import com.example.core.safety.ScreenPrivacyGuard
import com.example.core.safety.VoiceConfirmationParser
import com.example.speech.EchoGuard
import com.example.speech.LiveAudioPlayer
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates Gemini Live WebSocket events, audio playback, barge-in interruption,
 * input/output transcriptions, tool execution, cancellation, and session resumption.
 */
class GeminiLiveSessionRunner(
    private val client: LiveTransport,
    private val audioPlayer: LiveAudioPlayer,
    private val phone: PhoneControl,
    private val scope: CoroutineScope,
    private val requireConfirmation: Boolean,
    private val onStatus: (AgentStatus) -> Unit,
    private val onInputTranscript: (text: String, finished: Boolean) -> Unit,
    private val onOutputTranscript: (text: String, finished: Boolean) -> Unit,
    private val onTapRecorded: (String) -> Unit,
    private val onConfirmRisk: suspend (reason: String) -> Boolean,
    private val onFatalError: (String) -> Unit,
    private val interactionModeProvider: () -> InteractionMode = { InteractionMode.ACT },
    private val canDrawHints: () -> Boolean = { true },
    private val onHintBoxes: (List<ScreenHintBox>) -> Unit = {},
    private val onHintSwipe: (Float, Float, Float, Float, String) -> Unit = { _, _, _, _, _ -> },
    private val onDrawShapes: (shapes: List<ScreenDrawingShape>, clearPrevious: Boolean, durationMs: Long) -> Boolean = { _, _, _ -> false },
    private val onClearDrawings: () -> Unit = {},
    private val resolveHintBox: (ScreenElement, Int, String) -> ScreenHintBox = { el, num, lbl ->
        ScreenHintBox(
            left = el.x.toFloat(),
            top = el.y.toFloat(),
            right = (el.x + el.width).toFloat(),
            bottom = (el.y + el.height).toFloat(),
            number = num,
            label = lbl.ifBlank { el.label.take(24) },
        )
    },
    private val onCreateTask: (suspend (JSONObject) -> JSONObject)? = null,
    private val onCustomTool: (suspend (name: String, args: JSONObject) -> JSONObject?)? = null,
    private val onEnterRest: (() -> Unit)? = null,
    private val onNotifyUser: ((title: String, body: String) -> Unit)? = null,
    private val isAwaitingConfirmation: () -> Boolean = { false },
    private val onVoiceConfirmation: (Boolean) -> Unit = {},
    private val workVerifier: (suspend (work: String) -> WorkCompletionVerifier.Outcome)? = null,
    private val stepLearner: StepLearningEngine? = null,
    private val externalAssistantSettingsProvider: (() -> ExternalAssistantSettings)? = null,
    private val onAskApiAssistant: (suspend (ApiAssistantRequest) -> ApiAssistantResult)? = null,
    private val screenChanges: StateFlow<ScreenChangeEvent>? = null,
    private val onProtectedScreenFallback: (suspend (instruction: String, reason: String) -> Boolean)? = null,
) {
    private var eventJob: Job? = null
    private var screenWatchJob: Job? = null
    private var screenHeartbeatJob: Job? = null
    private var commandContextJob: Job? = null
    private var selfCheckJob: Job? = null
    private val activeToolJobs = ConcurrentHashMap<String, Job>()
    @Volatile
    private var onTurnIdleCallback: ((String) -> Unit)? = null

    @Volatile
    private var lastObservation: Observation? = null

    @Volatile
    private var lastObsRevision: Long = 0L

    @Volatile
    private var lastSentFrameMs: Long = 0L

    @Volatile
    private var lastSentFrameSignature: String = ""

    @Volatile
    private var lastSentFrameSamples: IntArray? = null

    @Volatile
    private var lastSentPackage: String = ""

    @Volatile
    private var speechRefreshSentForTurn: Boolean = false

    private val captureCounter = AtomicLong(0L)

    private val inputCaptionBuffer = StringBuilder()
    private val outputCaptionBuffer = StringBuilder()
    private val turnAssistantReplyBuffer = StringBuilder()
    private val isConnected = AtomicBoolean(false)
    private val progressGuard = ScreenProgressGuard()

    @Volatile
    private var lastUserCommand: String = ""

    @Volatile
    private var toolCalledThisTurn: Boolean = false

    @Volatile
    private var stallNudgeSentForCurrentCommand: Boolean = false

    @Volatile
    private var lastOpenedBareBrowserOnly: Boolean = false

    @Volatile
    private var compoundNudgesForCurrentCommand: Int = 0

    @Volatile
    private var instructionalNudgesForCurrentCommand: Int = 0

    @Volatile
    private var selfChecksForCommand: Int = 0

    @Volatile
    private var lastToolBlockedOrDeclined: Boolean = false

    @Volatile
    private var lastApiModelUsedForCommand: String? = null

    @Volatile
    private var commandEpoch: Long = 0L

    @Volatile
    private var protectedFallbackTriggeredForCommand: Boolean = false

    private val executedToolsThisCommand = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val recentUserUtterances = java.util.Collections.synchronizedList(mutableListOf<String>())

    @Volatile
    private var scheduledGuard: ScheduledTaskGuard? = null

    private class ScheduledTaskGuard(
        val instruction: String,
        val requireToolCall: Boolean,
        val onFinished: (tools: List<String>, replyText: String, error: String?) -> Unit,
    ) {
        @Volatile var noToolNudges: Int = 0
        @Volatile var compoundNudges: Int = 0
        @Volatile var completed: Boolean = false
    }

    suspend fun start(config: LiveSetupConfig) {
        isConnected.set(false)
        commandContextJob?.cancel()
        commandContextJob = null
        selfCheckJob?.cancel()
        selfCheckJob = null
        commandEpoch++
        lastUserCommand = ""
        toolCalledThisTurn = false
        stallNudgeSentForCurrentCommand = false
        lastOpenedBareBrowserOnly = false
        compoundNudgesForCurrentCommand = 0
        instructionalNudgesForCurrentCommand = 0
        selfChecksForCommand = 0
        lastToolBlockedOrDeclined = false
        lastApiModelUsedForCommand = null
        executedToolsThisCommand.clear()
        recentUserUtterances.clear()
        turnAssistantReplyBuffer.clear()
        progressGuard.reset()
        lastObservation = null
        lastObsRevision = 0L
        lastSentFrameMs = 0L
        lastSentFrameSignature = ""
        lastSentFrameSamples = null
        lastSentPackage = ""
        speechRefreshSentForTurn = false
        stopScreenWatchers()
        eventJob?.cancel()
        eventJob = scope.launch(Dispatchers.IO) {
            client.events.collect { event ->
                handleEvent(event)
            }
        }
        try {
            client.connect(config)
            isConnected.set(true)
            audioPlayer.start(scope)
            startScreenWatchers()
        } catch (e: Throwable) {
            isConnected.set(false)
            stopScreenWatchers()
            eventJob?.cancel()
            eventJob = null
            audioPlayer.stop()
            client.close()
            throw e
        }
    }

    fun sendMicPcm(pcm16: ByteArray) {
        client.sendAudioChunk(pcm16, sampleRate = 16_000)
    }

    /** Returns true when a mic frame should be dropped to prevent speaker-to-mic echo loops. */
    fun shouldSuppressMic(micRms: Float, hasHardwareAec: Boolean): Boolean =
        !EchoGuard.shouldSendMicFrame(
            micRms = micRms,
            speakerActive = audioPlayer.isActivelySpeaking(),
            speakerRms = audioPlayer.recentOutputRms(),
            hasHardwareAec = hasHardwareAec,
        )

    fun setTurnIdleCallback(callback: (String) -> Unit) {
        onTurnIdleCallback = callback
    }

    fun setScheduledTaskCompletionGuard(
        instruction: String,
        requireToolCall: Boolean = true,
        onFinished: (tools: List<String>, replyText: String, error: String?) -> Unit,
    ) {
        scheduledGuard = ScheduledTaskGuard(
            instruction = instruction,
            requireToolCall = requireToolCall,
            onFinished = onFinished,
        )
    }

    fun clearScheduledTaskCompletionGuard() {
        scheduledGuard = null
    }

    fun sendText(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        if (isInternalNudge(clean)) {
            return client.sendText(clean)
        }
        val localCmd = LocalCommand.parse(clean)
        if (localCmd == LocalCommand.STOP || localCmd == LocalCommand.REST) {
            onNewUserCommand(clean, captureScreenshot = false)
            return client.sendText(clean)
        }
        onNewUserCommand(clean, captureScreenshot = false)
        if (!isConnected.get()) {
            return false
        }
        val epochSnapshot = commandEpoch
        commandContextJob?.cancel()
        commandContextJob = scope.launch(Dispatchers.IO) {
            try {
                val safeObs = captureSafeInitialObservation()
                if (!isConnected.get() || commandEpoch != epochSnapshot) return@launch
                if (safeObs != null) {
                    if (!toolCalledThisTurn || lastObservation == null) {
                        lastObservation = safeObs
                    }
                    val blocked = safeObs.privacyBlockedReason
                    if (blocked != null && onProtectedScreenFallback != null && !protectedFallbackTriggeredForCommand) {
                        protectedFallbackTriggeredForCommand = true
                        if (onProtectedScreenFallback.invoke(clean, blocked)) {
                            client.sendText(
                                "SYSTEM NOTE: Screen is protected ($blocked) and was handled locally on-device via Offline mode. Acknowledge briefly without asking for sensitive data."
                            )
                            return@launch
                        }
                    }
                    if (safeObs.privacyBlockedReason == null) {
                        safeObs.jpegBytes?.takeIf { it.isNotEmpty() }?.let { client.sendScreenImage(it) }
                    }
                    client.sendText(buildCommandWithScreenContext(clean, safeObs))
                } else {
                    client.sendText(clean)
                }
            } catch (_: CancellationException) {
                // Superseded by a newer command or stop.
            }
        }
        return true
    }

    private suspend fun captureSafeInitialObservation(): Observation? {
        val revBefore = phone.screenRevision()
        val raw = runCatching { phone.observe(includeImage = true) }.getOrNull() ?: return null
        val safe = ScreenPrivacyGuard.sanitizeObservation(raw, allowSensitiveApproved = false)
        lastObsRevision = maxOf(revBefore, phone.screenRevision())
        return safe
    }

    private fun startScreenWatchers() {
        stopScreenWatchers()
        // Immediately seed Gemini Live with the active screen the moment the session starts.
        scope.launch(Dispatchers.IO) {
            delay(180L)
            if (isConnected.get()) {
                captureAndPushFrameIfChanged(forceSend = true)
            }
        }
        val changesFlow = screenChanges
        if (changesFlow != null) {
            screenWatchJob = scope.launch(Dispatchers.IO) {
                var seenRev = changesFlow.value.revision
                changesFlow.collectLatest { ev ->
                    if (!isConnected.get()) return@collectLatest
                    if (ev.revision <= seenRev) return@collectLatest
                    seenRev = ev.revision
                    // The instant the foreground app changes, invalidate the stale observation so
                    // clicks/descriptions can never use the old app during the transition window.
                    if (ev.isWindowTransition && ev.packageName.isNotBlank() && lastSentPackage.isNotBlank() && ev.packageName != lastSentPackage) {
                        lastObservation = null
                    }
                    // Wait briefly for transition animations / WebView paints to settle before capturing.
                    delay(if (ev.isWindowTransition) WINDOW_SETTLE_DELAY_MS else CONTENT_SETTLE_DELAY_MS)
                    if (!isConnected.get()) return@collectLatest
                    captureAndPushFrameIfChanged(
                        forceSend = ev.isWindowTransition && ev.packageName != lastSentPackage,
                    )
                }
            }
        }
        // Lightweight fallback heartbeat for WebViews, videos, canvases & games that skip accessibility events.
        screenHeartbeatJob = scope.launch(Dispatchers.IO) {
            while (isActive && isConnected.get()) {
                delay(HEARTBEAT_POLL_INTERVAL_MS)
                if (!isConnected.get()) break
                if (activeToolJobs.isNotEmpty()) continue
                val sinceLastPush = System.currentTimeMillis() - lastSentFrameMs
                if (sinceLastPush < HEARTBEAT_MIN_GAP_MS) continue
                captureAndPushFrameIfChanged(forceSend = false)
            }
        }
    }

    private fun stopScreenWatchers() {
        screenWatchJob?.cancel()
        screenWatchJob = null
        screenHeartbeatJob?.cancel()
        screenHeartbeatJob = null
    }

    private suspend fun captureAndPushFrameIfChanged(forceSend: Boolean) {
        if (!isConnected.get()) return
        val mySeq = captureCounter.incrementAndGet()
        val revBefore = phone.screenRevision()
        val raw = runCatching { phone.observe(includeImage = true) }.getOrNull() ?: return
        if (!isConnected.get()) return
        // Drop out-of-order capture if a newer capture already started.
        if (mySeq < captureCounter.get()) return
        val safeObs = ScreenPrivacyGuard.sanitizeObservation(raw, allowSensitiveApproved = false)
        val revAfter = maxOf(revBefore, phone.screenRevision())
        lastObservation = safeObs
        lastObsRevision = revAfter

        if (safeObs.privacyBlockedReason != null) {
            // Clear visual dedup state so returning from a protected screen always pushes a fresh frame.
            lastSentFrameSignature = ""
            lastSentFrameSamples = null
            lastSentPackage = safeObs.appPackage
            return
        }

        val jpeg = safeObs.jpegBytes ?: return
        if (jpeg.isEmpty()) return
        val sig = buildFrameUiSignature(safeObs)
        val samples = sampleFrameLuma(jpeg)
        val visualChanged = hasSignificantVisualDelta(lastSentFrameSamples, samples)
        val uiChanged = sig != lastSentFrameSignature || safeObs.appPackage != lastSentPackage
        if (forceSend || uiChanged || visualChanged) {
            if (client.sendScreenImage(jpeg)) {
                lastSentFrameMs = System.currentTimeMillis()
                lastSentFrameSignature = sig
                lastSentFrameSamples = samples
                lastSentPackage = safeObs.appPackage
            }
        }
    }

    private fun buildFrameUiSignature(obs: Observation): String {
        val sample = obs.elements
            .take(30)
            .joinToString("|") { "${it.label.take(18)}@${it.x.toInt()},${it.y.toInt()}" }
        return "${obs.appPackage}#${obs.elements.size}#${obs.keyboardVisible}#$sample"
    }

    /** Samples a 16x9 luma grid from a JPEG frame so pixel-only screen changes (WebView/video/canvas) are detected cleanly. */
    private fun sampleFrameLuma(jpeg: ByteArray): IntArray? = runCatching {
        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts) ?: return null
        try {
            val cols = 16
            val rows = 9
            val out = IntArray(cols * rows)
            var idx = 0
            for (r in 0 until rows) {
                val y = ((r + 0.5f) * bmp.height / rows).toInt().coerceIn(0, bmp.height - 1)
                for (c in 0 until cols) {
                    val x = ((c + 0.5f) * bmp.width / cols).toInt().coerceIn(0, bmp.width - 1)
                    val p = bmp.getPixel(x, y)
                    val red = (p shr 16) and 0xFF
                    val green = (p shr 8) and 0xFF
                    val blue = p and 0xFF
                    out[idx++] = (red * 3 + green * 6 + blue) / 10
                }
            }
            out
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    private fun hasSignificantVisualDelta(prev: IntArray?, next: IntArray?): Boolean {
        if (next == null) return false
        if (prev == null || prev.size != next.size) return true
        var changedCells = 0
        var totalDiff = 0
        for (i in next.indices) {
            val d = kotlin.math.abs(prev[i] - next[i])
            totalDiff += d
            if (d >= 16) changedCells++
        }
        val avgDiff = totalDiff.toFloat() / next.size
        return avgDiff >= 4.5f || changedCells >= 8
    }

    private fun launchInitialScreenshotCapture(epochSnapshot: Long) {
        commandContextJob?.cancel()
        commandContextJob = scope.launch(Dispatchers.IO) {
            try {
                if (!isConnected.get() || commandEpoch != epochSnapshot) return@launch
                captureAndPushFrameIfChanged(forceSend = true)
            } catch (_: CancellationException) {
                // Superseded by a newer command or stop.
            }
        }
    }

    private fun isInternalNudge(text: String): Boolean =
        text.startsWith("SYSTEM CHECK:") ||
            text.startsWith("ACTION REQUIRED:") ||
            text.startsWith("CONTINUE REMAINING STEPS:") ||
            text.startsWith("SELF-CHECK:") || text.startsWith("POST-WORK PHOTO CHECK:")

    private fun onNewUserCommand(command: String, captureScreenshot: Boolean = true) {
        val clean = command.trim()
        if (clean.isEmpty() || isInternalNudge(clean)) return
        commandContextJob?.cancel()
        commandContextJob = null
        selfCheckJob?.cancel()
        selfCheckJob = null
        commandEpoch++
        lastUserCommand = clean
        synchronized(recentUserUtterances) {
            if (recentUserUtterances.lastOrNull() != clean) {
                recentUserUtterances.add(clean)
                while (recentUserUtterances.size > 20) {
                    recentUserUtterances.removeAt(0)
                }
            }
        }
        com.example.core.memory.AssistantContextJournal.recordUserCommand(null, clean)
        toolCalledThisTurn = false
        stallNudgeSentForCurrentCommand = false
        lastOpenedBareBrowserOnly = false
        compoundNudgesForCurrentCommand = 0
        instructionalNudgesForCurrentCommand = 0
        selfChecksForCommand = 0
        lastToolBlockedOrDeclined = false
        lastApiModelUsedForCommand = null
        protectedFallbackTriggeredForCommand = false
        executedToolsThisCommand.clear()
        turnAssistantReplyBuffer.clear()
        progressGuard.reset()
        val localCmd = LocalCommand.parse(clean)
        if (captureScreenshot && isConnected.get() && localCmd != LocalCommand.STOP && localCmd != LocalCommand.REST) {
            launchInitialScreenshotCapture(commandEpoch)
        }
    }

    fun activeResponderLabel(defaultModelName: String): String {
        val cleanDefault = defaultModelName.trim().ifBlank { "Gemini Live" }
        val apiModel = lastApiModelUsedForCommand?.trim()?.takeIf { it.isNotEmpty() }
        return if (apiModel != null && !apiModel.equals(cleanDefault, ignoreCase = true)) {
            "$cleanDefault · $apiModel"
        } else {
            cleanDefault
        }
    }

    fun sendVideoFrame(jpeg: ByteArray) {
        if (isConnected.get() && jpeg.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                runCatching { client.sendScreenImage(jpeg) }
            }
        }
    }

    fun cancelActiveTools() {
        commandContextJob?.cancel()
        commandContextJob = null
        selfCheckJob?.cancel()
        selfCheckJob = null
        commandEpoch++
        activeToolJobs.values.forEach { it.cancel() }
        activeToolJobs.clear()
        audioPlayer.interrupt()
        onStatus(AgentStatus.Listening)
    }

    fun stop() {
        isConnected.set(false)
        stopScreenWatchers()
        commandContextJob?.cancel()
        commandContextJob = null
        selfCheckJob?.cancel()
        selfCheckJob = null
        commandEpoch++
        activeToolJobs.values.forEach { it.cancel() }
        activeToolJobs.clear()
        eventJob?.cancel()
        eventJob = null
        audioPlayer.stop()
        client.close()
    }

    private fun handleEvent(event: LiveServerEvent) {
        when (event) {
            LiveServerEvent.SetupComplete -> {
                onStatus(AgentStatus.Listening)
            }

            is LiveServerEvent.AudioChunk -> {
                audioPlayer.enqueue(event.pcmBytes)
            }

            is LiveServerEvent.InputTranscription -> {
                if (event.text.isNotEmpty()) {
                    inputCaptionBuffer.append(event.text)
                    // Refresh the screen image as soon as the user starts speaking so Gemini Live
                    // is already looking at the NEW screen before the sentence even finishes.
                    if (!speechRefreshSentForTurn && isConnected.get()) {
                        speechRefreshSentForTurn = true
                        val revNow = phone.screenRevision()
                        if (revNow != lastObsRevision || System.currentTimeMillis() - lastSentFrameMs > 600L) {
                            scope.launch(Dispatchers.IO) {
                                captureAndPushFrameIfChanged(forceSend = true)
                            }
                        }
                    }
                }
                val currentText = inputCaptionBuffer.toString().trim()
                if (currentText.isNotEmpty() && isAwaitingConfirmation()) {
                    val decision = VoiceConfirmationParser.parse(currentText, isPartial = !event.finished)
                    if (decision != null) {
                        onInputTranscript(currentText, true)
                        inputCaptionBuffer.clear()
                        speechRefreshSentForTurn = false
                        onVoiceConfirmation(decision == VoiceConfirmationParser.Decision.ACCEPT)
                        return
                    }
                }
                if (event.text.isNotEmpty()) {
                    onInputTranscript(currentText, event.finished)
                } else if (event.finished && inputCaptionBuffer.isNotEmpty()) {
                    onInputTranscript(currentText, true)
                }
                if (event.finished) {
                    speechRefreshSentForTurn = false
                    val cmd = currentText
                    inputCaptionBuffer.clear()
                    if (cmd.isNotEmpty()) {
                        onNewUserCommand(cmd)
                        if (LocalCommand.parse(cmd) == LocalCommand.REST) {
                            onEnterRest?.invoke()
                            return
                        }
                    } else {
                        progressGuard.reset()
                    }
                }
            }

            is LiveServerEvent.OutputTranscription -> {
                if (event.text.isNotEmpty()) {
                    outputCaptionBuffer.append(event.text)
                    turnAssistantReplyBuffer.append(event.text)
                    onOutputTranscript(outputCaptionBuffer.toString().trim(), event.finished)
                } else if (event.finished && outputCaptionBuffer.isNotEmpty()) {
                    onOutputTranscript(outputCaptionBuffer.toString().trim(), true)
                }
                if (event.finished) {
                    outputCaptionBuffer.clear()
                }
            }

            is LiveServerEvent.OutputText -> {
                if (event.text.isNotBlank()) {
                    turnAssistantReplyBuffer.append(event.text)
                    onOutputTranscript(event.text.trim(), false)
                }
            }

            LiveServerEvent.Interrupted -> {
                selfCheckJob?.cancel()
                selfCheckJob = null
                audioPlayer.interrupt()
                if (inputCaptionBuffer.isNotEmpty()) {
                    onInputTranscript(inputCaptionBuffer.toString().trim(), false)
                }
                if (outputCaptionBuffer.isNotEmpty()) {
                    onOutputTranscript(outputCaptionBuffer.toString().trim(), true)
                    outputCaptionBuffer.clear()
                }
                onStatus(AgentStatus.Listening)
            }

            LiveServerEvent.TurnComplete -> {
                val replySnapshot = turnAssistantReplyBuffer.toString().trim()
                turnAssistantReplyBuffer.clear()

                if (inputCaptionBuffer.isNotEmpty()) {
                    val flushedCmd = inputCaptionBuffer.toString().trim()
                    onInputTranscript(flushedCmd, true)
                    inputCaptionBuffer.clear()
                    val confirmDecision = if (isAwaitingConfirmation()) {
                        VoiceConfirmationParser.parse(flushedCmd, isPartial = false)
                    } else {
                        null
                    }
                    if (confirmDecision != null) {
                        onVoiceConfirmation(confirmDecision == VoiceConfirmationParser.Decision.ACCEPT)
                    } else if (flushedCmd.isNotEmpty() && !isInternalNudge(flushedCmd)) {
                        if (toolCalledThisTurn && lastUserCommand.isBlank()) {
                            // Firebase Live emits InputTranscription(finished=false) while Turn 1 tools run.
                            // Bind the command without wiping executedToolsThisCommand or toolCalledThisTurn!
                            lastUserCommand = flushedCmd
                            synchronized(recentUserUtterances) {
                                if (recentUserUtterances.lastOrNull() != flushedCmd) {
                                    recentUserUtterances.add(flushedCmd)
                                    while (recentUserUtterances.size > 20) {
                                        recentUserUtterances.removeAt(0)
                                    }
                                }
                            }
                            com.example.core.memory.AssistantContextJournal.recordUserCommand(null, flushedCmd)
                        } else if (flushedCmd != lastUserCommand) {
                            onNewUserCommand(flushedCmd)
                        }
                    }
                }
                if (outputCaptionBuffer.isNotEmpty()) {
                    onOutputTranscript(outputCaptionBuffer.toString().trim(), true)
                    outputCaptionBuffer.clear()
                }
                val unresolved = progressGuard.consumeAutoNudgeIfNeeded()
                if (unresolved != null && isConnected.get()) {
                    val altHint = unresolved.alternatives.firstOrNull() ?: "Try opening the web version in Chrome."
                    onStatus(AgentStatus(AgentPhase.THINKING, "Checking alternative…", unresolved.reason.take(42)))
                    client.sendText(
                        "SYSTEM CHECK: The previous action did NOT succeed (${unresolved.reason}). " +
                            "Do NOT report the task as done. Check if an alternative option is available — $altHint — " +
                            "and execute it now, or tell the user clearly that it failed."
                    )
                } else if (
                    !toolCalledThisTurn &&
                    !stallNudgeSentForCurrentCommand &&
                    isConnected.get() &&
                    shouldNudgeFormRefusal(lastUserCommand, replySnapshot)
                ) {
                    stallNudgeSentForCurrentCommand = true
                    if (isExplicitPersonalEntryRequest(lastUserCommand)) {
                        onStatus(AgentStatus(AgentPhase.THINKING, "Requesting permission…", lastUserCommand.take(42)))
                        client.sendText(
                            "ACTION REQUIRED: The user asked \"$lastUserCommand\". Do NOT refuse even when personal or sensitive information is present. " +
                                "Continue immediately by calling read_screen and type_text/tap (or highlight in Hint mode) — Stardive will automatically show an Allow/Cancel permission prompt to the user before revealing protected fields or typing details."
                        )
                    } else {
                        onStatus(AgentStatus(AgentPhase.THINKING, "Opening official link…", lastUserCommand.take(42)))
                        client.sendText(
                            "ACTION REQUIRED: The user asked \"$lastUserCommand\". You correctly cannot fill sensitive personal details, " +
                                "but do NOT give a dead-end refusal. Briefly say: \"Sure, since I need your permission or details to fill out sensitive fields, I'll open the official link for you.\" " +
                                "AND IMMEDIATELY call open_url(label=\"$lastUserCommand\", query=\"$lastUserCommand official website\") or the known official https:// portal URL right now."
                        )
                    }
                } else if (
                    !stallNudgeSentForCurrentCommand &&
                    isConnected.get() &&
                    shouldNudgeBareBrowserClaim(lastUserCommand, replySnapshot, lastOpenedBareBrowserOnly)
                ) {
                    stallNudgeSentForCurrentCommand = true
                    onStatus(AgentStatus(AgentPhase.THINKING, "Loading website…", lastUserCommand.take(42)))
                    client.sendText(
                        "ACTION REQUIRED: Only the bare browser app was opened — NO website was actually loaded for \"$lastUserCommand\". " +
                            "Do NOT say you opened the website or that the user can proceed. " +
                            "Call open_url right now with a real https:// URL (for example https://chatgpt.com for an AI website, or the official portal/search URL)."
                    )
                } else if (
                    !toolCalledThisTurn &&
                    !stallNudgeSentForCurrentCommand &&
                    isConnected.get() &&
                    shouldNudgeActionStall(
                        userCommand = lastUserCommand,
                        assistantReply = replySnapshot,
                        executedTools = synchronized(executedToolsThisCommand) { executedToolsThisCommand.toList() },
                    )
                ) {
                    stallNudgeSentForCurrentCommand = true
                    onStatus(AgentStatus(AgentPhase.THINKING, "Taking action…", lastUserCommand.take(42)))
                    val resolvedHint = if (Regex("""\b(yt|youtube)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lastUserCommand)) {
                        "\"yt\" means YouTube. Call open_app(app=\"YouTube\") now (it opens YouTube or YouTube Web automatically), then call read_screen and tap/play a featured video on screen without asking which video."
                    } else {
                        "Expand abbreviations like \"yt\"->YouTube or \"wa\"->WhatsApp, and immediately execute the task using open_url/open_app/read_screen/tap without asking the user to pick a specific item."
                    }
                    client.sendText(
                        "ACTION REQUIRED: The user asked \"$lastUserCommand\", and you replied without calling any phone-control tool. " +
                            "Do NOT ask for clarification on open-ended requests. $resolvedHint"
                    )
                } else if (
                    activeToolJobs.isEmpty() &&
                    scheduledGuard == null &&
                    instructionalNudgesForCurrentCommand < MAX_COMPOUND_NUDGES &&
                    isConnected.get() &&
                    shouldNudgeInstructionalDeflection(
                        assistantReply = replySnapshot,
                        executedTools = synchronized(executedToolsThisCommand) { executedToolsThisCommand.toList() },
                        lastToolBlockedOrDeclined = lastToolBlockedOrDeclined,
                    )
                ) {
                    instructionalNudgesForCurrentCommand++
                    onStatus(AgentStatus(AgentPhase.THINKING, "Tapping controls…", lastUserCommand.take(40)))
                    val hintGuidance = if (interactionModeProvider() == InteractionMode.HINT) {
                        "Call read_screen and draw highlight/draw_shape rings on each required button right now instead of giving verbal step-by-step directions."
                    } else {
                        "You MUST tap, open menus, and select the requested controls yourself! Call read_screen now, then immediately tap the required button/menu item (e.g. 'New notebook', 'Runtime', 'Change runtime type', GPU option) step-by-step until done."
                    }
                    client.sendText(
                        "ACTION REQUIRED: Do NOT instruct the user to tap, click, select, or go to menus verbally! " +
                            "Never reply with directions like 'tap X, then go to Y'. $hintGuidance"
                    )
                } else if (
                    activeToolJobs.isEmpty() &&
                    scheduledGuard == null &&
                    interactionModeProvider() == InteractionMode.ACT &&
                    compoundNudgesForCurrentCommand < MAX_COMPOUND_NUDGES &&
                    isConnected.get() &&
                    shouldNudgeCompoundIncomplete(
                        userCommand = lastUserCommand,
                        executedTools = synchronized(executedToolsThisCommand) { executedToolsThisCommand.toList() },
                        assistantReply = replySnapshot,
                    )
                ) {
                    compoundNudgesForCurrentCommand++
                    onStatus(AgentStatus(AgentPhase.THINKING, "Continuing task…", lastUserCommand.take(40)))
                    client.sendText(
                        "CONTINUE REMAINING STEPS: Opening the app was ONLY step 1 — you have NOT finished the user's request yet! " +
                            "Original task: \"$lastUserCommand\". Do NOT forget it or stop here. " +
                            "Call read_screen right now and perform every remaining action (tap, type_text with submit=true, swipe, etc.) until the task is actually completed."
                    )
                } else {
                    val activeGuard = scheduledGuard
                    if (activeGuard != null && activeToolJobs.isEmpty() && !activeGuard.completed) {
                        val toolsSnapshot = synchronized(executedToolsThisCommand) { executedToolsThisCommand.toList() }
                        val unresolvedDiag = progressGuard.lastUnresolvedDiagnosis
                        when {
                            unresolvedDiag != null -> {
                                activeGuard.completed = true
                                onStatus(AgentStatus.Listening)
                                activeGuard.onFinished(toolsSnapshot, replySnapshot, unresolvedDiag.reason)
                            }
                            activeGuard.requireToolCall && toolsSnapshot.isEmpty() && activeGuard.noToolNudges < 2 && isConnected.get() -> {
                                activeGuard.noToolNudges++
                                onStatus(AgentStatus(AgentPhase.THINKING, "Running scheduled steps…", activeGuard.instruction.take(40)))
                                client.sendText(
                                    "ACTION REQUIRED: Execute this scheduled command right now using your tools " +
                                        "(open_app, read_screen, tap, type_text, notify_user). " +
                                        "Do NOT just talk about what you will do. Command: ${activeGuard.instruction}"
                                )
                            }
                            shouldNudgeCompoundIncomplete(
                                userCommand = activeGuard.instruction,
                                executedTools = toolsSnapshot,
                                assistantReply = replySnapshot,
                            ) &&
                                activeGuard.compoundNudges < MAX_COMPOUND_NUDGES &&
                                isConnected.get() -> {
                                activeGuard.compoundNudges++
                                onStatus(AgentStatus(AgentPhase.THINKING, "Completing next step…", activeGuard.instruction.take(40)))
                                client.sendText(
                                    "CONTINUE REMAINING STEPS: You only opened the app so far — you have NOT completed " +
                                        "\"${activeGuard.instruction}\". Call read_screen now and tap/navigate to finish every remaining step " +
                                        "(such as menu, Downloads, search, or target page) before reporting done."
                                )
                            }
                            activeGuard.requireToolCall && toolsSnapshot.isEmpty() -> {
                                activeGuard.completed = true
                                onStatus(AgentStatus.Listening)
                                activeGuard.onFinished(
                                    toolsSnapshot,
                                    replySnapshot,
                                    replySnapshot.ifBlank { "AI replied without executing scheduled actions." },
                                )
                            }
                            else -> {
                                activeGuard.completed = true
                                onStatus(AgentStatus.Listening)
                                activeGuard.onFinished(toolsSnapshot, replySnapshot, null)
                            }
                        }
                    } else {
                        val toolsSnapshot = synchronized(executedToolsThisCommand) { executedToolsThisCommand.toList() }
                        if (
                            activeToolJobs.isEmpty() &&
                            isConnected.get() &&
                            !lastToolBlockedOrDeclined &&
                            selfChecksForCommand < MAX_SELF_CHECKS &&
                            interactionModeProvider() == InteractionMode.ACT &&
                            (progressGuard.lastUnresolvedDiagnosis == null || claimsWorkDone(replySnapshot)) &&
                            shouldVerifyCompletedWork(lastUserCommand, toolsSnapshot, replySnapshot)
                        ) {
                            launchInSessionSelfCheck(
                                work = lastUserCommand,
                                claimedReply = replySnapshot,
                            )
                        } else {
                            onStatus(AgentStatus.Listening)
                            if (activeToolJobs.isEmpty()) {
                                onTurnIdleCallback?.invoke(replySnapshot)
                            }
                        }
                    }
                }
            }

            is LiveServerEvent.ToolCall -> {
                selfCheckJob?.cancel()
                selfCheckJob = null
                toolCalledThisTurn = true
                for (call in event.calls) {
                    executedToolsThisCommand.add(call.name)
                    val job = scope.launch(Dispatchers.IO) {
                        try {
                            val currentRawUtterance = lastUserCommand.ifBlank { inputCaptionBuffer.toString().trim() }
                            val utterancesSnapshot = synchronized(recentUserUtterances) { recentUserUtterances.toList() }
                            val result = LivePhoneTools.execute(
                                call = call,
                                phone = phone,
                                requireConfirmation = requireConfirmation,
                                lastObservation = lastObservation,
                                interactionMode = interactionModeProvider(),
                                onStatus = onStatus,
                                onTapRecorded = onTapRecorded,
                                onImageCaptured = { jpeg -> client.sendScreenImage(jpeg) },
                                onObservationUpdated = { obs -> lastObservation = obs },
                                onConfirmRisk = onConfirmRisk,
                                canDrawHints = canDrawHints,
                                onHintBoxes = onHintBoxes,
                                onHintSwipe = onHintSwipe,
                                onDrawShapes = onDrawShapes,
                                onClearDrawings = onClearDrawings,
                                resolveHintBox = resolveHintBox,
                                progressGuard = progressGuard,
                                onCreateTask = onCreateTask,
                                onCustomTool = onCustomTool,
                                onEnterRest = onEnterRest,
                                onNotifyUser = onNotifyUser,
                                rawUserUtterance = currentRawUtterance,
                                recentUserUtterances = utterancesSnapshot,
                                stepLearner = stepLearner,
                                externalAssistantSettings = externalAssistantSettingsProvider?.invoke(),
                                onAskApiAssistant = onAskApiAssistant?.let { delegate ->
                                    { req ->
                                        delegate.invoke(req).also { apiRes ->
                                            if (apiRes is ApiAssistantResult.Answered) {
                                                lastApiModelUsedForCommand = apiRes.providerLabel
                                            }
                                        }
                                    }
                                },
                            )
                            val toolStatus = result.optString("status")
                            if (toolStatus == "privacy_blocked" &&
                                onProtectedScreenFallback != null &&
                                !protectedFallbackTriggeredForCommand
                            ) {
                                protectedFallbackTriggeredForCommand = true
                                val fallbackCmd = currentRawUtterance.ifBlank {
                                    "Complete the requested action on the current protected screen."
                                }
                                val reason = result.optString("reason", "protected screen")
                                val handledLocally = runCatching {
                                    onProtectedScreenFallback.invoke(fallbackCmd, reason)
                                }.getOrDefault(false)
                                if (handledLocally) {
                                    com.example.core.memory.AssistantContextJournal.recordToolAction(
                                        context = null,
                                        toolName = call.name,
                                        target = "hybrid_offline_fallback",
                                        status = "handled_locally_offline",
                                        appPackage = lastObservation?.appPackage.orEmpty(),
                                    )
                                    client.sendToolResponse(
                                        call.id,
                                        call.name,
                                        JSONObject()
                                            .put("status", "handled_locally_offline")
                                            .put("protected", true)
                                            .put("reason", reason)
                                            .put(
                                                "message",
                                                "Screen entered protected mode ($reason) and has been handed to local Offline mode for security. Inform the user briefly and do not request protected content."
                                            ),
                                    )
                                    return@launch
                                }
                            }
                            val actionTarget = call.args.optString("target")
                                .ifBlank { call.args.optString("app") }
                                .ifBlank { call.args.optString("setting") }
                                .ifBlank { call.args.optString("key") }
                                .ifBlank { call.args.optString("url") }
                            com.example.core.memory.AssistantContextJournal.recordToolAction(
                                context = null,
                                toolName = call.name,
                                target = actionTarget,
                                status = toolStatus.ifBlank { "ok" },
                                appPackage = lastObservation?.appPackage.orEmpty(),
                            )
                            if (toolStatus == "target_not_found" || toolStatus == "user_declined") {
                                lastToolBlockedOrDeclined = true
                            } else if (call.name != "read_screen" && !toolStatus.contains("error", ignoreCase = true)) {
                                lastToolBlockedOrDeclined = false
                            }
                            if (call.name == "open_url" || result.optBoolean("websiteLoaded", false)) {
                                lastOpenedBareBrowserOnly = false
                            } else if (result.optBoolean("bareBrowserOpened", false)) {
                                lastOpenedBareBrowserOnly = true
                            }
                            client.sendToolResponse(call.id, call.name, result)
                        } catch (_: CancellationException) {
                            client.sendToolResponse(
                                call.id,
                                call.name,
                                JSONObject().put("status", "cancelled"),
                            )
                        } finally {
                            activeToolJobs.remove(call.id)
                            if (activeToolJobs.isEmpty() && progressGuard.lastUnresolvedDiagnosis == null) {
                                onStatus(AgentStatus.Listening)
                            }
                        }
                    }
                    activeToolJobs[call.id] = job
                }
            }

            is LiveServerEvent.ToolCallCancellation -> {
                event.ids.forEach { id ->
                    activeToolJobs.remove(id)?.cancel()
                }
                onStatus(AgentStatus.Listening)
            }

            is LiveServerEvent.GoAway -> {
                onStatus(AgentStatus(AgentPhase.THINKING, "Refreshing session…", "Resuming before server timeout"))
            }

            is LiveServerEvent.Reconnecting -> {
                onStatus(AgentStatus(AgentPhase.THINKING, "Reconnecting (${event.attempt})…", event.reason))
            }

            is LiveServerEvent.SessionResumptionUpdate -> Unit

            is LiveServerEvent.Error -> {
                if (!event.recoverable && isConnected.get()) {
                    onFatalError(event.message)
                }
            }
        }
    }

    companion object {
        private val ACTION_COMMAND_REGEX = Regex(
            """\b(play|open|launch|watch|search|find|scroll|swipe|click|tap|go|type|start|show|turn|apply|fill|register|submit|enroll|book|draw|sketch|circle|highlight|annotate)\b""",
            RegexOption.IGNORE_CASE,
        )

        private val FORM_REQUEST_REGEX = Regex(
            """\b(apply|fill|register|submit|enroll|form|application|portal)\b""",
            RegexOption.IGNORE_CASE,
        )

        private val ENTRY_VERB_OR_PERSONAL_REGEX = Regex(
            """\b(enter|type|input|put|write|personal|my name|my email|my phone|my mobile|my number|my address|my password|my pin|my otp|my dob|date of birth|aadhaar|aadhar|pan)\b""",
            RegexOption.IGNORE_CASE,
        )

        private val EXPLICIT_ENTRY_DETAIL_REGEX = Regex(
            """\b(my|name|email|phone|mobile|number|address|password|pin|otp|dob|personal|detail|info)\b""",
            RegexOption.IGNORE_CASE,
        )

        private val FORM_REFUSAL_TOKENS = listOf(
            "cannot fill",
            "can't fill",
            "unable to fill",
            "cannot enter",
            "can't enter",
            "unable to enter",
            "cannot type",
            "can't type",
            "unable to type",
            "cannot input",
            "can't input",
            "personal information",
            "personal details",
            "private information",
            "sensitive information",
            "sensitive personal",
            "cannot apply",
            "can't apply",
            "unable to apply",
            "cannot submit",
            "can't submit",
        )

        private val FAKE_OPENED_WEBSITE_TOKENS = listOf(
            "opened the website",
            "opened the site",
            "loaded the website",
            "loaded the site",
            "you can proceed",
            "here is the website",
            "it is open now",
            "i've opened it for you",
        )

        private val CLARIFICATION_STALL_TOKENS = listOf(
            "which ",
            "what video",
            "which video",
            "which specific",
            "would you like",
            "please specify",
            "could you specify",
            "let me know",
            "tell me which",
        )

        private val MISSING_TARGET_REPLY_TOKENS = listOf(
            "don't see",
            "do not see",
            "cannot see",
            "can't see",
            "not visible",
            "not on the screen",
            "not on screen",
            "not present",
            "not found",
            "couldn't find",
            "could not find",
            "doesn't appear",
            "does not appear",
            "isn't there",
            "is not there",
            "isn't on",
            "is not on",
            "no red",
            "no blue",
            "no green",
            "no yellow",
            "missing from the screen",
        )

        internal fun shouldNudgeActionStall(
            userCommand: String,
            assistantReply: String,
            executedTools: List<String> = emptyList(),
        ): Boolean {
            if ("read_screen" in executedTools) return false
            val cmd = userCommand.trim()
            val reply = assistantReply.trim().lowercase()
            if (cmd.isEmpty() || reply.isEmpty()) return false
            if (MISSING_TARGET_REPLY_TOKENS.any { it in reply }) return false
            if (!ACTION_COMMAND_REGEX.containsMatchIn(cmd)) return false
            return reply.contains('?') || CLARIFICATION_STALL_TOKENS.any { it in reply }
        }

        internal fun isExplicitPersonalEntryRequest(userCommand: String): Boolean {
            val cmd = userCommand.trim()
            if (cmd.isEmpty()) return false
            if (ENTRY_VERB_OR_PERSONAL_REGEX.containsMatchIn(cmd)) return true
            val hasFillOrRegister = Regex("""\b(fill|register|submit)\b""", RegexOption.IGNORE_CASE).containsMatchIn(cmd)
            return hasFillOrRegister && (cmd.contains("@") || EXPLICIT_ENTRY_DETAIL_REGEX.containsMatchIn(cmd))
        }

        internal fun shouldNudgeFormRefusal(userCommand: String, assistantReply: String): Boolean {
            val cmd = userCommand.trim()
            val reply = assistantReply.trim().lowercase()
            if (cmd.isEmpty() || reply.isEmpty()) return false
            if (!FORM_REQUEST_REGEX.containsMatchIn(cmd) && !ENTRY_VERB_OR_PERSONAL_REGEX.containsMatchIn(cmd)) return false
            return FORM_REFUSAL_TOKENS.any { it in reply }
        }

        internal fun shouldNudgeBareBrowserClaim(
            userCommand: String,
            assistantReply: String,
            bareBrowserOnly: Boolean,
        ): Boolean {
            if (!bareBrowserOnly) return false
            val cmd = userCommand.trim()
            val reply = assistantReply.trim().lowercase()
            if (cmd.isEmpty() || reply.isEmpty()) return false
            if (!com.example.core.protocol.AppWebFallback.isWebsiteLikeRequest(cmd)) return false
            return FAKE_OPENED_WEBSITE_TOKENS.any { it in reply }
        }

        private const val MAX_COMPOUND_NUDGES = 2
        private const val WINDOW_SETTLE_DELAY_MS = 320L
        private const val CONTENT_SETTLE_DELAY_MS = 480L
        private const val HEARTBEAT_POLL_INTERVAL_MS = 2_200L
        private const val HEARTBEAT_MIN_GAP_MS = 1_800L

        private val FOLLOW_UP_ACTION_TOOLS = setOf(
            "tap",
            "type_text",
            "scroll",
            "swipe",
            "reload_page",
            "watch_screen",
            "draw_shape",
            "notify_user",
            "reply_notification",
            "draft_sms",
            "create_task",
            "ask_other_ai",
            "choose_other_ai",
            "ask_other_ai_screenshot",
            "highlight",
        )

        private val LEGIT_WAIT_TOKENS = listOf(
            "allow",
            "confirm",
            "declined",
            "permission",
            "overlay",
            "sensitive",
            "password",
            "otp",
            "official link",
        )

        private val INTERACTION_TOOLS = setOf(
            "tap",
            "type_text",
            "scroll",
            "swipe",
            "highlight",
            "draw_shape",
            "back",
            "home",
            "reply_notification",
            "draft_sms",
            "create_task",
            "watch_screen",
            "reload_page",
        )

        private val INSTRUCTIONAL_DEFLECTION_REGEX = Regex(
            """\b(tap|click|press|hit|select|choose|open|go to|navigate to|head to|switch to)\s+(the\s+|a\s+|an\s+|on\s+|['"“‘])|\b(to continue,|to proceed,|you can tap|you can click|you'll need to|you need to tap|from the menu|at the top\b|change your runtime)\b""",
            RegexOption.IGNORE_CASE,
        )

        internal fun shouldNudgeInstructionalDeflection(
            assistantReply: String,
            executedTools: List<String> = emptyList(),
            lastToolBlockedOrDeclined: Boolean = false,
        ): Boolean {
            if (lastToolBlockedOrDeclined) return false
            val reply = assistantReply.trim()
            if (reply.isEmpty()) return false
            val lower = reply.lowercase()
            if (MISSING_TARGET_REPLY_TOKENS.any { it in lower }) return false
            if (reply.contains('?') && LEGIT_WAIT_TOKENS.any { it in lower }) return false
            if (executedTools.any { it in INTERACTION_TOOLS }) return false
            return INSTRUCTIONAL_DEFLECTION_REGEX.containsMatchIn(reply)
        }

        internal fun shouldNudgeCompoundIncomplete(
            userCommand: String,
            executedTools: List<String>,
            assistantReply: String = "",
        ): Boolean {
            if (!isCompoundInstruction(userCommand)) return false
            if (executedTools.none { it == "open_app" || it == "open_url" }) return false
            if (executedTools.any { it in FOLLOW_UP_ACTION_TOOLS }) return false
            val lowerReply = assistantReply.trim().lowercase()
            if (LEGIT_WAIT_TOKENS.any { it in lowerReply }) return false
            return true
        }

        internal fun isCompoundInstruction(instruction: String): Boolean =
            LivePhoneTools.isCompoundTask(instruction)

        private const val MAX_SELF_CHECKS = 1

        private val PASSIVE_ONLY_TOOLS = setOf(
            "read_screen",
            "create_task",
            "go_to_rest",
            "save_lesson",
            "read_notifications",
        )

        private val COMPLETION_CLAIM_REGEX = Regex(
            """\b(done|sent|already sent|completed|finished|message sent|posted|submitted|delivered|deleted|turned on|turned off|i've sent|i have sent|has been sent|work is done)\b|भेज दिया|हो गया|पूरा हो गया|सेंड हो गया""",
            RegexOption.IGNORE_CASE,
        )

        internal fun claimsWorkDone(assistantReply: String): Boolean {
            val clean = assistantReply.trim()
            if (clean.isEmpty()) return false
            val lower = clean.lowercase()
            if (lower.contains("not sent") || lower.contains("not done") || lower.contains("couldn't") || lower.contains("failed")) {
                return false
            }
            return COMPLETION_CLAIM_REGEX.containsMatchIn(clean)
        }

        internal fun buildCommandWithScreenContext(command: String, obs: Observation): String {
            val pkg = obs.appPackage.ifBlank { "unknown" }
            if (obs.privacyBlockedReason != null) {
                return "$command\n\n[Initial screen context: app=$pkg; screenshot omitted by privacy guard (${obs.privacyBlockedReason}).]"
            }
            val visible = obs.elements
                .filter { !it.isKey && (it.label.isNotBlank() || it.identifier.isNotBlank()) }
                .take(15)
                .joinToString("; ") { el -> "${el.kind}:\"${el.label.ifBlank { el.identifier }.take(32)}\"" }
            val safeSummary = ScreenPrivacyGuard.wrapUntrustedData("app=$pkg; keyboard=${obs.keyboardVisible}; visible=[$visible]")
            return "$command\n\n" +
                "[CURRENT LIVE SCREEN SNAPSHOT ATTACHED — This replaces any older screen you saw earlier. " +
                "Describe and act ONLY on this newest screenshot and element list below, never an old screen. " +
                "If the target app/chat/page is already open, continue directly from here instead of restarting from Home.]\n" +
                safeSummary
        }

        internal fun shouldVerifyCompletedWork(
            userCommand: String,
            executedTools: List<String>,
            assistantReply: String = "",
        ): Boolean {
            val clean = userCommand.trim()
            if (clean.isEmpty()) return false
            val localCmd = LocalCommand.parse(clean)
            if (localCmd == LocalCommand.STOP || localCmd == LocalCommand.REST) return false
            if (executedTools.any { it !in PASSIVE_ONLY_TOOLS }) return true
            return claimsWorkDone(assistantReply)
        }
    }

    private fun launchInSessionSelfCheck(
        work: String,
        claimedReply: String,
    ) {
        selfCheckJob?.cancel()
        val epochSnapshot = commandEpoch
        selfChecksForCommand++
        selfCheckJob = scope.launch(Dispatchers.IO) {
            onStatus(AgentStatus(AgentPhase.THINKING, "Self-checking…", work.take(40)))
            try {
                delay(450L)
                stepLearner?.consolidateTraining(maxSamples = 28)
                if (!isConnected.get() || commandEpoch != epochSnapshot) return@launch
                val freshObs = runCatching {
                    ScreenPrivacyGuard.sanitizeObservation(phone.observe(includeImage = true))
                }.getOrNull()
                if (!isConnected.get() || commandEpoch != epochSnapshot) return@launch
                if (freshObs != null) {
                    lastObservation = freshObs
                    freshObs.jpegBytes?.let { jpeg ->
                        if (freshObs.privacyBlockedReason == null) {
                            client.sendScreenImage(jpeg)
                        }
                    }
                }
                val visibleSummary = freshObs?.elements
                    ?.take(28)
                    ?.joinToString("; ") { el -> el.label.ifBlank { el.identifier }.take(32) }
                    .orEmpty()
                val pkgInfo = freshObs?.appPackage.orEmpty().ifBlank { "unknown app" }
                client.sendText(
                    "SELF-CHECK: You reported that the job is completed for \"$work\"" +
                        (if (claimedReply.isNotBlank()) " (you said: \"${claimedReply.take(140)}\"). " else ". ") +
                        "Inspect this LATEST screenshot and current screen ($pkgInfo" +
                        (if (visibleSummary.isNotBlank()) "; visible: $visibleSummary" else "") +
                        ") very carefully. Did the job REALLY complete? " +
                        "If anything is missing, still loading, on the wrong screen, or showing an error, finish the remaining steps right now using your tools. " +
                        "If it is genuinely complete, briefly confirm in one sentence."
                )
            } catch (_: CancellationException) {
                // Cancelled because user started a new command or stopped the session.
            }
        }
    }
}
