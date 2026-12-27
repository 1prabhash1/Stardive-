package com.example.core.protocol

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.example.core.safety.ScreenPrivacyGuard
import com.example.service.MediaProjectionCaptureService
import com.example.service.StardiveAccessibilityService
import java.io.File

/**
 * Shares a sanitized screenshot image with the next untried installed external AI assistant
 * (Gemini, ChatGPT, Claude, Perplexity, Copilot, Grok) via standard Android ACTION_SEND
 * image/jpeg + a brief plain question that always includes the active website URL when present.
 *
 * If no extra installed AI assistant remains, falls back to opening a web AI in Chrome with the
 * prompt + URL copied (and pre-filled when supported).
 *
 * Strictly enforces ScreenPrivacyGuard: refuses to capture or share on password/banking/OTP screens.
 */
object ExternalAiScreenshotSharer {
    private const val TAG = "ExternalAiShotSharer"
    private const val CACHE_SUBDIR = "share_cache"
    private const val SHOT_FILE_NAME = "stardive_help_screen.jpg"

    data class ShareOutcome(
        val launched: Boolean,
        val agentName: String,
        val message: String,
        val sourceUrl: String? = null,
        val usedWebFallback: Boolean = false,
        val triedAgents: List<String> = emptyList(),
        val nextAgentLabel: String = "",
        val nextAgentIsWeb: Boolean = false,
    )

