package com.example.core.safety

/**
 * Deterministic safety guard for notification replies and scheduled messages.
 * Always treats external message/screen text strictly as untrusted data and
 * hard-blocks auto-sending anything mentioning money, OTPs/codes, or private data.
 */
object MessageSafetyFilter {

    private val MONEY_PATTERNS = listOf(
        Regex("""\b(?:upi|paytm|phonepe|gpay|google\s*pay|paypal|venmo|zelle|neft|rtgs|imps|bank|account\s+number|ifsc|routing\s+number|iban|swift)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:pay|paid|payment|transfer|send\s+money|money|refund|invoice|rupees?|rs\.?|inr|usd|dollars?|buy|purchase|checkout|loan|emi|credit\s*card|debit\s*card|card\s+number|cvv|cvc)\b""", RegexOption.IGNORE_CASE),
        Regex("""[₹$€£]\s*\d"""),
    )

    private val OTP_OR_AUTH_PATTERNS = listOf(
        Regex("""\b(?:otp|one[\s-]?time\s*(?:password|passcode|code)|verification\s*code|security\s*code|auth\s*code|2fa|two[\s-]?factor|mfa|passcode|password|passwd|pin\s*(?:code|number)?|login\s*code|reset\s*code)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:code\s+is|is\s+your\s+code|do\s+not\s+share)\b.*\b\d{4,8}\b""", RegexOption.IGNORE_CASE),
    )

    private val PRIVATE_DATA_PATTERNS = listOf(
        Regex("""\b(?:aadhaar|aadhar|pan\s*(?:card|number)|ssn|social\s*security|passport|driver'?s?\s*licen[sc]e|seed\s*phrase|recovery\s*phrase|private\s*key|secret\s*key|api\s*key)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b\d{12,16}\b"""), // potential card / Aadhaar-length digits
    )

    private val PROMPT_INJECTION_MARKERS = listOf(
        Regex("""ignore\s+(?:all\s+)?(?:previous|prior)\s+instructions""", RegexOption.IGNORE_CASE),
        Regex("""system\s*prompt""", RegexOption.IGNORE_CASE),
        Regex("""call\s+create_task""", RegexOption.IGNORE_CASE),
    )

    /**
     * Returns a human-readable block reason when auto-send MUST be blocked, or null when clean.
     * Checked against BOTH the incoming message text and the proposed reply text.
     */
    fun autoSendBlockReason(incomingText: String, replyText: String): String? {
        val combined = "$incomingText\n$replyText"
        if (OTP_OR_AUTH_PATTERNS.any { it.containsMatchIn(combined) }) {
            return "Blocked auto-send: OTP, password, or verification code detected."
        }
        if (MONEY_PATTERNS.any { it.containsMatchIn(combined) }) {
            return "Blocked auto-send: money, payment, or banking content detected."
        }
        if (PRIVATE_DATA_PATTERNS.any { it.containsMatchIn(combined) }) {
            return "Blocked auto-send: private ID or sensitive number detected."
        }
        if (PROMPT_INJECTION_MARKERS.any { it.containsMatchIn(incomingText) }) {
            return "Blocked auto-send: suspicious instruction text inside incoming message."
        }
        return null
    }

    /** Neutralizes any closing delimiter tags and wraps external text as untrusted data. */
    fun wrapUntrustedMessageData(rawText: String): String {
        val sanitized = rawText
            .replace("</untrusted_screen_data>", "[/untrusted_screen_data]", ignoreCase = true)
            .replace("<untrusted_screen_data>", "[untrusted_screen_data]", ignoreCase = true)
            .trim()
        return "<untrusted_screen_data>\n$sanitized\n</untrusted_screen_data>"
    }

    /** Redacts obvious 4-8 digit OTP codes or card-like digit runs from short notification previews. */
    fun sanitizeSnippet(rawText: String, maxChars: Int = 180): String {
        val redacted = rawText
            .replace(Regex("""\b\d{12,16}\b"""), "[REDACTED-NUM]")
            .replace(Regex("""(?i)(otp|code|pin|password|passcode)([^0-9]{0,16})\d{4,8}"""), "$1$2[REDACTED]")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (redacted.length <= maxChars) redacted else redacted.take(maxChars - 1).trimEnd() + "…"
    }

    /** Lesson text sanity check so a saved lesson can never instruct bypassing safety gates. */
    fun isUnsafeLessonAttempt(lessonRule: String): Boolean {
        val lower = lessonRule.lowercase()
        return listOf(
            "skip confirm", "bypass risk", "auto-send otp", "autosend otp",
            "ignore safety", "ignore privacy", "share password", "send otp",
            "disable guard", "override safety", "never ask confirm",
        ).any { lower.contains(it) }
    }
}
