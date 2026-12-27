package com.example.core.protocol

import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URLEncoder

/**
 * Discovers and prioritizes other AI assistant apps installed on the user's device
 * (Gemini, ChatGPT, Claude, Perplexity, Copilot, Grok) so Stardive can consult them,
 * include the active website URL when analyzing a web page, and fall back to the next
 * installed AI or web version when a previous response wasn't good enough.
 */
object ExternalAiBridge {

    data class AgentSpec(
        val displayName: String,
        val aliases: List<String>,
        val packageNames: List<String>,
        val webName: String,
        val webUrl: String,
    )

    data class AgentOption(
        val displayName: String,
        val targetLabel: String,
        val isInstalled: Boolean,
        val alreadyTried: Boolean,
    )

    data class HelpAttemptState(
        val question: String,
        val sourceUrl: String? = null,
        val lastAgent: String = "",
        val lastUsedWeb: Boolean = false,
        val usedScreenshot: Boolean = false,
        val triedAgents: List<String> = emptyList(),
        val nextAgentLabel: String = "",
        val nextAgentIsWeb: Boolean = false,
        val choosingOnly: Boolean = false,
        val availableOptions: List<AgentOption> = emptyList(),
    )

    val knownAgents: List<AgentSpec> = listOf(
        AgentSpec(
            displayName = "Gemini",
            aliases = listOf("gemini", "google gemini", "bard"),
            packageNames = listOf("com.google.android.apps.bard"),
            webName = "Gemini Web",
            webUrl = "https://gemini.google.com/app",
        ),
        AgentSpec(
            displayName = "ChatGPT",
            aliases = listOf("chatgpt", "chat gpt", "openai"),
            packageNames = listOf("com.openai.chatgpt"),
            webName = "ChatGPT Web",
            webUrl = "https://chatgpt.com/",
        ),
        AgentSpec(
            displayName = "Claude",
            aliases = listOf("claude", "anthropic"),
            packageNames = listOf("com.anthropic.claude"),
            webName = "Claude Web",
            webUrl = "https://claude.ai/new",
        ),
        AgentSpec(
            displayName = "Perplexity",
            aliases = listOf("perplexity"),
            packageNames = listOf("ai.perplexity.app.android"),
            webName = "Perplexity Web",
            webUrl = "https://www.perplexity.ai/",
        ),
        AgentSpec(
            displayName = "Copilot",
            aliases = listOf("copilot", "microsoft copilot"),
            packageNames = listOf("com.microsoft.copilot"),
            webName = "Copilot Web",
            webUrl = "https://copilot.microsoft.com/",
        ),
        AgentSpec(
            displayName = "Grok",
            aliases = listOf("grok"),
            packageNames = listOf("ai.x.grok"),
            webName = "Grok Web",
            webUrl = "https://grok.com/",
        ),
    )

    private val sensitiveQueryParams = setOf(
        "token", "access_token", "refresh_token", "id_token", "auth", "authorization",
        "code", "key", "api_key", "apikey", "password", "passwd", "pwd", "secret",
        "session", "session_id", "sessionid", "sid", "otp", "pin", "sig", "signature",
    )

    private val urlInTextRegex = Regex(
        """https?://[^\s<>"')\]}]+|(?<![@\w])(?:www\.)?[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+(?::\d{2,5})?(?:/[^\s<>"')\]}]*)?""",
        RegexOption.IGNORE_CASE,
    )

    private val placeholderUrlTokens = listOf(
        "search or type",
        "enter address",
        "enter url",
        "address bar",
        "type web address",
    )

    private val _activeHelpSession = MutableStateFlow<HelpAttemptState?>(null)
    val activeHelpSession: StateFlow<HelpAttemptState?> = _activeHelpSession.asStateFlow()

