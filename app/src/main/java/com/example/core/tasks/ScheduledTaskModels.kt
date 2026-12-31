package com.example.core.tasks

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class TaskStatus(val label: String, val keepsArmed: Boolean) {
    ARMED("Armed", true),
    PAUSED("Paused", false),
    RUNNING("Running", false),
    WAITING_ONLINE("Waiting (Offline)", true),
    WAITING_UNLOCK("Waiting (Locked)", true),
    WAITING_CALL("Waiting (In Call)", true),
    WAITING_LATE_APPROVAL("Waiting (Ask to Run)", false),
    COMPLETED("Done", false),
    FAILED("Failed", false),
    EXPIRED("Expired", false);

    val isWaiting: Boolean
        get() = this == WAITING_ONLINE ||
            this == WAITING_UNLOCK ||
            this == WAITING_CALL ||
            this == WAITING_LATE_APPROVAL

    val isClaimableForRun: Boolean
        get() = this == ARMED ||
            this == WAITING_ONLINE ||
            this == WAITING_UNLOCK ||
            this == WAITING_CALL

    companion object {
        fun fromWire(value: String?): TaskStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: ARMED
    }
}

enum class RepeatMode(val wire: String, val label: String) {
    NONE("none", "Once"),
    DAILY("daily", "Daily"),
    INTERVAL_MINUTES("interval_minutes", "Repeating"),
    CRON("cron", "Cron"),
    EVERY_MATCH("every_match", "Every match");

    companion object {
        fun fromWire(value: String?): RepeatMode =
            entries.firstOrNull {
                it.wire.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: NONE
    }
}

enum class BatteryComparator(val wire: String) {
    AT_OR_BELOW("at_or_below"),
    AT_OR_ABOVE("at_or_above"),
    EXACT("exact");

    companion object {
        fun fromWire(raw: String?, defaultPercent: Int): BatteryComparator = when (raw?.trim()?.lowercase()) {
            "at_or_below", "below", "lte", "<=", "under", "drops_to", "falls_to" -> AT_OR_BELOW
            "at_or_above", "above", "gte", ">=", "over", "reaches_up" -> AT_OR_ABOVE
            "exact", "==", "equals", "becomes" -> if (defaultPercent <= 50) AT_OR_BELOW else EXACT
            else -> if (defaultPercent <= 50) AT_OR_BELOW else AT_OR_ABOVE
        }
    }
}

enum class CallTriggerType(val wire: String) {
    INCOMING("incoming"),
    ENDED("ended");

    companion object {
        fun fromWire(raw: String?): CallTriggerType = when (raw?.trim()?.lowercase()) {
            "ended", "end", "after_call", "call_ended", "hangup", "idle" -> ENDED
            else -> INCOMING
        }
    }
}

enum class CallAudioState { IDLE, RINGING, OFFHOOK }

enum class TriggerEventSignal {
    NONE,
    ALARM_FIRED,
    BATTERY_UPDATED,
    CHARGER_CONNECTED,
    CHARGER_DISCONNECTED,
    CALL_INCOMING,
    CALL_ENDED,
    NEXT_ALARM_FIRED,
    NOTIFICATION_POSTED,
    USER_UNLOCKED,
    MANUAL_TEST,
}

sealed class TriggerNode {
    data class ExactTime(val triggerAtMs: Long) : TriggerNode()
    data class DelayMinutes(val delayMinutes: Long, val scheduledAtMs: Long) : TriggerNode() {
        val triggerAtMs: Long get() = scheduledAtMs + (delayMinutes.coerceAtLeast(1L) * 60_000L)
    }
    data class BatteryPercent(
        val targetPercent: Int,
        val comparator: BatteryComparator = BatteryComparator.AT_OR_BELOW,
    ) : TriggerNode()
    data class Charger(val connected: Boolean) : TriggerNode()
    data class CallEvent(val eventType: CallTriggerType) : TriggerNode()
    data class NextAlarm(val offsetMinutes: Long = 0L, val capturedAlarmAtMs: Long? = null) : TriggerNode()
    data class NotificationMessage(
        val targetApp: String,
        val targetPackage: String = "",
        val allowGroups: Boolean = false,
        val continuous: Boolean = true,
    ) : TriggerNode()
    data class Cron(
        val expression: String,
        val label: String = "",
    ) : TriggerNode()
    data class AllOf(val conditions: List<TriggerNode>) : TriggerNode()
}

sealed class SavedActionStep {
    data class OpenAppStep(val appName: String, val query: String = "") : SavedActionStep()
    data class NotifyStep(val title: String, val body: String) : SavedActionStep()
    data class SetAlarmStep(val hour24: Int, val minute: Int, val label: String = "") : SavedActionStep()
    data class SmsDraftStep(val phoneNumber: String, val messageBody: String) : SavedActionStep()
    data object HomeStep : SavedActionStep()
    data object BackStep : SavedActionStep()
}

data class DeviceTriggerSnapshot(
    val nowMs: Long,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val callState: CallAudioState,
    val nextAlarmTriggerMs: Long?,
    val isOnline: Boolean,
    val isLocked: Boolean,
    val inActiveCall: Boolean,
    val batterySaverOn: Boolean,
)

object TriggerCodec {

