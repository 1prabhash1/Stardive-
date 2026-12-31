package com.example.core.tasks

import android.content.Context
import com.example.core.safety.MessageSafetyFilter
import com.example.service.StardiveNotificationListenerService
import com.example.service.tasks.AlarmPlanner
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Parses, double-checks, extracts offline-executable steps, and persists `create_task` tool calls
 * into Room + AlarmManager + task-gated TriggerWatcherService / NotificationListenerService.
 */
object CreateTaskToolHandler {

    data class DoubleCheckResult(
        val valid: Boolean,
        val summary: String,
        val fullInstruction: String,
        val reason: String = "",
    )

    suspend fun handleCreateTask(
        context: Context,
        args: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
        rawUserUtterance: String = "",
    ): JSONObject {
        val rawUtterance = rawUserUtterance.ifBlank { args.optString("_raw_user_utterance") }.trim()
        val recentUtterances = args.optString("_recent_user_utterances")
            .split("\n---\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val modelSummary = args.optString("summary").trim()
        val modelInstruction = args.optString("full_instruction").trim()

        // Mandatory two-pass double-check before scheduling any task.
        val check = doubleCheckScheduledInstruction(
            modelSummary = modelSummary,
            modelInstruction = modelInstruction,
            rawUserUtterance = rawUtterance,
            recentUserUtterances = recentUtterances,
        )
        if (!check.valid) {
            return JSONObject()
                .put("status", "clarification_needed")
                .put("error", check.reason)
        }

        val trigger = parseTrigger(args, nowMs)
            ?: return JSONObject()
                .put("status", "clarification_needed")
                .put("error", "Unclear trigger. Specify delay, exact time, battery %, charger state, incoming/ended call, new app notification, or next alarm.")

        val repeatMode = when {
            trigger is TriggerNode.Cron -> RepeatMode.CRON
            trigger is TriggerNode.NotificationMessage && trigger.continuous -> RepeatMode.EVERY_MATCH
            else -> RepeatMode.fromWire(args.optString("repeat"))
        }
        val repeatIntervalMinutes = args.optLong("repeat_interval_minutes", 0L).coerceAtLeast(0L)

        // Combine model-provided offline steps with automatically extracted deterministic offline steps.
        val providedSteps = parseSteps(args)
        val autoOfflineSteps = if (providedSteps.isEmpty() && trigger !is TriggerNode.NotificationMessage) {
            extractOfflineStepsIfPossible(check.fullInstruction)
        } else {
            emptyList()
        }
        val candidateSteps = if (providedSteps.isNotEmpty()) providedSteps else autoOfflineSteps
        val pureOfflineSteps = candidateSteps.isNotEmpty() && candidateSteps.all {
            it is SavedActionStep.SetAlarmStep ||
                it is SavedActionStep.SmsDraftStep ||
                it is SavedActionStep.NotifyStep ||
                it is SavedActionStep.HomeStep ||
                it is SavedActionStep.BackStep
        }
        val requiresAiFollowUp = !pureOfflineSteps &&
            (trigger is TriggerNode.NotificationMessage || requiresFullAiWork(check.fullInstruction, candidateSteps))
        val offlineSteps = if (requiresAiFollowUp) emptyList() else candidateSteps
        val hasSmsDraft = offlineSteps.any { it is SavedActionStep.SmsDraftStep }
        val needsInternet = when {
            trigger is TriggerNode.NotificationMessage -> true
            requiresAiFollowUp -> true
            offlineSteps.isNotEmpty() -> false
            args.has("needs_internet") -> args.optBoolean("needs_internet", true)
            else -> true
        }
        val isRetrySafe = if (hasSmsDraft || trigger is TriggerNode.NotificationMessage) {
            false
        } else {
            args.optBoolean("is_retry_safe", false)
        }

        val expiryMins = args.optLong("expiry_minutes", -1L).takeIf { it > 0L }
        val systemNextAlarmMs = AlarmPlanner.getSystemNextAlarmMs(context)
        val timedAt = TriggerEvaluator.nextTimedTriggerMs(trigger, systemNextAlarmMs)
        val expiresAtMs = expiryMins?.let { mins ->
            (timedAt ?: nowMs) + mins * 60_000L
        }

        val repo = ScheduledTaskRepository.forContext(context.applicationContext)
        val saved = repo.createTask(
            summary = check.summary,
            fullInstruction = check.fullInstruction,
            trigger = trigger,
            repeatMode = repeatMode,
            repeatIntervalMinutes = repeatIntervalMinutes,
            actionSteps = offlineSteps,
            needsInternet = needsInternet,
            isRetrySafe = isRetrySafe,
            expiresAtMs = expiresAtMs,
            systemNextAlarmMs = systemNextAlarmMs,
            nowMs = nowMs,
        )

        // Persist companion pre-filled SMS draft record so user sees number + message clearly in Tasks/Home.
        val smsStep = offlineSteps.filterIsInstance<SavedActionStep.SmsDraftStep>().firstOrNull()
        if (smsStep != null) {
            AssistantMemoryRepository.forContext(context.applicationContext).saveDraft(
                MessageDraftEntity(
                    id = UUID.randomUUID().toString(),
                    channel = MessageDraftEntity.CHANNEL_SMS,
                    appName = "SMS",
                    recipient = smsStep.phoneNumber,
                    incomingSnippet = "",
                    draftText = smsStep.messageBody,
                    status = MessageDraftEntity.DRAFT_STATUS_SCHEDULED,
                    safetyBlockReason = MessageSafetyFilter.autoSendBlockReason("", smsStep.messageBody),
                    taskId = saved.id,
                    createdAtMs = nowMs,
                )
            )
        }

        AlarmPlanner.rescheduleAll(context.applicationContext)

        val triggerLabel = TriggerEvaluator.formatSummary(trigger)
        val callPermMissing = TriggerEvaluator.requiresCallPermission(trigger) && !hasReadPhoneState(context)
        val notifPermMissing = TriggerEvaluator.hasNotificationComponent(trigger) &&
            !StardiveNotificationListenerService.isAccessEnabled(context)
        val exactMissing = TriggerEvaluator.hasTimeComponent(trigger) && !AlarmPlanner.canScheduleExactAlarms(context)

        return JSONObject()
            .put("status", saved.status)
            .put("taskId", saved.id)
            .put("summary", saved.summary)
            .put("fullInstruction", saved.fullInstruction)
            .put("triggerSummary", triggerLabel)
            .put("needsInternet", saved.needsInternet)
            .put("offlineStepCount", offlineSteps.size)
            .put("exactAlarmPermitted", !exactMissing)
            .put("callPermissionMissing", callPermMissing)
            .put("notificationAccessMissing", notifPermMissing)
            .put(
                "confirmationInstruction",
                buildString {
                    append("Confirm this scheduled task to the user in ONE concise sentence including all actions saved (${saved.fullInstruction})")
                    if (offlineSteps.isNotEmpty() && !saved.needsInternet) {
                        append(" (saved for offline use)")
                    }
                    append(", then stay ready for the next command. Do NOT execute the task now.")
                    if (notifPermMissing) {
                        append(" Note: Notification Access is OFF — call open_permission_settings(permission=\"notification_listener\") so the user can enable it.")
                    }
                }
            )
    }

    /**
     * Mandatory two-pass check before saving any scheduled task:
     *  Pass 1: Strip trigger wording (including "becomes", "gets to", trailing "?") and scan
     *          recent multi-turn utterances if the latest turn only stated the trigger.
     *  Pass 2: Double-check that the final instruction is non-empty, NOT trigger-only, free of
     *          leftover trigger prefixes, and keeps key action words/times.
     */
    internal fun doubleCheckScheduledInstruction(
        modelSummary: String,
        modelInstruction: String,
        rawUserUtterance: String,
        recentUserUtterances: List<String> = emptyList(),
    ): DoubleCheckResult {
        // Pass 1: clean & enrich
        val (candidateSum, candidateInstr) = enrichSummaryAndInstruction(
            modelSummary = modelSummary,
            modelInstruction = modelInstruction,
            rawUserUtterance = rawUserUtterance,
            recentUserUtterances = recentUserUtterances,
        )

        // Pass 2: verify the final note is genuinely an action (never a trigger phrase)
        if (candidateInstr.isBlank() || isTriggerOnlyClause(candidateInstr)) {
            return DoubleCheckResult(
                valid = false,
                summary = "",
                fullInstruction = "",
                reason = "Double-check failed: the note only contained the trigger condition (\"$modelInstruction\"). Please clarify WHAT action to do when the trigger fires.",
            )
        }
        val reCleaned = extractFullActionClause(candidateInstr)
        val finalInstr = sentenceCase(reCleaned.ifBlank { candidateInstr })
        if (finalInstr.isBlank() || isTriggerOnlyClause(finalInstr)) {
            return DoubleCheckResult(
                valid = false,
                summary = "",
                fullInstruction = "",
                reason = "Double-check failed: no clear action remained after removing trigger wording.",
            )
        }
        val finalSum = if (candidateSum.isBlank() || isTriggerOnlyClause(candidateSum)) {
            compactTitle(finalInstr)
        } else {
            compactTitle(extractFullActionClause(candidateSum).ifBlank { finalInstr })
        }
        return DoubleCheckResult(
            valid = true,
            summary = finalSum,
            fullInstruction = finalInstr,
        )
    }

    internal fun enrichSummaryAndInstruction(
        modelSummary: String,
        modelInstruction: String,
        rawUserUtterance: String,
        recentUserUtterances: List<String> = emptyList(),
    ): Pair<String, String> {
        val rawModelInstr = modelInstruction.trim()
        val rawModelSum = modelSummary.trim()
        val strippedModelInstr = if (isTriggerOnlyClause(rawModelInstr)) "" else extractFullActionClause(rawModelInstr)
        val strippedModelSum = if (isTriggerOnlyClause(rawModelSum)) "" else extractFullActionClause(rawModelSum)
        val cleanModelInstr = sentenceCase(strippedModelInstr)
        val cleanModelSum = compactTitle(strippedModelSum)

        // Look at current utterance first; if it was trigger-only (multi-turn split), scan prior turns.
        val extracted = sequenceOf(rawUserUtterance)
            .plus(recentUserUtterances.asReversed().asSequence())
            .map { extractFullActionClause(it) }
            .firstOrNull { it.isNotBlank() && !isTriggerOnlyClause(it) }
            .orEmpty()

        if (extracted.isBlank()) {
            val fallbackSum = cleanModelSum.ifBlank { compactTitle(cleanModelInstr) }
            val fallbackInstr = cleanModelInstr.ifBlank { cleanModelSum }
            return fallbackSum to fallbackInstr
        }

        val modelTokens = meaningfulTokens(cleanModelInstr)
        val rawTokens = meaningfulTokens(extracted)
        val droppedTokens = rawTokens - modelTokens
        val rawHasMultiStep = MULTI_STEP_CONNECTOR_REGEX.containsMatchIn(extracted)
        val modelHasMultiStep = MULTI_STEP_CONNECTOR_REGEX.containsMatchIn(cleanModelInstr)

        val enrichedInstruction = when {
            cleanModelInstr.isBlank() -> sentenceCase(extracted)
            droppedTokens.size >= 2 || (rawHasMultiStep && !modelHasMultiStep && droppedTokens.isNotEmpty()) ->
                sentenceCase(extracted)
            else -> cleanModelInstr
        }

        val summaryTokens = meaningfulTokens(cleanModelSum)
        val instrTokens = meaningfulTokens(enrichedInstruction)
        val summaryDroppedImportant = (instrTokens - summaryTokens).size >= 2 ||
            (MULTI_STEP_CONNECTOR_REGEX.containsMatchIn(enrichedInstruction) &&
                !MULTI_STEP_CONNECTOR_REGEX.containsMatchIn(cleanModelSum) &&
                (instrTokens - summaryTokens).isNotEmpty())

        val enrichedSummary = when {
            cleanModelSum.isBlank() -> compactTitle(enrichedInstruction)
            summaryDroppedImportant -> compactTitle(enrichedInstruction)
            else -> cleanModelSum
        }
        return enrichedSummary to enrichedInstruction
    }

    /**
     * Automatically derives deterministic offline-executable steps when the full action can run
     * with ZERO internet (alarms, reminders, simple app open, Home/Back).
     */
    internal fun extractOfflineStepsIfPossible(fullInstruction: String): List<SavedActionStep> {
        val trimmed = fullInstruction.trim()
        if (trimmed.isEmpty()) return emptyList()

        // 1. Offline alarm setting: e.g. "Add alarms for 2:00 AM", "Set alarm for 2:00 AM and 2:00 PM"
        if (Regex("""\b(?:alarm|alarms|wake\s+me)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) {
            val times = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)\b""", RegexOption.IGNORE_CASE)
                .findAll(trimmed)
                .mapNotNull { m ->
                    val rawHour = m.groupValues[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return@mapNotNull null
                    val minute = m.groupValues[2].ifBlank { "0" }.toIntOrNull()?.takeIf { it in 0..59 } ?: return@mapNotNull null
                    val isPm = m.groupValues[3].startsWith("p", ignoreCase = true)
                    val hour24 = when {
                        isPm && rawHour < 12 -> rawHour + 12
                        !isPm && rawHour == 12 -> 0
                        else -> rawHour
                    }
                    SavedActionStep.SetAlarmStep(hour24, minute)
                }
                .distinctBy { it.hour24 to it.minute }
                .toList()
            if (times.isNotEmpty() && !requiresFullAiWork(trimmed, emptyList())) {
                return times
            }
        }

        // 2. Simple reminder notification: "remind me to charge"
        val remindMatch = Regex("""^(?:remind\s+me\s+(?:to\s+)?|notify\s+me\s+(?:to\s+)?)(.+)$""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)
        if (remindMatch != null) {
            val body = remindMatch.groupValues[1].trim().trimEnd('.')
            if (body.isNotEmpty()) {
                return listOf(SavedActionStep.NotifyStep(title = "Stardive Reminder", body = sentenceCase(body)))
            }
        }

        // 3. Single simple "open <App>" with no follow-up step
        val openMatch = Regex("""^(?:open|launch)\s+(?:the\s+|my\s+)?([a-zA-Z0-9\s]{2,28})(?:\s+app)?[.!]*$""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)
        if (openMatch != null) {
            val appName = openMatch.groupValues[1].trim()
            if (!MULTI_STEP_CONNECTOR_REGEX.containsMatchIn(appName) &&
                !FULL_AI_NAVIGATION_HINT_REGEX.containsMatchIn(appName)
            ) {
                return listOf(SavedActionStep.OpenAppStep(appName))
            }
        }

        return emptyList()
    }

    /** Returns true when a string contains ONLY trigger/condition wording and zero action steps. */
    internal fun isTriggerOnlyClause(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        val cleaned = extractFullActionClause(trimmed)
        if (cleaned.isEmpty()) return true
        return FULL_TRIGGER_ONLY_PATTERNS.any { it.matches(trimmed) || it.matches(cleaned) }
    }

    internal fun extractFullActionClause(rawUtterance: String): String {
        var text = rawUtterance.trim()
        if (text.isEmpty()) return ""

        // Remove common leading wake/politeness prefixes.
        text = text.replace(
            Regex("""^(?:hey\s+stardive|stardive|please|ok(?:ay)?)\b[\s,]*""", RegexOption.IGNORE_CASE),
            "",
        )

        var changed = true
        while (changed) {
            changed = false
            for (pattern in LEADING_TRIGGER_PATTERNS) {
                val next = text.replaceFirst(pattern, "").trim()
                if (next != text) {
                    text = next
                    changed = true
                }
            }
            val afterConnector = text.replaceFirst(Regex("""^(?:and|then)\s+""", RegexOption.IGNORE_CASE), "").trim()
            if (afterConnector != text && afterConnector.isNotEmpty()) {
                val matchedContinuation = (LEADING_TRIGGER_PATTERNS + COMPOUND_CONTINUATION_TRIGGER_PATTERNS)
                    .firstOrNull { it.containsMatchIn(afterConnector) }
                if (matchedContinuation != null) {
                    val strippedAfterConnector = afterConnector.replaceFirst(matchedContinuation, "").trim()
                    if (strippedAfterConnector != afterConnector) {
                        text = strippedAfterConnector
                        changed = true
                    }
                }
            }
        }

        text = text.replaceFirst(Regex("""^(?:then|please)\s+""", RegexOption.IGNORE_CASE), "").trim()

        // Strip trailing trigger suffixes if user phrased the trigger at the end.
        text = text.replace(
            Regex("""[\s,]+(?:after|in)\s+\d+\s*(?:secs?|seconds?|mins?|minutes?|hrs?|hours?)(?:\s+from\s+now)?[.!?]*$""", RegexOption.IGNORE_CASE),
            "",
        ).replace(
            Regex("""[\s,]+(?:at|around)\s+\d{1,2}(?::\d{2})?\s*(?:am|pm|a\.m\.|p\.m\.)[.!?]*$""", RegexOption.IGNORE_CASE),
            "",
        ).replace(
            Regex("""[\s,]+(?:when|whenever|once|if)\s+(?:the\s+|my\s+)?(?:phone\s+)?battery(?:\s+level|\s+percentage)?\s+(?:is\s+)?(?:reaches|becomes|gets\s+to|turns|drops\s+to|drops\s+below|falls\s+to|falls\s+below|goes\s+to|goes\s+below|hits|at|below|under|above|over)\s*\d{1,3}\s*(?:%|percent)?[.!?]*$""", RegexOption.IGNORE_CASE),
            "",
        ).trim().trimEnd('.', ' ', ',', '?')

        return text
    }

    private val BATTERY_CONDITION_BODY =
        """(?:the\s+|my\s+)?(?:phone\s+)?battery(?:\s+level|\s+percentage)?\s+(?:is\s+)?(?:reaches|becomes|gets\s+to|turns|drops\s+to|drops\s+below|falls\s+to|falls\s+below|goes\s+to|goes\s+below|hits|at|below|under|above|over|equals?|<=|>=|<|>|=)\s*\d{1,3}\s*(?:%|percent)?"""

    private val LEADING_TRIGGER_PATTERNS = listOf(
        Regex("""^(?:at|around|by)\s+\d{1,2}(?::\d{2})?\s*(?:a\.?m\.?|p\.?m\.?)?(?:\s+(?:today|tomorrow|tonight))?(?:\s*[,;]\s*|\s+(?:then\s+|please\s+)?|\s+)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:after|in)\s+\d+\s*(?:secs?|seconds?|mins?|minutes?|hrs?|hours?)(?:\s+from\s+now)?(?:\s*[,;]\s*|\s+(?:then\s+|please\s+)?|\s+)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:when|whenever|once|if)\s+$BATTERY_CONDITION_BODY(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:when|whenever|once|if)\s+(?:the\s+|my\s+)?(?:charger|charging|power(?:\s+cable)?)\s+(?:is\s+)?(?:connects|connected|plugs\s+in|plugged\s+in|disconnects|disconnected|unplugs|unplugged|starts|started|stops|stopped|removed)(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:when|whenever|once|if)\s+(?:i\s+)?(?:plug\s+in|unplug|connect|disconnect)\s+(?:the\s+|my\s+)?(?:phone|charger|power\s+cable)(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:when|whenever|once|if)\s+(?:the\s+|my\s+|a\s+|an\s+)?(?:incoming\s+|phone\s+)?call\s+(?:is\s+)?(?:comes\s+in|rings|ringing|arrives|starts|ends|ended|finishes|finished|hangs\s+up|disconnects|disconnected|is\s+incoming|is\s+over)(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:at|on|when|whenever|before|after)\s+(?:my\s+|the\s+)?next\s+alarm(?:\s+(?:rings|goes\s+off|triggers|fires))?(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:when|whenever|once|if)\s+(?:someone\s+|anyone\s+|a\s+new\s+)(?:messages?|texts?|sends?\s+(?:a\s+)?(?:message|notification)|notification\s+(?:arrives|comes\s+in))\s*(?:me\s+|you\s+)?(?:on|in|from)\s+[a-zA-Z0-9\s]{2,24}(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
    )

    private val COMPOUND_CONTINUATION_TRIGGER_PATTERNS = listOf(
        Regex("""^$BATTERY_CONDITION_BODY(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:the\s+|my\s+)?(?:charger|charging|power(?:\s+cable)?)\s+(?:is\s+)?(?:connects|connected|plugs\s+in|plugged\s+in|disconnects|disconnected|unplugs|unplugged|starts|started|stops|stopped|removed)(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:i\s+)?(?:plug\s+in|unplug|connect|disconnect)\s+(?:the\s+|my\s+)?(?:phone|charger|power\s+cable)(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:the\s+|my\s+|a\s+|an\s+)?(?:incoming\s+|phone\s+)?call\s+(?:is\s+)?(?:comes\s+in|rings|ringing|arrives|starts|ends|ended|finishes|finished|hangs\s+up|disconnects|disconnected|is\s+incoming|is\s+over)(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
        Regex("""^(?:my\s+|the\s+)?next\s+alarm(?:\s+(?:rings|goes\s+off|triggers|fires))?(?:\s*[,;.?]\s*|\s+(?:then\s+|please\s+)?|\s+|$)""", RegexOption.IGNORE_CASE),
    )

    private val FULL_TRIGGER_ONLY_PATTERNS = listOf(
        Regex("""^(?:when|whenever|once|if)?\s*$BATTERY_CONDITION_BODY[\s.!?]*$""", RegexOption.IGNORE_CASE),
        Regex("""^(?:when|whenever|once|if)\s+(?:the\s+|my\s+)?(?:charger|charging|call|next\s+alarm)[^,;]{0,40}[\s.!?]*$""", RegexOption.IGNORE_CASE),
        Regex("""^(?:at|around|by)\s+\d{1,2}(?::\d{2})?\s*(?:a\.?m\.?|p\.?m\.?)?[\s.!?]*$""", RegexOption.IGNORE_CASE),
    )

    internal fun requiresFullAiWork(fullInstruction: String, offlineSteps: List<SavedActionStep>): Boolean {
        val lower = fullInstruction.lowercase()
        if (lower.contains("chrome") || lower.contains("download") || lower.contains("search") ||
            lower.contains("youtube") || lower.contains("whatsapp") || lower.contains("select ") ||
            lower.contains("scroll") || lower.contains("tap ") || lower.contains("click ")
        ) {
            return true
        }
        if (offlineSteps.isEmpty()) return false
        val onlyBasicLocalNav = offlineSteps.all {
            it is SavedActionStep.OpenAppStep || it is SavedActionStep.HomeStep || it is SavedActionStep.BackStep
        }
        if (!onlyBasicLocalNav) return false
        return FULL_AI_NAVIGATION_HINT_REGEX.containsMatchIn(fullInstruction)
    }

    private fun meaningfulTokens(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()

    private fun sentenceCase(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.replaceFirstChar { it.uppercase() }
    }

    private fun compactTitle(text: String): String {
        val cleaned = sentenceCase(text).replace(Regex("""\s+"""), " ")
        return if (cleaned.length <= 72) cleaned else cleaned.take(69).trimEnd() + "…"
    }

    private val MULTI_STEP_CONNECTOR_REGEX = Regex("""\b(and|then|after that|next)\b""", RegexOption.IGNORE_CASE)
    private val FULL_AI_NAVIGATION_HINT_REGEX = Regex(
        """\b(and|then|go|goto|download|downloads|search|find|scroll|tap|click|select|play|watch|call|message|send|text|email|reply|type|settings|history|bookmarks|tab|inbox)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val STOP_WORDS = setOf(
        "the", "my", "me", "to", "in", "on", "of", "for", "at", "app", "please", "now", "will", "just",
    )

    internal fun parseTrigger(args: JSONObject, nowMs: Long): TriggerNode? {
        args.optJSONObject("trigger")?.let { nested ->
            TriggerCodec.fromJson(nested, nowMs)?.let { return it }
        }
        val cronRaw = args.optString("cron_expression")
            .ifBlank { args.optString("cron") }
            .trim()
        if (cronRaw.isNotEmpty() && CronExpression.isValid(cronRaw)) {
            return TriggerNode.Cron(expression = cronRaw, label = args.optString("cron_label").trim())
        }
        val triggerType = args.optString("trigger_type").trim().lowercase()
        if (triggerType.isEmpty()) return null

        if (triggerType == "all_of" || triggerType == "and" || triggerType == "combination") {
            val rawConditions = args.optString("conditions_json").trim()
            val arr = runCatching {
                args.optJSONArray("conditions") ?: if (rawConditions.isNotEmpty()) JSONArray(rawConditions) else null
            }.getOrNull() ?: return null
            val list = buildList {
                for (i in 0 until arr.length()) {
                    TriggerCodec.fromJson(arr.optJSONObject(i), nowMs)?.let(::add)
                }
            }
            return when (list.size) {
                0 -> null
                1 -> list.first()
                else -> TriggerNode.AllOf(list)
            }
        }

        val synth = JSONObject().put("kind", triggerType)
        when (triggerType) {
            "delay_minutes", "delay" -> {
                val mins = args.optLong("delay_minutes", args.optLong("minutes", -1L))
                if (mins <= 0L) return null
                synth.put("minutes", mins).put("scheduled_at_ms", nowMs)
            }
            "exact_time", "time", "at_time" -> {
                val spec = args.optString("time_spec")
                    .ifBlank { args.optString("time_24h") }
                    .ifBlank { args.optString("time") }
                if (spec.isBlank() && args.optLong("trigger_at_ms", -1L) <= 0L) return null
                synth.put("time_24h", spec)
                if (args.has("trigger_at_ms")) synth.put("trigger_at_ms", args.optLong("trigger_at_ms"))
            }
            "battery_percent", "battery" -> {
                if (!args.has("battery_percent") && !args.has("percent")) return null
                val pct = args.optInt("battery_percent", args.optInt("percent", -1))
                synth.put("percent", pct)
                if (args.has("battery_comparator")) synth.put("comparator", args.optString("battery_comparator"))
            }
            "charger", "charging", "power" -> {
                synth.put("connected", args.optBoolean("charger_connected", true))
            }
            "call_event", "call", "phone_call" -> {
                synth.put("call_type", args.optString("call_type").ifBlank { "ended" })
            }
            "next_alarm", "alarm" -> {
                synth.put("offset_minutes", args.optLong("next_alarm_offset_minutes", 0L))
            }
            "notification_message", "notification", "app_notification", "message_received" -> {
                val app = args.optString("target_app").ifBlank { args.optString("app") }.trim()
                val pkg = args.optString("target_package").ifBlank { args.optString("package") }.trim()
                if (app.isEmpty() && pkg.isEmpty()) return null
                synth.put("target_app", app.ifBlank { pkg })
                    .put("target_package", pkg)
                    .put("allow_groups", args.optBoolean("allow_groups", false))
                    .put("continuous", args.optBoolean("continuous", true))
            }
            "cron", "cron_job", "schedule_cron" -> {
                val expr = args.optString("cron_expression")
                    .ifBlank { args.optString("cron") }
                    .ifBlank { args.optString("expression") }
                    .trim()
                if (!CronExpression.isValid(expr)) return null
                synth.put("expression", expr).put("label", args.optString("cron_label").trim())
            }
            else -> return null
        }
        return TriggerCodec.fromJson(synth, nowMs)
    }

    private fun parseSteps(args: JSONObject): List<SavedActionStep> {
        val raw = args.optString("offline_steps_json").trim()
        if (raw.isNotEmpty()) {
            return TriggerCodec.stepsFromJson(raw)
        }
        val arr = args.optJSONArray("action_steps") ?: return emptyList()
        return TriggerCodec.stepsFromJson(arr.toString())
    }

    private fun hasReadPhoneState(context: Context): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_PHONE_STATE,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
}
