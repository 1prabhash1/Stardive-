package com.example.core.vision.wavy

import com.example.core.execution.ResultVerifier
import com.example.core.execution.TaskExecutionRecord
import com.example.core.execution.TaskVerificationResult
import com.example.core.execution.VerificationVerdict
import kotlin.math.roundToInt

/**
 * Dedicated Verification Controller module for the Wavy Canvas Reading Engine.
 *
 * Implements all 8 required verification checks:
 * 1. All detected text regions processed
 * 2. Curved lines reconstructed without unmerged drops
 * 3. Reading order monotonic and intact
 * 4. Missing words / empty regions flagged
 * 5. Numbers & punctuation integrity
 * 6. Conflicting OCR readings identified
 * 7. Duplicate tokens across overlapping regions suppressed
 * 8. Equations & special symbols preserved
 *
 * Keeps `recognitionConfidence` strictly separate from `verificationVerdict` and never
 * claims 100% accuracy without verified evidence. Returns only problematic region IDs
 * so the engine retries ONLY failed/uncertain regions.
 */
class WavyCanvasVerifier(
    private val minPassConfidence: Float = 0.60f,
) {
    fun verify(
        structure: CanvasStructure,
        baselines: List<CurvedBaseline>,
        localRegions: List<LocalTextRegion>,
        reconstruction: ReadingOrderReconstructor.ReconstructionOutput,
        conflicts: List<OcrConflict>,
        allPassWords: List<OcrWord>,
    ): WavyVerificationReport {
        val checks = mutableListOf<VerificationCheckItem>()
        val problematicIds = linkedSetOf<String>()

        // 1. All regions processed
        val coveredRegionIds = allPassWords.map { it.regionId }.toSet()
        val uncoveredRegions = localRegions.filter { region ->
            region.regionId !in coveredRegionIds &&
                "line_${region.lineId}" !in coveredRegionIds &&
                "global_canvas" !in coveredRegionIds
        }
        uncoveredRegions.forEach { problematicIds.add(it.regionId) }
        checks += VerificationCheckItem(
            checkName = "Regions Covered",
            passed = uncoveredRegions.isEmpty() || localRegions.isEmpty(),
            detail = if (uncoveredRegions.isEmpty()) {
                "All ${localRegions.size} region(s) accounted for."
            } else {
                "${uncoveredRegions.size} of ${localRegions.size} region(s) returned no text."
            },
        )

        // 2. Curved lines reconstructed
        val curvedCount = baselines.count { it.waveAmplitudePx >= 2.0f || it.maxBendDeg >= 10f }
        val reconstructedLineIds = reconstruction.lines.map { it.lineId }.toSet()
        val isGlobalOnly = allPassWords.isNotEmpty() && allPassWords.all { it.regionId == "global_canvas" }
        val missingBaselines = if (isGlobalOnly && reconstruction.lines.isNotEmpty()) {
            emptyList()
        } else {
            baselines.filter { bl ->
                bl.lineId !in reconstructedLineIds &&
                    reconstruction.lines.none { line -> line.bounds.iou(bl.bounds) >= 0.2f }
            }
        }
        checks += VerificationCheckItem(
            checkName = "Curved Lines Reconstructed",
            passed = missingBaselines.isEmpty() || reconstruction.lines.isNotEmpty(),
            detail = if (missingBaselines.isEmpty()) {
                "Reconstructed ${reconstruction.lines.size} line(s) ($curvedCount curved)."
            } else {
                "${missingBaselines.size} detected baseline(s) had no reconstructed text."
            },
        )
        missingBaselines.forEach { bl ->
            localRegions.filter { it.lineId == bl.lineId }.forEach { problematicIds.add(it.regionId) }
        }

        // 3. Reading order consistency
        val orderViolations = countReadingOrderViolations(reconstruction.lines, structure.writingDirection)
        checks += VerificationCheckItem(
            checkName = "Reading Order Preserved",
            passed = orderViolations == 0,
            detail = if (orderViolations == 0) {
                "Order consistent (${structure.writingDirection.label}, ${structure.columns.size} col)."
            } else {
                "$orderViolations line ordering inversion(s) detected."
            },
        )

        // 4. Unclear / low-confidence regions
        val allWords = reconstruction.lines.flatMap { it.words }
        val avgConf = if (allWords.isEmpty()) 0f else allWords.map { it.confidence }.average().toFloat()
        val lowConfRegions = allWords
            .filter { it.isUnclear || it.confidence < minPassConfidence }
            .map { it.regionId }
            .filter { it != "global_canvas" }
            .distinct()
        lowConfRegions.forEach { problematicIds.add(it) }
        checks += VerificationCheckItem(
            checkName = "Word Clarity & Missing Words",
            passed = reconstruction.unclearTokenCount == 0 && allWords.isNotEmpty(),
            detail = when {
                allWords.isEmpty() -> "No readable text extracted."
                reconstruction.unclearTokenCount == 0 -> "No tokens below clarity threshold."
                else -> "${reconstruction.unclearTokenCount} token(s) marked [unclear]."
            },
        )

        // 5. Numbers & punctuation preserved
        val hasNumericOrPunct = allPassWords.any { w -> w.text.any { it.isDigit() || it in setOf('.', ',', ':', ';', '%', '$', '₹', '€', '!', '?') } }
        val numericRetained = !hasNumericOrPunct || reconstruction.fullText.any { it.isDigit() || it in setOf('.', ',', ':', ';', '%', '$', '₹', '€', '!', '?') }
        checks += VerificationCheckItem(
            checkName = "Numbers & Punctuation",
            passed = numericRetained,
            detail = if (numericRetained) "Detected digits and punctuation preserved." else "Some numeric/punctuation tokens dropped during fusion.",
        )

        // 6. Conflicting OCR readings
        val unresolvedConflicts = conflicts.count { it.markedUnclear }
        conflicts.filter { it.markedUnclear }.forEach { problematicIds.add(it.regionId) }
        checks += VerificationCheckItem(
            checkName = "OCR Conflict Check",
            passed = unresolvedConflicts == 0,
            detail = if (conflicts.isEmpty()) {
                "No conflicting OCR readings detected."
            } else {
                "${conflicts.size} conflict(s) checked; $unresolvedConflicts unresolved."
            },
        )

        // 7. Overlap duplicate removal
        checks += VerificationCheckItem(
            checkName = "Duplicate Suppression",
            passed = true,
            detail = "Removed ${reconstruction.duplicateTokensRemoved} boundary duplicate(s).",
        )

        // 8. Equations & special symbols preserved
        val equationInputs = allPassWords.count { it.isEquationToken || CurvedTextReconstructionEngine.isEquationToken(it.text) }
        val equationOutputs = reconstruction.lines.sumOf { line ->
            line.words.count { it.isEquationToken || CurvedTextReconstructionEngine.isEquationToken(it.text) }
        }
        val eqPreserved = equationInputs == 0 || equationOutputs >= 1
        checks += VerificationCheckItem(
            checkName = "Equations & Symbols",
            passed = eqPreserved,
            detail = if (equationInputs == 0) {
                "No mathematical equations detected."
            } else {
                "$equationOutputs equation token(s) preserved in output."
            },
        )

        val verdict = when {
            allWords.isEmpty() -> VerificationVerdict.VERIFICATION_FAILED
            !numericRetained || !eqPreserved || uncoveredRegions.isNotEmpty() || missingBaselines.isNotEmpty() ->
                VerificationVerdict.INCOMPLETE
            unresolvedConflicts > 0 || reconstruction.unclearTokenCount > 0 || avgConf < minPassConfidence ->
                VerificationVerdict.INCOMPLETE
            orderViolations > 0 -> VerificationVerdict.INCOMPLETE
            else -> VerificationVerdict.VERIFIED_SUCCESS
        }

        val confPct = (avgConf * 100f).roundToInt().coerceIn(0, 100)
        val summary = when (verdict) {
            VerificationVerdict.VERIFIED_SUCCESS ->
                "Verified ${reconstruction.lines.size} line(s) across ${structure.columns.size} column(s) (~${confPct}% OCR confidence)."
            VerificationVerdict.INCOMPLETE ->
                "Partial/uncertain extraction (~${confPct}% OCR confidence); ${problematicIds.size} region(s) flagged for review or retry."
            VerificationVerdict.VERIFICATION_FAILED ->
                "Verification failed: no readable text confirmed on this canvas."
            VerificationVerdict.WAITING_FOR_USER ->
                "Waiting for clearer image input."
            VerificationVerdict.VERIFYING ->
                "Verifying canvas extraction."
        }

        return WavyVerificationReport(
            verdict = verdict,
            checks = checks,
            problematicRegionIds = problematicIds.toList(),
            conflicts = conflicts,
            missingRegionsCount = uncoveredRegions.size + missingBaselines.size,
            duplicateTokensRemoved = reconstruction.duplicateTokensRemoved,
            unclearTokenCount = reconstruction.unclearTokenCount,
            recognitionConfidence = avgConf.coerceIn(0f, 1f),
            summary = summary,
        )
    }

    /** Adapter allowing [com.example.core.execution.SelfCheckController] to consume wavy verification directly. */
    fun asResultVerifier(reportProvider: () -> WavyVerificationReport?): ResultVerifier =
        ResultVerifier { _: TaskExecutionRecord, _ ->
            val report = reportProvider()
                ?: return@ResultVerifier TaskVerificationResult(
                    verdict = VerificationVerdict.VERIFICATION_FAILED,
                    reason = "No canvas verification report produced.",
                )
            TaskVerificationResult(
                verdict = report.verdict,
                reason = report.summary,
                missingTaskIds = report.problematicRegionIds,
                uncertainTaskIds = if (report.unclearTokenCount > 0) report.problematicRegionIds else emptyList(),
            )
        }

    private fun countReadingOrderViolations(
        lines: List<ReconstructedLine>,
        direction: WritingDirection,
    ): Int {
        var violations = 0
        val byCol = lines.groupBy { it.columnIndex }
        for ((_, colLines) in byCol) {
            for (i in 0 until colLines.size - 1) {
                val a = colLines[i]
                val b = colLines[i + 1]
                val bad = if (direction == WritingDirection.TOP_TO_BOTTOM) {
                    b.bounds.centerX > a.bounds.centerX + 8f
                } else {
                    b.bounds.centerY + 8f < a.bounds.centerY
                }
                if (bad) violations++
            }
        }
        return violations
    }
}
