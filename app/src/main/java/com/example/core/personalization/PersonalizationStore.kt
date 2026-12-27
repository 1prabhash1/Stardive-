package com.example.core.personalization

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class PersonalCategory(val wire: String, val label: String) {
    IDENTITY("identity", "Identity"),
    CONTACT("contact", "Contact"),
    PREFERENCE("preference", "Preference"),
    OTHER("other", "Other");

    companion object {
        fun fromWire(raw: String?): PersonalCategory =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: OTHER
    }
}

data class PersonalInfoItem(
    val id: String,
    val label: String,
    val value: String,
    val category: PersonalCategory = PersonalCategory.OTHER,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class PersonalizationConfig(
    val enabled: Boolean = false,
    val items: List<PersonalInfoItem> = emptyList(),
)

/**
 * Strictly local on-device store for user personalization details (name, preferences,
 * contact info, etc.).
 *
 * When enabled, saved details are passed to the AI with a strict ASK-BEFORE-USING
 * rule so the assistant always asks the user for permission before filling, sending,
 * or relying on any saved personal detail. When disabled, nothing is shared with the AI.
 */
object PersonalizationStore {

    private const val PREFS_NAME = "stardive_personalization"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ITEMS = "items"
    const val MAX_ITEMS = 40
    const val MAX_LABEL_LEN = 48
    const val MAX_VALUE_LEN = 200

    val SUGGESTED_LABELS = listOf(
        "Name" to PersonalCategory.IDENTITY,
        "Nickname" to PersonalCategory.IDENTITY,
        "Email" to PersonalCategory.CONTACT,
        "Phone" to PersonalCategory.CONTACT,
        "City" to PersonalCategory.CONTACT,
        "Address" to PersonalCategory.CONTACT,
        "Birthday" to PersonalCategory.IDENTITY,
        "Language" to PersonalCategory.PREFERENCE,
        "Timezone" to PersonalCategory.PREFERENCE,
        "Tone" to PersonalCategory.PREFERENCE,
    )

    private val _state = MutableStateFlow(PersonalizationConfig())
    val state: StateFlow<PersonalizationConfig> = _state.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun load(context: Context): PersonalizationConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cfg = PersonalizationConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            items = readItems(prefs.getString(KEY_ITEMS, null)),
        )
        loadedFromDisk = true
        _state.value = cfg
        return cfg
    }

    fun current(context: Context): PersonalizationConfig =
        if (loadedFromDisk) _state.value else load(context)

    fun setEnabled(context: Context, enabled: Boolean): PersonalizationConfig {
        val next = current(context).copy(enabled = enabled)
        save(context, next)
        return next
    }

    fun addItem(
        context: Context,
        label: String,
        value: String,
        category: PersonalCategory = PersonalCategory.OTHER,
    ): PersonalizationConfig {
        val cleanLabel = label.trim().take(MAX_LABEL_LEN)
        val cleanValue = value.trim().take(MAX_VALUE_LEN)
        if (cleanLabel.isEmpty() || cleanValue.isEmpty()) return current(context)
        val cur = current(context)
        val existingIdx = cur.items.indexOfFirst { it.label.equals(cleanLabel, ignoreCase = true) }
        val now = System.currentTimeMillis()
        val updatedItems = if (existingIdx >= 0) {
            cur.items.toMutableList().apply {
                this[existingIdx] = this[existingIdx].copy(
                    label = cleanLabel,
                    value = cleanValue,
                    category = category,
                    updatedAtMs = now,
                )
            }
        } else {
            val newItem = PersonalInfoItem(
                id = UUID.randomUUID().toString().take(12),
                label = cleanLabel,
                value = cleanValue,
                category = category,
                updatedAtMs = now,
            )
            (listOf(newItem) + cur.items).take(MAX_ITEMS)
        }
        val next = cur.copy(items = updatedItems)
        save(context, next)
        return next
    }

    fun updateItem(
        context: Context,
        id: String,
        label: String,
        value: String,
        category: PersonalCategory,
    ): PersonalizationConfig {
        val cleanLabel = label.trim().take(MAX_LABEL_LEN)
        val cleanValue = value.trim().take(MAX_VALUE_LEN)
        if (cleanLabel.isEmpty() || cleanValue.isEmpty()) return current(context)
        val cur = current(context)
        val now = System.currentTimeMillis()
        val updatedItems = cur.items.map { item ->
            if (item.id == id) {
                item.copy(
                    label = cleanLabel,
                    value = cleanValue,
                    category = category,
                    updatedAtMs = now,
                )
            } else {
                item
            }
        }
        val next = cur.copy(items = updatedItems)
        save(context, next)
        return next
    }

    fun deleteItem(context: Context, id: String): PersonalizationConfig {
        val cur = current(context)
        val next = cur.copy(items = cur.items.filterNot { it.id == id })
        save(context, next)
        return next
    }

    fun clearAll(context: Context): PersonalizationConfig {
        val next = current(context).copy(items = emptyList())
        save(context, next)
        return next
    }

    /**
     * Builds the system-prompt block injected into the AI session when Personalization is ON.
     * Strictly enforces asking the user for permission BEFORE using any saved detail.
     */
    fun buildPromptGuidance(cfg: PersonalizationConfig): String {
        if (!cfg.enabled || cfg.items.isEmpty()) return ""
        val lines = cfg.items.joinToString("\n") { item ->
            "          * [${item.category.label}] ${item.label}: ${item.value}"
        }
        return """
        PERSONALIZATION (SAVED USER DETAILS — ALWAYS ASK BEFORE USING):
          * The user has enabled Personalization with the details below for future tasks:
$lines
          * MANDATORY CONSENT RULE: Before using, typing, filling into any form, sending in a message, or relying on ANY saved personal detail above, ALWAYS ASK the user first for explicit permission (for example: "May I use your saved Email (${cfg.items.firstOrNull { it.label.equals("Email", ignoreCase = true) }?.value ?: "from your profile"}) for this?"). Wait for an explicit yes before proceeding.
          * If the user corrects a saved detail (e.g. "my name is wrong" or "update my city"), acknowledge the correction and remind them they can update or delete it under Settings → Personalization.
        """.trimIndent()
    }

    private fun save(context: Context, cfg: PersonalizationConfig) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, cfg.enabled)
            .putString(KEY_ITEMS, writeItems(cfg.items))
            .apply()
        loadedFromDisk = true
        _state.value = cfg
    }

    private fun writeItems(items: List<PersonalInfoItem>): String {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("label", item.label)
                    .put("value", item.value)
                    .put("category", item.category.wire)
                    .put("updatedAtMs", item.updatedAtMs),
            )
        }
        return arr.toString()
    }

    private fun readItems(raw: String?): List<PersonalInfoItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList<PersonalInfoItem> {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().ifEmpty { continue }
                    val label = obj.optString("label").trim().ifEmpty { continue }
                    val value = obj.optString("value").trim().ifEmpty { continue }
                    add(
                        PersonalInfoItem(
                            id = id,
                            label = label,
                            value = value,
                            category = PersonalCategory.fromWire(obj.optString("category")),
                            updatedAtMs = obj.optLong("updatedAtMs", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
