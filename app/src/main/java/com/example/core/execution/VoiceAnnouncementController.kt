package com.example.core.execution

import java.util.Locale

/**
 * Enforces intelligent, non-noisy voice output during task execution.
 *
 * Intermediate activity (clicking, scrolling, observing, analyzing, navigating,
 * self-checking, retrying, provisional completion) stays completely silent.
 * Speech is permitted ONLY for actionable prompts (missing permission, confirmation,
 * clarification, blocking error, user action required) or ONE verified final result.
 */
class VoiceAnnouncementController(
    private val dedupWindowMs: Long = DEFAULT_DEDUP_WINDOW_MS,
) {
    enum class AnnouncementKind(
        val maySpeak: Boolean,
        val priority: Int,
    ) {
        // Allowed spoken categories
        BLOCKING_ERROR(maySpeak = true, priority = 100),
        PERMISSION_MISSING(maySpeak = true, priority = 95),
        CONFIRMATION_NEEDED(maySpeak = true, priority = 90),
        CLARIFICATION_NEEDED(maySpeak = true, priority = 85),
        USER_ACTION_REQUIRED(maySpeak = true, priority = 80),
        FINAL_VERIFIED_RESULT(maySpeak = true, priority = 70),

        // Strictly silent categories
        STEP_PROGRESS(maySpeak = false, priority = 0),
        OBSERVING(maySpeak = false, priority = 0),
        ANALYZING(maySpeak = false, priority = 0),
        NAVIGATING(maySpeak = false, priority = 0),
        SELF_CHECKING(maySpeak = false, priority = 0),
        RETRYING(maySpeak = false, priority = 0),
        PROVISIONAL_COMPLETE(maySpeak = false, priority = 0),
    }

    data class Decision(
        val speak: Boolean,
        val text: String,
        val reason: String,
        val interruptCurrent: Boolean = false,
    )

    private val finalAnnouncedTasks = mutableSetOf<String>()
    private val recentMessages = mutableMapOf<String, Long>()

    @Volatile
    private var activePriority: Int = 0

    @Synchronized
    fun evaluate(
        kind: AnnouncementKind,
        text: String,
        taskId: String = DEFAULT_TASK_ID,
        selfCheckVerified: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Decision {
        val clean = text.trim()
        if (clean.isEmpty()) {
            return Decision(speak = false, text = "", reason = "Empty message")
        }
        if (!kind.maySpeak) {
            return Decision(speak = false, text = clean, reason = "Suppressed silent phase: ${kind.name}")
        }
        if (kind == AnnouncementKind.FINAL_VERIFIED_RESULT) {
            if (!selfCheckVerified) {
                return Decision(
                    speak = false,
                    text = clean,
                    reason = "Blocked final announcement until Self-Check verifies completion",
                )
            }
            if (taskId in finalAnnouncedTasks) {
                return Decision(
                    speak = false,
                    text = clean,
                    reason = "Duplicate final announcement suppressed for task \"$taskId\"",
                )
            }
        }

        val normalized = normalize(clean)
        val lastAt = recentMessages[normalized]
        if (lastAt != null && (nowMs - lastAt) < dedupWindowMs) {
            return Decision(
                speak = false,
                text = clean,
                reason = "Duplicate message suppressed within ${dedupWindowMs}ms window",
            )
        }

        val interrupt = activePriority > 0 && kind.priority > activePriority
        recentMessages[normalized] = nowMs
        if (kind == AnnouncementKind.FINAL_VERIFIED_RESULT) {
            finalAnnouncedTasks += taskId
        }
        activePriority = kind.priority
        pruneOld(nowMs)
        return Decision(
            speak = true,
            text = clean,
            reason = "Approved ${kind.name}",
            interruptCurrent = interrupt,
        )
    }

    @Synchronized
    fun onSpeechFinished() {
        activePriority = 0
    }

    fun speakIfAllowed(
        kind: AnnouncementKind,
        text: String,
        taskId: String = DEFAULT_TASK_ID,
        selfCheckVerified: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        speak: (text: String, interrupt: Boolean) -> Unit,
    ): Decision {
        val decision = evaluate(kind, text, taskId, selfCheckVerified, nowMs)
        if (decision.speak) {
            speak(decision.text, decision.interruptCurrent)
        }
        return decision
    }

    @Synchronized
    fun resetTask(taskId: String = DEFAULT_TASK_ID) {
        finalAnnouncedTasks.remove(taskId)
    }

    @Synchronized
    fun clear() {
        finalAnnouncedTasks.clear()
        recentMessages.clear()
        activePriority = 0
    }

    private fun pruneOld(nowMs: Long) {
        val iter = recentMessages.entries.iterator()
        while (iter.hasNext()) {
            if (nowMs - iter.next().value >= dedupWindowMs) {
                iter.remove()
            }
        }
    }

    private fun normalize(text: String): String =
        text.lowercase(Locale.US).replace(Regex("""\s+"""), " ").trim()

    companion object {
        const val DEFAULT_TASK_ID = "active_task"
        const val DEFAULT_DEDUP_WINDOW_MS = 30_000L
    }
}
