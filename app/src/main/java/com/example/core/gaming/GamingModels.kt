package com.example.core.gaming

import android.graphics.RectF

/**
 * Supported gaming & multi-touch gesture primitives executed through [TouchGestureController].
 */
enum class GestureType(val label: String) {
    TAP("Tap"),
    DOUBLE_TAP("Double Tap"),
    LONG_PRESS("Long Press"),
    THREE_FINGER_SCREENSHOT("Three-Finger Screenshot"),
    PINCH_ZOOM_IN("Zoom In"),
    PINCH_ZOOM_OUT("Zoom Out"),
    SWIPE("Swipe"),
}

/**
 * Three-level low-latency processing hierarchy used by [FastResponseEngine].
 */
enum class ProcessingLevel(val label: String) {
    LEVEL_1_IMMEDIATE("Level 1 · Immediate Gesture"),
    LEVEL_2_PERCEPTION("Level 2 · Lightweight Perception"),
    LEVEL_3_REASONING("Level 3 · Full AI Planner"),
}

enum class GamingVerificationLevel {
    DISPATCH_ONLY,
    HOLD_AND_RELEASE,
    DUAL_TAP,
    DUAL_POINTER,
    SCREENSHOT_CAPTURED,
    SCREEN_CHANGED,
}

enum class GameElementKind {
    BUTTON,
    MENU,
    CHARACTER,
    HEALTH,
    SCORE,
    MAP,
    INSTRUCTION,
    INTERACTIVE,
}

data class TouchPoint(val x: Float, val y: Float)

/**
 * Full display & screenshot geometry snapshot used by [CoordinateMappingEngine].
 * Never assumes screenshot resolution equals physical display resolution.
 */
data class DisplayGeometry(
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val rotationDegrees: Int = 0,
    val windowLeftPx: Int = 0,
    val windowTopPx: Int = 0,
    val windowWidthPx: Int = displayWidthPx,
    val windowHeightPx: Int = displayHeightPx,
    val densityScale: Float = 1f,
    val screenshotWidthPx: Int = displayWidthPx,
    val screenshotHeightPx: Int = displayHeightPx,
) {
    val windowRightPx: Int get() = (windowLeftPx + windowWidthPx).coerceAtLeast(windowLeftPx + 1)
    val windowBottomPx: Int get() = (windowTopPx + windowHeightPx).coerceAtLeast(windowTopPx + 1)
}

/**
 * Immutable gesture specification sent to [TouchGestureController].
 */
data class GestureSpec(
    val type: GestureType,
    val target: TouchPoint,
    val secondaryTarget: TouchPoint? = null,
    val holdDurationMs: Long = DEFAULT_LONG_PRESS_MS,
    val doubleTapIntervalMs: Long = DEFAULT_DOUBLE_TAP_INTERVAL_MS,
    val gestureDurationMs: Long = DEFAULT_PINCH_DURATION_MS,
    val zoomDistancePx: Float = DEFAULT_ZOOM_DISTANCE_PX,
    val preferThreeFingerGesture: Boolean = true,
    val allowScreenshotApiFallback: Boolean = true,
    val targetLabel: String = "",
    val requireScreenChange: Boolean = false,
) {
    companion object {
        const val DEFAULT_LONG_PRESS_MS = 650L
        const val MIN_LONG_PRESS_MS = 350L
        const val MAX_LONG_PRESS_MS = 5_000L
        const val DEFAULT_DOUBLE_TAP_INTERVAL_MS = 110L
        const val DEFAULT_PINCH_DURATION_MS = 360L
        const val DEFAULT_ZOOM_DISTANCE_PX = 260f
        const val DEFAULT_THREE_FINGER_DURATION_MS = 220L
    }
}

data class GestureDispatchResult(
    val type: GestureType,
    val dispatched: Boolean,
    val completed: Boolean,
    val cancelled: Boolean = false,
    val pointersUsed: Int = 1,
    val tapEventsSent: Int = 0,
    val holdCompleted: Boolean = false,
    val screenshotBytes: ByteArray? = null,
    val usedFallbackApi: Boolean = false,
    val blockedReason: String? = null,
    val errorInfo: String? = null,
    val latencyMs: Long = 0L,
) {
    val screenshotCaptured: Boolean
        get() = (screenshotBytes != null && screenshotBytes.isNotEmpty()) || (type == GestureType.THREE_FINGER_SCREENSHOT && completed)
}

data class GameHudElement(
    val id: String,
    val label: String,
    val kind: GameElementKind,
    val bounds: RectF,
    val confidence: Float,
) {
    val center: TouchPoint get() = TouchPoint(bounds.centerX(), bounds.centerY())
}

