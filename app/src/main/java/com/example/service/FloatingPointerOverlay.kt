package com.example.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.example.core.protocol.DrawShapeKind
import com.example.core.protocol.OverlayPoint
import com.example.core.protocol.ScreenDrawingShape
import com.example.core.protocol.ScreenHintBox
import com.example.core.protocol.SwipeVisual
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen non-touchable transparent overlay that renders:
 *  - ACT mode: Smooth animated cursor arrow + click ripple on every tap and swipe.
 *  - HINT mode: Glowing numbered rings/circles around target UI controls and swipe guide arrows.
 *
 * Uses [WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE] so touches always pass cleanly through.
 */
class FloatingPointerOverlay(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var canvasView: PointerHintCanvasView? = null

    fun ensureAttached(): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        if (canvasView != null) return true
        return runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val view = PointerHintCanvasView(context)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            wm.addView(view, params)
            windowManager = wm
            canvasView = view
            true
        }.onFailure { e ->
            Log.e("FloatingPointerOverlay", "Failed to attach floating pointer/hint overlay", e)
        }.getOrDefault(false)
    }

    fun showPointerTap(x: Float, y: Float) {
        mainHandler.post {
            if (!ensureAttached()) return@post
            canvasView?.animateTap(x, y)
        }
    }

    fun showPointerSwipe(visual: SwipeVisual): Boolean {
        if (visual.isHint && !Settings.canDrawOverlays(context)) return false
        mainHandler.post {
            if (!ensureAttached()) return@post
            canvasView?.animateSwipe(visual)
        }
        return true
    }

    fun animatePointerPath(points: List<OverlayPoint>, durationMs: Long = 700L) {
        if (points.size < 2) return
        mainHandler.post {
            if (!ensureAttached()) return@post
            canvasView?.animatePath(points, durationMs)
        }
    }

    fun drawShapes(
        shapes: List<ScreenDrawingShape>,
        clearPrevious: Boolean = false,
        durationMs: Long = 25_000L,
    ): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        mainHandler.post {
            if (!ensureAttached()) return@post
            canvasView?.displayShapes(shapes, clearPrevious, durationMs)
        }
        return true
    }

    fun clearDrawings() {
        mainHandler.post {
            canvasView?.clearShapesOnly()
        }
    }

    fun showHints(boxes: List<ScreenHintBox>): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        mainHandler.post {
            if (!ensureAttached()) return@post
            canvasView?.displayHints(boxes)
        }
        return true
    }

    fun clear() {
        mainHandler.post {
            canvasView?.clearAll()
        }
    }

    fun detach() {
        mainHandler.post {
            canvasView?.clearAll()
            canvasView?.let { v -> runCatching { windowManager?.removeView(v) } }
            canvasView = null
            windowManager = null
        }
    }
}

