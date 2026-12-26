package com.example.core.protocol

import java.net.URLEncoder

/**
 * Resolves official web app fallback URLs (e.g. WhatsApp -> https://web.whatsapp.com)
 * and known Android package aliases when a requested app isn't installed natively.
 */
object AppWebFallback {

    private data class WebAppEntry(
        val aliases: List<String>,
        val webUrl: String,
        val displayWebName: String,
        val packageNames: List<String> = emptyList(),
        val note: String = "",
    )

    private val entries: List<WebAppEntry> = listOf(
        WebAppEntry(
            aliases = listOf("whatsapp", "whats app", "wa", "whatsapp business"),
            webUrl = "https://web.whatsapp.com",
            displayWebName = "WhatsApp Web",
            packageNames = listOf("com.whatsapp", "com.whatsapp.w4b"),
            note = "If Chrome shows the mobile download page instead of chats/QR login, open Chrome menu (⋮) and enable 'Desktop site', then search for the contact.",
        ),
        WebAppEntry(
            aliases = listOf("telegram", "tg"),
            webUrl = "https://web.telegram.org",
            displayWebName = "Telegram Web",
            packageNames = listOf("org.telegram.messenger", "org.telegram.messenger.web"),
        ),
        WebAppEntry(
            aliases = listOf("instagram", "insta", "ig"),
            webUrl = "https://www.instagram.com",
            displayWebName = "Instagram Web",
            packageNames = listOf("com.instagram.android"),
        ),
        WebAppEntry(
            aliases = listOf("facebook", "fb"),
            webUrl = "https://www.facebook.com",
            displayWebName = "Facebook Web",
            packageNames = listOf("com.facebook.katana", "com.facebook.lite"),
        ),
        WebAppEntry(
            aliases = listOf("messenger", "facebook messenger"),
            webUrl = "https://www.messenger.com",
            displayWebName = "Messenger Web",
            packageNames = listOf("com.facebook.orca"),
        ),
        WebAppEntry(
            aliases = listOf("youtube", "yt"),
            webUrl = "https://m.youtube.com",
            displayWebName = "YouTube Web",
            packageNames = listOf("com.google.android.youtube"),
        ),
        WebAppEntry(
            aliases = listOf("gmail", "google mail"),
            webUrl = "https://mail.google.com",
            displayWebName = "Gmail Web",
            packageNames = listOf("com.google.android.gm"),
        ),
        WebAppEntry(
            aliases = listOf("twitter", "x"),
            webUrl = "https://x.com",
            displayWebName = "X Web",
            packageNames = listOf("com.twitter.android"),
        ),
        WebAppEntry(
            aliases = listOf("reddit"),
            webUrl = "https://www.reddit.com",
            displayWebName = "Reddit Web",
            packageNames = listOf("com.reddit.frontpage"),
        ),
        WebAppEntry(
            aliases = listOf("linkedin"),
            webUrl = "https://www.linkedin.com",
            displayWebName = "LinkedIn Web",
            packageNames = listOf("com.linkedin.android"),
        ),
        WebAppEntry(
            aliases = listOf("spotify"),
            webUrl = "https://open.spotify.com",
            displayWebName = "Spotify Web",
            packageNames = listOf("com.spotify.music"),
        ),
        WebAppEntry(
            aliases = listOf("discord"),
            webUrl = "https://discord.com/app",
            displayWebName = "Discord Web",
            packageNames = listOf("com.discord"),
        ),
        WebAppEntry(
            aliases = listOf("netflix"),
            webUrl = "https://www.netflix.com",
            displayWebName = "Netflix Web",
            packageNames = listOf("com.netflix.mediaclient"),
        ),
        WebAppEntry(
            aliases = listOf("maps", "google maps"),
            webUrl = "https://maps.google.com",
            displayWebName = "Google Maps Web",
            packageNames = listOf("com.google.android.apps.maps"),
        ),
        WebAppEntry(
            aliases = listOf("amazon"),
            webUrl = "https://www.amazon.com",
            displayWebName = "Amazon Web",
            packageNames = listOf("com.amazon.mShop.android.shopping"),
        ),
        WebAppEntry(
            aliases = listOf("flipkart"),
            webUrl = "https://www.flipkart.com",
            displayWebName = "Flipkart Web",
            packageNames = listOf("com.flipkart.android"),
        ),
        WebAppEntry(
            aliases = listOf("chatgpt", "chat gpt", "openai"),
            webUrl = "https://chatgpt.com",
            displayWebName = "ChatGPT Web",
            packageNames = listOf("com.openai.chatgpt"),
        ),
        WebAppEntry(
            aliases = listOf("claude", "anthropic", "claude ai"),
            webUrl = "https://claude.ai",
            displayWebName = "Claude Web",
            packageNames = listOf("com.anthropic.claude"),
        ),
        WebAppEntry(
            aliases = listOf("gemini", "google gemini", "bard"),
            webUrl = "https://gemini.google.com",
            displayWebName = "Gemini Web",
            packageNames = listOf("com.google.android.apps.bard"),
        ),
        WebAppEntry(
            aliases = listOf("perplexity", "perplexity ai"),
            webUrl = "https://www.perplexity.ai",
            displayWebName = "Perplexity Web",
            packageNames = listOf("ai.perplexity.app.android"),
        ),
        WebAppEntry(
            aliases = listOf("copilot", "microsoft copilot"),
            webUrl = "https://copilot.microsoft.com",
            displayWebName = "Copilot Web",
            packageNames = listOf("com.microsoft.copilot"),
        ),
        WebAppEntry(
            aliases = listOf("grok"),
            webUrl = "https://grok.com",
            displayWebName = "Grok Web",
            packageNames = listOf("ai.x.grok"),
        ),
        WebAppEntry(
            aliases = listOf("slack"),
            webUrl = "https://app.slack.com",
            displayWebName = "Slack Web",
            packageNames = listOf("com.Slack"),
        ),
        WebAppEntry(
            aliases = listOf("teams", "microsoft teams"),
            webUrl = "https://teams.microsoft.com",
            displayWebName = "Teams Web",
            packageNames = listOf("com.microsoft.teams"),
        ),
        WebAppEntry(
            aliases = listOf("zoom"),
            webUrl = "https://app.zoom.us",
            displayWebName = "Zoom Web",
            packageNames = listOf("us.zoom.videomeetings"),
        ),
        WebAppEntry(
            aliases = listOf("snapchat", "snap"),
            webUrl = "https://web.snapchat.com",
            displayWebName = "Snapchat Web",
            packageNames = listOf("com.snapchat.android"),
        ),
        WebAppEntry(
            aliases = listOf("pinterest"),
            webUrl = "https://www.pinterest.com",
            displayWebName = "Pinterest Web",
            packageNames = listOf("com.pinterest"),
        ),
        WebAppEntry(
            aliases = listOf("tiktok", "tik tok"),
            webUrl = "https://www.tiktok.com",
            displayWebName = "TikTok Web",
            packageNames = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        ),
        WebAppEntry(
            aliases = listOf("github"),
            webUrl = "https://github.com",
            displayWebName = "GitHub Web",
            packageNames = listOf("com.github.android"),
        ),
        WebAppEntry(
            aliases = listOf("ai website", "ai site", "an ai website", "a ai website", "ai web", "ai tool", "ai chatbot", "ai assistant website"),
            webUrl = "https://chatgpt.com",
            displayWebName = "ChatGPT Web",
            packageNames = emptyList(),
            note = "Opened ChatGPT as an AI website. Ask for Gemini, Claude, or Perplexity if you prefer another.",
        ),
        WebAppEntry(
            aliases = listOf("jee main", "jee mains", "jee", "nta jee", "jee main form", "jee mains form", "jee main official"),
            webUrl = "https://jeemain.nta.nic.in",
            displayWebName = "JEE Main Official Portal",
            packageNames = emptyList(),
            note = "Official NTA JEE Main portal. Stardive cannot fill sensitive personal details; please complete the form directly here.",
        ),
        WebAppEntry(
            aliases = listOf("neet", "neet ug", "nta neet", "neet form"),
            webUrl = "https://exams.nta.ac.in/NEET/",
            displayWebName = "NEET Official Portal",
            packageNames = emptyList(),
            note = "Official NTA NEET portal. Please complete sensitive application details directly on the site.",
        ),
        WebAppEntry(
            aliases = listOf("upsc", "upsc online", "upsc form"),
            webUrl = "https://upsconline.nic.in",
            displayWebName = "UPSC Official Portal",
            packageNames = emptyList(),
            note = "Official UPSC application portal. Please complete sensitive application details directly on the site.",
        ),
    )