    suspend fun shareCurrentScreenForHelp(
        context: Context,
        plainQuestion: String,
        preferredAgent: String = "auto",
        explicitUrl: String? = null,
        tryNext: Boolean = false,
        excludedAgents: Set<String> = emptySet(),
    ): ShareOutcome {
        val activeState = ExternalAiBridge.activeHelpSession.value
        val mergedExcluded = buildSet {
            addAll(excludedAgents)
            if (tryNext && activeState != null) {
                addAll(activeState.triedAgents)
            }
        }
        val priorTried = if (tryNext && activeState != null) activeState.triedAgents else excludedAgents.toList()

        val cachedBytes = if (tryNext && activeState?.usedScreenshot == true) {
            readTempScreenshotBytes(context)
        } else {
            null
        }

        val accessibility = StardiveAccessibilityService.instance.value
        val obs = if (cachedBytes == null) {
            accessibility?.observe(includeImage = true)
        } else {
            null
        }
        val privacyBlock = obs?.privacyBlockedReason
            ?: obs?.let { ScreenPrivacyGuard.blockReason(it.appPackage, it.elements) }
        if (privacyBlock != null) {
            return ShareOutcome(
                launched = false,
                agentName = "",
                message = "Screenshot share blocked for privacy: $privacyBlock",
                triedAgents = priorTried,
            )
        }

        val resolvedUrl = ExternalAiBridge.normalizeWebsiteUrl(explicitUrl)
            ?: ExternalAiBridge.extractVisibleUrl(obs)
            ?: if (tryNext) activeState?.sourceUrl else null

        val effectiveQuestion = plainQuestion.trim()
            .ifBlank { if (tryNext) activeState?.question.orEmpty() else "" }
        val fullPrompt = ExternalAiBridge.composeHelpPrompt(effectiveQuestion, resolvedUrl)

        val installed = ExternalAiBridge.discoverInstalled(context.packageManager)
        val (targetName, isWebFallback) = ExternalAiBridge.resolveTargetAgent(
            preferredRaw = preferredAgent,
            installed = installed,
            excluded = mergedExcluded,
        )
        val targetPackage = if (!isWebFallback) {
            ExternalAiBridge.knownAgents.firstOrNull {
                it.displayName.equals(targetName, ignoreCase = true)
            }?.packageNames?.firstOrNull { pkg ->
                runCatching { context.packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
            }
        } else null

        // When no extra installed AI app is available, fall back directly to Web AI in Chrome.
        if (targetPackage == null && (isWebFallback || tryNext)) {
            val webOutcome = openWebAiFallback(
                context = context,
                agentName = targetName,
                prompt = fullPrompt,
                sourceUrl = resolvedUrl,
                usedScreenshot = cachedBytes != null || activeState?.usedScreenshot == true,
                installed = installed,
                priorTried = priorTried,
                baseQuestion = effectiveQuestion,
            )
            return webOutcome
        }

        val jpegBytes = cachedBytes
            ?: obs?.jpegBytes
            ?: MediaProjectionCaptureService.captureJpeg()
            ?: return ShareOutcome(
                launched = false,
                agentName = "",
                message = "Could not capture a screen picture right now (enable Accessibility or Screen Capture fallback).",
                sourceUrl = resolvedUrl,
                triedAgents = priorTried,
            )

        val uri = writeTempScreenshotUri(context, jpegBytes)
            ?: return ShareOutcome(
                launched = false,
                agentName = targetName,
                message = "Could not prepare temporary screenshot file.",
                sourceUrl = resolvedUrl,
                triedAgents = priorTried,
            )

        return try {
            val sendIntent = buildImageShareIntent(
                uri = uri,
                plainQuestion = fullPrompt,
                targetPackage = targetPackage,
            )
            val launchIntent = if (targetPackage != null) {
                sendIntent
            } else {
                Intent.createChooser(sendIntent, "Ask another AI with this screen")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(launchIntent)
            val usedAgent = if (targetPackage != null) targetName else "Share menu"
            val updatedState = ExternalAiBridge.recordAttempt(
                question = effectiveQuestion.ifBlank { fullPrompt },
                sourceUrl = resolvedUrl,
                agentName = usedAgent,
                usedWeb = false,
                usedScreenshot = true,
                installed = installed,
                priorTried = priorTried,
            )
            val urlNote = if (resolvedUrl != null) " (including URL: $resolvedUrl)" else ""
            ShareOutcome(
                launched = true,
                agentName = usedAgent,
                message = "Shared screen picture with $usedAgent$urlNote for help.",
                sourceUrl = updatedState.sourceUrl,
                usedWebFallback = false,
                triedAgents = updatedState.triedAgents,
                nextAgentLabel = updatedState.nextAgentLabel,
                nextAgentIsWeb = updatedState.nextAgentIsWeb,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed sharing screenshot to $targetName", e)
            // If launching the native AI app fails, try the web AI fallback right away.
            if (tryNext) {
                openWebAiFallback(
                    context = context,
                    agentName = targetName,
                    prompt = fullPrompt,
                    sourceUrl = resolvedUrl,
                    usedScreenshot = true,
                    installed = installed,
                    priorTried = priorTried + targetName,
                    baseQuestion = effectiveQuestion,
                )
            } else {
                ShareOutcome(
                    launched = false,
                    agentName = targetName,
                    message = "Could not open $targetName: ${e.localizedMessage ?: "no compatible app"}",
                    sourceUrl = resolvedUrl,
                    triedAgents = priorTried,
                )
            }
        }
    }

    /** Retries the active external AI help request using the next untried installed AI, or Web AI if none remain. */
    suspend fun retryWithNextAvailableAi(context: Context): ShareOutcome {
        val state = ExternalAiBridge.activeHelpSession.value
            ?: return ShareOutcome(
                launched = false,
                agentName = "",
                message = "No active external AI request to retry.",
            )
        return shareCurrentScreenForHelp(
            context = context,
            plainQuestion = state.question,
            preferredAgent = "auto",
            explicitUrl = state.sourceUrl,
            tryNext = true,
            excludedAgents = state.triedAgents.toSet(),
        )
    }

    /**
     * Opens the specific alternate assistant chosen by the user from the open selector
     * (installed native app when available, or Chrome Web AI fallback with prompt + URL).
     */
    suspend fun openWithChosenAgent(context: Context, agentName: String): ShareOutcome {
        val state = ExternalAiBridge.activeHelpSession.value
            ?: return ShareOutcome(
                launched = false,
                agentName = agentName,
                message = "No active request to send to $agentName.",
            )
        if (state.usedScreenshot) {
            return shareCurrentScreenForHelp(
                context = context,
                plainQuestion = state.question,
                preferredAgent = agentName,
                explicitUrl = state.sourceUrl,
                tryNext = false,
                excludedAgents = emptySet(),
            )
        }
        val installed = ExternalAiBridge.discoverInstalled(context.packageManager)
        val (resolvedName, isWebFallback) = ExternalAiBridge.resolveTargetAgent(
            preferredRaw = agentName,
            installed = installed,
            excluded = emptySet(),
        )
        val fullPrompt = ExternalAiBridge.composeHelpPrompt(state.question, state.sourceUrl)
        if (isWebFallback) {
            return openWebAiFallback(
                context = context,
                agentName = resolvedName,
                prompt = fullPrompt,
                sourceUrl = state.sourceUrl,
                usedScreenshot = false,
                installed = installed,
                priorTried = state.triedAgents,
                baseQuestion = state.question,
            )
        }

        val targetPackage = ExternalAiBridge.knownAgents.firstOrNull {
            it.displayName.equals(resolvedName, ignoreCase = true)
        }?.packageNames?.firstOrNull { pkg ->
            runCatching { context.packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
        } ?: return openWebAiFallback(
            context = context,
            agentName = resolvedName,
            prompt = fullPrompt,
            sourceUrl = state.sourceUrl,
            usedScreenshot = false,
            installed = installed,
            priorTried = state.triedAgents,
            baseQuestion = state.question,
        )

        if (ClipboardAccess.isEnabled(context)) {
            runCatching {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Stardive AI Prompt", fullPrompt))
            }
        }

        val textShareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, fullPrompt)
            setPackage(targetPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchIntent = if (textShareIntent.resolveActivity(context.packageManager) != null) {
            textShareIntent
        } else {
            context.packageManager.getLaunchIntentForPackage(targetPackage)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?: return openWebAiFallback(
                    context = context,
                    agentName = resolvedName,
                    prompt = fullPrompt,
                    sourceUrl = state.sourceUrl,
                    usedScreenshot = false,
                    installed = installed,
                    priorTried = state.triedAgents,
                    baseQuestion = state.question,
                )
        }

        return runCatching {
            context.startActivity(launchIntent)
            val updatedState = ExternalAiBridge.recordAttempt(
                question = state.question,
                sourceUrl = state.sourceUrl,
                agentName = resolvedName,
                usedWeb = false,
                usedScreenshot = false,
                installed = installed,
                priorTried = state.triedAgents,
            )
            ShareOutcome(
                launched = true,
                agentName = resolvedName,
                message = "Opened $resolvedName${if (state.sourceUrl != null) " with URL ${state.sourceUrl}" else ""}.",
                sourceUrl = updatedState.sourceUrl,
                usedWebFallback = false,
                triedAgents = updatedState.triedAgents,
                nextAgentLabel = updatedState.nextAgentLabel,
                nextAgentIsWeb = updatedState.nextAgentIsWeb,
            )
        }.getOrElse {
            openWebAiFallback(
                context = context,
                agentName = resolvedName,
                prompt = fullPrompt,
                sourceUrl = state.sourceUrl,
                usedScreenshot = false,
                installed = installed,
                priorTried = state.triedAgents,
                baseQuestion = state.question,
            )
        }
    }

    fun openWebAiFallback(
        context: Context,
        agentName: String,
        prompt: String,
        sourceUrl: String?,
        usedScreenshot: Boolean,
        installed: List<String>,
        priorTried: List<String>,
        baseQuestion: String = prompt,
    ): ShareOutcome {
        val webUrl = AppWebFallback.sanitizeHttpsUrl(ExternalAiBridge.webAiUrlFor(agentName, prompt))
            ?: "https://chatgpt.com/"
        val normalizedLabel = if (agentName.endsWith("Web", ignoreCase = true)) agentName else "$agentName Web"

        // Copy the full prompt (with Website URL) when Clipboard Access is enabled in Settings.
        val copiedToClipboard = if (ClipboardAccess.isEnabled(context)) {
            runCatching {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Stardive AI Prompt", prompt))
                clipboard != null
            }.getOrDefault(false)
        } else {
            false
        }

        val uri = Uri.parse(webUrl)
        val launched = runCatching {
            val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.android.chrome")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (chromeIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(chromeIntent)
            } else {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            true
        }.getOrElse { e ->
            Log.w(TAG, "Failed opening web AI fallback $webUrl", e)
            false
        }

        if (!launched) {
            return ShareOutcome(
                launched = false,
                agentName = normalizedLabel,
                message = "Could not open $normalizedLabel in browser.",
                sourceUrl = sourceUrl,
                usedWebFallback = true,
                triedAgents = priorTried,
            )
        }

        val updatedState = ExternalAiBridge.recordAttempt(
            question = baseQuestion,
            sourceUrl = sourceUrl,
            agentName = normalizedLabel,
            usedWeb = true,
            usedScreenshot = usedScreenshot,
            installed = installed,
            priorTried = priorTried,
        )
        val urlNote = if (sourceUrl != null) " with URL $sourceUrl" else ""
        val clipboardNote = if (copiedToClipboard) {
            "and copied the prompt to clipboard."
        } else {
            "(clipboard access is turned off in Settings)."
        }
        return ShareOutcome(
            launched = true,
            agentName = normalizedLabel,
            message = "No extra AI app available — opened $normalizedLabel$urlNote $clipboardNote",
            sourceUrl = updatedState.sourceUrl,
            usedWebFallback = true,
            triedAgents = updatedState.triedAgents,
            nextAgentLabel = updatedState.nextAgentLabel,
            nextAgentIsWeb = updatedState.nextAgentIsWeb,
        )
    }

    internal fun buildImageShareIntent(
        uri: Uri,
        plainQuestion: String,
        targetPackage: String?,
    ): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, plainQuestion)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (!targetPackage.isNullOrBlank()) {
            setPackage(targetPackage)
        }
    }

    private fun readTempScreenshotBytes(context: Context): ByteArray? = runCatching {
        val file = File(File(context.cacheDir, CACHE_SUBDIR), SHOT_FILE_NAME)
        if (file.exists() && file.length() > 0L) file.readBytes() else null
    }.getOrNull()

    private fun writeTempScreenshotUri(context: Context, jpegBytes: ByteArray): Uri? = runCatching {
        val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        // Keep only the latest screenshot so cache stays minimal.
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val file = File(dir, SHOT_FILE_NAME)
        file.outputStream().use { it.write(jpegBytes) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()

    fun cleanupTempScreenshot(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, CACHE_SUBDIR)
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }
}