private class PointerHintCanvasView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val handler = Handler(Looper.getMainLooper())
    private val locationOnScreen = IntArray(2)

    // Pointer (Act mode) state
    private var pointerVisible = false
    private var pointerAlpha = 1f
    private var pointerX = resources.displayMetrics.widthPixels * 0.5f
    private var pointerY = resources.displayMetrics.heightPixels * 0.5f
    private var rippleProgress = 1f
    private var pointerAnimator: ValueAnimator? = null
    private var fadeRunnable = Runnable { fadeOutPointer() }

    // Swipe trail / arrow state
    private var activeSwipe: SwipeVisual? = null
    private var swipeProgress = 0f
    private var swipeClearRunnable = Runnable {
        activeSwipe = null
        invalidate()
    }

    // Hint encirclement state
    private var hintBoxes: List<ScreenHintBox> = emptyList()
    private var pulsePhase = 0f
    private var pulseAnimator: ValueAnimator? = null
    private var hintClearRunnable = Runnable {
        hintBoxes = emptyList()
        pulseAnimator?.cancel()
        invalidate()
    }

    // Freeform & geometric screen drawing overlays
    private var drawingShapes: List<ScreenDrawingShape> = emptyList()
    private var activeTouchTrail: List<OverlayPoint> = emptyList()
    private var touchTrailProgress = 0f
    private var drawingClearRunnable = Runnable {
        drawingShapes = emptyList()
        invalidate()
    }
    private var touchTrailClearRunnable = Runnable {
        activeTouchTrail = emptyList()
        invalidate()
    }

    // Paints
    private val pointerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }
    private val pointerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1220")
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
        strokeJoin = Paint.Join.ROUND
    }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9938BDF8")
        style = Paint.Style.STROKE
        strokeWidth = dp(4f)
        strokeCap = Paint.Cap.ROUND
    }
    private val hintHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3DF59E0B")
        style = Paint.Style.FILL
    }
    private val hintOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0B1220")
        style = Paint.Style.STROKE
        strokeWidth = dp(6.4f)
    }
    private val hintRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFBBF24")
        style = Paint.Style.STROKE
        strokeWidth = dp(3.8f)
    }
    private val hintOuterDashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6FEF3C7")
        style = Paint.Style.STROKE
        strokeWidth = dp(1.9f)
        pathEffect = DashPathEffect(floatArrayOf(dp(8f), dp(6f)), 0f)
    }
    private val swipeArrowOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0B1220")
        style = Paint.Style.STROKE
        strokeWidth = dp(8f)
        strokeCap = Paint.Cap.ROUND
    }
    private val swipeArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFBBF24")
        style = Paint.Style.STROKE
        strokeWidth = dp(4.8f)
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(dp(11f), dp(6f)), 0f)
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFBBF24")
        style = Paint.Style.FILL
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EA0B1220")
        style = Paint.Style.FILL
    }
    private val labelStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCF59E0B")
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1220")
        textSize = dp(12f)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FEF3C7")
        textSize = dp(12f)
        isFakeBoldText = true
    }

    private val shapeHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0B1220")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shapeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shapeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val tmpRect = RectF()
    private val arrowPath = Path()
    private val shapePath = Path()

    fun animateTap(targetX: Float, targetY: Float) {
        handler.removeCallbacks(fadeRunnable)
        handler.removeCallbacks(swipeClearRunnable)
        hintBoxes = emptyList()
        activeSwipe = null
        pulseAnimator?.cancel()

        val startX = if (pointerVisible) pointerX else targetX - dp(48f)
        val startY = if (pointerVisible) pointerY else targetY - dp(64f)
        pointerVisible = true
        pointerAlpha = 1f
        rippleProgress = 0f

        pointerAnimator?.cancel()
        pointerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                pointerX = startX + (targetX - startX) * t
                pointerY = startY + (targetY - startY) * t
                rippleProgress = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
                invalidate()
            }
            start()
        }
        handler.postDelayed(fadeRunnable, 1600L)
    }

    fun animateSwipe(visual: SwipeVisual) {
        handler.removeCallbacks(fadeRunnable)
        handler.removeCallbacks(swipeClearRunnable)
        activeSwipe = visual
        swipeProgress = 0f

        if (visual.isHint) {
            pointerVisible = false
            pointerAnimator?.cancel()
            pointerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 550L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    swipeProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
            handler.postDelayed(swipeClearRunnable, 8000L)
        } else {
            hintBoxes = emptyList()
            pulseAnimator?.cancel()
            pointerVisible = true
            pointerAlpha = 1f
            rippleProgress = 1f
            pointerAnimator?.cancel()
            pointerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 340L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    swipeProgress = t
                    pointerX = visual.startX + (visual.endX - visual.startX) * t
                    pointerY = visual.startY + (visual.endY - visual.startY) * t
                    invalidate()
                }
                start()
            }
            handler.postDelayed(swipeClearRunnable, 900L)
            handler.postDelayed(fadeRunnable, 1600L)
        }
    }

    fun displayHints(boxes: List<ScreenHintBox>) {
        handler.removeCallbacks(hintClearRunnable)
        handler.removeCallbacks(fadeRunnable)
        pointerVisible = false
        activeSwipe = null
        hintBoxes = boxes
        bringToFront()

        pulseAnimator?.cancel()
        if (boxes.isNotEmpty()) {
            pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                addUpdateListener { anim ->
                    pulsePhase = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
            handler.postDelayed(hintClearRunnable, 12000L)
        }
        invalidate()
    }

    fun animatePath(points: List<OverlayPoint>, durationMs: Long) {
        if (points.size < 2) return
        handler.removeCallbacks(fadeRunnable)
        handler.removeCallbacks(touchTrailClearRunnable)
        activeTouchTrail = points
        touchTrailProgress = 0f
        pointerVisible = true
        pointerAlpha = 1f
        rippleProgress = 1f
        bringToFront()

        val animDuration = durationMs.coerceIn(180L, 4000L)
        pointerAnimator?.cancel()
        pointerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = animDuration
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                touchTrailProgress = t
                val pos = interpolatePointOnPolyline(points, t)
                pointerX = pos.x
                pointerY = pos.y
                invalidate()
            }
            start()
        }
        handler.postDelayed(touchTrailClearRunnable, animDuration + 650L)
        handler.postDelayed(fadeRunnable, animDuration + 1200L)
    }

    fun displayShapes(
        shapes: List<ScreenDrawingShape>,
        clearPrevious: Boolean,
        durationMs: Long,
    ) {
        handler.removeCallbacks(drawingClearRunnable)
        drawingShapes = if (clearPrevious) shapes else (drawingShapes + shapes).takeLast(24)
        bringToFront()
        if (drawingShapes.isNotEmpty() && durationMs > 0L) {
            handler.postDelayed(drawingClearRunnable, durationMs.coerceIn(2_000L, 120_000L))
        }
        invalidate()
    }

    fun clearShapesOnly() {
        handler.removeCallbacks(drawingClearRunnable)
        handler.removeCallbacks(touchTrailClearRunnable)
        drawingShapes = emptyList()
        activeTouchTrail = emptyList()
        invalidate()
    }

    fun clearAll() {
        handler.removeCallbacksAndMessages(null)
        pointerAnimator?.cancel()
        pulseAnimator?.cancel()
        pointerVisible = false
        activeSwipe = null
        hintBoxes = emptyList()
        drawingShapes = emptyList()
        activeTouchTrail = emptyList()
        invalidate()
    }

    private fun fadeOutPointer() {
        pointerAnimator?.cancel()
        pointerAnimator = ValueAnimator.ofFloat(pointerAlpha, 0f).apply {
            duration = 280L
            addUpdateListener { anim ->
                pointerAlpha = anim.animatedValue as Float
                if (pointerAlpha <= 0.02f) pointerVisible = false
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        getLocationOnScreen(locationOnScreen)
        val ox = -locationOnScreen[0].toFloat()
        val oy = -locationOnScreen[1].toFloat()

        // 1. Draw Hint encirclements
        if (hintBoxes.isNotEmpty()) {
            val pad = dp(8f) + dp(4f) * pulsePhase
            val ringAlpha = (200 + (55 * pulsePhase)).toInt().coerceIn(0, 255)
            hintRingPaint.alpha = ringAlpha
            hintHaloPaint.alpha = (38 + (30 * pulsePhase)).toInt().coerceIn(0, 255)

            val minSize = dp(44f)
            val maxW = width.toFloat().coerceAtLeast(minSize)
            val maxH = height.toFloat().coerceAtLeast(minSize)
            for (box in hintBoxes) {
                val rawLeft = minOf(box.left, box.right) + ox
                val rawRight = maxOf(box.left, box.right) + ox
                val rawTop = minOf(box.top, box.bottom) + oy
                val rawBottom = maxOf(box.top, box.bottom) + oy
                val cx = ((rawLeft + rawRight) / 2f).coerceIn(dp(12f), (maxW - dp(12f)).coerceAtLeast(dp(12f)))
                val cy = ((rawTop + rawBottom) / 2f).coerceIn(dp(12f), (maxH - dp(12f)).coerceAtLeast(dp(12f)))
                val halfW = (maxOf(rawRight - rawLeft, minSize) / 2f) + pad
                val halfH = (maxOf(rawBottom - rawTop, minSize) / 2f) + pad
                tmpRect.set(
                    (cx - halfW).coerceAtLeast(dp(2f)),
                    (cy - halfH).coerceAtLeast(dp(2f)),
                    (cx + halfW).coerceAtMost((maxW - dp(2f)).coerceAtLeast(dp(2f))),
                    (cy + halfH).coerceAtMost((maxH - dp(2f)).coerceAtLeast(dp(2f))),
                )
                val rx = minOf(tmpRect.width(), tmpRect.height()) * 0.48f
                canvas.drawRoundRect(tmpRect, rx, rx, hintHaloPaint)
                canvas.drawRoundRect(tmpRect, rx, rx, hintOutlinePaint)
                canvas.drawRoundRect(tmpRect, rx, rx, hintRingPaint)
                val ringRect = RectF(tmpRect)
                tmpRect.inset(-dp(5f), -dp(5f))
                canvas.drawRoundRect(tmpRect, rx + dp(5f), rx + dp(5f), hintOuterDashPaint)

                // Number badge on top-left corner of ring
                val bx = (tmpRect.left + dp(10f)).coerceIn(dp(18f), (width - dp(18f)).coerceAtLeast(dp(18f)))
                val by = (tmpRect.top + dp(4f)).coerceIn(dp(22f), (height - dp(22f)).coerceAtLeast(dp(22f)))
                canvas.drawCircle(bx, by, dp(13f), badgeBgPaint)
                val textY = by - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
                canvas.drawText(box.number.toString(), bx, textY, badgeTextPaint)

                // Always draw a crisp action label pill nearby (above ring, or below if near top edge)
                val label = box.label.ifBlank { "Click" }.take(30)
                val tw = labelTextPaint.measureText(label)
                val pillW = tw + dp(20f)
                val pillH = dp(26f)
                val pillLeft = (ringRect.centerX() - pillW / 2f)
                    .coerceIn(dp(8f), (width - pillW - dp(8f)).coerceAtLeast(dp(8f)))
                val aboveTop = tmpRect.top - pillH - dp(8f)
                val pillTop = if (aboveTop >= dp(56f)) {
                    aboveTop
                } else {
                    (tmpRect.bottom + dp(8f)).coerceAtMost((height - pillH - dp(16f)).coerceAtLeast(dp(16f)))
                }
                val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
                canvas.drawRoundRect(pillRect, dp(13f), dp(13f), labelBgPaint)
                canvas.drawRoundRect(pillRect, dp(13f), dp(13f), labelStrokePaint)
                val ly = pillRect.centerY() - (labelTextPaint.descent() + labelTextPaint.ascent()) / 2f
                canvas.drawText(label, pillRect.left + dp(10f), ly, labelTextPaint)
            }
        }

        // 2. Draw swipe path / hint arrow
        activeSwipe?.let { sw ->
            val sx = sw.startX + ox
            val sy = sw.startY + oy
            val ex = sw.startX + (sw.endX - sw.startX) * swipeProgress + ox
            val ey = sw.startY + (sw.endY - sw.startY) * swipeProgress + oy
            if (sw.isHint) {
                canvas.drawLine(sx, sy, ex, ey, swipeArrowOutlinePaint)
                canvas.drawLine(sx, sy, ex, ey, swipeArrowPaint)
                drawArrowHead(canvas, sx, sy, ex, ey, swipeArrowPaint)
                val lbl = sw.label.ifBlank { "Slide" }
                val tw = labelTextPaint.measureText(lbl)
                val cx = (sx + ex) / 2f
                val cy = (sy + ey) / 2f
                val rect = RectF(cx - tw / 2f - dp(12f), cy - dp(15f), cx + tw / 2f + dp(12f), cy + dp(15f))
                canvas.drawRoundRect(rect, dp(15f), dp(15f), labelBgPaint)
                canvas.drawRoundRect(rect, dp(15f), dp(15f), labelStrokePaint)
                val ly = rect.centerY() - (labelTextPaint.descent() + labelTextPaint.ascent()) / 2f
                canvas.drawText(lbl, rect.left + dp(12f), ly, labelTextPaint)
            } else {
                canvas.drawLine(sx, sy, ex, ey, trailPaint)
            }
        }

        // 2b. Draw custom overlay shapes/lines
        if (drawingShapes.isNotEmpty()) {
            for (shape in drawingShapes) {
                val strokesToDraw = shape.allStrokes().filter { it.size >= 2 }
                if (strokesToDraw.isEmpty()) continue
                val parsedColor = parseSafeColor(shape.colorHex)
                val sw = dp(shape.strokeWidthDp)
                val fillAllowed = shape.filled && shape.kind !in setOf(
                    DrawShapeKind.LINE,
                    DrawShapeKind.ARROW,
                    DrawShapeKind.POLYLINE,
                    DrawShapeKind.CHECKMARK,
                    DrawShapeKind.CROSS,
                )

                strokesToDraw.forEachIndexed { strokeIdx, stroke ->
                    shapePath.reset()
                    val first = stroke.first()
                    shapePath.moveTo(first.x + ox, first.y + oy)
                    for (i in 1 until stroke.size) {
                        val pt = stroke[i]
                        shapePath.lineTo(pt.x + ox, pt.y + oy)
                    }

                    if (fillAllowed && strokeIdx == 0) {
                        shapeFillPaint.color = Color.argb(46, Color.red(parsedColor), Color.green(parsedColor), Color.blue(parsedColor))
                        canvas.drawPath(shapePath, shapeFillPaint)
                    }

                    shapeHaloPaint.strokeWidth = sw + dp(3.5f)
                    canvas.drawPath(shapePath, shapeHaloPaint)

                    shapeStrokePaint.color = parsedColor
                    shapeStrokePaint.strokeWidth = sw
                    canvas.drawPath(shapePath, shapeStrokePaint)

                    if (shape.kind == DrawShapeKind.ARROW && strokeIdx == 0 && stroke.size >= 2) {
                        val p1 = stroke[stroke.size - 2]
                        val p2 = stroke.last()
                        drawArrowHead(canvas, p1.x + ox, p1.y + oy, p2.x + ox, p2.y + oy, shapeHaloPaint)
                        drawArrowHead(canvas, p1.x + ox, p1.y + oy, p2.x + ox, p2.y + oy, shapeStrokePaint)
                    }
                }

                if (shape.label.isNotBlank()) {
                    val allPts = strokesToDraw.flatten()
                    val topPt = allPts.minByOrNull { it.y } ?: strokesToDraw.first().first()
                    val lbl = shape.label.take(36)
                    val tw = labelTextPaint.measureText(lbl)
                    val pillW = tw + dp(20f)
                    val pillH = dp(26f)
                    val pillLeft = (topPt.x + ox - pillW / 2f)
                        .coerceIn(dp(8f), (width - pillW - dp(8f)).coerceAtLeast(dp(8f)))
                    val pillTop = (topPt.y + oy - pillH - dp(10f))
                        .coerceIn(dp(44f), (height - pillH - dp(16f)).coerceAtLeast(dp(44f)))
                    val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
                    canvas.drawRoundRect(pillRect, dp(13f), dp(13f), labelBgPaint)
                    canvas.drawRoundRect(pillRect, dp(13f), dp(13f), labelStrokePaint)
                    val ly = pillRect.centerY() - (labelTextPaint.descent() + labelTextPaint.ascent()) / 2f
                    canvas.drawText(lbl, pillRect.left + dp(10f), ly, labelTextPaint)
                }
            }
        }

        // 2c. Draw animated touch-drawing trail when dispatching DrawPath gesture
        if (activeTouchTrail.size >= 2 && touchTrailProgress > 0.01f) {
            shapePath.reset()
            val maxIndex = ((activeTouchTrail.size - 1) * touchTrailProgress).toInt().coerceIn(0, activeTouchTrail.size - 1)
            val p0 = activeTouchTrail[0]
            shapePath.moveTo(p0.x + ox, p0.y + oy)
            for (i in 1..maxIndex) {
                val pt = activeTouchTrail[i]
                shapePath.lineTo(pt.x + ox, pt.y + oy)
            }
            val tip = interpolatePointOnPolyline(activeTouchTrail, touchTrailProgress)
            shapePath.lineTo(tip.x + ox, tip.y + oy)
            canvas.drawPath(shapePath, trailPaint)
        }

        // 3. Draw Act-mode animated pointer cursor + click ripple
        if (pointerVisible && pointerAlpha > 0.02f) {
            val px = pointerX + ox
            val py = pointerY + oy
            if (rippleProgress in 0.01f..0.99f) {
                ripplePaint.alpha = ((1f - rippleProgress) * 230 * pointerAlpha).toInt().coerceIn(0, 255)
                val radius = dp(10f) + dp(30f) * rippleProgress
                canvas.drawCircle(px, py, radius, ripplePaint)
            }
            pointerFillPaint.alpha = (255 * pointerAlpha).toInt().coerceIn(0, 255)
            pointerStrokePaint.alpha = (255 * pointerAlpha).toInt().coerceIn(0, 255)
            arrowPath.reset()
            arrowPath.moveTo(px, py)
            arrowPath.lineTo(px + dp(2f), py + dp(26f))
            arrowPath.lineTo(px + dp(9f), py + dp(19f))
            arrowPath.lineTo(px + dp(19f), py + dp(21f))
            arrowPath.close()
            canvas.drawPath(arrowPath, pointerFillPaint)
            canvas.drawPath(arrowPath, pointerStrokePaint)
        }
    }

    private fun interpolatePointOnPolyline(points: List<OverlayPoint>, t: Float): OverlayPoint {
        if (points.size <= 1) return points.firstOrNull() ?: OverlayPoint(0f, 0f)
        val clamped = t.coerceIn(0f, 1f)
        val scaled = clamped * (points.size - 1)
        val idx = scaled.toInt().coerceIn(0, points.size - 2)
        val frac = scaled - idx
        val a = points[idx]
        val b = points[idx + 1]
        return OverlayPoint(a.x + (b.x - a.x) * frac, a.y + (b.y - a.y) * frac)
    }

    private fun parseSafeColor(raw: String): Int {
        return runCatching {
            when (raw.trim().lowercase()) {
                "red" -> Color.parseColor("#EF4444")
                "blue", "cyan" -> Color.parseColor("#38BDF8")
                "green" -> Color.parseColor("#22C55E")
                "yellow", "amber", "gold" -> Color.parseColor("#FBBF24")
                "orange" -> Color.parseColor("#F97316")
                "purple", "violet" -> Color.parseColor("#A855F7")
                "white" -> Color.parseColor("#F8FAFC")
                else -> Color.parseColor(raw.trim())
            }
        }.getOrDefault(Color.parseColor("#38BDF8"))
    }

    private fun drawArrowHead(canvas: Canvas, sx: Float, sy: Float, ex: Float, ey: Float, paint: Paint) {
        val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
        val len = dp(16f)
        val x1 = (ex - len * cos(angle - 0.5)).toFloat()
        val y1 = (ey - len * sin(angle - 0.5)).toFloat()
        val x2 = (ex - len * cos(angle + 0.5)).toFloat()
        val y2 = (ey - len * sin(angle + 0.5)).toFloat()
        val headPaint = Paint(paint).apply { pathEffect = null }
        canvas.drawLine(ex, ey, x1, y1, headPaint)
        canvas.drawLine(ex, ey, x2, y2, headPaint)
    }

    override fun onDetachedFromWindow() {
        clearAll()
        super.onDetachedFromWindow()
    }
}
