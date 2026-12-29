package com.example.core.translate

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Large floating overlay popup for Live Call Translate (requires Display Over Other Apps permission).
 * Shows Minimize, Close, Disclaimer, `"Other is speaking"` / `"I am speaking"`, live partial text,
 * and translated chat bubbles (Left = Other person, Right = You).
 */
@SuppressLint("SetTextI18n")
object LiveCallTranslateOverlay {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var collectJob: Job? = null

    private var headerView: TextView? = null
    private var partialView: TextView? = null
    private var chatContainer: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var expandedContent: LinearLayout? = null
    private var otherBtn: Button? = null
    private var youBtn: Button? = null
    private var pauseBtn: Button? = null
    private var minBtn: Button? = null

    fun show(context: Context) {
        val ctx = context.applicationContext
        if (!Settings.canDrawOverlays(ctx)) return
        mainHandler.post {
            if (rootView == null) {
                attachWindow(ctx)
            }
            if (collectJob == null) {
                collectJob = scope.launch {
                    LiveCallTranslateController.state.collectLatest { st ->
                        renderState(ctx, st)
                    }
                }
            }
        }
    }

    fun updateUi() {
        val ctx = rootView?.context ?: return
        mainHandler.post { renderState(ctx, LiveCallTranslateController.state.value) }
    }

    fun hide(context: Context? = null) {
        collectJob?.cancel()
        collectJob = null
        mainHandler.post {
            val view = rootView
            if (view != null) {
                runCatching { windowManager?.removeViewImmediate(view) }
            }
            rootView = null
            layoutParams = null
            headerView = null
            partialView = null
            chatContainer = null
            chatScroll = null
            expandedContent = null
            otherBtn = null
            youBtn = null
            pauseBtn = null
            minBtn = null
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachWindow(context: Context) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val widthPx = (context.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(420))

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(72)
        }
        layoutParams = params

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#F40B1220"))
                setStroke(dp(1), Color.parseColor("#8838BDF8"))
            }
        }

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(context).apply {
            text = "Live Call Translate"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 13.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerView = title

        val minimizeButton = Button(context).apply {
            text = "Min"
            textSize = 11f
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            minWidth = dp(48)
            setBackgroundColor(Color.parseColor("#22334155"))
            setOnClickListener {
                val cur = LiveCallTranslateController.state.value.overlayMinimized
                LiveCallTranslateController.setOverlayMinimized(!cur)
            }
        }
        minBtn = minimizeButton

        val closeButton = Button(context).apply {
            text = "Close"
            textSize = 11f
            setTextColor(Color.parseColor("#FCA5A5"))
            minimumHeight = dp(48)
            minWidth = dp(48)
            setBackgroundColor(Color.parseColor("#227F1D1D"))
            setOnClickListener {
                LiveCallTranslateController.closeOverlay()
            }
        }

        topBar.addView(title)
        topBar.addView(minimizeButton)
        topBar.addView(closeButton)

        // Allow dragging via topBar
        var initialY = 0
        var initialTouchY = 0f
        topBar.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    params.y = (initialY + (event.rawY - initialTouchY)).toInt().coerceAtLeast(dp(24))
                    runCatching { wm.updateViewLayout(root, params) }
                    true
                }
                else -> false
            }
        }

        root.addView(topBar)

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        expandedContent = body

        val disclaimer = TextView(context).apply {
            text = LiveCallTranslateCatalog.ACCURACY_DISCLAIMER
            setTextColor(Color.parseColor("#FCD34D"))
            textSize = 11f
            setPadding(0, 0, 0, dp(6))
        }
        body.addView(disclaimer)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(210),
            )
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(list)
        chatScroll = scroll
        chatContainer = list
        body.addView(scroll)

        val partial = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 12f
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        partialView = partial
        body.addView(partial)

        val speakerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val otherButton = Button(context).apply {
            text = "Other is speaking"
            textSize = 12f
            minimumHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            }
            setOnClickListener {
                LiveCallTranslateController.setActiveSpeaker(CallSpeaker.OTHER_PERSON)
            }
        }
        val youButton = Button(context).apply {
            text = "I am speaking"
            textSize = 12f
            minimumHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
            }
            setOnClickListener {
                LiveCallTranslateController.setActiveSpeaker(CallSpeaker.YOU)
            }
        }
        otherBtn = otherButton
        youBtn = youButton
        speakerRow.addView(otherButton)
        speakerRow.addView(youButton)
        body.addView(speakerRow)

        val pauseButton = Button(context).apply {
            text = "Pause listening"
            textSize = 12f
            minimumHeight = dp(48)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#331E293B"))
            setOnClickListener { LiveCallTranslateController.togglePause() }
        }
        pauseBtn = pauseButton
        body.addView(pauseButton)

        root.addView(body)
        rootView = root
        runCatching { wm.addView(root, params) }
    }

    private fun renderState(context: Context, st: LiveCallTranslateUiState) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        headerView?.text = "Live Translate · ${st.theirLanguage.displayName} ↔ ${st.myLanguage.displayName}"
        minBtn?.text = if (st.overlayMinimized) "Open" else "Min"
        expandedContent?.visibility = if (st.overlayMinimized) View.GONE else View.VISIBLE

        partialView?.text = when {
            st.isSpeakingTts -> "Speaking translation (mic paused)…"
            st.isPaused -> "Paused"
            st.livePartialText.isNotBlank() -> "Live: ${st.livePartialText}"
            else -> st.statusNote
        }

        val otherActive = st.activeSpeaker == CallSpeaker.OTHER_PERSON
        otherBtn?.setBackgroundColor(Color.parseColor(if (otherActive) "#0284C7" else "#1E293B"))
        otherBtn?.setTextColor(Color.WHITE)
        youBtn?.setBackgroundColor(Color.parseColor(if (!otherActive) "#059669" else "#1E293B"))
        youBtn?.setTextColor(Color.WHITE)

        pauseBtn?.text = if (st.isPaused) "Resume listening" else "Pause listening"

        val container = chatContainer ?: return
        container.removeAllViews()
        st.bubbles.takeLast(16).forEach { b ->
            val isOther = b.speaker == CallSpeaker.OTHER_PERSON
            val bubble = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = if (isOther) Gravity.START else Gravity.END
                    topMargin = dp(4)
                    bottomMargin = dp(4)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor(if (isOther) "#1E293B" else "#064E3B"))
                }
            }
            val transTv = TextView(context).apply {
                text = b.translatedText
                setTextColor(Color.WHITE)
                textSize = 14f
            }
            val origTv = TextView(context).apply {
                text = "${if (isOther) "Other" else "You"}: ${b.originalText}"
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 11f
            }
            bubble.addView(transTv)
            bubble.addView(origTv)
            container.addView(bubble)
        }
        chatScroll?.post { chatScroll?.fullScroll(View.FOCUS_DOWN) }
    }
}
