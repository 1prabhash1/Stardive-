package com.example.core.gaming

import android.graphics.RectF
import com.example.core.protocol.Observation
import com.example.core.protocol.ScreenElement
import com.example.core.vision.wavy.GrayscaleSurface
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight, region-based Game Screen Perception Engine.
 *
 * - Compares tiny 32x18 downsampled luminance grids to measure screen change ratio and skip
 *   unnecessary full-screen processing on static frames.
 * - Combines Accessibility node roles/labels (when exposed by game UI/overlays) with fast
 *   HUD-region heuristics (health bar, score corner, minimap corner) without continuous
 *   heavy vision/OCR inference.
 * - Maintains a compact cached [GameStateSnapshot] and supports region-only queries.
 */
class GameScreenPerceptionEngine {

    @Volatile
    private var lastGrid: FloatArray? = null

    @Volatile
    private var lastRevision: Long = -1L

    @Volatile
    private var cachedSnapshot: GameStateSnapshot? = null

    fun currentSnapshot(): GameStateSnapshot? = cachedSnapshot

    fun clearCache() {
        lastGrid = null
        lastRevision = -1L
        cachedSnapshot = null
    }

    /** Computes lightweight change ratio (0f..1f) between the latest surface and previous frame. */
    fun computeChangedRatio(surface: GrayscaleSurface?): Float {
        if (surface == null) return 0f
        val cur = downsampleGrid(surface, GRID_W, GRID_H)
        val prev = lastGrid
        lastGrid = cur
        if (prev == null || prev.size != cur.size) return 1f
        var changed = 0
        for (i in cur.indices) {
            if (abs(cur[i] - prev[i]) >= CHANGE_THRESHOLD) changed++
        }
        return changed.toFloat() / cur.size.toFloat()
    }

    /**
     * Updates the lightweight game-state snapshot if screen revision or pixels changed.
     * Reuses cached snapshot immediately when frame is unchanged.
     */
    fun analyze(
        observation: Observation?,
        surface: GrayscaleSurface? = null,
        screenRevision: Long = 0L,
        forceRefresh: Boolean = false,
    ): GameStateSnapshot {
        val now = System.currentTimeMillis()
        val existing = cachedSnapshot
        if (!forceRefresh && existing != null && screenRevision > 0L && screenRevision == lastRevision &&
            (now - existing.capturedAtMs) < CACHE_TTL_MS && surface == null
        ) {
            return existing
        }

        val changeRatio = if (surface != null) computeChangedRatio(surface) else {
            if (screenRevision != lastRevision) 1f else 0f
        }
        if (!forceRefresh && existing != null && surface != null && changeRatio < MIN_MEANINGFUL_CHANGE &&
            existing.packageName == observation?.appPackage.orEmpty()
        ) {
            return existing.copy(changedRegionRatio = changeRatio)
        }

        val width = (observation?.width?.toFloat() ?: surface?.width?.toFloat() ?: 1080f).coerceAtLeast(1f)
        val height = (observation?.height?.toFloat() ?: surface?.height?.toFloat() ?: 1920f).coerceAtLeast(1f)
        val pkg = observation?.appPackage.orEmpty()
        val elements = mutableListOf<GameHudElement>()

        // 1. Extract interactive game UI / menu / button elements exposed by Android Accessibility.
        observation?.elements.orEmpty().forEachIndexed { idx, el ->
            val label = el.label.trim()
            if (label.isEmpty() && !el.isClickable) return@forEachIndexed
            val bounds = RectF(
                el.x.toFloat(),
                el.y.toFloat(),
                (el.x + el.width).toFloat(),
                (el.y + el.height).toFloat(),
            )
            elements.add(
                GameHudElement(
                    id = "hud_el_${el.index.takeIf { it > 0 } ?: idx}",
                    label = label.ifBlank { el.kind },
                    kind = classifyElementKind(el, label, bounds, width, height),
                    bounds = bounds,
                    confidence = 0.90f,
                ),
            )
        }

        // 2. Fast region-based HUD probes when the game renders pure Canvas/OpenGL without Accessibility labels.
        var hasHealth = elements.any { it.kind == GameElementKind.HEALTH }
        var hasScore = elements.any { it.kind == GameElementKind.SCORE }
        var hasMap = elements.any { it.kind == GameElementKind.MAP }

        if (surface != null) {
            if (!hasHealth && regionHasHighContrastStrip(surface, 0.02f, 0.02f, 0.36f, 0.12f)) {
                hasHealth = true
                elements.add(
                    GameHudElement(
                        id = "hud_health_est",
                        label = "Health/Status bar",
                        kind = GameElementKind.HEALTH,
                        bounds = RectF(width * 0.02f, height * 0.02f, width * 0.36f, height * 0.12f),
                        confidence = 0.52f,
                    ),
                )
            }
            if (!hasScore && regionHasHighContrastStrip(surface, 0.35f, 0.02f, 0.65f, 0.12f)) {
                hasScore = true
                elements.add(
                    GameHudElement(
                        id = "hud_score_est",
                        label = "Score/Timer region",
                        kind = GameElementKind.SCORE,
                        bounds = RectF(width * 0.35f, height * 0.02f, width * 0.65f, height * 0.12f),
                        confidence = 0.48f,
                    ),
                )
            }
            if (!hasMap && regionHasHighContrastStrip(surface, 0.72f, 0.02f, 0.98f, 0.28f)) {
                hasMap = true
                elements.add(
                    GameHudElement(
                        id = "hud_map_est",
                        label = "Minimap corner",
                        kind = GameElementKind.MAP,
                        bounds = RectF(width * 0.72f, height * 0.02f, width * 0.98f, height * 0.28f),
                        confidence = 0.50f,
                    ),
                )
            }
        }

        val summary = buildSummary(pkg, elements, hasHealth, hasScore, hasMap, changeRatio)
        val snapshot = GameStateSnapshot(
            packageName = pkg,
            revision = screenRevision,
            capturedAtMs = now,
            elements = elements,
            changedRegionRatio = changeRatio,
            hasHealthIndicator = hasHealth,
            hasScoreIndicator = hasScore,
            hasMapIndicator = hasMap,
            summary = summary,
        )
        lastRevision = screenRevision
        cachedSnapshot = snapshot
        return snapshot
    }

