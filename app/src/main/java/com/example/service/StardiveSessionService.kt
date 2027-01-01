package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.protocol.AgentPhase
import com.example.core.protocol.AgentStatus
import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.InteractionMode
import com.example.core.protocol.OverlayPoint
import com.example.core.protocol.ScreenDrawingShape
import com.example.core.protocol.ScreenHintBox
import com.example.core.protocol.SwipeVisual

/**
 * Foreground microphone service providing Stardive's ongoing live status notification
 * plus the draggable floating overlay capsule with:
 *  - Live status & Stop control
 *  - Floating human confirmation prompt (Allow / Cancel) visible over ANY app
 *  - Notification Allow / Cancel action fallback when overlay permission is not granted
 */
class StardiveSessionService : Service() {

    private var windowManager: WindowManager? = null
    private var pillView: LinearLayout? = null
    private var pillLabel: TextView? = null
    private var pillDetail: TextView? = null
    private var confirmRow: LinearLayout? = null
    private var confirmText: TextView? = null
    private var aiFeedbackRow: LinearLayout? = null
    private var aiFeedbackText: TextView? = null
    private var aiOptionsRow: LinearLayout? = null
    private var aiFeedbackGoodBtn: TextView? = null
    private var aiFeedbackNextBtn: TextView? = null
    private var activeStrokeBg: GradientDrawable? = null
    private var actChip: TextView? = null
    private var hintChip: TextView? = null
    private var pointerOverlay: FloatingPointerOverlay? = null
    private var floatingTextView: LinearLayout? = null
    private var floatingTextLabel: TextView? = null
    private var floatingTextHideRunnable: Runnable? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        pointerOverlay = FloatingPointerOverlay(this)
        activeOverlayRef = pointerOverlay
        flushPendingVisuals()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_FROM_NOTIFICATION -> {
                acceptingUpdates.set(false)
                onStopRequested?.invoke()
                stopForegroundCompat()
                removePill()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CONFIRM_ALLOW -> {
                onConfirmDecision?.invoke(true)
                hideConfirmationUi()
                return START_NOT_STICKY
            }
            ACTION_CONFIRM_CANCEL -> {
                onConfirmDecision?.invoke(false)
                hideConfirmationUi()
                return START_NOT_STICKY
            }
            ACTION_SHOW_CONFIRMATION -> {
                val reason = intent.getStringExtra(EXTRA_DETAIL).orEmpty().ifBlank { "Allow this action?" }
                val promptDetail = "$reason · Say OK / Accepted or tap Allow"
                val notification = buildNotification(
                    label = "Confirm Action",
                    detail = promptDetail,
                    countdown = null,
                    needsApproval = true,
                )
                if (!isForegroundActive) {
                    enterForeground(notification)
                } else {
                    notifySafe(notification)
                }
                showPillIfPermitted()
                updatePill(
                    phase = AgentPhase.CONFIRMING,
                    label = "Confirm Action",
                    detail = promptDetail,
                    countdown = null,
                    needsApproval = true,
                )
            }
            ACTION_CLEAR_CONFIRMATION -> {
                hideConfirmationUi()
            }
            ACTION_SET_MODE -> {
                val mode = InteractionMode.fromWire(intent.getStringExtra(EXTRA_MODE))
                currentMode = mode
                if (mode == InteractionMode.ACT) {
                    pointerOverlay?.clear()
                } else {
                    showPillIfPermitted()
                }
                updateModeChips(mode)
            }
            ACTION_ENSURE_OVERLAY -> {
                showPillIfPermitted()
            }
            ACTION_SHOW_AI_FEEDBACK -> {
                val choosingOnly = intent.getBooleanExtra(EXTRA_AI_CHOOSING_ONLY, false)
                val agent = intent.getStringExtra(EXTRA_AI_AGENT).orEmpty()
                val nextLabel = intent.getStringExtra(EXTRA_AI_NEXT).orEmpty()
                val options = intent.getStringArrayListExtra(EXTRA_AI_OPTIONS)?.toList().orEmpty()
                showPillIfPermitted()
                updateAiFeedbackUi(
                    agentName = agent,
                    nextLabel = nextLabel,
                    choosingOnly = choosingOnly,
                    encodedOptions = options,
                )
            }
            ACTION_CLEAR_AI_FEEDBACK -> {
                hideAiFeedbackUi()
            }
            ACTION_UPDATE_STATUS -> {
                if (!acceptingUpdates.get() || !isForegroundActive) {
                    return START_NOT_STICKY
                }
                val label = intent.getStringExtra(EXTRA_LABEL) ?: "Listening"
                val detail = intent.getStringExtra(EXTRA_DETAIL).orEmpty()
                val phase = runCatching {
                    AgentPhase.valueOf(intent.getStringExtra(EXTRA_PHASE) ?: AgentPhase.LISTENING.name)
                }.getOrDefault(AgentPhase.LISTENING)
                currentPhase = phase
                currentLabel = label
                currentDetail = detail
                val countdown = intent.getIntExtra(EXTRA_COUNTDOWN, -1).takeIf { it > 0 }
                val needsApproval = intent.getBooleanExtra(EXTRA_NEEDS_APPROVAL, false)
                val notification = buildNotification(label, detail, countdown, needsApproval)
                notifySafe(notification)
                updatePill(phase, label, detail, countdown, needsApproval)
            }
            ACTION_SHOW_FLOATING_TEXT -> {
                val text = intent.getStringExtra(EXTRA_FT_TEXT).orEmpty()
                if (text.isNotBlank()) {
                    val cfg = FloatingTextConfig(
                        text = text,
                        bgColorHex = intent.getStringExtra(EXTRA_FT_BG_COLOR).orEmpty().ifBlank { "#0B1120" },
                        bgAlpha = intent.getFloatExtra(EXTRA_FT_BG_ALPHA, 0.88f).coerceIn(0.25f, 1.0f),
                        textColorHex = intent.getStringExtra(EXTRA_FT_TEXT_COLOR).orEmpty().ifBlank { "#F1F5F9" },
                        textSizeSp = intent.getFloatExtra(EXTRA_FT_TEXT_SIZE, 15f).coerceIn(11f, 26f),
                        position = intent.getStringExtra(EXTRA_FT_POSITION).orEmpty().ifBlank { "bottom" },
                        durationMs = intent.getLongExtra(EXTRA_FT_DURATION_MS, 10_000L).coerceIn(0L, 120_000L),
                    )
                    showFloatingTextCard(cfg)
                }
            }
            ACTION_CLEAR_FLOATING_TEXT -> {
                removeFloatingTextCard()
            }
            ACTION_SET_PROTECTED -> {
                val isProt = intent.getBooleanExtra(EXTRA_IS_PROTECTED, false)
                val reason = intent.getStringExtra(EXTRA_DETAIL).orEmpty()
                isScreenProtected = isProt
                protectedReason = reason
                if (isProt) {
                    showPillIfPermitted()
                }
                updatePill(currentPhase, currentLabel, currentDetail, null, false)
            }
            null -> {
                acceptingUpdates.set(true)
                val notification = buildNotification("Listening", "Speak a command…", null, false)
                if (enterForeground(notification)) {
                    showPillIfPermitted()
                } else {
                    acceptingUpdates.set(false)
                    stopForegroundCompat()
                    stopSelf()
                }
            }
            else -> {
                if (!acceptingUpdates.get() || !isForegroundActive) {
                    stopForegroundCompat()
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        acceptingUpdates.set(false)
        onStopRequested?.invoke()
        stopForegroundCompat()
        removePill()
        stopSelf(startId)
    }

    override fun onDestroy() {
        acceptingUpdates.set(false)
        isForegroundActive = false
        stopForegroundCompat()
        pointerOverlay?.detach()
        if (activeOverlayRef === pointerOverlay) activeOverlayRef = null
        pointerOverlay = null
        removeFloatingTextCard()
        removePill()
        super.onDestroy()
    }

    private fun showFloatingTextCard(config: FloatingTextConfig) {
        if (!Settings.canDrawOverlays(this)) return
        mainHandler.post {
            val wm = windowManager ?: (getSystemService(Context.WINDOW_SERVICE) as WindowManager).also { windowManager = it }
            val density = resources.displayMetrics.density
            val parsedBg = runCatching { Color.parseColor(config.bgColorHex) }.getOrDefault(Color.parseColor("#0B1120"))
            val alphaByte = (config.bgAlpha.coerceIn(0.25f, 1.0f) * 255).toInt()
            val bgWithAlpha = Color.argb(alphaByte, Color.red(parsedBg), Color.green(parsedBg), Color.blue(parsedBg))
            val parsedText = runCatching { Color.parseColor(config.textColorHex) }.getOrDefault(Color.parseColor("#F1F5F9"))

            val existing = floatingTextView
            val card = existing ?: LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val hPad = (18 * density).toInt()
                val vPad = (14 * density).toInt()
                setPadding(hPad, vPad, hPad, vPad)
                elevation = 16 * density
                setOnClickListener { removeFloatingTextCard() }

                val tv = TextView(this@StardiveSessionService).apply {
                    maxLines = 12
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setLineSpacing(2f * density, 1.12f)
                }
                floatingTextLabel = tv
                addView(tv)
            }

            card.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20f * density
                setColor(bgWithAlpha)
                setStroke((1.5f * density).toInt(), Color.argb(140, 0, 229, 255))
            }
            floatingTextLabel?.apply {
                text = config.text
                setTextColor(parsedText)
                textSize = config.textSizeSp
            }

            val gravity = when (config.position.lowercase()) {
                "top" -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                "center", "middle" -> Gravity.CENTER
                else -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            val yOffset = when (config.position.lowercase()) {
                "top" -> (96 * density).toInt()
                "center", "middle" -> 0
                else -> (110 * density).toInt()
            }
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val maxW = (resources.displayMetrics.widthPixels * 0.90f).toInt()
            val lp = WindowManager.LayoutParams(
                maxW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                this.gravity = gravity
                this.y = yOffset
            }

            if (existing == null) {
                floatingTextView = card
                runCatching { wm.addView(card, lp) }
                    .onFailure { Log.w(TAG, "Unable to attach floating text overlay", it) }
            } else {
                runCatching { wm.updateViewLayout(card, lp) }
            }

            floatingTextHideRunnable?.let { mainHandler.removeCallbacks(it) }
            if (config.durationMs > 0L) {
                val r = Runnable { removeFloatingTextCard() }
                floatingTextHideRunnable = r
                mainHandler.postDelayed(r, config.durationMs)
            }
        }
    }

    private fun removeFloatingTextCard() {
        mainHandler.post {
            floatingTextHideRunnable?.let { mainHandler.removeCallbacks(it) }
            floatingTextHideRunnable = null
            floatingTextView?.let { v ->
                runCatching { windowManager?.removeView(v) }
            }
            floatingTextView = null
            floatingTextLabel = null
        }
    }

    private fun hideConfirmationUi() {
        val notification = buildNotification("Listening", "Speak a command…", null, false)
        notifySafe(notification)
        updatePill(AgentPhase.LISTENING, "Listening", "", null, needsApproval = false)
    }

    private fun notifySafe(notification: Notification) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, notification)
        }.onFailure { e ->
            Log.w(TAG, "Failed to update session notification", e)
        }
    }

    private fun enterForeground(notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundActive = true
            true
        } catch (e: Exception) {
            isForegroundActive = false
            Log.e(TAG, "startForeground failed (likely missing mic permission or background restriction)", e)
            false
        }
    }

    private fun stopForegroundCompat() {
        isForegroundActive = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        label: String,
        detail: String,
        countdown: Int?,
        needsApproval: Boolean,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, StardiveSessionService::class.java).setAction(ACTION_STOP_FROM_NOTIFICATION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (countdown != null) "$label · ${countdown}s" else label
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stardive)
            .setContentTitle("Stardive · $title")
            .setContentText(detail.ifEmpty { "Ready for your voice command" })
            .setOngoing(true)
            .setOnlyAlertOnce(!needsApproval)
            .setPriority(if (needsApproval) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)

        if (needsApproval) {
            val allowIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, StardiveSessionService::class.java).setAction(ACTION_CONFIRM_ALLOW),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val cancelIntent = PendingIntent.getService(
                this,
                3,
                Intent(this, StardiveSessionService::class.java).setAction(ACTION_CONFIRM_CANCEL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            builder.addAction(android.R.drawable.checkbox_on_background, "Allow", allowIntent)
        } else {
            builder.addAction(android.R.drawable.ic_media_pause, if (countdown != null) "Cancel" else "Stop", stopIntent)
        }
        return builder.build()
    }

    private fun flushPendingVisuals() {
        val overlay = pointerOverlay ?: return
        val now = System.currentTimeMillis()
        if (now - pendingVisualAtMs > 15_000L) {
            pendingHints = null
            pendingSwipe = null
            pendingDrawings = null
            return
        }
        pendingHints?.let {
            pendingHints = null
            overlay.showHints(it)
        }
        pendingSwipe?.let {
            pendingSwipe = null
            overlay.showPointerSwipe(it)
        }
        pendingDrawings?.let { (shapes, clearPrev, durationMs) ->
            pendingDrawings = null
            overlay.drawShapes(shapes, clearPrev, durationMs)
        }
    }

    private fun showPillIfPermitted() {
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Overlay permission not granted; cannot render floating controls or hint circles")
            return
        }
        pointerOverlay?.ensureAttached()
        flushPendingVisuals()
        if (pillView != null) return
        runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager = wm
            val density = resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()

            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#F20B1220"))
                setStroke(dp(1), Color.parseColor("#6638BDF8"))
            }
            activeStrokeBg = bg

            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(6), dp(8), dp(6))
                background = bg
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val textStack = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, dp(8), 0)
            }
            val title = TextView(this).apply {
                text = "Stardive · Listening"
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 11.5f
                maxLines = 1
            }
            val sub = TextView(this).apply {
                text = "Voice assistant active"
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 10.5f
                maxLines = 1
            }
            textStack.addView(title)
            textStack.addView(sub)

            val stopDivider = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(1).coerceAtLeast(1), dp(16)).apply {
                    marginEnd = dp(8)
                }
                setBackgroundColor(Color.parseColor("#4094A3B8"))
            }

            val stopButton = android.widget.FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#24EF4444"))
                }
                contentDescription = "Stop Stardive assistant"
                setOnClickListener { onStopRequested?.invoke() }

                val redStopIcon = View(this@StardiveSessionService).apply {
                    layoutParams = android.widget.FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(3).toFloat()
                        setColor(Color.parseColor("#EF4444"))
                    }
                }
                addView(redStopIcon)
            }

            topRow.addView(textStack)
            topRow.addView(stopDivider)
            topRow.addView(stopButton)

            // Floating confirmation prompt (shown over ANY app when a risky action needs approval).
            val confirmContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(0, dp(6), 0, dp(2))
            }
            val reasonView = TextView(this).apply {
                setTextColor(Color.parseColor("#FEF3C7"))
                textSize = 11.5f
                maxLines = 3
                maxWidth = dp(240)
                setPadding(0, 0, 0, dp(6))
            }
            val buttonRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
            }
            val cancelBtn = TextView(this).apply {
                text = "Cancel"
                isAllCaps = false
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E2E8F0"))
                minWidth = dp(60)
                minimumWidth = dp(60)
                minHeight = dp(30)
                minimumHeight = dp(30)
                setPadding(dp(12), dp(4), dp(12), dp(4))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor("#334155"))
                }
                contentDescription = "Cancel risky action"
                setOnClickListener {
                    onConfirmDecision?.invoke(false)
                    hideConfirmationUi()
                }
            }
            val spacer = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(6), dp(1))
            }
            val allowBtn = TextView(this).apply {
                text = "Allow"
                isAllCaps = false
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0B1220"))
                minWidth = dp(60)
                minimumWidth = dp(60)
                minHeight = dp(30)
                minimumHeight = dp(30)
                setPadding(dp(12), dp(4), dp(12), dp(4))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor("#F59E0B"))
                }
                contentDescription = "Allow risky action"
                setOnClickListener {
                    onConfirmDecision?.invoke(true)
                    hideConfirmationUi()
                }
            }
            buttonRow.addView(cancelBtn)
            buttonRow.addView(spacer)
            buttonRow.addView(allowBtn)
            confirmContainer.addView(reasonView)
            confirmContainer.addView(buttonRow)

            val modeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, 0)
            }
            val actButton = TextView(this).apply {
                text = "Act"
                isAllCaps = false
                textSize = 12f
                gravity = Gravity.CENTER
                minWidth = dp(56)
                minimumWidth = dp(56)
                minHeight = dp(32)
                minimumHeight = dp(32)
                setPadding(dp(14), dp(5), dp(14), dp(5))
                contentDescription = "Switch to Act mode with pointer"
                setOnClickListener {
                    currentMode = InteractionMode.ACT
                    pointerOverlay?.clear()
                    updateModeChips(InteractionMode.ACT)
                    onInteractionModeChanged?.invoke(InteractionMode.ACT)
                }
            }
            val modeSpacer = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(1))
            }
            val hintButton = TextView(this).apply {
                text = "Hint"
                isAllCaps = false
                textSize = 12f
                gravity = Gravity.CENTER
                minWidth = dp(56)
                minimumWidth = dp(56)
                minHeight = dp(32)
                minimumHeight = dp(32)
                setPadding(dp(14), dp(5), dp(14), dp(5))
                contentDescription = "Switch to Hint mode to circle items"
                setOnClickListener {
                    currentMode = InteractionMode.HINT
                    updateModeChips(InteractionMode.HINT)
                    onInteractionModeChanged?.invoke(InteractionMode.HINT)
                }
            }
            modeRow.addView(actButton)
            modeRow.addView(modeSpacer)
            modeRow.addView(hintButton)

            // Compact external AI selector / feedback prompt (shown after asking or when choosing another AI).
            val feedbackContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(0, dp(6), 0, dp(2))
            }
            val feedbackLabelView = TextView(this).apply {
                setTextColor(Color.parseColor("#BAE6FD"))
                textSize = 11f
                maxLines = 2
                maxWidth = dp(250)
                setPadding(0, 0, 0, dp(5))
            }
            val optionsScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(dp(250), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            val optionsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            optionsScroll.addView(optionsRow)

            val feedbackBtnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
            }
            val goodBtn = TextView(this).apply {
                text = "Good"
                isAllCaps = false
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#ECFDF5"))
                minWidth = dp(56)
                minimumWidth = dp(56)
                minHeight = dp(30)
                minimumHeight = dp(30)
                setPadding(dp(12), dp(4), dp(12), dp(4))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor("#1E3A2F"))
                }
                contentDescription = "Mark external AI response helpful or dismiss"
                setOnClickListener {
                    hideAiFeedbackUi()
                    onAiFeedbackDecision?.invoke(true)
                }
            }
            val feedbackSpacer = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(6), dp(1))
            }
            val nextAiBtn = TextView(this).apply {
                text = "Next AI"
                isAllCaps = false
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#0B1220"))
                minWidth = dp(68)
                minimumWidth = dp(68)
                minHeight = dp(30)
                minimumHeight = dp(30)
                setPadding(dp(12), dp(4), dp(12), dp(4))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(15).toFloat()
                    setColor(Color.parseColor("#38BDF8"))
                }
                contentDescription = "Not a good response, try next AI"
                setOnClickListener {
                    hideAiFeedbackUi()
                    onAiFeedbackDecision?.invoke(false)
                }
            }
            feedbackBtnRow.addView(goodBtn)
            feedbackBtnRow.addView(feedbackSpacer)
            feedbackBtnRow.addView(nextAiBtn)
            feedbackContainer.addView(feedbackLabelView)
            feedbackContainer.addView(optionsScroll)
            feedbackContainer.addView(feedbackBtnRow)

            root.addView(topRow)
            root.addView(modeRow)
            root.addView(confirmContainer)
            root.addView(feedbackContainer)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(36)
            }

            // Allow dragging the floating capsule so it never blocks controls underneath.
            var initialX = 0
            var initialY = 0
            var initialTouchX = 0f
            var initialTouchY = 0f
            textStack.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - initialTouchX).toInt()
                        params.y = initialY + (event.rawY - initialTouchY).toInt()
                        runCatching { wm.updateViewLayout(root, params) }
                        true
                    }
                    else -> false
                }
            }

            wm.addView(root, params)
            pillView = root
            pillLabel = title
            pillDetail = sub
            confirmRow = confirmContainer
            confirmText = reasonView
            aiFeedbackRow = feedbackContainer
            aiFeedbackText = feedbackLabelView
            aiOptionsRow = optionsRow
            aiFeedbackGoodBtn = goodBtn
            aiFeedbackNextBtn = nextAiBtn
            actChip = actButton
            hintChip = hintButton
            updateModeChips(currentMode)
            val savedAgent = activeFeedbackAgent
            val savedNext = activeFeedbackNext
            val savedOptions = activeFeedbackOptions
            val savedChoosing = activeFeedbackChoosingOnly
            if (savedAgent != null || savedNext != null || !savedOptions.isNullOrEmpty()) {
                updateAiFeedbackUi(
                    agentName = savedAgent.orEmpty(),
                    nextLabel = savedNext.orEmpty(),
                    choosingOnly = savedChoosing,
                    encodedOptions = savedOptions.orEmpty(),
                )
            }
        }
    }

    private fun updateModeChips(mode: InteractionMode) {
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val actActive = mode == InteractionMode.ACT
        actChip?.apply {
            setTextColor(Color.parseColor(if (actActive) "#0B1220" else "#CBD5E1"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor(if (actActive) "#38BDF8" else "#1E293B"))
            }
        }
        val hintActive = mode == InteractionMode.HINT
        hintChip?.apply {
            setTextColor(Color.parseColor(if (hintActive) "#0B1220" else "#CBD5E1"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor(if (hintActive) "#F59E0B" else "#1E293B"))
            }
        }
    }

    private fun updatePill(
        phase: AgentPhase,
        label: String,
        detail: String,
        countdown: Int?,
        needsApproval: Boolean,
    ) {
        val density = resources.displayMetrics.density
        val isProtected = isScreenProtected
        val strokeColor = when {
            isProtected -> "#E038BDF8"
            needsApproval -> "#CCF59E0B"
            phase == AgentPhase.ERROR -> "#CCF43F5E"
            phase == AgentPhase.ACTING || phase == AgentPhase.EXECUTING -> "#9934D399"
            phase == AgentPhase.VERIFYING -> "#99F59E0B"
            phase == AgentPhase.OBSERVING || phase == AgentPhase.ANALYZING -> "#9938BDF8"
            else -> "#6638BDF8"
        }
        activeStrokeBg?.setStroke((density * if (isProtected || needsApproval) 1.5f else 1f).toInt().coerceAtLeast(1), Color.parseColor(strokeColor))
        activeStrokeBg?.setColor(Color.parseColor(if (isProtected) "#D01E293B" else "#F20B1220"))

        val color = when {
            isProtected -> "#38BDF8"
            phase == AgentPhase.LISTENING -> "#38BDF8"
            phase == AgentPhase.OBSERVING -> "#06B6D4"
            phase == AgentPhase.ANALYZING -> "#6366F1"
            phase == AgentPhase.THINKING -> "#818CF8"
            phase == AgentPhase.EXECUTING -> "#34D399"
            phase == AgentPhase.ACTING -> "#34D399"
            phase == AgentPhase.VERIFYING -> "#F59E0B"
            phase == AgentPhase.CONFIRMING -> "#F59E0B"
            phase == AgentPhase.DONE -> "#34D399"
            phase == AgentPhase.ERROR -> "#F43F5E"
            else -> "#38BDF8"
        }
        pillLabel?.apply {
            text = if (isProtected) {
                "Stardive · Protected (Can't view)"
            } else if (countdown != null) {
                "$label · ${countdown}s"
            } else {
                label
            }
            setTextColor(Color.parseColor(color))
        }
        pillDetail?.text = if (isProtected) {
            protectedReason.ifBlank { "Secure screen — content hidden from AI" }.take(38)
        } else if (needsApproval) {
            "Human approval required"
        } else {
            detail.ifEmpty { "Drag to move · Stop to end" }.take(34)
        }
        confirmRow?.visibility = if (needsApproval && !isProtected) View.VISIBLE else View.GONE
        if (needsApproval && !isProtected) {
            confirmText?.text = detail.ifBlank { "Allow this action?" }
            aiFeedbackRow?.visibility = View.GONE
        }
    }

    private fun updateAiFeedbackUi(
        agentName: String,
        nextLabel: String,
        choosingOnly: Boolean = false,
        encodedOptions: List<String> = emptyList(),
    ) {
        if (confirmRow?.visibility == View.VISIBLE) return
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        aiFeedbackText?.text = if (choosingOnly || agentName.isBlank()) {
            "Choose an AI assistant:"
        } else {
            "Asked $agentName — switch AI?"
        }
        aiFeedbackGoodBtn?.text = if (choosingOnly) "Cancel" else "Good"
        if (choosingOnly || nextLabel.isBlank()) {
            aiFeedbackNextBtn?.visibility = View.GONE
        } else {
            aiFeedbackNextBtn?.visibility = View.VISIBLE
            aiFeedbackNextBtn?.text = "Try $nextLabel"
        }

        aiOptionsRow?.apply {
            removeAllViews()
            encodedOptions.forEachIndexed { idx, entry ->
                val parts = entry.split("|", limit = 2)
                val displayName = parts.getOrNull(0).orEmpty().trim()
                if (displayName.isEmpty()) return@forEachIndexed
                val isInstalled = parts.getOrNull(1)?.equals("1") == true
                val chip = TextView(this@StardiveSessionService).apply {
                    text = if (isInstalled) displayName else "$displayName · Web"
                    isAllCaps = false
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor(if (isInstalled) "#E0F2FE" else "#BAE6FD"))
                    minHeight = dp(30)
                    minimumHeight = dp(30)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(14).toFloat()
                        setColor(Color.parseColor(if (isInstalled) "#164E63" else "#1E293B"))
                        setStroke(dp(1).coerceAtLeast(1), Color.parseColor(if (isInstalled) "#38BDF8" else "#475569"))
                    }
                    contentDescription = "Ask $displayName"
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (idx > 0) marginStart = dp(6)
                    }
                    setOnClickListener {
                        hideAiFeedbackUi()
                        onSelectExternalAi?.invoke(displayName)
                    }
                }
                addView(chip)
            }
            visibility = if (childCount > 0) View.VISIBLE else View.GONE
        }

        aiFeedbackRow?.visibility = View.VISIBLE
    }

    private fun hideAiFeedbackUi() {
        aiFeedbackRow?.visibility = View.GONE
    }

    private fun removePill() {
        isScreenProtected = false
        protectedReason = ""
        pillView?.let { v -> runCatching { windowManager?.removeView(v) } }
        pillView = null
        pillLabel = null
        pillDetail = null
        confirmRow = null
        confirmText = null
        aiFeedbackRow = null
        aiFeedbackText = null
        aiOptionsRow = null
        aiFeedbackGoodBtn = null
        aiFeedbackNextBtn = null
        activeStrokeBg = null
        actChip = null
        hintChip = null
    }

    companion object {
        private const val TAG = "StardiveSessionService"
        private const val CHANNEL_ID = "stardive_session"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_UPDATE_STATUS = "com.example.action.UPDATE_STATUS"
        private const val ACTION_STOP_FROM_NOTIFICATION = "com.example.action.STOP_SESSION"
        private const val ACTION_SHOW_CONFIRMATION = "com.example.action.SHOW_CONFIRMATION"
        private const val ACTION_CLEAR_CONFIRMATION = "com.example.action.CLEAR_CONFIRMATION"
        private const val ACTION_CONFIRM_ALLOW = "com.example.action.CONFIRM_ALLOW"
        private const val ACTION_CONFIRM_CANCEL = "com.example.action.CONFIRM_CANCEL"
        private const val ACTION_SET_MODE = "com.example.action.SET_MODE"
        private const val ACTION_ENSURE_OVERLAY = "com.example.action.ENSURE_OVERLAY"
        private const val ACTION_SHOW_AI_FEEDBACK = "com.example.action.SHOW_AI_FEEDBACK"
        private const val ACTION_CLEAR_AI_FEEDBACK = "com.example.action.CLEAR_AI_FEEDBACK"
        private const val ACTION_SET_PROTECTED = "com.example.action.SET_PROTECTED"
        private const val ACTION_SHOW_FLOATING_TEXT = "com.example.action.SHOW_FLOATING_TEXT"
        private const val ACTION_CLEAR_FLOATING_TEXT = "com.example.action.CLEAR_FLOATING_TEXT"
        private const val EXTRA_PHASE = "phase"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_DETAIL = "detail"
        private const val EXTRA_COUNTDOWN = "countdown"
        private const val EXTRA_NEEDS_APPROVAL = "needs_approval"
        private const val EXTRA_MODE = "interaction_mode"
        private const val EXTRA_AI_AGENT = "ai_agent"
        private const val EXTRA_AI_NEXT = "ai_next"
        private const val EXTRA_AI_CHOOSING_ONLY = "ai_choosing_only"
        private const val EXTRA_AI_OPTIONS = "ai_options"
        private const val EXTRA_IS_PROTECTED = "is_protected"
        private const val EXTRA_FT_TEXT = "ft_text"
        private const val EXTRA_FT_BG_COLOR = "ft_bg_color"
        private const val EXTRA_FT_BG_ALPHA = "ft_bg_alpha"
        private const val EXTRA_FT_TEXT_COLOR = "ft_text_color"
        private const val EXTRA_FT_TEXT_SIZE = "ft_text_size"
        private const val EXTRA_FT_POSITION = "ft_position"
        private const val EXTRA_FT_DURATION_MS = "ft_duration_ms"

        data class FloatingTextConfig(
            val text: String,
            val bgColorHex: String = "#0B1120",
            val bgAlpha: Float = 0.88f,
            val textColorHex: String = "#F1F5F9",
            val textSizeSp: Float = 15f,
            val position: String = "bottom",
            val durationMs: Long = 10_000L,
        )

        @Volatile
        var floatingTextModeEnabled: Boolean = false

        @Volatile
        var defaultFloatingTextStyle: FloatingTextConfig = FloatingTextConfig(text = "")

        @Volatile
        private var isForegroundActive: Boolean = false

        @Volatile
        private var isScreenProtected: Boolean = false

        @Volatile
        private var protectedReason: String = ""

        @Volatile
        private var currentPhase: AgentPhase = AgentPhase.LISTENING
        private val acceptingUpdates = java.util.concurrent.atomic.AtomicBoolean(false)

        fun isAcceptingUpdates(): Boolean = acceptingUpdates.get()
        fun isForegroundActiveForTest(): Boolean = isForegroundActive
        fun notificationIdForTest(): Int = NOTIFICATION_ID

        @Volatile
        private var currentLabel: String = "Listening"

        @Volatile
        private var currentDetail: String = ""

        @Volatile
        private var currentMode: InteractionMode = InteractionMode.ACT

        @Volatile
        private var activeFeedbackAgent: String? = null

        @Volatile
        private var activeFeedbackNext: String? = null

        @Volatile
        private var activeFeedbackChoosingOnly: Boolean = false

        @Volatile
        private var activeFeedbackOptions: List<String>? = null

        @Volatile
        private var activeOverlayRef: FloatingPointerOverlay? = null

        @Volatile
        private var pendingHints: List<ScreenHintBox>? = null

        @Volatile
        private var pendingSwipe: SwipeVisual? = null

        @Volatile
        private var pendingDrawings: Triple<List<ScreenDrawingShape>, Boolean, Long>? = null

        @Volatile
        private var pendingVisualAtMs: Long = 0L

        @Volatile
        var onStopRequested: (() -> Unit)? = null

        @Volatile
        var onConfirmDecision: ((Boolean) -> Unit)? = null

        @Volatile
        var onAiFeedbackDecision: ((helpful: Boolean) -> Unit)? = null

        @Volatile
        var onSelectExternalAi: ((agentName: String) -> Unit)? = null

        @Volatile
        var onInteractionModeChanged: ((InteractionMode) -> Unit)? = null

        fun showPointerTap(x: Float, y: Float) {
            activeOverlayRef?.showPointerTap(x, y)
        }

        fun showPointerSwipe(startX: Float, startY: Float, endX: Float, endY: Float) {
            activeOverlayRef?.showPointerSwipe(
                SwipeVisual(startX = startX, startY = startY, endX = endX, endY = endY, isHint = false)
            )
        }

        fun showSwipeHint(startX: Float, startY: Float, endX: Float, endY: Float, label: String = ""): Boolean {
            val visual = SwipeVisual(startX = startX, startY = startY, endX = endX, endY = endY, isHint = true, label = label)
            val overlay = activeOverlayRef
            return if (overlay != null) {
                overlay.showPointerSwipe(visual)
            } else {
                pendingSwipe = visual
                pendingHints = null
                pendingVisualAtMs = System.currentTimeMillis()
                Log.w(TAG, "Overlay not ready yet; queued swipe hint '$label'")
                true
            }
        }

        fun showHints(hints: List<ScreenHintBox>): Boolean {
            val overlay = activeOverlayRef
            return if (overlay != null) {
                overlay.showHints(hints)
            } else {
                pendingHints = hints
                pendingSwipe = null
                pendingVisualAtMs = System.currentTimeMillis()
                Log.w(TAG, "Overlay not ready yet; queued ${hints.size} hint ring(s)")
                true
            }
        }

        fun showPointerPath(points: List<OverlayPoint>, durationMs: Long = 700L) {
            activeOverlayRef?.animatePointerPath(points, durationMs)
        }

        fun showDrawingShapes(
            shapes: List<ScreenDrawingShape>,
            clearPrevious: Boolean = false,
            durationMs: Long = 25_000L,
        ): Boolean {
            val overlay = activeOverlayRef
            return if (overlay != null) {
                overlay.drawShapes(shapes, clearPrevious, durationMs)
            } else {
                pendingDrawings = Triple(shapes, clearPrevious, durationMs)
                pendingVisualAtMs = System.currentTimeMillis()
                Log.w(TAG, "Overlay not ready yet; queued ${shapes.size} drawing shape(s)")
                true
            }
        }

        fun clearDrawings() {
            pendingDrawings = null
            activeOverlayRef?.clearDrawings()
        }

        fun ensureOverlayAttached(context: Context) {
            if (!isForegroundActive || !Settings.canDrawOverlays(context)) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_ENSURE_OVERLAY
            }
            runCatching { context.startService(intent) }
        }

        fun clearVisuals() {
            pendingHints = null
            pendingSwipe = null
            pendingDrawings = null
            activeOverlayRef?.clear()
        }

        fun updateInteractionMode(context: Context, mode: InteractionMode) {
            currentMode = mode
            if (mode == InteractionMode.ACT) {
                activeOverlayRef?.clear()
            }
            if (!isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_SET_MODE
                putExtra(EXTRA_MODE, mode.wire)
            }
            runCatching { context.startService(intent) }
        }

        fun start(context: Context, mode: InteractionMode = currentMode) {
            currentMode = mode
            acceptingUpdates.set(true)
            val intent = Intent(context, StardiveSessionService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { e ->
                acceptingUpdates.set(false)
                Log.w(TAG, "Unable to start foreground session service", e)
            }
        }

        fun showConfirmation(context: Context, reason: String) {
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_SHOW_CONFIRMATION
                putExtra(EXTRA_DETAIL, reason)
            }
            if (isForegroundActive) {
                runCatching { context.startService(intent) }
                    .onFailure { e -> Log.w(TAG, "Unable to show floating confirmation", e) }
            } else {
                runCatching { ContextCompat.startForegroundService(context, intent) }
                    .onFailure { e -> Log.w(TAG, "Unable to start foreground service for confirmation", e) }
            }
        }

        fun clearConfirmation(context: Context) {
            if (!isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_CLEAR_CONFIRMATION
            }
            runCatching { context.startService(intent) }
        }

        fun updateStatus(context: Context, status: AgentStatus) {
            if (!acceptingUpdates.get() || !isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_UPDATE_STATUS
                putExtra(EXTRA_PHASE, status.phase.name)
                putExtra(EXTRA_LABEL, status.label)
                putExtra(EXTRA_DETAIL, status.detail)
                putExtra(EXTRA_COUNTDOWN, status.countdown ?: -1)
                putExtra(EXTRA_NEEDS_APPROVAL, false)
            }
            runCatching { context.startService(intent) }
                .onFailure { e -> Log.w(TAG, "Unable to update session service status", e) }
        }

        fun showAiFeedback(context: Context, state: ExternalAiBridge.HelpAttemptState) {
            val encodedOptions = ArrayList<String>().apply {
                state.availableOptions
                    .filter { !it.alreadyTried }
                    .forEach { opt ->
                        add("${opt.displayName}|${if (opt.isInstalled) "1" else "0"}")
                    }
            }
            activeFeedbackAgent = state.lastAgent
            activeFeedbackNext = state.nextAgentLabel
            activeFeedbackChoosingOnly = state.choosingOnly
            activeFeedbackOptions = encodedOptions
            if (!isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_SHOW_AI_FEEDBACK
                putExtra(EXTRA_AI_AGENT, state.lastAgent)
                putExtra(EXTRA_AI_NEXT, state.nextAgentLabel)
                putExtra(EXTRA_AI_CHOOSING_ONLY, state.choosingOnly)
                putStringArrayListExtra(EXTRA_AI_OPTIONS, encodedOptions)
            }
            runCatching { context.startService(intent) }
        }

        fun showAiFeedback(context: Context, agentName: String, nextAgentLabel: String) {
            activeFeedbackAgent = agentName
            activeFeedbackNext = nextAgentLabel
            activeFeedbackChoosingOnly = false
            activeFeedbackOptions = null
            if (!isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_SHOW_AI_FEEDBACK
                putExtra(EXTRA_AI_AGENT, agentName)
                putExtra(EXTRA_AI_NEXT, nextAgentLabel)
                putExtra(EXTRA_AI_CHOOSING_ONLY, false)
            }
            runCatching { context.startService(intent) }
        }

        fun clearAiFeedback(context: Context) {
            activeFeedbackAgent = null
            activeFeedbackNext = null
            activeFeedbackChoosingOnly = false
            activeFeedbackOptions = null
            if (!isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_CLEAR_AI_FEEDBACK
            }
            runCatching { context.startService(intent) }
        }

        fun showFloatingText(context: Context, config: FloatingTextConfig): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_SHOW_FLOATING_TEXT
                putExtra(EXTRA_FT_TEXT, config.text)
                putExtra(EXTRA_FT_BG_COLOR, config.bgColorHex)
                putExtra(EXTRA_FT_BG_ALPHA, config.bgAlpha)
                putExtra(EXTRA_FT_TEXT_COLOR, config.textColorHex)
                putExtra(EXTRA_FT_TEXT_SIZE, config.textSizeSp)
                putExtra(EXTRA_FT_POSITION, config.position)
                putExtra(EXTRA_FT_DURATION_MS, config.durationMs)
            }
            return runCatching {
                if (isForegroundActive) {
                    context.startService(intent)
                } else {
                    ContextCompat.startForegroundService(context, intent)
                }
                true
            }.getOrDefault(false)
        }

        fun clearFloatingText(context: Context) {
            if (!isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_CLEAR_FLOATING_TEXT
            }
            runCatching { context.startService(intent) }
        }

        fun updateProtected(context: Context, isProtected: Boolean, reason: String = "") {
            isScreenProtected = isProtected
            protectedReason = reason
            if (!acceptingUpdates.get() || !isForegroundActive) return
            val intent = Intent(context, StardiveSessionService::class.java).apply {
                action = ACTION_SET_PROTECTED
                putExtra(EXTRA_IS_PROTECTED, isProtected)
                putExtra(EXTRA_DETAIL, reason)
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            acceptingUpdates.set(false)
            isForegroundActive = false
            activeFeedbackAgent = null
            activeFeedbackNext = null
            activeFeedbackChoosingOnly = false
            activeFeedbackOptions = null
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIFICATION_ID)
            }
            runCatching { context.stopService(Intent(context, StardiveSessionService::class.java)) }
        }
    }
}
