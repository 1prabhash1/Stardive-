package com.example.core.vision.wavy

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Curved baseline detector supporting horizontal, sinusoidal wavy, arched, rotated,
 * and vertically oriented text lines without mixing adjacent lines.
 *
 * Fits both a least-squares polynomial (`degree <= 3`) and a smoothed piecewise spline
 * along each line so multi-bend curves stay accurately tracked.
 */
class CurvedBaselineDetector {

    fun detectBaselines(
        components: List<InkComponent>,
        columns: List<ColumnRegion>,
        writingDirection: WritingDirection = WritingDirection.LTR,
    ): List<CurvedBaseline> {
        if (components.isEmpty()) return emptyList()
        val effectiveCols = if (columns.isEmpty()) {
            val allBounds = unionBounds(components.map { it.bounds })
            listOf(ColumnRegion(0, allBounds))
        } else {
            columns
        }

        val allBaselines = mutableListOf<CurvedBaseline>()
        for (col in effectiveCols) {
            val colComps = components.filter {
                it.centroidX >= col.bounds.left - 4f && it.centroidX <= col.bounds.right + 4f
            }
            if (colComps.isEmpty()) continue
            val isVertical = writingDirection == WritingDirection.TOP_TO_BOTTOM
            val clusters = if (isVertical) {
                clusterVerticalLines(colComps)
            } else {
                clusterCurvedHorizontalLines(colComps)
            }

            // Order lines top-to-bottom (or right-to-left for vertical columns).
            val ordered = if (isVertical) {
                clusters.sortedByDescending { c -> c.map { it.centroidX }.average() }
            } else {
                clusters.sortedBy { c -> c.map { it.centroidY }.average() }
            }

            ordered.forEachIndexed { lineIdx, cluster ->
                val baseline = fitBaseline(
                    lineId = "c${col.index}_l$lineIdx",
                    columnIndex = col.index,
                    lineIndex = lineIdx,
                    cluster = cluster,
                    isVertical = isVertical,
                )
                allBaselines.add(baseline)
            }
        }
        return allBaselines
    }

    /**
     * Local tangent/proximity chaining prevents mixing adjacent wavy lines that overlap
     * in their global y-range.
     */
    private fun clusterCurvedHorizontalLines(components: List<InkComponent>): List<List<InkComponent>> {
        val sorted = components.sortedBy { it.centroidX }
        val medH = sorted.map { it.bounds.height }.sorted()[sorted.size / 2].coerceAtLeast(6f)
        val maxDx = medH * 4.8f
        val baseMaxDy = medH * 0.92f

        val chains = mutableListOf<MutableList<InkComponent>>()
        val chainSlopes = mutableListOf<Float>()

        for (comp in sorted) {
            var bestIdx = -1
            var bestScore = Float.MAX_VALUE

            for (i in chains.indices) {
                val chain = chains[i]
                val tail = chain.last()
                val dx = comp.centroidX - tail.centroidX
                if (dx < -medH * 0.5f || dx > maxDx) continue

                val slope = chainSlopes[i]
                val predictedY = tail.centroidY + slope * dx.coerceAtLeast(0f)
                val dyPred = abs(comp.centroidY - predictedY)
                val dyRaw = abs(comp.centroidY - tail.centroidY)
                val allowedDy = max(baseMaxDy, min(medH * 1.45f, dx * 0.58f + baseMaxDy * 0.65f))

                if (dyPred <= allowedDy || dyRaw <= baseMaxDy * 0.78f) {
                    val score = dyPred * 1.4f + dx * 0.18f
                    if (score < bestScore) {
                        bestScore = score
                        bestIdx = i
                    }
                }
            }

            if (bestIdx >= 0) {
                val chain = chains[bestIdx]
                chain.add(comp)
                chainSlopes[bestIdx] = estimateTailSlope(chain)
            } else {
                chains.add(mutableListOf(comp))
                chainSlopes.add(0f)
            }
        }

        // Merge fragmented segments that belong to the same continuous curved baseline.
        return mergeCollinearFragments(chains, medH)
            .filter { it.size >= 2 || (it.first().bounds.width >= medH * 0.6f && it.first().area >= 12) }
    }