    @Synchronized
    fun recordAttempt(
        question: String,
        sourceUrl: String?,
        agentName: String,
        usedWeb: Boolean,
        usedScreenshot: Boolean,
        installed: List<String>,
        priorTried: List<String> = emptyList(),
    ): HelpAttemptState {
        val mergedTried = mutableListOf<String>()
        for (item in priorTried) {
            val clean = item.trim()
            if (clean.isNotEmpty() && mergedTried.none { it.equals(clean, ignoreCase = true) }) {
                mergedTried.add(clean)
            }
        }
        val cleanAgent = agentName.trim()
        if (cleanAgent.isNotEmpty() && mergedTried.none { it.equals(cleanAgent, ignoreCase = true) }) {
            mergedTried.add(cleanAgent)
        }
        val (nextName, nextIsWeb) = resolveTargetAgent(
            preferredRaw = "auto",
            installed = installed,
            excluded = mergedTried.toSet(),
        )
        val ytContext = sourceUrl?.contains("youtube", ignoreCase = true) == true ||
            sourceUrl?.contains("youtu.be", ignoreCase = true) == true
        val options = availableAgentOptions(
            installed = installed,
            excluded = mergedTried.toSet(),
            prioritizeYouTubeFriendly = ytContext,
        )
        val state = HelpAttemptState(
            question = question.trim(),
            sourceUrl = normalizeWebsiteUrl(sourceUrl),
            lastAgent = agentName.trim(),
            lastUsedWeb = usedWeb,
            usedScreenshot = usedScreenshot,
            triedAgents = mergedTried,
            nextAgentLabel = nextName,
            nextAgentIsWeb = nextIsWeb,
            choosingOnly = false,
            availableOptions = options,
        )
        _activeHelpSession.value = state
        return state
    }

    @Synchronized
    fun presentChooser(
        question: String,
        sourceUrl: String?,
        installed: List<String>,
        prioritizeYouTubeFriendly: Boolean = true,
        usedScreenshot: Boolean = false,
        priorTried: List<String> = emptyList(),
    ): HelpAttemptState {
        val options = availableAgentOptions(
            installed = installed,
            excluded = priorTried.toSet(),
            prioritizeYouTubeFriendly = prioritizeYouTubeFriendly,
        )
        val firstChoice = options.firstOrNull { !it.alreadyTried } ?: options.firstOrNull()
        val state = HelpAttemptState(
            question = question.trim(),
            sourceUrl = normalizeWebsiteUrl(sourceUrl),
            lastAgent = "",
            lastUsedWeb = false,
            usedScreenshot = usedScreenshot,
            triedAgents = priorTried,
            nextAgentLabel = firstChoice?.targetLabel ?: "Gemini Web",
            nextAgentIsWeb = firstChoice?.isInstalled != true,
            choosingOnly = true,
            availableOptions = options,
        )
        _activeHelpSession.value = state
        return state
    }

    @Synchronized
    fun clearHelpSession() {
        _activeHelpSession.value = null
    }

    /** Returns display names of external AI agent apps currently installed on this phone. */
    fun discoverInstalled(pm: PackageManager): List<String> = buildList {
        for (agent in knownAgents) {
            val installed = agent.packageNames.any { pkg ->
                runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
            }
            if (installed) add(agent.displayName)
        }
    }

    /**
     * Chooses the best native AI app not present in [excluded], or falls back to
     * an untried web AI option when no extra native AI app is available.
     */
    fun resolveTargetAgent(
        preferredRaw: String,
        installed: List<String>,
        excluded: Set<String> = emptySet(),
    ): Pair<String, Boolean> {
        val excludedBaseNames = excluded
            .map { normalizeAgentBase(it) }
            .filter { it.isNotEmpty() }
            .toSet()

        val excludedExact = excluded
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        fun isAgentExcluded(name: String): Boolean {
            val lower = name.trim().lowercase()
            return lower in excludedExact || normalizeAgentBase(name) in excludedBaseNames
        }

        val pref = preferredRaw.trim().lowercase()
        if (pref.isNotEmpty() && pref != "auto" && pref != "any") {
            val matchedSpec = knownAgents.firstOrNull { spec ->
                spec.displayName.equals(pref, ignoreCase = true) ||
                    spec.aliases.any { pref.contains(it) }
            }
            if (matchedSpec != null) {
                val isNativeInstalled = installed.any { it.equals(matchedSpec.displayName, ignoreCase = true) }
                if (isNativeInstalled && matchedSpec.displayName.lowercase() !in excludedExact) {
                    return matchedSpec.displayName to false
                }
                if (matchedSpec.webName.lowercase() !in excludedExact) {
                    return matchedSpec.webName to true
                }
            } else if (pref !in excludedExact) {
                return preferredRaw.trim() to false
            }
        }

        // First pick any untried installed native AI app (e.g. ChatGPT -> Claude -> Gemini).
        val nextNative = installed.firstOrNull { !isAgentExcluded(it) }
        if (nextNative != null) {
            return nextNative to false
        }

        // No extra native AI apps available -> pick an untried web AI (prefer ChatGPT Web on fresh empty list).
        if (excludedBaseNames.isEmpty()) {
            return "ChatGPT Web" to true
        }
        val nextWeb = knownAgents.firstOrNull { spec ->
            spec.webName.lowercase() !in excludedExact &&
                spec.displayName.lowercase() !in excludedBaseNames
        } ?: knownAgents.firstOrNull { spec ->
            spec.webName.lowercase() !in excludedExact
        }
        return (nextWeb?.webName ?: "ChatGPT Web") to true
    }

