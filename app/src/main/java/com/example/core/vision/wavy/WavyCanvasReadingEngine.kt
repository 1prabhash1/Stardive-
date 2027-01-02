package com.example.core.vision.wavy

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.core.execution.VoiceController
import com.example.core.execution.VoiceEvent
import com.example.core.execution.longtask.ChunkManager
import com.example.core.execution.longtask.ReadingProgressManager
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Top-level modular facade for the **Advanced Wavy Canvas Reading Engine**.
 *
 * Full pipeline:
 *   DETECT CURVATURE -> DETECT BASELINES -> DIVIDE INTO LOCAL REGIONS
 *   -> APPLY LOCAL GEOMETRIC CORRECTION -> MULTI-PASS OCR
 *   -> RECONSTRUCT READING ORDER & TEXT -> VERIFY AGAINST ORIGINAL IMAGE
 *   -> (SELECTIVE RETRY ONLY BAD REGIONS) -> (OPTIONAL ONLINE EVIDENCE-FIRST AI CHECK)
 *   -> PRESENT VERIFIED TEXT (with `[unclear]` markers where uncertain).
 *
 * Strictly honors Online vs Offline isolation: Offline mode executes 100% locally.
 */
class WavyCanvasReadingEngine(
    private val primaryOcr: RegionOcrEngine,
    private val secondaryOcr: RegionOcrEngine? = null,
    private val cloudVerifier: CloudVisionVerifierBackend? = null,
    private val voiceController: VoiceController? = null,
    private val progressManager: ReadingProgressManager? = null,
    private val detector: CanvasDetectionController = CanvasDetectionController(),
    private val preprocessor: ImagePreprocessingEngine = ImagePreprocessingEngine(),
    private val baselineDetector: CurvedBaselineDetector = CurvedBaselineDetector(),
    private val textReconstructor: CurvedTextReconstructionEngine = CurvedTextReconstructionEngine(),
    private val orderReconstructor: ReadingOrderReconstructor = ReadingOrderReconstructor(textReconstructor),
    private val verifier: WavyCanvasVerifier = WavyCanvasVerifier(),
    private val maxSelectiveRetries: Int = 1,
) {
    private val aiVerifier = WavyCanvasAiVerifier(cloudVerifier)

    suspend fun readBitmap(
        bitmap: Bitmap,
        mode: RecognitionEngineMode,
        writingDirectionHint: WritingDirection? = null,
        documentId: String? = null,
        taskId: String = "wavy_canvas",
    ): CanvasReadResult = readSurface(
        surface = GrayscaleSurface.fromBitmap(bitmap),
        mode = mode,
        writingDirectionHint = writingDirectionHint,
        documentId = documentId,
        taskId = taskId,
    )

    suspend fun readJpegBytes(
        jpegBytes: ByteArray,
        mode: RecognitionEngineMode,
        writingDirectionHint: WritingDirection? = null,
        documentId: String? = null,
        taskId: String = "wavy_canvas",
    ): CanvasReadResult {
        val bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
            ?: return emptyErrorResult(mode, "Could not decode image bytes for wavy canvas reading.")
        return try {
            readBitmap(bmp, mode, writingDirectionHint, documentId, taskId)
        } finally {
            bmp.recycle()
        }
    }

    suspend fun readSurface(
        surface: GrayscaleSurface,
        mode: RecognitionEngineMode,
        writingDirectionHint: WritingDirection? = null,
        documentId: String? = null,
        taskId: String = "wavy_canvas",
        referenceGroundTruth: String? = null,
    ): CanvasReadResult {
        val startedMs = System.currentTimeMillis()
        voiceController?.handleEvent(VoiceEvent.TaskStarted(taskId, "Reading canvas"))

        // Stage 1: Canvas Detection Controller
        val structure = detector.analyze(surface, writingDirectionHint)
        val plan = structure.pipelinePlan

        // Stage 2: Image Preprocessing Engine (original reference stays untouched!)
        val preprocessed = preprocessor.preprocess(
            original = surface,
            applyDenoise = plan.applyDenoise,
            applyLocalContrast = plan.applyLocalContrastBoost,
            applySharpen = true,
            invertIfDark = structure.isDarkBackground,
            rotateDeg = if (plan.applyRotationDeskew) structure.dominantAngleDeg else 0f,
            perspectiveQuad = if (plan.applyPerspectiveCorrection) structure.perspectiveQuad else emptyList(),
        )

        // Stage 3: Curved Baseline Detection
        val components = detector.extractInkComponents(
            mask = preprocessed.binaryMask,
            w = preprocessed.binaryWidth,
            h = preprocessed.binaryHeight,
            maxComponents = 2200,
        )
        val baselines = baselineDetector.detectBaselines(
            components = components,
            columns = if (preprocessed.perspectiveCorrected || kotlin.math.abs(preprocessed.rotationCorrectedDeg) >= 1.5f) {
                emptyList()
            } else {
                structure.columns
            },
            writingDirection = structure.writingDirection,
        )

        // Stage 4: Overlapping Local Region Division + Local Geometric Straightening
        val localRegions = if (baselines.isNotEmpty()) {
            textReconstructor.buildLocalRegions(
                surface = preprocessed.enhanced,
                binaryMask = preprocessed.binaryMask,
                baselines = baselines,
            )
        } else {
            // Fallback single/tiled regions when no discrete baselines were segmented.
            buildFallbackTiles(preprocessed.enhanced, plan.enableTiling)
        }

        // Strict Offline isolation: never pass a remote secondary engine when offline!
        val effectiveSecondary = if (mode == RecognitionEngineMode.OFFLINE && secondaryOcr?.isLocalOnly == false) {
            null
        } else {
            secondaryOcr
        }
        val multiPass = MultiPassOcrEngine(
            primaryEngine = primaryOcr,
            secondaryEngine = effectiveSecondary,
        )

        // Stage 5: Multi-Pass OCR Execution
        var ocrOut = multiPass.run(
            originalSurface = surface,
            enhancedSurface = preprocessed.enhanced,
            localRegions = localRegions,
            baselines = baselines,
            plan = plan,
        )
        var allPassWords = ocrOut.passes.flatMap { it.words }

        // Stage 6: Reading Order & Spatial Reconstruction
        var reconstruction = orderReconstructor.reconstruct(
            words = ocrOut.mergedWords,
            baselines = baselines,
            columns = structure.columns,
            writingDirection = structure.writingDirection,
        )

        // Stage 7: Dedicated Verification Controller Check
        var report = verifier.verify(
            structure = structure,
            baselines = baselines,
            localRegions = localRegions,
            reconstruction = reconstruction,
            conflicts = ocrOut.conflicts,
            allPassWords = allPassWords,
        )

        // Stage 8: Selective retry ONLY on problematic/uncertain regions
        var retryRound = 0
        var totalCacheHits = ocrOut.cachedRegionHits
        val combinedPasses = ocrOut.passes.toMutableList()
        while (retryRound < maxSelectiveRetries && report.problematicRegionIds.isNotEmpty()) {
            retryRound++
            val retryIds = report.problematicRegionIds.toSet()
            val retryOut = multiPass.run(
                originalSurface = preprocessed.normalized,
                enhancedSurface = preprocessed.enhanced,
                localRegions = localRegions,
                baselines = baselines,
                plan = plan.copy(targetPasses = 4),
                onlyRegionIds = retryIds,
            )
            totalCacheHits += retryOut.cachedRegionHits
            combinedPasses.addAll(retryOut.passes)
            val keptWords = ocrOut.mergedWords.filter { it.regionId !in retryIds }
            val replacedWords = retryOut.mergedWords.filter { it.regionId in retryIds }
            if (replacedWords.isNotEmpty()) {
                val fusedRetry = keptWords + replacedWords
                ocrOut = ocrOut.copy(
                    mergedWords = fusedRetry,
                    conflicts = (ocrOut.conflicts + retryOut.conflicts).distinctBy { "${it.regionId}:${it.resolvedText}" },
                )
                allPassWords = combinedPasses.flatMap { it.words }
                reconstruction = orderReconstructor.reconstruct(
                    words = fusedRetry,
                    baselines = baselines,
                    columns = structure.columns,
                    writingDirection = structure.writingDirection,
                )
                report = verifier.verify(
                    structure = structure,
                    baselines = baselines,
                    localRegions = localRegions,
                    reconstruction = reconstruction,
                    conflicts = ocrOut.conflicts,
                    allPassWords = allPassWords,
                )
            } else {
                break
            }
        }

        // Stage 9: Optional Online-only Contextual Verification (visual evidence always wins)
        val flaggedRegions = localRegions.filter { it.regionId in report.problematicRegionIds }
        val (finalText, _) = aiVerifier.verifyIfOnline(
            mode = mode,
            structure = structure,
            originalSurface = surface,
            draftText = reconstruction.fullText,
            flaggedRegions = flaggedRegions,
            conflicts = report.conflicts,
        )

        // Stage 10: Long-document persistence hook via existing ChunkManager + ReadingProgressManager
        val isLongDoc = finalText.length >= 600 || reconstruction.paragraphs.size >= 4
        var savedDocId: String? = null
        if (isLongDoc && progressManager != null && !documentId.isNullOrBlank()) {
            val chunks = ChunkManager.chunkDocument(documentId, finalText)
            progressManager.save(buildInitialProgress(documentId, "Canvas $documentId", chunks))
            savedDocId = documentId
        }

        val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(0L)
        val estBytes = preprocessed.estimateBytes() +
            localRegions.sumOf { it.correctedSurface.estimateBytes() }

        val cer = referenceGroundTruth?.let { computeCer(it, finalText) }
        val wer = referenceGroundTruth?.let { computeWer(it, finalText) }

        val metrics = WavyReadMetrics(
            processingTimeMs = elapsedMs,
            estimatedMemoryBytes = estBytes,
            passCount = combinedPasses.size,
            totalRegions = localRegions.size,
            cachedRegionHits = totalCacheHits,
            earlyStopped = ocrOut.earlyStopped,
            missingRegions = report.missingRegionsCount,
            duplicateCount = report.duplicateTokensRemoved,
            averageConfidence = report.recognitionConfidence,
            characterErrorRate = cer,
            wordErrorRate = wer,
        )

        val result = CanvasReadResult(
            extractedText = finalText,
            paragraphs = if (finalText == reconstruction.fullText) reconstruction.paragraphs else finalText.split("\n\n").filter { it.isNotBlank() },
            lines = reconstruction.lines,
            structure = structure,
            passes = combinedPasses,
            verification = report,
            metrics = metrics,
            engineMode = mode,
            ocrEngineSummary = ocrOut.engineSummary,
            unclearRegionIds = report.problematicRegionIds,
            isLongDocument = isLongDoc,
            savedDocumentId = savedDocId,
            errorMessage = if (!primaryOcr.isAvailable && finalText.isBlank()) {
                "Offline Tesseract OCR traineddata is not downloaded yet. Open Settings → Download Model → OCR to install English/Hindi OCR."
            } else {
                null
            },
        )

        voiceController?.handleEvent(
            if (report.verdict == com.example.core.execution.VerificationVerdict.VERIFIED_SUCCESS) {
                VoiceEvent.FinalVerifiedCompletion(taskId, result.buildSpokenSummary(260))
            } else {
                VoiceEvent.FinalPartialOrFailure(taskId, result.buildSpokenSummary(260))
            },
        )

        return result
    }

    /** Multi-page long document continuation joining pages without duplicating overlapping headers/footers. */
    suspend fun readDocumentPages(
        pages: List<GrayscaleSurface>,
        mode: RecognitionEngineMode,
        documentId: String,
    ): List<CanvasReadResult> {
        val results = mutableListOf<CanvasReadResult>()
        val seenParagraphs = LinkedHashSet<String>()
        pages.forEachIndexed { idx, page ->
            val r = readSurface(
                surface = page,
                mode = mode,
                documentId = "${documentId}_p$idx",
                taskId = "${documentId}_p$idx",
            )
            val dedupedParas = r.paragraphs.filter { p ->
                val norm = p.trim().lowercase(Locale.US)
                norm.isNotEmpty() && seenParagraphs.add(norm)
            }
            val dedupedText = dedupedParas.joinToString("\n\n")
            results.add(r.copy(extractedText = dedupedText, paragraphs = dedupedParas, isLongDocument = true, savedDocumentId = documentId))
        }
        if (progressManager != null) {
            val combined = results.joinToString("\n\n") { it.extractedText }.trim()
            if (combined.isNotEmpty()) {
                val chunks = ChunkManager.chunkDocument(documentId, combined)
                progressManager.save(buildInitialProgress(documentId, documentId, chunks))
            }
        }
        return results
    }

    private fun buildInitialProgress(
        documentId: String,
        title: String,
        chunks: List<com.example.core.execution.longtask.ReadingChunk>,
    ): com.example.core.execution.longtask.ReadingProgress {
        val first = chunks.firstOrNull()
        return com.example.core.execution.longtask.ReadingProgress(
            documentId = documentId,
            title = title,
            totalChunks = chunks.size,
            currentChapter = first?.chapter.orEmpty(),
            currentSection = first?.section.orEmpty(),
            currentChunkId = first?.chunkId.orEmpty(),
            currentSequenceNumber = first?.sequenceNumber ?: 0,
            currentCharOffset = first?.charOffsetStart ?: 0,
            completedChunkIds = emptyList(),
            pendingChunkIds = chunks.map { it.chunkId },
            failedChunkIds = emptyList(),
            playbackState = com.example.core.execution.ExecutionTaskStatus.PENDING,
        )
    }

    private fun buildFallbackTiles(surface: GrayscaleSurface, enableTiling: Boolean): List<LocalTextRegion> {
        if (!enableTiling || surface.height <= 420) {
            return listOf(
                LocalTextRegion(
                    regionId = "tile_0",
                    lineId = "tile_line_0",
                    columnIndex = 0,
                    lineIndex = 0,
                    sliceIndex = 0,
                    originalBounds = RectBounds(0f, 0f, surface.width.toFloat(), surface.height.toFloat()),
                    overlapLeftPx = 0f,
                    overlapRightPx = 0f,
                    baseline = null,
                    correctedSurface = surface,
                ),
            )
        }
        val tileH = 360f
        val overlap = 60f
        val tiles = mutableListOf<LocalTextRegion>()
        var y = 0f
        var idx = 0
        while (y < surface.height) {
            val endY = min(surface.height.toFloat(), y + tileH)
            val bounds = RectBounds(0f, y, surface.width.toFloat(), endY)
            tiles.add(
                LocalTextRegion(
                    regionId = "tile_$idx",
                    lineId = "tile_line_$idx",
                    columnIndex = 0,
                    lineIndex = idx,
                    sliceIndex = 0,
                    originalBounds = bounds,
                    overlapLeftPx = 0f,
                    overlapRightPx = 0f,
                    baseline = null,
                    correctedSurface = surface.crop(bounds),
                ),
            )
            if (endY >= surface.height - 1f) break
            y = max(y + 40f, endY - overlap)
            idx++
        }
        return tiles
    }

    private fun emptyErrorResult(mode: RecognitionEngineMode, message: String): CanvasReadResult {
        val emptyBounds = RectBounds(0f, 0f, 1f, 1f)
        val struct = CanvasStructure(
            originalWidth = 1,
            originalHeight = 1,
            canvasBounds = emptyBounds,
            geometryType = CanvasGeometryType.FLAT,
            writingDirection = WritingDirection.LTR,
            dominantAngleDeg = 0f,
            perspectiveSkewRatio = 0f,
            waveAmplitudePx = 0f,
            verticalCurveScore = 0f,
            unevenSpacingScore = 0f,
            estimatedLineHeightPx = 1f,
            columns = emptyList(),
            textRegions = emptyList(),
            paragraphCount = 0,
            perspectiveQuad = emptyList(),
            pipelinePlan = PipelinePlan(false, false, false, false, false, false, false, 1),
            isDarkBackground = false,
        )
        return CanvasReadResult(
            extractedText = "",
            paragraphs = emptyList(),
            lines = emptyList(),
            structure = struct,
            passes = emptyList(),
            verification = WavyVerificationReport(
                verdict = com.example.core.execution.VerificationVerdict.VERIFICATION_FAILED,
                checks = emptyList(),
                problematicRegionIds = emptyList(),
                conflicts = emptyList(),
                missingRegionsCount = 0,
                duplicateTokensRemoved = 0,
                unclearTokenCount = 0,
                recognitionConfidence = 0f,
                summary = message,
            ),
            metrics = WavyReadMetrics(0L, 0L, 0, 0, 0, false, 0, 0, 0f),
            engineMode = mode,
            ocrEngineSummary = primaryOcr.engineName,
            unclearRegionIds = emptyList(),
            errorMessage = message,
        )
    }

    companion object {
        private val CANVAS_READ_PATTERNS = listOf(
            Regex("""\bread\s+(this|the)?\s*(wavy\s+|curved\s+|distorted\s+)?canvas\b"""),
            Regex("""\bread\s+(the\s+)?entire\s+page\b"""),
            Regex("""\bwhat\s+is\s+written\s+(here|on\s+this|on\s+the\s+screen|on\s+this\s+canvas)\b"""),
            Regex("""\bextract\s+all\s+text\b"""),
            Regex("""\bread\s+(this\s+)?wavy\s+text\b"""),
            Regex("""\bread\s+(the\s+)?(whole|entire|full)\s+document\b"""),
            Regex("""\bread\s+curved\s+text\b"""),
            Regex("""\bscan\s+(this|the)\s+(canvas|page|document)\b"""),
        )

        /** Automatic trigger detection matching user phrasing without manual tool setup. */
        fun isCanvasReadCommand(text: String): Boolean {
            val lower = text.trim().lowercase(Locale.US)
            if (lower.isEmpty()) return false
            return CANVAS_READ_PATTERNS.any { it.containsMatchIn(lower) }
        }

        /** Character Error Rate (Levenshtein edit distance / reference length). */
        fun computeCer(reference: String, hypothesis: String): Double {
            val ref = normalizeEval(reference)
            val hyp = normalizeEval(hypothesis)
            if (ref.isEmpty()) return if (hyp.isEmpty()) 0.0 else 1.0
            val dist = CurvedTextReconstructionEngine.levenshtein(ref, hyp)
            return dist.toDouble() / ref.length.toDouble()
        }

        /** Word Error Rate (token Levenshtein distance / reference token count). */
        fun computeWer(reference: String, hypothesis: String): Double {
            val ref = normalizeEval(reference).split(" ").filter { it.isNotBlank() }
            val hyp = normalizeEval(hypothesis).split(" ").filter { it.isNotBlank() }
            if (ref.isEmpty()) return if (hyp.isEmpty()) 0.0 else 1.0
            val prev = IntArray(hyp.size + 1) { it }
            val curr = IntArray(hyp.size + 1)
            for (i in 1..ref.size) {
                curr[0] = i
                for (j in 1..hyp.size) {
                    val cost = if (ref[i - 1] == hyp[j - 1]) 0 else 1
                    curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                }
                System.arraycopy(curr, 0, prev, 0, prev.size)
            }
            return prev[hyp.size].toDouble() / ref.size.toDouble()
        }

        private fun normalizeEval(s: String): String =
            s.trim().replace(Regex("""\s+"""), " ")

        /** Default factory wired to Stardive's existing Tesseract4Android OCR & ReadingProgressManager. */
        fun createDefault(
            context: Context,
            cloudVerifier: CloudVisionVerifierBackend? = null,
            voiceController: VoiceController? = null,
        ): WavyCanvasReadingEngine {
            val appCtx = context.applicationContext
            return WavyCanvasReadingEngine(
                primaryOcr = TesseractRegionOcrEngine(appCtx),
                cloudVerifier = cloudVerifier,
                voiceController = voiceController,
                progressManager = ReadingProgressManager(appCtx),
            )
        }
    }
}
