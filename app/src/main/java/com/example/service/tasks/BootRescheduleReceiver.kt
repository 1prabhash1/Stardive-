package com.example.service.tasks

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.example.core.tasks.ScheduledTaskRepository
import com.example.core.tasks.TaskExecutionCoordinator
import com.example.core.tasks.TriggerCodec
import com.example.core.tasks.TriggerEvaluator
import com.example.core.tasks.TriggerEventSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootRescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        val pendingResult: PendingResult? = goAsync()
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmPlanner.rescheduleAll(appContext)

                if (action == AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED ||
                    action == Intent.ACTION_BOOT_COMPLETED ||
                    action == Intent.ACTION_MY_PACKAGE_REPLACED
                ) {
                    val now = System.currentTimeMillis()
                    val repo = ScheduledTaskRepository.forContext(appContext)
                    val armed = repo.getActiveWatcherTasks()
                    for (task in armed) {
                        val trigger = TriggerCodec.decodeJsonString(task.triggerJson, task.createdAtMs) ?: continue
                        if (TriggerEvaluator.hasTimeComponent(trigger)) {
                            val nextAt = task.nextTriggerAtMs ?: TriggerEvaluator.nextTimedTriggerMs(
                                trigger,
                                AlarmPlanner.getSystemNextAlarmMs(appContext),
                            )
                            if (nextAt != null && nextAt <= now && (task.expiresAtMs == null || now <= task.expiresAtMs)) {
                                // Fire overdue tasks missed across reboot/update cleanly through coordinator.
                                val sig = if (TriggerEvaluator.hasNextAlarmComponent(trigger)) {
                                    TriggerEventSignal.NEXT_ALARM_FIRED
                                } else {
                                    TriggerEventSignal.ALARM_FIRED
                                }
                                TaskExecutionCoordinator.executeTaskById(appContext, task.id, signal = sig)
                            }
                        }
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
        private const val WAKE_LOCK_TAG = "stardive:boot_reschedule_wakelock"
        private const val WAKE_LOCK_TIMEOUT_MS = 120_000L
    }
}
