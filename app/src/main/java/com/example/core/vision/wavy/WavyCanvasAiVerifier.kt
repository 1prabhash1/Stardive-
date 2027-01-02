package com.example.core.vision.wavy

/**
 * Online-only AI Contextual Verification helper.
 *
 * Rules enforced strictly:
 * - Visual evidence ALWAYS takes precedence over language model guesses.
 * - Preserves technical terms, numbers, equations, and special symbols.
 * - Never invents missing words; keeps `[unclear]` when visual evidence is insufficient.
 * - Strictly bypassed in Offline mode (zero hidden cloud calls!).
 */
interface CloudVisionVerifierBackend {
    suspend fun verifyContextually(
        prompt: String,
        originalSurface: GrayscaleSurface,
        flaggedRegions: List<LocalTextRegion>,
    ): String?
}

class WavyCanvasAiVerifier(
    private val backend: CloudVisionVerifierBackend? = null,
) {
    /**
     * Builds the strict evidence-first prompt sent to the vision backend in Online mode.
     */
    fun buildVerificationPrompt(
        structure: CanvasStructure,
        extractedText: String,
        conflicts: List<OcrConflict>,
    ): String = buildString {
        appendLine("You are verifying OCR output from a ${structure.geometryType.label} canvas.")
        appendLine("STRICT RULES:")
        appendLine("1. Visual evidence in the attached image ALWAYS overrides language guessing.")
        appendLine("2. Preserve ALL numbers, dates, technical terms, math equations, punctuation, and symbols verbatim.")
        appendLine("3. Do NOT invent, paraphrase, or complete missing words.")
        appendLine("4. Keep or insert [unclear] for any token that cannot be read confidently from the image.")
        appendLine("5. Preserve paragraph breaks and reading order (${structure.writingDirection.label}).")
        if (conflicts.isNotEmpty()) {
            appendLine("FLAGGED CONFLICTS:")
            conflicts.take(8).forEach { c ->
                val opts = c.candidates.joinToString(" vs ") { "${it.first} (${(it.second * 100).toInt()}%)" }
                appendLine("- Region ${c.regionId}: $opts")
            }
        }
        appendLine("DRAFT OCR TEXT:")
        appendLine(extractedText)
    }

    /**
     * Runs contextual verification ONLY when [mode] == [RecognitionEngineMode.ONLINE] and a backend is configured.
     * Guards against hallucinated expansion or silent deletion of numbers/equations.
     */
    suspend fun verifyIfOnline(
        mode: RecognitionEngineMode,
        structure: CanvasStructure,
        originalSurface: GrayscaleSurface,
        draftText: String,
        flaggedRegions: List<LocalTextRegion>,
        conflicts: List<OcrConflict>,
    ): Pair<String, Boolean> {
        val activeBackend = backend
        if (mode != RecognitionEngineMode.ONLINE || activeBackend == null || draftText.isBlank()) {
            return draftText to false
        }
        val prompt = buildVerificationPrompt(structure, draftText, conflicts)
        val candidate = runCatching {
            activeBackend.verifyContextually(prompt, originalSurface, flaggedRegions)
        }.getOrNull()?.trim() ?: return draftText to false

        if (candidate.isEmpty()) return draftText to false
        return if (passesHallucinationGuard(draftText, candidate)) {
            candidate to true
        } else {
            // Visual OCR evidence wins over speculative cloud rewrite.
            draftText to false
        }
    }

    /**
     * Rejects AI rewrites that drop numbers/math operators or inflate word count suspiciously.
     */
    fun passesHallucinationGuard(ocrDraft: String, aiRevised: String): Boolean {
        val draftWords = ocrDraft.split(Regex("""\s+""")).filter { it.isNotBlank() }
        val aiWords = aiRevised.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (draftWords.isEmpty()) return false
        val ratio = aiWords.size.toFloat() / draftWords.size.toFloat()
        if (ratio > 1.35f || ratio < 0.65f) return false

        // All numeric digits present in OCR draft must survive AI verification.
        val draftDigits = Regex("""\d+""").findAll(ocrDraft).map { it.value }.toSet()
        val aiDigits = Regex("""\d+""").findAll(aiRevised).map { it.value }.toSet()
        if (!draftDigits.all { it in aiDigits }) return false

        // Core math operators in draft cannot be silently stripped.
        val draftMath = ocrDraft.filter { it in setOf('=', '+', '√', '∑', '∫', '^', '≤', '≥', '≠') }
        if (draftMath.isNotEmpty()) {
            val aiMath = aiRevised.filter { it in setOf('=', '+', '√', '∑', '∫', '^', '≤', '≥', '≠') }
            if (aiMath.length < draftMath.length) return false
        }
        return true
    }
}
