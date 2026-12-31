package com.example.core.memory

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class JournalEntry(
    val timestampMs: Long,
    val kind: String, // USER, ASSISTANT, TOOL
    val label: String,
    val detail: String,
    val status: String = "OK",
)

/**
 * Persistent rolling action & conversation journal so Stardive remembers what it
 * already did across turns, session reconnects, engine switches, and history compaction.
 */
object AssistantContextJournal {

    private const val PREFS_NAME = "stardive_context_journal"
    private const val KEY_ENTRIES = "journal_entries"
    private const val MAX_ENTRIES = 80
    private const val MAX_DETAIL_LEN = 180

    private val _entries = MutableStateFlow<List<JournalEntry>>(emptyList())
    val entries: StateFlow<List<JournalEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): List<JournalEntry> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val parsed = decode(prefs.getString(KEY_ENTRIES, null))
        loaded = true
        _entries.value = parsed
        return parsed
    }

    fun current(context: Context?): List<JournalEntry> =
        if (loaded || context == null) _entries.value else load(context)

    fun recordUserCommand(context: Context?, text: String) {
        val clean = text.trim().take(MAX_DETAIL_LEN)
        if (clean.isEmpty()) return
        append(context, JournalEntry(System.currentTimeMillis(), "USER", "Asked", clean, "OK"))
    }

    fun recordAssistantReply(context: Context?, text: String) {
        val clean = text.trim().take(MAX_DETAIL_LEN)
        if (clean.isEmpty()) return
        append(context, JournalEntry(System.currentTimeMillis(), "ASSISTANT", "Replied", clean, "OK"))
    }

    fun recordToolAction(
        context: Context?,
        toolName: String,
        target: String,
        status: String,
        appPackage: String = "",
    ) {
        val detail = buildString {
            if (target.isNotBlank()) append(target.trim().take(90))
            if (appPackage.isNotBlank()) {
                if (isNotEmpty()) append(" @ ")
                append(appPackage.substringAfterLast('.'))
            }
            if (isEmpty()) append(toolName)
        }.take(MAX_DETAIL_LEN)
        val normStatus = status.trim().ifBlank { "OK" }.uppercase(Locale.ROOT)
        append(context, JournalEntry(System.currentTimeMillis(), "TOOL", toolName, detail, normStatus))
    }

    fun clear(context: Context?) {
        _entries.value = emptyList()
        loaded = true
        context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.remove(KEY_ENTRIES)?.apply()
    }

    /**
     * Builds a compact prompt block injected into Gemini Live, Custom Provider, and Offline LLM
     * system instructions so the model always knows what it has already done.
     */
    fun buildPromptSummary(context: Context? = null, maxEntries: Int = 18): String {
        val list = current(context)
        if (list.isEmpty()) return ""
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val recent = list.takeLast(maxEntries.coerceIn(4, 30))
        val lines = recent.joinToString("\n") { e ->
            val time = fmt.format(Date(e.timestampMs))
            when (e.kind) {
                "USER" -> "          * [$time] User: \"${e.detail}\""
                "ASSISTANT" -> "          * [$time] You replied: \"${e.detail}\""
                else -> "          * [$time] Action ${e.label}(${e.detail}) -> ${e.status}"
            }
        }
        return """
        RECENT ACTION JOURNAL (DO NOT FORGET WHAT YOU ALREADY DID):
$lines
          * Use this journal to track completed steps, answer "what did you just do?", and avoid repeating already-succeeded steps.
        """.trimIndent()
    }

    /** Ultra-compact single-line summary for small offline GGUF context windows. */
    fun buildCompactOfflineSummary(maxEntries: Int = 6): String {
        val recent = _entries.value.takeLast(maxEntries)
        if (recent.isEmpty()) return ""
        return "Recent history: " + recent.joinToString(" | ") { e ->
            when (e.kind) {
                "USER" -> "U:${e.detail.take(40)}"
                "ASSISTANT" -> "A:${e.detail.take(40)}"
                else -> "${e.label}(${e.detail.take(28)})=${e.status}"
            }
        }
    }

    @Synchronized
    private fun append(context: Context?, entry: JournalEntry) {
        val next = (_entries.value + entry).takeLast(MAX_ENTRIES)
        _entries.value = next
        loaded = true
        if (context != null) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_ENTRIES, encode(next)).apply()
        }
    }

    private fun encode(list: List<JournalEntry>): String {
        val arr = JSONArray()
        for (e in list) {
            arr.put(
                JSONObject()
                    .put("ts", e.timestampMs)
                    .put("kind", e.kind)
                    .put("label", e.label)
                    .put("detail", e.detail)
                    .put("status", e.status)
            )
        }
        return arr.toString()
    }

    private fun decode(raw: String?): List<JournalEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val kind = obj.optString("kind").ifBlank { continue }
                    add(
                        JournalEntry(
                            timestampMs = obj.optLong("ts", 0L),
                            kind = kind,
                            label = obj.optString("label"),
                            detail = obj.optString("detail"),
                            status = obj.optString("status", "OK"),
                        )
                    )
                }
            }.takeLast(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }
}
