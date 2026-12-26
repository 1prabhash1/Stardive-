package com.example.core.tasks

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import com.example.core.agentloop.RiskGate
import com.example.core.protocol.Action
import com.example.core.protocol.AppWebFallback
import com.example.core.protocol.Observation
import com.example.service.StardiveAccessibilityService
import com.example.service.tasks.TaskNotificationHelper
import kotlinx.coroutines.delay

data class StepExecutionResult(
    val succeeded: Boolean,
    val message: String,
)

/**
 * Runs deterministic saved steps completely offline with ZERO AI or network calls.
 * Strictly Google Play compliant: alarms use AlarmClock.ACTION_SET_ALARM (normal SET_ALARM perm)
 * and SMS drafts open the pre-filled Messages app via Intent.ACTION_SENDTO (smsto:).
 */
object OfflineStepRunner {

    suspend fun run(
        context: Context,
        task: ScheduledTaskEntity,
        steps: List<SavedActionStep>,
        onConfirmRisk: suspend (String) -> Boolean,
    ): StepExecutionResult {
        if (steps.isEmpty()) {
            return StepExecutionResult(false, "No offline steps saved for this task.")
        }

        val accessibility = StardiveAccessibilityService.instance.value
        val outcomes = mutableListOf<String>()

        for (step in steps) {
            when (step) {
                is SavedActionStep.NotifyStep -> {
                    TaskNotificationHelper.postCustomReminder(
                        context = context,
                        idSeed = task.id,
                        title = step.title.ifBlank { task.summary },
                        body = step.body.ifBlank { task.fullInstruction },
                    )
                    outcomes += "Posted reminder: ${step.body}"
                }

                is SavedActionStep.SetAlarmStep -> {
                    val ok = launchOfflineAlarm(context, step)
                    if (!ok) {
                        return StepExecutionResult(
                            false,
                            "No Clock app available to set alarm for %02d:%02d.".format(step.hour24, step.minute),
                        )
                    }
                    outcomes += "Set alarm for ${formatAlarmTime(step.hour24, step.minute)}"
                }

                is SavedActionStep.SmsDraftStep -> {
                    val ok = openPreFilledSms(context, step.phoneNumber, step.messageBody)
                    TaskNotificationHelper.notifySmsDraftReady(
                        context = context,
                        idSeed = task.id,
                        phoneNumber = step.phoneNumber,
                        messageBody = step.messageBody,
                    )
                    val memory = AssistantMemoryRepository.forContext(context.applicationContext)
                    val existingDraft = memory.getDraftByTaskId(task.id)
                    if (existingDraft != null) {
                        memory.updateDraftStatus(
                            existingDraft.id,
                            if (ok) MessageDraftEntity.DRAFT_STATUS_OPENED else MessageDraftEntity.DRAFT_STATUS_PENDING,
                        )
                    }
                    outcomes += if (ok) {
                        "Opened pre-filled SMS to ${step.phoneNumber}"
                    } else {
                        "Prepared SMS draft notification for ${step.phoneNumber}"
                    }
                }

                is SavedActionStep.OpenAppStep -> {
                    val obs = accessibility?.observe(includeImage = false)
                        ?: Observation(null, 1080.0, 2400.0, emptyList())
                    val risk = RiskGate.risk(Action.Open(step.appName), obs)
                    if (risk != null) {
                        val approved = onConfirmRisk(risk)
                        if (!approved) {
                            return StepExecutionResult(false, "User declined opening ${step.appName}")
                        }
                    }

                    if (accessibility != null) {
                        accessibility.openAppWithFallback(step.appName, obs, query = step.query)
                        delay(450L)
                        accessibility.observe(includeImage = false)
                        delay(300L)
                        val check2 = accessibility.observe(includeImage = false)
                        val changed = check2.appPackage.isNotBlank() && check2.appPackage != context.packageName
                        outcomes += if (changed) {
                            "Opened ${step.appName} (${check2.appPackage})"
                        } else {
                            "Launched ${step.appName}"
                        }
                    } else {
                        val launched = launchAppWithoutAccessibility(context, step.appName)
                        if (!launched) {
                            return StepExecutionResult(
                                false,
                                "App \"${step.appName}\" not found and Accessibility Control is off.",
                            )
                        }
                        outcomes += "Opened ${step.appName}"
                    }
                }

                SavedActionStep.HomeStep -> {
                    if (accessibility == null) {
                        return StepExecutionResult(false, "Accessibility Control is required for Home.")
                    }
                    val obs = accessibility.observe(includeImage = false)
                    accessibility.perform(Action.Home, obs)
                    delay(300L)
                    outcomes += "Went Home"
                }

                SavedActionStep.BackStep -> {
                    if (accessibility == null) {
                        return StepExecutionResult(false, "Accessibility Control is required for Back.")
                    }
                    val obs = accessibility.observe(includeImage = false)
                    accessibility.perform(Action.Back, obs)
                    delay(300L)
                    outcomes += "Pressed Back"
                }
            }
        }
        return StepExecutionResult(true, outcomes.joinToString("; "))
    }

    /** Builds the Play-policy-compliant ACTION_SENDTO smsto: intent (zero SEND_SMS needed). */
    fun buildSmsDraftIntent(phoneNumber: String, messageBody: String): Intent {
        val cleanNum = phoneNumber.trim()
        return Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(cleanNum)}")).apply {
            putExtra("sms_body", messageBody)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openPreFilledSms(context: Context, phoneNumber: String, messageBody: String): Boolean =
        runCatching {
            val intent = buildSmsDraftIntent(phoneNumber, messageBody)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

    /** Builds the standard Android Clock intent using normal SET_ALARM permission. */
    fun buildSetAlarmIntent(step: SavedActionStep.SetAlarmStep, skipUi: Boolean = true): Intent =
        Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, step.hour24.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, step.minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            if (step.label.isNotBlank()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, step.label)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun launchOfflineAlarm(context: Context, step: SavedActionStep.SetAlarmStep): Boolean {
        val silent = buildSetAlarmIntent(step, skipUi = true)
        if (runCatching { context.startActivity(silent); true }.getOrDefault(false)) {
            return true
        }
        val visible = buildSetAlarmIntent(step, skipUi = false)
        return runCatching { context.startActivity(visible); true }.getOrDefault(false)
    }

    fun formatAlarmTime(hour24: Int, minute: Int): String {
        val amPm = if (hour24 >= 12) "PM" else "AM"
        val h12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return "%d:%02d %s".format(h12, minute, amPm)
    }

    private fun launchAppWithoutAccessibility(context: Context, requestedName: String): Boolean {
        val pm = context.packageManager
        val trimmed = requestedName.trim()
        val canonical = AppWebFallback.canonicalAppName(trimmed)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList())
        val match = apps.firstOrNull {
            val lbl = it.loadLabel(pm).toString()
            lbl.equals(trimmed, ignoreCase = true) || lbl.equals(canonical, ignoreCase = true)
        } ?: apps.firstOrNull {
            val lbl = it.loadLabel(pm).toString().lowercase()
            lbl.contains(trimmed.lowercase()) || (canonical.length >= 3 && lbl.contains(canonical.lowercase()))
        }
        val pkg = match?.activityInfo?.packageName
            ?: AppWebFallback.knownPackagesFor(trimmed).firstOrNull { pm.getLaunchIntentForPackage(it) != null }
            ?: return false
        val launch = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }
}
