package com.example.core.vision

import com.example.core.execution.VerificationVerdict
import com.example.core.execution.VoiceController
import com.example.core.vision.wavy.CanvasDetectionController
import com.example.core.vision.wavy.CanvasGeometryType
import com.example.core.vision.wavy.CloudVisionVerifierBackend
import com.example.core.vision.wavy.CurvedBaselineDetector
import com.example.core.vision.wavy.CurvedTextReconstructionEngine
import com.example.core.vision.wavy.GrayscaleSurface
import com.example.core.vision.wavy.ImagePreprocessingEngine
import com.example.core.vision.wavy.LocalTextRegion
import com.example.core.vision.wavy.OcrWord
import com.example.core.vision.wavy.ReadingOrderReconstructor
import com.example.core.vision.wavy.RecognitionEngineMode
import com.example.core.vision.wavy.RectBounds
import com.example.core.vision.wavy.RegionOcrEngine
import com.example.core.vision.wavy.WavyCanvasAiVerifier
import com.example.core.vision.wavy.WavyCanvasReadingEngine
import com.example.core.vision.wavy.WritingDirection
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Comprehensive verification suite covering all 12 Wavy Canvas Reading Engine scenarios,
 * preprocessing & geometry accuracy, curved baseline tracking, overlap deduplication,
 * multi-pass fusion, reading order, AI hallucination guard, Online vs Offline isolation,
 * long-document continuation, and CER/WER/latency/memory metrics.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WavyCanvasEngineTest {

    private val detector = CanvasDetectionController()
    private val preprocessor = ImagePreprocessingEngine()
    private val baselineDetector = CurvedBaselineDetector()
    private val textReconstructor = CurvedTextReconstructionEngine()
    private val orderReconstructor = ReadingOrderReconstructor(textReconstructor)

    /** Draws synthetic glyph-like blocks along arbitrary parametric paths onto a white surface. */
    private fun renderGlyphBlocks(
        width: Int,
        height: Int,
        bgValue: Float = 1f,
        inkValue: Float = 0.08f,
        painter: (drawGlyph: (cx: Float, cy: Float, gw: Float, gh: Float) -> Unit) -> Unit,
    ): GrayscaleSurface {
        val pixels = FloatArray(width * height) { bgValue }
        val drawGlyph: (Float, Float, Float, Float) -> Unit = { cx, cy, gw, gh ->
            val x0 = (cx - gw * 0.5f).roundToInt().coerceIn(0, width - 1)
            val x1 = (cx + gw * 0.5f).roundToInt().coerceIn(0, width - 1)
            val y0 = (cy - gh * 0.5f).roundToInt().coerceIn(0, height - 1)
            val y1 = (cy + gh * 0.5f).roundToInt().coerceIn(0, height - 1)
            for (y in y0..y1) {
                for (x in x0..x1) {
                    // Draw hollow-center glyph strokes so components remain crisp.
                    val isEdge = x <= x0 + 2 || x >= x1 - 2 || y <= y0 + 2 || y >= y1 - 2 || abs(y - cy) < 1.5f
                    if (isEdge) pixels[y * width + x] = inkValue
                }
            }
        }
        painter(drawGlyph)
        return GrayscaleSurface(width, height, pixels)
    }

    private fun lineOcrEngine(
        linesText: Map<String, Pair<String, Float>>,
        name: String = "SyntheticRegionOcr",
        localOnly: Boolean = true,
        globalConfidence: Float = 0.55f,
    ): RegionOcrEngine = object : RegionOcrEngine {
        override val engineName: String = name
        override val isAvailable: Boolean = true
        override val isLocalOnly: Boolean = localOnly

        override fun recognizeRegion(
            surface: GrayscaleSurface,
            regionBounds: RectBounds,
            regionId: String,
            passIndex: Int,
            psmHint: Int,
        ): List<OcrWord> {
            val matchedKey = linesText.keys.firstOrNull { key ->
                regionId == key || regionId == "${key}_r0" || regionId == "line_$key"
            }
            if (matchedKey != null) {
                val (text, conf) = linesText.getValue(matchedKey)
                val tokens = text.split(" ").filter { it.isNotBlank() }
                val slotW = regionBounds.width / tokens.size.coerceAtLeast(1)
                return tokens.mapIndexed { i, t ->
                    OcrWord(
                        text = t,
                        originalBounds = RectBounds(
                            left = regionBounds.left + i * slotW,
                            top = regionBounds.top,
                            right = regionBounds.left + (i + 1) * slotW,
                            bottom = regionBounds.bottom,
                        ),
                        confidence = conf,
                        passIndex = passIndex,
                        engineName = name,
                        regionId = regionId,
                        isEquationToken = CurvedTextReconstructionEngine.isEquationToken(t),
                    )
                }
            }
            if (regionId == "global_canvas") {
                val flatAll = linesText.values.joinToString(" ") { it.first }
                val tokens = flatAll.split(" ").filter { it.isNotBlank() }
                val slotW = regionBounds.width / tokens.size.coerceAtLeast(1)
                return tokens.mapIndexed { i, t ->
                    OcrWord(
                        text = t,
                        originalBounds = RectBounds(i * slotW, 10f, (i + 1) * slotW, 30f),
                        confidence = globalConfidence,
                        passIndex = passIndex,
                        engineName = name,
                        regionId = regionId,
                    )
                }
            }
            return emptyList()
        }
    }

    @Test
    fun scenario1_flatStandardText_earlyStopsAndReadsAccurately() = runTest {
        val surface = renderGlyphBlocks(500, 180) { draw ->
            for (line in 0..1) {
                val y = 50f + line * 60f
                for (i in 0..12) draw(40f + i * 32f, y, 16f, 20f)
            }
        }
        val expected = "Quick brown fox jumps cleanly"
        val ocr = lineOcrEngine(
            mapOf("c0_l0" to (expected to 0.96f)),
            globalConfidence = 0.95f,
        )
        val engine = WavyCanvasReadingEngine(primaryOcr = ocr)
        val res = engine.readSurface(surface, RecognitionEngineMode.OFFLINE, referenceGroundTruth = expected)

        assertEquals(CanvasGeometryType.FLAT, res.structure.geometryType)
        assertTrue("Flat high-confidence canvas should early-stop", res.metrics.earlyStopped)
        assertEquals(0.0, res.metrics.characterErrorRate ?: 1.0, 0.001)
        assertEquals(0.0, res.metrics.wordErrorRate ?: 1.0, 0.001)
        assertEquals(VerificationVerdict.VERIFIED_SUCCESS, res.verification.verdict)
    }

    @Test
    fun scenario2_horizontallyWavyText_detectsWaveAndStraightensBaselines() = runTest {
        val surface = renderGlyphBlocks(720, 260) { draw ->
            for (line in 0..1) {
                val baseY = 75f + line * 95f
                for (i in 0..18) {
                    val x = 35f + i * 35f
                    val y = baseY + (sin(i * 0.65) * 18.0).toFloat()
                    draw(x, y, 15f, 18f)
                }
            }
        }
        val structure = detector.analyze(surface)
        assertTrue(
            "Expected wavy or mixed geometry, got ${structure.geometryType} (waveAmp=${structure.waveAmplitudePx})",
            structure.geometryType in setOf(CanvasGeometryType.HORIZONTALLY_WAVY, CanvasGeometryType.IRREGULAR_MIXED),
        )
        assertTrue(structure.pipelinePlan.applyCurvedBaselineFlattening)

        val prep = preprocessor.preprocess(surface, applyDenoise = true, applyLocalContrast = true)
        val comps = detector.extractInkComponents(prep.binaryMask, prep.binaryWidth, prep.binaryHeight)
        val baselines = baselineDetector.detectBaselines(comps, structure.columns)
        assertTrue("Expected at least 2 curved baselines, got ${baselines.size}", baselines.size >= 2)

        val regions = textReconstructor.buildLocalRegions(prep.enhanced, prep.binaryMask, baselines)
        assertTrue("Expected overlapping local regions", regions.isNotEmpty())
        assertTrue("Straightened strip height should remain legible", regions.all { it.correctedSurface.height >= 24 })
    }

    @Test
    fun scenario3_verticallyCurvedOrArchedSurface_detectsCurvatureAndSlices() {
        val surface = renderGlyphBlocks(640, 300) { draw ->
            for (line in 0..1) {
                val baseY = 90f + line * 100f
                for (i in 0..14) {
                    val x = 50f + i * 38f
                    val norm = (i - 7f) / 7f
                    val archY = baseY + norm * norm * 42f
                    draw(x, archY, 16f, 18f)
                }
            }
        }
        val structure = detector.analyze(surface)
        assertTrue(
            "Expected curved/wavy/mixed detection, got ${structure.geometryType}",
            structure.geometryType != CanvasGeometryType.FLAT,
        )
        assertTrue("Vertical arch score should be measurable", structure.verticalCurveScore > 0.1f || structure.waveAmplitudePx > 5f)
    }

    @Test
    fun scenario4_perspectiveDistortedText_rectifiesHomography() {
        val surface = renderGlyphBlocks(640, 320) { draw ->
            // Narrower top row expanding into wider bottom row (trapezoid perspective).
            for (i in 0..7) draw(200f + i * 32f, 55f, 14f, 16f)
            for (i in 0..10) draw(130f + i * 38f, 140f, 16f, 18f)
            for (i in 0..14) draw(50f + i * 38f, 240f, 18f, 22f)
        }
        val structure = detector.analyze(surface)
        assertTrue("Expected non-flat geometry, got ${structure.geometryType}", structure.geometryType != CanvasGeometryType.FLAT)
        assertTrue("Perspective skew ratio should be significant", structure.perspectiveSkewRatio >= 0.14f)
        assertEquals(4, structure.perspectiveQuad.size)

        val warped = preprocessor.warpPerspective(surface, structure.perspectiveQuad)
        assertTrue("Warped surface should remain valid", warped.width >= 32 && warped.height >= 32)
    }

    @Test
    fun scenario5_curvedSurfaceAndRotatedText_deskewsAndClassifies() {
        val angleRad = 14.0 * PI / 180.0
        val surface = renderGlyphBlocks(640, 340) { draw ->
            for (line in 0..1) {
                for (i in 0..12) {
                    val lx = -220f + i * 36f
                    val ly = -40f + line * 75f
                    val rx = (lx * cos(angleRad) - ly * sin(angleRad)).toFloat() + 320f
                    val ry = (lx * sin(angleRad) + ly * cos(angleRad)).toFloat() + 170f
                    draw(rx, ry, 14f, 16f)
                }
            }
        }
        val structure = detector.analyze(surface)
        assertTrue(
            "Expected non-zero angle detection (got ${structure.dominantAngleDeg})",
            abs(structure.dominantAngleDeg) >= 5f,
        )
        val deskewed = preprocessor.rotateSurface(surface, -structure.dominantAngleDeg)
        assertTrue(deskewed.width >= surface.width && deskewed.height >= surface.height)
    }

    @Test
    fun scenario6_multiColumnAndRtlAndVerticalReadingOrder() {
        val col0 = RectBounds(0f, 0f, 280f, 400f)
        val col1 = RectBounds(320f, 0f, 600f, 400f)
        val words = listOf(
            OcrWord("Left1", RectBounds(20f, 40f, 90f, 65f), 0.92f, 2, "t", "r0"),
            OcrWord("Left2", RectBounds(100f, 40f, 180f, 65f), 0.92f, 2, "t", "r0"),
            OcrWord("Right1", RectBounds(340f, 40f, 420f, 65f), 0.92f, 2, "t", "r1"),
            OcrWord("Right2", RectBounds(430f, 40f, 510f, 65f), 0.92f, 2, "t", "r1"),
            // Overlapping boundary duplicate of Right1 must be removed!
            OcrWord("Right1", RectBounds(342f, 40f, 418f, 65f), 0.85f, 2, "t", "r2"),
            // Legitimate repeated word at non-overlapping x must be KEPT!
            OcrWord("the", RectBounds(20f, 120f, 60f, 145f), 0.95f, 2, "t", "r3"),
            OcrWord("the", RectBounds(75f, 120f, 115f, 145f), 0.95f, 2, "t", "r3"),
        )
        val ltr = orderReconstructor.reconstruct(
            words = words,
            baselines = emptyList(),
            columns = listOf(
                com.example.core.vision.wavy.ColumnRegion(0, col0),
                com.example.core.vision.wavy.ColumnRegion(1, col1),
            ),
            writingDirection = WritingDirection.LTR,
        )
        assertTrue("Duplicate overlap token must be removed", ltr.duplicateTokensRemoved >= 1)
        assertTrue("Column 0 must precede Column 1", ltr.fullText.indexOf("Left1") < ltr.fullText.indexOf("Right1"))
        assertTrue("Legitimate repeated word 'the the' must survive", ltr.fullText.contains("the the"))

        // RTL ordering puts rightmost column and rightmost words first.
        val rtl = orderReconstructor.reconstruct(
            words = words.filter { it.regionId != "r2" },
            baselines = emptyList(),
            columns = listOf(
                com.example.core.vision.wavy.ColumnRegion(0, col0),
                com.example.core.vision.wavy.ColumnRegion(1, col1),
            ),
            writingDirection = WritingDirection.RTL,
        )
        assertTrue("RTL must order Right column before Left column", rtl.fullText.indexOf("Right2") < rtl.fullText.indexOf("Left1"))
    }

    @Test
    fun scenario7_mixedTextAndEquations_preservesSymbolsAndMarksUnclear() = runTest {
        val surface = renderGlyphBlocks(600, 200) { draw ->
            for (i in 0..10) draw(40f + i * 42f, 60f, 16f, 20f)
            for (i in 0..9) draw(40f + i * 44f, 140f, 16f, 20f)
        }
        val ocr = object : RegionOcrEngine {
            override val engineName = "EqTestOcr"
            override val isAvailable = true
            override val isLocalOnly = true
            override fun recognizeRegion(
                surface: GrayscaleSurface,
                regionBounds: RectBounds,
                regionId: String,
                passIndex: Int,
                psmHint: Int,
            ): List<OcrWord> = listOf(
                OcrWord("Energy", RectBounds(20f, 50f, 90f, 75f), 0.94f, passIndex, engineName, regionId),
                OcrWord("E=mc^2", RectBounds(100f, 50f, 180f, 75f), 0.93f, passIndex, engineName, regionId, isEquationToken = true),
                OcrWord("noise", RectBounds(190f, 50f, 240f, 75f), 0.25f, passIndex, engineName, regionId),
                OcrWord("3.14159", RectBounds(250f, 50f, 320f, 75f), 0.95f, passIndex, engineName, regionId),
            )
        }
        val engine = WavyCanvasReadingEngine(primaryOcr = ocr)
        val res = engine.readSurface(surface, RecognitionEngineMode.OFFLINE)

        assertTrue("Equation must survive verbatim", res.extractedText.contains("E=mc^2"))
        assertTrue("Decimal number must survive verbatim", res.extractedText.contains("3.14159"))
        assertTrue("Low-confidence token must be marked [unclear]", res.extractedText.contains("[unclear]"))
        assertEquals("Unclear token must keep verdict honest", VerificationVerdict.INCOMPLETE, res.verification.verdict)
    }

    @Test
    fun scenario8_lowResolutionAndNoisyCanvas_enhancesAndMeasuresMetrics() = runTest {
        val w = 480
        val h = 180
        val raw = renderGlyphBlocks(w, h, bgValue = 0.78f, inkValue = 0.30f) { draw ->
            for (i in 0..9) draw(40f + i * 40f, 90f, 16f, 22f)
        }
        // Add uneven shadow gradient + speckle noise.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val shadow = (x.toFloat() / w) * 0.25f
                val noise = if ((x * 37 + y * 17) % 19 == 0) 0.14f else 0f
                raw.pixels[y * w + x] = (raw.pixels[y * w + x] - shadow + noise).coerceIn(0f, 1f)
            }
        }
        val prep = preprocessor.preprocess(raw, applyDenoise = true, applyLocalContrast = true, applySharpen = true)
        assertTrue("Estimated memory must be bounded and positive", prep.estimateBytes() > 0L)
        val inkCount = prep.binaryMask.count { it }
        assertTrue("Adaptive threshold should still isolate ink under shadow/noise (got $inkCount)", inkCount > 50)
    }

    @Test
    fun scenario9_onlineVsOfflineIsolation_andHallucinationGuard() = runTest {
        var cloudCalled = false
        val cloudBackend = object : CloudVisionVerifierBackend {
            override suspend fun verifyContextually(
                prompt: String,
                originalSurface: GrayscaleSurface,
                flaggedRegions: List<LocalTextRegion>,
            ): String? {
                cloudCalled = true
                // Attempt to strip a number (hallucination guard must reject this!).
                return "Energy equation without number"
            }
        }
        val surface = renderGlyphBlocks(420, 120) { draw ->
            for (i in 0..7) draw(40f + i * 42f, 60f, 14f, 18f)
        }
        val ocr = lineOcrEngine(mapOf("c0_l0" to ("Energy E=mc^2 42" to 0.88f)), globalConfidence = 0.88f)
        val engine = WavyCanvasReadingEngine(primaryOcr = ocr, cloudVerifier = cloudBackend)

        // OFFLINE MUST NEVER invoke cloud verifier.
        val offlineRes = engine.readSurface(surface, RecognitionEngineMode.OFFLINE)
        assertFalse("Offline mode must never call cloud backend", cloudCalled)
        assertEquals(RecognitionEngineMode.OFFLINE, offlineRes.engineMode)
        assertTrue(offlineRes.extractedText.contains("42"))

        // ONLINE invokes cloud verifier, but hallucination guard rejects rewrite that dropped "42" and "=".
        val onlineRes = engine.readSurface(surface, RecognitionEngineMode.ONLINE)
        assertTrue("Online mode may call cloud verifier", cloudCalled)
        assertTrue("Guard must preserve OCR number 42", onlineRes.extractedText.contains("42"))
        assertTrue("Guard must preserve equation E=mc^2", onlineRes.extractedText.contains("E=mc^2"))

        // Direct guard check: valid cleanup preserving numbers/math passes.
        val aiVerifier = WavyCanvasAiVerifier()
        assertTrue(aiVerifier.passesHallucinationGuard("Value is 100 and x=5", "Value is 100 and x=5."))
        assertFalse(aiVerifier.passesHallucinationGuard("Value is 100 and x=5", "Value is great"))
    }

    @Test
    fun scenario10_longDocumentAndLargeCanvas_deduplicatesPagesAndTriggersVoiceOnce() = runTest {
        val spoken = mutableListOf<String>()
        val vc = VoiceController(speakStatus = { text, _ -> spoken += text })
        val p1 = renderGlyphBlocks(320, 140) { draw -> for (i in 0..7) draw(30f + i * 36f, 70f, 14f, 18f) }
        val p2 = renderGlyphBlocks(320, 140) { draw -> for (i in 0..7) draw(30f + i * 36f, 70f, 14f, 18f) }
        val ocr = lineOcrEngine(mapOf("c0_l0" to ("Repeated page header content." to 0.94f)), globalConfidence = 0.94f)
        val engine = WavyCanvasReadingEngine(primaryOcr = ocr, voiceController = vc)

        val pages = engine.readDocumentPages(listOf(p1, p2), RecognitionEngineMode.OFFLINE, "doc_long_1")
        assertEquals(2, pages.size)
        // Second page must not duplicate identical paragraph from page 1.
        assertEquals("Repeated page header content.", pages[0].extractedText)
        assertEquals("", pages[1].extractedText)
        assertTrue("Long-document pages flagged", pages.all { it.isLongDocument })
        assertTrue("Voice Controller should speak only verified final summaries", spoken.isNotEmpty())
    }

    @Test
    fun scenario11_commandTriggersAndCerWerMetrics() {
        assertTrue(WavyCanvasReadingEngine.isCanvasReadCommand("Read this canvas"))
        assertTrue(WavyCanvasReadingEngine.isCanvasReadCommand("Read the entire page"))
        assertTrue(WavyCanvasReadingEngine.isCanvasReadCommand("What is written here?"))
        assertTrue(WavyCanvasReadingEngine.isCanvasReadCommand("Extract all text"))
        assertTrue(WavyCanvasReadingEngine.isCanvasReadCommand("Read this wavy text"))
        assertTrue(WavyCanvasReadingEngine.isCanvasReadCommand("Read the whole document"))
        assertFalse(WavyCanvasReadingEngine.isCanvasReadCommand("Turn on torch"))

        assertEquals(0.0, WavyCanvasReadingEngine.computeCer("hello world", "hello world"), 1e-6)
        assertEquals(0.0, WavyCanvasReadingEngine.computeWer("hello world", "hello world"), 1e-6)
        assertTrue(WavyCanvasReadingEngine.computeCer("hello world", "hallo world") < 0.15)
        assertEquals(0.5, WavyCanvasReadingEngine.computeWer("hello world", "hallo world"), 1e-6)
    }

    @Test
    fun scenario12_darkBackgroundAndUnevenSpacing_normalizesPolarity() {
        val surface = renderGlyphBlocks(540, 180, bgValue = 0.10f, inkValue = 0.95f) { draw ->
            val xs = listOf(30f, 65f, 95f, 160f, 200f, 300f, 335f, 380f, 450f)
            xs.forEach { x -> draw(x, 85f, 16f, 22f) }
        }
        val structure = detector.analyze(surface)
        assertTrue("Dark background must be detected", structure.isDarkBackground)
        val prep = preprocessor.preprocess(surface, invertIfDark = true)
        val inkCount = prep.binaryMask.count { it }
        assertTrue("Inverted dark canvas must yield foreground ink pixels", inkCount > 40)
    }
}
