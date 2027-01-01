package com.example.core.execution

import java.util.Locale

/**
 * Decomposes single or compound user commands into an explicit sequential task ledger
 * so multi-step requests (e.g. "Send a message to Person A, Person B and Person C")
 * execute every item in order, prevent duplicate actions on succeeded items, and only
 * mark the overall request complete when `completedCount == totalCount`.
 */
object MultiStepTaskPlanner {

    enum class SubTaskStatus {
        PENDING,
        RUNNING,
        SUCCESS,
        FAILED,
    }

    data class SubTask(
        val id: String,
        val index: Int,
        val description: String,
        val kind: String = "action",
        val targetKey: String = "",
        val status: SubTaskStatus = SubTaskStatus.PENDING,
        val detail: String = "",
        val attempts: Int = 0,
    )

    class MultiStepTaskPlan(
        val goal: String,
        initialTasks: List<SubTask>,
    ) {
        private val items: MutableList<SubTask> = initialTasks.toMutableList()

        val tasks: List<SubTask> get() = items.toList()
        val totalCount: Int get() = items.size
        val completedCount: Int get() = items.count { it.status == SubTaskStatus.SUCCESS }
        val failedCount: Int get() = items.count { it.status == SubTaskStatus.FAILED }
        val pendingCount: Int get() = items.count { it.status == SubTaskStatus.PENDING || it.status == SubTaskStatus.RUNNING }

        /** Strict completion validation: never true unless every single subtask succeeded. */
        fun isAllComplete(): Boolean = totalCount > 0 && completedCount == totalCount

        fun hasFailures(): Boolean = failedCount > 0

        fun nextPendingTask(): SubTask? =
            items.firstOrNull { it.status == SubTaskStatus.PENDING }

        fun missingTasks(): List<SubTask> =
            items.filter { it.status != SubTaskStatus.SUCCESS }

        fun isAlreadySucceeded(taskId: String): Boolean =
            items.firstOrNull { it.id == taskId }?.status == SubTaskStatus.SUCCESS

        fun isDuplicateTargetAction(targetKey: String): Boolean {
            if (targetKey.isBlank()) return false
            return items.any {
                it.status == SubTaskStatus.SUCCESS &&
                    it.targetKey.equals(targetKey, ignoreCase = true)
            }
        }

        fun markRunning(taskId: String): SubTask? {
            val idx = items.indexOfFirst { it.id == taskId }
            if (idx < 0) return null
            if (items[idx].status == SubTaskStatus.SUCCESS) return items[idx]
            val updated = items[idx].copy(
                status = SubTaskStatus.RUNNING,
                attempts = items[idx].attempts + 1,
            )
            items[idx] = updated
            return updated
        }

        fun markSucceeded(taskId: String, detail: String = ""): SubTask? {
            val idx = items.indexOfFirst { it.id == taskId }
            if (idx < 0) return null
            val updated = items[idx].copy(
                status = SubTaskStatus.SUCCESS,
                detail = detail,
            )
            items[idx] = updated
            return updated
        }

        fun markFailed(taskId: String, reason: String): SubTask? {
            val idx = items.indexOfFirst { it.id == taskId }
            if (idx < 0) return null
            if (items[idx].status == SubTaskStatus.SUCCESS) return items[idx]
            val updated = items[idx].copy(
                status = SubTaskStatus.FAILED,
                detail = reason,
            )
            items[idx] = updated
            return updated
        }

        /** Moves FAILED tasks back to PENDING only when a bounded retry is requested. */
        fun requeueFailedForRetry(): Int {
            var count = 0
            for (i in items.indices) {
                if (items[i].status == SubTaskStatus.FAILED) {
                    items[i] = items[i].copy(status = SubTaskStatus.PENDING)
                    count++
                }
            }
            return count
        }

        fun toChecklistPrompt(): String = items.joinToString("\n") { task ->
            "            ${task.index + 1}. [${task.status.name}] ${task.description}" +
                (if (task.detail.isNotBlank()) " (${task.detail})" else "")
        }

        /**
         * Builds an honest final summary strictly reflecting verified outcomes:
         * never claims full success when any subtask is failed or still pending.
         */
        fun buildFinalSummary(): String {
            if (totalCount == 0) return "No tasks were queued."
            if (isAllComplete()) {
                return if (totalCount == 1) {
                    "Completed and verified: ${items.first().description}."
                } else {
                    "All $totalCount tasks completed successfully."
                }
            }
            val missing = missingTasks()
            val missingNames = missing.joinToString(", ") {
                it.targetKey.ifBlank { it.description }.trim()
            }
            val reasonSuffix = missing.firstOrNull { it.detail.isNotBlank() }?.detail?.let {
                " ($it)"
            }.orEmpty()
            return if (completedCount == 0) {
                "0 out of $totalCount completed. Could not complete $missingNames$reasonSuffix."
            } else {
                "$completedCount out of $totalCount completed successfully. $missingNames could not be completed$reasonSuffix."
            }
        }
    }