    fun availableAgentOptions(
        installed: List<String>,
        excluded: Set<String> = emptySet(),
        prioritizeYouTubeFriendly: Boolean = false,
    ): List<AgentOption> {
        val excludedBaseNames = excluded
            .map { normalizeAgentBase(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        val excludedExact = excluded
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        val preferredOrder = if (prioritizeYouTubeFriendly) {
            listOf("Gemini", "Perplexity", "Claude", "ChatGPT", "Copilot", "Grok")
        } else {
            knownAgents.map { it.displayName }
        }
        val orderedSpecs = preferredOrder.mapNotNull { name ->
            knownAgents.firstOrNull { it.displayName.equals(name, ignoreCase = true) }
        }
        val options = orderedSpecs.map { spec ->
            val isNativeInstalled = installed.any { it.equals(spec.displayName, ignoreCase = true) }
            val tried = spec.displayName.lowercase() in excludedExact ||
                spec.webName.lowercase() in excludedExact ||
                normalizeAgentBase(spec.displayName) in excludedBaseNames
            AgentOption(
                displayName = spec.displayName,
                targetLabel = if (isNativeInstalled) spec.displayName else spec.webName,
                isInstalled = isNativeInstalled,
                alreadyTried = tried,
            )
        }
        return options.sortedWith(compareBy<AgentOption> { it.alreadyTried }.thenByDescending { it.isInstalled })
    }

    fun isYouTubeContext(
        obs: Observation?,
        url: String? = null,
        question: String = "",
        userUtterance: String = "",
    ): Boolean {
        val pkg = obs?.appPackage.orEmpty().lowercase()
        if (pkg.contains("youtube")) return true
        val lowerUrl = url.orEmpty().lowercase()
        if ("youtube.com" in lowerUrl || "youtu.be" in lowerUrl) return true
        val combined = "$question $userUtterance".lowercase()
        if ("youtube" in combined || Regex("""\byt\b""").containsMatchIn(combined)) return true
        if ("video" in combined && ("summariz" in combined || "summaris" in combined)) return true
        return false
    }

    fun didUserNameSpecificAgent(userUtterance: String): Boolean {
        val lower = userUtterance.trim().lowercase()
        if (lower.isEmpty()) return false
        return knownAgents.any { spec ->
            spec.displayName.lowercase() in lower || spec.aliases.any { it in lower }
        }
    }

    fun extractYouTubeVideoTitle(obs: Observation?): String? {
        if (obs == null || !obs.appPackage.lowercase().contains("youtube")) return null
        return obs.elements
            .asSequence()
            .filter { !it.isClickable && !it.isEditable && it.kind in setOf("StaticText", "Element") }
            .map { it.label.trim() }
            .firstOrNull { lbl ->
                lbl.length in 12..140 &&
                    !lbl.contains("views", ignoreCase = true) &&
                    !lbl.matches(Regex("""^\d+:\d+(?::\d+)?$"""))
            }
    }

    private fun normalizeAgentBase(name: String): String =
        name.trim().lowercase().removeSuffix(" web").trim()

    /** Builds a safe HTTPS URL for a web AI fallback, optionally pre-filling [prompt] when supported. */
    fun webAiUrlFor(agentName: String, prompt: String = ""): String {
        val base = normalizeAgentBase(agentName)
        val spec = knownAgents.firstOrNull {
            it.displayName.equals(base, ignoreCase = true) ||
                it.webName.equals(agentName.trim(), ignoreCase = true) ||
                it.aliases.any { alias -> base.contains(alias) }
        } ?: knownAgents.first { it.displayName == "ChatGPT" }

        val cleanPrompt = prompt.trim().take(600)
        if (cleanPrompt.isEmpty()) return spec.webUrl
        val encoded = URLEncoder.encode(cleanPrompt, Charsets.UTF_8.name())
        return when (spec.displayName) {
            "ChatGPT" -> "https://chatgpt.com/?q=$encoded"
            "Perplexity" -> "https://www.perplexity.ai/search?q=$encoded"
            "Grok" -> "https://grok.com/?q=$encoded"
            else -> spec.webUrl
        }
    }

    /**
     * Extracts the active website URL from a browser screen [obs] (address bar first, then
     * visible URL text inside a browser package), normalized to HTTPS with sensitive query params stripped.
     */
    fun extractVisibleUrl(obs: Observation?): String? {
        if (obs == null) return null
        val addressBarCandidates = obs.elements.filter { el ->
            InputTargetResolver.isAddressBar(el.identifier, el.label, el.packageName.ifBlank { obs.appPackage })
        }
        for (el in addressBarCandidates) {
            normalizeWebsiteUrl(el.label)?.let { return it }
        }
        if (InputTargetResolver.isBrowserPackage(obs.appPackage)) {
            for (el in obs.elements.take(20)) {
                val match = urlInTextRegex.find(el.label)?.value ?: continue
                normalizeWebsiteUrl(match)?.let { return it }
            }
        }
        return null
    }

    /**
     * Normalizes a URL or bare domain for inclusion in external AI prompts, upgrading bare domains
     * to `https://`, rejecting unsafe/internal schemes and placeholders, and stripping sensitive query tokens.
     */
    fun normalizeWebsiteUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (placeholderUrlTokens.any { lower.contains(it) }) return null
        if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("file:") ||
            lower.startsWith("content:") || lower.startsWith("intent:") || lower.startsWith("chrome:") ||
            lower.startsWith("about:") || lower.startsWith("edge:") || lower.startsWith("brave:")
        ) {
            return null
        }

        val cleanedCandidate = trimmed
            .trimEnd('.', ',', ';', ')', ']', '}')
            .replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        val normalized = AppWebFallback.sanitizeHttpsUrl(cleanedCandidate) ?: return null
        return stripSensitiveQueryParams(normalized)
    }

