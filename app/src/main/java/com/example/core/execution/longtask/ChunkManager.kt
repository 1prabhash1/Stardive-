package com.example.core.execution.longtask

import java.util.Locale

/**
 * Detects long-duration commands and decomposes books/documents into strictly ordered,
 * bounded-size TTS chunks without removing, summarizing, or silently skipping any text.
 */
object ChunkManager {

    private val LONG_TASK_KEYWORDS = listOf(
        "read the entire book",
        "read entire book",
        "read whole book",
        "read this book",
        "read the book",
        "read aloud",
        "read the document",
        "read entire document",
        "read whole document",
        "read all chapters",
        "read chapter",
        "continue reading",
        "resume reading",
        "process all sections",
        "multiple documents",
        "multiple files",
    )

    private val CHAPTER_HEADER_REGEX = Regex("""(?im)^\s*(chapter\s+[0-9ivxlcdm]+(?:\s*[:.\-–]\s*.*)?|part\s+[0-9ivxlcdm]+(?:\s*[:.\-–]\s*.*)?|#\s+.+)$""")
    private val SECTION_HEADER_REGEX = Regex("""(?im)^\s*(section\s+[0-9.]+(?:\s*[:.\-–]\s*.*)?|##+\s+.+)$""")

    fun isLongDurationCommand(command: String): Boolean {
        val lower = command.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return false
        return LONG_TASK_KEYWORDS.any { lower.contains(it) } ||
            (lower.contains("read ") && (lower.contains("book") || lower.contains("document") || lower.contains("article") || lower.contains("pdf")))
    }

    /**
     * Splits [content] into chapters -> sections -> paragraphs -> bounded sentence chunks.
     * Guarantees every non-blank character from [content] is retained in exact order.
     */
    fun chunkDocument(
        documentId: String,
        content: String,
        maxCharsPerChunk: Int = DEFAULT_MAX_CHARS_PER_CHUNK,
    ): List<ReadingChunk> {
        val safeMax = maxCharsPerChunk.coerceIn(120, 1200)
        if (content.isBlank()) return emptyList()

        val chunks = mutableListOf<ReadingChunk>()
        var currentChapter = "Chapter 1"
        var currentSection = "Section 1"
        var nextChapterStartsFlag = true
        var seq = 0
        var paragraphIdx = 0
        var cursor = 0

        val blocks = splitIntoParagraphBlocks(content)
        for (block in blocks) {
            val trimmed = block.text.trim()
            if (trimmed.isEmpty()) {
                cursor = block.endOffset
                continue
            }

            if (CHAPTER_HEADER_REGEX.matches(trimmed)) {
                currentChapter = trimmed.removePrefix("#").trim()
                currentSection = currentChapter
                nextChapterStartsFlag = true
            } else if (SECTION_HEADER_REGEX.matches(trimmed)) {
                currentSection = trimmed.trimStart('#').trim()
            }

            val subTexts = splitPreservingAllText(trimmed, safeMax)
            for (subText in subTexts) {
                val localStart = content.indexOf(subText, startIndex = block.startOffset.coerceAtLeast(0))
                    .takeIf { it >= 0 } ?: cursor
                val localEnd = localStart + subText.length
                val chunkId = "${documentId}_chunk_${seq}"
                chunks += ReadingChunk(
                    chunkId = chunkId,
                    taskId = "long_${chunkId}",
                    documentId = documentId,
                    sequenceNumber = seq,
                    chapter = currentChapter,
                    section = currentSection,
                    paragraphIndex = paragraphIdx,
                    charOffsetStart = localStart,
                    charOffsetEnd = localEnd,
                    text = subText,
                    isChapterStart = nextChapterStartsFlag,
                )
                nextChapterStartsFlag = false
                seq++
                cursor = localEnd
            }
            paragraphIdx++
        }

        return chunks
    }

    /** Returns the index of the first chunk belonging to the next distinct chapter/section. */
    fun findNextSectionIndex(chunks: List<ReadingChunk>, currentIndex: Int): Int? {
        if (chunks.isEmpty() || currentIndex < 0 || currentIndex >= chunks.lastIndex) return null
        val cur = chunks[currentIndex]
        for (i in (currentIndex + 1) until chunks.size) {
            if (chunks[i].chapter != cur.chapter || chunks[i].section != cur.section) {
                return i
            }
        }
        return null
    }

    /** Returns the index of the start of the previous distinct chapter/section. */
    fun findPreviousSectionIndex(chunks: List<ReadingChunk>, currentIndex: Int): Int? {
        if (chunks.isEmpty() || currentIndex <= 0) return null
        val cur = chunks[currentIndex.coerceAtMost(chunks.lastIndex)]
        var idx = currentIndex - 1
        while (idx >= 0 && chunks[idx].chapter == cur.chapter && chunks[idx].section == cur.section) {
            idx--
        }
        if (idx < 0) return 0
        val targetChapter = chunks[idx].chapter
        val targetSection = chunks[idx].section
        while (idx > 0 && chunks[idx - 1].chapter == targetChapter && chunks[idx - 1].section == targetSection) {
            idx--
        }
        return idx
    }

    private data class OffsetBlock(val startOffset: Int, val endOffset: Int, val text: String)

    private fun splitIntoParagraphBlocks(content: String): List<OffsetBlock> {
        val result = mutableListOf<OffsetBlock>()
        var start = 0
        val matcher = Regex("""(?:\r?\n){2,}""").findAll(content)
        for (m in matcher) {
            if (m.range.first > start) {
                result += OffsetBlock(start, m.range.first, content.substring(start, m.range.first))
            }
            start = m.range.last + 1
        }
        if (start < content.length) {
            result += OffsetBlock(start, content.length, content.substring(start))
        }
        return result
    }

    /** Splits oversized paragraphs cleanly at sentence or word boundaries without dropping any text. */
    private fun splitPreservingAllText(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val out = mutableListOf<String>()
        var remaining = text
        while (remaining.length > maxChars) {
            val window = remaining.substring(0, maxChars)
            val sentenceBreak = maxOf(
                window.lastIndexOf(". "),
                window.lastIndexOf("! "),
                window.lastIndexOf("? "),
                window.lastIndexOf(".\n"),
            )
            val cut = when {
                sentenceBreak >= maxChars / 3 -> sentenceBreak + 1
                window.lastIndexOf(' ') >= maxChars / 3 -> window.lastIndexOf(' ')
                else -> maxChars
            }
            val piece = remaining.substring(0, cut).trim()
            if (piece.isNotEmpty()) out += piece
            remaining = remaining.substring(cut).trimStart()
        }
        if (remaining.isNotEmpty()) out += remaining.trim()
        return out
    }

    const val DEFAULT_MAX_CHARS_PER_CHUNK = 420
}
