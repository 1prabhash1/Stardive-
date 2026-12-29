package com.example.core.protocol

import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Computes clean screen-pixel geometry points for lines, arrows, circles, ovals,
 * rectangles, squares, triangles, stars, polylines, and polygons.
 */
object ScreenShapeGeometry {

    private val drawingAppPackageTokens = listOf(
        "paint", "sketch", "draw", "canvas", "whiteboard", "doodle", "ibispaint",
        "medibang", "krita", "infinitepainter", "paper", "flipaclip", "artflow",
        "concepts", "jamboard", "excalidraw", "tldraw", "miro", "figma", "freeform",
        "keep", "notes", "onenote", "snotes", "penly", "touchnotes", "squid",
    )

    private val drawingUtteranceRegex = Regex(
        """\b(in\s+(the\s+)?(app|canvas|paint|sketch|notes|whiteboard|board|editor)|on\s+(the\s+)?canvas)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Heuristic deciding whether `mode="auto"` should dispatch a touch gesture on an active canvas
     * or draw a floating visual overlay shape over the screen.
     */
    fun shouldUseTouchGesture(
        requestedMode: String,
        interactionMode: InteractionMode,
        observation: Observation?,
        userUtterance: String,
    ): Boolean {
        if (interactionMode == InteractionMode.HINT) return false
        val cleanMode = requestedMode.trim().lowercase()
        return when (cleanMode) {
            "touch", "touch_gesture", "gesture", "canvas" -> true
            "overlay", "hint", "visual" -> false
            else -> {
                if (drawingUtteranceRegex.containsMatchIn(userUtterance)) return true
                val pkg = observation?.appPackage?.lowercase().orEmpty()
                if (drawingAppPackageTokens.any { pkg.contains(it) }) return true
                val labels = observation?.elements.orEmpty().take(30)
                labels.any { el ->
                    val combined = "${el.label} ${el.identifier}".lowercase()
                    combined.contains("brush") ||
                        combined.contains("eraser") ||
                        combined.contains("pencil") ||
                        combined.contains("canvas") ||
                        combined.contains("drawing")
                }
            }
        }
    }

    fun buildShape(
        args: JSONObject,
        screenWidth: Float,
        screenHeight: Float,
    ): ScreenDrawingShape {
        val w = screenWidth.coerceAtLeast(320f)
        val h = screenHeight.coerceAtLeast(480f)
        val shapeKind = DrawShapeKind.parse(args.optString("shape")) ?: DrawShapeKind.LINE
        val normalized = args.optBoolean("normalized", false)

        fun toPxX(raw: Double): Float {
            val f = raw.toFloat()
            val px = if (normalized) f * w / 1000f else f
            return px.coerceIn(12f, w - 12f)
        }

        fun toPxY(raw: Double): Float {
            val f = raw.toFloat()
            val px = if (normalized) f * h / 1000f else f
            return px.coerceIn(24f, h - 24f)
        }

        fun scaleLenX(raw: Double): Float {
            val f = raw.toFloat()
            return if (normalized) f * w / 1000f else f
        }

        fun scaleLenY(raw: Double): Float {
            val f = raw.toFloat()
            return if (normalized) f * h / 1000f else f
        }

        val parsedPoints = parsePointsList(args, ::toPxX, ::toPxY)
        val defaultCx = w * 0.5f
        val defaultCy = h * 0.48f
        val defaultRadius = min(w, h) * 0.24f

        val cx = if (args.has("cx")) toPxX(args.optDouble("cx")) else defaultCx
        val cy = if (args.has("cy")) toPxY(args.optDouble("cy")) else defaultCy

        val resolvedStrokes: List<List<OverlayPoint>> = when {
            (shapeKind == DrawShapeKind.POLYLINE || shapeKind == DrawShapeKind.POLYGON) && parsedPoints.size >= 2 -> {
                val pts = if (shapeKind == DrawShapeKind.POLYGON && parsedPoints.first() != parsedPoints.last()) {
                    parsedPoints + parsedPoints.first()
                } else {
                    parsedPoints
                }
                listOf(pts)
            }

            shapeKind == DrawShapeKind.LINE || shapeKind == DrawShapeKind.ARROW -> {
                val pts = when {
                    args.has("x1") && args.has("y1") && args.has("x2") && args.has("y2") -> listOf(
                        OverlayPoint(toPxX(args.optDouble("x1")), toPxY(args.optDouble("y1"))),
                        OverlayPoint(toPxX(args.optDouble("x2")), toPxY(args.optDouble("y2"))),
                    )
                    parsedPoints.size >= 2 -> parsedPoints
                    else -> listOf(
                        OverlayPoint(w * 0.20f, defaultCy),
                        OverlayPoint(w * 0.80f, defaultCy),
                    )
                }
                listOf(pts)
            }

            shapeKind == DrawShapeKind.CIRCLE -> {
                val r = when {
                    args.has("radius") -> scaleLenX(args.optDouble("radius")).coerceIn(24f, min(w, h) * 0.46f)
                    args.has("x1") && args.has("x2") ->
                        (kotlin.math.abs(toPxX(args.optDouble("x2")) - toPxX(args.optDouble("x1"))) / 2f)
                            .coerceIn(24f, min(w, h) * 0.46f)
                    else -> defaultRadius
                }
                val centerX = if (args.has("x1") && args.has("x2") && !args.has("cx")) {
                    (toPxX(args.optDouble("x1")) + toPxX(args.optDouble("x2"))) / 2f
                } else cx
                val centerY = if (args.has("y1") && args.has("y2") && !args.has("cy")) {
                    (toPxY(args.optDouble("y1")) + toPxY(args.optDouble("y2"))) / 2f
                } else cy
                listOf(ellipsePoints(centerX, centerY, r, r, w, h))
            }

            shapeKind == DrawShapeKind.OVAL -> {
                val rx = when {
                    args.has("radius") -> scaleLenX(args.optDouble("radius")).coerceIn(24f, w * 0.46f)
                    args.has("width") -> (scaleLenX(args.optDouble("width")) / 2f).coerceIn(24f, w * 0.46f)
                    else -> defaultRadius * 1.15f
                }
                val ry = when {
                    args.has("radius_y") -> scaleLenY(args.optDouble("radius_y")).coerceIn(24f, h * 0.42f)
                    args.has("height") -> (scaleLenY(args.optDouble("height")) / 2f).coerceIn(24f, h * 0.42f)
                    else -> rx * 0.65f
                }
                listOf(ellipsePoints(cx, cy, rx, ry, w, h))
            }

            shapeKind == DrawShapeKind.RECTANGLE || shapeKind == DrawShapeKind.SQUARE -> {
                val rectBounds = if (args.has("x1") && args.has("y1") && args.has("x2") && args.has("y2")) {
                    val x1 = toPxX(args.optDouble("x1"))
                    val y1 = toPxY(args.optDouble("y1"))
                    val x2 = toPxX(args.optDouble("x2"))
                    val y2 = toPxY(args.optDouble("y2"))
                    floatArrayOf(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
                } else {
                    val side = defaultRadius * 1.7f
                    val boxW = if (args.has("width")) scaleLenX(args.optDouble("width")).coerceIn(40f, w * 0.9f) else side
                    val boxH = if (shapeKind == DrawShapeKind.SQUARE) {
                        boxW
                    } else if (args.has("height")) {
                        scaleLenY(args.optDouble("height")).coerceIn(40f, h * 0.8f)
                    } else {
                        side * 0.68f
                    }
                    val l = (cx - boxW / 2f).coerceIn(12f, w - 52f)
                    val t = (cy - boxH / 2f).coerceIn(24f, h - 64f)
                    floatArrayOf(l, t, (l + boxW).coerceAtMost(w - 12f), (t + boxH).coerceAtMost(h - 24f))
                }
                val (l, t, r, b) = rectBounds
                listOf(
                    listOf(
                        OverlayPoint(l, t),
                        OverlayPoint(r, t),
                        OverlayPoint(r, b),
                        OverlayPoint(l, b),
                        OverlayPoint(l, t),
                    )
                )
            }

            shapeKind == DrawShapeKind.TRIANGLE -> {
                val pts = if (parsedPoints.size >= 3) {
                    parsedPoints.take(3) + parsedPoints.first()
                } else {
                    val bw = if (args.has("width")) scaleLenX(args.optDouble("width")).coerceIn(48f, w * 0.85f) else defaultRadius * 2f
                    val bh = if (args.has("height")) scaleLenY(args.optDouble("height")).coerceIn(48f, h * 0.75f) else defaultRadius * 1.85f
                    val top = OverlayPoint(cx.coerceIn(16f, w - 16f), (cy - bh / 2f).coerceIn(28f, h - 48f))
                    val right = OverlayPoint((cx + bw / 2f).coerceIn(16f, w - 16f), (cy + bh / 2f).coerceIn(40f, h - 28f))
                    val left = OverlayPoint((cx - bw / 2f).coerceIn(16f, w - 16f), (cy + bh / 2f).coerceIn(40f, h - 28f))
                    listOf(top, right, left, top)
                }
                listOf(pts)
            }

            shapeKind == DrawShapeKind.STAR -> {
                val outerR = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(32f, min(w, h) * 0.45f) else defaultRadius
                val innerR = outerR * 0.42f
                listOf(starPoints(cx, cy, outerR, innerR, w, h))
            }

            shapeKind == DrawShapeKind.HOUSE -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(48f, min(w, h) * 0.42f) else defaultRadius * 1.2f
                houseStrokes(cx, cy, r, w, h)
            }

            shapeKind == DrawShapeKind.HEART -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(36f, min(w, h) * 0.42f) else defaultRadius
                listOf(heartPoints(cx, cy, r, w, h))
            }

            shapeKind == DrawShapeKind.CLOUD -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(40f, min(w, h) * 0.42f) else defaultRadius
                listOf(cloudPoints(cx, cy, r, w, h))
            }

            shapeKind == DrawShapeKind.SUN -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(36f, min(w, h) * 0.40f) else defaultRadius * 0.95f
                sunStrokes(cx, cy, r, w, h)
            }

            shapeKind == DrawShapeKind.TREE -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(48f, min(w, h) * 0.42f) else defaultRadius * 1.15f
                treeStrokes(cx, cy, r, w, h)
            }

            shapeKind == DrawShapeKind.CHECKMARK -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(32f, min(w, h) * 0.40f) else defaultRadius * 0.9f
                listOf(
                    listOf(
                        OverlayPoint((cx - r * 0.85f).coerceIn(14f, w - 14f), (cy + r * 0.05f).coerceIn(26f, h - 26f)),
                        OverlayPoint((cx - r * 0.18f).coerceIn(14f, w - 14f), (cy + r * 0.72f).coerceIn(26f, h - 26f)),
                        OverlayPoint((cx + r * 0.95f).coerceIn(14f, w - 14f), (cy - r * 0.75f).coerceIn(26f, h - 26f)),
                    )
                )
            }

            shapeKind == DrawShapeKind.CROSS -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(28f, min(w, h) * 0.40f) else defaultRadius * 0.8f
                listOf(
                    listOf(
                        OverlayPoint((cx - r).coerceIn(14f, w - 14f), (cy - r).coerceIn(26f, h - 26f)),
                        OverlayPoint((cx + r).coerceIn(14f, w - 14f), (cy + r).coerceIn(26f, h - 26f)),
                    ),
                    listOf(
                        OverlayPoint((cx + r).coerceIn(14f, w - 14f), (cy - r).coerceIn(26f, h - 26f)),
                        OverlayPoint((cx - r).coerceIn(14f, w - 14f), (cy + r).coerceIn(26f, h - 26f)),
                    ),
                )
            }

            shapeKind == DrawShapeKind.SMILEY -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(40f, min(w, h) * 0.42f) else defaultRadius
                smileyStrokes(cx, cy, r, w, h)
            }

            shapeKind == DrawShapeKind.DIAMOND -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(32f, min(w, h) * 0.42f) else defaultRadius
                val top = OverlayPoint(cx.coerceIn(14f, w - 14f), (cy - r).coerceIn(26f, h - 26f))
                val right = OverlayPoint((cx + r * 0.82f).coerceIn(14f, w - 14f), cy.coerceIn(26f, h - 26f))
                val bottom = OverlayPoint(cx.coerceIn(14f, w - 14f), (cy + r).coerceIn(26f, h - 26f))
                val left = OverlayPoint((cx - r * 0.82f).coerceIn(14f, w - 14f), cy.coerceIn(26f, h - 26f))
                listOf(listOf(top, right, bottom, left, top))
            }

            shapeKind == DrawShapeKind.HEXAGON -> {
                val r = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(32f, min(w, h) * 0.42f) else defaultRadius
                listOf(regularPolygonPoints(cx, cy, r, sides = 6, w = w, h = h))
            }

            else -> {
                val pts = if (parsedPoints.size >= 2) {
                    parsedPoints
                } else {
                    listOf(
                        OverlayPoint(w * 0.20f, defaultCy),
                        OverlayPoint(w * 0.80f, defaultCy),
                    )
                }
                listOf(pts)
            }
        }

        val resolvedPoints = resolvedStrokes.firstOrNull().orEmpty()
        val rawColor = args.optString("color").trim().ifBlank { "#38BDF8" }
        val strokeDp = args.optDouble("stroke_width", 4.5).toFloat().coerceIn(2f, 16f)
        val filled = args.optBoolean("filled", false)
        val label = args.optString("label").trim().take(36)

        return ScreenDrawingShape(
            kind = shapeKind,
            points = resolvedPoints,
            colorHex = rawColor,
            strokeWidthDp = strokeDp,
            filled = filled,
            label = label,
            strokes = resolvedStrokes,
        )
    }

    private fun parsePointsList(
        args: JSONObject,
        toPxX: (Double) -> Float,
        toPxY: (Double) -> Float,
    ): List<OverlayPoint> {
        val arr = args.optJSONArray("points") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is JSONObject -> {
                        if (item.has("x") && item.has("y")) {
                            add(OverlayPoint(toPxX(item.optDouble("x")), toPxY(item.optDouble("y"))))
                        }
                    }
                    is org.json.JSONArray -> {
                        if (item.length() >= 2) {
                            add(OverlayPoint(toPxX(item.optDouble(0)), toPxY(item.optDouble(1))))
                        }
                    }
                }
            }
        }
    }

    private fun clampPt(x: Float, y: Float, w: Float, h: Float): OverlayPoint =
        OverlayPoint(x.coerceIn(10f, w - 10f), y.coerceIn(22f, h - 22f))

    private fun ellipsePoints(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        w: Float,
        h: Float,
        segments: Int = 44,
    ): List<OverlayPoint> = List(segments + 1) { i ->
        val angle = (2.0 * PI * i) / segments
        clampPt(cx + rx * cos(angle).toFloat(), cy + ry * sin(angle).toFloat(), w, h)
    }

    private fun regularPolygonPoints(
        cx: Float,
        cy: Float,
        radius: Float,
        sides: Int,
        w: Float,
        h: Float,
    ): List<OverlayPoint> = List(sides + 1) { i ->
        val angle = -PI / 2.0 + (2.0 * PI * i) / sides
        clampPt(cx + radius * cos(angle).toFloat(), cy + radius * sin(angle).toFloat(), w, h)
    }

    private fun starPoints(
        cx: Float,
        cy: Float,
        outerR: Float,
        innerR: Float,
        w: Float,
        h: Float,
    ): List<OverlayPoint> {
        val tips = 5
        val total = tips * 2
        return List(total + 1) { i ->
            val r = if (i % 2 == 0) outerR else innerR
            val angle = -PI / 2.0 + (i * PI / tips)
            clampPt(cx + r * cos(angle).toFloat(), cy + r * sin(angle).toFloat(), w, h)
        }
    }

    private fun houseStrokes(cx: Float, cy: Float, r: Float, w: Float, h: Float): List<List<OverlayPoint>> {
        val wallLeft = cx - r * 0.72f
        val wallRight = cx + r * 0.72f
        val wallTop = cy - r * 0.12f
        val wallBottom = cy + r * 0.78f
        val roofPeak = clampPt(cx, cy - r * 0.92f, w, h)
        val bodyStroke = listOf(
            clampPt(wallLeft, wallTop, w, h),
            roofPeak,
            clampPt(wallRight, wallTop, w, h),
            clampPt(wallRight, wallBottom, w, h),
            clampPt(wallLeft, wallBottom, w, h),
            clampPt(wallLeft, wallTop, w, h),
            clampPt(wallRight, wallTop, w, h),
        )
        val doorLeft = cx - r * 0.18f
        val doorRight = cx + r * 0.18f
        val doorTop = cy + r * 0.25f
        val doorStroke = listOf(
            clampPt(doorLeft, wallBottom, w, h),
            clampPt(doorLeft, doorTop, w, h),
            clampPt(doorRight, doorTop, w, h),
            clampPt(doorRight, wallBottom, w, h),
        )
        val winLeft = cx - r * 0.52f
        val winRight = cx - r * 0.28f
        val winTop = cy + r * 0.04f
        val winBottom = cy + r * 0.28f
        val windowStroke = listOf(
            clampPt(winLeft, winTop, w, h),
            clampPt(winRight, winTop, w, h),
            clampPt(winRight, winBottom, w, h),
            clampPt(winLeft, winBottom, w, h),
            clampPt(winLeft, winTop, w, h),
        )
        return listOf(bodyStroke, doorStroke, windowStroke)
    }

    private fun heartPoints(cx: Float, cy: Float, r: Float, w: Float, h: Float, steps: Int = 56): List<OverlayPoint> {
        val scale = r / 16f
        return List(steps + 1) { i ->
            val t = (2.0 * PI * i) / steps
            val sinT = sin(t)
            val rawX = 16.0 * sinT * sinT * sinT
            val rawY = -(13.0 * cos(t) - 5.0 * cos(2.0 * t) - 2.0 * cos(3.0 * t) - cos(4.0 * t))
            clampPt(cx + (rawX.toFloat() * scale), cy + (rawY.toFloat() * scale), w, h)
        }
    }

    private fun cloudPoints(cx: Float, cy: Float, r: Float, w: Float, h: Float): List<OverlayPoint> {
        val pts = mutableListOf<OverlayPoint>()
        val baseY = cy + r * 0.38f
        pts += clampPt(cx - r * 0.85f, baseY, w, h)
        // Left bump
        for (i in 0..8) {
            val a = PI + (PI * i / 8.0)
            pts += clampPt(cx - r * 0.52f + r * 0.36f * cos(a).toFloat(), cy + r * 0.05f + r * 0.36f * sin(a).toFloat(), w, h)
        }
        // Center top bump
        for (i in 0..10) {
            val a = PI * 1.15 + (PI * 0.9 * i / 10.0)
            pts += clampPt(cx + r * 0.44f * cos(a).toFloat(), cy - r * 0.14f + r * 0.44f * sin(a).toFloat(), w, h)
        }
        // Right bump
        for (i in 0..8) {
            val a = -PI * 0.35 + (PI * 0.85 * i / 8.0)
            pts += clampPt(cx + r * 0.54f + r * 0.34f * cos(a).toFloat(), cy + r * 0.06f + r * 0.34f * sin(a).toFloat(), w, h)
        }
        pts += clampPt(cx + r * 0.85f, baseY, w, h)
        pts += clampPt(cx - r * 0.85f, baseY, w, h)
        return pts
    }

    private fun sunStrokes(cx: Float, cy: Float, r: Float, w: Float, h: Float): List<List<OverlayPoint>> {
        val coreR = r * 0.48f
        val innerRay = r * 0.68f
        val outerRay = r * 1.05f
        val strokes = mutableListOf<List<OverlayPoint>>()
        strokes += ellipsePoints(cx, cy, coreR, coreR, w, h, segments = 32)
        for (i in 0 until 8) {
            val a = (2.0 * PI * i) / 8.0
            strokes += listOf(
                clampPt(cx + innerRay * cos(a).toFloat(), cy + innerRay * sin(a).toFloat(), w, h),
                clampPt(cx + outerRay * cos(a).toFloat(), cy + outerRay * sin(a).toFloat(), w, h),
            )
        }
        return strokes
    }

    private fun treeStrokes(cx: Float, cy: Float, r: Float, w: Float, h: Float): List<List<OverlayPoint>> {
        val upperCanopy = listOf(
            clampPt(cx, cy - r * 0.96f, w, h),
            clampPt(cx + r * 0.52f, cy - r * 0.14f, w, h),
            clampPt(cx - r * 0.52f, cy - r * 0.14f, w, h),
            clampPt(cx, cy - r * 0.96f, w, h),
        )
        val lowerCanopy = listOf(
            clampPt(cx, cy - r * 0.42f, w, h),
            clampPt(cx + r * 0.78f, cy + r * 0.34f, w, h),
            clampPt(cx - r * 0.78f, cy + r * 0.34f, w, h),
            clampPt(cx, cy - r * 0.42f, w, h),
        )
        val trunk = listOf(
            clampPt(cx - r * 0.14f, cy + r * 0.34f, w, h),
            clampPt(cx - r * 0.14f, cy + r * 0.90f, w, h),
            clampPt(cx + r * 0.14f, cy + r * 0.90f, w, h),
            clampPt(cx + r * 0.14f, cy + r * 0.34f, w, h),
        )
        return listOf(upperCanopy, lowerCanopy, trunk)
    }

    private fun smileyStrokes(cx: Float, cy: Float, r: Float, w: Float, h: Float): List<List<OverlayPoint>> {
        val face = ellipsePoints(cx, cy, r, r, w, h, segments = 40)
        val eyeR = (r * 0.08f).coerceAtLeast(6f)
        val leftEye = ellipsePoints(cx - r * 0.34f, cy - r * 0.24f, eyeR, eyeR, w, h, segments = 12)
        val rightEye = ellipsePoints(cx + r * 0.34f, cy - r * 0.24f, eyeR, eyeR, w, h, segments = 12)
        val smileSteps = 18
        val smile = List(smileSteps + 1) { i ->
            val angle = PI * 0.18 + (PI * 0.64 * i / smileSteps)
            clampPt(cx + r * 0.52f * cos(angle).toFloat(), cy + r * 0.14f + r * 0.44f * sin(angle).toFloat(), w, h)
        }
        return listOf(face, leftEye, rightEye, smile)
    }
}
