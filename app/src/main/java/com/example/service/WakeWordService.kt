package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.wakeword.MelFeatureExtractor
import com.example.core.wakeword.WakeWordClassifier
import com.example.core.wakeword.WakeWordStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Low-power, 100% offline foreground keyword-spotting service (Hello Edge pipeline).
 *
 * Uses a two-stage design so CPU usage stays minimal:
 *  1. RMS energy / silence gate skips feature extraction during quiet periods.
 *  2. Only when speech ends (or hits ~1.4 s), extracts Log-Mel spectrogram frames
 *     and scores them against the user's locally stored phrase templates.
 *
 * The main AI engine is never started and no network traffic occurs until the
 * custom wake word matches above the sensitivity threshold.
 *
 * Note: Android restricts hardware DSP AlwaysOnHotwordDetector (zero mic dot) to
 * the pre-installed system assistant ("Hey Google"), so third-party apps must run
 * a foreground microphone service with a visible notification and Stop control.
 */
class WakeWordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopListening()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISABLE_AND_STOP -> {
                WakeWordStore.setEnabled(applicationContext, false)
                stopListening()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val cfg = WakeWordStore.load(applicationContext)
                if (!cfg.enabled || !cfg.isReady || !hasMicPermission()) {
                    stopListening()
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                val notification = buildNotification(cfg.phrase)
                if (enterForeground(notification)) {
                    startListening()
                } else {
                    stopSelf()
                }
                return START_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopListening()
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onDestroy() {
        stopListening()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startListening() {
        if (listenJob?.isActive == true) return
        _isListening.value = true
        listenJob = serviceScope.launch {
            val sampleRate = MelFeatureExtractor.SAMPLE_RATE
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) {
                Log.e(TAG, "Invalid min buffer size: $minBuf")
                _isListening.value = false
                stopSelf()
                return@launch
            }
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, 4096),
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create AudioRecord", e)
                _isListening.value = false
                stopSelf()
                return@launch
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record.release() }
                _isListening.value = false
                stopSelf()
                return@launch
            }

            val chunk = ShortArray(1600) // ~100 ms chunks
            val preRoll = ArrayDeque<ShortArray>(4)
            val speechChunks = ArrayList<ShortArray>(18)
            var speechSamples = 0
            var inSpeech = false
            var silenceChunks = 0
            var lastTriggerMs = 0L

