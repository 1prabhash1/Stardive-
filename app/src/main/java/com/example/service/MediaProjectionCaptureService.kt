package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fallback screenshot capture service backed by Android MediaProjection.
 * Supports single-frame on-demand capture or a warm multi-buffer Burst mode
 * for faster repeated frame grabs. Never invoked on protected password or
 * banking screens (enforced by ScreenPrivacyGuard).
 */
class MediaProjectionCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var burstReader: ImageReader? = null
    private var burstDisplay: VirtualDisplay? = null
    private var burstWidth: Int = 0
    private var burstHeight: Int = 0
    private val captureMutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                clearBurstMode(this)
                releaseProjection()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_INIT -> {
                val notification = buildNotification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || dataIntent == null) {
                    clearBurstMode(this)
                    releaseProjection()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }

                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val mp = runCatching { manager.getMediaProjection(resultCode, dataIntent) }.getOrNull()
                if (mp == null) {
                    clearBurstMode(this)
                    releaseProjection()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }

                releaseProjection()
                mp.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() {
                        if (projection === mp) {
                            clearBurstMode(this@MediaProjectionCaptureService)
                            releaseBurstPipeline()
                            projection = null
                            _activeInstance.value = null
                            _isReady.value = false
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }, mainHandler)

                projection = mp
                _activeInstance.value = this
                _isReady.value = true
                if (isBurstModeEnabled(this)) {
                    ensureBurstPipeline(mp)
                }
            }
            ACTION_SET_BURST -> {
                val enabled = intent.getBooleanExtra(EXTRA_BURST_ENABLED, false)
                _burstModeEnabled.value = enabled
                val mp = projection
                if (mp != null) {
                    if (enabled) ensureBurstPipeline(mp) else releaseBurstPipeline()
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID, buildNotification())
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        clearBurstMode(this)
        releaseProjection()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        if (projection != null || _activeInstance.value === this) {
            clearBurstMode(this)
        }
        releaseProjection()
        super.onDestroy()
    }

    private fun releaseProjection() {
        releaseBurstPipeline()
        val mp = projection
        projection = null
        if (_activeInstance.value === this) {
            _activeInstance.value = null
            _isReady.value = false
        }
        mp?.let { runCatching { it.stop() } }
    }

    private fun resolveCaptureSize(): Triple<Int, Int, Int> {
        val metrics = resources.displayMetrics
        val (srcW, srcH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
        }
        val scale = (MAX_CAPTURE_DIM_PX / maxOf(srcW, srcH)).coerceAtMost(1f)
        val width = (srcW * scale).toInt().coerceAtLeast(1)
        val height = (srcH * scale).toInt().coerceAtLeast(1)
        return Triple(width, height, metrics.densityDpi)
    }

    private fun ensureBurstPipeline(mp: MediaProjection) {
        val (width, height, density) = resolveCaptureSize()
        if (burstReader != null && burstDisplay != null && burstWidth == width && burstHeight == height) {
            return
        }
        releaseBurstPipeline()
        runCatching {
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, BURST_BUFFER_COUNT)
            val display = mp.createVirtualDisplay(
                "StardiveBurstCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                mainHandler,
            )
            burstReader = reader
            burstDisplay = display
            burstWidth = width
            burstHeight = height
        }.onFailure {
            releaseBurstPipeline()
        }
    }

    private fun releaseBurstPipeline() {
        runCatching { burstDisplay?.release() }
        runCatching { burstReader?.close() }
        burstDisplay = null
        burstReader = null
        burstWidth = 0
        burstHeight = 0
    }

    private fun encodeFrameToJpeg(frame: android.media.Image, width: Int, height: Int): ByteArray? {
        val plane = frame.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val paddedBitmap = Bitmap.createBitmap(
            width + rowPadding / pixelStride,
            height,
            Bitmap.Config.ARGB_8888,
        )
        paddedBitmap.copyPixelsFromBuffer(buffer)
        val cropped = if (rowPadding > 0) {
            Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
        } else {
            paddedBitmap
        }
        val out = ByteArrayOutputStream()
        cropped.compress(Bitmap.CompressFormat.JPEG, CAPTURE_JPEG_QUALITY, out)
        if (cropped !== paddedBitmap) cropped.recycle()
        paddedBitmap.recycle()
        return out.toByteArray()
    }

    suspend fun captureSingleFrameJpeg(): ByteArray? = withContext(Dispatchers.IO) {
        captureMutex.withLock {
            val mp = projection ?: return@withLock null
            if (_burstModeEnabled.value || isBurstModeEnabled(this@MediaProjectionCaptureService)) {
                ensureBurstPipeline(mp)
                val reader = burstReader
                if (reader != null) {
                    var image = reader.acquireLatestImage()
                    var tries = 0
                    while (image == null && tries < 6) {
                        delay(30L)
                        image = reader.acquireLatestImage()
                        tries++
                    }
                    val frame = image ?: return@withLock null
                    return@withLock try {
                        encodeFrameToJpeg(frame, burstWidth, burstHeight)
                    } finally {
                        frame.close()
                    }
                }
            }

            val (width, height, density) = resolveCaptureSize()
            var reader: ImageReader? = null
            var display: VirtualDisplay? = null
            try {
                reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                display = mp.createVirtualDisplay(
                    "StardiveFallbackCapture",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    mainHandler,
                )

                // Wait briefly for the compositor to produce a fresh frame.
                var image = reader.acquireLatestImage()
                var tries = 0
                while (image == null && tries < 8) {
                    delay(40L)
                    image = reader.acquireLatestImage()
                    tries++
                }
                val frame = image ?: return@withLock null
                try {
                    encodeFrameToJpeg(frame, width, height)
                } finally {
                    frame.close()
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { display?.release() }
                runCatching { reader?.close() }
            }
        }
    }

    suspend fun captureBurstFrames(count: Int = 3, intervalMs: Long = 120L): List<ByteArray> =
        withContext(Dispatchers.IO) {
            val safeCount = count.coerceIn(1, 5)
            val frames = ArrayList<ByteArray>(safeCount)
            for (i in 0 until safeCount) {
                val frame = captureSingleFrameJpeg()
                if (frame != null) frames.add(frame)
                if (i < safeCount - 1) delay(intervalMs.coerceAtLeast(40L))
            }
            frames
        }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Screen Capture Fallback",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Active only when fallback screen capture is enabled."
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, MediaProjectionCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (_burstModeEnabled.value || isBurstModeEnabled(this)) {
            "Stardive · Burst Capture Active"
        } else {
            "Stardive · Fallback Capture Active"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle(title)
            .setContentText("Screenshots pause automatically on password and banking screens.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Disable", stopIntent)
            .build()
    }

    companion object {
        private const val PREFS_NAME = "stardive_prefs"
        private const val KEY_BURST_MODE = "burst_media_projection"
        private const val BURST_BUFFER_COUNT = 3
        private const val MAX_CAPTURE_DIM_PX = 1280f
        private const val CAPTURE_JPEG_QUALITY = 82
        private const val CHANNEL_ID = "stardive_media_projection"
        private const val NOTIFICATION_ID = 4202
        private const val ACTION_INIT = "com.example.action.MP_INIT"
        private const val ACTION_STOP = "com.example.action.MP_STOP"
        private const val ACTION_SET_BURST = "com.example.action.MP_SET_BURST"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val EXTRA_BURST_ENABLED = "burst_enabled"

        private val _activeInstance = MutableStateFlow<MediaProjectionCaptureService?>(null)
        private val _isReady = MutableStateFlow(false)
        val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

        private val _burstModeEnabled = MutableStateFlow(false)
        val burstModeEnabled: StateFlow<Boolean> = _burstModeEnabled.asStateFlow()

        fun isBurstModeEnabled(context: Context): Boolean {
            val enabled = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_BURST_MODE, false)
            _burstModeEnabled.value = enabled
            return enabled
        }

        fun setBurstModeEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BURST_MODE, enabled)
                .apply()
            _burstModeEnabled.value = enabled
            if (_isReady.value) {
                val intent = Intent(context, MediaProjectionCaptureService::class.java).apply {
                    action = ACTION_SET_BURST
                    putExtra(EXTRA_BURST_ENABLED, enabled)
                }
                runCatching { context.startService(intent) }
            }
        }

        fun startWithConsent(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, MediaProjectionCaptureService::class.java).apply {
                action = ACTION_INIT
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        private fun clearBurstMode(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BURST_MODE, false)
                .apply()
            _burstModeEnabled.value = false
        }

        fun stop(context: Context) {
            clearBurstMode(context)
            val intent = Intent(context, MediaProjectionCaptureService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }

        suspend fun captureJpeg(): ByteArray? = _activeInstance.value?.captureSingleFrameJpeg()

        suspend fun captureBurstJpegs(count: Int = 3, intervalMs: Long = 120L): List<ByteArray> =
            _activeInstance.value?.captureBurstFrames(count, intervalMs).orEmpty()
    }
}
