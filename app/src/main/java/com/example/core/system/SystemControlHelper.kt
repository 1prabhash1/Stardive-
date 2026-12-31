package com.example.core.system

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import org.json.JSONObject

/**
 * Play-policy-compliant Android system settings & hardware controller.
 *
 * Uses official Android Settings Panels (API 29+), direct system intents,
 * AudioManager, CameraManager torch mode, and user-granted DND / Write-Settings
 * privileges—without deprecated Wi-Fi toggles or restricted permissions.
 */
object SystemControlHelper {

    data class DeviceStatusSnapshot(
        val wifiConnected: Boolean,
        val bluetoothEnabled: Boolean,
        val dndEnabled: Boolean,
        val dndPermissionGranted: Boolean,
        val writeSettingsGranted: Boolean,
        val locationEnabled: Boolean,
        val batteryPercent: Int,
        val isCharging: Boolean,
        val mediaVolumePercent: Int,
        val ringVolumePercent: Int,
        val brightnessPercent: Int,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("wifiConnected", wifiConnected)
            .put("bluetoothEnabled", bluetoothEnabled)
            .put("dndEnabled", dndEnabled)
            .put("dndPermissionGranted", dndPermissionGranted)
            .put("writeSettingsGranted", writeSettingsGranted)
            .put("locationEnabled", locationEnabled)
            .put("batteryPercent", batteryPercent)
            .put("isCharging", isCharging)
            .put("mediaVolumePercent", mediaVolumePercent)
            .put("ringVolumePercent", ringVolumePercent)
            .put("brightnessPercent", brightnessPercent)
    }

    @Volatile
    private var torchEnabled: Boolean = false

