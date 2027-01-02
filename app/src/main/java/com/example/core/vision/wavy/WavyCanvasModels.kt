package com.example.core.vision.wavy

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.execution.VerificationVerdict
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Geometric classification detected by [CanvasDetectionController].
 */
enum class CanvasGeometryType(val label: String) {
    FLAT("Flat"),
    HORIZONTALLY_WAVY("Horizontally wavy"),
    VERTICALLY_CURVED("Vertically curved"),
    PERSPECTIVE_DISTORTED("Perspective distorted"),
    ROTATED("Rotated"),
    IRREGULAR_MIXED("Irregular or mixed distortion"),
}

enum class WritingDirection(val label: String) {
    LTR("Left-to-right"),
    RTL("Right-to-left"),
    TOP_TO_BOTTOM("Top-to-bottom"),
    MIXED("Mixed"),
}

enum class RecognitionEngineMode(val wire: String) {
    ONLINE("online"),
    OFFLINE("offline"),
}

data class PointF2D(val x: Float, val y: Float)

data class RectBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun intersectionArea(other: RectBounds): Float {
        val ix1 = max(left, other.left)
        val iy1 = max(top, other.top)
        val ix2 = min(right, other.right)
        val iy2 = min(bottom, other.bottom)
        if (ix2 <= ix1 || iy2 <= iy1) return 0f
        return (ix2 - ix1) * (iy2 - iy1)
    }

    fun iou(other: RectBounds): Float {
        val inter = intersectionArea(other)
        if (inter <= 0f) return 0f
        val union = (width * height) + (other.width * height) - inter
        return if (union > 0f) inter / union else 0f
    }

    fun expand(dx: Float, dy: Float, maxW: Float, maxH: Float): RectBounds = RectBounds(
        left = (left - dx).coerceIn(0f, maxW),
        top = (top - dy).coerceIn(0f, maxH),
        right = (right + dx).coerceIn(0f, maxW),
        bottom = (bottom + dy).coerceIn(0f, maxH),
    )

    fun toIntClamped(maxW: Int, maxH: Int): IntArray {
        val l = left.roundToInt().coerceIn(0, (maxW - 1).coerceAtLeast(0))
        val t = top.roundToInt().coerceIn(0, (maxH - 1).coerceAtLeast(0))
        val r = right.roundToInt().coerceIn(l + 1, maxW.coerceAtLeast(l + 1))
        val b = bottom.roundToInt().coerceIn(t + 1, maxH.coerceAtLeast(t + 1))
        return intArrayOf(l, t, r, b)
    }
}

/**
 * Compact normalized grayscale luminance surface (0f = black ink, 1f = white paper).
 * Keeps preprocessing and geometric unwarping fast, pure-Kotlin, and deterministic in tests.
 */