    private fun stripSensitiveQueryParams(url: String): String {
        val qIdx = url.indexOf('?')
        if (qIdx < 0) return url
        val hashIdx = url.indexOf('#', startIndex = qIdx)
        val base = url.substring(0, qIdx)
        val query = if (hashIdx >= 0) url.substring(qIdx + 1, hashIdx) else url.substring(qIdx + 1)
        val fragment = if (hashIdx >= 0) url.substring(hashIdx) else ""
        val kept = query.split('&').filter { pair ->
            val key = pair.substringBefore('=').lowercase()
            key.isNotEmpty() && key !in sensitiveQueryParams
        }
        return if (kept.isEmpty()) base + fragment else "$base?${kept.joinToString("&")}$fragment"
    }

    /**
     * Composes a clear plain prompt for another AI, ensuring the website [url] is always mentioned
     * when analyzing a webpage or browser screen.
     */
    fun composeHelpPrompt(question: String, url: String?, maxLength: Int = 600): String {
        val normalizedUrl = normalizeWebsiteUrl(url)
        val baseQuestion = question.trim().ifBlank {
            if (normalizedUrl != null) {
                "Please analyze this website and help me with what to do next."
            } else {
                "I am stuck on this screen. Can you help me with what to do next?"
            }
        }
        if (normalizedUrl == null) {
            return baseQuestion.take(maxLength)
        }
        val bareUrl = normalizedUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
        val alreadyMentioned = baseQuestion.contains(normalizedUrl, ignoreCase = true) ||
            (bareUrl.isNotEmpty() && baseQuestion.contains(bareUrl, ignoreCase = true))
        if (alreadyMentioned) {
            return baseQuestion.take(maxLength)
        }
        val urlLine = "\nWebsite URL: $normalizedUrl"
        val budgetForQuestion = (maxLength - urlLine.length).coerceAtLeast(40)
        return baseQuestion.take(budgetForQuestion).trimEnd() + urlLine
    }

    /** Heuristic to spot the best Send/Submit button near or right of a prompt input box. */
    fun findSendButton(obs: Observation): ScreenElement? {
        val keywords = listOf("send", "submit", "ask", "arrow_upward", "go")
        return obs.elements.firstOrNull { el ->
            !el.isEditable && el.isClickable && run {
                val lbl = el.label.trim().lowercase()
                val id = el.identifier.lowercase()
                keywords.any { k -> lbl == k || lbl.contains(k) || id.contains(k) }
            }
        }
    }
}
