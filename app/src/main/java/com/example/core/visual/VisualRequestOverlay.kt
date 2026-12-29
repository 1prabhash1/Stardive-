package com.example.core.visual

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import kotlin.math.abs

data class VisualCardState(
    val visible: Boolean = false,
    val title: String = "",
    val explanation: String = "",
    val imageBitmapBytes: ByteArray? = null,
    val darkSurface: Boolean = true,
    val sourceLabel: String = "STARDIVE",
    val pageIndex: Int = -1,
    val pageCount: Int = 0,
    val isPdfPage: Boolean = false,
)

/**
 * Shared state + floating overlay card matching the sleek "Visual Request" reference:
 *  - Header bar: waveform bar glyph + "STARDIVE •" + Light/Dark contrast toggle + Close (×)
 *  - Centered crisp visual/illustration or rendered PDF/book page bitmap
 *  - Readable bold heading + multi-paragraph scrollable explanation (supports Hindi & English)
 *  - Optional PDF navigation bar (Prev / Page X of Y / Next / Explain)
 */
object VisualRequestOverlay {
    private const val TAG = "VisualRequestOverlay"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _cardState = MutableStateFlow(VisualCardState())
    val cardState: StateFlow<VisualCardState> = _cardState.asStateFlow()

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var lastParams: WindowManager.LayoutParams? = null

    var onNavigatePdfPage: ((delta: Int) -> Unit)? = null
    var onExplainCurrentPage: (() -> Unit)? = null
    var onSpeakExplanation: ((String) -> Unit)? = null

    fun show(
        context: Context,
        title: String,
        explanation: String,
        bitmap: Bitmap? = null,
        imageBytes: ByteArray? = null,
        sourceLabel: String = "STARDIVE",
        pageIndex: Int = -1,
        pageCount: Int = 0,
        isPdfPage: Boolean = false,
        darkSurface: Boolean = _cardState.value.darkSurface,
        popFloatingOverlay: Boolean = true,
    ) {
        val bytes = imageBytes ?: bitmap?.let { compressThumbnail(it) }
        val next = VisualCardState(
            visible = true,
            title = title.trim().ifBlank { "Visual Request" },
            explanation = explanation.trim(),
            imageBitmapBytes = bytes,
            darkSurface = darkSurface,
            sourceLabel = sourceLabel.trim().ifBlank { "STARDIVE" }.uppercase(),
            pageIndex = pageIndex,
            pageCount = pageCount,
            isPdfPage = isPdfPage,
        )
        _cardState.value = next
        if (popFloatingOverlay) {
            val ctx = context.applicationContext
            mainHandler.post { renderFloatingCard(ctx, next) }
        }
    }

    fun toggleContrast(context: Context) {
        val next = _cardState.value.copy(darkSurface = !_cardState.value.darkSurface)
        _cardState.value = next
        if (rootView != null) {
            val ctx = context.applicationContext
            mainHandler.post { renderFloatingCard(ctx, next) }
        }
    }

    fun dismiss() {
        _cardState.value = _cardState.value.copy(visible = false)
        mainHandler.post { removeViewInternal() }
    }

    private fun compressThumbnail(bmp: Bitmap): ByteArray? = runCatching {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
        out.toByteArray()
    }.getOrNull()

    private fun removeViewInternal() {
        val wm = windowManager
        val view = rootView
        if (wm != null && view != null) {
            runCatching { wm.removeView(view) }
        }
        rootView = null
    }

    private fun renderFloatingCard(context: Context, card: VisualCardState) {
        if (!Settings.canDrawOverlays(context)) {
            Log.d(TAG, "Overlay permission not granted; card remains visible in-app.")
            return
        }
        removeViewInternal()
        runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager = wm
            val d = context.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * d).toInt()
            val screenW = context.resources.displayMetrics.widthPixels
            val cardW = (screenW * 0.90f).toInt().coerceIn(dp(290), dp(420))
            val maxCardH = (context.resources.displayMetrics.heightPixels * 0.72f).toInt()

