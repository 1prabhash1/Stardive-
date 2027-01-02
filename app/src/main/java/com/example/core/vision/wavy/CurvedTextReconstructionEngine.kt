package com.example.core.vision.wavy

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Core 3.1 Curved Text Reconstruction Engine:
 *
 * 1. Divides each detected curved baseline into overlapping local regions (`~20%` overlap)
 *    snapped to whitespace valleys so words/characters are never sliced mid-glyph.
 * 2. Straightens each curved local region along its fitted spline/polynomial using inverse
 *    bilinear normal sampling — preserving character proportions, ascenders/descenders,
 *    and punctuation.
 * 3. Reconstructs full text spatially from OCR word results with overlap deduplication
 *    (removing boundary duplicates while preserving legitimate repeated words).
 * 4. Marks uncertain/unreadable tokens `[unclear]` rather than hallucinating text.
 */
class CurvedTextReconstructionEngine(
    private val targetSliceWidthPx: Float = 260f,
    private val overlapRatio: Float = 0.20f,
    private val lowConfidenceThreshold: Float = 0.45f,
) {
    /**
     * Slices each baseline into overlapping local regions with straightened pixel surfaces.
     */
    fun buildLocalRegions(
        surface: GrayscaleSurface,
        binaryMask: BooleanArray,
        baselines: List<CurvedBaseline>,
    ): List<LocalTextRegion> {
        val regions = mutableListOf<LocalTextRegion>()
        for (bl in baselines) {
            if (bl.isVertical || bl.bounds.width <= targetSliceWidthPx * 1.2f) {
                val padY = max(10f, bl.estimatedHeight * 0.85f)
                val padX = max(8f, bl.estimatedHeight * 0.5f)
                val orig = bl.bounds.expand(padX, padY, surface.width.toFloat(), surface.height.toFloat())
                val straightened = if (!bl.isVertical && bl.waveAmplitudePx >= 2.0f) {
                    straightenCurvedStrip(surface, bl, orig.left, orig.right)
                } else {
                    surface.crop(orig)
                }
                regions.add(
                    LocalTextRegion(
                        regionId = "${bl.lineId}_r0",
                        lineId = bl.lineId,
                        columnIndex = bl.columnIndex,
                        lineIndex = bl.lineIndex,
                        sliceIndex = 0,
                        originalBounds = orig,
                        overlapLeftPx = 0f,
                        overlapRightPx = 0f,
                        baseline = bl,
                        correctedSurface = straightened,
                    ),
                )
                continue
            }

            // Divide long curved line into overlapping local segments snapped to whitespace valleys.
            val totalW = bl.bounds.width
            val step = (targetSliceWidthPx * (1f - overlapRatio)).coerceAtLeast(80f)
            val overlapPx = (targetSliceWidthPx * overlapRatio).coerceAtLeast(24f)
            val padY = max(10f, bl.estimatedHeight * 0.85f)
            var startX = (bl.bounds.left - bl.estimatedHeight * 0.4f).coerceAtLeast(0f)
            var sliceIdx = 0
            val maxX = min(surface.width.toFloat(), bl.bounds.right + bl.estimatedHeight * 0.4f)

            while (startX < maxX) {
                val rawEndX = min(maxX, startX + targetSliceWidthPx)
                val snappedEndX = if (rawEndX < maxX - 24f) {
                    snapToWhitespaceValley(binaryMask, surface.width, surface.height, bl, rawEndX, searchRadius = 28)
                } else {
                    rawEndX
                }
                val sliceLeft = if (sliceIdx == 0) startX else max(0f, startX)
                val sliceRight = max(sliceLeft + 16f, snappedEndX).coerceAtMost(surface.width.toFloat())
                val ySamples = listOf(bl.evalY(sliceLeft), bl.evalY((sliceLeft + sliceRight) * 0.5f), bl.evalY(sliceRight))
                val minY = (ySamples.min() - padY - bl.estimatedHeight * 0.5f).coerceIn(0f, surface.height.toFloat())
                val maxY = (ySamples.max() + padY + bl.estimatedHeight * 0.5f).coerceIn(minY + 8f, surface.height.toFloat())
                val orig = RectBounds(sliceLeft, minY, sliceRight, maxY)
                val straightened = straightenCurvedStrip(surface, bl, sliceLeft, sliceRight)

                regions.add(
                    LocalTextRegion(
                        regionId = "${bl.lineId}_r$sliceIdx",
                        lineId = bl.lineId,
                        columnIndex = bl.columnIndex,
                        lineIndex = bl.lineIndex,
                        sliceIndex = sliceIdx,
                        originalBounds = orig,
                        overlapLeftPx = if (sliceIdx == 0) 0f else overlapPx,
                        overlapRightPx = if (snappedEndX >= maxX - 2f) 0f else overlapPx,
                        baseline = bl,
                        correctedSurface = straightened,
                    ),
                )
                if (snappedEndX >= maxX - 2f) break
                val nextStart = (snappedEndX - overlapPx).coerceAtLeast(sliceLeft + 24f)
                startX = if (nextStart > startX + 16f) nextStart else startX + step
                sliceIdx++
            }
        }
        return regions
    }

    /**
     * Inverse-samples pixels along the normal vector perpendicular to the curved baseline
     * so each character stands upright with uniform aspect ratio and unclipped ascenders/descenders.
     */
    fun straightenCurvedStrip(
        surface: GrayscaleSurface,
        baseline: CurvedBaseline,
        startX: Float,
        endX: Float,
    ): GrayscaleSurface {
        val outW = (endX - startX).roundToInt().coerceIn(16, 1600)
        val halfH = max(12f, baseline.estimatedHeight * 1.15f)
        val outH = (halfH * 2f).roundToInt().coerceIn(24, 240)
        val out = FloatArray(outW * outH)

        for (ox in 0 until outW) {
            val cx = startX + ox
            val cy = baseline.evalY(cx)
            val slope = baseline.evalSlope(cx).coerceIn(-1.5f, 1.5f)
            val angle = kotlin.math.atan(slope.toDouble())
            // Normal pointing downward perpendicular to tangent: (-sin(angle), cos(angle))
            val nx = (-sin(angle)).toFloat()
            val ny = cos(angle).toFloat()

            for (oy in 0 until outH) {
                val offset = (oy - outH * 0.5f)
                val sx = cx + nx * offset
                val sy = cy + ny * offset
                out[oy * outW + ox] = surface.sampleBilinear(sx, sy, outOfBounds = 1f)
            }
        }
        return GrayscaleSurface(outW, outH, out)
    }

    /** Snaps slice cut boundaries to the lowest-ink vertical column nearby so words aren't severed. */
    private fun snapToWhitespaceValley(
        mask: BooleanArray,
        w: Int,
        h: Int,
        baseline: CurvedBaseline,
        targetX: Float,
        searchRadius: Int,
    ): Float {
        val tx = targetX.roundToInt().coerceIn(0, w - 1)
        val x0 = max(0, tx - searchRadius)
        val x1 = min(w - 1, tx + searchRadius)
        val halfH = (baseline.estimatedHeight * 1.1f).roundToInt().coerceAtLeast(10)
        var bestX = tx
        var minInk = Int.MAX_VALUE
        for (x in x0..x1) {
            val cy = baseline.evalY(x.toFloat()).roundToInt()
            val y0 = max(0, cy - halfH)
            val y1 = min(h - 1, cy + halfH)
            var ink = 0
            for (y in y0..y1) {
                if (mask[y * w + x]) ink++
            }
            if (ink < minInk || (ink == minInk && abs(x - tx) < abs(bestX - tx))) {
                minInk = ink
                bestX = x
            }
        }
        return bestX.toFloat()
    }

    /**
     * Reconstructs ordered tokens on a single line while removing duplicate tokens introduced
     * by overlapping adjacent region slices (without discarding legitimate repeated words).
     */
    fun deduplicateOverlappingWords(words: List<OcrWord>): Pair<List<OcrWord>, Int> {
        if (words.size <= 1) return words to 0
        val sorted = words.sortedWith(compareBy({ it.originalBounds.left }, { it.originalBounds.top }))
        val kept = mutableListOf<OcrWord>()
        var duplicatesRemoved = 0

        for (candidate in sorted) {
            val existingIdx = kept.indexOfLast { prev ->
                val sameRegion = prev.regionId == candidate.regionId && prev.passIndex == candidate.passIndex
                if (sameRegion) return@indexOfLast false
                val overlapsSpatially = prev.originalBounds.iou(candidate.originalBounds) >= 0.25f ||
                    (horizontalOverlapRatio(prev.originalBounds, candidate.originalBounds) >= 0.45f &&
                        abs(prev.originalBounds.centerY - candidate.originalBounds.centerY) <=
                        max(prev.originalBounds.height, candidate.originalBounds.height) * 0.7f)
                overlapsSpatially && tokensMatchFuzzy(prev.text, candidate.text)
            }
            if (existingIdx >= 0) {
                duplicatesRemoved++
                val prev = kept[existingIdx]
                // Keep the higher-confidence reading (or fuller punctuation when confidence ties).
                if (candidate.confidence > prev.confidence + 0.02f ||
                    (abs(candidate.confidence - prev.confidence) <= 0.02f && candidate.text.length > prev.text.length)
                ) {
                    kept[existingIdx] = candidate
                }
            } else {
                kept.add(candidate)
            }
        }
        return kept to duplicatesRemoved
    }

    /** Marks low-confidence tokens as `[unclear]` instead of fabricating guesses. */
    fun markUncertainTokens(words: List<OcrWord>, threshold: Float = lowConfidenceThreshold): List<OcrWord> =
        words.map { w ->
            val trimmed = w.text.trim()
            if (trimmed.isEmpty() || w.confidence < threshold) {
                w.copy(text = UNCLEAR_MARKER, isUnclear = true)
            } else {
                w
            }
        }

    /** Joins words into clean natural text while preserving punctuation spacing & math operators. */
    fun joinWordsPreservingPunctuation(words: List<OcrWord>, rtl: Boolean = false): String {
        val ordered = if (rtl) words.sortedByDescending { it.originalBounds.right } else words
        val sb = StringBuilder()
        for (i in ordered.indices) {
            val tok = ordered[i].text.trim()
            if (tok.isEmpty()) continue
            val isClosingPunct = tok.length == 1 && tok[0] in setOf('.', ',', ';', ':', '!', '?', ')', ']', '}')
            if (sb.isNotEmpty() && !isClosingPunct) {
                val prev = sb.last()
                if (prev !in setOf('(', '[', '{')) sb.append(' ')
            }
            sb.append(tok)
        }
        return sb.toString()
    }

    private fun horizontalOverlapRatio(a: RectBounds, b: RectBounds): Float {
        val left = max(a.left, b.left)
        val right = min(a.right, b.right)
        if (right <= left) return 0f
        val minW = min(a.width, b.width).coerceAtLeast(1f)
        return (right - left) / minW
    }

    private fun tokensMatchFuzzy(a: String, b: String): Boolean {
        val na = a.trim().lowercase().replace(Regex("""[^\p{L}\p{N}+\-*/=^%.]"""), "")
        val nb = b.trim().lowercase().replace(Regex("""[^\p{L}\p{N}+\-*/=^%.]"""), "")
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        val maxLen = max(na.length, nb.length)
        if (maxLen <= 2) return false
        return levenshtein(na, nb) <= if (maxLen >= 7) 2 else 1
    }

    companion object {
        const val UNCLEAR_MARKER = "[unclear]"

        fun isEquationToken(text: String): Boolean {
            if (text.isBlank()) return false
            val mathChars = setOf('=', '+', '−', '-', '×', '÷', '^', '√', '∑', '∫', 'π', '≤', '≥', '≠', '±', '∞', '∂')
            return text.any { it in mathChars } && text.any { it.isDigit() || it.isLetter() }
        }

        fun levenshtein(a: String, b: String): Int {
            if (a == b) return 0
            if (a.isEmpty()) return b.length
            if (b.isEmpty()) return a.length
            val prev = IntArray(b.length + 1) { it }
            val curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                }
                System.arraycopy(curr, 0, prev, 0, prev.size)
            }
            return prev[b.length]
        }
    }
}
