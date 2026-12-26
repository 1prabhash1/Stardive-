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

        val resolvedPoints: List<OverlayPoint> = when {
            (shapeKind == DrawShapeKind.POLYLINE || shapeKind == DrawShapeKind.POLYGON) && parsedPoints.size >= 2 -> {
                if (shapeKind == DrawShapeKind.POLYGON && parsedPoints.first() != parsedPoints.last()) {
                    parsedPoints + parsedPoints.first()
                } else {
                    parsedPoints
                }
            }

            shapeKind == DrawShapeKind.LINE || shapeKind == DrawShapeKind.ARROW -> {
                when {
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
                ellipsePoints(centerX, centerY, r, r, w, h)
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
                ellipsePoints(cx, cy, rx, ry, w, h)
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
                    OverlayPoint(l, t),
                    OverlayPoint(r, t),
                    OverlayPoint(r, b),
                    OverlayPoint(l, b),
                    OverlayPoint(l, t),
                )
            }

            shapeKind == DrawShapeKind.TRIANGLE -> {
                if (parsedPoints.size >= 3) {
                    parsedPoints.take(3) + parsedPoints.first()
                } else {
                    val bw = if (args.has("width")) scaleLenX(args.optDouble("width")).coerceIn(48f, w * 0.85f) else defaultRadius * 2f
                    val bh = if (args.has("height")) scaleLenY(args.optDouble("height")).coerceIn(48f, h * 0.75f) else defaultRadius * 1.85f
                    val top = OverlayPoint(cx.coerceIn(16f, w - 16f), (cy - bh / 2f).coerceIn(28f, h - 48f))
                    val right = OverlayPoint((cx + bw / 2f).coerceIn(16f, w - 16f), (cy + bh / 2f).coerceIn(40f, h - 28f))
                    val left = OverlayPoint((cx - bw / 2f).coerceIn(16f, w - 16f), (cy + bh / 2f).coerceIn(40f, h - 28f))
                    listOf(top, right, left, top)
                }
            }

            shapeKind == DrawShapeKind.STAR -> {
                val outerR = if (args.has("radius")) scaleLenX(args.optDouble("radius")).coerceIn(32f, min(w, h) * 0.45f) else defaultRadius
                val innerR = outerR * 0.42f
                starPoints(cx, cy, outerR, innerR, w, h)
            }

            else -> {
                if (parsedPoints.size >= 2) {
                    parsedPoints
                } else {
                    listOf(
                        OverlayPoint(w * 0.20f, defaultCy),
                        OverlayPoint(w * 0.80f, defaultCy),
                    )
                }
            }
        }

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
        val x = (cx + rx * cos(angle).toFloat()).coerceIn(10f, w - 10f)
        val y = (cy + ry * sin(angle).toFloat()).coerceIn(22f, h - 22f)
        OverlayPoint(x, y)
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
            val x = (cx + r * cos(angle).toFloat()).coerceIn(10f, w - 10f)
            val y = (cy + r * sin(angle).toFloat()).coerceIn(22f, h - 22f)
            OverlayPoint(x, y)
        }
    }
}
