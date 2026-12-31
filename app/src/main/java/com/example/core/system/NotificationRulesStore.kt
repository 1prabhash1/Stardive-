package com.example.core.system

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class NotificationRuleAction(val wire: String, val label: String) {
    PRIORITY("priority", "Priority"),
    MUTE_DISMISS("dismiss", "Auto-Dismiss"),
    SNOOZE("snooze", "Snooze 30m");

    companion object {
        fun fromWire(raw: String?): NotificationRuleAction =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: PRIORITY
    }
}

data class NotificationRule(
    val id: String,
    val keyword: String,
    val appFilter: String = "",
    val action: NotificationRuleAction = NotificationRuleAction.PRIORITY,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class TriagedNotificationEntry(
    val key: String,
    val appName: String,
    val sender: String,
    val snippet: String,
    val triage: String, // PRIORITY, NORMAL, DISMISSED, SNOOZED
    val matchedRule: String = "",
    val postTimeMs: Long = System.currentTimeMillis(),
)

data class ProactiveNotificationConfig(
    val enabled: Boolean = false,
    val rules: List<NotificationRule> = emptyList(),
)

/**
 * Opt-in proactive notification triage, rule engine, and digest store.
 *
 * When disabled (the default), `StardiveNotificationListenerService` remains
 * strictly task-gated and performs zero passive reading.
 */
object NotificationRulesStore {

    private const val PREFS_NAME = "stardive_notification_rules"
    private const val KEY_ENABLED = "proactive_enabled"
    private const val KEY_RULES = "rules_json"
    private const val MAX_RULES = 30
    private const val MAX_DIGEST = 30

    private val _config = MutableStateFlow(ProactiveNotificationConfig())
    val config: StateFlow<ProactiveNotificationConfig> = _config.asStateFlow()

    private val _digest = MutableStateFlow<List<TriagedNotificationEntry>>(emptyList())
    val digest: StateFlow<List<TriagedNotificationEntry>> = _digest.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): ProactiveNotificationConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cfg = ProactiveNotificationConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            rules = decodeRules(prefs.getString(KEY_RULES, null)),
        )
        loaded = true
        _config.value = cfg
        return cfg
    }

    fun current(context: Context): ProactiveNotificationConfig =
        if (loaded) _config.value else load(context)

    fun setEnabled(context: Context, enabled: Boolean): ProactiveNotificationConfig {
        val next = current(context).copy(enabled = enabled)
        save(context, next)
        return next
    }

    fun addRule(
        context: Context,
        keyword: String,
        appFilter: String = "",
        action: NotificationRuleAction = NotificationRuleAction.PRIORITY,
    ): ProactiveNotificationConfig {
        val cleanKeyword = keyword.trim().take(60)
        if (cleanKeyword.isEmpty()) return current(context)
        val cleanApp = appFilter.trim().take(40)
        val cur = current(context)
        val rule = NotificationRule(
            id = UUID.randomUUID().toString().take(10),
            keyword = cleanKeyword,
            appFilter = cleanApp,
            action = action,
        )
        val updated = (listOf(rule) + cur.rules.filterNot {
            it.keyword.equals(cleanKeyword, true) && it.appFilter.equals(cleanApp, true)
        }).take(MAX_RULES)
        val next = cur.copy(rules = updated)
        save(context, next)
        return next
    }

    fun removeRule(context: Context, id: String): ProactiveNotificationConfig {
        val cur = current(context)
        val next = cur.copy(rules = cur.rules.filterNot { it.id == id || it.keyword.equals(id, true) })
        save(context, next)
        return next
    }

    fun evaluate(
        context: Context,
        appName: String,
        packageName: String,
        sender: String,
        text: String,
    ): NotificationRule? {
        val cfg = current(context)
        if (!cfg.enabled) return null
        val haystack = "$sender $text".lowercase()
        val appLower = "$appName $packageName".lowercase()
        return cfg.rules.firstOrNull { rule ->
            val appMatches = rule.appFilter.isBlank() || appLower.contains(rule.appFilter.lowercase())
            appMatches && haystack.contains(rule.keyword.lowercase())
        }
    }

    fun recordDigest(entry: TriagedNotificationEntry) {
        val next = (listOf(entry) + _digest.value.filterNot { it.key == entry.key }).take(MAX_DIGEST)
        _digest.value = next
    }

    fun clearDigest() {
        _digest.value = emptyList()
    }

    fun buildDigestJson(limit: Int = 15): JSONObject {
        val items = _digest.value.take(limit.coerceIn(1, MAX_DIGEST))
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject()
                    .put("key", item.key)
                    .put("app", item.appName)
                    .put("sender", item.sender)
                    .put("snippet", item.snippet)
                    .put("triage", item.triage)
                    .put("matchedRule", item.matchedRule)
                    .put("postTimeMs", item.postTimeMs)
            )
        }
        return JSONObject()
            .put("status", "ok")
            .put("proactiveEnabled", _config.value.enabled)
            .put("count", arr.length())
            .put("priorityCount", items.count { it.triage == "PRIORITY" })
            .put("dismissedCount", items.count { it.triage == "DISMISSED" })
            .put("snoozedCount", items.count { it.triage == "SNOOZED" })
            .put("digest", arr)
    }

    fun buildPromptGuidance(cfg: ProactiveNotificationConfig): String {
        if (!cfg.enabled) return ""
        val priority = _digest.value.filter { it.triage == "PRIORITY" }.take(3)
        if (priority.isEmpty()) return ""
        val summary = priority.joinToString("; ") { "${it.appName} (${it.sender}): ${it.snippet.take(60)}" }
        return "PROACTIVE PRIORITY NOTIFICATIONS (${priority.size}): $summary"
    }

    private fun save(context: Context, cfg: ProactiveNotificationConfig) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = JSONArray()
        for (r in cfg.rules) {
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("keyword", r.keyword)
                    .put("appFilter", r.appFilter)
                    .put("action", r.action.wire)
                    .put("createdAtMs", r.createdAtMs)
            )
        }
        prefs.edit()
            .putBoolean(KEY_ENABLED, cfg.enabled)
            .putString(KEY_RULES, arr.toString())
            .apply()
        loaded = true
        _config.value = cfg
    }

    private fun decodeRules(raw: String?): List<NotificationRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().ifEmpty { continue }
                    val kw = obj.optString("keyword").trim().ifEmpty { continue }
                    add(
                        NotificationRule(
                            id = id,
                            keyword = kw,
                            appFilter = obj.optString("appFilter"),
                            action = NotificationRuleAction.fromWire(obj.optString("action")),
                            createdAtMs = obj.optLong("createdAtMs", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
