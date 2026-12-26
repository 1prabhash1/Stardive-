package com.example.core.safety

import com.example.core.protocol.Observation
import com.example.core.protocol.ScreenElement

/**
 * Deterministic privacy guard that blocks screenshots and redacts/blocks sensitive UI
 * on password entry screens, banking/payment apps, wallets, and password managers.
 */
object ScreenPrivacyGuard {
    const val REDACTED_LABEL = "[REDACTED]"

    private val sensitivePackageTokens = listOf(
        "bank", "banking", "finance", "wallet", "pay", "paypal", "venmo", "cashapp",
        "stripe", "chase", "bofa", "bankofamerica", "wellsfargo", "citibank", "citi.",
        "capitalone", "hsbc", "barclays", "revolut", "monzo", "wise.", "coinbase",
        "binance", "kraken", "robinhood", "schwab", "fidelity", "vanguard", "zelle",
        "paytm", "phonepe", "gpay", "tez", "bhim", "upi", "cred.", "klarna",
        "authenticator", "totp", "bitwarden", "1password", "onepassword", "lastpass",
        "dashlane", "keepass", "protonpass", "keychain", "credential", "keystore",
        "biometric", "lockscreen", "com.android.systemui",
    )

    // Allow harmless generic packages that might contain "pay" or "systemui" substrings only if needed;
    // keep system settings inspectable (gated by RiskGate), while blocking credential dialogs.
    private val safePackageOverrides = setOf(
        "com.android.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.android.settings",
        "com.google.android.calculator",
        "com.android.calculator2",
    )

    private val sensitiveIdOrHintTokens = listOf(
        "password", "passwd", "pwd", "passcode", "pin_code", "pincode", "cvv", "cvc",
        "security_code", "card_number", "routing_number", "account_number", "iban",
        "otp", "one_time_code", "mfa", "two_factor", "2fa", "seed_phrase", "recovery_phrase",
        "private_key", "ssn", "social_security",
    )

    private val sensitiveScreenTitleTokens = listOf(
        "enter password", "enter passcode", "enter pin", "sign in to your bank",
        "credit card", "debit card", "card number", "cvv", "security code",
        "one-time password", "verification code", "recovery phrase", "seed phrase",
    )

    fun isProtectedPackage(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty()) return false
        if (pkg in safePackageOverrides) return false
        // SystemUI contains notification shade and lock screen; block only lock/credential via element checks too.
        if (pkg == "com.android.systemui") return false
        return sensitivePackageTokens.any { token -> pkg.contains(token) }
    }

    fun isSensitiveElement(element: ScreenElement): Boolean {
        if (element.isPassword) return true
        val idLower = element.identifier.lowercase()
        val labelLower = element.label.lowercase()
        if (sensitiveIdOrHintTokens.any { idLower.contains(it) }) return true
        if (element.isEditable && sensitiveIdOrHintTokens.any { labelLower.contains(it) }) return true
        return false
    }

    fun isSensitiveRawNode(
        isPasswordNode: Boolean,
        viewId: String?,
        hintOrText: String?,
        isEditable: Boolean,
    ): Boolean {
        if (isPasswordNode) return true
        val idLower = viewId.orEmpty().lowercase()
        if (sensitiveIdOrHintTokens.any { idLower.contains(it) }) return true
        if (isEditable) {
            val textLower = hintOrText.orEmpty().lowercase()
            if (sensitiveIdOrHintTokens.any { textLower.contains(it) }) return true
        }
        return false
    }

    /**
     * Returns a human-readable reason if capturing screenshots or sharing full UI content
     * should be blocked on this screen, or null when safe.
     */
    fun blockReason(packageName: String, elements: List<ScreenElement>): String? {
        if (isProtectedPackage(packageName)) {
            return "Blocked on protected banking, wallet, or authenticator app ($packageName)."
        }
        if (elements.any { it.isPassword || isSensitiveElement(it) }) {
            return "Blocked because a password or sensitive credential field is visible."
        }
        val joinedLabels = elements.asSequence()
            .filter { !it.isKey }
            .map { it.label.lowercase() }
            .filter { it.isNotEmpty() }
        if (joinedLabels.any { label -> sensitiveScreenTitleTokens.any { token -> label.contains(token) } }) {
            return "Blocked because this screen appears to ask for credentials or payment details."
        }
        return null
    }

    /** Redacts labels on any sensitive element so passwords/PINs never reach logs or prompts. */
    fun sanitizeElements(elements: List<ScreenElement>): List<ScreenElement> =
        elements.map { el ->
            if (isSensitiveElement(el)) el.copy(label = REDACTED_LABEL, isPassword = true) else el
        }

    /** Wraps untrusted on-screen text and neutralizes closing delimiter tags to resist prompt injection. */
    fun wrapUntrustedData(rawText: String): String {
        val neutralized = rawText
            .replace("</untrusted_screen_data>", "[/untrusted_screen_data]", ignoreCase = true)
            .replace("<untrusted_screen_data>", "[untrusted_screen_data]", ignoreCase = true)
        return "<untrusted_screen_data>\n$neutralized\n</untrusted_screen_data>"
    }

    fun sanitizeObservation(obs: Observation, allowSensitiveApproved: Boolean = false): Observation {
        val safeElements = sanitizeElements(obs.elements)
        val rawBlock = obs.privacyBlockedReason ?: blockReason(obs.appPackage, safeElements)
        return if (rawBlock != null && !allowSensitiveApproved) {
            obs.copy(
                jpegBytes = null,
                elements = emptyList(),
                privacyBlockedReason = rawBlock,
            )
        } else {
            obs.copy(
                jpegBytes = if (rawBlock != null) null else obs.jpegBytes,
                elements = safeElements,
                privacyBlockedReason = null,
            )
        }
    }
}
