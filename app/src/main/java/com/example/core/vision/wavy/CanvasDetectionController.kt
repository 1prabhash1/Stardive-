package com.example.core.vision.wavy

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Controller 1 of the Wavy Canvas Reading Engine — CANVAS DETECTION CONTROLLER.
 *
 * Analyzes canvas structure BEFORE reading any text:
 * - Boundaries, text regions, paragraph breaks, columns, writing direction
 * - Dominant rotation angle (projection-profile variance sweep)
 * - Perspective trapezoid skew ratio (top vs bottom / left vs right ink extent)
 * - Horizontal wavy baseline oscillation vs vertical curvature
 * - Uneven spacing score
 *
 * Classifies geometry into one of the 6 [CanvasGeometryType] categories and produces
 * an adaptive [PipelinePlan].
 */
class CanvasDetectionController(
    private val preprocessor: ImagePreprocessingEngine = ImagePreprocessingEngine(),
) {
    fun analyze(
        surface: GrayscaleSurface,
        writingDirectionHint: WritingDirection? = null,
    ): CanvasStructure {
        val isDark = preprocessor.isDarkBackground(surface)
        val working = if (isDark) preprocessor.invert(surface) else surface
        val (scaled, scale) = preprocessor.optimizeResolution(working, maxDim = 960)
        val illum = preprocessor.correctIllumination(scaled, windowRadius = (min(scaled.width, scaled.height) / 10).coerceIn(10, 32))
        val mask = preprocessor.adaptiveThreshold(illum, windowRadius = (min(scaled.width, scaled.height) / 18).coerceIn(6, 20), bias = 0.11f)
        val w = scaled.width
        val h = scaled.height

        val canvasBoundsScaled = detectCanvasBounds(mask, w, h)
        val components = extractInkComponents(mask, w, h, maxComponents = 2200)
        val columnsScaled = detectColumns(mask, w, h, canvasBoundsScaled)
        val textRegionsScaled = detectTextRegions(components, canvasBoundsScaled)
        val estLineHeight = estimateMedianHeight(components).coerceAtLeast(6f)
        val angleDeg = estimateDominantAngleDeg(components, w, h, canvasBoundsScaled)
        val perspectiveInfo = estimatePerspectiveSkew(components, canvasBoundsScaled)
        val verticalCurveScore = estimateVerticalCurveScore(components, mask, w, h, canvasBoundsScaled)
        val waveAmplitudeScaled = estimateHorizontalWaveAmplitude(components, columnsScaled, estLineHeight)
        val unevenSpacingScore = estimateUnevenSpacing(components)
        val paragraphCount = estimateParagraphCount(components, estLineHeight)

        // Convert key metrics back to original coordinate space.
        val inv = if (scale > 0f) 1f / scale else 1f
        val canvasBounds = scaleBounds(canvasBoundsScaled, inv)
        val columns = columnsScaled.map { ColumnRegion(it.index, scaleBounds(it.bounds, inv)) }
        val textRegions = textRegionsScaled.map { scaleBounds(it, inv) }
        val waveAmplitudePx = waveAmplitudeScaled * inv
        val lineHeightPx = estLineHeight * inv
        val quad = perspectiveInfo.quad.map { PointF2D(it.x * inv, it.y * inv) }

        val geometry = classifyGeometry(
            dominantAngleDeg = angleDeg,
            perspectiveSkewRatio = perspectiveInfo.skewRatio,
            waveAmplitudePx = waveAmplitudePx,
            lineHeightPx = lineHeightPx,
            verticalCurveScore = verticalCurveScore,
            unevenSpacingScore = unevenSpacingScore,
            columnCount = columns.size,
        )

        val direction = writingDirectionHint ?: when {
            geometry == CanvasGeometryType.VERTICALLY_CURVED && isPredominantlyVertical(mask, w, h, canvasBoundsScaled) ->
                WritingDirection.TOP_TO_BOTTOM
            else -> WritingDirection.LTR
        }

        val plan = buildPipelinePlan(geometry, surface.width, surface.height)

        return CanvasStructure(
            originalWidth = surface.width,
            originalHeight = surface.height,
            canvasBounds = canvasBounds,
            geometryType = geometry,
            writingDirection = direction,
            dominantAngleDeg = angleDeg,
            perspectiveSkewRatio = perspectiveInfo.skewRatio,
            waveAmplitudePx = waveAmplitudePx,
            verticalCurveScore = verticalCurveScore,
            unevenSpacingScore = unevenSpacingScore,
            estimatedLineHeightPx = lineHeightPx,
            columns = columns,
            textRegions = textRegions,
            paragraphCount = paragraphCount,
            perspectiveQuad = quad,
            pipelinePlan = plan,
            isDarkBackground = isDark,
        )
    }

    fun classifyGeometry(
        dominantAngleDeg: Float,
        perspectiveSkewRatio: Float,
        waveAmplitudePx: Float,
        lineHeightPx: Float,
        verticalCurveScore: Float,
        unevenSpacingScore: Float,
        columnCount: Int,
    ): CanvasGeometryType {
        val normWave = waveAmplitudePx / lineHeightPx.coerceAtLeast(8f)
        val hasRotation = abs(dominantAngleDeg) >= 5.0f
        val hasPerspective = perspectiveSkewRatio >= 0.14f
        val hasWave = normWave >= 0.30f
        val hasVerticalCurve = verticalCurveScore >= 0.38f
        val flags = listOf(hasRotation, hasPerspective, hasWave, hasVerticalCurve).count { it }

        return when {
            flags >= 2 || (hasWave && unevenSpacingScore >= 0.58f && columnCount >= 2) ->
                CanvasGeometryType.IRREGULAR_MIXED
            hasPerspective -> CanvasGeometryType.PERSPECTIVE_DISTORTED
            hasVerticalCurve && !hasWave -> CanvasGeometryType.VERTICALLY_CURVED
            hasWave -> CanvasGeometryType.HORIZONTALLY_WAVY
            hasRotation -> CanvasGeometryType.ROTATED
            else -> CanvasGeometryType.FLAT
        }
    }

    private fun buildPipelinePlan(
        geometry: CanvasGeometryType,
        width: Int,
        height: Int,
    ): PipelinePlan {
        val isLarge = width * height > 900_000
        return when (geometry) {
            CanvasGeometryType.FLAT -> PipelinePlan(
                applyPerspectiveCorrection = false,
                applyRotationDeskew = false,
                applyCurvedBaselineFlattening = false,
                applyAdaptiveThreshold = true,
                applyLocalContrastBoost = true,
                applyDenoise = false,
                enableTiling = isLarge,
                targetPasses = 2,
            )
            CanvasGeometryType.ROTATED -> PipelinePlan(
                applyPerspectiveCorrection = false,
                applyRotationDeskew = true,
                applyCurvedBaselineFlattening = false,
                applyAdaptiveThreshold = true,
                applyLocalContrastBoost = true,
                applyDenoise = true,
                enableTiling = isLarge,
                targetPasses = 3,
            )
            CanvasGeometryType.PERSPECTIVE_DISTORTED -> PipelinePlan(
                applyPerspectiveCorrection = true,
                applyRotationDeskew = false,
                applyCurvedBaselineFlattening = true,
                applyAdaptiveThreshold = true,
                applyLocalContrastBoost = true,
                applyDenoise = true,
                enableTiling = isLarge,
                targetPasses = 4,
            )
            CanvasGeometryType.HORIZONTALLY_WAVY,
            CanvasGeometryType.VERTICALLY_CURVED -> PipelinePlan(
                applyPerspectiveCorrection = false,
                applyRotationDeskew = false,
                applyCurvedBaselineFlattening = true,
                applyAdaptiveThreshold = true,
                applyLocalContrastBoost = true,
                applyDenoise = true,
                enableTiling = isLarge,
                targetPasses = 5,
            )
            CanvasGeometryType.IRREGULAR_MIXED -> PipelinePlan(
                applyPerspectiveCorrection = true,
                applyRotationDeskew = true,
                applyCurvedBaselineFlattening = true,
                applyAdaptiveThreshold = true,
                applyLocalContrastBoost = true,
                applyDenoise = true,
                enableTiling = isLarge,
                targetPasses = 5,
            )
        }
    }

    /** Connected components (4-connected BFS with bounding-box pruning). */
    fun extractInkComponents(
        mask: BooleanArray,
        w: Int,
        h: Int,
        maxComponents: Int = 2200,
    ): List<InkComponent> {
        val visited = BooleanArray(w * h)
        val components = ArrayList<InkComponent>()
        val queue = IntArray(w * h / 4 + 128)
        var nextId = 0

        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x
                if (!mask[idx] || visited[idx]) continue
                var head = 0
                var tail = 0
                queue[tail++] = idx
                visited[idx] = true
                var minX = x; var maxX = x; var minY = y; var maxY = y
                var sumX = 0.0; var sumY = 0.0; var area = 0
                while (head < tail) {
                    val cur = queue[head++]
                    val cy = cur / w
                    val cx = cur - cy * w
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy
                    sumX += cx
                    sumY += cy
                    area++
                    if (tail + 4 < queue.size) {
                        if (cx > 0 && mask[cur - 1] && !visited[cur - 1]) { visited[cur - 1] = true; queue[tail++] = cur - 1 }
                        if (cx + 1 < w && mask[cur + 1] && !visited[cur + 1]) { visited[cur + 1] = true; queue[tail++] = cur + 1 }
                        if (cy > 0 && mask[cur - w] && !visited[cur - w]) { visited[cur - w] = true; queue[tail++] = cur - w }
                        if (cy + 1 < h && mask[cur + w] && !visited[cur + w]) { visited[cur + w] = true; queue[tail++] = cur + w }
                    }
                }
                val bw = (maxX - minX + 1).toFloat()
                val bh = (maxY - minY + 1).toFloat()
                // Drop tiny dust speckles and full-page border frames.
                if (area >= 4 && bw < w * 0.92f && bh < h * 0.85f) {
                    components.add(
                        InkComponent(
                            id = nextId++,
                            bounds = RectBounds(minX.toFloat(), minY.toFloat(), (maxX + 1).toFloat(), (maxY + 1).toFloat()),
                            centroidX = (sumX / area).toFloat(),
                            centroidY = (sumY / area).toFloat(),
                            area = area,
                        ),
                    )
                    if (components.size >= maxComponents) return components
                }
            }
        }
        return components
    }

    private fun detectCanvasBounds(mask: BooleanArray, w: Int, h: Int): RectBounds {
        var minX = w; var minY = h; var maxX = 0; var maxY = 0; var found = false
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (mask[row + x]) {
                    found = true
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (!found) return RectBounds(0f, 0f, w.toFloat(), h.toFloat())
        return RectBounds(minX.toFloat(), minY.toFloat(), (maxX + 1).toFloat(), (maxY + 1).toFloat())
    }

    /** Detects wide vertical whitespace valleys indicating multi-column layouts. */
    private fun detectColumns(
        mask: BooleanArray,
        w: Int,
        h: Int,
        canvasBounds: RectBounds,
    ): List<ColumnRegion> {
        val (l, t, r, b) = canvasBounds.toIntClamped(w, h)
        val spanW = (r - l).coerceAtLeast(1)
        val spanH = (b - t).coerceAtLeast(1)
        if (spanW < 180) return listOf(ColumnRegion(0, canvasBounds))

        val colInk = IntArray(spanW)
        for (y in t until b) {
            val row = y * w
            for (x in l until r) {
                if (mask[row + x]) colInk[x - l]++
            }
        }
        val blankThreshold = max(1, (spanH * 0.004f).roundToInt())
        val minGapWidth = max(24, (spanW * 0.06f).roundToInt())
        val minColWidth = max(48, (spanW * 0.16f).roundToInt())

        val splits = mutableListOf<Int>()
        var runStart = -1
        for (x in minColWidth until (spanW - minColWidth)) {
            if (colInk[x] <= blankThreshold) {
                if (runStart < 0) runStart = x
            } else {
                if (runStart >= 0 && (x - runStart) >= minGapWidth) {
                    splits.add(l + (runStart + x) / 2)
                }
                runStart = -1
            }
        }
        if (splits.isEmpty()) return listOf(ColumnRegion(0, canvasBounds))

        val edges = listOf(l) + splits + listOf(r)
        val result = mutableListOf<ColumnRegion>()
        for (i in 0 until edges.size - 1) {
            val cl = edges[i].toFloat()
            val cr = edges[i + 1].toFloat()
            if (cr - cl >= minColWidth) {
                result.add(ColumnRegion(result.size, RectBounds(cl, t.toFloat(), cr, b.toFloat())))
            }
        }
        return if (result.size >= 2) result else listOf(ColumnRegion(0, canvasBounds))
    }

    private fun detectTextRegions(components: List<InkComponent>, canvasBounds: RectBounds): List<RectBounds> {
        if (components.isEmpty()) return emptyList()
        val sorted = components.sortedBy { it.centroidY }
        val medH = estimateMedianHeight(components).coerceAtLeast(8f)
        val gapThresh = medH * 2.1f
        val regions = mutableListOf<RectBounds>()
        var cur = sorted.first().bounds
        for (i in 1 until sorted.size) {
            val cb = sorted[i].bounds
            if (cb.top - cur.bottom <= gapThresh) {
                cur = RectBounds(
                    left = min(cur.left, cb.left),
                    top = min(cur.top, cb.top),
                    right = max(cur.right, cb.right),
                    bottom = max(cur.bottom, cb.bottom),
                )
            } else {
                regions.add(cur.expand(4f, 4f, canvasBounds.right, canvasBounds.bottom))
                cur = cb
            }
        }
        regions.add(cur.expand(4f, 4f, canvasBounds.right, canvasBounds.bottom))
        return regions
    }

    /** Projection-profile variance sweep across -28°..+28° using component centroids (very fast!). */
    private fun estimateDominantAngleDeg(
        components: List<InkComponent>,
        w: Int,
        h: Int,
        bounds: RectBounds,
    ): Float {
        if (components.size < 6) return 0f
        val cx = bounds.centerX
        val cy = bounds.centerY
        val binCount = (max(w, h) / 4).coerceIn(64, 260)
        val maxSpan = max(bounds.width, bounds.height).coerceAtLeast(1f)
        val bins = IntArray(binCount)
        var bestAngle = 0f
        var bestVar = -1.0

        var deg = -28f
        while (deg <= 28f) {
            bins.fill(0)
            val rad = Math.toRadians(deg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            for (c in components) {
                val ry = -(c.centroidX - cx) * sinA + (c.centroidY - cy) * cosA
                val norm = ((ry / maxSpan) + 0.5f).coerceIn(0f, 0.999f)
                bins[(norm * binCount).toInt()] += 1
            }
            var variance = 0.0
            for (count in bins) {
                variance += count.toDouble() * count.toDouble()
            }
            if (variance > bestVar) {
                bestVar = variance
                bestAngle = deg
            }
            deg += 1.5f
        }
        return bestAngle
    }

    private data class PerspectiveInfo(val skewRatio: Float, val quad: List<PointF2D>)

    /** Detects trapezoid perspective skew by comparing top-strip vs bottom-strip horizontal ink extent. */
    private fun estimatePerspectiveSkew(
        components: List<InkComponent>,
        bounds: RectBounds,
    ): PerspectiveInfo {
        if (components.size < 8 || bounds.height < 40f || bounds.width < 60f) {
            return PerspectiveInfo(0f, emptyList())
        }
        val topLimit = bounds.top + bounds.height * 0.30f
        val botLimit = bounds.bottom - bounds.height * 0.30f
        val topComps = components.filter { it.centroidY <= topLimit }
        val botComps = components.filter { it.centroidY >= botLimit }
        if (topComps.size < 3 || botComps.size < 3) return PerspectiveInfo(0f, emptyList())

        val tlX = topComps.minOf { it.bounds.left }
        val trX = topComps.maxOf { it.bounds.right }
        val blX = botComps.minOf { it.bounds.left }
        val brX = botComps.maxOf { it.bounds.right }
        val topW = (trX - tlX).coerceAtLeast(1f)
        val botW = (brX - blX).coerceAtLeast(1f)
        val skewW = abs(topW - botW) / max(topW, botW)

        // Check side edge slopes as well.
        val leftSlope = abs(tlX - blX) / bounds.width.coerceAtLeast(1f)
        val rightSlope = abs(trX - brX) / bounds.width.coerceAtLeast(1f)
        val skewRatio = max(skewW, (leftSlope + rightSlope) * 0.65f)

        val quad = if (skewRatio >= 0.14f) {
            listOf(
                PointF2D(tlX, bounds.top),
                PointF2D(trX, bounds.top),
                PointF2D(brX, bounds.bottom),
                PointF2D(blX, bounds.bottom),
            )
        } else {
            emptyList()
        }
        return PerspectiveInfo(skewRatio, quad)
    }

    /** Estimates vertical arching/curvature across horizontal bands (cylindrical/book-spine warp). */
    private fun estimateVerticalCurveScore(
        components: List<InkComponent>,
        mask: BooleanArray,
        w: Int,
        h: Int,
        bounds: RectBounds,
    ): Float {
        if (components.size < 8 || bounds.width < 60f) return 0f
        val sliceCount = 5
        val sliceW = bounds.width / sliceCount
        val centers = FloatArray(sliceCount)
        val valid = BooleanArray(sliceCount)
        for (s in 0 until sliceCount) {
            val sx0 = bounds.left + s * sliceW
            val sx1 = sx0 + sliceW
            val inSlice = components.filter { it.centroidX in sx0..sx1 }
            if (inSlice.isNotEmpty()) {
                centers[s] = inSlice.map { it.centroidY }.average().toFloat()
                valid[s] = true
            }
        }
        val pts = (0 until sliceCount).filter { valid[it] }.map { centers[it] }
        if (pts.size < 3) return 0f
        val firstLastAvg = (pts.first() + pts.last()) * 0.5f
        val mid = pts[pts.size / 2]
        val arch = abs(mid - firstLastAvg)
        val spanH = bounds.height.coerceAtLeast(24f)
        val archScore = (arch / spanH) * 3.0f
        val tallRatio = if (bounds.height > bounds.width * 1.4f && isPredominantlyVertical(mask, w, h, bounds)) 0.45f else 0f
        return max(archScore, tallRatio).coerceIn(0f, 1f)
    }

    private fun isPredominantlyVertical(mask: BooleanArray, w: Int, h: Int, bounds: RectBounds): Boolean {
        val (l, t, r, b) = bounds.toIntClamped(w, h)
        var horizTrans = 0
        var vertTrans = 0
        for (y in t until b step 2) {
            val row = y * w
            for (x in l until r - 1) {
                if (mask[row + x] != mask[row + x + 1]) horizTrans++
            }
        }
        for (x in l until r step 2) {
            for (y in t until b - 1) {
                if (mask[y * w + x] != mask[(y + 1) * w + x]) vertTrans++
            }
        }
        return vertTrans < horizTrans * 0.65f
    }

    /** Estimates vertical wave oscillation of centroids along nearby chained horizontal line neighbors. */
    private fun estimateHorizontalWaveAmplitude(
        components: List<InkComponent>,
        columns: List<ColumnRegion>,
        estLineHeight: Float,
    ): Float {
        if (components.size < 6) return 0f
        val amplitudes = mutableListOf<Float>()
        for (col in columns) {
            val colComps = components
                .filter { it.centroidX in col.bounds.left..col.bounds.right }
                .sortedBy { it.centroidX }
            if (colComps.size < 5) continue
            val visited = BooleanArray(colComps.size)
            for (i in colComps.indices) {
                if (visited[i]) continue
                val chain = mutableListOf(colComps[i])
                visited[i] = true
                var last = colComps[i]
                for (j in i + 1 until colComps.size) {
                    if (visited[j]) continue
                    val cand = colComps[j]
                    val dx = cand.centroidX - last.centroidX
                    val dy = abs(cand.centroidY - last.centroidY)
                    if (dx >= -4f && dx <= estLineHeight * 4.5f && dy <= estLineHeight * 1.15f) {
                        chain.add(cand)
                        visited[j] = true
                        last = cand
                    }
                }
                if (chain.size >= 5) {
                    // Measure RMS residual after removing linear slope (so pure tilt != wave!).
                    val n = chain.size
                    val meanX = chain.map { it.centroidX.toDouble() }.average()
                    val meanY = chain.map { it.centroidY.toDouble() }.average()
                    var num = 0.0; var den = 0.0
                    for (p in chain) {
                        val dx = p.centroidX - meanX
                        num += dx * (p.centroidY - meanY)
                        den += dx * dx
                    }
                    val slope = if (den > 1e-3) num / den else 0.0
                    var sumSq = 0.0
                    for (p in chain) {
                        val predY = meanY + slope * (p.centroidX - meanX)
                        val r = p.centroidY - predY
                        sumSq += r * r
                    }
                    amplitudes.add(sqrt(sumSq / n).toFloat())
                }
            }
        }
        return if (amplitudes.isEmpty()) 0f else amplitudes.sorted()[amplitudes.size / 2]
    }

    private fun estimateUnevenSpacing(components: List<InkComponent>): Float {
        if (components.size < 6) return 0f
        val sorted = components.sortedBy { it.centroidX }
        val gaps = mutableListOf<Float>()
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val cur = sorted[i]
            if (abs(cur.centroidY - prev.centroidY) < max(prev.bounds.height, cur.bounds.height)) {
                val gap = cur.bounds.left - prev.bounds.right
                if (gap > 1f && gap < 120f) gaps.add(gap)
            }
        }
        if (gaps.size < 4) return 0f
        val mean = gaps.average()
        if (mean <= 1e-3) return 0f
        val std = sqrt(gaps.map { (it - mean) * (it - mean) }.average())
        return (std / mean).toFloat().coerceIn(0f, 1f)
    }

    private fun estimateParagraphCount(components: List<InkComponent>, estLineHeight: Float): Int {
        if (components.isEmpty()) return 0
        val ySorted = components.map { it.centroidY }.sorted()
        var breaks = 1
        for (i in 1 until ySorted.size) {
            if (ySorted[i] - ySorted[i - 1] > estLineHeight * 1.9f) breaks++
        }
        return breaks
    }

    private fun estimateMedianHeight(components: List<InkComponent>): Float {
        if (components.isEmpty()) return 16f
        val heights = components.map { it.bounds.height }.sorted()
        return heights[heights.size / 2]
    }

    private fun scaleBounds(b: RectBounds, factor: Float): RectBounds =
        RectBounds(b.left * factor, b.top * factor, b.right * factor, b.bottom * factor)
}
