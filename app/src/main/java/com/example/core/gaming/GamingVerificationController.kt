package com.example.core.gaming

/**
 * Lightweight, gaming-specific Verification Controller.
 *
 * Uses action-appropriate verification levels instead of slow LLM checks so gameplay
 * stays responsive while still guaranteeing we NEVER announce success before real verification:
 * - TAP -> dispatch + optional screen change verification
 * - LONG_PRESS -> hold completion & release
 * - DOUBLE_TAP -> exact 2 tap events delivered (never triple!)
 * - PINCH_ZOOM_IN / OUT -> 2-pointer smooth completion & release
 * - THREE_FINGER_SCREENSHOT -> non-empty capture bytes OR authorized system capture confirmation
 */
class GamingVerificationController {

    fun verify(
        spec: GestureSpec,
        dispatch: GestureDispatchResult,
        screenChanged: Boolean = false,
    ): GamingVerificationResult {
        val startedMs = System.currentTimeMillis()
        if (!dispatch.blockedReason.isNullOrBlank()) {
            return GamingVerificationResult(
                verified = false,
                level = expectedLevel(spec),
                screenChanged = screenChanged,
                reason = dispatch.blockedReason,
                latencyMs = elapsed(startedMs),
            )
        }
        if (!dispatch.dispatched) {
            return GamingVerificationResult(
                verified = false,
                level = expectedLevel(spec),
                screenChanged = screenChanged,
                reason = dispatch.errorInfo ?: "Touch event was not dispatched.",
                latencyMs = elapsed(startedMs),
            )
        }

        val level = expectedLevel(spec)
        val (ok, reason) = when (spec.type) {
            GestureType.TAP -> {
                val changeOk = !spec.requireScreenChange || screenChanged
                val ok = dispatch.completed && changeOk
                val msg = when {
                    !dispatch.completed -> "Tap gesture cancelled or rejected."
                    !changeOk -> "Tap dispatched, but the expected screen change did not occur."
                    else -> "Tap verified${if (screenChanged) " (screen updated)" else ""}."
                }
                ok to msg
            }

            GestureType.LONG_PRESS -> {
                val ok = dispatch.completed && dispatch.holdCompleted
                val msg = if (ok) {
                    "Long press (${spec.holdDurationMs}ms) held and released."
                } else {
                    "Long press was interrupted before release."
                }
                ok to msg
            }

            GestureType.DOUBLE_TAP -> {
                val ok = dispatch.completed && dispatch.tapEventsSent == 2
                val msg = if (ok) {
                    "Double tap verified (2/2 taps delivered)."
                } else {
                    "Double tap failed (${dispatch.tapEventsSent}/2 taps delivered)."
                }
                ok to msg
            }

            GestureType.PINCH_ZOOM_IN,
            GestureType.PINCH_ZOOM_OUT -> {
                val ok = dispatch.completed && dispatch.pointersUsed == 2
                val label = if (spec.type == GestureType.PINCH_ZOOM_IN) "Zoom in" else "Zoom out"
                val msg = if (ok) {
                    "$label verified (2-pointer gesture completed)."
                } else {
                    "$label was cancelled or unsupported by this app."
                }
                ok to msg
            }

            GestureType.THREE_FINGER_SCREENSHOT -> {
                val ok = dispatch.screenshotCaptured
                val msg = when {
                    ok && dispatch.usedFallbackApi -> "Screenshot captured via authorized system API."
                    ok -> "Screenshot captured."
                    else -> "Screenshot capture failed or was restricted by the app."
                }
                ok to msg
            }

            GestureType.SWIPE -> {
                val ok = dispatch.completed
                ok to if (ok) "Swipe verified." else "Swipe cancelled or blocked."
            }
        }

        return GamingVerificationResult(
            verified = ok,
            level = level,
            screenChanged = screenChanged,
            reason = reason,
            latencyMs = elapsed(startedMs),
        )
    }

    private fun expectedLevel(spec: GestureSpec): GamingVerificationLevel = when (spec.type) {
        GestureType.TAP -> if (spec.requireScreenChange) GamingVerificationLevel.SCREEN_CHANGED else GamingVerificationLevel.DISPATCH_ONLY
        GestureType.LONG_PRESS -> GamingVerificationLevel.HOLD_AND_RELEASE
        GestureType.DOUBLE_TAP -> GamingVerificationLevel.DUAL_TAP
        GestureType.PINCH_ZOOM_IN, GestureType.PINCH_ZOOM_OUT -> GamingVerificationLevel.DUAL_POINTER
        GestureType.THREE_FINGER_SCREENSHOT -> GamingVerificationLevel.SCREENSHOT_CAPTURED
        GestureType.SWIPE -> GamingVerificationLevel.DISPATCH_ONLY
    }

    private fun elapsed(startMs: Long): Long = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
}
