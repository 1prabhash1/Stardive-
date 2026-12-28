package com.example.core.offline

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import com.example.core.protocol.Action
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScrollDirection
import com.example.core.safety.ScreenPrivacyGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Runs phone control and chat strictly offline:
 * - Zero cloud/network calls
 * - Never switches to Online mode by itself
 * - Fixed rules FIRST (open app, call, alarm, torch, volume, home, back, scroll, read screen)
 * - Uses local `llama.cpp` GGUF model for everything else
 * - Always confirms before call, send, delete, or pay
 * - Never reads or types passwords or OTPs
 * - Logs every action locally under `noBackupFilesDir/offline_logs/`
 */
class OfflineAgentController(
    private val context: Context,
    private val phone: PhoneControl,
    private val llmEngine: OfflineLlmEngine,
    private val confirmAction: suspend (String) -> Boolean,
    private val onSpeak: (String) -> Unit,
    private val onCaption: (String) -> Unit,
    private val onStatus: (String, String) -> Unit,
) {

    @Volatile
    private var cancelled = false

    fun cancelActive() {
        cancelled = true
    }

    suspend fun handleUtterance(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        cancelled = false

        // Stage 1: Fixed rules first (instant, works even without LLM warm-up)
        val rule = OfflineFixedRuleParser.parse(text)
        if (rule != null) {
            executeRule(rule)
            return
        }

        // Stage 2: Check for risky intent before invoking model
        if (OfflineSafetyGuard.requiresConfirmation(text)) {
            onStatus("Confirming", "Waiting for approval…")
            val approved = confirmAction("Confirm offline action: \"$text\"?")
            if (!approved || cancelled) {
                OfflineActionLogStore.append(context, "SAFETY", "Cancelled: $text", "CANCELLED")
                reply("Cancelled.")
                return
            }
        }

        // Stage 3: Invoke local llama.cpp GGUF model (never cloud!)
        val modelId = OfflineModeStore.current(context).selectedModelId
            ?: OfflineModelCatalog.downloadedModelIds(context).firstOrNull()
        val spec = OfflineModelCatalog.findSpec(modelId)
        if (spec == null) {
            OfflineActionLogStore.append(context, "MODEL", "No offline GGUF model installed", "ERROR")
            reply("No offline model is downloaded yet. Open Settings → Engine Setup to install one.")
            return
        }

        onStatus("Thinking offline", spec.shortName)
        val obs = runCatching { phone.observe(includeImage = false) }.getOrNull()
        val privacyBlocked = obs?.privacyBlockedReason != null
        val screenLines = if (obs != null && !privacyBlocked) {
            OfflineSafetyGuard.sanitizeScreenText(obs.elements)
        } else {
            emptyList()
        }

        val systemPrompt = buildString {
            append("You are Stardive Offline, a concise on-device Android assistant. ")
            append("Never ask for passwords or OTPs. ")
            append("If a phone action is needed, reply with ONE line using one of: ")
            append("OPEN: <app>, SCROLL: down|up, BACK, HOME, TAP: <element_number>, TYPE: <element_number>|<text>, ")
            append("or answer directly in 1-2 short sentences.")
        }
        val userPrompt = buildString {
            append("User: ").append(text)
            if (privacyBlocked) {
                append("\nScreen: [Protected credential/payment screen redacted]")
            } else if (screenLines.isNotEmpty()) {
                append("\nVisible controls:\n")
                append(screenLines.take(20).joinToString("\n"))
            }
        }

        try {
            val response = llmEngine.generate(spec, systemPrompt, userPrompt, maxTokens = 160)
            if (cancelled) return
            val modelText = response.text.trim()
            if (modelText.isEmpty()) {
                OfflineActionLogStore.append(context, "MODEL", "Empty reply for: $text", "ERROR")
                reply("Sorry, I didn't get an answer. Try rephrasing.")
                return
            }
            dispatchModelOutput(modelText, obs, privacyBlocked)
        } catch (_: CancellationException) {
            OfflineActionLogStore.append(context, "MODEL", "Stopped by user", "CANCELLED")
        } catch (t: Throwable) {
            val msg = t.localizedMessage ?: "Offline model error."
            OfflineActionLogStore.append(context, "MODEL", msg, "ERROR")
            reply("Offline model error: $msg")
        }
    }

    private suspend fun executeRule(rule: FixedOfflineCommand) {
        when (rule) {
            FixedOfflineCommand.Stop -> {
                cancelled = true
                OfflineActionLogStore.append(context, "RULE", "Stop", "OK")
                reply("Stopped.")
            }
            FixedOfflineCommand.GoHome -> {
                val obs = phone.observe(includeImage = false)
                phone.perform(Action.Home, obs)
                OfflineActionLogStore.append(context, "RULE", "Go Home", "OK")
                reply("Going home.")
            }
            FixedOfflineCommand.GoBack -> {
                val obs = phone.observe(includeImage = false)
                phone.perform(Action.Back, obs)
                OfflineActionLogStore.append(context, "RULE", "Go Back", "OK")
                reply("Going back.")
            }
            is FixedOfflineCommand.Scroll -> {
                val obs = phone.observe(includeImage = false)
                phone.perform(Action.Scroll(rule.direction), obs)
                OfflineActionLogStore.append(context, "RULE", "Scroll ${rule.direction.wire}", "OK")
                reply("Scrolled ${rule.direction.wire}.")
            }
            is FixedOfflineCommand.OpenApp -> {
                val obs = phone.observe(includeImage = false)
                phone.perform(Action.Open(rule.appName), obs)
                OfflineActionLogStore.append(context, "RULE", "Open ${rule.appName}", "OK")
                reply("Opening ${rule.appName}.")
            }
            is FixedOfflineCommand.SetTorch -> {
                val ok = setTorchEnabled(rule.enabled)
                OfflineActionLogStore.append(
                    context,
                    "RULE",
                    if (rule.enabled) "Torch ON" else "Torch OFF",
                    if (ok) "OK" else "ERROR",
                )
                reply(if (ok) (if (rule.enabled) "Flashlight turned on." else "Flashlight turned off.") else "Could not toggle flashlight on this device.")
            }
            is FixedOfflineCommand.SetVolume -> {
                val msg = adjustVolume(rule.direction, rule.percent)
                OfflineActionLogStore.append(context, "RULE", "Volume: $msg", "OK")
                reply(msg)
            }
            is FixedOfflineCommand.SetAlarm -> {
                val ok = setSystemAlarm(rule.hour24, rule.minute, rule.label)
                val label = String.format(Locale.US, "%02d:%02d", rule.hour24, rule.minute)
                OfflineActionLogStore.append(context, "RULE", "Set alarm $label", if (ok) "OK" else "ERROR")
                reply(if (ok) "Alarm set for $label." else "Could not open clock alarm app.")
            }
            is FixedOfflineCommand.Call -> {
                onStatus("Confirming", "Call ${rule.target}")
                val approved = confirmAction("Place a phone call to ${rule.target}?")
                if (!approved || cancelled) {
                    OfflineActionLogStore.append(context, "SAFETY", "Call ${rule.target}", "CANCELLED")
                    reply("Call cancelled.")
                    return
                }
                val ok = placeCallOrDial(rule.target)
                OfflineActionLogStore.append(context, "RULE", "Call ${rule.target}", if (ok) "OK" else "ERROR")
                reply(if (ok) "Opening dialer for ${rule.target}." else "Could not open phone dialer.")
            }
            FixedOfflineCommand.ReadScreen -> {
                val obs = phone.observe(includeImage = false)
                if (obs.privacyBlockedReason != null) {
                    OfflineActionLogStore.append(context, "SAFETY", "Read screen blocked (sensitive/password)", "BLOCKED")
                    reply("This screen contains passwords, OTPs, or payment details, so I won't read it.")
                    return
                }
                val labels = OfflineSafetyGuard.sanitizeScreenText(obs.elements)
                    .map { it.substringAfter(": ").trim() }
                    .distinct()
                    .take(10)
                if (labels.isEmpty()) {
                    OfflineActionLogStore.append(context, "RULE", "Read screen (empty)", "OK")
                    reply("I don't see any readable text on screen.")
                } else {
                    val spoken = "On screen: ${labels.joinToString(", ")}."
                    OfflineActionLogStore.append(context, "RULE", "Read screen (${labels.size} items)", "OK")
                    reply(spoken)
                }
            }
        }
    }

    private suspend fun dispatchModelOutput(
        output: String,
        obs: com.example.core.protocol.Observation?,
        privacyBlocked: Boolean,
    ) {
        val firstLine = output.lineSequence().firstOrNull()?.trim().orEmpty()
        val upper = firstLine.uppercase(Locale.ROOT)

        when {
            upper.startsWith("OPEN:") -> {
                val app = firstLine.substringAfter(':').trim()
                if (app.isNotEmpty() && obs != null) {
                    phone.perform(Action.Open(app), obs)
                    OfflineActionLogStore.append(context, "MODEL", "Open $app", "OK")
                    reply("Opening $app.")
                    return
                }
            }
            upper == "HOME" && obs != null -> {
                phone.perform(Action.Home, obs)
                OfflineActionLogStore.append(context, "MODEL", "Home", "OK")
                reply("Going home.")
                return
            }
            upper == "BACK" && obs != null -> {
                phone.perform(Action.Back, obs)
                OfflineActionLogStore.append(context, "MODEL", "Back", "OK")
                reply("Going back.")
                return
            }
            upper.startsWith("SCROLL:") && obs != null -> {
                val dir = ScrollDirection.parse(firstLine.substringAfter(':').trim()) ?: ScrollDirection.DOWN
                phone.perform(Action.Scroll(dir), obs)
                OfflineActionLogStore.append(context, "MODEL", "Scroll ${dir.wire}", "OK")
                reply("Scrolled ${dir.wire}.")
                return
            }
            upper.startsWith("TAP:") && obs != null -> {
                val idx = firstLine.substringAfter(':').trim().toIntOrNull()
                val el = idx?.let { obs.element(it) }
                if (el != null) {
                    if (ScreenPrivacyGuard.isSensitiveElement(el)) {
                        OfflineActionLogStore.append(context, "SAFETY", "Blocked tap on password/OTP", "BLOCKED")
                        reply("Blocked: I never tap password or OTP fields.")
                        return
                    }
                    if (OfflineSafetyGuard.requiresConfirmation(el.label)) {
                        val ok = confirmAction("Tap \"${el.label}\"?")
                        if (!ok || cancelled) {
                            OfflineActionLogStore.append(context, "SAFETY", "Tap ${el.label}", "CANCELLED")
                            reply("Cancelled.")
                            return
                        }
                    }
                    phone.perform(Action.Tap(el.index), obs)
                    OfflineActionLogStore.append(context, "MODEL", "Tap #${el.index} ${el.label}", "OK")
                    reply("Tapped ${el.label}.")
                    return
                }
            }
            upper.startsWith("TYPE:") && obs != null -> {
                val payload = firstLine.substringAfter(':')
                val idx = payload.substringBefore('|').trim().toIntOrNull()
                val toType = payload.substringAfter('|', "").trim()
                val el = idx?.let { obs.element(it) }
                if (privacyBlocked) {
                    OfflineActionLogStore.append(context, "SAFETY", "Blocked type on protected screen", "BLOCKED")
                    reply("Blocked: I never type on password or payment screens.")
                    return
                }
                val block = OfflineSafetyGuard.isTypingBlocked(el, toType)
                if (block != null) {
                    OfflineActionLogStore.append(context, "SAFETY", block, "BLOCKED")
                    reply(block)
                    return
                }
                if (toType.isNotEmpty()) {
                    phone.perform(Action.Type(text = toType, element = el?.index), obs)
                    OfflineActionLogStore.append(context, "MODEL", "Typed text into #${el?.index ?: "focused"}", "OK")
                    reply("Typed that.")
                    return
                }
            }
        }

        OfflineActionLogStore.append(context, "MODEL", "Reply: ${output.take(80)}", "OK")
        reply(output)
    }

    private fun reply(message: String) {
        onCaption(message)
        onStatus("Offline Ready", message.take(50))
        onSpeak(message)
    }

    private fun setTorchEnabled(enabled: Boolean): Boolean = runCatching {
        val cm = context.getSystemService(CameraManager::class.java) ?: return false
        val camId = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return false
        cm.setTorchMode(camId, enabled)
        true
    }.getOrDefault(false)

    private fun adjustVolume(action: VolumeAction, percent: Int?): String = runCatching {
        val am = context.getSystemService(AudioManager::class.java) ?: return "Volume unavailable."
        when (action) {
            VolumeAction.UP -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "Volume raised."
            }
            VolumeAction.DOWN -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "Volume lowered."
            }
            VolumeAction.MUTE -> {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                "Volume muted."
            }
            VolumeAction.SET_PERCENT -> {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = ((percent ?: 50).coerceIn(0, 100) * max) / 100
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                "Volume set to ${percent ?: 50}%."
            }
        }
    }.getOrDefault("Unable to adjust volume.")

    private suspend fun setSystemAlarm(hour24: Int, minute: Int, label: String): Boolean =
        withContext(Dispatchers.Main) {
            runCatching {
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour24)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }

    private suspend fun placeCallOrDial(target: String): Boolean =
        withContext(Dispatchers.Main) {
            runCatching {
                val digits = target.filter { it.isDigit() || it == '+' }
                val uri = if (digits.length >= 3) Uri.parse("tel:$digits") else Uri.parse("tel:")
                val intent = Intent(Intent.ACTION_DIAL, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
}