class GrayscaleSurface(
    val width: Int,
    val height: Int,
    val pixels: FloatArray,
) {
    init {
        require(width > 0 && height > 0) { "Surface dimensions must be positive" }
        require(pixels.size == width * height) { "Pixel buffer size mismatch" }
    }

    fun get(x: Int, y: Int): Float {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return pixels[cy * width + cx]
    }

    /** Bilinear interpolation sampling preserving smooth strokes during curved unwarping. */
    fun sampleBilinear(x: Float, y: Float, outOfBounds: Float = 1f): Float {
        if (x < 0f || y < 0f || x > (width - 1).toFloat() || y > (height - 1).toFloat()) {
            return outOfBounds
        }
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val fx = x - x0
        val fy = y - y0
        val p00 = pixels[y0 * width + x0]
        val p10 = pixels[y0 * width + x1]
        val p01 = pixels[y1 * width + x0]
        val p11 = pixels[y1 * width + x1]
        val top = p00 + (p10 - p00) * fx
        val bot = p01 + (p11 - p01) * fx
        return (top + (bot - top) * fy).coerceIn(0f, 1f)
    }

    fun crop(bounds: RectBounds): GrayscaleSurface {
        val (l, t, r, b) = bounds.toIntClamped(width, height)
        val cw = (r - l).coerceAtLeast(1)
        val ch = (b - t).coerceAtLeast(1)
        val out = FloatArray(cw * ch)
        for (row in 0 until ch) {
            System.arraycopy(pixels, (t + row) * width + l, out, row * cw, cw)
        }
        return GrayscaleSurface(cw, ch, out)
    }

    fun estimateBytes(): Long = pixels.size.toLong() * 4L

    fun toBitmap(): Bitmap {
        val argb = IntArray(width * height)
        for (i in pixels.indices) {
            val v = (pixels[i].coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
            argb[i] = Color.argb(255, v, v, v)
        }
        return Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
    }

    companion object {
        fun fromBitmap(bitmap: Bitmap): GrayscaleSurface {
            val w = bitmap.width
            val h = bitmap.height
            val argb = IntArray(w * h)
            bitmap.getPixels(argb, 0, w, 0, 0, w, h)
            val lum = FloatArray(w * h)
            for (i in argb.indices) {
                val c = argb[i]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                lum[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            }
            return GrayscaleSurface(w, h, lum)
        }
    }
}

/**
 * Connected ink component used for geometry analysis, baseline fitting, and line separation.
 */
data class InkComponent(
    val id: Int,
    val bounds: RectBounds,
    val centroidX: Float,
    val centroidY: Float,
    val area: Int,
)

/**
 * Fitted curved baseline supporting both polynomial (`sum_k poly[k] * x^k`) and piecewise
 * spline interpolation for sinusoidal/multi-bend text lines.
 */
data class CurvedBaseline(
    val lineId: String,
    val columnIndex: Int,
    val lineIndex: Int,
    val bounds: RectBounds,
    val estimatedHeight: Float,
    /** Sampled ordered points along the curved center/baseline from left to right (or top to bottom). */
    val splinePoints: List<PointF2D>,
    /** Least-squares polynomial coefficients in normalized x ∈ [0,1] (c0 + c1*u + c2*u^2 + c3*u^3). */
    val polyCoeffs: DoubleArray,
    /** Residual RMS error (px) relative to a straight horizontal line — detects wave/arch. */
    val waveAmplitudePx: Float,
    /** Mean tangent angle in degrees along the line. */
    val meanAngleDeg: Float,
    /** Max change in tangent angle across the line (degrees) — detects curvature bends. */
    val maxBendDeg: Float,
    val isVertical: Boolean = false,
) {
    /** Evaluates y(x) using piecewise linear interpolation over fitted spline points, falling back to polynomial. */
    fun evalY(x: Float): Float {
        if (splinePoints.isEmpty()) return bounds.centerY
        if (splinePoints.size == 1) return splinePoints.first().y
        if (x <= splinePoints.first().x) return splinePoints.first().y
        if (x >= splinePoints.last().x) return splinePoints.last().y
        for (i in 0 until splinePoints.size - 1) {
            val p0 = splinePoints[i]
            val p1 = splinePoints[i + 1]
            if (x >= p0.x && x <= p1.x) {
                val dx = (p1.x - p0.x).coerceAtLeast(1e-4f)
                val t = (x - p0.x) / dx
                return p0.y + (p1.y - p0.y) * t
            }
        }
        val u = ((x - bounds.left) / bounds.width.coerceAtLeast(1f)).toDouble()
        var y = 0.0
        var pow = 1.0
        for (c in polyCoeffs) {
            y += c * pow
            pow *= u
        }
        return y.toFloat()
    }

    /** Evaluates local tangent slope dy/dx at canvas coordinate x. */
    fun evalSlope(x: Float): Float {
        val delta = (bounds.width * 0.02f).coerceIn(2f, 12f)
        val y0 = evalY((x - delta).coerceAtLeast(bounds.left))
        val y1 = evalY((x + delta).coerceAtMost(bounds.right))
        val dx = (min(x + delta, bounds.right) - max(x - delta, bounds.left)).coerceAtLeast(1f)
        return (y1 - y0) / dx
    }
}

data class ColumnRegion(
    val index: Int,
    val bounds: RectBounds,
)

data class PipelinePlan(
    val applyPerspectiveCorrection: Boolean,
    val applyRotationDeskew: Boolean,
    val applyCurvedBaselineFlattening: Boolean,
    val applyAdaptiveThreshold: Boolean,
    val applyLocalContrastBoost: Boolean,
    val applyDenoise: Boolean,
    val enableTiling: Boolean,
    val targetPasses: Int,
)

data class CanvasStructure(
    val originalWidth: Int,
    val originalHeight: Int,
    val canvasBounds: RectBounds,
    val geometryType: CanvasGeometryType,
    val writingDirection: WritingDirection,
    val dominantAngleDeg: Float,
    val perspectiveSkewRatio: Float,
    val waveAmplitudePx: Float,
    val verticalCurveScore: Float,
    val unevenSpacingScore: Float,
    val estimatedLineHeightPx: Float,
    val columns: List<ColumnRegion>,
    val textRegions: List<RectBounds>,
    val paragraphCount: Int,
    /** Estimated 4-corner trapezoid quad in TL, TR, BR, BL order when perspective distorted. */
    val perspectiveQuad: List<PointF2D>,
    val pipelinePlan: PipelinePlan,
    val isDarkBackground: Boolean,
)

/**
 * Overlapping local region cut from a curved line or tile with original canvas coordinates preserved.
 */
data class LocalTextRegion(
    val regionId: String,
    val lineId: String,
    val columnIndex: Int,
    val lineIndex: Int,
    val sliceIndex: Int,
    val originalBounds: RectBounds,
    val overlapLeftPx: Float,
    val overlapRightPx: Float,
    val baseline: CurvedBaseline?,
    val correctedSurface: GrayscaleSurface,
    val isEquationCandidate: Boolean = false,
)

data class OcrWord(
    val text: String,
    val originalBounds: RectBounds,
    val confidence: Float,
    val passIndex: Int,
    val engineName: String,
    val regionId: String,
    val isUnclear: Boolean = false,
    val isEquationToken: Boolean = false,
)

data class OcrPassResult(
    val passIndex: Int,
    val passName: String,
    val engineName: String,
    val words: List<OcrWord>,
    val averageConfidence: Float,
    val durationMs: Long,
)

data class OcrConflict(
    val regionId: String,
    val bounds: RectBounds,
    val candidates: List<Pair<String, Float>>,
    val resolvedText: String,
    val markedUnclear: Boolean,
)

data class ReconstructedLine(
    val lineId: String,
    val columnIndex: Int,
    val lineIndex: Int,
    val bounds: RectBounds,
    val words: List<OcrWord>,
    val text: String,
    val confidence: Float,
    val isParagraphBreakAfter: Boolean,
    val isEquationLine: Boolean,
)

data class VerificationCheckItem(
    val checkName: String,
    val passed: Boolean,
    val detail: String,
)

data class WavyVerificationReport(
    val verdict: VerificationVerdict,
    val checks: List<VerificationCheckItem>,
    val problematicRegionIds: List<String>,
    val conflicts: List<OcrConflict>,
    val missingRegionsCount: Int,
    val duplicateTokensRemoved: Int,
    val unclearTokenCount: Int,
    val recognitionConfidence: Float,
    val summary: String,
)

data class WavyReadMetrics(
    val processingTimeMs: Long,
    val estimatedMemoryBytes: Long,
    val passCount: Int,
    val totalRegions: Int,
    val cachedRegionHits: Int,
    val earlyStopped: Boolean,
    val missingRegions: Int,
    val duplicateCount: Int,
    val averageConfidence: Float,
    val characterErrorRate: Double? = null,
    val wordErrorRate: Double? = null,
)

data class CanvasReadResult(
    val extractedText: String,
    val paragraphs: List<String>,
    val lines: List<ReconstructedLine>,
    val structure: CanvasStructure,
    val passes: List<OcrPassResult>,
    val verification: WavyVerificationReport,
    val metrics: WavyReadMetrics,
    val engineMode: RecognitionEngineMode,
    val ocrEngineSummary: String,
    val unclearRegionIds: List<String>,
    val isLongDocument: Boolean = false,
    val savedDocumentId: String? = null,
    val errorMessage: String? = null,
) {
    /** Honest status string: never claims 100% accuracy without verified evidence. */
    fun buildSpokenSummary(maxChars: Int = 500): String {
        if (!errorMessage.isNullOrBlank()) return errorMessage
        val confPct = (verification.recognitionConfidence * 100f).roundToInt().coerceIn(0, 100)
        val header = "${structure.geometryType.label} canvas (${verification.verdict.name.lowercase()}, ~${confPct}% OCR confidence):"
        val body = extractedText.ifBlank { "[unclear]" }
        val full = "$header $body"
        return if (full.length <= maxChars) full else full.take(maxChars - 1) + "…"
    }
}
