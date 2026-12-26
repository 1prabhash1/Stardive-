package com.example.core.safety

/**
 * Parses spoken human-verification responses such as "ok", "accepted", "allow",
 * "confirm", or "cancel" / "no" / "decline".
 */
object VoiceConfirmationParser {

    enum class Decision { ACCEPT, DECLINE }

    private val confirmFiller = setOf("please", "now", "just", "um", "uh", "hey", "stardive")

    private val exactAcceptPhrases = setOf(
        "ok",
        "okay",
        "k",
        "yes",
        "yeah",
        "yep",
        "yup",
        "accept",
        "accepted",
        "allow",
        "allowed",
        "approve",
        "approved",
        "confirm",
        "confirmed",
        "agree",
        "agreed",
        "sure",
        "go ahead",
        "proceed",
        "do it",
        "run it",
        "accept it",
        "allow it",
        "confirm it",
        "yes ok",
        "ok accept",
        "okay accept",
        "ok allow",
        "yes please",
        "yes accept",
        "yes allow",
        "yes confirm",
        "right",
        "fine",
    )

    private val exactDeclinePhrases = setOf(
        "no",
        "nope",
        "nah",
        "cancel",
        "cancelled",
        "canceled",
        "decline",
        "declined",
        "reject",
        "rejected",
        "deny",
        "denied",
        "stop",
        "dont",
        "do not",
        "abort",
        "never mind",
        "nevermind",
        "no cancel",
        "no thanks",
    )

    /**
     * Words safe to trigger immediately even before final ASR punctuation arrives,
     * excluding ambiguous prefixes like "no" (which could become "no...").
     */
    private val partialAcceptTokens = setOf(
        "ok",
        "okay",
        "yes",
        "yeah",
        "yep",
        "accept",
        "accepted",
        "allow",
        "allowed",
        "approve",
        "approved",
        "confirm",
        "confirmed",
        "agree",
        "agreed",
        "proceed",
        "go ahead",
        "do it",
        "run it",
    )

    private val partialDeclineTokens = setOf(
        "nope",
        "cancel",
        "cancelled",
        "canceled",
        "decline",
        "declined",
        "reject",
        "rejected",
        "deny",
        "denied",
        "abort",
        "never mind",
        "nevermind",
    )

    fun parse(utterance: String, isPartial: Boolean = false): Decision? {
        val rawLower = utterance.trim().lowercase()
        if (rawLower.isEmpty()) return null

        val norm = normalizedKeepingOk(rawLower)
        if (norm.isNotEmpty()) {
            if (isPartial) {
                if (norm in partialAcceptTokens) return Decision.ACCEPT
                if (norm in partialDeclineTokens) return Decision.DECLINE
                val lastWord = norm.substringAfterLast(' ')
                if (lastWord in partialAcceptTokens) return Decision.ACCEPT
                if (lastWord in partialDeclineTokens) return Decision.DECLINE
            } else {
                if (norm in exactAcceptPhrases) return Decision.ACCEPT
                if (norm in exactDeclinePhrases) return Decision.DECLINE
                val words = norm.split(' ')
                if (words.size <= 3) {
                    if (words.last() in exactAcceptPhrases) return Decision.ACCEPT
                    if (words.last() in exactDeclinePhrases) return Decision.DECLINE
                }
            }
        }
        return null
    }

    private fun normalizedKeepingOk(utterance: String): String {
        val cleaned = utterance
            .replace("'", "")
            .replace("\u2019", "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }

        val words = mutableListOf<String>()
        for (word in cleaned) {
            if (word !in confirmFiller && word != words.lastOrNull()) {
                words += word
            }
        }
        return words.joinToString(" ")
    }
}
