package com.example.core.agentloop

import com.example.core.protocol.Action
import com.example.core.protocol.InputTargetResolver
import com.example.core.protocol.Observation
import com.example.core.protocol.ScreenElement
import com.example.core.safety.ScreenPrivacyGuard

/**
 * Deterministic safety check outside the model for actions that send, post, pay, buy,
 * delete, install/uninstall, or change system settings.
 */
object RiskGate {
    private const val LONGEST_CONTROL_NAME = 6

    private val committing: List<List<String>> = listOf(
        listOf("send"), listOf("resend"), listOf("post"), listOf("repost"), listOf("reply"),
        listOf("tweet"), listOf("retweet"), listOf("publish"), listOf("submit"),
        listOf("pay"), listOf("buy"), listOf("purchase"), listOf("subscribe"), listOf("donate"),
        listOf("checkout"), listOf("transfer"), listOf("confirm"),
        listOf("place", "order"), listOf("order", "now"), listOf("complete", "order"),
    )

    private val deleting: List<List<String>> = listOf(
        listOf("delete"), listOf("remove"), listOf("erase"), listOf("trash"),
        listOf("clear", "data"), listOf("clear", "storage"), listOf("factory", "reset"),
    )

    private val installing: List<List<String>> = listOf(
        listOf("install"), listOf("uninstall"), listOf("update", "app"), listOf("install", "anyway"),
        listOf("allow", "from", "this", "source"), listOf("get", "app"), listOf("download", "apk"),
    )

    private val changingSettings: List<List<String>> = listOf(
        listOf("reset"), listOf("disable"), listOf("revoke"), listOf("deny"),
        listOf("turn", "off"), listOf("turn", "on"), listOf("force", "stop"),
        listOf("airplane", "mode"), listOf("wifi"), listOf("bluetooth"), listOf("vpn"),
        listOf("accessibility"), listOf("developer", "options"), listOf("default", "app"),
        listOf("allow", "all"), listOf("change", "setting"), listOf("settings"),
    )

    private val settingsPackages = setOf(
        "com.android.settings",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
    )

    private val messaging: List<List<String>> = listOf(
        listOf("message"), listOf("sms"), listOf("reply"), listOf("comment"),
        listOf("chat"), listOf("send"), listOf("post"), listOf("tweet"),
    )

    fun risk(of: Action, inObservation: Observation): String? = when (of) {
        is Action.Tap, is Action.TapPoint -> {
            val target = inObservation.targetOf(of) ?: return null
            if (target.isKey || target.isTextInput) return null

            val inSettingsOrInstaller = inObservation.appPackage.lowercase() in settingsPackages
            if (target.isToggle && inSettingsOrInstaller) {
                return "Change setting: ${target.label.ifEmpty { target.identifier }.ifEmpty { "toggle" }}"
            }
            if (target.isToggle) return null

            val (px, py) = inObservation.pointOf(of) ?: return null
            val risky = inObservation.elementsAt(px, py).firstOrNull { element ->
                !element.isKey && !element.isTextInput && !element.isToggle &&
                    names(element).any { w ->
                        mentions(w, committing) ||
                            mentions(w, deleting) ||
                            mentions(w, installing) ||
                            (inSettingsOrInstaller && mentions(w, changingSettings)) ||
                            mentions(w, listOf(listOf("factory", "reset"), listOf("clear", "data"), listOf("force", "stop")))
                    }
            } ?: return null

            val label = risky.label.ifEmpty { risky.identifier }
            when {
                names(risky).any { mentions(it, installing) } -> "Install / uninstall: $label"
                names(risky).any { mentions(it, deleting) } -> "Delete: $label"
                inSettingsOrInstaller && names(risky).any { mentions(it, changingSettings) } -> "Change setting: $label"
                else -> "Tap $label"
            }
        }
        Action.Enter -> if (commitsOnReturn(inObservation)) "Send with the Return key" else null
        is Action.Open -> {
            val lower = of.app.trim().lowercase()
            if (lower == "settings" || lower.contains("installer")) {
                "Open ${of.app} (system settings)"
            } else {
                null
            }
        }
        else -> null
    }

    private fun commitsOnReturn(obs: Observation): Boolean {
        // Never block pressing Enter/Search in a search bar or browser URL bar.
        val focused = obs.elements.firstOrNull { it.isFocused && it.isEditable }
        if (focused != null && InputTargetResolver.isSearchInput(focused)) {
            return false
        }
        // Only require confirmation when a messaging/email/comment input itself is actively focused.
        if (focused != null && InputTargetResolver.isMessagingInput(focused)) {
            return true
        }
        // If no element is explicitly focused, avoid false positives from home screen icons
        // (like "Messages") or webpage links ("Send feedback"). Only flag when an explicit
        // messaging package is active AND an editable field is present.
        val pkg = obs.appPackage.lowercase()
        val isMessagingApp = pkg.contains("messaging") ||
            pkg.contains("whatsapp") ||
            pkg.contains("telegram") ||
            pkg.contains("messenger") ||
            pkg.contains("mms") ||
            pkg.contains("sms") ||
            pkg.contains("gmail")
        return isMessagingApp && obs.elements.any { it.isEditable && !InputTargetResolver.isSearchInput(it) }
    }

