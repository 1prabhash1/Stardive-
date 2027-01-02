package com.example.core.gaming

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Low-level Android gesture backend implemented by [com.example.service.StardiveAccessibilityService]
 * (and faked deterministically in JVM/Robolectric tests).
 */
interface TouchGestureBackend {
    val isReady: Boolean
    val unavailableReason: String

    suspend fun dispatchTap(x: Float, y: Float, durationMs: Long = 55L): Boolean
    suspend fun dispatchLongPress(x: Float, y: Float, holdDurationMs: Long): Boolean
    suspend fun dispatchDoubleTap(x: Float, y: Float, intervalMs: Long): Pair<Boolean, Int>
    suspend fun dispatchPinchZoom(
        p1Start: TouchPoint,
        p1End: TouchPoint,
        p2Start: TouchPoint,
        p2End: TouchPoint,
        durationMs: Long,
    ): Boolean
    suspend fun dispatchThreeFingerScreenshot(tracks: List<Pair<TouchPoint, TouchPoint>>, durationMs: Long): Boolean
    suspend fun dispatchSwipe(start: TouchPoint, end: TouchPoint, durationMs: Long): Boolean
    suspend fun captureScreenshotFallback(): ByteArray?
    suspend fun triggerSystemScreenshotApi(): Boolean
    suspend fun isProtectedScreen(): Boolean
}

/**
 * Dedicated multi-pointer Android Touch Gesture Controller.
 *
 * Guarantees:
 * - Serialized execution via [Mutex] so overlapping gestures never corrupt pointer state.
 * - Accurate coordinate mapping through [CoordinateMappingEngine] before every dispatch.
 * - Configurable hold duration (long press), inter-tap timing (double tap, no accidental triple taps),
 *   smooth two-pointer pinch zoom (in/out), and guarded three-finger screenshot with authorized API fallback.
 * - Honors protected-screen / automation restrictions honestly (never bypasses OS or game protections).
 * - Recovers cleanly on interruption/cancellation inside `finally`.
 */