data class GameStateSnapshot(
    val packageName: String,
    val revision: Long,
    val capturedAtMs: Long,
    val elements: List<GameHudElement>,
    val changedRegionRatio: Float,
    val hasHealthIndicator: Boolean,
    val hasScoreIndicator: Boolean,
    val hasMapIndicator: Boolean,
    val summary: String,
) {
    fun findTarget(query: String): GameHudElement? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        return elements.firstOrNull { it.label.lowercase().contains(q) }
            ?: elements.firstOrNull { q.contains(it.kind.name.lowercase()) }
    }
}

data class GamingVerificationResult(
    val verified: Boolean,
    val level: GamingVerificationLevel,
    val screenChanged: Boolean,
    val reason: String,
    val latencyMs: Long,
)

data class GamingMetrics(
    val lastCommandToActionMs: Long = 0L,
    val averageCommandToActionMs: Long = 0L,
    val totalGestures: Int = 0,
    val verifiedGestures: Int = 0,
    val failedGestures: Int = 0,
    val falseActivationsPrevented: Int = 0,
    val screenshotsCaptured: Int = 0,
    val estimatedPerceptionBytes: Long = 0L,
)

data class GamingModeState(
    val enabled: Boolean = false,
    val activePackage: String = "",
    val activeGameLabel: String = "",
    val voiceListening: Boolean = false,
    val touchControllerReady: Boolean = false,
    val touchControllerNote: String = "Enable Accessibility Service for gestures",
    val screenPerceptionReady: Boolean = false,
    val shortConfirmationsEnabled: Boolean = true,
    val currentTask: String = "",
    val lastCompletedAction: String = "",
    val lastGestureType: GestureType? = null,
    val lastVerificationOk: Boolean = false,
    val lastError: String? = null,
    val autoDetected: Boolean = false,
    val autoPlayStepsCompleted: Int = 0,
    val metrics: GamingMetrics = GamingMetrics(),
)

/**
 * Parsed fast command emitted by [FastResponseEngine].
 */
sealed interface ParsedGamingCommand {
    val level: ProcessingLevel
    val rawText: String

    data class ToggleGamingMode(
        override val rawText: String,
        val enable: Boolean,
        val gameHint: String = "",
    ) : ParsedGamingCommand {
        override val level: ProcessingLevel = ProcessingLevel.LEVEL_1_IMMEDIATE
    }

    data class SingleGesture(
        override val rawText: String,
        val type: GestureType,
        val targetHint: String = "",
        val normalizedTarget: TouchPoint? = null,
        val durationMs: Long? = null,
        val zoomDistancePx: Float? = null,
    ) : ParsedGamingCommand {
        override val level: ProcessingLevel = ProcessingLevel.LEVEL_1_IMMEDIATE
    }

    data class GestureSequence(
        override val rawText: String,
        val steps: List<SingleGesture>,
    ) : ParsedGamingCommand {
        override val level: ProcessingLevel = ProcessingLevel.LEVEL_1_IMMEDIATE
    }

    data class PerceptionQuery(
        override val rawText: String,
        val focus: String,
    ) : ParsedGamingCommand {
        override val level: ProcessingLevel = ProcessingLevel.LEVEL_2_PERCEPTION
    }

    data class ComplexReasoning(
        override val rawText: String,
    ) : ParsedGamingCommand {
        override val level: ProcessingLevel = ProcessingLevel.LEVEL_3_REASONING
    }

    /** Natural command asking AI to automatically detect, understand, and play/solve the on-screen game. */
    data class AutoPlayGame(
        override val rawText: String,
        val goal: String,
    ) : ParsedGamingCommand {
        override val level: ProcessingLevel = ProcessingLevel.LEVEL_3_REASONING
    }
}

sealed interface GameAutoPlayStep {
    data class ExecuteGesture(
        val spec: GestureSpec,
        val reasoning: String = "",
    ) : GameAutoPlayStep

    data class WaitForAnimation(
        val delayMs: Long = 350L,
        val reasoning: String = "",
    ) : GameAutoPlayStep

    data class Completed(
        val summary: String,
    ) : GameAutoPlayStep

    data class NeedHelp(
        val reason: String,
    ) : GameAutoPlayStep
}

fun interface GamePlayPlanner {
    suspend fun decideNextStep(
        goal: String,
        observation: com.example.core.protocol.Observation?,
        snapshot: GameStateSnapshot,
        detection: GameDetectionResult,
        history: List<String>,
        stepIndex: Int,
    ): GameAutoPlayStep
}

