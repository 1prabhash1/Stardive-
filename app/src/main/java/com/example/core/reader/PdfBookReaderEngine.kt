package com.example.core.reader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.core.visual.VisualRequestOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

data class BookReaderState(
    val bookTitle: String = "",
    val uriString: String? = null,
    val isPdf: Boolean = false,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val currentPageImageBytes: ByteArray? = null,
    val currentPageText: String = "",
    val explanation: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Offline Book & PDF Reader Engine using Android's built-in PdfRenderer (zero extra native bloat)
 * plus plain-text/markdown chapter chunking. Pushes rendered pages and structured explanations
 * straight into VisualRequestOverlay so users can study books/PDFs visually over any screen.
 */
object PdfBookReaderEngine {

    private const val LOCAL_PDF_COPY = "active_reader_book.pdf"
    private const val LOCAL_TXT_COPY = "active_reader_book.txt"
    private const val TXT_PAGE_CHARS = 1200

    private val _state = MutableStateFlow(BookReaderState())
    val state: StateFlow<BookReaderState> = _state.asStateFlow()

    private var textChunks: List<String> = emptyList()

    suspend fun openDocument(context: Context, uri: Uri, displayTitle: String = "Book"): BookReaderState {
        val ctx = context.applicationContext
        _state.value = _state.value.copy(isLoading = true, errorMessage = null)
        return withContext(Dispatchers.IO) {
            runCatching {
                runCatching {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val mime = ctx.contentResolver.getType(uri).orEmpty().lowercase()
                val title = resolveFileName(ctx, uri).ifBlank { displayTitle }
                val isPdf = mime.contains("pdf") || title.lowercase().endsWith(".pdf")

                if (isPdf) {
                    val out = File(ctx.filesDir, LOCAL_PDF_COPY)
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(out).use { fos -> input.copyTo(fos) }
                    } ?: error("Unable to open PDF stream.")
                    val count = readPdfPageCount(out)
                    val firstBytes = renderPdfPageBytes(out, 0)
                    val defaultNote = "Loaded \"$title\" ($count pages). Tap Explain Page for a clear breakdown, or use Next/Prev to browse."
                    val next = BookReaderState(
                        bookTitle = title,
                        uriString = uri.toString(),
                        isPdf = true,
                        pageIndex = 0,
                        pageCount = count,
                        currentPageImageBytes = firstBytes,
                        currentPageText = "",
                        explanation = defaultNote,
                        isLoading = false,
                    )
                    _state.value = next
                    VisualRequestOverlay.show(
                        context = ctx,
                        title = "$title · Page 1",
                        explanation = defaultNote,
                        imageBytes = firstBytes,
                        sourceLabel = "BOOK READER",
                        pageIndex = 0,
                        pageCount = count,
                        isPdfPage = true,
                        popFloatingOverlay = false,
                    )
                    next
                } else {
                    val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Unable to read book text.")
                    File(ctx.filesDir, LOCAL_TXT_COPY).writeText(text)
                    textChunks = chunkTextIntoPages(text)
                    val firstPage = textChunks.firstOrNull().orEmpty()
                    val explanation = buildStructuredExplanation(title, 0, firstPage)
                    val next = BookReaderState(
                        bookTitle = title,
                        uriString = uri.toString(),
                        isPdf = false,
                        pageIndex = 0,
                        pageCount = textChunks.size,
                        currentPageImageBytes = null,
                        currentPageText = firstPage,
                        explanation = explanation,
                        isLoading = false,
                    )
                    _state.value = next
                    VisualRequestOverlay.show(
                        context = ctx,
                        title = "$title · Part 1",
                        explanation = explanation,
                        sourceLabel = "BOOK READER",
                        pageIndex = 0,
                        pageCount = textChunks.size,
                        isPdfPage = true,
                        popFloatingOverlay = false,
                    )
                    next
                }
            }.getOrElse { err ->
                val errState = _state.value.copy(
                    isLoading = false,
                    errorMessage = "Could not open file: ${err.localizedMessage ?: "Unknown error"}",
                )
                _state.value = errState
                errState
            }
        }
    }

    suspend fun goToPage(context: Context, index: Int, showFloating: Boolean = true): BookReaderState {
        val ctx = context.applicationContext
        val cur = _state.value
        if (cur.pageCount <= 0) return cur
        val target = index.coerceIn(0, cur.pageCount - 1)
        return withContext(Dispatchers.IO) {
            if (cur.isPdf) {
                val file = File(ctx.filesDir, LOCAL_PDF_COPY)
                if (!file.isFile) return@withContext cur
                val bytes = renderPdfPageBytes(file, target)
                val note = "Page ${target + 1} of ${cur.pageCount} from \"${cur.bookTitle}\". Tap Explain to summarize key points."
                val next = cur.copy(
                    pageIndex = target,
                    currentPageImageBytes = bytes,
                    explanation = note,
                    errorMessage = null,
                )
                _state.value = next
                if (showFloating) {
                    VisualRequestOverlay.show(
                        context = ctx,
                        title = "${cur.bookTitle} · Page ${target + 1}",
                        explanation = note,
                        imageBytes = bytes,
                        sourceLabel = "BOOK READER",
                        pageIndex = target,
                        pageCount = cur.pageCount,
                        isPdfPage = true,
                        popFloatingOverlay = true,
                    )
                }
                next
            } else {
                val chunks = if (textChunks.isNotEmpty()) textChunks else {
                    val f = File(ctx.filesDir, LOCAL_TXT_COPY)
                    if (f.isFile) chunkTextIntoPages(f.readText()).also { textChunks = it } else emptyList()
                }
                val chunk = chunks.getOrNull(target).orEmpty()
                val note = buildStructuredExplanation(cur.bookTitle, target, chunk)
                val next = cur.copy(
                    pageIndex = target,
                    currentPageText = chunk,
                    explanation = note,
                    errorMessage = null,
                )
                _state.value = next
                if (showFloating) {
                    VisualRequestOverlay.show(
                        context = ctx,
                        title = "${cur.bookTitle} · Part ${target + 1}",
                        explanation = note,
                        sourceLabel = "BOOK READER",
                        pageIndex = target,
                        pageCount = cur.pageCount,
                        isPdfPage = true,
                        popFloatingOverlay = true,
                    )
                }
                next
            }
        }
    }

    /** Produces a crisp study breakdown locally (no cloud dependency) or hands text to the active AI model. */
    fun buildStructuredExplanation(title: String, pageIndex: Int, rawText: String): String {
        val clean = rawText.trim()
        if (clean.isEmpty()) {
            return "Page ${pageIndex + 1} of \"$title\" is an image/scanned PDF page. Ask Stardive AI to explain this page visually using the active model."
        }
        val sentences = clean
            .replace("\n", " ")
            .split(Regex("""(?<=[.!?।])\s+"""))
            .map { it.trim() }
            .filter { it.length > 20 }
        val lead = sentences.firstOrNull() ?: clean.take(220)
        val keyPoints = sentences.drop(1).take(3)
        return buildString {
            appendLine("Overview (Part ${pageIndex + 1}):")
            appendLine(lead)
            if (keyPoints.isNotEmpty()) {
                appendLine()
                appendLine("Key takeaways:")
                keyPoints.forEach { appendLine("• $it") }
            }
        }.trim()
    }

    internal fun chunkTextIntoPages(text: String, maxCharsPerPage: Int = TXT_PAGE_CHARS): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return listOf("")
        val out = mutableListOf<String>()
        var cursor = 0
        while (cursor < clean.length) {
            var end = (cursor + maxCharsPerPage).coerceAtMost(clean.length)
            if (end < clean.length) {
                val space = clean.lastIndexOf(' ', end)
                if (space > cursor + maxCharsPerPage / 2) end = space
            }
            out.add(clean.substring(cursor, end).trim())
            cursor = end
            while (cursor < clean.length && clean[cursor].isWhitespace()) cursor++
        }
        return out
    }

    fun setExplanation(context: Context, text: String, showFloating: Boolean = true) {
        val next = _state.value.copy(explanation = text.trim())
        _state.value = next
        if (showFloating) {
            VisualRequestOverlay.show(
                context = context,
                title = "${next.bookTitle.ifBlank { "Visual Reader" }} · Page ${next.pageIndex + 1}",
                explanation = next.explanation,
                imageBytes = next.currentPageImageBytes,
                sourceLabel = "BOOK READER",
                pageIndex = next.pageIndex,
                pageCount = next.pageCount,
                isPdfPage = true,
                popFloatingOverlay = true,
            )
        }
    }

    private fun readPdfPageCount(pdfFile: File): Int {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer -> return renderer.pageCount }
        }
    }

    private fun renderPdfPageBytes(pdfFile: File, index: Int): ByteArray? = runCatching {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                if (renderer.pageCount == 0) return null
                renderer.openPage(index.coerceIn(0, renderer.pageCount - 1)).use { page ->
                    val maxW = 900
                    val scale = maxW.toFloat() / page.width.coerceAtLeast(1)
                    val w = maxW
                    val h = (page.height * scale).toInt().coerceIn(200, 1400)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
                    bmp.recycle()
                    out.toByteArray()
                }
            }
        }
    }.getOrNull()

    private fun resolveFileName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0).orEmpty() else ""
        }.orEmpty()
    }.getOrDefault("")
}
