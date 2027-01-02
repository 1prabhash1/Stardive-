package com.example.core.gaming

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min

/**
 * Accurate, drift-free coordinate translation between captured screenshots, normalized AI
 * coordinates, and physical Android display/window touch coordinates.
 *
 * Never assumes screenshot dimensions match physical display dimensions.
 * Handles screen rotation (0/90/180/270), display scaling, multi-window offsets, and
 * simultaneous multi-pointer pinch paths.
 */
class CoordinateMappingEngine {

    /**
     * Reads live display resolution, rotation (exclusively via [DisplayManager]), density,
     * and active window bounds from Android system services.
     */
    fun readDisplayGeometry(
        context: Context,
        screenshotWidthPx: Int = 0,
        screenshotHeightPx: Int = 0,
        windowBoundsOverride: IntArray? = null,
    ): DisplayGeometry {
        val dm = context.getSystemService(DisplayManager::class.java)
        val rotationEnum = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val rotationDeg = when (rotationEnum) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }

        val (dispW, dispH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching {
                context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds
            }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                bounds.width() to bounds.height()
            } else {
                val m = context.resources.displayMetrics
                m.widthPixels.coerceAtLeast(1) to m.heightPixels.coerceAtLeast(1)
            }
        } else {
            val m = context.resources.displayMetrics
            m.widthPixels.coerceAtLeast(1) to m.heightPixels.coerceAtLeast(1)
        }

        val winLeft = windowBoundsOverride?.getOrNull(0) ?: 0
        val winTop = windowBoundsOverride?.getOrNull(1) ?: 0
        val winW = windowBoundsOverride?.getOrNull(2)?.coerceAtLeast(1) ?: dispW
        val winH = windowBoundsOverride?.getOrNull(3)?.coerceAtLeast(1) ?: dispH

        return DisplayGeometry(
            displayWidthPx = dispW,
            displayHeightPx = dispH,
            rotationDegrees = rotationDeg,
            windowLeftPx = winLeft,
            windowTopPx = winTop,
            windowWidthPx = winW,
            windowHeightPx = winH,
            densityScale = context.resources.displayMetrics.density.coerceAtLeast(0.5f),
            screenshotWidthPx = if (screenshotWidthPx > 0) screenshotWidthPx else dispW,
            screenshotHeightPx = if (screenshotHeightPx > 0) screenshotHeightPx else dispH,
        )
    }

    /**
     * Maps a point from captured screenshot space into physical touch coordinates,
     * correcting for differing screenshot vs display resolution, orientation mismatch,
     * and window origin offsets.
     */
    fun mapScreenshotToTouch(
        point: TouchPoint,
        geometry: DisplayGeometry,
        screenshotRotationDegrees: Int = geometry.rotationDegrees,
    ): TouchPoint {
        val shotW = geometry.screenshotWidthPx.coerceAtLeast(1).toFloat()
        val shotH = geometry.screenshotHeightPx.coerceAtLeast(1).toFloat()

        // Normalize into [0, 1] inside the screenshot first so scaling never drifts.
        var nx = (point.x / shotW).coerceIn(0f, 1f)
        var ny = (point.y / shotH).coerceIn(0f, 1f)

        // Compensate if the captured buffer orientation lags behind current display rotation.
        val delta = ((geometry.rotationDegrees - screenshotRotationDegrees) % 360 + 360) % 360
        when (delta) {
            90 -> {
                val tx = nx; nx = 1f - ny; ny = tx
            }
            180 -> {
                nx = 1f - nx; ny = 1f - ny
            }
            270 -> {
                val tx = nx; nx = ny; ny = 1f - tx
            }
        }

        val mappedX = geometry.windowLeftPx + nx * geometry.windowWidthPx
        val mappedY = geometry.windowTopPx + ny * geometry.windowHeightPx
        return clampToWindow(TouchPoint(mappedX, mappedY), geometry)
    }

    /** Maps normalized `(0..1, 0..1)` coordinates into safe window touch coordinates. */
    fun mapNormalizedToTouch(normalized: TouchPoint, geometry: DisplayGeometry): TouchPoint {
        val nx = normalized.x.coerceIn(0f, 1f)
        val ny = normalized.y.coerceIn(0f, 1f)
        return clampToWindow(
            TouchPoint(
                x = geometry.windowLeftPx + nx * geometry.windowWidthPx,
                y = geometry.windowTopPx + ny * geometry.windowHeightPx,
            ),
            geometry,
        )
    }

    /** Clamps any touch point safely inside active window bounds to avoid system-edge rejections. */
    fun clampToWindow(point: TouchPoint, geometry: DisplayGeometry): TouchPoint {
        val pad = min(8f, min(geometry.windowWidthPx, geometry.windowHeightPx) * 0.01f)
        val minX = geometry.windowLeftPx + pad
        val maxX = (geometry.windowRightPx - 1f - pad).coerceAtLeast(minX)
        val minY = geometry.windowTopPx + pad
        val maxY = (geometry.windowBottomPx - 1f - pad).coerceAtLeast(minY)
        return TouchPoint(
            x = point.x.coerceIn(minX, maxX),
            y = point.y.coerceIn(minY, maxY),
        )
    }

    /**
     * Computes two symmetric pinch pointer trajectories (pointer 1 & pointer 2 start -> end)
     * strictly clamped within the active window so zoom gestures never drift off-screen.
     */
    data class DualPointerPaths(
        val p1Start: TouchPoint,
        val p1End: TouchPoint,
        val p2Start: TouchPoint,
        val p2End: TouchPoint,
    )

    fun computePinchPaths(
        center: TouchPoint,
        zoomIn: Boolean,
        distancePx: Float,
        geometry: DisplayGeometry,
    ): DualPointerPaths {
        val safeCenter = clampToWindow(center, geometry)
        val maxHalfSpan = min(
            min(safeCenter.x - geometry.windowLeftPx, geometry.windowRightPx - safeCenter.x),
            min(safeCenter.y - geometry.windowTopPx, geometry.windowBottomPx - safeCenter.y),
        ).coerceAtLeast(24f)

        val desiredHalf = max(36f, distancePx * 0.5f)
        val outerHalf = min(desiredHalf, maxHalfSpan * 0.85f).coerceAtLeast(28f)
        val innerHalf = min(outerHalf * 0.25f, 44f).coerceAtLeast(14f)

        val startHalf = if (zoomIn) innerHalf else outerHalf
        val endHalf = if (zoomIn) outerHalf else innerHalf

        // Slight diagonal angle matches natural two-finger human pinch ergonomics and avoids edge bars.
        val cos45 = 0.7071f
        val sin45 = 0.7071f
        return DualPointerPaths(
            p1Start = clampToWindow(TouchPoint(safeCenter.x - startHalf * cos45, safeCenter.y + startHalf * sin45), geometry),
            p1End = clampToWindow(TouchPoint(safeCenter.x - endHalf * cos45, safeCenter.y + endHalf * sin45), geometry),
            p2Start = clampToWindow(TouchPoint(safeCenter.x + startHalf * cos45, safeCenter.y - startHalf * sin45), geometry),
            p2End = clampToWindow(TouchPoint(safeCenter.x + endHalf * cos45, safeCenter.y - endHalf * sin45), geometry),
        )
    }

    /** Computes 3 evenly spaced horizontal finger columns for the three-finger screenshot gesture. */
    fun computeThreeFingerTracks(geometry: DisplayGeometry): List<Pair<TouchPoint, TouchPoint>> {
        val w = geometry.windowWidthPx.toFloat()
        val h = geometry.windowHeightPx.toFloat()
        val startY = geometry.windowTopPx + h * 0.24f
        val endY = geometry.windowTopPx + h * 0.68f
        return listOf(0.30f, 0.50f, 0.70f).map { frac ->
            val x = geometry.windowLeftPx + w * frac
            clampToWindow(TouchPoint(x, startY), geometry) to clampToWindow(TouchPoint(x, endY), geometry)
        }
    }
}