    data class FallbackTarget(
        val url: String,
        val displayName: String,
        val note: String = "",
    )

    private fun normalize(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")

    private val BROWSER_NAMES = setOf(
        "chrome", "google chrome", "browser", "web browser", "internet",
        "firefox", "mozilla firefox", "edge", "microsoft edge", "brave",
        "opera", "samsung internet", "duckduckgo",
    )

    private val DOMAIN_ONLY_REGEX = Regex("""^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+(/[^\s]*)?$""", RegexOption.IGNORE_CASE)

    /** Returns true if [raw] names a browser app rather than a specific website or destination. */
    fun isBrowserAppName(raw: String): Boolean {
        val norm = normalize(raw)
        return norm in BROWSER_NAMES
    }

    /** Returns true if the caller explicitly asked for a web version or website (e.g. "WhatsApp Web", "AI website"). */
    fun isExplicitWebRequest(requestedName: String): Boolean {
        val norm = normalize(requestedName)
        return norm.endsWith(" web") ||
            norm == "whatsapp web" ||
            norm == "web whatsapp" ||
            norm.contains("website") ||
            norm.contains("web site") ||
            norm.contains("webpage") ||
            norm.contains("web page") ||
            norm.contains("portal") ||
            norm.contains("official link") ||
            norm.contains("official site") ||
            norm.startsWith("https://") ||
            DOMAIN_ONLY_REGEX.matches(norm)
    }

    /** Returns true when a user utterance is asking to open a website, link, portal, or online form. */
    fun isWebsiteLikeRequest(text: String): Boolean {
        val lower = normalize(text)
        return Regex("""\b(website|web site|webpage|web page|site|link|url|portal|form|apply|register|official page)\b""")
            .containsMatchIn(lower) ||
            lower.contains("https://") ||
            Regex("""\b[a-z0-9-]+\.(com|org|net|in|gov|edu|ai|io|nic\.in|gov\.in|co\.in)\b""").containsMatchIn(lower)
    }

    /**
     * Validates a direct URL strictly to HTTPS (upgrades bare domain names like `jeemain.nta.nic.in`).
     * Rejects `javascript:`, `file:`, `intent:`, `content:`, `http://`, and strings with whitespace.
     */
    fun sanitizeHttpsUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val lower = trimmed.lowercase()
        return when {
            lower.startsWith("https://") -> {
                val afterScheme = trimmed.substring(8)
                val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
                if (host.contains('.') && !host.startsWith('.') && !host.endsWith('.')) trimmed else null
            }
            lower.contains("://") || lower.startsWith("javascript:") || lower.startsWith("data:") ||
                lower.startsWith("file:") || lower.startsWith("intent:") || lower.startsWith("content:") -> null
            DOMAIN_ONLY_REGEX.matches(trimmed) -> "https://$trimmed"
            else -> null
        }
    }

