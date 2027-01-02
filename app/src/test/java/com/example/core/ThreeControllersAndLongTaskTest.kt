package com.example.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.execution.ExecutionController
import com.example.core.execution.ExecutionTaskStatus
import com.example.core.execution.ResultVerifier
import com.example.core.execution.TaskCoordinator
import com.example.core.execution.TaskExecutionResult
import com.example.core.execution.TaskStateManager
import com.example.core.execution.TaskVerificationResult
import com.example.core.execution.VerificationVerdict
import com.example.core.execution.VoiceController
import com.example.core.execution.VoiceEvent
import com.example.core.execution.longtask.ChunkManager
import com.example.core.execution.longtask.ContinuousTTSManager
import com.example.core.execution.longtask.LongTaskManager
import com.example.core.execution.longtask.ReadingChunk
import com.example.core.execution.longtask.ReadingProgressManager
import com.example.core.execution.longtask.TtsPlaybackEngine
import com.example.core.memory.LongTermMemoryStore
import com.example.core.personalization.PersonalCategory
import com.example.core.personalization.PersonalizationStore
import com.example.core.system.SystemControlModeStore
import com.example.core.system.SystemExecutionMethod
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThreeControllersAndLongTaskTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SystemControlModeStore.setInMemoryForTest(true)
        LongTermMemoryStore.clearFacts(context)
        PersonalizationStore.clearAll(context)
        PersonalizationStore.setEnabled(context, false)
    }

    @Test
    fun coordinator_retriesOnlyMissingTasksPreservesSucceededAndSpeaksOnce() = runTest {
        val spoken = mutableListOf<String>()
        val executionCounts = mutableMapOf<String, Int>()
        var forceCFailFirstRound = true

        val verifier = ResultVerifier { rec, _ ->
            if (rec.targetComponent.equals("Person C", ignoreCase = true) && forceCFailFirstRound) {
                forceCFailFirstRound = false
                TaskVerificationResult(
                    verdict = VerificationVerdict.INCOMPLETE,
                    reason = "Person C message still missing",
                    missingTaskIds = listOf(rec.taskId),
                )
            } else {
                TaskVerificationResult(
                    verdict = VerificationVerdict.VERIFIED_SUCCESS,
                    reason = "Verified ${rec.targetComponent}",
                )
            }
        }

        val coordinator = TaskCoordinator(
            executionMethodProvider = { SystemExecutionMethod.DIRECT_API },
            customVerifier = verifier,
            speakStatus = { text, _ -> spoken += text },
        )

        val outcome = coordinator.runCommand(
            userRequest = "Send a message to Person A, Person B and Person C",
            mode = "online",
            maxVerificationRounds = 2,
        ) { rec ->
            executionCounts[rec.targetComponent] = (executionCounts[rec.targetComponent] ?: 0) + 1
            TaskExecutionResult(
                succeeded = true,
                outputSummary = "Sent to ${rec.targetComponent}",
                executionMethod = rec.executionMethod,
            )
        }

        assertEquals(ExecutionTaskStatus.VERIFIED_SUCCESS, outcome.finalStatus)
        assertEquals(2, outcome.roundsUsed)
        // Person A and Person B must NOT be re-executed when only Person C failed verification!
        assertEquals(1, executionCounts["Person A"])
        assertEquals(1, executionCounts["Person B"])
        assertEquals(2, executionCounts["Person C"])
        assertEquals(1, spoken.size)
        assertTrue(spoken.first().contains("All 3 tasks"))
    }

    @Test
    fun coordinator_reportsVerificationFailedWithoutFalseSuccess() = runTest {
        val spoken = mutableListOf<String>()
        val coordinator = TaskCoordinator(
            speakStatus = { text, _ -> spoken += text },
        )

        val outcome = coordinator.runCommand(
            userRequest = "Turn on torch",
            mode = "offline",
            verificationUnavailableReason = "Camera torch callback unavailable in environment",
        ) { rec ->
            TaskExecutionResult(succeeded = true, outputSummary = "Submitted")
        }

        assertEquals(ExecutionTaskStatus.VERIFICATION_FAILED, outcome.finalStatus)
        assertEquals(1, spoken.size)
        assertTrue(spoken.first().contains("Could not verify"))
    }

    @Test
    fun executionController_enforcesTimeoutAndIdempotency() = runTest {
        val state = TaskStateManager()
        val controller = ExecutionController(state)
        val firstBatch = controller.planAndEnqueue("Turn on torch", sourceMode = "online", batchId = "b1")
        val r1 = controller.executeSingle(firstBatch.first(), timeoutMs = 80L) {
            delay(500L)
            TaskExecutionResult(succeeded = true)
        }
        assertEquals(ExecutionTaskStatus.FAILED, r1.status)
        assertTrue(r1.executionResult?.timedOut == true)

        // Second execution completes provisionally; duplicate enqueue with same idempotency key skips work.
        val r2 = controller.executeSingle(r1.copy(status = ExecutionTaskStatus.PENDING)) {
            TaskExecutionResult(succeeded = true, outputSummary = "Torch toggled")
        }
        assertEquals(ExecutionTaskStatus.PROVISIONAL_COMPLETE, r2.status)

        var duplicateRan = false
        val secondBatch = controller.planAndEnqueue("Turn on torch", sourceMode = "offline", batchId = "b2")
        val r3 = controller.executeSingle(secondBatch.first()) {
            duplicateRan = true
            TaskExecutionResult(succeeded = true)
        }
        assertFalse("Idempotent completed operation must not repeat", duplicateRan)
        assertEquals(ExecutionTaskStatus.PROVISIONAL_COMPLETE, r3.status)
    }

    @Test
    fun voiceController_blocksSilentAndProvisionalAndDefersDuringReading() {
        val spoken = mutableListOf<String>()
        var readingActive = true
        val vc = VoiceController(
            speakStatus = { text, _ -> spoken += text },
            onContentReadingActive = { readingActive },
        )

        assertFalse(vc.handleEvent(VoiceEvent.TaskStarted("t1", "Read book")).speak)
        assertFalse(vc.handleEvent(VoiceEvent.StepActivity("t1", "Clicking Next")).speak)
        assertFalse(vc.handleEvent(VoiceEvent.ScreenObserved("t1")).speak)
        assertFalse(vc.handleEvent(VoiceEvent.ProvisionalComplete("t1", "Done?")).speak)
        assertFalse(vc.handleEvent(VoiceEvent.SelfChecking("t1")).speak)
        assertFalse(vc.handleEvent(VoiceEvent.AutoRetrying("t1", "Retry")).speak)
        // Non-urgent clarification deferred while book reading is active
        assertFalse(vc.handleEvent(VoiceEvent.ClarificationNeeded("t1", "Which format?")).speak)
        // Blocking error IS allowed to interrupt
        assertTrue(vc.handleEvent(VoiceEvent.BlockingError("t1", "Storage unreachable.")).speak)

        readingActive = false
        assertTrue(vc.handleEvent(VoiceEvent.FinalVerifiedCompletion("t1", "Finished.")).speak)
        // Duplicate final announcement suppressed
        assertFalse(vc.handleEvent(VoiceEvent.FinalVerifiedCompletion("t1", "Finished again.")).speak)
        assertEquals(2, spoken.size)
    }

    @Test
    fun chunkManager_detectsLongTaskAndPreservesEverySectionWithoutSkipping() {
        assertTrue(ChunkManager.isLongDurationCommand("Read the entire book aloud"))
        assertTrue(ChunkManager.isLongDurationCommand("Continue reading my document"))
        assertFalse(ChunkManager.isLongDurationCommand("Turn on torch"))

        val book = """
            Chapter 1: Dawn

            First paragraph introduces the expedition across the northern ridge.

            Section 1.2: Supplies

            Second paragraph lists water filters, maps, compasses, and warm coats.

            Chapter 2: Arrival

            Third paragraph describes the calm valley beneath the mountain pass.
        """.trimIndent()

        val chunks = ChunkManager.chunkDocument("book_1", book, maxCharsPerChunk = 180)
        assertTrue("Expected multiple ordered chunks", chunks.size >= 3)
        // Ensure zero silent omissions: every key phrase exists in exact sequence order.
        val joined = chunks.joinToString(" ") { it.text }
        assertTrue(joined.contains("northern ridge"))
        assertTrue(joined.contains("water filters, maps"))
        assertTrue(joined.contains("calm valley"))
        assertEquals(chunks.indices.toList(), chunks.map { it.sequenceNumber })

        val nextChapterIdx = ChunkManager.findNextSectionIndex(chunks, 0)
        assertNotNull(nextChapterIdx)
        val prevIdx = ChunkManager.findPreviousSectionIndex(chunks, nextChapterIdx!!)
        assertEquals(0, prevIdx)
    }

    @Test
    fun longTaskManager_playsContinuouslyResumesAfterInterruptionAndRecoversFailedChunk() = runTest {
        val playedIds = mutableListOf<String>()
        val preparedIds = mutableListOf<String>()
        val spokenStatus = mutableListOf<String>()
        var failChunkOnce = "doc_9_chunk_2"
        val progressManager = ReadingProgressManager(context)
        progressManager.clear("doc_9")

        val fakeEngine = object : TtsPlaybackEngine {
            override fun prepare(chunk: ReadingChunk) {
                preparedIds += chunk.chunkId
            }

            override fun play(
                chunk: ReadingChunk,
                onStarted: () -> Unit,
                onCompleted: () -> Unit,
                onError: (String) -> Unit,
            ) {
                playedIds += chunk.chunkId
                onStarted()
                if (chunk.chunkId == failChunkOnce) {
                    failChunkOnce = ""
                    onError("Transient TTS buffer underrun")
                } else {
                    onCompleted()
                }
            }

            override fun pause() = Unit
            override fun stop() = Unit
        }

        val vc = VoiceController(speakStatus = { text, _ -> spokenStatus += text })
        val manager = LongTaskManager(
            ttsManager = ContinuousTTSManager(fakeEngine),
            progressManager = progressManager,
            voiceController = vc,
            maxChunkRetries = 2,
            chapterTransitionDelayMs = 0L,
        )

        val content = """
            Chapter 1

            Paragraph one has enough content for the very first reading chunk.

            Chapter 2

            Paragraph two continues the story cleanly across the second chapter.

            Chapter 3

            Paragraph three concludes the test book with every word verified.
        """.trimIndent()

        // First run completes cleanly after recovering transient failure on chunk 2.
        val done = manager.runDocumentReading("doc_9", "Test Book", content, maxCharsPerChunk = 120)
        assertEquals(ExecutionTaskStatus.VERIFIED_SUCCESS, done.playbackState)
        assertTrue(done.isAllChunksCompleted)
        assertTrue("Lookahead chunk prep should run", preparedIds.isNotEmpty())
        assertEquals(1, spokenStatus.size)
        assertTrue(spokenStatus.first().contains("Finished reading"))

        // Simulated interruption resume test: seed completed first 2 chunks, verify only remaining play.
        val chunks = ChunkManager.chunkDocument("doc_resume", content, maxCharsPerChunk = 120)
        assertTrue(chunks.size >= 3)
        playedIds.clear()
        progressManager.save(
            done.copy(
                documentId = "doc_resume",
                totalChunks = chunks.size,
                completedChunkIds = chunks.take(2).map { it.chunkId },
                pendingChunkIds = chunks.drop(2).map { it.chunkId },
                failedChunkIds = emptyList(),
                playbackState = ExecutionTaskStatus.INTERRUPTED,
            )
        )
        val resumed = manager.runDocumentReading("doc_resume", "Resume Book", content, maxCharsPerChunk = 120)
        assertEquals(ExecutionTaskStatus.VERIFIED_SUCCESS, resumed.playbackState)
        assertFalse("Must NOT replay chunk 0 on resume", playedIds.contains("doc_resume_chunk_0"))
        assertFalse("Must NOT replay chunk 1 on resume", playedIds.contains("doc_resume_chunk_1"))
        assertTrue(playedIds.contains("doc_resume_chunk_2"))

        // Inaccessible document fails honestly without claiming success.
        val failed = manager.runDocumentReading("doc_bad", "Missing Book", "", sourceAccessible = false)
        assertEquals(ExecutionTaskStatus.FAILED, failed.playbackState)
    }

    @Test
    fun mergedMemoryAndPersonalization_combinesBothWithConsentRule() {
        PersonalizationStore.setEnabled(context, true)
        PersonalizationStore.addItem(context, "Name", "Aarav", PersonalCategory.IDENTITY)
        LongTermMemoryStore.saveFact(context, "favorite_app", "Pocket Casts", "media")

        val unified = LongTermMemoryStore.buildUnifiedGuidance(context)
        assertTrue("Expected Personalization consent block", unified.contains("MANDATORY CONSENT RULE"))
        assertTrue("Expected saved profile detail", unified.contains("Aarav"))
        assertTrue("Expected saved memory fact", unified.contains("Pocket Casts"))
        assertEquals(2, LongTermMemoryStore.mergedItemCount(context))
    }
}
