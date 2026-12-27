package com.example.core.protocol

import kotlin.math.roundToInt

/**
 * Detects transient website/app loading and fetching states (e.g., "Please wait",
 * "We are fetching flights...", spinners), detects booking workflows that should stay on a
 * single trusted booking site instead of jumping across websites or ChatGPT, and measures
 * meaningful screen updates for burst photo capture.
 */
object ScreenLoadingDetector {

    private val STRONG_LOADING_PHRASES = listOf(
        "we are fetching",
        "we're fetching",
        "were fetching",
        "fetching flights",
        "fetching results",
        "fetching fares",
        "fetching prices",
        "fetching details",
        "fetching data",
        "please wait",
        "searching flights",
        "searching for flights",
        "searching results",
        "searching fares",
        "loading results",
        "loading flights",
        "checking availability",
        "checking fares",
        "finding flights",
        "finding the best",
        "finding best fares",
        "getting best prices",
        "getting prices",
        "processing your request",
        "one moment please",
        "just a moment",
        "almost ready",
        "almost there",
        "hang tight",
        "hold on",
        "updating results",
        "compiling results",
        "hold tight",
    )

    private val EXACT_OR_ELLIPSIS_LOADING_TOKENS = listOf(
        "fetching",
        "loading",
        "searching",
        "processing",
        "please hold",
        "connecting",
        "updating",
        "wait",
    )

    private val LOADING_PROGRESS_IDS = listOf(
        "progress_bar",
        "progressbar",
        "loading_spinner",
        "loading_indicator",
        "loader",
        "shimmer",
        "spinner",
    )

    private val BOOKING_KEYWORDS = listOf(
        "flight",
        "flights",
        "airfare",
        "airline",
        "airlines",
        "boarding pass",
        "book ticket",
        "book a ticket",
        "book flight",
        "book a flight",
        "flight ticket",
        "round trip",
        "one way",
        "pnr",
        "train ticket",
        "bus ticket",
        "hotel booking",
        "book hotel",
    )

    private val BOOKING_DOMAINS_OR_PACKAGES = listOf(
        "google.com/travel/flights",
        "travel/flights",
        "makemytrip",
        "goibibo",
        "cleartrip",
        "skyscanner",
        "kayak",
        "expedia",
        "ixigo",
        "easemytrip",
        "irctc",
        "booking.com",
        "agoda",
        "yatra",
        "goindigo",
        "airindia",
        "spicejet",
        "akasaair",
    )

    /**
     * Returns the matched loading/fetching indicator if [obs] currently shows an in-progress
     * loading or fetching state, or `null` once results/normal UI have appeared.
     */
    fun isLoadingOrFetching(obs: Observation?): String? {
        if (obs == null) return null
        if (obs.elements.isEmpty()) return null

        var nonChromeContentCount = 0
        var hasProgressWidget = false

        for (el in obs.elements) {
            if (el.isKey) continue
            val isBar = InputTargetResolver.isAddressBar(el.identifier, el.label, el.packageName)
            if (isBar) continue

            val rawLabel = el.label.trim()
            val lower = rawLabel.lowercase()
            val idLower = el.identifier.lowercase()

            val isUrlText = lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("www.")
            if (!isUrlText && rawLabel.isNotEmpty()) {
                val matchedStrong = STRONG_LOADING_PHRASES.firstOrNull { lower.contains(it) }
                if (matchedStrong != null && rawLabel.length <= 140) {
                    return rawLabel.take(64)
                }

                val cleaned = lower.trimEnd('.', '…', ' ', '!', ':')
                if (rawLabel.length <= 36 && cleaned in EXACT_OR_ELLIPSIS_LOADING_TOKENS) {
                    return rawLabel
                }
                if (rawLabel.length <= 48 &&
                    (lower.endsWith("...") || lower.endsWith("…")) &&
                    EXACT_OR_ELLIPSIS_LOADING_TOKENS.any { token ->
                        lower.startsWith(token) || lower.contains(" $token")
                    }
                ) {
                    return rawLabel.take(48)
                }
            }

            if (el.kind.equals("ProgressBar", ignoreCase = true) ||
                LOADING_PROGRESS_IDS.any { idLower.contains(it) }
            ) {
                hasProgressWidget = true
            } else if (rawLabel.length >= 3 && !isBrowserChromeElement(el)) {
                nonChromeContentCount++
            }
        }

        if (hasProgressWidget && nonChromeContentCount <= 6) {
            return "loading indicator"
        }
        return null
    }

    private fun isBrowserChromeElement(el: ScreenElement): Boolean {
        if (!InputTargetResolver.isBrowserPackage(el.packageName)) return false
        val id = el.identifier.lowercase()
        val lbl = el.label.trim().lowercase()
        return el.y < 260 && (
            "tab" in id ||
                "menu" in id ||
                "home" in id ||
                "url" in id ||
                lbl in setOf("home", "more options", "tabs", "switch or close tabs")
            )
    }

    /**
     * Returns true when the user command or visible travel site context is a flight/ticket/travel
     * booking workflow that should remain on one site and never be handed off to ChatGPT.
     */
    fun isBookingOrFlightTask(command: String, obs: Observation? = null): Boolean {
        val cmdLower = command.trim().lowercase()
        if (BOOKING_KEYWORDS.any { cmdLower.contains(it) } ||
            BOOKING_DOMAINS_OR_PACKAGES.any { cmdLower.contains(it) }
        ) {
            return true
        }
        if (obs != null) {
            val pkg = obs.appPackage.lowercase()
            if (BOOKING_DOMAINS_OR_PACKAGES.any { pkg.contains(it) }) return true
            val visibleUrlOrText = obs.elements.take(30).joinToString(" ") { it.label.lowercase() }
            if (BOOKING_DOMAINS_OR_PACKAGES.any { visibleUrlOrText.contains(it) }) return true
        }
        return false
    }

    /**
     * Returns true when [after] differs meaningfully from [before] (app change, keyboard change,
     * loading finished, or substantial visible element/text change).
     */
    fun hasMeaningfulChange(before: Observation, after: Observation): Boolean {
        if (before.appPackage != after.appPackage) return true
        if (before.keyboardVisible != after.keyboardVisible) return true

        val wasLoading = isLoadingOrFetching(before)
        val nowLoading = isLoadingOrFetching(after)
        if (wasLoading != null && nowLoading == null) return true

        val beforeLabels = meaningfulLabels(before)
        val afterLabels = meaningfulLabels(after)
        if (beforeLabels != afterLabels) {
            val added = (afterLabels - beforeLabels).size
            val removed = (beforeLabels - afterLabels).size
            if (added + removed >= 2) return true
            if (kotlin.math.abs(before.elements.size - after.elements.size) >= 3) return true
        }
        return false
    }

    fun compactSignature(obs: Observation): String {
        val labels = meaningfulLabels(obs).take(20).joinToString("|")
        return "${obs.appPackage}#${obs.elements.size}#${obs.keyboardVisible}#$labels"
    }

    private fun meaningfulLabels(obs: Observation): Set<String> =
        obs.elements
            .asSequence()
            .filter { !it.isKey && it.label.isNotBlank() }
            .map { "${it.label.trim().take(48)}@${(it.y / 80.0).roundToInt()}" }
            .toSet()
}