    fun readDeviceStatus(context: Context): DeviceStatusSnapshot {
        val appCtx = context.applicationContext
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val wifiConnected = runCatching {
            val active = cm?.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)

        val btManager = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btEnabled = runCatching { btManager?.adapter?.isEnabled == true }.getOrDefault(false)

        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val dndGranted = nm?.isNotificationPolicyAccessGranted == true
        val dndEnabled = runCatching {
            val filter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
            filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }.getOrDefault(false)

        val writeSettingsGranted = Settings.System.canWrite(appCtx)

        val lm = appCtx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locationEnabled = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm?.isLocationEnabled == true
            } else {
                lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                    lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
            }
        }.getOrDefault(false)

        val bm = appCtx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: -1
        val charging = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            bm?.isCharging == true
        } else {
            false
        }

        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mediaPct = streamPercent(am, AudioManager.STREAM_MUSIC)
        val ringPct = streamPercent(am, AudioManager.STREAM_RING)

        val brightnessRaw = runCatching {
            Settings.System.getInt(appCtx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        }.getOrDefault(128)
        val brightnessPct = ((brightnessRaw.coerceIn(0, 255) / 255f) * 100f).toInt()

        return DeviceStatusSnapshot(
            wifiConnected = wifiConnected,
            bluetoothEnabled = btEnabled,
            dndEnabled = dndEnabled,
            dndPermissionGranted = dndGranted,
            writeSettingsGranted = writeSettingsGranted,
            locationEnabled = locationEnabled,
            batteryPercent = batteryPct,
            isCharging = charging,
            mediaVolumePercent = mediaPct,
            ringVolumePercent = ringPct,
            brightnessPercent = brightnessPct,
        )
    }

    /**
     * Handles `toggle_system_setting` requests cleanly via Settings Panels, direct hardware APIs,
     * or OS permission screens.
     */
    fun executeToggle(
        context: Context,
        setting: String,
        action: String = "toggle",
        value: Int? = null,
    ): JSONObject {
        val appCtx = context.applicationContext
        val key = setting.trim().lowercase().replace("-", "_").replace(" ", "_")
        val act = action.trim().lowercase().ifBlank { "toggle" }

        return when (key) {
            "wifi", "wi_fi" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_WIFI)
                } else {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                }
                openPanelResult(appCtx, "wifi", intent, "Opened Wi-Fi toggle panel (Android requires user confirmation for Wi-Fi state changes).")
            }

            "internet", "mobile_data", "data", "connectivity" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                } else {
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                }
                openPanelResult(appCtx, "internet", intent, "Opened Internet connectivity panel.")
            }

            "bluetooth", "bt" -> {
                val btManager = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = btManager?.adapter
                val wantsOn = act == "on" || act == "enable" || act == "true"
                val intent = if (wantsOn && adapter != null && runCatching { !adapter.isEnabled }.getOrDefault(false)) {
                    Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                } else {
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                }
                openPanelResult(appCtx, "bluetooth", intent, "Opened Bluetooth settings/enable prompt.")
            }

            "airplane", "airplane_mode", "flight_mode" -> {
                openPanelResult(appCtx, "airplane_mode", Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), "Opened Airplane mode settings.")
            }

            "location", "gps" -> {
                openPanelResult(appCtx, "location", Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), "Opened Location settings.")
            }

            "hotspot", "tethering" -> {
                openPanelResult(appCtx, "hotspot", Intent(Settings.ACTION_WIRELESS_SETTINGS), "Opened Wireless & Hotspot settings.")
            }

            "nfc" -> {
                openPanelResult(appCtx, "nfc", Intent(Settings.ACTION_NFC_SETTINGS), "Opened NFC settings.")
            }

            "battery_saver", "power_saver" -> {
                openPanelResult(appCtx, "battery_saver", Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS), "Opened Battery Saver settings.")
            }

            "display", "dark_mode", "screen" -> {
                openPanelResult(appCtx, "display", Intent(Settings.ACTION_DISPLAY_SETTINGS), "Opened Display settings.")
            }

            "flashlight", "torch" -> toggleFlashlight(appCtx, act)

            "dnd", "do_not_disturb" -> toggleDnd(appCtx, act)

            "volume", "media_volume", "sound", "ring_volume" -> adjustVolume(
                appCtx,
                streamType = if (key == "ring_volume") AudioManager.STREAM_RING else AudioManager.STREAM_MUSIC,
                action = act,
                percentValue = value,
            )

            "brightness", "screen_brightness" -> adjustBrightness(appCtx, act, value)

            "status", "all" -> JSONObject()
                .put("status", "ok")
                .put("setting", "status")
                .put("deviceStatus", readDeviceStatus(appCtx).toJson())

            else -> JSONObject()
                .put("status", "unsupported_setting")
                .put("setting", key)
                .put("message", "Supported settings: wifi, internet, bluetooth, airplane_mode, location, hotspot, nfc, battery_saver, display, flashlight, dnd, volume, ring_volume, brightness, status.")
        }
    }

    private fun toggleFlashlight(context: Context, action: String): JSONObject {
        val camMgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return JSONObject().put("status", "error").put("error", "Camera service unavailable.")
        val camId = runCatching {
            camMgr.cameraIdList.firstOrNull { id ->
                camMgr.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull() ?: return JSONObject().put("status", "error").put("error", "No flashlight available on this device.")

        val target = when (action) {
            "on", "enable", "true" -> true
            "off", "disable", "false" -> false
            else -> !torchEnabled
        }
        return try {
            camMgr.setTorchMode(camId, target)
            torchEnabled = target
            JSONObject()
                .put("status", "toggled")
                .put("setting", "flashlight")
                .put("enabled", target)
                .put("message", if (target) "Flashlight turned on." else "Flashlight turned off.")
        } catch (e: Exception) {
            JSONObject().put("status", "error").put("error", e.localizedMessage ?: "Couldn't change flashlight.")
        }
    }

    private fun toggleDnd(context: Context, action: String): JSONObject {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return JSONObject().put("status", "error").put("error", "Notification service unavailable.")
        if (!nm.isNotificationPolicyAccessGranted) {
            val opened = startSettingsIntent(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return JSONObject()
                .put("status", "permission_missing")
                .put("setting", "dnd")
                .put("openedSettings", opened)
                .put("message", "Do Not Disturb access is needed. Opened the OS Do Not Disturb access screen.")
        }
        val currentlyOn = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        val targetOn = when (action) {
            "on", "enable", "true" -> true
            "off", "disable", "false" -> false
            else -> !currentlyOn
        }
        return try {
            nm.setInterruptionFilter(
                if (targetOn) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            JSONObject()
                .put("status", "toggled")
                .put("setting", "dnd")
                .put("enabled", targetOn)
                .put("message", if (targetOn) "Do Not Disturb enabled." else "Do Not Disturb turned off.")
        } catch (e: Exception) {
            JSONObject().put("status", "error").put("error", e.localizedMessage ?: "Couldn't change Do Not Disturb.")
        }
    }

    private fun adjustVolume(
        context: Context,
        streamType: Int,
        action: String,
        percentValue: Int?,
    ): JSONObject {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return JSONObject().put("status", "error").put("error", "Audio service unavailable.")
        val label = if (streamType == AudioManager.STREAM_RING) "ring_volume" else "volume"

        if (action == "panel" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return openPanelResult(context, label, Intent(Settings.Panel.ACTION_VOLUME), "Opened Volume panel.")
        }

        val max = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val cur = am.getStreamVolume(streamType)
        val target = when {
            percentValue != null -> ((percentValue.coerceIn(0, 100) / 100f) * max).toInt()
            action == "up" || action == "increase" -> (cur + maxOf(1, max / 5)).coerceAtMost(max)
            action == "down" || action == "decrease" -> (cur - maxOf(1, max / 5)).coerceAtLeast(0)
            action == "mute" || action == "off" || action == "silence" -> 0
            action == "unmute" || action == "on" -> if (cur == 0) (max / 2).coerceAtLeast(1) else cur
            action == "max" -> max
            else -> cur
        }
        return try {
            am.setStreamVolume(streamType, target, AudioManager.FLAG_SHOW_UI)
            val pct = ((target.toFloat() / max.toFloat()) * 100f).toInt()
            JSONObject()
                .put("status", "updated")
                .put("setting", label)
                .put("percent", pct)
                .put("message", "Set $label to $pct%.")
        } catch (e: Exception) {
            JSONObject().put("status", "error").put("error", e.localizedMessage ?: "Couldn't change volume.")
        }
    }

    private fun adjustBrightness(context: Context, action: String, percentValue: Int?): JSONObject {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            )
            val opened = startSettingsIntent(context, intent)
            return JSONObject()
                .put("status", "permission_missing")
                .put("setting", "brightness")
                .put("openedSettings", opened)
                .put("message", "Modify system settings permission is needed to change brightness. Opened OS permission screen.")
        }
        val cur = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        }.getOrDefault(128)
        val target = when {
            percentValue != null -> ((percentValue.coerceIn(5, 100) / 100f) * 255f).toInt()
            action == "up" || action == "increase" -> (cur + 51).coerceAtMost(255)
            action == "down" || action == "decrease" -> (cur - 51).coerceAtLeast(12)
            action == "max" -> 255
            action == "min" || action == "low" -> 25
            else -> cur
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, target)
            val pct = ((target / 255f) * 100f).toInt()
            JSONObject()
                .put("status", "updated")
                .put("setting", "brightness")
                .put("percent", pct)
                .put("message", "Set screen brightness to $pct%.")
        } catch (e: Exception) {
            JSONObject().put("status", "error").put("error", e.localizedMessage ?: "Couldn't change brightness.")
        }
    }

    private fun openPanelResult(
        context: Context,
        setting: String,
        intent: Intent,
        message: String,
    ): JSONObject {
        val opened = startSettingsIntent(context, intent)
        return JSONObject()
            .put("status", if (opened) "panel_opened" else "failed")
            .put("setting", setting)
            .put("openedSettings", opened)
            .put("message", if (opened) message else "Couldn't open $setting settings on this device.")
    }

    private fun startSettingsIntent(context: Context, intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun streamPercent(am: AudioManager?, streamType: Int): Int {
        if (am == null) return 0
        val max = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
        return ((am.getStreamVolume(streamType).toFloat() / max.toFloat()) * 100f).toInt()
    }
}
