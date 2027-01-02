package com.example.core.execution.longtask

import android.content.Context
import com.example.core.execution.ExecutionTaskStatus
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists reading progress so paused, interrupted, or restarted long reading tasks
 * resume reliably from the last completed chunk instead of restarting from the beginning.
 */
class ReadingProgressManager(
    context: Context? = null,
) {
    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val inMemory = HashMap<String, ReadingProgress>()

    @Synchronized
    fun save(progress: ReadingProgress) {
        val stamped = progress.copy(updatedAtMs = System.currentTimeMillis())
        inMemory[stamped.documentId] = stamped
        prefs?.edit()?.putString(keyFor(stamped.documentId), encode(stamped))?.apply()
    }

    @Synchronized
    fun load(documentId: String): ReadingProgress? {
        inMemory[documentId]?.let { return it }
        val raw = prefs?.getString(keyFor(documentId), null) ?: return null
        val decoded = decode(raw) ?: return null
        inMemory[documentId] = decoded
        return decoded
    }

    @Synchronized
    fun clear(documentId: String) {
        inMemory.remove(documentId)
        prefs?.edit()?.remove(keyFor(documentId))?.apply()
    }

    private fun keyFor(docId: String): String = "doc_${docId.hashCode()}"

    private fun encode(p: ReadingProgress): String = JSONObject()
        .put("documentId", p.documentId)
        .put("title", p.title)
        .put("totalChunks", p.totalChunks)
        .put("currentChapter", p.currentChapter)
        .put("currentSection", p.currentSection)
        .put("currentChunkId", p.currentChunkId)
        .put("currentSequenceNumber", p.currentSequenceNumber)
        .put("currentCharOffset", p.currentCharOffset)
        .put("completedChunkIds", JSONArray(p.completedChunkIds))
        .put("pendingChunkIds", JSONArray(p.pendingChunkIds))
        .put("failedChunkIds", JSONArray(p.failedChunkIds))
        .put("playbackState", p.playbackState.name)
        .put("lastCompletedChunkId", p.lastCompletedChunkId)
        .put("lastCompletedSequenceNumber", p.lastCompletedSequenceNumber)
        .put("lastCompletedCharOffset", p.lastCompletedCharOffset)
        .put("updatedAtMs", p.updatedAtMs)
        .toString()

    private fun decode(raw: String): ReadingProgress? = runCatching {
        val obj = JSONObject(raw)
        ReadingProgress(
            documentId = obj.getString("documentId"),
            title = obj.optString("title"),
            totalChunks = obj.optInt("totalChunks", 0),
            currentChapter = obj.optString("currentChapter"),
            currentSection = obj.optString("currentSection"),
            currentChunkId = obj.optString("currentChunkId"),
            currentSequenceNumber = obj.optInt("currentSequenceNumber", 0),
            currentCharOffset = obj.optInt("currentCharOffset", 0),
            completedChunkIds = obj.optJSONArray("completedChunkIds").toStringList(),
            pendingChunkIds = obj.optJSONArray("pendingChunkIds").toStringList(),
            failedChunkIds = obj.optJSONArray("failedChunkIds").toStringList(),
            playbackState = runCatching {
                ExecutionTaskStatus.valueOf(obj.optString("playbackState", ExecutionTaskStatus.PAUSED.name))
            }.getOrDefault(ExecutionTaskStatus.PAUSED),
            lastCompletedChunkId = obj.optString("lastCompletedChunkId"),
            lastCompletedSequenceNumber = obj.optInt("lastCompletedSequenceNumber", -1),
            lastCompletedCharOffset = obj.optInt("lastCompletedCharOffset", 0),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
        )
    }.getOrNull()

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val s = optString(i)
                if (s.isNotBlank()) add(s)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "stardive_reading_progress"
    }
}
