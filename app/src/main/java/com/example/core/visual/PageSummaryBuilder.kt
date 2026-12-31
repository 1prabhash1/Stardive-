package com.example.core.visual

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Builds a 4-slide [VisualSummary] for summarizing any current app screen or webpage,
 * attaching a featured picture of the main target (AI-cropped region or hero center crop)
 * saved to cache storage so [com.example.ui.components.VisualTopicSlidesCard] displays it immediately.
 */
object PageSummaryBuilder {

    private const val MAX_CACHED_IMAGES = 10
    private const val MAX_IMAGE_DIM = 1280

    fun build(
        context: Context,
        title: String,
        summary: String,
        keyPoints: List<String>,
        highlights: List<String>,
        url: String,
        jpegBytes: ByteArray?,
        cropNorm: FloatArray? = null, // optional [x1, y1, x2, y2] normalized 0f..1f
    ): VisualSummary {
        val cleanTitle = title.trim().ifBlank { "Page Summary" }
        val cleanSummary = summary.trim().ifBlank { "Here is a concise summary of the current screen." }
        val cleanPoints = keyPoints.map { it.trim() }.filter { it.isNotEmpty() }.take(5)
        val cleanHighlights = highlights.map { it.trim() }.filter { it.isNotEmpty() }.take(5)
        val cleanUrl = url.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
        val domain = cleanUrl.takeIf { it.isNotEmpty() }?.let {
            runCatching { URI(it).host?.removePrefix("www.") }.getOrNull().orEmpty()
        }.orEmpty()

        val imageUri = jpegBytes?.let { bytes ->
            saveMainTargetImage(context, bytes, cropNorm)
        }.takeIf { !it.isNullOrBlank() }

        val bulletFallback = cleanPoints.ifEmpty {
            cleanSummary.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length > 8 }.take(4)
        }
        val timelineItems = bulletFallback.mapIndexed { idx, point ->
            VisualTimelineItem(
                year = "${idx + 1}",
                headline = point,
                url = cleanUrl.takeIf { it.isNotEmpty() },
            )
        }
        val closerBody = when {
            cleanHighlights.isNotEmpty() -> cleanHighlights.joinToString("\n• ", prefix = "• ")
            bulletFallback.size >= 2 -> bulletFallback.drop(1).joinToString("\n• ", prefix = "• ")
            else -> cleanSummary
        }
        val sources = if (cleanUrl.isNotEmpty()) {
            listOf(
                VisualSourceItem(
                    title = if (domain.isNotEmpty()) domain else cleanTitle,
                    url = cleanUrl,
                    domain = domain.ifEmpty { "web" },
                )
            )
        } else {
            emptyList()
        }
        val fullText = buildString {
            append("$cleanTitle\n$cleanSummary")
            if (cleanPoints.isNotEmpty()) {
                append("\n\nKey points:\n")
                cleanPoints.forEach { append("• $it\n") }
            }
        }.trim()
        val timestamp = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

        return VisualSummary(
            topic = cleanTitle,
            subtitle = if (domain.isNotEmpty()) "Summary · $domain" else "Page Summary",
            imageUrl = imageUri,
            imageFileTitle = if (imageUri != null) "Main target preview" else null,
            wikidataId = null,
            slide1Extract = cleanSummary,
            timeline = timelineItems,
            closerLookBody = closerBody,
            closerLookHighlights = cleanHighlights.ifEmpty { bulletFallback.take(3) },
            newsHeadlines = cleanPoints,
            sources = sources,
            fullTextResponse = fullText,
            timestampFormatted = timestamp,
        )
    }

    private fun saveMainTargetImage(
        context: Context,
        jpegBytes: ByteArray,
        cropNorm: FloatArray?,
    ): String {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, boundsOpts)
            var sample = 1
            while (maxOf(boundsOpts.outWidth / sample, boundsOpts.outHeight / sample) > MAX_IMAGE_DIM) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val fullBitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts) ?: return ""

            val w = fullBitmap.width
            val h = fullBitmap.height
            val targetBitmap = if (cropNorm != null && cropNorm.size == 4) {
                val x1 = (cropNorm[0].coerceIn(0f, 0.9f) * w).toInt()
                val y1 = (cropNorm[1].coerceIn(0f, 0.9f) * h).toInt()
                val x2 = (cropNorm[2].coerceIn(0.1f, 1f) * w).toInt()
                val y2 = (cropNorm[3].coerceIn(0.1f, 1f) * h).toInt()
                val cw = (x2 - x1).coerceAtLeast((w * 0.18f).toInt()).coerceAtMost(w - x1)
                val ch = (y2 - y1).coerceAtLeast((h * 0.14f).toInt()).coerceAtMost(h - y1)
                if (cw > 32 && ch > 32) {
                    Bitmap.createBitmap(fullBitmap, x1, y1, cw, ch)
                } else {
                    fullBitmap
                }
            } else {
                // Default hero crop skipping top system status/address bar (10%) and bottom nav bar (12%)
                val top = (h * 0.10f).toInt()
                val cropH = (h * 0.62f).toInt().coerceAtMost(h - top)
                if (w > 64 && cropH > 64) {
                    Bitmap.createBitmap(fullBitmap, 0, top, w, cropH)
                } else {
                    fullBitmap
                }
            }

            pruneOldCacheFiles(context.cacheDir)
            val outFile = File(context.cacheDir, "page_summary_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                targetBitmap.compress(Bitmap.CompressFormat.JPEG, 86, fos)
            }
            if (targetBitmap !== fullBitmap) targetBitmap.recycle()
            fullBitmap.recycle()
            "file://${outFile.absolutePath}"
        }.getOrDefault("")
    }

    private fun pruneOldCacheFiles(cacheDir: File) {
        runCatching {
            val files = cacheDir.listFiles { f -> f.name.startsWith("page_summary_") && f.name.endsWith(".jpg") }
                ?.sortedByDescending { it.lastModified() }
                ?: return
            files.drop(MAX_CACHED_IMAGES - 1).forEach { it.delete() }
        }
    }
}