    fun toJson(node: TriggerNode): JSONObject = when (node) {
        is TriggerNode.ExactTime -> JSONObject()
            .put("kind", "exact_time")
            .put("trigger_at_ms", node.triggerAtMs)
        is TriggerNode.DelayMinutes -> JSONObject()
            .put("kind", "delay_minutes")
            .put("minutes", node.delayMinutes)
            .put("scheduled_at_ms", node.scheduledAtMs)
        is TriggerNode.BatteryPercent -> JSONObject()
            .put("kind", "battery_percent")
            .put("percent", node.targetPercent)
            .put("comparator", node.comparator.wire)
        is TriggerNode.Charger -> JSONObject()
            .put("kind", "charger")
            .put("connected", node.connected)
        is TriggerNode.CallEvent -> JSONObject()
            .put("kind", "call_event")
            .put("call_type", node.eventType.wire)
        is TriggerNode.NextAlarm -> JSONObject()
            .put("kind", "next_alarm")
            .put("offset_minutes", node.offsetMinutes)
            .apply { node.capturedAlarmAtMs?.let { put("captured_alarm_at_ms", it) } }
        is TriggerNode.NotificationMessage -> JSONObject()
            .put("kind", "notification_message")
            .put("target_app", node.targetApp)
            .put("target_package", node.targetPackage)
            .put("allow_groups", node.allowGroups)
            .put("continuous", node.continuous)
        is TriggerNode.Cron -> JSONObject()
            .put("kind", "cron")
            .put("expression", node.expression)
            .put("label", node.label)
        is TriggerNode.AllOf -> JSONObject()
            .put("kind", "all_of")
            .put("conditions", JSONArray().apply { node.conditions.forEach { put(toJson(it)) } })
    }

