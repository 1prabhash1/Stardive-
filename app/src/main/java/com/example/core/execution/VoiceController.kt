package com.example.core.execution

import com.example.core.execution.VoiceAnnouncementController.AnnouncementKind

/**
 * Typed events emitted by [ExecutionController], [SelfCheckController], [TaskCoordinator],
 * and [com.example.core.execution.longtask.LongTaskManager] to [VoiceController].
 */
sealed interface VoiceEvent {
    val taskId: String

    // --- Silent events ---
    data class TaskStarted(override val taskId: String, val request: String) : VoiceEvent
    data class StepActivity(override val taskId: String, val detail: String) : VoiceEvent
    data class ScreenObserved(override val taskId: String) : VoiceEvent
    data class ProvisionalComplete(override val taskId: String, val detail: String) : VoiceEvent
    data class SelfChecking(override val taskId: String) : VoiceEvent
    data class AutoRetrying(override val taskId: String, val detail: String) : VoiceEvent
    data class InternalCorrection(override val taskId: String, val detail: String) : VoiceEvent

    // --- Events allowed to speak ---
    data class PermissionMissing(override val taskId: String, val message: String) : VoiceEvent
    data class ConfirmationRequired(override val taskId: String, val message: String) : VoiceEvent
    data class ClarificationNeeded(override val taskId: String, val message: String) : VoiceEvent
    data class BlockingError(override val taskId: String, val message: String) : VoiceEvent
    data class UserInterventionNeeded(override val taskId: String, val message: String) : VoiceEvent
    data class FinalVerifiedCompletion(override val taskId: String, val message: String) : VoiceEvent
    data class FinalPartialOrFailure(override val taskId: String, val message: String) : VoiceEvent
}

/**
 * Controller 3 of 3 — VOICE CONTROLLER.
 *
 * Wraps [VoiceAnnouncementController] as the single authority for all spoken status
 * announcements while distinguishing ongoing long-form TTS content playback (such as
 * reading a book aloud) from status announcements.
 */
class VoiceController(
    private val gate: VoiceAnnouncementController = VoiceAnnouncementController(),
    private val speakStatus: (text: String, interrupt: Boolean) -> Unit = { _, _ -> },
    private val onContentReadingActive: () -> Boolean = { false },
) {
    fun handleEvent(
        event: VoiceEvent,
        nowMs: Long = System.currentTimeMillis(),
    ): VoiceAnnouncementController.Decision {
        val (kind, text, verified) = when (event) {
            is VoiceEvent.TaskStarted -> Triple(AnnouncementKind.STEP_PROGRESS, event.request, false)
            is VoiceEvent.StepActivity -> Triple(AnnouncementKind.STEP_PROGRESS, event.detail, false)
            is VoiceEvent.ScreenObserved -> Triple(AnnouncementKind.OBSERVING, "", false)
            is VoiceEvent.ProvisionalComplete -> Triple(AnnouncementKind.PROVISIONAL_COMPLETE, event.detail, false)
            is VoiceEvent.SelfChecking -> Triple(AnnouncementKind.SELF_CHECKING, "", false)
            is VoiceEvent.AutoRetrying -> Triple(AnnouncementKind.RETRYING, event.detail, false)
            is VoiceEvent.InternalCorrection -> Triple(AnnouncementKind.RETRYING, event.detail, false)

            is VoiceEvent.PermissionMissing -> Triple(AnnouncementKind.PERMISSION_MISSING, event.message, false)
            is VoiceEvent.ConfirmationRequired -> Triple(AnnouncementKind.CONFIRMATION_NEEDED, event.message, false)
            is VoiceEvent.ClarificationNeeded -> Triple(AnnouncementKind.CLARIFICATION_NEEDED, event.message, false)
            is VoiceEvent.BlockingError -> Triple(AnnouncementKind.BLOCKING_ERROR, event.message, false)
            is VoiceEvent.UserInterventionNeeded -> Triple(AnnouncementKind.USER_ACTION_REQUIRED, event.message, false)
            is VoiceEvent.FinalVerifiedCompletion -> Triple(AnnouncementKind.FINAL_VERIFIED_RESULT, event.message, true)
            is VoiceEvent.FinalPartialOrFailure -> Triple(AnnouncementKind.FINAL_VERIFIED_RESULT, event.message, true)
        }

        // Never interrupt ongoing book/document reading with non-critical status updates.
        val isUrgentInterruption = kind == AnnouncementKind.BLOCKING_ERROR ||
            kind == AnnouncementKind.PERMISSION_MISSING ||
            kind == AnnouncementKind.CONFIRMATION_NEEDED ||
            kind == AnnouncementKind.USER_ACTION_REQUIRED
        if (onContentReadingActive() && !isUrgentInterruption && kind != AnnouncementKind.FINAL_VERIFIED_RESULT) {
            return VoiceAnnouncementController.Decision(
                speak = false,
                text = text,
                reason = "Deferred status announcement while continuous content playback is active",
            )
        }

        return gate.speakIfAllowed(
            kind = kind,
            text = text,
            taskId = event.taskId,
            selfCheckVerified = verified,
            nowMs = nowMs,
            speak = speakStatus,
        )
    }

    /**
     * Announces normal continuous TTS content playback (distinct from status announcements).
     * Never filtered by final-result deduplication.
     */
    fun deliverContentChunk(
        text: String,
        playChunk: (String) -> Unit,
    ) {
        if (text.isNotBlank()) {
            playChunk(text)
        }
    }

    fun onSpeechFinished() = gate.onSpeechFinished()

    fun resetTask(taskId: String) = gate.resetTask(taskId)

    fun clear() = gate.clear()
}
