package com.example.service.tasks

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.tasks.MessageDraftEntity
import com.example.core.tasks.ScheduledTaskEntity

object TaskNotificationHelper {
    const val WATCHER_CHANNEL_ID = "stardive_task_watcher"
    const val ALERTS_CHANNEL_ID = "stardive_task_alerts"
    const val WATCHER_NOTIFICATION_ID = 4301

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val watcher = NotificationChannel(
            WATCHER_CHANNEL_ID,
            "Scheduled Trigger Watcher",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Lightweight background monitor active only while battery, charger, or call triggers are armed."
            setShowBadge(false)
        }
        val alerts = NotificationChannel(
            ALERTS_CHANNEL_ID,
            "Scheduled Task Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Notifications when scheduled tasks trigger, wait for unlock/internet, prepare reply or SMS drafts, or complete."
        }
        nm.createNotificationChannel(watcher)
        nm.createNotificationChannel(alerts)
    }

    fun buildWatcherNotification(context: Context, armedCount: Int, detail: String): Notification {
        ensureChannels(context)
        val openPending = openTasksPendingIntent(context)
        return NotificationCompat.Builder(context, WATCHER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle("Stardive Resting · $armedCount trigger${if (armedCount == 1) "" else "s"} armed")
            .setContentText(detail.ifBlank { "Watching armed triggers without AI or mic" })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .build()
    }

    fun notifyWaitingUnlock(context: Context, task: ScheduledTaskEntity) {
        postAlert(
            context = context,
            notificationId = alertId(task.id),
            title = "Scheduled task ready",
            body = "Phone is locked. Unlock to run: ${task.summary}",
        )
    }

    fun notifyWaitingCall(context: Context, task: ScheduledTaskEntity) {
        postAlert(
            context = context,
            notificationId = alertId(task.id),
            title = "Paused during call",
            body = "Will run after call ends: ${task.summary}",
        )
    }

    fun notifyWaitingLateApproval(context: Context, task: ScheduledTaskEntity, reason: String) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val runIntent = Intent(context, TaskAlarmReceiver::class.java).apply {
            action = TaskAlarmReceiver.ACTION_APPROVE_LATE_RUN
            putExtra(TaskAlarmReceiver.EXTRA_TASK_ID, task.id)
        }
        val dismissIntent = Intent(context, TaskAlarmReceiver::class.java).apply {
            action = TaskAlarmReceiver.ACTION_DISMISS_LATE_RUN
            putExtra(TaskAlarmReceiver.EXTRA_TASK_ID, task.id)
        }
        val runPi = PendingIntent.getBroadcast(
            context,
            (task.id.hashCode() * 31) + 1,
            runIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissPi = PendingIntent.getBroadcast(
            context,
            (task.id.hashCode() * 31) + 2,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, ALERTS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle("Task Waiting: ${task.summary}")
            .setContentText("$reason. Tap Run now when online.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$reason. Ask before running late: ${task.fullInstruction}"))
            .setAutoCancel(true)
            .setContentIntent(openTasksPendingIntent(context))
            .addAction(0, "Run now", runPi)
            .addAction(0, "Dismiss", dismissPi)
            .build()

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(alertId(task.id), notification)
        }
    }

    /** Posts a notification for a reply draft created by a monitored-app scheduled task. */
    fun notifyReplyDraft(context: Context, draft: MessageDraftEntity) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val sendPi = PendingIntent.getBroadcast(
            context,
            (draft.id.hashCode() * 37) + 11,
            Intent(context, NotificationReplyReceiver::class.java).apply {
                action = NotificationReplyReceiver.ACTION_SEND_DRAFT
                putExtra(NotificationReplyReceiver.EXTRA_DRAFT_ID, draft.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val discardPi = PendingIntent.getBroadcast(
            context,
            (draft.id.hashCode() * 37) + 12,
            Intent(context, NotificationReplyReceiver::class.java).apply {
                action = NotificationReplyReceiver.ACTION_DISCARD_DRAFT
                putExtra(NotificationReplyReceiver.EXTRA_DRAFT_ID, draft.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val appLabel = draft.appName.ifBlank { "App" }
        val title = if (draft.safetyBlockReason != null) {
            "Review $appLabel reply to ${draft.recipient}"
        } else {
            "Draft $appLabel reply to ${draft.recipient}"
        }
        val body = buildString {
            append(draft.draftText)
            draft.safetyBlockReason?.let { append("\n($it)") }
        }

        val notification = NotificationCompat.Builder(context, ALERTS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle(title)
            .setContentText(draft.draftText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openHomePendingIntent(context))
            .addAction(0, "Send", sendPi)
            .addAction(0, "Discard", discardPi)
            .build()

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(draftAlertId(draft.id), notification)
        }
    }

    /** Posts a Play-compliant notification tapping directly into the pre-filled SMS composer. */
    fun notifySmsDraftReady(context: Context, idSeed: String, phoneNumber: String, messageBody: String) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return

        val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phoneNumber.trim())}")).apply {
            putExtra("sms_body", messageBody)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openSmsPi = PendingIntent.getActivity(
            context,
            (idSeed.hashCode() * 41) + 5,
            smsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ALERTS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle("SMS draft ready for $phoneNumber")
            .setContentText(messageBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText("To: $phoneNumber\n$messageBody"))
            .setAutoCancel(true)
            .setContentIntent(openSmsPi)
            .addAction(0, "Open SMS", openSmsPi)
            .build()

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(alertId("sms_$idSeed"), notification)
        }
    }

    fun notifyOutcome(context: Context, task: ScheduledTaskEntity, title: String, body: String) {
        postAlert(
            context = context,
            notificationId = alertId(task.id),
            title = title,
            body = body,
        )
    }

    fun postCustomReminder(context: Context, idSeed: String, title: String, body: String) {
        postAlert(
            context = context,
            notificationId = alertId(idSeed),
            title = title,
            body = body,
        )
    }

    fun cancelAlert(context: Context, taskId: String) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(alertId(taskId))
        }
    }

    fun cancelDraftAlert(context: Context, draftId: String) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(draftAlertId(draftId))
        }
    }

    private fun postAlert(context: Context, notificationId: Int, title: String, body: String) {
        ensureChannels(context)
        if (!canPostNotifications(context)) return
        val notification = NotificationCompat.Builder(context, ALERTS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openTasksPendingIntent(context))
            .build()
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(notificationId, notification)
        }
    }

    private fun openTasksPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_TASKS, true)
        }
        return PendingIntent.getActivity(
            context,
            4309,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openHomePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            4310,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun alertId(taskId: String): Int = 5000 + (taskId.hashCode() and 0x0FFF)
    private fun draftAlertId(draftId: String): Int = 9000 + (draftId.hashCode() and 0x0FFF)

    const val EXTRA_OPEN_TASKS = "open_tasks_screen"
    const val EXTRA_WAKE_LISTENING_HOST = "wake_listening_host"
}
