package com.example.core.vision.wavy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Multi-stage image preprocessing engine preserving the original reference surface.
 *
 * Implements:
 * - Adaptive resolution optimization (bounded memory for large canvases)
 * - Polarity normalization (light-on-dark inversion so OCR & baseline detectors stay unified)
 * - Illumination correction (local background estimation via integral image)
 * - Local contrast enhancement (tiled percentile stretch)
 * - Gentle 3x3 denoising (weighted median/Gaussian that keeps thin strokes intact)
 * - Unsharp sharpening
 * - Adaptive thresholding (Bradley/Sauvola integral-image binarization)
 * - 4-point perspective homography warp & rotation deskew with bilinear sampling
 */
class ImagePreprocessingEngine(
    private val maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
) {
    data class PreprocessedBundle(
        val original: GrayscaleSurface,
        val workingScale: Float,
        val normalized: GrayscaleSurface,
        val enhanced: GrayscaleSurface,
        val binaryMask: BooleanArray,
        val binaryWidth: Int,
        val binaryHeight: Int,
        val perspectiveCorrected: Boolean,
        val rotationCorrectedDeg: Float,
    ) {
        fun isInk(x: Int, y: Int): Boolean {
            if (x !in 0 until binaryWidth || y !in 0 until binaryHeight) return false
            return binaryMask[y * binaryWidth + x]
        }

        fun estimateBytes(): Long =
            original.estimateBytes() + normalized.estimateBytes() + enhanced.estimateBytes() + binaryMask.size.toLong()
    }

    /**
     * Full preprocessing pipeline. Always retains [original] untouched as the verification reference.
     */
    fun preprocess(
        original: GrayscaleSurface,
        applyDenoise: Boolean = true,
        applyLocalContrast: Boolean = true,
        applySharpen: Boolean = true,
        invertIfDark: Boolean = true,
        rotateDeg: Float = 0f,
        perspectiveQuad: List<PointF2D> = emptyList(),
    ): PreprocessedBundle {
        val (scaled, scale) = optimizeResolution(original, maxDimensionPx)
        val polarityFixed = if (invertIfDark && isDarkBackground(scaled)) invert(scaled) else scaled

        val geom = when {
            perspectiveQuad.size == 4 -> warpPerspective(
                surface = polarityFixed,
                srcQuad = perspectiveQuad.map { PointF2D(it.x * scale, it.y * scale) },
            )
            abs(rotateDeg) >= 1.5f -> rotateSurface(polarityFixed, -rotateDeg)
            else -> polarityFixed
        }

        val illum = correctIllumination(geom, windowRadius = (min(geom.width, geom.height) / 10).coerceIn(12, 48))
        val denoised = if (applyDenoise) gentleDenoise3x3(illum) else illum
        val contrasted = if (applyLocalContrast) enhanceLocalContrast(denoised, tileSize = 48) else denoised
        val sharpened = if (applySharpen) unsharpMask(contrasted, amount = 0.55f) else contrasted
        val mask = adaptiveThreshold(sharpened, windowRadius = (min(sharpened.width, sharpened.height) / 18).coerceIn(7, 24), bias = 0.10f)

        return PreprocessedBundle(
            original = original,
            workingScale = scale,
            normalized = illum,
            enhanced = sharpened,
            binaryMask = mask,
            binaryWidth = sharpened.width,
            binaryHeight = sharpened.height,
            perspectiveCorrected = perspectiveQuad.size == 4,
            rotationCorrectedDeg = rotateDeg,
        )
    }

    fun isDarkBackground(surface: GrayscaleSurface): Boolean {
        val stepX = max(1, surface.width / 48)
        val stepY = max(1, surface.height / 48)
        var sum = 0.0
        var count = 0
        for (y in 0 until surface.height step stepY) {
            for (x in 0 until surface.width step stepX) {
                sum += surface.pixels[y * surface.width + x]
                count++
            }
        }
        return count > 0 && (sum / count) < 0.42
    }

    fun invert(surface: GrayscaleSurface): GrayscaleSurface {
        val out = FloatArray(surface.pixels.size) { i -> (1f - surface.pixels[i]).coerceIn(0f, 1f) }
        return GrayscaleSurface(surface.width, surface.height, out)
    }

    /** Caps memory and runtime on very large canvases without dropping below legible text scale. */
    fun optimizeResolution(surface: GrayscaleSurface, maxDim: Int = maxDimensionPx): Pair<GrayscaleSurface, Float> {
        val largest = max(surface.width, surface.height)
        if (largest <= maxDim) return surface to 1f
        val scale = maxDim.toFloat() / largest.toFloat()
        val nw = (surface.width * scale).roundToInt().coerceAtLeast(1)
        val nh = (surface.height * scale).roundToInt().coerceAtLeast(1)
        val out = FloatArray(nw * nh)
        for (y in 0 until nh) {
            val sy = (y / scale).coerceIn(0f, (surface.height - 1).toFloat())
            for (x in 0 until nw) {
                val sx = (x / scale).coerceIn(0f, (surface.width - 1).toFloat())
                out[y * nw + x] = surface.sampleBilinear(sx, sy)
            }
        }
        return GrayscaleSurface(nw, nh, out) to scale
    }

    /** Removes uneven shadows and gradients using an integral-image local background map. */
    fun correctIllumination(surface: GrayscaleSurface, windowRadius: Int = 24): GrayscaleSurface {
        val w = surface.width
        val h = surface.height
        val integral = buildIntegralImage(surface)
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = (y - windowRadius).coerceAtLeast(0)
            val y1 = (y + windowRadius).coerceAtMost(h - 1)
            for (x in 0 until w) {
                val x0 = (x - windowRadius).coerceAtLeast(0)
                val x1 = (x + windowRadius).coerceAtMost(w - 1)
                val bg = rectMean(integral, w, x0, y0, x1, y1).coerceAtLeast(0.08f)
                val raw = surface.pixels[y * w + x]
                // Divide by local background to flatten shadows while preserving ink contrast.
                out[y * w + x] = (raw / bg * 0.92f).coerceIn(0f, 1f)
            }
        }
        return GrayscaleSurface(w, h, out)
    }

    /** Local tile contrast stretching so faint/low-res regions remain readable without blowing out clean ones. */
    fun enhanceLocalContrast(surface: GrayscaleSurface, tileSize: Int = 48): GrayscaleSurface {
        val w = surface.width
        val h = surface.height
        val out = FloatArray(w * h)
        var ty = 0
        while (ty < h) {
            val tyEnd = min(h, ty + tileSize)
            var tx = 0
            while (tx < w) {
                val txEnd = min(w, tx + tileSize)
                var minV = 1f
                var maxV = 0f
                for (y in ty until tyEnd) {
                    val row = y * w
                    for (x in tx until txEnd) {
                        val v = surface.pixels[row + x]
                        if (v < minV) minV = v
                        if (v > maxV) maxV = v
                    }
                }
                val span = maxV - minV
                if (span < 0.08f) {
                    for (y in ty until tyEnd) {
                        System.arraycopy(surface.pixels, y * w + tx, out, y * w + tx, txEnd - tx)
                    }
                } else {
                    val invSpan = 1f / span
                    for (y in ty until tyEnd) {
                        val row = y * w
                        for (x in tx until txEnd) {
                            out[row + x] = ((surface.pixels[row + x] - minV) * invSpan).coerceIn(0f, 1f)
                        }
                    }
                }
                tx += tileSize
            }
            ty += tileSize
        }
        return GrayscaleSurface(w, h, out)
    }

    /** Gentle 3x3 weighted smoothing (preserves thin character strokes while suppressing speckle noise). */
    fun gentleDenoise3x3(surface: GrayscaleSurface): GrayscaleSurface {
        val w = surface.width
        val h = surface.height
        if (w < 3 || h < 3) return surface
        val out = FloatArray(w * h)
        val p = surface.pixels
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    out[y * w + x] = p[y * w + x]
                } else {
                    val c = p[y * w + x] * 4f
                    val cross = p[(y - 1) * w + x] + p[(y + 1) * w + x] + p[y * w + x - 1] + p[y * w + x + 1]
                    val diag = p[(y - 1) * w + x - 1] + p[(y - 1) * w + x + 1] + p[(y + 1) * w + x - 1] + p[(y + 1) * w + x + 1]
                    out[y * w + x] = ((c + cross * 2f + diag) / 16f).coerceIn(0f, 1f)
                }
            }
        }
        return GrayscaleSurface(w, h, out)
    }

    /** Light unsharp mask enhancing edges of small glyphs and punctuation. */
    fun unsharpMask(surface: GrayscaleSurface, amount: Float = 0.5f): GrayscaleSurface {
        val blur = gentleDenoise3x3(surface)
        val out = FloatArray(surface.pixels.size)
        for (i in out.indices) {
            val v = surface.pixels[i] + amount * (surface.pixels[i] - blur.pixels[i])
            out[i] = v.coerceIn(0f, 1f)
        }
        return GrayscaleSurface(surface.width, surface.height, out)
    }

    /** Bradley adaptive thresholding using integral image: returns true for ink pixels. */
    fun adaptiveThreshold(
        surface: GrayscaleSurface,
        windowRadius: Int = 12,
        bias: Float = 0.10f,
    ): BooleanArray {
        val w = surface.width
        val h = surface.height
        val integral = buildIntegralImage(surface)
        val mask = BooleanArray(w * h)
        for (y in 0 until h) {
            val y0 = (y - windowRadius).coerceAtLeast(0)
            val y1 = (y + windowRadius).coerceAtMost(h - 1)
            for (x in 0 until w) {
                val x0 = (x - windowRadius).coerceAtLeast(0)
                val x1 = (x + windowRadius).coerceAtMost(w - 1)
                val localMean = rectMean(integral, w, x0, y0, x1, y1)
                val v = surface.pixels[y * w + x]
                // Require both local darkness drop and absolute ink margin so blank white tiles stay clean.
                mask[y * w + x] = v < (localMean - bias) && v < 0.72f
            }
        }
        return mask
    }

    /** Rotates surface around its center by [angleDeg] clockwise using bilinear sampling. */
    fun rotateSurface(surface: GrayscaleSurface, angleDeg: Float): GrayscaleSurface {
        if (abs(angleDeg) < 0.25f) return surface
        val rad = Math.toRadians(angleDeg.toDouble())
        val cosA = kotlin.math.cos(rad).toFloat()
        val sinA = kotlin.math.sin(rad).toFloat()
        val w = surface.width
        val h = surface.height
        val nw = (abs(w * cosA) + abs(h * sinA)).roundToInt().coerceAtLeast(w)
        val nh = (abs(w * sinA) + abs(h * cosA)).roundToInt().coerceAtLeast(h)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val ncx = nw * 0.5f
        val ncy = nh * 0.5f
        val out = FloatArray(nw * nh)
        for (y in 0 until nh) {
            val dy = y - ncy
            for (x in 0 until nw) {
                val dx = x - ncx
                val sx = dx * cosA + dy * sinA + cx
                val sy = -dx * sinA + dy * cosA + cy
                out[y * nw + x] = surface.sampleBilinear(sx, sy, outOfBounds = 1f)
            }
        }
        return GrayscaleSurface(nw, nh, out)
    }

    /**
     * Inverse 4-point homography perspective rectification.
     * [srcQuad] must be ordered: top-left, top-right, bottom-right, bottom-left.
     */
    fun warpPerspective(
        surface: GrayscaleSurface,
        srcQuad: List<PointF2D>,
    ): GrayscaleSurface {
        if (srcQuad.size != 4) return surface
        val tl = srcQuad[0]
        val tr = srcQuad[1]
        val br = srcQuad[2]
        val bl = srcQuad[3]
        val topW = dist(tl, tr)
        val botW = dist(bl, br)
        val leftH = dist(tl, bl)
        val rightH = dist(tr, br)
        val outW = max(topW, botW).roundToInt().coerceIn(32, maxDimensionPx)
        val outH = max(leftH, rightH).roundToInt().coerceIn(32, maxDimensionPx)

        val dstQuad = listOf(
            PointF2D(0f, 0f),
            PointF2D((outW - 1).toFloat(), 0f),
            PointF2D((outW - 1).toFloat(), (outH - 1).toFloat()),
            PointF2D(0f, (outH - 1).toFloat()),
        )
        // Compute inverse homography mapping dst -> src.
        val hMat = computeHomography(dstQuad, srcQuad) ?: return surface
        val out = FloatArray(outW * outH)
        for (y in 0 until outH) {
            for (x in 0 until outW) {
                val denom = hMat[6] * x + hMat[7] * y + 1.0
                if (abs(denom) < 1e-6) {
                    out[y * outW + x] = 1f
                    continue
                }
                val sx = ((hMat[0] * x + hMat[1] * y + hMat[2]) / denom).toFloat()
                val sy = ((hMat[3] * x + hMat[4] * y + hMat[5]) / denom).toFloat()
                out[y * outW + x] = surface.sampleBilinear(sx, sy, outOfBounds = 1f)
            }
        }
        return GrayscaleSurface(outW, outH, out)
    }

    /** Solves 8x8 linear system for projective homography mapping [from] -> [to]. */
    fun computeHomography(from: List<PointF2D>, to: List<PointF2D>): DoubleArray? {
        if (from.size != 4 || to.size != 4) return null
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val sx = from[i].x.toDouble()
            val sy = from[i].y.toDouble()
            val dx = to[i].x.toDouble()
            val dy = to[i].y.toDouble()
            val r0 = i * 2
            a[r0][0] = sx; a[r0][1] = sy; a[r0][2] = 1.0
            a[r0][6] = -dx * sx; a[r0][7] = -dx * sy; a[r0][8] = dx
            val r1 = r0 + 1
            a[r1][3] = sx; a[r1][4] = sy; a[r1][5] = 1.0
            a[r1][6] = -dy * sx; a[r1][7] = -dy * sy; a[r1][8] = dy
        }
        return solveGaussian(a, 8)
    }

    private fun dist(p1: PointF2D, p2: PointF2D): Float {
        val dx = p2.x - p1.x
        val dy = p2.y - p1.y
        return sqrt(dx * dx + dy * dy)
    }

    companion object {
        const val DEFAULT_MAX_DIMENSION_PX = 1600

        fun buildIntegralImage(surface: GrayscaleSurface): DoubleArray {
            val w = surface.width
            val h = surface.height
            val stride = w + 1
            val integral = DoubleArray((w + 1) * (h + 1))
            for (y in 1..h) {
                var rowSum = 0.0
                val srcRow = (y - 1) * w
                val dstRow = y * stride
                val prevRow = (y - 1) * stride
                for (x in 1..w) {
                    rowSum += surface.pixels[srcRow + x - 1]
                    integral[dstRow + x] = integral[prevRow + x] + rowSum
                }
            }
            return integral
        }

        fun rectMean(integral: DoubleArray, width: Int, x0: Int, y0: Int, x1: Int, y1: Int): Float {
            val stride = width + 1
            val sum = integral[(y1 + 1) * stride + (x1 + 1)] -
                integral[y0 * stride + (x1 + 1)] -
                integral[(y1 + 1) * stride + x0] +
                integral[y0 * stride + x0]
            val area = ((x1 - x0 + 1) * (y1 - y0 + 1)).coerceAtLeast(1)
            return (sum / area).toFloat()
        }

        /** Solves an n x n augmented matrix [n][n+1] via Gaussian elimination with partial pivoting. */
        fun solveGaussian(aug: Array<DoubleArray>, n: Int): DoubleArray? {
            for (col in 0 until n) {
                var pivot = col
                for (r in col + 1 until n) {
                    if (abs(aug[r][col]) > abs(aug[pivot][col])) pivot = r
                }
                if (abs(aug[pivot][col]) < 1e-10) return null
                val tmp = aug[col]
                aug[col] = aug[pivot]
                aug[pivot] = tmp
                val div = aug[col][col]
                for (j in col..n) aug[col][j] /= div
                for (r in 0 until n) {
                    if (r == col) continue
                    val factor = aug[r][col]
                    for (j in col..n) aug[r][j] -= factor * aug[col][j]
                }
            }
            return DoubleArray(n) { i -> aug[i][n] }
        }
    }
}
