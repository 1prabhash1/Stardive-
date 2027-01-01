package com.example.core.protocol

import kotlinx.coroutines.flow.Flow

/** One visible UI control from Android's accessibility tree. */
data class ScreenElement(
    val index: Int,
    val kind: String,
    val label: String,
    val identifier: String,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isCheckable: Boolean = false,
    val isKey: Boolean = false,
    val isFocused: Boolean = false,
    val isPassword: Boolean = false,
    val packageName: String = "",
    val isScrollable: Boolean = false,
    val canScrollForward: Boolean = false,
    val canScrollBackward: Boolean = false,
) {
    val centerX: Double get() = x + width / 2.0
    val centerY: Double get() = y + height / 2.0

    val isTextInput: Boolean
        get() = isEditable || kind in setOf("TextField", "TextView", "SearchField", "EditText")

    val isToggle: Boolean
        get() = isCheckable || kind in setOf("Switch", "Toggle", "CheckBox")

    val isKeypadOrKeyboard: Boolean
        get() = isKey || kind == "Key" || packageName.contains("inputmethod", ignoreCase = true)

    fun contains(px: Double, py: Double): Boolean =
        px >= x && px <= x + width && py >= y && py <= y + height
}

/** Snapshot of the screen taken by Android AccessibilityService. */
data class Observation(
    val jpegBytes: ByteArray?,
    val width: Double,
    val height: Double,
    val elements: List<ScreenElement>,
    val appPackage: String = "",
    val keyboardVisible: Boolean = false,
    val privacyBlockedReason: String? = null,
    val capturedAtMs: Long = System.currentTimeMillis(),
) {
    fun element(index: Int): ScreenElement? = elements.firstOrNull { it.index == index }

    fun elementsAt(x: Double, y: Double): List<ScreenElement> =
        elements.filter { it.contains(x, y) }

    fun pointOf(action: Action): Pair<Double, Double>? = when (action) {
        is Action.Tap -> element(action.element)?.let { it.centerX to it.centerY }
        is Action.TapPoint -> action.x to action.y
        else -> null
    }

    fun targetOf(action: Action): ScreenElement? = when (action) {
        is Action.Tap -> element(action.element)
        is Action.TapPoint -> elementsAt(action.x, action.y).minByOrNull { it.width * it.height }
        else -> null
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Observation) return false
        return width == other.width &&
            height == other.height &&
            elements == other.elements &&
            appPackage == other.appPackage &&
            keyboardVisible == other.keyboardVisible &&
            privacyBlockedReason == other.privacyBlockedReason &&
            capturedAtMs == other.capturedAtMs &&
            (jpegBytes?.contentEquals(other.jpegBytes) ?: (other.jpegBytes == null))
    }

    override fun hashCode(): Int {
        var result = jpegBytes?.contentHashCode() ?: 0
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + elements.hashCode()
        result = 31 * result + appPackage.hashCode()
        result = 31 * result + keyboardVisible.hashCode()
        result = 31 * result + (privacyBlockedReason?.hashCode() ?: 0)
        result = 31 * result + capturedAtMs.hashCode()
        return result
    }
}

enum class SwipeDirection(val wire: String) {
    UP("up"),
    DOWN("down"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun parse(raw: String): SwipeDirection? =
            entries.firstOrNull { it.wire.equals(raw.trim(), ignoreCase = true) }
    }
}

/** Semantic viewport scroll direction (which direction on the page to reveal more content). */
enum class ScrollDirection(val wire: String) {
    DOWN("down"),
    UP("up"),
    LEFT("left"),
    RIGHT("right");

    fun toPhysicalSwipeDirection(): SwipeDirection = when (this) {
        DOWN -> SwipeDirection.UP
        UP -> SwipeDirection.DOWN
        RIGHT -> SwipeDirection.LEFT
        LEFT -> SwipeDirection.RIGHT
    }

    companion object {
        fun parse(raw: String): ScrollDirection? =
            entries.firstOrNull { it.wire.equals(raw.trim(), ignoreCase = true) }
    }
}

/** One step decided by a vision action model. */
sealed interface Action {
    data class Tap(val element: Int) : Action
    data class TapPoint(val x: Double, val y: Double) : Action
    data class Type(
        val text: String,
        val element: Int? = null,
        val replace: Boolean = true,
    ) : Action
    data object Enter : Action
    data class Scroll(val direction: ScrollDirection) : Action
    data class Swipe(val direction: SwipeDirection) : Action
    data class DrawPath(
        val points: List<Pair<Double, Double>>,
        val durationMs: Long = 700L,
    ) : Action
    data object Home : Action
    data object Back : Action
    data class Open(val app: String) : Action
    data class Wait(val seconds: Double) : Action
    data class Confirm(val what: String) : Action
    data class Say(val text: String) : Action
    data class Done(val summary: String) : Action

    val touchesPhone: Boolean
        get() = this !is Confirm && this !is Say && this !is Done

    val isTap: Boolean
        get() = this is Tap || this is TapPoint

    val statusLabel: String
        get() = when (this) {
            is Tap, is TapPoint -> "Tapping"
            is Type -> "Typing"
            Enter -> "Entering"
            is Scroll -> "Scrolling"
            is Swipe -> "Swiping"
            is DrawPath -> "Drawing"
            Home -> "Going Home"
            Back -> "Going Back"
            is Open -> "Opening $app"
            is Wait -> "Waiting"
            is Confirm -> "Confirming"
            is Say -> "Answering"
            is Done -> "Done"
        }
}

