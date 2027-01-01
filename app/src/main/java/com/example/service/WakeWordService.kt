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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import com.example.core.wakeword.WakeWordConfig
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
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Low-power, 100% offline foreground keyword-spotting service (Hello Edge pipeline).
 *
 * Supports two mic-saving modes:
 *  - **Shake to Listen** (`shakeToListenEnabled = true`): Microphone stays completely OFF
 *    while idle. Only the low-power accelerometer waits for a shake. When shaken, opens
 *    AudioRecord for `shakeListenSeconds` (3–8 s), auto-amplifies & checks phrase + voiceprint.
 *    If no match is found, closes AudioRecord immediately. If matched, releases mic and wakes AI.
 *  - **Continuous Silence-Gated** (`shakeToListenEnabled = false`): Stage-1 RMS silence gate
 *    skips DSP work during quiet periods, then evaluates utterances with auto-amplify + voice lock.
 */
class WakeWordService : Service(), SensorEventListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null
    private var burstJob: Job? = null
    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var shakeRegistered = false
    private var lastShakePeakMs = 0L
    private var shakePeakCount = 0
    private var lastBurstStartMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        sensorManager = getSystemService(SensorManager::class.java)
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                startRequested = false
                stopAll()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISABLE_AND_STOP -> {
                startRequested = false
                WakeWordStore.setEnabled(applicationContext, false)
                stopAll()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val cfg = WakeWordStore.load(applicationContext)
                if (!cfg.usesBackgroundMic || !hasMicPermission()) {
                    startRequested = false
                    stopAll()
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                val notification = buildNotification(cfg, burstActive = false)
                if (enterForeground(notification)) {
                    _lastError.value = null
                    applyListeningMode(cfg)
                } else {
                    startRequested = false
                    WakeWordStore.setEnabled(applicationContext, false)
                    stopSelf()
                }
                return START_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopAll()
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onDestroy() {
        stopAll()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun applyListeningMode(cfg: WakeWordConfig) {
        if (cfg.shakeToListenEnabled && accelerometer != null) {
            stopContinuousListening()
            startShakeWatcher(cfg)
        } else {
            stopShakeWatcher()
            burstJob?.cancel()
            burstJob = null
            _isBurstListening.value = false
            startContinuousListening()
        }
    }

    private fun startShakeWatcher(cfg: WakeWordConfig) {
        _isListening.value = true
        _isWaitingForShake.value = true
        _isBurstListening.value = false
        _liveLevel.value = 0f
        updateNotification(cfg, burstActive = false)
        if (!shakeRegistered && accelerometer != null) {
            sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
            shakeRegistered = true
            Log.i(TAG, "Shake-to-listen armed (mic OFF until shake, window=${cfg.shakeListenSeconds}s)")
        }
    }

    private fun stopShakeWatcher() {
        if (shakeRegistered) {
            runCatching { sensorManager?.unregisterListener(this) }
            shakeRegistered = false
        }
        _isWaitingForShake.value = false
        shakePeakCount = 0
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val cfg = WakeWordStore.current(applicationContext)
        if (!cfg.usesBackgroundMic || !cfg.shakeToListenEnabled) {
            stopAll()
            stopForegroundCompat()
            stopSelf()
            return
        }
        if (_isBurstListening.value) return

        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]
        val gForce = sqrt((ax * ax + ay * ay + az * az).toDouble()).toFloat() / SensorManager.GRAVITY_EARTH
        val deltaG = abs(gForce - 1f)
        // Sensitivity 0f (firm) -> ~1.5g delta; 1f (gentle) -> ~0.75g delta
        val thresholdG = 1.50f - (cfg.shakeSensitivity.coerceIn(0f, 1f) * 0.75f)
        if (deltaG < thresholdG) return

        val now = System.currentTimeMillis()
        if (now - lastBurstStartMs < 2_500L) return

        if (now - lastShakePeakMs <= 650L) {
            shakePeakCount++
        } else {
            shakePeakCount = 1
        }
        lastShakePeakMs = now

        // Trigger on a brisk double-peak OR a very firm single shake
        if (shakePeakCount >= 2 || deltaG >= thresholdG + 0.85f) {
            shakePeakCount = 0
            lastBurstStartMs = now
            startShakeBurstListen(cfg)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @SuppressLint("MissingPermission")
    private fun startShakeBurstListen(cfg: WakeWordConfig) {
        if (burstJob?.isActive == true || !hasMicPermission()) return
        _isWaitingForShake.value = false
        _isBurstListening.value = true
        updateNotification(cfg, burstActive = true)

        burstJob = serviceScope.launch {
            val sampleRate = MelFeatureExtractor.SAMPLE_RATE
            val record = createAudioRecord(sampleRate) ?: run {
                _isBurstListening.value = false
                _isWaitingForShake.value = true
                updateNotification(cfg, burstActive = false)
                return@launch
            }

            val chunk = ShortArray(1600) // ~100 ms
            val preRoll = ArrayDeque<ShortArray>(4)
            val speechChunks = ArrayList<ShortArray>(20)
            var speechSamples = 0
            var inSpeech = false
            var silenceChunks = 0
            val deadlineMs = System.currentTimeMillis() + cfg.shakeListenSeconds.coerceIn(3, 8) * 1000L
            var matched = false

            try {
                Log.i(TAG, "Shake detected — opening mic for ${cfg.shakeListenSeconds}s")
                record.startRecording()
                while (isActive && System.currentTimeMillis() < deadlineMs) {
                    val liveCfg = WakeWordStore.current(applicationContext)
                    if (!liveCfg.usesBackgroundMic || !liveCfg.shakeToListenEnabled) break

                    val read = record.read(chunk, 0, chunk.size)
                    if (read <= 0) {
                        delay(20L)
                        continue
                    }

                    val rms = MelFeatureExtractor.computeRms(chunk, 0, read)
                    _liveLevel.value = (rms * 4.5f).coerceIn(0f, 1f)
                    val speechGate = 0.015f - (liveCfg.sensitivity * 0.006f)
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
                        silenceChunks = if (rms < speechGate * 0.72f) silenceChunks + 1 else 0
                        val maxSamples = sampleRate * 18 / 10
                        if (silenceChunks >= 3 || speechSamples >= maxSamples) {
                            val utterance = flatten(speechChunks, speechSamples)
                            speechChunks.clear()
                            speechSamples = 0
                            inSpeech = false
                            silenceChunks = 0
                            if (evaluateUtterance(utterance, liveCfg)) {
                                matched = true
                                break
                            }
                        }
                    }
                }

                // Evaluate any trailing speech right when the timed window closes
                if (!matched && speechSamples >= sampleRate / 5) {
                    val liveCfg = WakeWordStore.current(applicationContext)
                    val utterance = flatten(speechChunks, speechSamples)
                    matched = evaluateUtterance(utterance, liveCfg)
                }
            } catch (_: CancellationException) {
                // Normal teardown
            } catch (e: Exception) {
                Log.e(TAG, "Shake burst listening error", e)
            } finally {
                // ALWAYS stop & release the microphone immediately after match or timeout
                runCatching { record.stop() }
                runCatching { record.release() }
                _liveLevel.value = 0f
                _isBurstListening.value = false
            }

            if (matched) {
                stopShakeWatcher()
                _isListening.value = false
                dispatchWakeTrigger()
                stopForegroundCompat()
                stopSelf()
            } else {
                val curCfg = WakeWordStore.current(applicationContext)
                if (curCfg.usesBackgroundMic && curCfg.shakeToListenEnabled) {
                    Log.i(TAG, "No wake phrase heard during shake window — mic closed")
                    _isWaitingForShake.value = true
                    updateNotification(curCfg, burstActive = false)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startContinuousListening() {
        if (listenJob?.isActive == true) return
        _isListening.value = true
        _isWaitingForShake.value = false
        _isBurstListening.value = false
        listenJob = serviceScope.launch {
            val sampleRate = MelFeatureExtractor.SAMPLE_RATE
            val record = createAudioRecord(sampleRate) ?: run {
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
                    if (!cfg.usesBackgroundMic || cfg.shakeToListenEnabled) break

                    val read = record.read(chunk, 0, chunk.size)
                    if (read <= 0) {
                        delay(20L)
                        continue
                    }

                    val rms = MelFeatureExtractor.computeRms(chunk, 0, read)
                    _liveLevel.value = (rms * 4.5f).coerceIn(0f, 1f)

                    val speechGate = 0.015f - (cfg.sensitivity * 0.006f)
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
                        silenceChunks = if (rms < speechGate * 0.72f) silenceChunks + 1 else 0
                        val maxSamples = sampleRate * 18 / 10
                        if (silenceChunks >= 3 || speechSamples >= maxSamples) {
                            val utterance = flatten(speechChunks, speechSamples)
                            speechChunks.clear()
                            speechSamples = 0
                            inSpeech = false
                            silenceChunks = 0

                            val now = System.currentTimeMillis()
                            if (now - lastTriggerMs > 2_500L && evaluateUtterance(utterance, cfg)) {
                                lastTriggerMs = now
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
            } catch (_: CancellationException) {
                // Normal teardown
            } catch (e: Exception) {
                Log.e(TAG, "Wake-word listening loop error", e)
            } finally {
                _liveLevel.value = 0f
                runCatching { record.stop() }
                runCatching { record.release() }
                val latest = WakeWordStore.current(applicationContext)
                if (latest.usesBackgroundMic && latest.shakeToListenEnabled) {
                    startShakeWatcher(latest)
                } else {
                    _isListening.value = false
                }
            }
        }
    }

    private fun evaluateUtterance(utterance: ShortArray, cfg: WakeWordConfig): Boolean {
        val working = if (cfg.autoAmplifyEnabled) {
            MelFeatureExtractor.amplifyAndNormalize(utterance)
        } else {
            utterance
        }
        val trimmed = MelFeatureExtractor.trimSilence(working)
        val frames = MelFeatureExtractor.extract(trimmed, trim = false) ?: return false
        val voiceProfile = if (cfg.voiceLockEnabled) {
            MelFeatureExtractor.estimateVoiceProfile(trimmed)
        } else {
            null
        }
        val result = WakeWordClassifier.evaluate(
            candidateFrames = frames,
            templates = cfg.templates,
            sensitivity = cfg.sensitivity,
            candidateVoice = voiceProfile,
            voiceLockEnabled = cfg.voiceLockEnabled,
        )
        _lastConfidence.value = result.score
        if (result.matched) {
            Log.i(
                TAG,
                "Wake word '${cfg.phrase}' matched (score=${result.score}, pitch=${result.pitchHz}Hz, ref=${result.referencePitchHz}Hz)",
            )
            return true
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(sampleRate: Int): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            Log.e(TAG, "Invalid min buffer size: $minBuf")
            return null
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
            return null
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            return null
        }
        return record
    }

    private fun stopContinuousListening() {
        listenJob?.cancel()
        listenJob = null
    }

    private fun stopAll() {
        startRequested = false
        stopShakeWatcher()
        burstJob?.cancel()
        burstJob = null
        stopContinuousListening()
        _isListening.value = false
        _isWaitingForShake.value = false
        _isBurstListening.value = false
        _liveLevel.value = 0f
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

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
        _lastError.value = e.message?.take(120) ?: "Could not start background mic service"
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
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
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

    private fun updateNotification(cfg: WakeWordConfig, burstActive: Boolean) {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        runCatching { mgr.notify(NOTIFICATION_ID, buildNotification(cfg, burstActive)) }
    }

    private fun buildNotification(cfg: WakeWordConfig, burstActive: Boolean): Notification {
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
        val (title, text) = when {
            cfg.shakeToListenEnabled && burstActive ->
                "Listening for \"${cfg.phrase}\"…" to "Mic closes automatically in ${cfg.shakeListenSeconds}s if unmatched"
            cfg.shakeToListenEnabled ->
                "Shake to wake (mic off)" to "Shake phone to check for \"${cfg.phrase}\""
            else ->
                "Wake-word listening (offline)" to "Say \"${cfg.phrase}\" to activate Stardive"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle(title)
            .setContentText(text)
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
        const val ACTION_REFRESH = "com.example.action.WAKE_WORD_REFRESH"
        const val ACTION_STOP = "com.example.action.WAKE_WORD_STOP"
        const val ACTION_DISABLE_AND_STOP = "com.example.action.WAKE_WORD_DISABLE_STOP"
        const val ACTION_WAKE_WORD_TRIGGERED = "com.example.action.WAKE_WORD_TRIGGERED"

        private val _isListening = MutableStateFlow(false)
        val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

        private val _isWaitingForShake = MutableStateFlow(false)
        val isWaitingForShake: StateFlow<Boolean> = _isWaitingForShake.asStateFlow()

        private val _isBurstListening = MutableStateFlow(false)
        val isBurstListening: StateFlow<Boolean> = _isBurstListening.asStateFlow()

        private val _liveLevel = MutableStateFlow(0f)
        val liveLevel: StateFlow<Float> = _liveLevel.asStateFlow()

        private val _lastConfidence = MutableStateFlow(0f)
        val lastConfidence: StateFlow<Float> = _lastConfidence.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError.asStateFlow()

        @Volatile
        private var startRequested = false

        @Volatile
        var onWakeWordTriggered: (() -> Unit)? = null

        fun start(context: Context) {
            val cfg = WakeWordStore.load(context)
            if (!cfg.usesBackgroundMic) return
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                _lastError.value = "Microphone permission required"
                return
            }
            _lastError.value = null
            startRequested = true
            val intent = Intent(context, WakeWordService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { e ->
                    startRequested = false
                    _lastError.value = e.message?.take(120) ?: "Could not start wake-word service"
                    WakeWordStore.setEnabled(context, false)
                    Log.e(TAG, "startForegroundService failed for WakeWordService", e)
                }
        }

        fun refresh(context: Context) {
            if (!_isListening.value && !startRequested) {
                start(context)
                return
            }
            val intent = Intent(context, WakeWordService::class.java).setAction(ACTION_REFRESH)
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            _lastError.value = null
            if (!_isListening.value && !startRequested) return
            startRequested = false
            val intent = Intent(context, WakeWordService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
