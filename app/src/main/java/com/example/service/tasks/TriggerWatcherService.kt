package com.example.service.tasks

import android.Manifest
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.core.tasks.CallAudioState
import com.example.core.tasks.TaskExecutionCoordinator
import com.example.core.tasks.TriggerEventSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lightweight foreground trigger watcher (specialUse) running ONLY while battery,
 * charger, phone-call, or unlock-waiting scheduled tasks are armed.
 * Keeps Live session, microphone, and screen capture completely closed.
 */
class TriggerWatcherService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var receiversRegistered = false
    private var telephonyRegistered = false
    private var lastCallState: Int = TelephonyManager.CALL_STATE_IDLE
    private var telephonyCallback: Any? = null
    @Suppress("DEPRECATION")
    private var phoneStateListener: PhoneStateListener? = null

    private val eventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    val pct = if (level >= 0 && scale > 0) (level * 100) / scale else null
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL ||
                        plugged != 0
                    scope.launch {
                        TaskExecutionCoordinator.evaluateSignal(
                            context = applicationContext,
                            signal = TriggerEventSignal.BATTERY_UPDATED,
                            overrideBatteryPct = pct,
                            overrideCharging = charging,
                        )
                    }
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    scope.launch {
                        TaskExecutionCoordinator.evaluateSignal(
                            context = applicationContext,
                            signal = TriggerEventSignal.CHARGER_CONNECTED,
                            overrideCharging = true,
                        )
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    scope.launch {
                        TaskExecutionCoordinator.evaluateSignal(
                            context = applicationContext,
                            signal = TriggerEventSignal.CHARGER_DISCONNECTED,
                            overrideCharging = false,
                        )
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    scope.launch {
                        TaskExecutionCoordinator.evaluateSignal(
                            context = applicationContext,
                            signal = TriggerEventSignal.USER_UNLOCKED,
                        )
                    }
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    scope.launch {
                        AlarmPlanner.rescheduleAll(applicationContext)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        registerDynamicReceivers()
        registerCallObserverIfPermitted()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val armedCount = intent?.getIntExtra(EXTRA_ARMED_COUNT, 1) ?: 1
        val detail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty()
        val notification = TaskNotificationHelper.buildWatcherNotification(this, armedCount, detail)
        val started = enterForegroundCompat(notification)
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        registerCallObserverIfPermitted()
        evaluateStickyBatteryDelayed()
        return START_STICKY
    }

    private fun evaluateStickyBatteryDelayed() {
        val batterySticky = runCatching {
            ContextCompat.registerReceiver(
                this,
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.getOrNull() ?: return
        val level = batterySticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batterySticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else null
        val status = batterySticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = batterySticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
        scope.launch {
            kotlinx.coroutines.delay(500L)
            TaskExecutionCoordinator.evaluateSignal(
                context = applicationContext,
                signal = TriggerEventSignal.BATTERY_UPDATED,
                overrideBatteryPct = pct,
                overrideCharging = charging,
            )
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        isRunning = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        isRunning = false
        unregisterDynamicReceivers()
        unregisterCallObserver()
        scope.cancel()
        super.onDestroy()
    }

    private fun enterForegroundCompat(notification: android.app.Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    TaskNotificationHelper.WATCHER_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(TaskNotificationHelper.WATCHER_NOTIFICATION_ID, notification)
            }
            isRunning = true
            true
        } catch (e: Exception) {
            isRunning = false
            Log.w(TAG, "Unable to enter specialUse foreground watcher", e)
            false
        }
    }

    private fun registerDynamicReceivers() {
        if (receiversRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(this, eventReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiversRegistered = true
    }

    private fun unregisterDynamicReceivers() {
        if (!receiversRegistered) return
        runCatching { unregisterReceiver(eventReceiver) }
        receiversRegistered = false
    }

    private fun registerCallObserverIfPermitted() {
        if (telephonyRegistered) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    handleCallTransition(state)
                }
            }
            runCatching {
                tm.registerTelephonyCallback(mainExecutor, cb)
                telephonyCallback = cb
                telephonyRegistered = true
            }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    handleCallTransition(state)
                }
            }
            @Suppress("DEPRECATION")
            runCatching {
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                phoneStateListener = listener
                telephonyRegistered = true
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterCallObserver() {
        if (!telephonyRegistered) return
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (telephonyCallback as? TelephonyCallback)?.let { cb ->
                runCatching { tm.unregisterTelephonyCallback(cb) }
            }
            telephonyCallback = null
        } else {
            phoneStateListener?.let { l ->
                runCatching { tm.listen(l, PhoneStateListener.LISTEN_NONE) }
            }
            phoneStateListener = null
        }
        telephonyRegistered = false
    }

    private fun handleCallTransition(newState: Int) {
        val prev = lastCallState
        lastCallState = newState
        when {
            newState == TelephonyManager.CALL_STATE_RINGING && prev != TelephonyManager.CALL_STATE_RINGING -> {
                scope.launch {
                    TaskExecutionCoordinator.evaluateSignal(
                        context = applicationContext,
                        signal = TriggerEventSignal.CALL_INCOMING,
                        overrideCallState = CallAudioState.RINGING,
                    )
                }
            }
            newState == TelephonyManager.CALL_STATE_IDLE && prev != TelephonyManager.CALL_STATE_IDLE -> {
                scope.launch {
                    TaskExecutionCoordinator.evaluateSignal(
                        context = applicationContext,
                        signal = TriggerEventSignal.CALL_ENDED,
                        overrideCallState = CallAudioState.IDLE,
                    )
                }
            }
        }
    }

    companion object {
        private const val TAG = "TriggerWatcherService"
        private const val EXTRA_ARMED_COUNT = "armed_count"
        private const val EXTRA_DETAIL = "detail"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startOrUpdate(context: Context, armedCount: Int, detail: String) {
            val intent = Intent(context, TriggerWatcherService::class.java).apply {
                putExtra(EXTRA_ARMED_COUNT, armedCount)
                putExtra(EXTRA_DETAIL, detail)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { e ->
                Log.w(TAG, "Unable to start TriggerWatcherService", e)
            }
        }

        fun stop(context: Context) {
            isRunning = false
            runCatching { context.stopService(Intent(context, TriggerWatcherService::class.java)) }
        }
    }
}