    private val MESSAGE_LIST_REGEX = Regex(
        """(?i)^\s*(?:send\s+(?:a\s+)?(?:message|msg|text|whatsapp|sms)\s+to|message|text)\s+(.+?)(?:\s+(?:saying|that|with\s+message|text|:)\s*(.+))?$"""
    )
    private val CALL_LIST_REGEX = Regex(
        """(?i)^\s*call\s+(.+)$"""
    )

    fun decompose(rawCommand: String): MultiStepTaskPlan {
        val clean = rawCommand.trim()
        if (clean.isEmpty()) {
            return MultiStepTaskPlan(clean, emptyList())
        }

        // Pattern 1: "Send a message to Person A, Person B and Person C [saying ...]"
        MESSAGE_LIST_REGEX.matchEntire(clean)?.let { match ->
            val rawRecipients = match.groupValues[1].trim()
            val msgBody = match.groupValues[2].trim().trim('"', '\'')
            val recipients = splitListItems(rawRecipients)
            if (recipients.size >= 2) {
                val tasks = recipients.mapIndexed { idx, person ->
                    val desc = if (msgBody.isNotBlank()) {
                        "Send message to $person: \"$msgBody\""
                    } else {
                        "Send message to $person"
                    }
                    SubTask(
                        id = "msg_${idx + 1}",
                        index = idx,
                        description = desc,
                        kind = "message",
                        targetKey = person,
                    )
                }
                return MultiStepTaskPlan(clean, tasks)
            }
        }

        // Pattern 2: "Call Person A, Person B and Person C"
        CALL_LIST_REGEX.matchEntire(clean)?.let { match ->
            val recipients = splitListItems(match.groupValues[1].trim())
            if (recipients.size >= 2) {
                val tasks = recipients.mapIndexed { idx, person ->
                    SubTask(
                        id = "call_${idx + 1}",
                        index = idx,
                        description = "Call $person",
                        kind = "call",
                        targetKey = person,
                    )
                }
                return MultiStepTaskPlan(clean, tasks)
            }
        }

        // Pattern 3: sequential clauses joined by "then", "and then", or ";".
        val clauses = clean
            .split(Regex("""(?i)\s*(?:;|\band\s+then\b|\bthen\b)\s*"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (clauses.size >= 2) {
            return MultiStepTaskPlan(
                clean,
                clauses.mapIndexed { idx, clause ->
                    SubTask(
                        id = "step_${idx + 1}",
                        index = idx,
                        description = clause,
                        kind = inferKind(clause),
                        targetKey = clause.take(40),
                    )
                },
            )
        }

        // Pattern 4: two distinct verb clauses joined by " and " (e.g. "turn on torch and open Chrome").
        val andParts = clean
            .split(Regex("""(?i)\s+\band\b\s+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (andParts.size >= 2 && andParts.all { startsWithActionVerb(it) }) {
            return MultiStepTaskPlan(
                clean,
                andParts.mapIndexed { idx, part ->
                    SubTask(
                        id = "step_${idx + 1}",
                        index = idx,
                        description = part,
                        kind = inferKind(part),
                        targetKey = part.take(40),
                    )
                },
            )
        }

        return MultiStepTaskPlan(
            clean,
            listOf(
                SubTask(
                    id = "step_1",
                    index = 0,
                    description = clean,
                    kind = inferKind(clean),
                    targetKey = clean.take(40),
                )
            ),
        )
    }

    private fun splitListItems(raw: String): List<String> =
        raw.split(Regex("""(?i)\s*(?:,|&|\band\b)\s*"""))
            .map { it.trim().trim('"', '\'', '.') }
            .filter { it.isNotEmpty() }

    private fun inferKind(clause: String): String {
        val lower = clause.lowercase(Locale.US)
        return when {
            lower.contains("message") || lower.contains("sms") || lower.contains("whatsapp") -> "message"
            lower.contains("call ") -> "call"
            lower.contains("torch") || lower.contains("flashlight") || lower.contains("wifi") ||
                lower.contains("wi-fi") || lower.contains("bluetooth") || lower.contains("brightness") ||
                lower.contains("volume") || lower.contains("airplane") || lower.contains("dnd") -> "system_setting"
            lower.contains("open ") -> "open"
            lower.contains("alarm") || lower.contains("timer") -> "clock"
            else -> "action"
        }
    }

    private val ACTION_VERBS = listOf(
        "open", "turn", "switch", "toggle", "set", "send", "message", "call",
        "increase", "decrease", "enable", "disable", "mute", "unmute", "check", "close", "launch",
    )

    private fun startsWithActionVerb(clause: String): Boolean {
        val firstWord = clause.trim().lowercase(Locale.US).substringBefore(' ')
        return firstWord in ACTION_VERBS
    }
}
