package com.example.core.execution.longtask

import com.example.core.execution.ExecutionTaskStatus
import com.example.core.execution.TaskStateManager
import com.example.core.execution.VoiceController
import com.example.core.execution.VoiceEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrates long-duration reading/multi-chunk tasks alongside the three controllers:
 *
 *   PENDING -> RUNNING -> PAUSED/INTERRUPTED -> RESUMING -> PROVISIONAL_COMPLETE -> VERIFYING -> VERIFIED_SUCCESS
 *
 * Also supports PARTIALLY_COMPLETED, FAILED, WAITING_FOR_USER, and CANCELLED.
 * Preserves completed chunks across failures/interruptions, never skips text, and only
 * emits ONE final announcement via [VoiceController] after verifying all chunks completed.
 */
class LongTaskManager(
    private val ttsManager: ContinuousTTSManager,
    private val progressManager: ReadingProgressManager,
    private val voiceController: VoiceController,
    private val stateManager: TaskStateManager = TaskStateManager(),
    private val maxChunkRetries: Int = DEFAULT_MAX_CHUNK_RETRIES,
    private val chapterTransitionDelayMs: Long = DEFAULT_CHAPTER_TRANSITION_MS,
) {
    private val _state = MutableStateFlow(ExecutionTaskStatus.PENDING)
    val state: StateFlow<ExecutionTaskStatus> = _state.asStateFlow()

    private val _progress = MutableStateFlow<ReadingProgress?>(null)
    val progress: StateFlow<ReadingProgress?> = _progress.asStateFlow()

    private val pauseRequested = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private val isActive = AtomicBoolean(false)

    private var activeChunks: MutableList<ReadingChunk> = mutableListOf()
    private var activeIndex: Int = 0
    private var activeDocumentId: String = ""
    private var activeTitle: String = ""

    fun isReadingActive(): Boolean = isActive.get() && _state.value == ExecutionTaskStatus.RUNNING

    fun pause() {
        pauseRequested.set(true)
        ttsManager.pause()
        _state.value = ExecutionTaskStatus.PAUSED
        persistCurrentProgress(ExecutionTaskStatus.PAUSED)
    }

    fun stop() {
        stopRequested.set(true)
        pauseRequested.set(false)
        ttsManager.stop()
        _state.value = ExecutionTaskStatus.CANCELLED
        persistCurrentProgress(ExecutionTaskStatus.CANCELLED)
    }

    fun interrupt() {
        pauseRequested.set(true)
        ttsManager.pause()
        _state.value = ExecutionTaskStatus.INTERRUPTED
        persistCurrentProgress(ExecutionTaskStatus.INTERRUPTED)
    }

    fun jumpToNextSection(): Int? {
        val nextIdx = ChunkManager.findNextSectionIndex(activeChunks, activeIndex) ?: return null
        activeIndex = nextIdx
        ttsManager.stop()
        persistCurrentProgress(_state.value)
        return nextIdx
    }

    fun jumpToPreviousSection(): Int? {
        val prevIdx = ChunkManager.findPreviousSectionIndex(activeChunks, activeIndex) ?: return null
        activeIndex = prevIdx
        ttsManager.stop()
        persistCurrentProgress(_state.value)
        return prevIdx
    }

    /**
     * Reads a document/book completely in order, automatically resuming from the last
     * reliably completed chunk if persisted progress already exists.
     */
    suspend fun runDocumentReading(
        documentId: String,
        title: String,
        content: String,
        maxCharsPerChunk: Int = ChunkManager.DEFAULT_MAX_CHARS_PER_CHUNK,
        resumeFromSaved: Boolean = true,
        sourceAccessible: Boolean = true,
    ): ReadingProgress {
        if (!sourceAccessible || content.isBlank()) {
            val reason = if (!sourceAccessible) {
                "Source document \"$title\" is inaccessible."
            } else {
                "Source document \"$title\" is empty or unreadable."
            }
            _state.value = ExecutionTaskStatus.FAILED
            val emptyProgress = ReadingProgress(
                documentId = documentId,
                title = title,
                totalChunks = 0,
                playbackState = ExecutionTaskStatus.FAILED,
            )
            _progress.value = emptyProgress
            progressManager.save(emptyProgress)
            voiceController.handleEvent(VoiceEvent.BlockingError(documentId, reason))
            return emptyProgress
        }

        val chunks = ChunkManager.chunkDocument(documentId, content, maxCharsPerChunk).toMutableList()
        val saved = if (resumeFromSaved) progressManager.load(documentId) else null
        val completedSet = saved?.completedChunkIds?.toMutableSet() ?: mutableSetOf()
        val failedSet = mutableSetOf<String>()

        activeChunks = chunks
        activeDocumentId = documentId
        activeTitle = title
        pauseRequested.set(false)
        stopRequested.set(false)
        isActive.set(true)
        voiceController.resetTask(documentId)

        // Restore from last reliably completed position if resuming.
        activeIndex = if (saved != null && completedSet.isNotEmpty()) {
            _state.value = ExecutionTaskStatus.RESUMING
            chunks.indexOfFirst { it.chunkId !in completedSet }.takeIf { it >= 0 } ?: chunks.size
        } else {
            _state.value = ExecutionTaskStatus.RUNNING
            0
        }

        try {
            _state.value = ExecutionTaskStatus.RUNNING
            while (activeIndex < chunks.size) {
                if (stopRequested.get()) {
                    _state.value = ExecutionTaskStatus.CANCELLED
                    break
                }
                if (pauseRequested.get()) {
                    if (_state.value != ExecutionTaskStatus.INTERRUPTED) {
                        _state.value = ExecutionTaskStatus.PAUSED
                    }
                    break
                }

                val chunk = chunks[activeIndex]
                // Never replay an already completed chunk.
                if (chunk.chunkId in completedSet) {
                    activeIndex++
                    continue
                }

                if (chunk.isChapterStart && activeIndex > 0 && chapterTransitionDelayMs > 0L) {
                    delay(chapterTransitionDelayMs)
                }

                persistProgressSnapshot(
                    chunks = chunks,
                    currentIndex = activeIndex,
                    completedSet = completedSet,
                    failedSet = failedSet,
                    playbackState = ExecutionTaskStatus.RUNNING,
                )

                var attempts = 0
                var chunkDone = false
                var lastErr: String? = null
                val nextChunk = chunks.getOrNull(activeIndex + 1)

                while (!chunkDone && attempts <= maxChunkRetries && !pauseRequested.get() && !stopRequested.get()) {
                    attempts++
                    var playbackActuallyStarted = false
                    val result = ttsManager.playChunkAndAwait(
                        chunk = chunk,
                        nextChunkToPrepare = nextChunk,
                        onStarted = { playbackActuallyStarted = true },
                    )
                    if (result.completed && (result.started || playbackActuallyStarted)) {
                        chunkDone = true
                        completedSet += chunk.chunkId
                        failedSet -= chunk.chunkId
                        chunks[activeIndex] = chunk.copy(status = ExecutionTaskStatus.VERIFIED_SUCCESS, retryCount = attempts - 1)
                        stateManager.logEvent(
                            controller = "LongTaskManager",
                            taskId = chunk.taskId,
                            state = "CHUNK_COMPLETED",
                            message = "${chunk.chapter} · chunk ${chunk.sequenceNumber + 1}/${chunks.size}",
                        )
                    } else {
                        lastErr = result.error ?: "Playback did not reach completion callback."
                        stateManager.logEvent(
                            controller = "LongTaskManager",
                            taskId = chunk.taskId,
                            state = "CHUNK_RETRY",
                            message = "Attempt $attempts failed: $lastErr",
                        )
                    }
                }

                if (pauseRequested.get() || stopRequested.get()) {
                    break
                }

                if (!chunkDone) {
                    failedSet += chunk.chunkId
                    chunks[activeIndex] = chunk.copy(
                        status = ExecutionTaskStatus.FAILED,
                        retryCount = attempts,
                        errorInfo = lastErr,
                    )
                    persistProgressSnapshot(chunks, activeIndex, completedSet, failedSet, ExecutionTaskStatus.PARTIALLY_COMPLETED)
                    _state.value = ExecutionTaskStatus.PARTIALLY_COMPLETED
                    voiceController.handleEvent(
                        VoiceEvent.BlockingError(
                            documentId,
                            "Reading paused at ${chunk.chapter}, section ${activeIndex + 1} of ${chunks.size}: ${lastErr ?: "playback error"}",
                        )
                    )
                    return persistProgressSnapshot(chunks, activeIndex, completedSet, failedSet, ExecutionTaskStatus.PARTIALLY_COMPLETED)
                }

                activeIndex++
            }

            // Transition through PROVISIONAL_COMPLETE -> VERIFYING -> final verified state.
            val currentState = _state.value
            if (currentState == ExecutionTaskStatus.PAUSED ||
                currentState == ExecutionTaskStatus.INTERRUPTED ||
                currentState == ExecutionTaskStatus.CANCELLED
            ) {
                return persistProgressSnapshot(chunks, activeIndex.coerceAtMost(chunks.lastIndex), completedSet, failedSet, currentState)
            }

            _state.value = ExecutionTaskStatus.PROVISIONAL_COMPLETE
            _state.value = ExecutionTaskStatus.VERIFYING

            val missingChunks = chunks.filter { it.chunkId !in completedSet }
            val finalState = when {
                missingChunks.isEmpty() && failedSet.isEmpty() && completedSet.size == chunks.size ->
                    ExecutionTaskStatus.VERIFIED_SUCCESS
                completedSet.isNotEmpty() -> ExecutionTaskStatus.PARTIALLY_COMPLETED
                else -> ExecutionTaskStatus.FAILED
            }
            _state.value = finalState
            val finalProgress = persistProgressSnapshot(
                chunks = chunks,
                currentIndex = chunks.lastIndex.coerceAtLeast(0),
                completedSet = completedSet,
                failedSet = failedSet,
                playbackState = finalState,
            )

            val summary = when (finalState) {
                ExecutionTaskStatus.VERIFIED_SUCCESS ->
                    "Finished reading \"$title\" (${completedSet.size} of ${chunks.size} sections completed)."
                ExecutionTaskStatus.PARTIALLY_COMPLETED ->
                    "Read ${completedSet.size} of ${chunks.size} sections of \"$title\". ${missingChunks.size} section(s) remain."
                else -> "Could not finish reading \"$title\"."
            }
            voiceController.handleEvent(
                if (finalState == ExecutionTaskStatus.VERIFIED_SUCCESS) {
                    VoiceEvent.FinalVerifiedCompletion(documentId, summary)
                } else {
                    VoiceEvent.FinalPartialOrFailure(documentId, summary)
                }
            )
            return finalProgress
        } finally {
            isActive.set(false)
        }
    }

    private fun persistCurrentProgress(playbackState: ExecutionTaskStatus): ReadingProgress? {
        if (activeChunks.isEmpty()) return null
        val saved = progressManager.load(activeDocumentId)
        val completed = saved?.completedChunkIds?.toSet().orEmpty()
        val failed = saved?.failedChunkIds?.toSet().orEmpty()
        return persistProgressSnapshot(
            chunks = activeChunks,
            currentIndex = activeIndex.coerceIn(0, activeChunks.lastIndex),
            completedSet = completed,
            failedSet = failed,
            playbackState = playbackState,
        )
    }

    private fun persistProgressSnapshot(
        chunks: List<ReadingChunk>,
        currentIndex: Int,
        completedSet: Set<String>,
        failedSet: Set<String>,
        playbackState: ExecutionTaskStatus,
    ): ReadingProgress {
        val safeIdx = currentIndex.coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
        val cur = chunks.getOrNull(safeIdx)
        val lastCompleted = chunks.lastOrNull { it.chunkId in completedSet }
        val pendingIds = chunks.filter { it.chunkId !in completedSet && it.chunkId !in failedSet }.map { it.chunkId }
        val progress = ReadingProgress(
            documentId = activeDocumentId,
            title = activeTitle,
            totalChunks = chunks.size,
            currentChapter = cur?.chapter.orEmpty(),
            currentSection = cur?.section.orEmpty(),
            currentChunkId = cur?.chunkId.orEmpty(),
            currentSequenceNumber = cur?.sequenceNumber ?: 0,
            currentCharOffset = cur?.charOffsetStart ?: 0,
            completedChunkIds = completedSet.toList(),
            pendingChunkIds = pendingIds,
            failedChunkIds = failedSet.toList(),
            playbackState = playbackState,
            lastCompletedChunkId = lastCompleted?.chunkId.orEmpty(),
            lastCompletedSequenceNumber = lastCompleted?.sequenceNumber ?: -1,
            lastCompletedCharOffset = lastCompleted?.charOffsetEnd ?: 0,
        )
        _progress.value = progress
        progressManager.save(progress)
        return progress
    }

    companion object {
        const val DEFAULT_MAX_CHUNK_RETRIES = 2
        const val DEFAULT_CHAPTER_TRANSITION_MS = 350L
    }
}