    private fun clusterVerticalLines(components: List<InkComponent>): List<List<InkComponent>> {
        val sorted = components.sortedBy { it.centroidY }
        val medW = sorted.map { it.bounds.width }.sorted()[sorted.size / 2].coerceAtLeast(6f)
        val chains = mutableListOf<MutableList<InkComponent>>()
        for (comp in sorted) {
            var bestIdx = -1
            var bestDx = Float.MAX_VALUE
            for (i in chains.indices) {
                val tail = chains[i].last()
                val dy = comp.centroidY - tail.centroidY
                val dx = abs(comp.centroidX - tail.centroidX)
                if (dy in -4f..(medW * 4.5f) && dx <= medW * 1.1f && dx < bestDx) {
                    bestDx = dx
                    bestIdx = i
                }
            }
            if (bestIdx >= 0) chains[bestIdx].add(comp) else chains.add(mutableListOf(comp))
        }
        return chains
    }

    private fun estimateTailSlope(chain: List<InkComponent>): Float {
        if (chain.size < 2) return 0f
        val window = chain.takeLast(5)
        val p0 = window.first()
        val p1 = window.last()
        val dx = p1.centroidX - p0.centroidX
        if (abs(dx) < 4f) return 0f
        return ((p1.centroidY - p0.centroidY) / dx).coerceIn(-0.85f, 0.85f)
    }

    private fun mergeCollinearFragments(
        chains: List<MutableList<InkComponent>>,
        medH: Float,
    ): List<MutableList<InkComponent>> {
        if (chains.size <= 1) return chains
        val ordered = chains.sortedBy { it.first().centroidX }.toMutableList()
        val merged = mutableListOf<MutableList<InkComponent>>()
        for (frag in ordered) {
            val fStart = frag.first()
            var targetIdx = -1
            var bestDist = Float.MAX_VALUE
            for (i in merged.indices) {
                val m = merged[i]
                val mEnd = m.last()
                val dx = fStart.centroidX - mEnd.centroidX
                if (dx < -medH || dx > medH * 6.5f) continue
                val slope = estimateTailSlope(m)
                val predY = mEnd.centroidY + slope * dx.coerceAtLeast(0f)
                val dy = abs(fStart.centroidY - predY)
                if (dy <= medH * 0.95f && dx + dy < bestDist) {
                    bestDist = dx + dy
                    targetIdx = i
                }
            }
            if (targetIdx >= 0) {
                merged[targetIdx].addAll(frag)
                merged[targetIdx].sortBy { it.centroidX }
            } else {
                merged.add(frag)
            }
        }
        return merged
    }

    private fun fitBaseline(
        lineId: String,
        columnIndex: Int,
        lineIndex: Int,
        cluster: List<InkComponent>,
        isVertical: Boolean,
    ): CurvedBaseline {
        val sorted = if (isVertical) cluster.sortedBy { it.centroidY } else cluster.sortedBy { it.centroidX }
        val bounds = unionBounds(sorted.map { it.bounds })
        val heights = sorted.map { it.bounds.height }.sorted()
        val estH = heights[heights.size / 2].coerceAtLeast(8f)

        val splinePoints = buildSmoothedSpline(sorted, isVertical)
        val polyCoeffs = if (isVertical) {
            doubleArrayOf(bounds.centerX.toDouble(), 0.0)
        } else {
            val degree = when {
                sorted.size >= 8 -> 3
                sorted.size >= 4 -> 2
                else -> 1
            }
            fitPolynomialNormalized(sorted, bounds, degree)
        }

        // Measure wave amplitude (RMS residual vs straight linear chord).
        val waveAmp = if (sorted.size >= 3 && !isVertical) {
            val p0 = splinePoints.first()
            val p1 = splinePoints.last()
            val dx = (p1.x - p0.x).coerceAtLeast(1f)
            val slope = (p1.y - p0.y) / dx
            val sumSq = splinePoints.sumOf { pt ->
                val pred = p0.y + slope * (pt.x - p0.x)
                val d = (pt.y - pred).toDouble()
                d * d
            }
            sqrt(sumSq / splinePoints.size).toFloat()
        } else {
            0f
        }

        val angles = mutableListOf<Float>()
        for (i in 0 until splinePoints.size - 1) {
            val a = splinePoints[i]
            val b = splinePoints[i + 1]
            val ang = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
            angles.add(ang)
        }
        val meanAngle = if (angles.isNotEmpty()) angles.average().toFloat() else 0f
        val maxBend = if (angles.size >= 2) (angles.max() - angles.min()) else 0f

        return CurvedBaseline(
            lineId = lineId,
            columnIndex = columnIndex,
            lineIndex = lineIndex,
            bounds = bounds,
            estimatedHeight = estH,
            splinePoints = splinePoints,
            polyCoeffs = polyCoeffs,
            waveAmplitudePx = waveAmp,
            meanAngleDeg = meanAngle,
            maxBendDeg = maxBend,
            isVertical = isVertical,
        )
    }

