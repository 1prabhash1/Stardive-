package com.example.core.vision.wavy

import android.content.Context
import android.graphics.Bitmap
import com.example.core.offline.OfflineModelCatalog
import com.googlecode.tesseract.android.TessBaseAPI
import java.util.LinkedHashMap
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pluggable region-level OCR backend so existing Tesseract4Android, optional cloud Vision,
 * and deterministic test engines all run through the identical multi-pass pipeline.
 */
interface RegionOcrEngine {
    val engineName: String
    val isAvailable: Boolean
    val isLocalOnly: Boolean

    fun recognizeRegion(
        surface: GrayscaleSurface,
        regionBounds: RectBounds,
        regionId: String,
        passIndex: Int,
        psmHint: Int = PSM_SINGLE_LINE,
    ): List<OcrWord>

    companion object {
        const val PSM_AUTO = 3
        const val PSM_SINGLE_BLOCK = 6
        const val PSM_SINGLE_LINE = 7
        const val PSM_SPARSE_TEXT = 11
    }
}

/**
 * Reuses Stardive's already-installed Tesseract4Android 4.9.0 library and `OfflineModelCatalog`
 * traineddata (`eng` + `hin`). Zero extra bloated dependencies required; 100% offline.
 */
class TesseractRegionOcrEngine(
    private val context: Context,
) : RegionOcrEngine {
    override val engineName: String = "Tesseract4Android"
    override val isLocalOnly: Boolean = true

    override val isAvailable: Boolean
        get() = OfflineModelCatalog.installedOcrLangCodes(context).isNotEmpty()

    override fun recognizeRegion(
        surface: GrayscaleSurface,
        regionBounds: RectBounds,
        regionId: String,
        passIndex: Int,
        psmHint: Int,
    ): List<OcrWord> {
        val langs = OfflineModelCatalog.installedOcrLangCodes(context)
        if (langs.isEmpty()) return emptyList()
        val dataPath = OfflineModelCatalog.ocrRootDir(context).absolutePath
        val langSpec = langs.joinToString("+")
        val tess = TessBaseAPI()
        var bmp: Bitmap? = null
        return try {
            if (!tess.init(dataPath, langSpec)) return emptyList()
            tess.setPageSegMode(psmHint)
            bmp = surface.toBitmap()
            tess.setImage(bmp)
            val fullText = tess.utF8Text.orEmpty().trim()
            if (fullText.isEmpty()) return emptyList()
            val meanConf = (tess.meanConfidence() / 100f).coerceIn(0f, 1f)
            val tokens = fullText.split(Regex("""\s+""")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return emptyList()
            val slotW = regionBounds.width / tokens.size.coerceAtLeast(1)
            tokens.mapIndexed { idx, token ->
                val wx0 = regionBounds.left + idx * slotW
                OcrWord(
                    text = token,
                    originalBounds = RectBounds(wx0, regionBounds.top, wx0 + slotW, regionBounds.bottom),
                    confidence = meanConf,
                    passIndex = passIndex,
                    engineName = engineName,
                    regionId = regionId,
                    isEquationToken = CurvedTextReconstructionEngine.isEquationToken(token),
                )
            }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { tess.recycle() }
            runCatching { bmp?.recycle() }
        }
    }
}

/**
 * 5-Pass Multi-Pass OCR Recognition System with Performance Optimization:
 * - Pass 1: Original / lightly normalized canvas
 * - Pass 2: Preprocessed & locally corrected overlapping regions
 * - Pass 3: Individual straightened curved lines (for wavy/curved/mixed canvases)
 * - Pass 4: Secondary engine / alternative segmentation comparison on disagreements & low-conf regions
 * - Pass 5: Final fused consensus reconstruction with conflict recording
 *
 * Includes bounded LRU OCR caching, early stopping for high-confidence flat text,
 * and selective reprocessing of uncertain regions only.
 */
class MultiPassOcrEngine(
    private val primaryEngine: RegionOcrEngine,
    private val secondaryEngine: RegionOcrEngine? = null,
    private val earlyStopConfidence: Float = 0.91f,
    private val maxCacheEntries: Int = 128,
) {
    data class MultiPassOutput(
        val passes: List<OcrPassResult>,
        val mergedWords: List<OcrWord>,
        val conflicts: List<OcrConflict>,
        val cachedRegionHits: Int,
        val earlyStopped: Boolean,
        val engineSummary: String,
    )

    private val regionCache = object : LinkedHashMap<Long, List<OcrWord>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<OcrWord>>?): Boolean =
            size > maxCacheEntries
    }

    fun clearCache() {
        synchronized(regionCache) { regionCache.clear() }
    }

    fun run(
        originalSurface: GrayscaleSurface,
        enhancedSurface: GrayscaleSurface,
        localRegions: List<LocalTextRegion>,
        baselines: List<CurvedBaseline>,
        plan: PipelinePlan,
        onlyRegionIds: Set<String>? = null,
    ): MultiPassOutput {
        val passes = mutableListOf<OcrPassResult>()
        val targetRegions = if (onlyRegionIds.isNullOrEmpty()) localRegions else localRegions.filter { it.regionId in onlyRegionIds }
        var cacheHits = 0
        var earlyStopped = false

        // Pass 1: Original canvas global read
        val p1Start = System.currentTimeMillis()
        val p1Bounds = RectBounds(0f, 0f, originalSurface.width.toFloat(), originalSurface.height.toFloat())
        val pass1Words = runCached(
            engine = primaryEngine,
            surface = originalSurface,
            bounds = p1Bounds,
            regionId = "global_canvas",
            passIndex = 1,
            psm = RegionOcrEngine.PSM_AUTO,
        ).let { (w, hit) -> if (hit) cacheHits++; w }
        val p1Conf = avgConf(pass1Words)
        passes.add(
            OcrPassResult(
                passIndex = 1,
                passName = "Original Canvas",
                engineName = primaryEngine.engineName,
                words = pass1Words,
                averageConfidence = p1Conf,
                durationMs = (System.currentTimeMillis() - p1Start).coerceAtLeast(0L),
            ),
        )

        // Early stop ONLY for flat clean canvases with high confidence and no selective retry request.
        if (onlyRegionIds.isNullOrEmpty() &&
            !plan.applyCurvedBaselineFlattening &&
            !plan.applyPerspectiveCorrection &&
            plan.targetPasses <= 2 &&
            pass1Words.isNotEmpty() &&
            p1Conf >= earlyStopConfidence
        ) {
            earlyStopped = true
            return MultiPassOutput(
                passes = passes,
                mergedWords = pass1Words,
                conflicts = emptyList(),
                cachedRegionHits = cacheHits,
                earlyStopped = true,
                engineSummary = primaryEngine.engineName,
            )
        }

        // Pass 2: Preprocessed & locally corrected overlapping regions
        val p2Start = System.currentTimeMillis()
        val pass2Words = mutableListOf<OcrWord>()
        for (region in targetRegions) {
            val (words, hit) = runCached(
                engine = primaryEngine,
                surface = region.correctedSurface,
                bounds = region.originalBounds,
                regionId = region.regionId,
                passIndex = 2,
                psm = RegionOcrEngine.PSM_SINGLE_LINE,
            )
            if (hit) cacheHits++
            pass2Words.addAll(words)
        }
        passes.add(
            OcrPassResult(
                passIndex = 2,
                passName = "Corrected Local Regions",
                engineName = primaryEngine.engineName,
                words = pass2Words,
                averageConfidence = avgConf(pass2Words),
                durationMs = (System.currentTimeMillis() - p2Start).coerceAtLeast(0L),
            ),
        )

        // Pass 3: Individual curved line sweep (for wavy/curved/perspective/mixed canvases or low conf)
        val pass3Words = mutableListOf<OcrWord>()
        if (plan.applyCurvedBaselineFlattening || plan.targetPasses >= 3 || avgConf(pass2Words) < 0.78f) {
            val p3Start = System.currentTimeMillis()
            val reconstructor = CurvedTextReconstructionEngine()
            for (bl in baselines) {
                if (onlyRegionIds != null && targetRegions.none { it.lineId == bl.lineId }) continue
                val strip = if (!bl.isVertical && bl.waveAmplitudePx >= 1.5f) {
                    reconstructor.straightenCurvedStrip(enhancedSurface, bl, bl.bounds.left, bl.bounds.right)
                } else {
                    enhancedSurface.crop(bl.bounds.expand(6f, 8f, enhancedSurface.width.toFloat(), enhancedSurface.height.toFloat()))
                }
                val (words, hit) = runCached(
                    engine = primaryEngine,
                    surface = strip,
                    bounds = bl.bounds,
                    regionId = "line_${bl.lineId}",
                    passIndex = 3,
                    psm = RegionOcrEngine.PSM_SINGLE_LINE,
                )
                if (hit) cacheHits++
                pass3Words.addAll(words)
            }
            passes.add(
                OcrPassResult(
                    passIndex = 3,
                    passName = "Curved Line Sweep",
                    engineName = primaryEngine.engineName,
                    words = pass3Words,
                    averageConfidence = avgConf(pass3Words),
                    durationMs = (System.currentTimeMillis() - p3Start).coerceAtLeast(0L),
                ),
            )
        }

        // Pass 4: Secondary OCR engine / alternative segmentation comparison on uncertain or disagreeing regions
        val uncertainRegionIds = findUncertainRegions(pass2Words, targetRegions)
        val pass4Words = mutableListOf<OcrWord>()
        val altEngine = secondaryEngine ?: primaryEngine
        if (uncertainRegionIds.isNotEmpty() || secondaryEngine != null) {
            val p4Start = System.currentTimeMillis()
            val compareRegions = if (secondaryEngine != null) {
                targetRegions
            } else {
                targetRegions.filter { it.regionId in uncertainRegionIds }
            }
            for (region in compareRegions) {
                val (words, hit) = runCached(
                    engine = altEngine,
                    surface = region.correctedSurface,
                    bounds = region.originalBounds,
                    regionId = region.regionId,
                    passIndex = 4,
                    psm = RegionOcrEngine.PSM_SINGLE_BLOCK,
                )
                if (hit) cacheHits++
                pass4Words.addAll(words)
            }
            passes.add(
                OcrPassResult(
                    passIndex = 4,
                    passName = if (secondaryEngine != null) "Secondary Engine Comparison" else "Alternative Segmentation Re-check",
                    engineName = altEngine.engineName,
                    words = pass4Words,
                    averageConfidence = avgConf(pass4Words),
                    durationMs = (System.currentTimeMillis() - p4Start).coerceAtLeast(0L),
                ),
            )
        }

        // Pass 5: Final fused reconstruction selecting highest-evidence consensus & recording conflicts
        val p5Start = System.currentTimeMillis()
        val (merged, conflicts) = fuseMultiPassWords(
            pass1 = pass1Words,
            pass2 = pass2Words,
            pass3 = pass3Words,
            pass4 = pass4Words,
            preferCorrected = plan.applyCurvedBaselineFlattening || plan.applyPerspectiveCorrection || plan.applyRotationDeskew,
        )
        passes.add(
            OcrPassResult(
                passIndex = 5,
                passName = "Final Consensus Reconstruction",
                engineName = "MultiPassFusion",
                words = merged,
                averageConfidence = avgConf(merged),
                durationMs = (System.currentTimeMillis() - p5Start).coerceAtLeast(0L),
            ),
        )

        val engineSummary = if (secondaryEngine != null && secondaryEngine.isAvailable) {
            "${primaryEngine.engineName} + ${secondaryEngine.engineName}"
        } else {
            primaryEngine.engineName
        }

        return MultiPassOutput(
            passes = passes,
            mergedWords = merged,
            conflicts = conflicts,
            cachedRegionHits = cacheHits,
            earlyStopped = earlyStopped,
            engineSummary = engineSummary,
        )
    }

    private fun runCached(
        engine: RegionOcrEngine,
        surface: GrayscaleSurface,
        bounds: RectBounds,
        regionId: String,
        passIndex: Int,
        psm: Int,
    ): Pair<List<OcrWord>, Boolean> {
        val key = computeSurfaceHash(surface, engine.engineName, psm, regionId)
        synchronized(regionCache) {
            val cached = regionCache[key]
            if (cached != null) return cached.map { it.copy(passIndex = passIndex) } to true
        }
        val words = if (engine.isAvailable) {
            runCatching { engine.recognizeRegion(surface, bounds, regionId, passIndex, psm) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        synchronized(regionCache) {
            regionCache[key] = words
        }
        return words to false
    }

    private fun findUncertainRegions(words: List<OcrWord>, regions: List<LocalTextRegion>): Set<String> {
        val grouped = words.groupBy { it.regionId }
        val uncertain = mutableSetOf<String>()
        for (r in regions) {
            val rw = grouped[r.regionId].orEmpty()
            if (rw.isEmpty() || rw.any { it.confidence < 0.72f }) {
                uncertain.add(r.regionId)
            }
        }
        return uncertain
    }

    private fun fuseMultiPassWords(
        pass1: List<OcrWord>,
        pass2: List<OcrWord>,
        pass3: List<OcrWord>,
        pass4: List<OcrWord>,
        preferCorrected: Boolean,
    ): Pair<List<OcrWord>, List<OcrConflict>> {
        val conflicts = mutableListOf<OcrConflict>()
        // Choose strongest base stream: corrected regions/lines always win on distorted canvases!
        val primaryStream = when {
            preferCorrected && pass2.isNotEmpty() -> pass2
            pass2.isNotEmpty() && avgConf(pass2) >= avgConf(pass1) - 0.03f -> pass2
            pass3.isNotEmpty() && avgConf(pass3) > avgConf(pass1) -> pass3
            pass1.isNotEmpty() -> pass1
            pass3.isNotEmpty() -> pass3
            else -> pass4
        }
        if (primaryStream.isEmpty()) return emptyList<OcrWord>() to emptyList()

        val alternates = pass3 + pass4 + (if (primaryStream !== pass1) pass1 else emptyList())
        val fused = mutableListOf<OcrWord>()
        for (word in primaryStream) {
            val matchingAlts = alternates.filter { alt ->
                alt.originalBounds.iou(word.originalBounds) >= 0.30f ||
                    (alt.regionId == word.regionId && absCenterX(alt, word) <= max(18f, word.originalBounds.width * 0.65f))
            }
            if (matchingAlts.isEmpty()) {
                fused.add(word)
                continue
            }
            val votes = LinkedHashMap<String, Float>()
            votes[word.text] = (votes[word.text] ?: 0f) + word.confidence * (if (preferCorrected) 1.15f else 1.0f)
            for (alt in matchingAlts) {
                val boost = if (alt.passIndex == 4) 1.12f else 1.0f
                votes[alt.text] = (votes[alt.text] ?: 0f) + alt.confidence * boost
            }
            val sortedVotes = votes.entries.sortedByDescending { it.value }
            val winner = sortedVotes.first()
            if (sortedVotes.size > 1) {
                val runnerUp = sortedVotes[1]
                val isRealConflict = !winner.key.equals(runnerUp.key, ignoreCase = false) &&
                    runnerUp.value >= winner.value * 0.72f
                if (isRealConflict) {
                    val lowEvidence = word.confidence < 0.55f && runnerUp.value >= winner.value * 0.90f
                    val resolved = if (lowEvidence) CurvedTextReconstructionEngine.UNCLEAR_MARKER else winner.key
                    conflicts.add(
                        OcrConflict(
                            regionId = word.regionId,
                            bounds = word.originalBounds,
                            candidates = sortedVotes.map { it.key to it.value.coerceIn(0f, 1f) },
                            resolvedText = resolved,
                            markedUnclear = lowEvidence,
                        ),
                    )
                    fused.add(
                        word.copy(
                            text = resolved,
                            confidence = if (lowEvidence) min(word.confidence, 0.35f) else max(word.confidence, 0.68f),
                            passIndex = 5,
                            isUnclear = lowEvidence,
                        ),
                    )
                    continue
                }
            }
            val boostedConf = if (matchingAlts.any { it.text == winner.key }) {
                min(0.99f, word.confidence + 0.08f)
            } else {
                word.confidence
            }
            fused.add(word.copy(text = winner.key, confidence = boostedConf, passIndex = 5))
        }
        return fused to conflicts
    }

    private fun absCenterX(a: OcrWord, b: OcrWord): Float = kotlin.math.abs(a.originalBounds.centerX - b.originalBounds.centerX)

    private fun avgConf(words: List<OcrWord>): Float =
        if (words.isEmpty()) 0f else words.map { it.confidence }.average().toFloat().coerceIn(0f, 1f)

    private fun computeSurfaceHash(surface: GrayscaleSurface, engine: String, psm: Int, regionId: String): Long {
        var h = 1125899906842597L
        h = 31L * h + engine.hashCode()
        h = 31L * h + psm
        h = 31L * h + regionId.hashCode()
        h = 31L * h + surface.width
        h = 31L * h + surface.height
        val step = max(1, surface.pixels.size / 64)
        var i = 0
        while (i < surface.pixels.size) {
            h = 31L * h + (surface.pixels[i] * 255f).toInt()
            i += step
        }
        return h
    }
}