            val bgCol = if (card.darkSurface) Color.parseColor("#F50A1424") else Color.parseColor("#FAF8FAFC")
            val borderCol = if (card.darkSurface) Color.parseColor("#6638BDF8") else Color.parseColor("#550284C7")
            val headerTxt = if (card.darkSurface) Color.parseColor("#E2E8F0") else Color.parseColor("#0F172A")
            val bodyTxt = if (card.darkSurface) Color.parseColor("#CBD5E1") else Color.parseColor("#1E293B")
            val accentCol = if (card.darkSurface) Color.parseColor("#38BDF8") else Color.parseColor("#0284C7")
            val mutedBtnBg = if (card.darkSurface) Color.parseColor("#1E293B") else Color.parseColor("#E2E8F0")

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(bgCol)
                    setStroke(dp(1).coerceAtLeast(1), borderCol)
                }
                elevation = dp(12).toFloat()
                clipToOutline = true
            }

            // Header bar (waveform + label + contrast toggle + close) — draggable!
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(10), dp(8))
            }

            // Mini waveform bars glyph
            val wave = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, dp(8), 0)
            }
            listOf(7, 13, 18, 11, 15, 8).forEach { h ->
                wave.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(2).coerceAtLeast(2), dp(h)).apply {
                        marginEnd = dp(2)
                    }
                    background = GradientDrawable().apply {
                        cornerRadius = dp(2).toFloat()
                        setColor(accentCol)
                    }
                })
            }

            val label = TextView(context).apply {
                text = "${card.sourceLabel}  •"
                setTextColor(headerTxt)
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.08f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

            val contrastBtn = TextView(context).apply {
                text = if (card.darkSurface) "◐" else "◑"
                setTextColor(headerTxt)
                textSize = 18f
                gravity = Gravity.CENTER
                minimumWidth = dp(40)
                minimumHeight = dp(40)
                contentDescription = "Toggle light or dark visual card theme"
                setOnClickListener { toggleContrast(context) }
            }

            val closeBtn = TextView(context).apply {
                text = "✕"
                setTextColor(headerTxt)
                textSize = 15f
                gravity = Gravity.CENTER
                minimumWidth = dp(40)
                minimumHeight = dp(40)
                contentDescription = "Close visual card"
                setOnClickListener { dismiss() }
            }

            header.addView(wave)
            header.addView(label)
            header.addView(contrastBtn)
            header.addView(closeBtn)
            container.addView(header)

            // Scrollable body
            val scroll = ScrollView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val body = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(2), dp(16), dp(14))
            }

            // Visual image slot (PDF page or requested illustration)
            val bmp = card.imageBitmapBytes?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            if (bmp != null) {
                val img = ImageView(context).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    adjustViewBounds = true
                    maxHeight = (maxCardH * 0.56f).toInt()
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        bottomMargin = dp(12)
                    }
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(if (card.darkSurface) Color.parseColor("#0F172A") else Color.parseColor("#FFFFFF"))
                    }
                    clipToOutline = true
                    contentDescription = card.title
                }
                body.addView(img)
            }

            val titleTv = TextView(context).apply {
                text = card.title
                setTextColor(headerTxt)
                textSize = 19f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, dp(6))
            }
            body.addView(titleTv)

            val explainTv = TextView(context).apply {
                text = card.explanation.ifBlank { "Tap Explain to analyze this visual or page." }
                setTextColor(bodyTxt)
                textSize = 14f
                setLineSpacing(0f, 1.32f)
            }
            body.addView(explainTv)

            // Bottom action strip for PDF/book pages or Read Aloud
            val actionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, 0)
            }
            fun makeChip(text: String, bg: Int, fg: Int, onClick: () -> Unit): TextView =
                TextView(context).apply {
                    this.text = text
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(fg)
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    minimumHeight = dp(38)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat()
                        setColor(bg)
                    }
                    setOnClickListener { onClick() }
                }

            if (card.isPdfPage && card.pageCount > 0) {
                actionRow.addView(makeChip("◀ Prev", mutedBtnBg, headerTxt) { onNavigatePdfPage?.invoke(-1) })
                actionRow.addView(TextView(context).apply {
                    text = "${card.pageIndex + 1} / ${card.pageCount}"
                    setTextColor(accentCol)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                actionRow.addView(makeChip("Next ▶", mutedBtnBg, headerTxt) { onNavigatePdfPage?.invoke(1) })
                actionRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })
                actionRow.addView(makeChip("Explain", accentCol, Color.parseColor("#0B1220")) { onExplainCurrentPage?.invoke() })
            } else {
                actionRow.addView(makeChip("Read Aloud", mutedBtnBg, headerTxt) {
                    onSpeakExplanation?.invoke("${card.title}. ${card.explanation}")
                })
                actionRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                actionRow.addView(makeChip("Close", accentCol, Color.parseColor("#0B1220")) { dismiss() })
            }
            body.addView(actionRow)

            scroll.addView(body)
            container.addView(scroll)

            val params = lastParams ?: WindowManager.LayoutParams(
                cardW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(76)
            }
            params.width = cardW
            lastParams = params

            // Drag header to reposition card
            var downY = 0f
            var startY = 0
            var dragging = false
            header.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downY = ev.rawY
                        startY = params.y
                        dragging = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = (ev.rawY - downY).toInt()
                        if (abs(dy) > dp(4)) dragging = true
                        if (dragging) {
                            params.y = (startY + dy).coerceAtLeast(dp(20))
                            runCatching { wm.updateViewLayout(container, params) }
                        }
                        true
                    }
                    else -> dragging
                }
            }

            wm.addView(container, params)
            rootView = container
        }.onFailure { err ->
            Log.e(TAG, "Failed to render VisualRequestOverlay", err)
        }
    }
}
