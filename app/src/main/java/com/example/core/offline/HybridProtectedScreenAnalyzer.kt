package com.example.core.offline

import android.content.Context
import com.example.core.protocol.Observation

/**
 * Coordinates hybrid Online + Offline privacy-protected screen handling:
 * - When enabled AND a local offline model is downloaded/selected, the local on-device model
 *   can inspect sanitized accessibility elements of a protected screen without ever uploading
 *   screenshots or sensitive values to the cloud.
 * - When enabled without a downloaded/selected model (or when disabled), callers must keep
 *   the glassy privacy overlay visible and never leak protected screen content online.
 */
object HybridProtectedScreenAnalyzer {

    enum class Status {
        DISABLED,
        READY,
        MODEL_MISSING,
    }

    fun status(context: Context): Status {
        val settings = OfflineModeStore.current(context)
        if (!settings.useOfflineForProtectedScreens) return Status.DISABLED
        val activeId = settings.selectedModelId
            ?: OfflineModelCatalog.downloadedModelIds(context).firstOrNull()
        val downloaded = activeId != null && OfflineModelCatalog.isModelDownloaded(context, activeId)
        return if (downloaded) Status.READY else Status.MODEL_MISSING
    }

    fun isHybridReady(context: Context): Boolean = status(context) == Status.READY

    fun activeModelLabel(context: Context): String? {
        val settings = OfflineModeStore.current(context)
        val activeId = settings.selectedModelId
            ?: OfflineModelCatalog.downloadedModelIds(context).firstOrNull()
            ?: return null
        return if (OfflineModelCatalog.isModelDownloaded(context, activeId)) {
            OfflineModelCatalog.findSpec(activeId)?.shortName ?: activeId
        } else {
            null
        }
    }

    /**
     * Runs strictly on-device using [OfflineLlmEngine] to decide a safe next action on a
     * privacy-protected screen (e.g. tap/scroll) without forwarding content to any cloud AI.
     */
    suspend fun analyzeForSafeClick(
        context: Context,
        goal: String,
        observation: Observation,
    ): OfflineActionCommand? {
        if (!isHybridReady(context)) return null
        val settings = OfflineModeStore.current(context)
        val activeId = settings.selectedModelId
            ?: OfflineModelCatalog.downloadedModelIds(context).firstOrNull()
            ?: return null
        val modelSpec = OfflineModelCatalog.findSpec(activeId) ?: return null
        val sanitizedLines = OfflineSafetyGuard.sanitizeScreenText(observation.elements)
        if (sanitizedLines.isEmpty()) return null
        val validIndices = observation.elements.map { it.index }.toSet()

        val systemPrompt = "You run privately on-device for a privacy-protected screen. " +
            "Pick ONE safe action in JSON only: {\"action\":\"tap\",\"element\":N} " +
            "or {\"action\":\"scroll\",\"direction\":\"down\"} " +
            "or {\"action\":\"reply\",\"text\":\"...\"}."
        val userPrompt = buildString {
            appendLine("User goal: $goal")
            appendLine("Visible controls:")
            sanitizedLines.take(25).forEach { line -> appendLine(line) }
        }

        val engine = OfflineLlmEngine(context)
        return try {
            val response = engine.generate(
                modelSpec = modelSpec,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 96,
            )
            when (val parsed = OfflineJsonActionParser.parse(response.text, validIndices)) {
                is JsonActionParseResult.Valid -> {
                    OfflineActionLogStore.append(
                        context = context,
                        source = "Hybrid Protected",
                        action = parsed.command.toString().take(80),
                        outcome = "On-device",
                    )
                    parsed.command
                }
                is JsonActionParseResult.Rejected -> null
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { engine.unload() }
        }
    }
}