    /** Builds ordered moving-window spline knots that preserve sinusoidal bends without jitter. */
    private fun buildSmoothedSpline(
        sorted: List<InkComponent>,
        isVertical: Boolean,
    ): List<PointF2D> {
        if (sorted.size <= 3) {
            return sorted.map { PointF2D(it.centroidX, it.centroidY) }
        }
        val bucketCount = min(14, max(4, sorted.size / 2))
        val minCoord = if (isVertical) sorted.first().centroidY else sorted.first().centroidX
        val maxCoord = if (isVertical) sorted.last().centroidY else sorted.last().centroidX
        val span = (maxCoord - minCoord).coerceAtLeast(1f)
        val step = span / bucketCount

        val raw = mutableListOf<PointF2D>()
        for (b in 0 until bucketCount) {
            val lo = minCoord + b * step
            val hi = if (b == bucketCount - 1) maxCoord + 0.01f else lo + step
            val items = sorted.filter {
                val v = if (isVertical) it.centroidY else it.centroidX
                v >= lo && v < hi
            }
            if (items.isNotEmpty()) {
                raw.add(
                    PointF2D(
                        x = items.map { it.centroidX }.average().toFloat(),
                        y = items.map { it.centroidY }.average().toFloat(),
                    ),
                )
            }
        }
        if (raw.size <= 2) return raw
        // Gentle 3-tap smoothing keeping endpoints anchored.
        return List(raw.size) { i ->
            if (i == 0 || i == raw.lastIndex) raw[i]
            else PointF2D(
                x = (raw[i - 1].x * 0.25f + raw[i].x * 0.5f + raw[i + 1].x * 0.25f),
                y = (raw[i - 1].y * 0.25f + raw[i].y * 0.5f + raw[i + 1].y * 0.25f),
            )
        }
    }

    /** Least-squares polynomial fit y(u) in normalized u = (x - left) / width via normal equations. */
    fun fitPolynomialNormalized(
        points: List<InkComponent>,
        bounds: RectBounds,
        degree: Int,
    ): DoubleArray {
        val m = degree + 1
        val width = bounds.width.coerceAtLeast(1f).toDouble()
        val left = bounds.left.toDouble()
        val aug = Array(m) { DoubleArray(m + 1) }

        for (pt in points) {
            val u = ((pt.centroidX.toDouble() - left) / width).coerceIn(0.0, 1.0)
            val y = pt.centroidY.toDouble()
            for (r in 0 until m) {
                var powR = 1.0
                repeat(r) { powR *= u }
                aug[r][m] += powR * y
                for (c in 0 until m) {
                    var powC = 1.0
                    repeat(c) { powC *= u }
                    aug[r][c] += powR * powC
                }
            }
        }
        // Tiny ridge term avoids singular matrices on clustered glyphs.
        for (i in 0 until m) aug[i][i] += 1e-4
        return ImagePreprocessingEngine.solveGaussian(aug, m)
            ?: doubleArrayOf(bounds.centerY.toDouble(), 0.0)
    }

    private fun unionBounds(list: List<RectBounds>): RectBounds {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (rect in list) {
            if (rect.left < l) l = rect.left
            if (rect.top < t) t = rect.top
            if (rect.right > r) r = rect.right
            if (rect.bottom > b) b = rect.bottom
        }
        return if (l <= r && t <= b) RectBounds(l, t, r, b) else RectBounds(0f, 0f, 1f, 1f)
    }
}