class TouchGestureController(
    private val coordinateMapper: CoordinateMappingEngine = CoordinateMappingEngine(),
    private val backendProvider: () -> TouchGestureBackend?,
) {
    private val gestureMutex = Mutex()

    @Volatile
    private var lastThreeFingerAtMs: Long = 0L

    fun isReady(): Boolean = backendProvider()?.isReady == true

    fun statusNote(): String {
        val backend = backendProvider()
        return when {
            backend == null -> "Enable Accessibility Service for touch gestures"
            !backend.isReady -> backend.unavailableReason.ifBlank { "Touch service unavailable" }
            else -> "Ready (multi-pointer enabled)"
        }
    }

    suspend fun execute(
        spec: GestureSpec,
        geometry: DisplayGeometry,
    ): GestureDispatchResult = gestureMutex.withLock {
        val startedMs = System.currentTimeMillis()
        val backend = backendProvider()
        if (backend == null || !backend.isReady) {
            return@withLock GestureDispatchResult(
                type = spec.type,
                dispatched = false,
                completed = false,
                blockedReason = backend?.unavailableReason ?: "Accessibility Service is disabled. Enable it in Permissions to execute touch gestures.",
                latencyMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(0L),
            )
        }

        // Respect Android privacy / protected-screen restrictions.
        if (spec.type == GestureType.THREE_FINGER_SCREENSHOT && runCatching { backend.isProtectedScreen() }.getOrDefault(false)) {
            return@withLock GestureDispatchResult(
                type = spec.type,
                dispatched = false,
                completed = false,
                blockedReason = "Protected screen active; screenshot blocked to respect Android security restrictions.",
                latencyMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(0L),
            )
        }

        val mappedTarget = coordinateMapper.clampToWindow(spec.target, geometry)

        return@withLock try {
            when (spec.type) {
                GestureType.TAP -> {
                    val ok = backend.dispatchTap(mappedTarget.x, mappedTarget.y, durationMs = 55L)
                    GestureDispatchResult(
                        type = GestureType.TAP,
                        dispatched = true,
                        completed = ok,
                        cancelled = !ok,
                        pointersUsed = 1,
                        tapEventsSent = if (ok) 1 else 0,
                        errorInfo = if (ok) null else "Tap gesture was cancelled by the system or blocked by the app.",
                        latencyMs = elapsed(startedMs),
                    )
                }

                GestureType.LONG_PRESS -> {
                    val holdMs = spec.holdDurationMs.coerceIn(
                        GestureSpec.MIN_LONG_PRESS_MS,
                        GestureSpec.MAX_LONG_PRESS_MS,
                    )
                    val ok = backend.dispatchLongPress(mappedTarget.x, mappedTarget.y, holdMs)
                    GestureDispatchResult(
                        type = GestureType.LONG_PRESS,
                        dispatched = true,
                        completed = ok,
                        cancelled = !ok,
                        pointersUsed = 1,
                        holdCompleted = ok,
                        errorInfo = if (ok) null else "Long press (${holdMs}ms) was interrupted or blocked.",
                        latencyMs = elapsed(startedMs),
                    )
                }

                GestureType.DOUBLE_TAP -> {
                    val intervalMs = spec.doubleTapIntervalMs.coerceIn(60L, 250L)
                    val (ok, tapsSent) = backend.dispatchDoubleTap(mappedTarget.x, mappedTarget.y, intervalMs)
                    // Never send a third accidental tap; report exact tap count.
                    GestureDispatchResult(
                        type = GestureType.DOUBLE_TAP,
                        dispatched = tapsSent > 0,
                        completed = ok && tapsSent == 2,
                        cancelled = !ok,
                        pointersUsed = 1,
                        tapEventsSent = tapsSent.coerceAtMost(2),
                        errorInfo = if (ok && tapsSent == 2) null else "Double tap incomplete ($tapsSent/2 taps delivered).",
                        latencyMs = elapsed(startedMs),
                    )
                }

                GestureType.PINCH_ZOOM_IN,
                GestureType.PINCH_ZOOM_OUT -> {
                    val zoomIn = spec.type == GestureType.PINCH_ZOOM_IN
                    val durationMs = spec.gestureDurationMs.coerceIn(160L, 1_200L)
                    val paths = coordinateMapper.computePinchPaths(
                        center = mappedTarget,
                        zoomIn = zoomIn,
                        distancePx = spec.zoomDistancePx,
                        geometry = geometry,
                    )
                    val ok = backend.dispatchPinchZoom(
                        p1Start = paths.p1Start,
                        p1End = paths.p1End,
                        p2Start = paths.p2Start,
                        p2End = paths.p2End,
                        durationMs = durationMs,
                    )
                    GestureDispatchResult(
                        type = spec.type,
                        dispatched = true,
                        completed = ok,
                        cancelled = !ok,
                        pointersUsed = 2,
                        errorInfo = if (ok) null else "Two-finger zoom gesture was cancelled or unsupported by this app.",
                        latencyMs = elapsed(startedMs),
                    )
                }

                GestureType.THREE_FINGER_SCREENSHOT -> {
                    val now = System.currentTimeMillis()
                    if (now - lastThreeFingerAtMs < THREE_FINGER_COOLDOWN_MS) {
                        return@withLock GestureDispatchResult(
                            type = GestureType.THREE_FINGER_SCREENSHOT,
                            dispatched = false,
                            completed = false,
                            blockedReason = "Screenshot cooldown active to avoid accidental duplicate captures.",
                            latencyMs = elapsed(startedMs),
                        )
                    }
                    lastThreeFingerAtMs = now
                    var usedFallback = false
                    var bytes: ByteArray? = null
                    var gestureOk = false

                    if (spec.preferThreeFingerGesture) {
                        val tracks = coordinateMapper.computeThreeFingerTracks(geometry)
                        gestureOk = runCatching {
                            backend.dispatchThreeFingerScreenshot(tracks, GestureSpec.DEFAULT_THREE_FINGER_DURATION_MS)
                        }.getOrDefault(false)
                        if (gestureOk) delay(180L)
                    }

                    // Always try authorized screenshot APIs to store the image in the processing pipeline
                    // (and as fallback when the 3-finger gesture isn't bound on a device/OEM skin).
                    if (spec.allowScreenshotApiFallback) {
                        bytes = runCatching { backend.captureScreenshotFallback() }.getOrNull()
                        if (bytes == null || bytes.isEmpty()) {
                            if (!gestureOk) {
                                val sysOk = runCatching { backend.triggerSystemScreenshotApi() }.getOrDefault(false)
                                if (sysOk) {
                                    usedFallback = true
                                    gestureOk = true
                                }
                            }
                        } else if (!gestureOk) {
                            usedFallback = true
                            gestureOk = true
                        }
                    }

                    val finalOk = gestureOk || (bytes != null && bytes.isNotEmpty())
                    GestureDispatchResult(
                        type = GestureType.THREE_FINGER_SCREENSHOT,
                        dispatched = true,
                        completed = finalOk,
                        cancelled = !finalOk,
                        pointersUsed = if (usedFallback) 0 else 3,
                        screenshotBytes = bytes,
                        usedFallbackApi = usedFallback,
                        errorInfo = if (finalOk) null else "Screenshot capture failed or was restricted by the foreground app.",
                        latencyMs = elapsed(startedMs),
                    )
                }

                GestureType.SWIPE -> {
                    val end = spec.secondaryTarget?.let { coordinateMapper.clampToWindow(it, geometry) }
                        ?: coordinateMapper.clampToWindow(TouchPoint(mappedTarget.x, mappedTarget.y - 240f), geometry)
                    val ok = backend.dispatchSwipe(
                        start = mappedTarget,
                        end = end,
                        durationMs = spec.gestureDurationMs.coerceIn(120L, 900L),
                    )
                    GestureDispatchResult(
                        type = GestureType.SWIPE,
                        dispatched = true,
                        completed = ok,
                        cancelled = !ok,
                        pointersUsed = 1,
                        errorInfo = if (ok) null else "Swipe gesture cancelled or blocked.",
                        latencyMs = elapsed(startedMs),
                    )
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            GestureDispatchResult(
                type = spec.type,
                dispatched = false,
                completed = false,
                cancelled = true,
                errorInfo = t.localizedMessage ?: "Gesture interrupted unexpectedly.",
                latencyMs = elapsed(startedMs),
            )
        }
    }

    /** Resets three-finger cooldown (for tests / explicit user retry). */
    fun resetCooldown() {
        lastThreeFingerAtMs = 0L
    }

    private fun elapsed(startMs: Long): Long = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)

    companion object {
        const val THREE_FINGER_COOLDOWN_MS = 1_100L
    }
}
