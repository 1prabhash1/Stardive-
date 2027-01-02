package com.example.core.vision.wavy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Reconstructs natural reading order across:
 * - Left-to-right (LTR)
 * - Right-to-left (RTL)
 * - Top-to-bottom vertical scripts
 * - Multi-column layouts
 * - Irregular paragraphs & curved/rotated baselines
 * - Mathematical equation blocks preserved intact
 */
class ReadingOrderReconstructor(
    private val textReconstructor: CurvedTextReconstructionEngine = CurvedTextReconstructionEngine(),
) {
    data class ReconstructionOutput(
        val lines: List<ReconstructedLine>,
        val paragraphs: List<String>,
        val fullText: String,
        val duplicateTokensRemoved: Int,
        val unclearTokenCount: Int,
    )

    fun reconstruct(
        words: List<OcrWord>,
        baselines: List<CurvedBaseline>,
        columns: List<ColumnRegion>,
        writingDirection: WritingDirection,
    ): ReconstructionOutput {
        if (words.isEmpty()) {
            return ReconstructionOutput(emptyList(), emptyList(), "", 0, 0)
        }

        val (dedupedGlobal, dupGlobal) = textReconstructor.deduplicateOverlappingWords(words)
        val markedWords = textReconstructor.markUncertainTokens(dedupedGlobal)
        val unclearCount = markedWords.count { it.isUnclear }

        val effectiveCols = if (columns.isEmpty()) {
            listOf(ColumnRegion(0, unionBounds(markedWords.map { it.originalBounds })))
        } else {
            when (writingDirection) {
                WritingDirection.RTL, WritingDirection.TOP_TO_BOTTOM -> columns.sortedByDescending { it.bounds.left }
                else -> columns.sortedBy { it.bounds.left }
            }
        }

        val lines = mutableListOf<ReconstructedLine>()
        var extraDuplicates = 0

        for (col in effectiveCols) {
            val colWords = markedWords.filter { w ->
                effectiveCols.size == 1 ||
                    (w.originalBounds.centerX >= col.bounds.left - 8f && w.originalBounds.centerX <= col.bounds.right + 8f)
            }
            if (colWords.isEmpty()) continue

            val colBaselines = baselines.filter { it.columnIndex == col.index }
            val lineGroups = assignWordsToLines(colWords, colBaselines, writingDirection)
            val orderedGroups = when (writingDirection) {
                WritingDirection.TOP_TO_BOTTOM -> lineGroups.sortedByDescending { it.bounds.centerX }
                else -> lineGroups.sortedBy { it.bounds.centerY }
            }

            val medianLineH = orderedGroups.map { it.bounds.height }.sorted().let {
                if (it.isEmpty()) 20f else it[it.size / 2].coerceAtLeast(10f)
            }

            orderedGroups.forEachIndexed { idx, group ->
                val (lineDeduped, removed) = textReconstructor.deduplicateOverlappingWords(group.words)
                extraDuplicates += removed
                val orderedWords = when (writingDirection) {
                    WritingDirection.RTL -> lineDeduped.sortedByDescending { it.originalBounds.right }
                    WritingDirection.TOP_TO_BOTTOM -> lineDeduped.sortedBy { it.originalBounds.top }
                    else -> lineDeduped.sortedBy { it.originalBounds.left }
                }
                val text = textReconstructor.joinWordsPreservingPunctuation(
                    orderedWords,
                    rtl = writingDirection == WritingDirection.RTL,
                )
                val lineConf = if (orderedWords.isEmpty()) 0f else orderedWords.map { it.confidence }.average().toFloat()
                val isEq = orderedWords.count { it.isEquationToken || CurvedTextReconstructionEngine.isEquationToken(it.text) } >= 1 &&
                    text.any { it in setOf('=', '√', '∑', '∫', '^', '≤', '≥', '≠', '±') }

                val breakAfter = if (idx < orderedGroups.lastIndex) {
                    val next = orderedGroups[idx + 1]
                    if (writingDirection == WritingDirection.TOP_TO_BOTTOM) {
                        (group.bounds.left - next.bounds.right) > medianLineH * 1.4f
                    } else {
                        (next.bounds.top - group.bounds.bottom) > medianLineH * 1.05f
                    }
                } else {
                    true
                }

                lines.add(
                    ReconstructedLine(
                        lineId = group.lineId,
                        columnIndex = col.index,
                        lineIndex = idx,
                        bounds = group.bounds,
                        words = orderedWords,
                        text = text,
                        confidence = lineConf.coerceIn(0f, 1f),
                        isParagraphBreakAfter = breakAfter,
                        isEquationLine = isEq,
                    ),
                )
            }
        }

        // Assemble paragraphs honoring detected paragraph breaks and column boundaries.
        val paragraphs = mutableListOf<String>()
        val curPara = StringBuilder()
        for (line in lines) {
            if (line.text.isBlank()) continue
            if (curPara.isNotEmpty()) {
                // Keep equations on their own line; otherwise join cleanly with space.
                if (line.isEquationLine) curPara.append('\n') else curPara.append(' ')
            }
            curPara.append(line.text)
            if (line.isParagraphBreakAfter) {
                paragraphs.add(curPara.toString().trim())
                curPara.setLength(0)
            }
        }
        if (curPara.isNotEmpty()) {
            paragraphs.add(curPara.toString().trim())
        }

        val fullText = paragraphs.joinToString("\n\n")
        return ReconstructionOutput(
            lines = lines,
            paragraphs = paragraphs,
            fullText = fullText,
            duplicateTokensRemoved = dupGlobal + extraDuplicates,
            unclearTokenCount = unclearCount,
        )
    }

    private data class WordLineGroup(
        val lineId: String,
        val bounds: RectBounds,
        val words: List<OcrWord>,
    )

    private fun assignWordsToLines(
        words: List<OcrWord>,
        baselines: List<CurvedBaseline>,
        direction: WritingDirection,
    ): List<WordLineGroup> {
        if (baselines.isNotEmpty()) {
            val buckets = LinkedHashMap<String, MutableList<OcrWord>>()
            val unassigned = mutableListOf<OcrWord>()
            for (w in words) {
                val match = baselines.minByOrNull { bl ->
                    if (bl.isVertical) {
                        abs(w.originalBounds.centerX - bl.bounds.centerX)
                    } else {
                        val refY = bl.evalY(w.originalBounds.centerX)
                        abs(w.originalBounds.centerY - refY)
                    }
                }
                if (match != null) {
                    val dist = if (match.isVertical) {
                        abs(w.originalBounds.centerX - match.bounds.centerX)
                    } else {
                        abs(w.originalBounds.centerY - match.evalY(w.originalBounds.centerX))
                    }
                    val tol = max(match.estimatedHeight * 1.45f, w.originalBounds.height * 1.25f)
                    if (dist <= tol) {
                        buckets.getOrPut(match.lineId) { mutableListOf() }.add(w)
                    } else {
                        unassigned.add(w)
                    }
                } else {
                    unassigned.add(w)
                }
            }
            val result = mutableListOf<WordLineGroup>()
            buckets.forEach { (id, list) ->
                result.add(WordLineGroup(id, unionBounds(list.map { it.originalBounds }), list))
            }
            if (unassigned.isNotEmpty()) {
                result.addAll(clusterWordsByProximity(unassigned, direction, prefix = "u"))
            }
            return result
        }
        return clusterWordsByProximity(words, direction, prefix = "p")
    }

    private fun clusterWordsByProximity(
        words: List<OcrWord>,
        direction: WritingDirection,
        prefix: String,
    ): List<WordLineGroup> {
        val vertical = direction == WritingDirection.TOP_TO_BOTTOM
        val sorted = if (vertical) {
            words.sortedByDescending { it.originalBounds.centerX }
        } else {
            words.sortedBy { it.originalBounds.centerY }
        }
        val medSize = sorted.map {
            if (vertical) it.originalBounds.width else it.originalBounds.height
        }.sorted().let { if (it.isEmpty()) 16f else it[it.size / 2].coerceAtLeast(8f) }

        val groups = mutableListOf<MutableList<OcrWord>>()
        for (w in sorted) {
            val match = groups.firstOrNull { g ->
                val refCenter = if (vertical) {
                    g.map { it.originalBounds.centerX }.average().toFloat()
                } else {
                    g.map { it.originalBounds.centerY }.average().toFloat()
                }
                val curCenter = if (vertical) w.originalBounds.centerX else w.originalBounds.centerY
                abs(curCenter - refCenter) <= medSize * 0.8f
            }
            if (match != null) match.add(w) else groups.add(mutableListOf(w))
        }
        return groups.mapIndexed { idx, list ->
            WordLineGroup("${prefix}_l$idx", unionBounds(list.map { it.originalBounds }), list)
        }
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
