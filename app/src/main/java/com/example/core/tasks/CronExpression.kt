package com.example.core.tasks

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Standard 5-field cron expression parser & next-fire calculator (`minute hour dayOfMonth month dayOfWeek`).
 * Zero external dependencies. Supports `*`, step values (`* /N`), ranges (`a-b`), stepped ranges (`a-b/N`),
 * lists (`a,b,c`), day-of-week `0-7` (0 and 7 both Sunday), and aliases `JAN..DEC` / `SUN..SAT`.
 */
data class CronExpression(
    val raw: String,
    private val minutes: Set<Int>,
    private val hours: Set<Int>,
    private val daysOfMonth: Set<Int>,
    private val months: Set<Int>,
    private val daysOfWeek: Set<Int>, // 0 = Sunday .. 6 = Saturday
    private val domWildcard: Boolean,
    private val dowWildcard: Boolean,
) {
    /**
     * Computes the next matching epoch ms strictly after [afterEpochMs], up to ~4 years ahead.
     */
    fun nextAfter(afterEpochMs: Long): Long? {
        val cal = Calendar.getInstance().apply {
            timeInMillis = afterEpochMs
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MINUTE, 1)
        }
        val limitYear = cal.get(Calendar.YEAR) + 4
        var guard = 0
        while (guard++ < 2_200_000) {
            val year = cal.get(Calendar.YEAR)
            if (year > limitYear) return null

            val month = cal.get(Calendar.MONTH) + 1 // 1..12
            if (month !in months) {
                cal.add(Calendar.MONTH, 1)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                continue
            }

            val dom = cal.get(Calendar.DAY_OF_MONTH)
            val dow = cal.get(Calendar.DAY_OF_WEEK) - 1 // 0=Sun..6=Sat
            val dayMatches = when {
                domWildcard && dowWildcard -> true
                domWildcard -> dow in daysOfWeek
                dowWildcard -> dom in daysOfMonth
                else -> dom in daysOfMonth || dow in daysOfWeek
            }
            if (!dayMatches) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                continue
            }

            val hour = cal.get(Calendar.HOUR_OF_DAY)
            if (hour !in hours) {
                cal.add(Calendar.HOUR_OF_DAY, 1)
                cal.set(Calendar.MINUTE, 0)
                continue
            }

            val minute = cal.get(Calendar.MINUTE)
            if (minute !in minutes) {
                cal.add(Calendar.MINUTE, 1)
                continue
            }

            return cal.timeInMillis
        }
        return null
    }

    fun formatNextRun(afterEpochMs: Long = System.currentTimeMillis()): String {
        val next = nextAfter(afterEpochMs) ?: return "No upcoming run"
        val fmt = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())
        return fmt.format(Date(next))
    }

    fun describe(): String {
        val normalized = raw.trim().replace(Regex("\\s+"), " ")
        PRESETS.firstOrNull { it.expression == normalized }?.let { return it.label }

        val parts = normalized.split(" ")
        if (parts.size != 5) return "Cron: $normalized"
        val (minF, hrF, domF, monF, dowF) = parts

        if (minF.startsWith("*/") && hrF == "*" && domF == "*" && monF == "*" && dowF == "*") {
            return "Every ${minF.removePrefix("*/")} min"
        }
        if (minF == "0" && hrF.startsWith("*/") && domF == "*" && monF == "*" && dowF == "*") {
            return "Every ${hrF.removePrefix("*/")} hr"
        }
        if (minutes.size == 1 && hours.size == 1 && domWildcard && monF == "*") {
            val h = hours.first()
            val m = minutes.first()
            val timeLabel = formatTime12h(h, m)
            return when {
                dowWildcard -> "Daily at $timeLabel"
                daysOfWeek == setOf(1, 2, 3, 4, 5) -> "Weekdays at $timeLabel"
                daysOfWeek == setOf(0, 6) -> "Weekends at $timeLabel"
                daysOfWeek.size == 1 -> "Every ${DAY_NAMES[daysOfWeek.first()]} at $timeLabel"
                else -> "${daysOfWeek.sorted().joinToString(", ") { DAY_SHORT[it] }} at $timeLabel"
            }
        }
        return "Cron ($normalized)"
    }

    data class CronPreset(val label: String, val expression: String, val hint: String)

    companion object {
        private val MONTH_ALIASES = mapOf(
            "JAN" to 1, "FEB" to 2, "MAR" to 3, "APR" to 4, "MAY" to 5, "JUN" to 6,
            "JUL" to 7, "AUG" to 8, "SEP" to 9, "OCT" to 10, "NOV" to 11, "DEC" to 12,
        )
        private val DOW_ALIASES = mapOf(
            "SUN" to 0, "MON" to 1, "TUE" to 2, "WED" to 3, "THU" to 4, "FRI" to 5, "SAT" to 6,
        )
        private val DAY_NAMES = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        private val DAY_SHORT = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

        val PRESETS = listOf(
            CronPreset("Every 15 min", "*/15 * * * *", "Runs 4 times per hour"),
            CronPreset("Hourly", "0 * * * *", "Top of every hour"),
            CronPreset("Daily 9 AM", "0 9 * * *", "Every day at 9:00 AM"),
            CronPreset("Weekdays 8:30 AM", "30 8 * * 1-5", "Mon–Fri at 8:30 AM"),
            CronPreset("Weekly Mon 9 AM", "0 9 * * 1", "Every Monday at 9:00 AM"),
        )

        fun parse(expression: String): CronExpression? {
            val cleaned = expression.trim().replace(Regex("\\s+"), " ")
            val parts = cleaned.split(" ")
            if (parts.size != 5) return null

            val mins = parseField(parts[0], 0, 59) ?: return null
            val hrs = parseField(parts[1], 0, 23) ?: return null
            val dom = parseField(parts[2], 1, 31) ?: return null
            val mon = parseField(parts[3], 1, 12, MONTH_ALIASES) ?: return null
            val dowRaw = parseField(parts[4], 0, 7, DOW_ALIASES) ?: return null
            val dow = dowRaw.map { if (it == 7) 0 else it }.toSet()

            return CronExpression(
                raw = cleaned,
                minutes = mins,
                hours = hrs,
                daysOfMonth = dom,
                months = mon,
                daysOfWeek = dow,
                domWildcard = parts[2] == "*",
                dowWildcard = parts[4] == "*",
            )
        }

        fun isValid(expression: String): Boolean = parse(expression) != null

        fun describeOrRaw(expression: String): String =
            parse(expression)?.describe() ?: "Cron: ${expression.trim()}"

        fun nextAfter(expression: String, afterEpochMs: Long = System.currentTimeMillis()): Long? =
            parse(expression)?.nextAfter(afterEpochMs)

        private fun parseField(
            field: String,
            min: Int,
            max: Int,
            aliases: Map<String, Int> = emptyMap(),
        ): Set<Int>? {
            val result = mutableSetOf<Int>()
            val segments = field.uppercase(Locale.US).split(",")
            for (seg in segments) {
                val trimmed = seg.trim()
                if (trimmed.isEmpty()) return null
                val stepSplit = trimmed.split("/")
                if (stepSplit.size > 2) return null
                val step = if (stepSplit.size == 2) {
                    stepSplit[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
                } else {
                    1
                }
                val base = stepSplit[0]
                val (start, end) = when {
                    base == "*" -> min to max
                    base.contains("-") -> {
                        val rangeParts = base.split("-")
                        if (rangeParts.size != 2) return null
                        val a = parseValue(rangeParts[0], min, max, aliases) ?: return null
                        val b = parseValue(rangeParts[1], min, max, aliases) ?: return null
                        if (a > b) return null
                        a to b
                    }
                    else -> {
                        val v = parseValue(base, min, max, aliases) ?: return null
                        if (stepSplit.size == 2) v to max else v to v
                    }
                }
                var cur = start
                while (cur <= end) {
                    result += cur
                    cur += step
                }
            }
            return result.takeIf { it.isNotEmpty() }
        }

        private fun parseValue(token: String, min: Int, max: Int, aliases: Map<String, Int>): Int? {
            aliases[token]?.let { return it }
            return token.toIntOrNull()?.takeIf { it in min..max }
        }

        private fun formatTime12h(hour24: Int, minute: Int): String {
            val isPm = hour24 >= 12
            val h12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            val mm = minute.toString().padStart(2, '0')
            return "$h12:$mm ${if (isPm) "PM" else "AM"}"
        }
    }
}