    fun fromJson(json: JSONObject?, nowMs: Long = System.currentTimeMillis()): TriggerNode? {
        if (json == null) return null
        val kind = json.optString("kind").trim().lowercase()
        return when (kind) {
            "exact_time", "time", "at_time" -> {
                val epoch = json.optLong("trigger_at_ms", -1L).takeIf { it > 0L }
                    ?: parseTimeSpec(
                        raw = json.optString("time_24h")
                            .ifBlank { json.optString("time") }
                            .ifBlank { json.optString("iso_time") },
                        nowMs = nowMs,
                    )
                    ?: return null
                TriggerNode.ExactTime(epoch)
            }
            "delay_minutes", "delay", "after_delay" -> {
                val mins = json.optLong("minutes", json.optLong("delay_minutes", -1L))
                    .let { if (it > 0L) it else (json.optLong("seconds", 0L) / 60L).coerceAtLeast(if (json.has("seconds")) 1L else 0L) }
                if (mins <= 0L) return null
                val scheduledAt = json.optLong("scheduled_at_ms", nowMs).let { if (it > 0L) it else nowMs }
                TriggerNode.DelayMinutes(delayMinutes = mins, scheduledAtMs = scheduledAt)
            }
            "battery_percent", "battery" -> {
                val pct = json.optInt("percent", json.optInt("level", -1)).coerceIn(0, 100)
                if (!json.has("percent") && !json.has("level")) return null
                val comp = BatteryComparator.fromWire(json.optString("comparator"), pct)
                TriggerNode.BatteryPercent(targetPercent = pct, comparator = comp)
            }
            "charger", "charging", "power" -> {
                val connected = if (json.has("connected")) json.optBoolean("connected", true)
                else !json.optString("state").equals("disconnected", ignoreCase = true)
                TriggerNode.Charger(connected = connected)
            }
            "call_event", "call", "phone_call" -> {
                val typeRaw = json.optString("call_type").ifBlank { json.optString("event") }
                TriggerNode.CallEvent(CallTriggerType.fromWire(typeRaw))
            }
            "next_alarm", "alarm" -> {
                val offset = json.optLong("offset_minutes", 0L)
                val captured = json.optLong("captured_alarm_at_ms", -1L).takeIf { it > 0L }
                TriggerNode.NextAlarm(offsetMinutes = offset, capturedAlarmAtMs = captured)
            }
            "notification_message", "notification", "app_notification", "message_received" -> {
                val app = json.optString("target_app").ifBlank { json.optString("app") }.trim()
                val pkg = json.optString("target_package").ifBlank { json.optString("package") }.trim()
                if (app.isEmpty() && pkg.isEmpty()) return null
                TriggerNode.NotificationMessage(
                    targetApp = app.ifBlank { pkg },
                    targetPackage = pkg,
                    allowGroups = json.optBoolean("allow_groups", false),
                    continuous = json.optBoolean("continuous", true),
                )
            }
            "cron", "cron_job", "schedule_cron" -> {
                val expr = json.optString("expression")
                    .ifBlank { json.optString("cron_expression") }
                    .ifBlank { json.optString("cron") }
                    .trim()
                if (!CronExpression.isValid(expr)) return null
                TriggerNode.Cron(expression = expr, label = json.optString("label").trim())
            }
            "all_of", "and", "combination", "compound" -> {
                val arr = json.optJSONArray("conditions") ?: return null
                val children = buildList {
                    for (i in 0 until arr.length()) {
                        fromJson(arr.optJSONObject(i), nowMs)?.let(::add)
                    }
                }
                when (children.size) {
                    0 -> null
                    1 -> children.first()
                    else -> TriggerNode.AllOf(children)
                }
            }
            else -> null
        }
    }

    fun decodeJsonString(raw: String, nowMs: Long = System.currentTimeMillis()): TriggerNode? =
        runCatching { fromJson(JSONObject(raw), nowMs) }.getOrNull()

    fun stepsToJson(steps: List<SavedActionStep>): String {
        val arr = JSONArray()
        for (step in steps) {
            when (step) {
                is SavedActionStep.OpenAppStep -> arr.put(
                    JSONObject().put("type", "open_app").put("app", step.appName).put("query", step.query)
                )
                is SavedActionStep.NotifyStep -> arr.put(
                    JSONObject().put("type", "notify").put("title", step.title).put("body", step.body)
                )
                is SavedActionStep.SetAlarmStep -> arr.put(
                    JSONObject()
                        .put("type", "set_alarm")
                        .put("hour", step.hour24.coerceIn(0, 23))
                        .put("minute", step.minute.coerceIn(0, 59))
                        .put("label", step.label)
                )
                is SavedActionStep.SmsDraftStep -> arr.put(
                    JSONObject()
                        .put("type", "sms_draft")
                        .put("phone_number", step.phoneNumber)
                        .put("message", step.messageBody)
                )
                SavedActionStep.HomeStep -> arr.put(JSONObject().put("type", "home"))
                SavedActionStep.BackStep -> arr.put(JSONObject().put("type", "back"))
            }
        }
        return arr.toString()
    }