    private fun names(element: ScreenElement): List<List<String>> {
        val labelWords = words(element.label)
        val labelIsName = labelWords.size <= LONGEST_CONTROL_NAME || element.isTextInput
        return listOf(if (labelIsName) labelWords else emptyList(), words(element.identifier))
    }

    private fun mentions(words: List<String>, phrases: List<List<String>>): Boolean =
        phrases.any { phrase ->
            if (words.size < phrase.size) return@any false
            (0..(words.size - phrase.size)).any { start ->
                words.subList(start, start + phrase.size) == phrase
            }
        }

    private val personalInfoFieldTokens = listOf(
        "password", "passwd", "passcode", "pin", "otp", "verification code", "security code",
        "cvv", "cvc", "card number", "credit card", "debit card", "account number", "ifsc", "iban", "upi",
        "ssn", "social security", "aadhaar", "aadhar", "pan card", "pan number", "passport", "license", "licence",
        "full name", "first name", "last name", "father", "mother", "guardian",
        "email", "e-mail", "phone", "mobile", "contact number", "address", "street", "pincode", "postal", "zip",
        "date of birth", "dob", "birth date", "birthday", "gender",
        "application number", "registration number", "roll number", "user id", "username", "personal",
    )

    private val personalInfoUtteranceTokens = listOf(
        "personal info", "personal information", "personal detail", "personal details",
        "my name", "my full name", "my email", "my mail", "my phone", "my mobile", "my number",
        "my address", "my dob", "date of birth", "my birthday", "my password", "my passcode",
        "my pin", "my otp", "verification code", "aadhaar", "aadhar", "pan ", "passport",
        "card number", "cvv", "account number", "bank", "ssn", "father's name", "mother's name",
        "roll number", "application number", "registration number",
    )

    private val emailValueRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val longDigitsRegex = Regex("""\b\d{8,16}\b""")

    /**
     * Returns a confirmation reason when entering [text] touches personal or sensitive information
     * (name, phone, email, address, DOB, ID numbers, passwords, OTPs, payment details), so the user
     * can explicitly Allow or Cancel before typing proceeds.
     */
    fun typingRisk(
        text: String,
        targetElement: ScreenElement?,
        inObservation: Observation,
        userUtterance: String = "",
    ): String? {
        if (targetElement != null &&
            InputTargetResolver.isSearchInput(targetElement) &&
            !ScreenPrivacyGuard.isSensitiveElement(targetElement)
        ) {
            return null
        }
        if (ScreenPrivacyGuard.blockReason(inObservation.appPackage, inObservation.elements) != null) {
            val label = targetElement?.label
                ?.takeIf { it.isNotBlank() && it != ScreenPrivacyGuard.REDACTED_LABEL }
                ?: targetElement?.identifier?.takeIf { it.isNotBlank() }
                ?: "sensitive field"
            return "Enter personal/sensitive info into $label"
        }
        if (targetElement != null && ScreenPrivacyGuard.isSensitiveElement(targetElement)) {
            return "Enter sensitive info into ${targetElement.identifier.ifBlank { "protected field" }}"
        }
        val fieldDesc = listOfNotNull(targetElement?.label, targetElement?.identifier)
            .joinToString(" ")
            .lowercase()
        val matchedField = personalInfoFieldTokens.firstOrNull { fieldDesc.contains(it) }
        if (matchedField != null) {
            val label = targetElement?.label?.takeIf { it.isNotBlank() } ?: matchedField
            return "Enter personal info ($label)"
        }
        val trimmedText = text.trim()
        val utteranceLower = userUtterance.trim().lowercase()
        val textLooksPersonal = emailValueRegex.containsMatchIn(trimmedText) || longDigitsRegex.containsMatchIn(trimmedText)
        val utteranceLooksPersonal = personalInfoUtteranceTokens.any { utteranceLower.contains(it) }
        if (textLooksPersonal || utteranceLooksPersonal) {
            val targetHint = targetElement?.label?.takeIf { it.isNotBlank() } ?: "this field"
            return "Enter personal info into $targetHint"
        }
        return null
    }

    fun words(text: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var prevLower = false
        for (ch in text) {
            val isWordChar = ch.isLetterOrDigit()
            if (current.isNotEmpty() && (!isWordChar || (ch.isUpperCase() && prevLower))) {
                result += current.toString()
                current.clear()
            }
            if (isWordChar) current.append(ch.lowercaseChar())
            prevLower = ch.isLowerCase()
        }
        if (current.isNotEmpty()) result += current.toString()
        return result
    }
}
