package com.example.service.tasks

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.example.core.tasks.ScheduledTaskRepository
import com.example.core.tasks.TaskExecutionCoordinator
import com.example.core.tasks.TaskStatus
import com.example.core.tasks.TriggerEventSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TaskAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
        val pendingResult: PendingResult? = goAsync()
        val appContext = context.applicationContext
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_APPROVE_LATE_RUN -> {
                        TaskNotificationHelper.cancelAlert(appContext, taskId)
                        TaskExecutionCoordinator.executeTaskById(
                            context = appContext,
                            taskId = taskId,
                            signal = TriggerEventSignal.ALARM_FIRED,
                            isLateApproved = true,
                        )
                    }
                    ACTION_DISMISS_LATE_RUN -> {
                        TaskNotificationHelper.cancelAlert(appContext, taskId)
                        val repo = ScheduledTaskRepository.forContext(appContext)
                        repo.updateNextTrigger(taskId, TaskStatus.PAUSED, null)
                        AlarmPlanner.rescheduleAll(appContext)
                    }
                    else -> {
                        val signalName = intent.getStringExtra(EXTRA_SIGNAL)
                        val signal = runCatching { TriggerEventSignal.valueOf(signalName.orEmpty()) }
                            .getOrDefault(TriggerEventSignal.ALARM_FIRED)
                        TaskExecutionCoordinator.executeTaskById(
                            context = appContext,
                            taskId = taskId,
                            signal = signal,
                            isLateApproved = false,
                        )
                    }
                }
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                pendingResult?.finish()
            }
        }
    }

    companion object {
        private const val WAKE_LOCK_TAG = "stardive:task_alarm_wakelock"
        private const val WAKE_LOCK_TIMEOUT_MS = 120_000L
        const val ACTION_TASK_ALARM = "com.example.action.TASK_ALARM"
        const val ACTION_RETRY_ALARM = "com.example.action.RETRY_ALARM"
        const val ACTION_APPROVE_LATE_RUN = "com.example.action.APPROVE_LATE_RUN"
        const val ACTION_DISMISS_LATE_RUN = "com.example.action.DISMISS_LATE_RUN"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_SIGNAL = "signal"
    }
}
