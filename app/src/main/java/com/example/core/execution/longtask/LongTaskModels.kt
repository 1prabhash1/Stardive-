package com.example.core.execution.longtask

import com.example.core.execution.ExecutionTaskStatus

/**
 * Represents one ordered, non-overlapping chunk of a long document or book.
 * Chunking preserves 100% of the source text — nothing is summarized or skipped.
 */
data class ReadingChunk(
    val chunkId: String,
    val taskId: String,
    val documentId: String,
    val sequenceNumber: Int,
    val chapter: String,
    val section: String,
    val paragraphIndex: Int,
    val charOffsetStart: Int,
    val charOffsetEnd: Int,
    val text: String,
    val status: ExecutionTaskStatus = ExecutionTaskStatus.PENDING,
    val retryCount: Int = 0,
    val errorInfo: String? = null,
    val isChapterStart: Boolean = false,
)

/**
 * Persistent reading progress record surviving pause, interruption, and service restarts.
 */
data class ReadingProgress(
    val documentId: String,
    val title: String,
    val totalChunks: Int,
    val currentChapter: String = "",
    val currentSection: String = "",
    val currentChunkId: String = "",
    val currentSequenceNumber: Int = 0,
    val currentCharOffset: Int = 0,
    val completedChunkIds: List<String> = emptyList(),
    val pendingChunkIds: List<String> = emptyList(),
    val failedChunkIds: List<String> = emptyList(),
    val playbackState: ExecutionTaskStatus = ExecutionTaskStatus.PENDING,
    val lastCompletedChunkId: String = "",
    val lastCompletedSequenceNumber: Int = -1,
    val lastCompletedCharOffset: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val isAllChunksCompleted: Boolean
        get() = totalChunks > 0 && completedChunkIds.size == totalChunks && pendingChunkIds.isEmpty() && failedChunkIds.isEmpty()
}

/** Callback-driven TTS playback contract so chunks complete ONLY on actual playback completion. */
interface TtsPlaybackEngine {
    fun prepare(chunk: ReadingChunk) {}
    fun play(
        chunk: ReadingChunk,
        onStarted: () -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit,
    )
    fun pause()
    fun stop()
    fun release() {}
}
