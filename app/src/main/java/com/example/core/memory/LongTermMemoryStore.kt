package com.example.core.memory

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

data class MemoryFact(
    val id: String,
    val key: String,
    val value: String,
    val tags: String = "",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val useCount: Int = 0,
)

data class UsageInsight(
    val label: String,
    val count: Int,
    val timeBucket: String,
    val lastUsedMs: Long,
)

/**
 * Durable on-device long-term contextual memory & adaptive usage pattern tracker.
 *
 * - Stores explicit facts, preferences, and user routines recalled by the AI via `recall_memory`.
 * - Tracks frequent commands/apps by time-of-day bucket to surface adaptive routine hints.
 */
object LongTermMemoryStore {

    private const val PREFS_NAME = "stardive_long_term_memory"
    private const val KEY_FACTS = "facts_json"
    private const val KEY_USAGE = "usage_patterns_json"
    private const val MAX_FACTS = 100
    private const val MAX_USAGE = 60

    private val _facts = MutableStateFlow<List<MemoryFact>>(emptyList())
    val facts: StateFlow<List<MemoryFact>> = _facts.asStateFlow()

    private val _usageInsights = MutableStateFlow<List<UsageInsight>>(emptyList())
    val usageInsights: StateFlow<List<UsageInsight>> = _usageInsights.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _facts.value = decodeFacts(prefs.getString(KEY_FACTS, null))
        _usageInsights.value = decodeUsage(prefs.getString(KEY_USAGE, null))
        loaded = true
    }

    private fun ensureLoaded(context: Context) {
        if (!loaded) load(context)
    }

    fun saveFact(context: Context, key: String, value: String, tags: String = ""): MemoryFact? {
        ensureLoaded(context)
        val cleanKey = key.trim().take(64)
        val cleanVal = value.trim().take(280)
        if (cleanKey.isEmpty() || cleanVal.isEmpty()) return null
        val cur = _facts.value
        val existing = cur.firstOrNull { it.key.equals(cleanKey, ignoreCase = true) }
        val fact = if (existing != null) {
            existing.copy(
                key = cleanKey,
                value = cleanVal,
                tags = tags.trim().take(64).ifBlank { existing.tags },
                updatedAtMs = System.currentTimeMillis(),
            )
        } else {
            MemoryFact(
                id = UUID.randomUUID().toString().take(12),
                key = cleanKey,
                value = cleanVal,
                tags = tags.trim().take(64),
                updatedAtMs = System.currentTimeMillis(),
            )
        }
        val next = (listOf(fact) + cur.filterNot { it.id == fact.id }).take(MAX_FACTS)
        _facts.value = next
        persistFacts(context, next)
        return fact
    }

    fun deleteFact(context: Context, id: String) {
        ensureLoaded(context)
        val next = _facts.value.filterNot { it.id == id }
        _facts.value = next
        persistFacts(context, next)
    }

    fun clearFacts(context: Context) {
        _facts.value = emptyList()
        loaded = true
        persistFacts(context, emptyList())
    }

    fun recall(context: Context, query: String = "", limit: Int = 12): List<MemoryFact> {
        ensureLoaded(context)
        val q = query.trim().lowercase()
        val matched = if (q.isEmpty()) {
            _facts.value
        } else {
            val tokens = q.split(Regex("""\s+""")).filter { it.length >= 2 }
            _facts.value.filter { fact ->
                val hay = "${fact.key} ${fact.value} ${fact.tags}".lowercase()
                hay.contains(q) || tokens.any { hay.contains(it) }
            }
        }.sortedByDescending { it.updatedAtMs }.take(limit.coerceIn(1, 30))

        if (matched.isNotEmpty() && q.isNotEmpty()) {
            val matchedIds = matched.mapTo(mutableSetOf()) { it.id }
            val updated = _facts.value.map { f ->
                if (f.id in matchedIds) f.copy(useCount = f.useCount + 1) else f
            }
            _facts.value = updated
            persistFacts(context, updated)
        }
        return matched
    }

    fun recordUsagePattern(context: Context, label: String) {
        ensureLoaded(context)
        val clean = label.trim().take(48)
        if (clean.length < 2) return
        val bucket = currentTimeBucket()
        val cur = _usageInsights.value
        val existing = cur.firstOrNull {
            it.label.equals(clean, ignoreCase = true) && it.timeBucket == bucket
        }
        val updated = if (existing != null) {
            existing.copy(count = existing.count + 1, lastUsedMs = System.currentTimeMillis())
        } else {
            UsageInsight(clean, 1, bucket, System.currentTimeMillis())
        }
        val next = (listOf(updated) + cur.filterNot {
            it.label.equals(clean, ignoreCase = true) && it.timeBucket == bucket
        }).sortedWith(compareByDescending<UsageInsight> { it.count }.thenByDescending { it.lastUsedMs })
            .take(MAX_USAGE)
        _usageInsights.value = next
        persistUsage(context, next)
    }

    fun buildPromptGuidance(context: Context): String {
        ensureLoaded(context)
        val topFacts = _facts.value.take(10)
        val bucket = currentTimeBucket()
        val topRoutines = _usageInsights.value
            .filter { it.timeBucket == bucket && it.count >= 2 }
            .take(4)

        if (topFacts.isEmpty() && topRoutines.isEmpty()) return ""
        return buildString {
            if (topFacts.isNotEmpty()) {
                append("LONG-TERM MEMORY (user facts & preferences):\n")
                topFacts.forEach { f ->
                    append("          * ${f.key}: ${f.value}")
                    if (f.tags.isNotBlank()) append(" [${f.tags}]")
                    append('\n')
                }
            }
            if (topRoutines.isNotEmpty()) {
                append("ADAPTIVE USAGE PATTERNS (typical $bucket habits):\n")
                topRoutines.forEach { r ->
                    append("          * ${r.label} (${r.count}x in $bucket)\n")
                }
            }
        }.trimEnd()
    }

    /**
     * Merged Long-Term Memory + Personalization context block for both Online and Offline AI.
     * Combines profile details (with mandatory ask-before-using consent rule when enabled),
     * durable memory facts, and adaptive usage insights into one unified guidance section.
     */
    fun buildUnifiedGuidance(context: Context): String {
        ensureLoaded(context)
        val personalCfg = com.example.core.personalization.PersonalizationStore.current(context)
        val personalBlock = com.example.core.personalization.PersonalizationStore.buildPromptGuidance(personalCfg)
        val memoryBlock = buildPromptGuidance(context)
        return listOf(personalBlock, memoryBlock)
            .filter { it.isNotBlank() }
            .joinToString("\n        - ")
    }

    fun mergedItemCount(context: Context): Int {
        ensureLoaded(context)
        val personalCount = com.example.core.personalization.PersonalizationStore.current(context).items.size
        return _facts.value.size + personalCount
    }

    fun buildInsightsJson(limit: Int = 10): JSONObject {
        val bucket = currentTimeBucket()
        val arr = JSONArray()
        _usageInsights.value.take(limit.coerceIn(1, 30)).forEach { r ->
            arr.put(
                JSONObject()
                    .put("label", r.label)
                    .put("count", r.count)
                    .put("timeBucket", r.timeBucket)
                    .put("lastUsedMs", r.lastUsedMs)
            )
        }
        return JSONObject()
            .put("status", "ok")
            .put("currentTimeBucket", bucket)
            .put("totalFacts", _facts.value.size)
            .put("patterns", arr)
    }

    fun currentTimeBucket(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..21 -> "evening"
        else -> "night"
    }

    private fun persistFacts(context: Context, list: List<MemoryFact>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(
                JSONObject()
                    .put("id", f.id)
                    .put("key", f.key)
                    .put("value", f.value)
                    .put("tags", f.tags)
                    .put("updatedAtMs", f.updatedAtMs)
                    .put("useCount", f.useCount)
            )
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_FACTS, arr.toString()).apply()
    }

    private fun persistUsage(context: Context, list: List<UsageInsight>) {
        val arr = JSONArray()
        list.forEach { u ->
            arr.put(
                JSONObject()
                    .put("label", u.label)
                    .put("count", u.count)
                    .put("timeBucket", u.timeBucket)
                    .put("lastUsedMs", u.lastUsedMs)
            )
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_USAGE, arr.toString()).apply()
    }

    private fun decodeFacts(raw: String?): List<MemoryFact> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().ifEmpty { continue }
                    val key = obj.optString("key").trim().ifEmpty { continue }
                    val value = obj.optString("value").trim().ifEmpty { continue }
                    add(
                        MemoryFact(
                            id = id,
                            key = key,
                            value = value,
                            tags = obj.optString("tags"),
                            updatedAtMs = obj.optLong("updatedAtMs", 0L),
                            useCount = obj.optInt("useCount", 0),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeUsage(raw: String?): List<UsageInsight> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val label = obj.optString("label").trim().ifEmpty { continue }
                    add(
                        UsageInsight(
                            label = label,
                            count = obj.optInt("count", 1),
                            timeBucket = obj.optString("timeBucket", "day"),
                            lastUsedMs = obj.optLong("lastUsedMs", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
