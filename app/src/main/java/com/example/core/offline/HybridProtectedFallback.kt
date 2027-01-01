package com.example.core.offline

import android.content.Context
import com.example.core.protocol.PhoneControl
import com.example.core.safety.ScreenPrivacyGuard

/**
 * Hybrid privacy router: when a cloud session hits a protected screen
 * (password, OTP, banking/wallet/authenticator app, or sensitive credentials),
 * route the task strictly to the downloaded on-device offline model instead
 * of sending screen data to a cloud provider.
 */
object HybridProtectedFallback {

    fun activeOfflineSpec(context: Context): OfflineModelSpec? {
        val settings = OfflineModeStore.current(context)
        val modelId = settings.selectedModelId
            ?: OfflineModelCatalog.downloadedModelIds(context).firstOrNull()
        return OfflineModelCatalog.findSpec(modelId, settings.hfMetadataOverrides)
    }

    fun isAvailable(context: Context): Boolean {
        if (!OfflineModeStore.current(context).hybridProtectedFallback) return false
        return activeOfflineSpec(context) != null
    }

    /**
     * Checks the current screen locally without sending any image/data to the cloud.
     * Returns the privacy block reason when protected, or null if safe for cloud.
     */
    suspend fun currentScreenBlockReason(phone: PhoneControl): String? = runCatching {
        val raw = phone.observe(includeImage = false)
        ScreenPrivacyGuard.sanitizeObservation(raw, allowSensitiveApproved = false).privacyBlockedReason
    }.getOrNull()

    suspend fun runProtectedTask(
        context: Context,
        phone: PhoneControl,
        llmEngine: OfflineLlmEngine,
        instruction: String,
        privacyReason: String,
        confirmAction: suspend (String) -> Boolean,
        onSpeak: (String) -> Unit,
        onCaption: (String) -> Unit,
        onStatus: (String, String) -> Unit,
        onPartialCaption: (String) -> Unit = onCaption,
    ): Boolean {
        val spec = activeOfflineSpec(context)
        val hasRule = OfflineFixedRuleParser.parse(instruction) != null
        if (spec == null && !hasRule) return false

        val label = spec?.shortName ?: "Offline Rules"
        OfflineActionLogStore.append(
            context = context,
            source = "HYBRID",
            action = "Protected screen ($privacyReason) → $label offline",
            outcome = "OK",
        )
        onStatus(
            "Protected screen (Offline)",
            "$label · Local secure mode",
        )
        onCaption("Protected screen detected — handling locally with $label for security.")

        val controller = OfflineAgentController(
            context = context,
            phone = phone,
            llmEngine = llmEngine,
            confirmAction = confirmAction,
            onSpeak = onSpeak,
            onCaption = onCaption,
            onStatus = onStatus,
            onPartialCaption = onPartialCaption,
        )
        controller.handleUtterance(instruction)
        return true
    }
}
