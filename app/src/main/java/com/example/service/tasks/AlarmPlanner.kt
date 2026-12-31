package com.example.service.tasks

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.core.tasks.ScheduledTaskEntity
import com.example.core.tasks.ScheduledTaskRepository
import com.example.core.tasks.TaskStatus
import com.example.core.tasks.TriggerCodec
import com.example.core.tasks.TriggerEvaluator
import com.example.core.tasks.TriggerEventSignal
import com.example.core.tasks.TriggerNode
import kotlinx.coroutines.runBlocking

object AlarmPlanner {
    private const val TAG = "AlarmPlanner"

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(true)
        } else {
            true
        }
    }

    fun getSystemNextAlarmMs(context: Context): Long? {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        return runCatching {
            val info = am.nextAlarmClock ?: return null
            if (info.showIntent?.creatorPackage == context.packageName) null else info.triggerTime
        }.getOrNull()
    }

    fun scheduleTaskAlarm(
        context: Context,
        task: ScheduledTaskEntity,
        triggerAtMs: Long,
        isRetry: Boolean = false,
        useAlarmClock: Boolean = true,
    ) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = buildAlarmPendingIntent(context, task.id, isRetry = isRetry)
        val safeTriggerAt = triggerAtMs.coerceAtLeast(System.currentTimeMillis() + 1_000L)

        runCatching {
            val exactAllowed = canScheduleExactAlarms(context)
            when {
                exactAllowed && useAlarmClock && !isRetry -> {
                    val showIntent = buildShowTasksPendingIntent(context, task.id)
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(safeTriggerAt, showIntent), pending)
                }
                exactAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTriggerAt, pending)
                }
                exactAllowed -> {
                    am.setExact(AlarmManager.RTC_WAKEUP, safeTriggerAt, pending)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTriggerAt, pending)
                }
                else -> {
                    am.set(AlarmManager.RTC_WAKEUP, safeTriggerAt, pending)
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed scheduling alarm for task ${task.id}", e)
        }
    }

    fun cancelTaskAlarm(context: Context, taskId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            am.cancel(buildAlarmPendingIntent(context, taskId, isRetry = false))
            am.cancel(buildAlarmPendingIntent(context, taskId, isRetry = true))
        }
    }

    /**
     * Synchronizes all Room tasks with AlarmManager AND starts/stops TriggerWatcherService
     * so the foreground watcher stays active ONLY while battery, charger, call, or unlock-waiting tasks exist.
     */
    suspend fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        val repo = ScheduledTaskRepository.forContext(appContext)
        repo.recoverInterruptedRuns()

        val now = System.currentTimeMillis()
        val systemNextAlarm = getSystemNextAlarmMs(appContext)
        val allTasks = repo.getAllTasks()
        val hasNextAlarmWatcher = allTasks.any { task ->
            val st = TaskStatus.fromWire(task.status)
            if (!st.keepsArmed) return@any false
            val trig = TriggerCodec.decodeJsonString(task.triggerJson, task.createdAtMs) ?: return@any false
            TriggerEvaluator.hasNextAlarmComponent(trig)
        }

        var watcherNeededCount = 0
        var firstWatcherLabel = ""
        val monitoredNotifTargets = mutableListOf<com.example.service.StardiveNotificationListenerService.MonitoredTarget>()

        for (task in allTasks) {
            val status = TaskStatus.fromWire(task.status)
            if (!status.keepsArmed) {
                cancelTaskAlarm(appContext, task.id)
                continue
            }

            if (task.expiresAtMs != null && now > task.expiresAtMs) {
                cancelTaskAlarm(appContext, task.id)
                repo.updateNextTrigger(task.id, TaskStatus.EXPIRED, task.nextTriggerAtMs)
                continue
            }

            val trigger = TriggerCodec.decodeJsonString(task.triggerJson, task.createdAtMs) ?: continue
            val nextAt = when {
                TriggerEvaluator.hasNextAlarmComponent(trigger) ->
                    TriggerEvaluator.nextTimedTriggerMs(trigger, systemNextAlarm, now)
                trigger is TriggerNode.Cron ->
                    task.nextTriggerAtMs?.takeIf { it > now } ?: TriggerEvaluator.nextTimedTriggerMs(trigger, systemNextAlarm, now)
                else -> task.nextTriggerAtMs ?: TriggerEvaluator.nextTimedTriggerMs(trigger, systemNextAlarm, now)
            }

            if (nextAt != null && TriggerEvaluator.hasTimeComponent(trigger)) {
                if (nextAt != task.nextTriggerAtMs) {
                    repo.updateNextTrigger(task.id, status, nextAt)
                }
                scheduleTaskAlarm(
                    context = appContext,
                    task = task,
                    triggerAtMs = nextAt,
                    isRetry = false,
                    useAlarmClock = !hasNextAlarmWatcher,
                )
            }

            if (TriggerEvaluator.hasNotificationComponent(trigger)) {
                monitoredNotifTargets += com.example.service.StardiveNotificationListenerService
                    .monitoredTargetsFromTask(task.id, trigger)
            }

            val needsWatcher = TriggerEvaluator.requiresWatcherService(trigger) ||
                status == TaskStatus.WAITING_UNLOCK ||
                status == TaskStatus.WAITING_CALL
            if (needsWatcher) {
                watcherNeededCount++
                if (firstWatcherLabel.isEmpty()) {
                    firstWatcherLabel = task.summary
                }
            }
        }

        // Strict task-only monitoring gate: zero apps monitored when no notification tasks are armed.
        com.example.service.StardiveNotificationListenerService.syncMonitoredTargets(appContext, monitoredNotifTargets)

        if (watcherNeededCount > 0) {
            TriggerWatcherService.startOrUpdate(appContext, watcherNeededCount, firstWatcherLabel)
        } else {
            TriggerWatcherService.stop(appContext)
        }
    }

    fun rescheduleAllBlocking(context: Context) {
        runBlocking { rescheduleAll(context) }
    }

    private fun buildShowTasksPendingIntent(context: Context, taskId: String): PendingIntent {
        val launchIntent = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(TaskAlarmReceiver.EXTRA_TASK_ID, taskId)
        }
        val reqCode = 2_000_000 + (taskId.hashCode() and 0x7FFFFFF)
        return PendingIntent.getActivity(
            context,
            reqCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildAlarmPendingIntent(context: Context, taskId: String, isRetry: Boolean): PendingIntent {
        val intent = Intent(context, TaskAlarmReceiver::class.java).apply {
            action = if (isRetry) TaskAlarmReceiver.ACTION_RETRY_ALARM else TaskAlarmReceiver.ACTION_TASK_ALARM
            putExtra(TaskAlarmReceiver.EXTRA_TASK_ID, taskId)
            putExtra(
                TaskAlarmReceiver.EXTRA_SIGNAL,
                if (isRetry) TriggerEventSignal.ALARM_FIRED.name else TriggerEventSignal.ALARM_FIRED.name,
            )
        }
        val reqCode = (taskId.hashCode() and 0x7FFFFFF) + if (isRetry) 1_000_000 else 0
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