            try {
                record.startRecording()
                while (isActive) {
                    val cfg = WakeWordStore.current(applicationContext)
                    if (!cfg.enabled || !cfg.isReady) break

                    val read = record.read(chunk, 0, chunk.size)
                    if (read <= 0) {
                        delay(20L)
                        continue
                    }

                    val rms = MelFeatureExtractor.computeRms(chunk, 0, read)
                    val level = (rms * 4.5f).coerceIn(0f, 1f)
                    _liveLevel.value = level

                    // Stage 1: ultra-low-power RMS silence gate
                    val speechGate = 0.022f - (cfg.sensitivity * 0.008f)
                    val frameCopy = if (read == chunk.size) chunk.copyOf() else chunk.copyOf(read)

                    if (!inSpeech) {
                        preRoll.addLast(frameCopy)
                        while (preRoll.size > 3) preRoll.removeFirst()
                        if (rms >= speechGate) {
                            inSpeech = true
                            silenceChunks = 0
                            speechChunks.clear()
                            speechSamples = 0
                            for (pre in preRoll) {
                                speechChunks.add(pre)
                                speechSamples += pre.size
                            }
                            preRoll.clear()
                        }
                    } else {
                        speechChunks.add(frameCopy)
                        speechSamples += frameCopy.size
                        if (rms < speechGate * 0.72f) {
                            silenceChunks++
                        } else {
                            silenceChunks = 0
                        }

                        // Evaluate utterance on pause (~300 ms silence) or max ~1.8 s window
                        val maxSamples = sampleRate * 18 / 10
                        if (silenceChunks >= 3 || speechSamples >= maxSamples) {
                            val utterance = flatten(speechChunks, speechSamples)
                            speechChunks.clear()
                            speechSamples = 0
                            inSpeech = false
                            silenceChunks = 0

                            val now = System.currentTimeMillis()
                            if (now - lastTriggerMs > 2_500L) {
                                val frames = MelFeatureExtractor.extract(utterance, trim = true)
                                if (frames != null) {
                                    val result = WakeWordClassifier.evaluate(
                                        candidateFrames = frames,
                                        templates = cfg.templates,
                                        sensitivity = cfg.sensitivity,
                                    )
                                    _lastConfidence.value = result.score
                                    if (result.matched) {
                                        lastTriggerMs = now
                                        Log.i(
                                            TAG,
                                            "Wake word '${cfg.phrase}' matched (score=${result.score}, threshold=${result.threshold})",
                                        )
                                        // Release microphone BEFORE handing off to main AI engine
                                        runCatching { record.stop() }
                                        runCatching { record.release() }
                                        _isListening.value = false
                                        _liveLevel.value = 0f
                                        dispatchWakeTrigger()
                                        stopForegroundCompat()
                                        stopSelf()
                                        return@launch
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal teardown
            } catch (e: Exception) {
                Log.e(TAG, "Wake-word listening loop error", e)
            } finally {
                _isListening.value = false
                _liveLevel.value = 0f
                runCatching { record.stop() }
                runCatching { record.release() }
            }
        }
    }

    private fun stopListening() {
        listenJob?.cancel()
        listenJob = null
        _isListening.value = false
        _liveLevel.value = 0f
    }

    private fun dispatchWakeTrigger() {
        val callback = onWakeWordTriggered
        if (callback != null) {
            callback.invoke()
            return
        }
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_WAKE_WORD_TRIGGERED
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(launchIntent) }
    }

    private fun flatten(chunks: List<ShortArray>, total: Int): ShortArray {
        val out = ShortArray(total)
        var offset = 0
        for (c in chunks) {
            System.arraycopy(c, 0, out, offset, c.size)
            offset += c.size
        }
        return out
    }

    private fun enterForeground(notification: Notification): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    }.getOrElse { e ->
        Log.e(TAG, "Failed to enter foreground for wake word", e)
        false
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.wake_word_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.wake_word_channel_description)
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(phrase: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, WakeWordService::class.java).setAction(ACTION_DISABLE_AND_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle("Wake-word listening (offline)")
            .setContentText("Say \"$phrase\" to activate Stardive")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    companion object {
        private const val TAG = "WakeWordService"
        private const val CHANNEL_ID = "stardive_wake_word"
        private const val NOTIFICATION_ID = 4207

        const val ACTION_START = "com.example.action.WAKE_WORD_START"
        const val ACTION_STOP = "com.example.action.WAKE_WORD_STOP"
        const val ACTION_DISABLE_AND_STOP = "com.example.action.WAKE_WORD_DISABLE_STOP"
        const val ACTION_WAKE_WORD_TRIGGERED = "com.example.action.WAKE_WORD_TRIGGERED"

        private val _isListening = MutableStateFlow(false)
        val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

        private val _liveLevel = MutableStateFlow(0f)
        val liveLevel: StateFlow<Float> = _liveLevel.asStateFlow()

        private val _lastConfidence = MutableStateFlow(0f)
        val lastConfidence: StateFlow<Float> = _lastConfidence.asStateFlow()

        @Volatile
        var onWakeWordTriggered: (() -> Unit)? = null

        fun start(context: Context) {
            val cfg = WakeWordStore.load(context)
            if (!cfg.enabled || !cfg.isReady) return
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return
            val intent = Intent(context, WakeWordService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            if (!_isListening.value) return
            val intent = Intent(context, WakeWordService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
