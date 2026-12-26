package com.example.core.tasks

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

interface SnapshotSource {
    fun capture(overrideBatteryPct: Int? = null, overrideCharging: Boolean? = null, overrideCallState: CallAudioState? = null): DeviceTriggerSnapshot
}

class AndroidSnapshotSource(private val context: Context) : SnapshotSource {

    override fun capture(
        overrideBatteryPct: Int?,
        overrideCharging: Boolean?,
        overrideCallState: CallAudioState?,
    ): DeviceTriggerSnapshot {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val batteryMgr = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pctFromIntent = batteryIntent?.let { intent ->
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) (level * 100) / scale else -1
        } ?: -1
        val pctFromMgr = batteryMgr?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 } ?: -1
        val batteryPct = overrideBatteryPct ?: pctFromIntent.takeIf { it in 0..100 } ?: pctFromMgr

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = overrideCharging ?: (
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                plugged != 0
            )

        val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val audioMode = audioMgr?.mode ?: AudioManager.MODE_NORMAL
        val telephonyState = readTelephonyState()
        val callState = overrideCallState ?: when {
            telephonyState == TelephonyManager.CALL_STATE_RINGING || audioMode == AudioManager.MODE_RINGTONE ->
                CallAudioState.RINGING
            telephonyState == TelephonyManager.CALL_STATE_OFFHOOK ||
                audioMode == AudioManager.MODE_IN_CALL ||
                audioMode == AudioManager.MODE_IN_COMMUNICATION ->
                CallAudioState.OFFHOOK
            else -> CallAudioState.IDLE
        }

        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val nextAlarmMs = runCatching { alarmMgr?.nextAlarmClock?.triggerTime }.getOrNull()

        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isLocked = (km?.isKeyguardLocked == true) || (pm?.isInteractive == false)
        val batterySaverOn = pm?.isPowerSaveMode == true

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val isOnline = isNetworkAvailable(cm)

        return DeviceTriggerSnapshot(
            nowMs = System.currentTimeMillis(),
            batteryPercent = batteryPct,
            isCharging = charging,
            callState = callState,
            nextAlarmTriggerMs = nextAlarmMs,
            isOnline = isOnline,
            isLocked = isLocked,
            inActiveCall = callState != CallAudioState.IDLE,
            batterySaverOn = batterySaverOn,
        )
    }

    @Suppress("DEPRECATION")
    private fun readTelephonyState(): Int {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return TelephonyManager.CALL_STATE_IDLE
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return TelephonyManager.CALL_STATE_IDLE
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // In S+, without active TelephonyCallback, AudioManager handles active calls and this fallback safely reads idle/non-idle where allowed.
                tm.callState
            } else {
                tm.callState
            }
        }.getOrDefault(TelephonyManager.CALL_STATE_IDLE)
    }

    private fun isNetworkAvailable(cm: ConnectivityManager?): Boolean {
        if (cm == null) return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }
}