data class CompletedStep(
    val action: Action,
    val target: String = "",
    val outcome: String = "ok",
)

data class ModelRequest(
    val instruction: String,
    val observation: Observation,
    val history: List<CompletedStep> = emptyList(),
    val sentenceUnfinished: Boolean = false,
)

data class ModelTiming(
    val firstTokenMs: Double,
    val firstActionMs: Double,
    val totalMs: Double,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
)

sealed interface ModelEvent {
    data class ActionEmitted(val action: Action) : ModelEvent
    data class Finished(val timing: ModelTiming) : ModelEvent
}

interface ActionModel {
    val name: String
    fun actions(request: ModelRequest): Flow<ModelEvent>
}

/** Lightweight notification emitted whenever the foreground screen or window updates. */
data class ScreenChangeEvent(
    val revision: Long = 0L,
    val packageName: String = "",
    val className: String = "",
    val isWindowTransition: Boolean = false,
    val timestampMs: Long = 0L,
)

interface PhoneControl {
    suspend fun observe(includeImage: Boolean): Observation
    suspend fun observeApprovedSensitive(includeImage: Boolean = false): Observation = observe(includeImage)
    suspend fun perform(action: Action, decidedFrom: Observation)
    /** Monotonic counter incremented when the active screen/window changes; 0 if unsupported. */
    fun screenRevision(): Long = 0L
    /**
     * Retries a tap directly via a real touch gesture on the live matched control's visible center.
     * Used when ACTION_CLICK returned true without producing a visible UI change (common in Compose/RN/Flutter).
     */
    suspend fun retryTapAsGesture(action: Action, decidedFrom: Observation): Boolean = false
    suspend fun openAppWithFallback(
        appName: String,
        decidedFrom: Observation,
        query: String = "",
        forceWeb: Boolean = false,
    ): OpenAppOutcome {
        perform(Action.Open(appName), decidedFrom)
        return OpenAppOutcome(openedName = appName)
    }
    suspend fun openUrl(
        url: String,
        decidedFrom: Observation,
        label: String = "",
    ): OpenAppOutcome = openAppWithFallback(
        appName = url,
        decidedFrom = decidedFrom,
        query = label,
        forceWeb = true,
    )
    suspend fun submitActiveInput(queryText: String = ""): Boolean {
        perform(Action.Enter, Observation(null, 1080.0, 2400.0, emptyList()))
        return true
    }
    suspend fun performTaps(taps: List<Action>, decidedFrom: Observation) {
        for (tap in taps) {
            perform(tap, decidedFrom)
        }
    }
    suspend fun captureBurstImages(count: Int = 3, intervalMs: Long = 160L): List<ByteArray> {
        val shot = observe(includeImage = true).jpegBytes
        return if (shot != null && shot.isNotEmpty()) listOf(shot) else emptyList()
    }
    fun installedAiAgents(): List<String> = emptyList()
}

sealed interface SpeechEvent {
    data class Partial(val text: String) : SpeechEvent
    data class Utterance(val text: String) : SpeechEvent
    data class Failed(val message: String) : SpeechEvent
}

interface SpeechRecognizing {
    val events: Flow<SpeechEvent>
    suspend fun start(sampleRate: Int = 16_000)
    fun append(pcm16: ByteArray)
    suspend fun stop()
}

enum class AgentPhase {
    LISTENING,
    OBSERVING,
    ANALYZING,
    THINKING,
    EXECUTING,
    ACTING,
    VERIFYING,
    CONFIRMING,
    DONE,
    ERROR,
}

data class AgentStatus(
    val phase: AgentPhase,
    val label: String,
    val detail: String = "",
    val countdown: Int? = null,
) {
    companion object {
        val Listening = AgentStatus(AgentPhase.LISTENING, "Listening")
        fun observing(detail: String = "") = AgentStatus(AgentPhase.OBSERVING, "Observing", detail)
        fun analyzing(detail: String = "") = AgentStatus(AgentPhase.ANALYZING, "Analyzing", detail)
        fun thinking(heard: String) = AgentStatus(AgentPhase.THINKING, "Thinking", heard)
        fun executing(label: String, detail: String = "") = AgentStatus(AgentPhase.EXECUTING, label, detail)
        fun acting(action: Action, detail: String) = AgentStatus(AgentPhase.ACTING, action.statusLabel, detail)
        fun verifying(detail: String = "") = AgentStatus(AgentPhase.VERIFYING, "Verifying", detail)
        fun confirming(what: String, secondsLeft: Int) =
            AgentStatus(AgentPhase.CONFIRMING, "Confirming", what, secondsLeft)
        fun completed(detail: String) = AgentStatus(AgentPhase.DONE, "Completed", detail)
        fun done(detail: String) = AgentStatus(AgentPhase.DONE, "Done", detail)
        fun halted(label: String, detail: String) = AgentStatus(AgentPhase.DONE, label, detail)
        fun failed(label: String, detail: String) = AgentStatus(AgentPhase.ERROR, label, detail)
    }
}