    /** Builds a safe HTTPS Google Search URL for [query]. */
    fun officialSearchUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        return "https://www.google.com/search?q=$encoded"
    }

    /** Looks up a known web URL for [requestedName] (handles apps, portals, browser+query, and direct domains). */
    fun fallbackFor(requestedName: String, query: String = ""): FallbackTarget? {
        val trimmed = requestedName.trim()
        val trimmedQuery = query.trim()

        // Direct HTTPS URL or bare domain (e.g. "https://jeemain.nta.nic.in" or "chatgpt.com").
        sanitizeHttpsUrl(trimmed)?.let { validUrl ->
            val display = trimmedQuery.ifBlank { validUrl.removePrefix("https://").substringBefore('/') }
            return FallbackTarget(validUrl, display)
        }

        // Browser + explicit query/URL -> open the real URL or Google Search instead of a bare browser tab!
        if (isBrowserAppName(trimmed) && trimmedQuery.isNotEmpty()) {
            val direct = sanitizeHttpsUrl(trimmedQuery)
            val fallbackEntry = if (direct == null) lookupEntry(trimmedQuery) else null
            return when {
                direct != null -> FallbackTarget(direct, direct.removePrefix("https://").substringBefore('/'))
                fallbackEntry != null -> FallbackTarget(fallbackEntry.webUrl, fallbackEntry.displayWebName, fallbackEntry.note)
                else -> FallbackTarget(officialSearchUrl(trimmedQuery), "Web Search: $trimmedQuery")
            }
        }

        val match = lookupEntry(trimmed) ?: return null
        val resolvedUrl = if (trimmedQuery.isNotEmpty()) {
            val encoded = URLEncoder.encode(trimmedQuery, Charsets.UTF_8.name())
            when {
                match.webUrl.contains("youtube.com") -> "https://m.youtube.com/results?search_query=$encoded"
                match.webUrl.contains("google.com/maps") || match.webUrl.contains("maps.google.com") ->
                    "https://maps.google.com/?q=$encoded"
                match.webUrl.contains("reddit.com") -> "https://www.reddit.com/search/?q=$encoded"
                match.webUrl.contains("spotify.com") -> "https://open.spotify.com/search/$encoded"
                match.webUrl.contains("amazon.com") -> "https://www.amazon.com/s?k=$encoded"
                match.webUrl.contains("flipkart.com") -> "https://www.flipkart.com/search?q=$encoded"
                else -> match.webUrl
            }
        } else {
            match.webUrl
        }
        return FallbackTarget(resolvedUrl, match.displayWebName, match.note)
    }

    private fun lookupEntry(raw: String): WebAppEntry? {
        val norm = normalize(raw)
            .removePrefix("web ")
            .removeSuffix(" web")
            .removePrefix("open ")
            .removePrefix("a ")
            .removePrefix("an ")
            .trim()
        if (norm.isEmpty()) return null
        return entries.firstOrNull { entry ->
            entry.aliases.any { it == norm }
        } ?: entries.firstOrNull { entry ->
            entry.aliases.any { alias -> alias.length >= 4 && norm.contains(alias) }
        }
    }

    /** Known Android package IDs for [requestedName] to supplement label matching. */
    fun knownPackagesFor(requestedName: String): List<String> {
        val norm = normalize(requestedName)
            .removePrefix("web ")
            .removeSuffix(" web")
            .trim()
        return entries.firstOrNull { entry ->
            entry.aliases.any { it == norm }
        }?.packageNames.orEmpty()
    }

    /** Returns all search aliases (including canonical display name without " Web") for [requestedName]. */
    fun aliasesFor(requestedName: String): List<String> {
        val norm = normalize(requestedName)
            .removePrefix("web ")
            .removeSuffix(" web")
            .trim()
        if (norm.isEmpty()) return emptyList()
        val matched = entries.firstOrNull { entry ->
            entry.aliases.any { it == norm } ||
                entry.displayWebName.removeSuffix(" Web").equals(norm, ignoreCase = true)
        } ?: return listOf(norm)
        val canonical = matched.displayWebName.removeSuffix(" Web").lowercase()
        return (listOf(canonical) + matched.aliases).distinct()
    }

    /** Expands short abbreviations like "yt" -> "YouTube" or "wa" -> "WhatsApp". */
    fun canonicalAppName(requestedName: String): String {
        val norm = normalize(requestedName)
            .removePrefix("web ")
            .removeSuffix(" web")
            .trim()
        val matched = entries.firstOrNull { entry ->
            entry.aliases.any { it == norm }
        }
        return matched?.displayWebName?.removeSuffix(" Web") ?: requestedName.trim()
    }
}

/** Result of attempting to open an app, including automatic web app fallback info. */
data class OpenAppOutcome(
    val openedName: String,
    val usedWebFallback: Boolean = false,
    val webUrl: String? = null,
    val note: String = "",
)
