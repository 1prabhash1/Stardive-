package com.example.speech

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Configures Android's audio routing for full-duplex voice interaction:
 *  - Switches to [AudioManager.MODE_IN_COMMUNICATION] so hardware AEC cancels speaker output.
 *  - Routes to the built-in loudspeaker only when no headset/Bluetooth audio device is connected.
 *  - Restores the previous audio mode and routing cleanly when the session stops.
 */
class VoiceAudioSession(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val active = AtomicBoolean(false)
    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerphone: Boolean = false

    fun activate() {
        val am = audioManager ?: return
        if (!active.compareAndSet(false, true)) return
        runCatching {
            previousMode = am.mode
            @Suppress("DEPRECATION")
            previousSpeakerphone = am.isSpeakerphoneOn
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            routeToSpeakerIfNoHeadset(am)
        }.onFailure { e ->
            Log.w(TAG, "Unable to enter communication audio mode", e)
        }
    }

    fun release() {
        val am = audioManager ?: return
        if (!active.compareAndSet(true, false)) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = previousSpeakerphone
            }
            am.mode = previousMode
        }.onFailure { e ->
            Log.w(TAG, "Unable to restore previous audio mode", e)
        }
    }

    private fun routeToSpeakerIfNoHeadset(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = am.availableCommunicationDevices
            val hasExternalDevice = devices.any { dev ->
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (!hasExternalDevice) {
                val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (speaker != null) {
                    am.setCommunicationDevice(speaker)
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val hasExternalDevice = am.isWiredHeadsetOn || am.isBluetoothScoOn || am.isBluetoothA2dpOn
            if (!hasExternalDevice) {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = true
            }
        }
    }

    companion object {
        private const val TAG = "VoiceAudioSession"
    }
}

/**
 * Software echo-guard decision helper that complements Android hardware AEC.
 *
 * When speaker output is active (or inside its short acoustic tail window), quiet bleed
 * is suppressed while stronger user barge-in voice passes through. On devices without
 * hardware AEC, a stricter half-duplex threshold prevents feedback loops.
 */
object EchoGuard {
    const val ECHO_TAIL_MS = 350L
    const val AEC_RESIDUAL_GATE_RMS = 0.06f
    const val NO_AEC_MIN_BARGE_IN_RMS = 0.28f

    fun shouldSendMicFrame(
        micRms: Float,
        speakerActive: Boolean,
        speakerRms: Float,
        hasHardwareAec: Boolean,
    ): Boolean {
        if (!speakerActive) return true
        return if (hasHardwareAec) {
            micRms >= AEC_RESIDUAL_GATE_RMS
        } else {
            val threshold = maxOf(NO_AEC_MIN_BARGE_IN_RMS, speakerRms * 0.9f)
            micRms >= threshold
        }
    }
}