    /** Crops & checks contrast density inside a single normalized region without full-screen processing. */
    fun regionHasHighContrastStrip(
        surface: GrayscaleSurface,
        nx1: Float,
        ny1: Float,
        nx2: Float,
        ny2: Float,
    ): Boolean {
        val x0 = (nx1 * surface.width).toInt().coerceIn(0, surface.width - 1)
        val x1 = (nx2 * surface.width).toInt().coerceIn(x0 + 1, surface.width)
        val y0 = (ny1 * surface.height).toInt().coerceIn(0, surface.height - 1)
        val y1 = (ny2 * surface.height).toInt().coerceIn(y0 + 1, surface.height)
        val stepX = max(1, (x1 - x0) / 16)
        val stepY = max(1, (y1 - y0) / 12)
        var minV = 1f
        var maxV = 0f
        var edges = 0
        var prev = surface.get(x0, y0)
        for (y in y0 until y1 step stepY) {
            for (x in x0 until x1 step stepX) {
                val v = surface.get(x, y)
                if (v < minV) minV = v
                if (v > maxV) maxV = v
                if (abs(v - prev) > 0.22f) edges++
                prev = v
            }
        }
        return (maxV - minV) >= 0.35f && edges >= 4
    }

    fun estimatedMemoryBytes(): Long = (lastGrid?.size?.toLong() ?: 0L) * 4L + (cachedSnapshot?.elements?.size?.toLong() ?: 0L) * 96L

    private fun classifyElementKind(
        el: ScreenElement,
        label: String,
        bounds: RectF,
        screenW: Float,
        screenH: Float,
    ): GameElementKind {
        val lower = label.lowercase()
        return when {
            lower.contains("health") || lower.contains("hp") || lower.contains("life") || lower.contains("hearts") ->
                GameElementKind.HEALTH
            lower.contains("score") || lower.contains("points") || lower.contains("coins") || lower.contains("xp") ->
                GameElementKind.SCORE
            lower.contains("map") || lower.contains("radar") || lower.contains("compass") ->
                GameElementKind.MAP
            lower.contains("menu") || lower.contains("pause") || lower.contains("settings") || lower.contains("inventory") ->
                GameElementKind.MENU
            lower.contains("player") || lower.contains("hero") || lower.contains("character") || lower.contains("avatar") ->
                GameElementKind.CHARACTER
            lower.contains("tap to") || lower.contains("press ") || lower.contains("mission") || lower.contains("objective") ->
                GameElementKind.INSTRUCTION
            el.isClickable && bounds.width() < screenW * 0.45f && bounds.height() < screenH * 0.25f ->
                GameElementKind.BUTTON
            else -> GameElementKind.INTERACTIVE
        }
    }

    private fun downsampleGrid(surface: GrayscaleSurface, gw: Int, gh: Int): FloatArray {
        val out = FloatArray(gw * gh)
        val cellW = surface.width.toFloat() / gw
        val cellH = surface.height.toFloat() / gh
        for (gy in 0 until gh) {
            val y = min(surface.height - 1, ((gy + 0.5f) * cellH).toInt())
            for (gx in 0 until gw) {
                val x = min(surface.width - 1, ((gx + 0.5f) * cellW).toInt())
                out[gy * gw + gx] = surface.get(x, y)
            }
        }
        return out
    }

    private fun buildSummary(
        pkg: String,
        elements: List<GameHudElement>,
        hasHealth: Boolean,
        hasScore: Boolean,
        hasMap: Boolean,
        changeRatio: Float,
    ): String {
        val parts = mutableListOf<String>()
        if (pkg.isNotBlank()) parts += pkg.substringAfterLast('.')
        val btnCount = elements.count { it.kind == GameElementKind.BUTTON || it.kind == GameElementKind.MENU }
        if (btnCount > 0) parts += "$btnCount controls"
        if (hasHealth) parts += "health HUD"
        if (hasScore) parts += "score HUD"
        if (hasMap) parts += "map"
        val motion = when {
            changeRatio >= 0.25f -> "active scene"
            changeRatio >= 0.04f -> "minor update"
            else -> "static"
        }
        parts += motion
        return parts.joinToString(" · ")
    }

    companion object {
        private const val GRID_W = 32
        private const val GRID_H = 18
        private const val CHANGE_THRESHOLD = 0.08f
        private const val MIN_MEANINGFUL_CHANGE = 0.03f
        private const val CACHE_TTL_MS = 900L
    }
}
