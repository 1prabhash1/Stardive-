package com.example.data

import android.content.Context
import com.example.core.live.GeminiModelCatalog
import com.example.core.live.GeminiModelCategory
import com.example.core.live.GeminiModelOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class FetchedModelOption(
    val id: String,
    val displayName: String,
    val provider: String,
)

/**
 * Persists models fetched during Gemini / OpenRouter API key setup AND the subset
 * verified as **working** when checked with the user's API key.
 *
 * [capabilityModels] (used by Model Specification) strictly emits verified working
 * models across Gemini Live, Gemini Static, and OpenRouter — never hardcoded presets
 * or unchecked fetched entries.
 */
object FetchedModelsStore {

    private const val PREFS_NAME = "stardive_fetched_models"
    private const val KEY_GEMINI_LIVE = "gemini_live"
    private const val KEY_GEMINI_STATIC = "gemini_static"
    private const val KEY_OPENROUTER = "openrouter"
    private const val KEY_WORKING_GEMINI_LIVE = "working_gemini_live"
    private const val KEY_WORKING_GEMINI_STATIC = "working_gemini_static"
    private const val KEY_WORKING_OPENROUTER = "working_openrouter"

    private val _capabilityModels = MutableStateFlow<List<FetchedModelOption>>(emptyList())
    val capabilityModels: StateFlow<List<FetchedModelOption>> = _capabilityModels.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun load(context: Context): List<FetchedModelOption> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val workingGeminiLive = readList(prefs.getString(KEY_WORKING_GEMINI_LIVE, null))
        val workingGeminiStatic = readList(prefs.getString(KEY_WORKING_GEMINI_STATIC, null))
        val workingOpenRouter = readList(prefs.getString(KEY_WORKING_OPENROUTER, null))
        val combined = mergeCapabilityModels(workingGeminiLive, workingGeminiStatic, workingOpenRouter)
        loadedFromDisk = true
        _capabilityModels.value = combined
        return combined
    }

    fun getCapabilityModels(context: Context): List<FetchedModelOption> {
        return if (loadedFromDisk) _capabilityModels.value else load(context)
    }

    fun getGeminiModels(context: Context, category: GeminiModelCategory): List<GeminiModelOption> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (category == GeminiModelCategory.LIVE) KEY_GEMINI_LIVE else KEY_GEMINI_STATIC
        return readList(prefs.getString(key, null)).map { item ->
            GeminiModelOption(
                id = if (category == GeminiModelCategory.LIVE) GeminiModelCatalog.normalizeResourceId(item.id) else item.id,
                displayName = item.displayName,
                description = "Fetched from Gemini API key",
                category = category,
            )
        }
    }

    fun getWorkingIds(context: Context, provider: String): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val out = LinkedHashSet<String>()
        if (provider.equals("Gemini", ignoreCase = true)) {
            readList(prefs.getString(KEY_WORKING_GEMINI_LIVE, null)).forEach { out.add(it.id) }
            readList(prefs.getString(KEY_WORKING_GEMINI_STATIC, null)).forEach { out.add(it.id) }
            return out
        }
        val key = workingKeyFor(provider) ?: return emptySet()
        return readList(prefs.getString(key, null)).mapTo(out) { it.id }
    }

    fun saveGeminiModels(
        context: Context,
        category: GeminiModelCategory,
        models: List<GeminiModelOption>,
    ) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (category == GeminiModelCategory.LIVE) KEY_GEMINI_LIVE else KEY_GEMINI_STATIC
        val entries = models.distinctBy { it.bareId }.map { opt ->
            FetchedModelOption(
                id = opt.bareId,
                displayName = opt.displayName,
                provider = if (category == GeminiModelCategory.LIVE) "Gemini Live" else "Gemini",
            )
        }
        prefs.edit().putString(key, writeList(entries)).apply()
    }

    fun saveOpenRouterModels(context: Context, models: List<CatalogModel>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val entries = models.distinctBy { it.id }.map { model ->
            FetchedModelOption(
                id = model.id,
                displayName = model.name,
                provider = "OpenRouter",
            )
        }
        prefs.edit().putString(KEY_OPENROUTER, writeList(entries)).apply()
    }

    fun recordWorkingModel(context: Context, model: FetchedModelOption) {
        val key = workingKeyFor(model.provider) ?: return
        val cleanId = model.id.trim()
        if (cleanId.isEmpty()) return
        val normalized = model.copy(
            id = cleanId,
            displayName = model.displayName.trim().ifEmpty { cleanId },
        )
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = readList(prefs.getString(key, null)).toMutableList()
        val idx = existing.indexOfFirst { it.id == cleanId }
        if (idx >= 0) {
            existing[idx] = normalized
        } else {
            existing.add(normalized)
        }
        prefs.edit().putString(key, writeList(existing)).apply()
        load(context)
    }

    fun removeWorkingModel(context: Context, provider: String, modelId: String) {
        val key = workingKeyFor(provider) ?: return
        val cleanId = modelId.trim()
        if (cleanId.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = readList(prefs.getString(key, null))
        val updated = existing.filterNot { it.id == cleanId }
        if (updated.size != existing.size) {
            prefs.edit().putString(key, writeList(updated)).apply()
            load(context)
        }
    }

    fun clearProvider(context: Context, provider: KeyProvider) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        when (provider) {
            KeyProvider.GEMINI -> {
                editor.remove(KEY_GEMINI_LIVE)
                editor.remove(KEY_GEMINI_STATIC)
                editor.remove(KEY_WORKING_GEMINI_LIVE)
                editor.remove(KEY_WORKING_GEMINI_STATIC)
            }
            KeyProvider.OPEN_ROUTER -> {
                editor.remove(KEY_OPENROUTER)
                editor.remove(KEY_WORKING_OPENROUTER)
            }
            KeyProvider.SONIOX,
            KeyProvider.ELEVENLABS,
            KeyProvider.GOOGLE_CLOUD_TTS,
            KeyProvider.MURF_AI -> return
        }
        editor.apply()
        load(context)
    }

    private fun workingKeyFor(provider: String): String? = when {
        provider.equals("Gemini Live", ignoreCase = true) -> KEY_WORKING_GEMINI_LIVE
        provider.equals("Gemini", ignoreCase = true) ||
            provider.equals("Gemini Static", ignoreCase = true) -> KEY_WORKING_GEMINI_STATIC
        provider.equals("OpenRouter", ignoreCase = true) -> KEY_WORKING_OPENROUTER
        else -> null
    }

    private fun mergeCapabilityModels(
        geminiLive: List<FetchedModelOption>,
        geminiStatic: List<FetchedModelOption>,
        openRouter: List<FetchedModelOption>,
    ): List<FetchedModelOption> {
        val map = LinkedHashMap<String, FetchedModelOption>()
        geminiLive.forEach { if (it.id.isNotBlank()) map[it.id] = it }
        geminiStatic.forEach { if (it.id.isNotBlank()) map.putIfAbsent(it.id, it) }
        openRouter.forEach { if (it.id.isNotBlank()) map.putIfAbsent(it.id, it) }
        return map.values.toList()
    }

    private fun writeList(list: List<FetchedModelOption>): String {
        val arr = JSONArray()
        for (item in list.take(500)) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.displayName)
                    .put("provider", item.provider),
            )
        }
        return arr.toString()
    }

    private fun readList(raw: String?): List<FetchedModelOption> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val name = obj.optString("name").trim().ifEmpty { id }
                    val provider = obj.optString("provider").trim().ifEmpty { "API" }
                    add(FetchedModelOption(id = id, displayName = name, provider = provider))
                }
            }
        }.getOrDefault(emptyList())
    }
}