    fun stepsFromJson(raw: String?): List<SavedActionStep> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                when (obj.optString("type").trim().lowercase()) {
                    "open_app", "open" -> {
                        val app = obj.optString("app").trim()
                        if (app.isNotEmpty()) {
                            add(SavedActionStep.OpenAppStep(app, obj.optString("query").trim()))
                        }
                    }
                    "notify", "remind", "reminder" -> {
                        val title = obj.optString("title").trim().ifBlank { "Stardive Reminder" }
                        val body = obj.optString("body").trim().ifBlank { title }
                        add(SavedActionStep.NotifyStep(title, body))
                    }
                    "set_alarm", "alarm" -> {
                        val hour = obj.optInt("hour", -1)
                        val min = obj.optInt("minute", 0)
                        if (hour in 0..23 && min in 0..59) {
                            add(SavedActionStep.SetAlarmStep(hour, min, obj.optString("label").trim()))
                        }
                    }
                    "sms_draft", "sms", "send_sms" -> {
                        val num = obj.optString("phone_number").ifBlank { obj.optString("number") }.trim()
                        val body = obj.optString("message").ifBlank { obj.optString("body") }.trim()
                        if (num.isNotEmpty() && body.isNotEmpty()) {
                            add(SavedActionStep.SmsDraftStep(num, body))
                        }
                    }
                    "home" -> add(SavedActionStep.HomeStep)
                    "back" -> add(SavedActionStep.BackStep)
                }
            }
        }
    }

    /** Parses ISO timestamps, HH:mm 24-hour times, or 12-hour strings like "9 PM" / "9:30 AM". */
    fun parseTimeSpec(raw: String, nowMs: Long): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        trimmed.toLongOrNull()?.let { if (it > 1_000_000_000_000L) return it }

        val isoFormats = listOf("yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm")
        for (pattern in isoFormats) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(trimmed)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }

        val match24 = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""").matchEntire(trimmed)
        if (match24 != null) {
            val h = match24.groupValues[1].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
            val m = match24.groupValues[2].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
            return nextOccurrenceOf(hour24 = h, minute = m, nowMs = nowMs)
        }

        val match12 = Regex("""^(\d{1,2})(?::(\d{2}))?\s*(am|pm)$""", RegexOption.IGNORE_CASE).matchEntire(trimmed)
        if (match12 != null) {
            val rawHour = match12.groupValues[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
            val m = match12.groupValues[2].ifBlank { "0" }.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
            val isPm = match12.groupValues[3].equals("pm", ignoreCase = true)
            val hour24 = when {
                isPm && rawHour < 12 -> rawHour + 12
                !isPm && rawHour == 12 -> 0
                else -> rawHour
            }
            return nextOccurrenceOf(hour24 = hour24, minute = m, nowMs = nowMs)
        }
        return null
    }

    private fun nextOccurrenceOf(hour24: Int, minute: Int, nowMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMs) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }
}

object TriggerEvaluator {

    fun matches(
        node: TriggerNode,
        snapshot: DeviceTriggerSnapshot,
        signal: TriggerEventSignal = TriggerEventSignal.NONE,
    ): Boolean = when (node) {
        is TriggerNode.ExactTime -> snapshot.nowMs >= node.triggerAtMs
        is TriggerNode.DelayMinutes -> snapshot.nowMs >= node.triggerAtMs
        is TriggerNode.BatteryPercent -> {
            val pct = snapshot.batteryPercent
            if (pct !in 0..100) false else when (node.comparator) {
                BatteryComparator.AT_OR_BELOW -> pct <= node.targetPercent
                BatteryComparator.AT_OR_ABOVE -> pct >= node.targetPercent
                BatteryComparator.EXACT -> pct == node.targetPercent
            }
        }
        is TriggerNode.Charger -> snapshot.isCharging == node.connected
        is TriggerNode.CallEvent -> when (node.eventType) {
            CallTriggerType.INCOMING ->
                signal == TriggerEventSignal.CALL_INCOMING || snapshot.callState == CallAudioState.RINGING
            CallTriggerType.ENDED ->
                signal == TriggerEventSignal.CALL_ENDED || snapshot.callState == CallAudioState.IDLE
        }
        is TriggerNode.NextAlarm -> {
            val targetMs = (node.capturedAlarmAtMs ?: snapshot.nextAlarmTriggerMs)
                ?.plus(node.offsetMinutes * 60_000L)
            targetMs != null && (signal == TriggerEventSignal.NEXT_ALARM_FIRED || snapshot.nowMs >= targetMs)
        }
        is TriggerNode.Cron -> {
            val next = CronExpression.nextAfter(node.expression, snapshot.nowMs - 60_000L)
            signal == TriggerEventSignal.ALARM_FIRED || (next != null && next <= snapshot.nowMs)
        }
        is TriggerNode.NotificationMessage -> signal == TriggerEventSignal.NOTIFICATION_POSTED
        is TriggerNode.AllOf ->
            node.conditions.isNotEmpty() && node.conditions.all { matches(it, snapshot, signal) }
    }

    fun requiresWatcherService(node: TriggerNode): Boolean = when (node) {
        is TriggerNode.BatteryPercent, is TriggerNode.Charger, is TriggerNode.CallEvent -> true
        is TriggerNode.AllOf -> node.conditions.any { requiresWatcherService(it) }
        is TriggerNode.ExactTime,
        is TriggerNode.DelayMinutes,
        is TriggerNode.NextAlarm,
        is TriggerNode.Cron,
        is TriggerNode.NotificationMessage -> false
    }

    fun hasNotificationComponent(node: TriggerNode): Boolean = when (node) {
        is TriggerNode.NotificationMessage -> true
        is TriggerNode.AllOf -> node.conditions.any { hasNotificationComponent(it) }
        else -> false
    }

    fun extractNotificationNodes(node: TriggerNode): List<TriggerNode.NotificationMessage> = when (node) {
        is TriggerNode.NotificationMessage -> listOf(node)
        is TriggerNode.AllOf -> node.conditions.flatMap { extractNotificationNodes(it) }
        else -> emptyList()
    }

    fun requiresCallPermission(node: TriggerNode): Boolean = when (node) {
        is TriggerNode.CallEvent -> true
        is TriggerNode.AllOf -> node.conditions.any { requiresCallPermission(it) }
        else -> false
    }

    fun hasTimeComponent(node: TriggerNode): Boolean = when (node) {
        is TriggerNode.ExactTime, is TriggerNode.DelayMinutes, is TriggerNode.NextAlarm, is TriggerNode.Cron -> true
        is TriggerNode.AllOf -> node.conditions.any { hasTimeComponent(it) }
        else -> false
    }

    fun hasNextAlarmComponent(node: TriggerNode): Boolean = when (node) {
        is TriggerNode.NextAlarm -> true
        is TriggerNode.AllOf -> node.conditions.any { hasNextAlarmComponent(it) }
        else -> false
    }

    fun isCallIncomingOnly(node: TriggerNode): Boolean = when (node) {
        is TriggerNode.CallEvent -> node.eventType == CallTriggerType.INCOMING
        is TriggerNode.AllOf -> node.conditions.any { it is TriggerNode.CallEvent && it.eventType == CallTriggerType.INCOMING }
        else -> false
    }

    fun nextTimedTriggerMs(node: TriggerNode, systemNextAlarmMs: Long?, nowMs: Long = System.currentTimeMillis()): Long? = when (node) {
        is TriggerNode.ExactTime -> node.triggerAtMs
        is TriggerNode.DelayMinutes -> node.triggerAtMs
        is TriggerNode.NextAlarm -> (systemNextAlarmMs ?: node.capturedAlarmAtMs)?.plus(node.offsetMinutes * 60_000L)
        is TriggerNode.Cron -> CronExpression.nextAfter(node.expression, nowMs)
        is TriggerNode.AllOf -> node.conditions.mapNotNull { nextTimedTriggerMs(it, systemNextAlarmMs, nowMs) }.maxOrNull()
        is TriggerNode.BatteryPercent,
        is TriggerNode.Charger,
        is TriggerNode.CallEvent,
        is TriggerNode.NotificationMessage -> null
    }

    fun requiresUiAutomation(steps: List<SavedActionStep>, needsInternet: Boolean): Boolean {
        if (needsInternet) return true
        if (steps.isEmpty()) return true
        return steps.any { it !is SavedActionStep.NotifyStep && it !is SavedActionStep.SetAlarmStep }
    }

    fun formatSummary(node: TriggerNode): String = when (node) {
        is TriggerNode.ExactTime -> {
            val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
            "At ${fmt.format(Date(node.triggerAtMs))}"
        }
        is TriggerNode.DelayMinutes -> "After ${node.delayMinutes} min"
        is TriggerNode.BatteryPercent -> when (node.comparator) {
            BatteryComparator.AT_OR_BELOW -> "Battery ≤ ${node.targetPercent}%"
            BatteryComparator.AT_OR_ABOVE -> "Battery ≥ ${node.targetPercent}%"
            BatteryComparator.EXACT -> "Battery = ${node.targetPercent}%"
        }
        is TriggerNode.Charger -> if (node.connected) "Charger connected" else "Charger disconnected"
        is TriggerNode.CallEvent -> when (node.eventType) {
            CallTriggerType.INCOMING -> "Incoming call"
            CallTriggerType.ENDED -> "Call ended"
        }
        is TriggerNode.NextAlarm -> when {
            node.offsetMinutes == 0L -> "At next alarm"
            node.offsetMinutes > 0L -> "${node.offsetMinutes}m after next alarm"
            else -> "${-node.offsetMinutes}m before next alarm"
        }
        is TriggerNode.NotificationMessage -> {
            val mode = if (node.continuous) "continuous" else "once"
            "New ${node.targetApp} notification ($mode)"
        }
        is TriggerNode.Cron -> node.label.ifBlank { CronExpression.describeOrRaw(node.expression) }
        is TriggerNode.AllOf -> node.conditions.joinToString(" + ") { formatSummary(it) }
    }

    /** Natural past-tense clause describing why a scheduled trigger just fired ("since <doneClause>..."). */
    fun formatDoneClause(node: TriggerNode): String = when (node) {
        is TriggerNode.ExactTime -> {
            val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
            "the scheduled time (${fmt.format(Date(node.triggerAtMs))}) has arrived"
        }
        is TriggerNode.DelayMinutes ->
            "the ${node.delayMinutes}-minute timer has completed"
        is TriggerNode.BatteryPercent -> when (node.comparator) {
            BatteryComparator.AT_OR_BELOW -> "battery dropped to ${node.targetPercent}%"
            BatteryComparator.AT_OR_ABOVE -> "battery reached ${node.targetPercent}%"
            BatteryComparator.EXACT -> "battery reached ${node.targetPercent}%"
        }
        is TriggerNode.Charger ->
            if (node.connected) "the charger has been connected" else "the charger has been disconnected"
        is TriggerNode.CallEvent -> when (node.eventType) {
            CallTriggerType.INCOMING -> "an incoming call arrived"
            CallTriggerType.ENDED -> "the phone call has ended"
        }
        is TriggerNode.NextAlarm -> when {
            node.offsetMinutes == 0L -> "the alarm has triggered"
            node.offsetMinutes > 0L -> "${node.offsetMinutes} minutes after the alarm have passed"
            else -> "${-node.offsetMinutes} minutes before the alarm has arrived"
        }
        is TriggerNode.NotificationMessage ->
            "a new notification arrived from ${node.targetApp}"
        is TriggerNode.Cron ->
            "the cron schedule (${node.label.ifBlank { CronExpression.describeOrRaw(node.expression) }}) fired"
        is TriggerNode.AllOf -> node.conditions.joinToString(" and ") { formatDoneClause(it) }
    }
}
