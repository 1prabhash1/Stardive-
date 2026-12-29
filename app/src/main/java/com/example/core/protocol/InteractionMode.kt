package com.example.core.protocol

/**
 * Controls how Stardive responds while talking:
 * - [ACT]: Performs phone actions directly and shows an animated floating pointer.
 * - [HINT]: Never touches the screen; encircles the relevant UI elements to guide the user.
 */
enum class InteractionMode(
    val wire: String,
    val label: String,
    val shortHint: String,
) {
    ACT(
        wire = "act",
        label = "Act",
        shortHint = "Pointer clicks & types for you",
    ),
    HINT(
        wire = "hint",
        label = "Hint",
        shortHint = "Circles where to tap without touching",
    );

    companion object {
        fun fromWire(raw: String?): InteractionMode =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: ACT
    }
}

/** One glowing circle/ring overlay box displayed over an element in Hint mode. */
data class ScreenHintBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val number: Int,
    val label: String = "",
)

/** One directional swipe visualization (used for both Act pointer swipes and Hint arrows). */
data class SwipeVisual(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val isHint: Boolean = false,
    val label: String = "",
)

/** One 2D coordinate point on screen (in pixels). */
data class OverlayPoint(
    val x: Float,
    val y: Float,
)

enum class DrawShapeKind(val wire: String) {
    LINE("line"),
    ARROW("arrow"),
    CIRCLE("circle"),
    OVAL("oval"),
    RECTANGLE("rectangle"),
    SQUARE("square"),
    TRIANGLE("triangle"),
    STAR("star"),
    HOUSE("house"),
    HEART("heart"),
    CLOUD("cloud"),
    SUN("sun"),
    TREE("tree"),
    CHECKMARK("checkmark"),
    CROSS("cross"),
    SMILEY("smiley"),
    DIAMOND("diamond"),
    HEXAGON("hexagon"),
    POLYLINE("polyline"),
    POLYGON("polygon");

    companion object {
        fun parse(raw: String?): DrawShapeKind? {
            val clean = raw.orEmpty().trim().lowercase().replace("-", "_").replace(" ", "_")
            return when (clean) {
                "rect", "box", "bounded_box" -> RECTANGLE
                "freehand", "path", "curve", "stroke", "scribble" -> POLYLINE
                "ellipse" -> OVAL
                "home", "cottage" -> HOUSE
                "check", "tick" -> CHECKMARK
                "x", "x_mark" -> CROSS
                "smile", "face", "smiley_face", "happy" -> SMILEY
                "rhombus" -> DIAMOND
                else -> entries.firstOrNull { it.wire == clean }
            }
        }
    }
}

/** One line or geometric shape drawn on screen overlay (or traced via pointer/gesture). */
data class ScreenDrawingShape(
    val kind: DrawShapeKind,
    val points: List<OverlayPoint>,
    val colorHex: String = "#38BDF8",
    val strokeWidthDp: Float = 4.5f,
    val filled: Boolean = false,
    val label: String = "",
    val strokes: List<List<OverlayPoint>> = emptyList(),
) {
    fun allStrokes(): List<List<OverlayPoint>> =
        if (strokes.isNotEmpty()) strokes else if (points.isNotEmpty()) listOf(points) else emptyList()
}

