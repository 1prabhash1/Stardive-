package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.core.protocol.Action
import com.example.core.protocol.AppWebFallback
import com.example.core.protocol.ClipboardAccess
import com.example.core.protocol.ExternalAiBridge
import com.example.core.protocol.InputTargetResolver
import com.example.core.protocol.Observation
import com.example.core.protocol.OpenAppOutcome
import com.example.core.protocol.OverlayPoint
import com.example.core.protocol.PhoneControl
import com.example.core.protocol.ScreenChangeEvent
import com.example.core.protocol.ScreenElement
import com.example.core.protocol.ScreenHintBox
import com.example.core.protocol.ScrollDirection
import com.example.core.protocol.SwipeDirection
import com.example.core.safety.ScreenPrivacyGuard
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * Native Android accessibility runner that reads the live UI tree, captures screenshots (API 30+),
 * and dispatches node-accurate taps, swipes, and targeted text entry (preventing Chrome URL-bar
 * vs webpage-input confusion and stale coordinate drift).
 */
class StardiveAccessibilityService : AccessibilityService(), PhoneControl {

    @Volatile
    private var lastTappedElement: ScreenElement? = null

    @Volatile
    private var lastEmittedPkg: String = ""

    @Volatile
    private var lastEmittedClass: String = ""

    @Volatile
    private var lastContentEventMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString().orEmpty()
        if (pkg.isEmpty()) return
        // Ignore our own non-window overlay refreshes and soft keyboard noise.
        if (pkg == packageName && ev.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (pkg == "com.android.systemui" && ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val cls = ev.className?.toString().orEmpty()
        val now = System.currentTimeMillis()
        when (ev.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Skip tiny floating toast / IME state flickers that keep the same app foreground.
                if (cls.contains("Toast", ignoreCase = true) || cls.contains("SoftInput", ignoreCase = true)) {
                    return
                }
                val isNewScreen = pkg != lastEmittedPkg || cls != lastEmittedClass
                if (isNewScreen) {
                    lastTappedElement = null
                    lastEmittedPkg = pkg
                    lastEmittedClass = cls
                }
                lastContentEventMs = now
                emitScreenChange(pkg, cls, isWindowTransition = true, timestampMs = now)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (now - lastContentEventMs < CONTENT_EVENT_THROTTLE_MS) return
                lastContentEventMs = now
                emitScreenChange(pkg, lastEmittedClass, isWindowTransition = false, timestampMs = now)
            }
        }
    }

    private fun emitScreenChange(
        pkg: String,
        cls: String,
        isWindowTransition: Boolean,
        timestampMs: Long,
    ) {
        val rev = revisionCounter.incrementAndGet()
        _screenChanges.value = ScreenChangeEvent(
            revision = rev,
            packageName = pkg,
            className = cls,
            isWindowTransition = isWindowTransition,
            timestampMs = timestampMs,
        )
    }

    override fun screenRevision(): Long = revisionCounter.get()

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        lastTappedElement = null
        lastEmittedPkg = ""
        lastEmittedClass = ""
        _instance.value = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        lastTappedElement = null
        lastEmittedPkg = ""
        lastEmittedClass = ""
        if (_instance.value === this) _instance.value = null
        super.onDestroy()
    }

    override suspend fun observe(includeImage: Boolean): Observation =
        observeInternal(includeImage = includeImage, allowSensitiveBypass = false)

    override suspend fun observeApprovedSensitive(includeImage: Boolean): Observation =
        observeInternal(includeImage = includeImage, allowSensitiveBypass = true)

    override suspend fun captureBurstImages(count: Int, intervalMs: Long): List<ByteArray> {
        val safeCheck = observeInternal(includeImage = false, allowSensitiveBypass = false)
        if (safeCheck.privacyBlockedReason != null) return emptyList()

        val clampedCount = count.coerceIn(1, 5)
        val clampedInterval = intervalMs.coerceAtLeast(80L)
        if (MediaProjectionCaptureService.isReady.value) {
            val mpFrames = MediaProjectionCaptureService.captureBurstJpegs(
                count = clampedCount,
                intervalMs = clampedInterval,
            ).filter { it.isNotEmpty() }
            if (mpFrames.isNotEmpty()) {
                return mpFrames
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val frames = ArrayList<ByteArray>(clampedCount)
        for (i in 0 until clampedCount) {
            val privacyCheck = observeInternal(includeImage = false, allowSensitiveBypass = false)
            if (privacyCheck.privacyBlockedReason != null) break
            val frame = captureScreenshotJpeg()
            if (frame != null && frame.isNotEmpty()) {
                frames.add(frame)
            }
            if (i < clampedCount - 1) {
                kotlinx.coroutines.delay(clampedInterval)
            }
        }
        return frames
    }

    private suspend fun observeInternal(
        includeImage: Boolean,
        allowSensitiveBypass: Boolean,
    ): Observation {
        val (screenW, screenH) = currentDisplayBoundsPx()
        val width = screenW.toDouble()
        val height = screenH.toDouble()
        val elements = mutableListOf<ScreenElement>()
        var keyboardVisible = false
        var activePackage = ""
        val selfPkg = packageName

        val activeWindows = runCatching { windows }.getOrNull().orEmpty()
        for (window in activeWindows) {
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                keyboardVisible = true
            }
            val root = window.root ?: continue
            val winPkg = root.packageName?.toString().orEmpty()
            // Skip Stardive's own floating overlay capsule so it never shifts element indices
            // or gets tapped accidentally instead of the app underneath.
            if (winPkg == selfPkg &&
                window.type != AccessibilityWindowInfo.TYPE_APPLICATION
            ) {
                continue
            }
            if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION && activePackage.isEmpty()) {
                activePackage = winPkg
            }
            collectElements(root, elements, width, height, window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD)
        }

        if (elements.isEmpty()) {
            rootInActiveWindow?.let { root ->
                activePackage = root.packageName?.toString().orEmpty()
                collectElements(root, elements, width, height, false)
            }
        }

        val privacyBlock = ScreenPrivacyGuard.blockReason(activePackage, elements)
        val isProtected = privacyBlock != null
        StardiveSessionService.updateProtected(this, isProtected, privacyBlock.orEmpty())

        val currentRev = revisionCounter.get()
        val jpeg = if (includeImage && privacyBlock == null) {
            val cached = lastCachedShot
            if (cached != null &&
                currentRev > 0L &&
                cached.revision == currentRev &&
                (System.currentTimeMillis() - cached.capturedAtMs) <= SCREENSHOT_CACHE_TTL_MS
            ) {
                cached.bytes
            } else {
                val a11yShot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    captureScreenshotJpeg()
                } else {
                    null
                }
                val freshBytes = a11yShot ?: MediaProjectionCaptureService.captureJpeg()
                if (freshBytes != null && freshBytes.isNotEmpty()) {
                    lastCachedShot = CachedShot(revision = currentRev, bytes = freshBytes, capturedAtMs = System.currentTimeMillis())
                }
                freshBytes
            }
        } else {
            null
        }

        val dedupedElements = deduplicateElements(elements)
        val finalElements = if (privacyBlock != null && !allowSensitiveBypass) {
            emptyList()
        } else {
            ScreenPrivacyGuard.sanitizeElements(dedupedElements)
        }

        return Observation(
            jpegBytes = jpeg,
            width = width,
            height = height,
            elements = finalElements,
            appPackage = activePackage,
            keyboardVisible = keyboardVisible,
            privacyBlockedReason = if (allowSensitiveBypass) null else privacyBlock,
            capturedAtMs = System.currentTimeMillis(),
        )
    }

    /** Crops a normalized region [x1, y1, x2, y2] from the latest screenshot for low-bandwidth targeted analysis. */
    suspend fun captureCroppedJpeg(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        quality: Int = 80,
    ): ByteArray? {
        val obs = observeInternal(includeImage = true, allowSensitiveBypass = false)
        val raw = obs.jpegBytes ?: return null
        if (obs.privacyBlockedReason != null) return null
        return runCatching {
            val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
            val left = (x1.coerceIn(0f, 1f) * bmp.width).toInt().coerceIn(0, bmp.width - 1)
            val top = (y1.coerceIn(0f, 1f) * bmp.height).toInt().coerceIn(0, bmp.height - 1)
            val right = (x2.coerceIn(0f, 1f) * bmp.width).toInt().coerceIn(left + 1, bmp.width)
            val bottom = (y2.coerceIn(0f, 1f) * bmp.height).toInt().coerceIn(top + 1, bmp.height)
            val cropped = android.graphics.Bitmap.createBitmap(bmp, left, top, right - left, bottom - top)
            val out = java.io.ByteArrayOutputStream()
            cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 95), out)
            if (cropped !== bmp) cropped.recycle()
            bmp.recycle()
            out.toByteArray()
        }.getOrNull()
    }

    override suspend fun perform(action: Action, decidedFrom: Observation) {
        when (action) {
            is Action.Tap -> {
                val el = decidedFrom.element(action.element) ?: error("Element ${action.element} not found")
                performSmartTap(el)
            }
            is Action.TapPoint -> {
                val matched = decidedFrom.elementsAt(action.x, action.y)
                    .minByOrNull { it.width * it.height }
                if (matched != null) {
                    performSmartTap(matched)
                } else {
                    lastTappedElement = null
                    dispatchTap(action.x.toFloat(), action.y.toFloat())
                }
            }
            is Action.Scroll -> {
                lastTappedElement = null
                dispatchScroll(action.direction, decidedFrom)
            }
            is Action.Swipe -> {
                lastTappedElement = null
                dispatchSwipe(action.direction, decidedFrom.width.toFloat(), decidedFrom.height.toFloat())
            }
            is Action.DrawPath -> {
                lastTappedElement = null
                dispatchPathGesture(
                    rawPoints = action.points,
                    durationMs = action.durationMs,
                    screenW = decidedFrom.width.toFloat().coerceAtLeast(320f),
                    screenH = decidedFrom.height.toFloat().coerceAtLeast(480f),
                )
            }
            Action.Home -> {
                lastTappedElement = null
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
            Action.Back -> {
                lastTappedElement = null
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            is Action.Type -> {
                val explicitTarget = action.element?.let { decidedFrom.element(it) }
                typeIntoTarget(
                    text = action.text,
                    explicitTarget = explicitTarget,
                    replace = action.replace,
                )
            }
            Action.Enter -> submitActiveInput("")
            is Action.Open -> {
                lastTappedElement = null
                openAppOrWebFallback(action.app)
            }
            is Action.Wait, is Action.Confirm, is Action.Say, is Action.Done -> Unit
        }
    }

    override suspend fun openAppWithFallback(
        appName: String,
        decidedFrom: Observation,
        query: String,
        forceWeb: Boolean,
    ): OpenAppOutcome {
        lastTappedElement = null
        return openAppOrWebFallback(appName, query = query, forceWeb = forceWeb)
    }

    override suspend fun openUrl(
        url: String,
        decidedFrom: Observation,
        label: String,
    ): OpenAppOutcome {
        lastTappedElement = null
        val safeUrl = AppWebFallback.sanitizeHttpsUrl(url)
            ?: error("Only valid https:// links can be opened.")
        val display = label.trim().ifBlank { safeUrl.removePrefix("https://").substringBefore('/') }
        return openWebUrlInBrowser(
            AppWebFallback.FallbackTarget(
                url = safeUrl,
                displayName = display,
                note = "Opened $display in browser.",
            )
        )
    }

    override suspend fun submitActiveInput(queryText: String): Boolean {
        val focusedNode = findFocusedEditableNode()
        val liveNodes = collectLiveCandidates()
        val candidates = liveNodes.map { it.second }
        val focusedCandidate = focusedNode?.let { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            InputTargetResolver.LiveCandidate(
                identifier = node.viewIdResourceName?.substringAfterLast("/")?.orEmpty() ?: "",
                label = sequenceOf(node.text, node.contentDescription, node.hintText)
                    .mapNotNull { it?.toString()?.trim() }
                    .firstOrNull { it.isNotEmpty() }
                    .orEmpty(),
                left = rect.left.toDouble(),
                top = rect.top.toDouble(),
                right = rect.right.toDouble(),
                bottom = rect.bottom.toDouble(),
                isEditable = node.isEditable,
                isClickable = node.isClickable,
                isFocused = node.isFocused,
                packageName = node.packageName?.toString().orEmpty(),
                isMultiLine = node.isMultiLine,
            )
        }
        val activePackage = focusedCandidate?.packageName?.takeIf { it.isNotBlank() }
            ?: rootInActiveWindow?.packageName?.toString().orEmpty()
        val isMessagingComposer = if (focusedCandidate != null) {
            InputTargetResolver.isLikelyMessagingComposer(
                packageName = activePackage,
                identifier = focusedCandidate.identifier,
                label = focusedCandidate.label,
                isEditable = focusedCandidate.isEditable,
                isMultiLine = focusedCandidate.isMultiLine,
            )
        } else {
            InputTargetResolver.isMessagingAppPackage(activePackage) &&
                candidates.any {
                    it.isEditable &&
                        !InputTargetResolver.isSearchInput(it.identifier, it.label, it.packageName) &&
                        !it.isBrowserAddressBar()
                }
        }

        // 1. ALWAYS prefer an explicit Send button first (especially WhatsApp, Telegram, Signal, SMS, DMs)
        //    so we click the real Send button instead of sending Enter (which creates a new paragraph).
        val sendIdx = InputTargetResolver.findBestSendButtonIndex(
            candidates = candidates,
            composer = focusedCandidate,
        )
        if (sendIdx != null) {
            val (node, cand) = liveNodes[sendIdx]
            if (clickLiveNodeOrGesture(node, cand)) {
                return true
            }
        }

        // 2. For messaging/chat composers, NEVER call ACTION_IME_ENTER or press the keyboard Enter/Done key,
        //    because multi-line chat boxes turn Enter into a newline instead of sending.
        if (isMessagingComposer) {
            return clickKeyboardSubmitKey(sendOnly = true)
        }

        // 3. For non-messaging Search / URL / single-line inputs, try native IME Enter action (API 30+).
        if (performImeEnter()) {
            return true
        }
        // 4. Fallback: find and click the Search / Go / Enter key on the soft keyboard window.
        if (clickKeyboardSubmitKey(sendOnly = false)) {
            return true
        }
        // 5. Fallback: click a visible Search / Go button or matching autocomplete suggestion.
        if (clickOnScreenSubmitOrSuggestion(queryText, liveNodes)) {
            return true
        }
        return false
    }

    private suspend fun clickLiveNodeOrGesture(
        node: AccessibilityNodeInfo,
        cand: InputTargetResolver.LiveCandidate,
    ): Boolean {
        StardiveSessionService.showPointerTap(cand.centerX.toFloat(), cand.centerY.toFloat())
        val clickableNode = if (node.isClickable) node else findClickableAncestor(node) ?: node
        if (runCatching { clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
            return true
        }
        return dispatchTapBoolean(cand.centerX.toFloat(), cand.centerY.toFloat())
    }

    override suspend fun performTaps(taps: List<Action>, decidedFrom: Observation) {
        if (taps.size <= 1) {
            super.performTaps(taps, decidedFrom)
            return
        }
        val builder = GestureDescription.Builder()
        var startOffset = 0L
        for (tap in taps) {
            val (x, y) = decidedFrom.pointOf(tap) ?: continue
            val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            builder.addStroke(GestureDescription.StrokeDescription(path, startOffset, 50L))
            startOffset += 110L
        }
        dispatchGestureSuspend(builder.build())
    }

    /**
     * Resolves the live AccessibilityNodeInfo matching [target] by ID/label/bounds rather than
     * trusting stale pre-animation coordinates. Performs direct node click/focus first, then
     * falls back to a fresh gesture tap on the live node's current center.
     */
    fun resolveHintBox(target: ScreenElement, number: Int, label: String = ""): ScreenHintBox {
        val liveNodes = collectLiveCandidates()
        val matchIdx = InputTargetResolver.findBestMatchIndex(
            target = target,
            candidates = liveNodes.map { it.second },
        )
        return if (matchIdx != null) {
            val c = liveNodes[matchIdx].second
            ScreenHintBox(
                left = c.left.toFloat(),
                top = c.top.toFloat(),
                right = c.right.toFloat(),
                bottom = c.bottom.toFloat(),
                number = number,
                label = label.ifBlank { target.label.take(24) },
            )
        } else {
            ScreenHintBox(
                left = target.x.toFloat(),
                top = target.y.toFloat(),
                right = (target.x + target.width).toFloat(),
                bottom = (target.y + target.height).toFloat(),
                number = number,
                label = label.ifBlank { target.label.take(24) },
            )
        }
    }

    override suspend fun retryTapAsGesture(action: Action, decidedFrom: Observation): Boolean {
        val (screenW, screenH) = currentDisplayBoundsPx()
        return when (action) {
            is Action.Tap -> {
                val target = decidedFrom.element(action.element) ?: return false
                val liveNodes = collectLiveCandidates()
                val matchIdx = InputTargetResolver.findBestMatchIndex(
                    target = target,
                    candidates = liveNodes.map { it.second },
                )
                val (tx, ty) = if (matchIdx != null) {
                    val c = liveNodes[matchIdx].second
                    clippedCenter(c.left, c.top, c.right, c.bottom, screenW.toDouble(), screenH.toDouble())
                } else {
                    if (target.packageName.isNotBlank() && lastEmittedPkg.isNotBlank() && target.packageName != lastEmittedPkg) {
                        return false
                    }
                    clippedCenter(target.x, target.y, target.x + target.width, target.y + target.height, screenW.toDouble(), screenH.toDouble())
                }
                StardiveSessionService.showPointerTap(tx, ty)
                dispatchTapBoolean(tx, ty)
            }
            is Action.TapPoint -> {
                val tx = action.x.toFloat().coerceIn(4f, (screenW - 4).coerceAtLeast(4).toFloat())
                val ty = action.y.toFloat().coerceIn(4f, (screenH - 4).coerceAtLeast(4).toFloat())
                StardiveSessionService.showPointerTap(tx, ty)
                dispatchTapBoolean(tx, ty)
            }
            else -> false
        }
    }

    private fun clippedCenter(
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        screenW: Double,
        screenH: Double,
    ): Pair<Float, Float> {
        val cl = left.coerceIn(0.0, screenW)
        val ct = top.coerceIn(0.0, screenH)
        val cr = right.coerceIn(cl, screenW)
        val cb = bottom.coerceIn(ct, screenH)
        return ((cl + cr) / 2.0).toFloat() to ((ct + cb) / 2.0).toFloat()
    }

    private fun hasClickAction(node: AccessibilityNodeInfo): Boolean =
        node.isClickable || runCatching {
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
        }.getOrDefault(false)

    private suspend fun performSmartTap(target: ScreenElement) {
        lastTappedElement = target
        val (screenW, screenH) = currentDisplayBoundsPx()
        val liveNodes = collectLiveCandidates()
        val matchIdx = InputTargetResolver.findBestMatchIndex(
            target = target,
            candidates = liveNodes.map { it.second },
        )
        if (matchIdx != null) {
            val (node, candidate) = liveNodes[matchIdx]
            val (tx, ty) = clippedCenter(candidate.left, candidate.top, candidate.right, candidate.bottom, screenW.toDouble(), screenH.toDouble())
            val isWebContext = InputTargetResolver.isBrowserPackage(candidate.packageName) || isWebViewNode(node)
            StardiveSessionService.showPointerTap(tx, ty)
            if (isWebContext) {
                // On Chrome / WebViews, ACTION_CLICK frequently returns true without firing JS/SPA handlers.
                // Focus the node and always dispatch a real touch gesture at its visible clipped center.
                runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
                val gestured = dispatchTapBoolean(tx, ty)
                if (!gestured) {
                    val clickableNode = if (hasClickAction(node)) node else findClickableAncestor(node) ?: node
                    runCatching { clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                }
                return
            }
            if (candidate.isEditable) {
                // Directly focus editable node first so typing lands in the intended field
                // instead of falling through to a browser address bar.
                runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
                val clicked = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                if (!clicked) {
                    dispatchTapBoolean(tx, ty)
                }
                return
            }
            val clickableNode = if (hasClickAction(node)) node else findClickableAncestor(node)
            if (clickableNode != null) {
                val clicked = runCatching { clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                if (clicked) return
            }
            dispatchTapBoolean(tx, ty)
            return
        }
        val (tx, ty) = clippedCenter(target.x, target.y, target.x + target.width, target.y + target.height, screenW.toDouble(), screenH.toDouble())
        StardiveSessionService.showPointerTap(tx, ty)
        dispatchTapBoolean(tx, ty)
    }

    private fun isWebViewNode(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            val cls = cur.className?.toString().orEmpty()
            if (cls.contains("WebView", ignoreCase = true)) return true
            cur = runCatching { cur.parent }.getOrNull()
            depth++
        }
        return false
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = runCatching { node?.parent }.getOrNull()
        var depth = 0
        while (cur != null && depth < 6) {
            if (hasClickAction(cur)) return cur
            cur = runCatching { cur.parent }.getOrNull()
            depth++
        }
        return null
    }

    private fun collectLiveCandidates(): List<Pair<AccessibilityNodeInfo, InputTargetResolver.LiveCandidate>> {
        val out = mutableListOf<Pair<AccessibilityNodeInfo, InputTargetResolver.LiveCandidate>>()
        val selfPkg = packageName
        val activeWindows = runCatching { windows }.getOrNull().orEmpty()
        for (window in activeWindows) {
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                continue
            }
            val root = window.root ?: continue
            if (root.packageName?.toString() == selfPkg && window.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                continue
            }
            traverseLiveNodes(root, out)
        }
        if (out.isEmpty()) {
            rootInActiveWindow?.let { traverseLiveNodes(it, out) }
        }
        return out
    }

    private fun traverseLiveNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<Pair<AccessibilityNodeInfo, InputTargetResolver.LiveCandidate>>,
    ) {
        if (node == null || out.size >= MAX_LIVE_CANDIDATES) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() > 4 && rect.height() > 4) {
            val tooltip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) node.tooltipText else null
            val label = sequenceOf(node.text, node.contentDescription, node.hintText, tooltip)
                .mapNotNull { it?.toString()?.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
            val id = node.viewIdResourceName?.substringAfterLast("/")?.orEmpty() ?: ""
            out += node to InputTargetResolver.LiveCandidate(
                identifier = id,
                label = label.take(80),
                left = rect.left.toDouble(),
                top = rect.top.toDouble(),
                right = rect.right.toDouble(),
                bottom = rect.bottom.toDouble(),
                isEditable = node.isEditable,
                isClickable = hasClickAction(node),
                isFocused = node.isFocused,
                packageName = node.packageName?.toString().orEmpty(),
                isMultiLine = node.isMultiLine,
            )
        }
        for (i in 0 until node.childCount) {
            traverseLiveNodes(node.getChild(i), out)
        }
    }

    private fun collectElements(
        node: AccessibilityNodeInfo?,
        out: MutableList<ScreenElement>,
        screenW: Double,
        screenH: Double,
        isKeyboardWindow: Boolean,
    ) {
        if (node == null || out.size >= MAX_COLLECTED_ELEMENTS) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val tooltip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) node.tooltipText else null
        val label = sequenceOf(node.text, node.contentDescription, node.hintText, tooltip)
            .mapNotNull { it?.toString()?.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        val id = node.viewIdResourceName?.substringAfterLast("/")?.orEmpty() ?: ""
        val isSensitive = ScreenPrivacyGuard.isSensitiveRawNode(
            isPasswordNode = node.isPassword,
            viewId = id,
            hintOrText = label,
            isEditable = node.isEditable,
        )
        val safeLabel = if (isSensitive) ScreenPrivacyGuard.REDACTED_LABEL else label.take(80)
        val isActionable = hasClickAction(node)
        val meaningful = isActionable || node.isEditable || node.isCheckable || node.isScrollable || label.isNotEmpty() || isSensitive

        val inBounds = rect.width() > 4 && rect.height() > 4 &&
            rect.right > 0 && rect.bottom > 0 &&
            rect.left < screenW && rect.top < screenH

        if (meaningful && inBounds && !(rect.width() >= screenW * 0.98 && rect.height() >= screenH * 0.98 && safeLabel.isEmpty())) {
            // Clip bounds strictly to the visible viewport so centerX/centerY never fall off-screen.
            val cl = rect.left.toDouble().coerceIn(0.0, screenW)
            val ct = rect.top.toDouble().coerceIn(0.0, screenH)
            val cr = rect.right.toDouble().coerceIn(cl, screenW)
            val cb = rect.bottom.toDouble().coerceIn(ct, screenH)
            if (cr - cl > 4.0 && cb - ct > 4.0) {
                val cls = node.className?.toString().orEmpty()
                val kind = when {
                    isSensitive -> "Password"
                    isKeyboardWindow -> "Key"
                    node.isEditable || cls.contains("EditText") -> "TextField"
                    node.isCheckable || cls.contains("Switch") || cls.contains("CheckBox") -> "Switch"
                    isActionable || cls.contains("Button") -> "Button"
                    cls.contains("Image") -> "Image"
                    cls.contains("TextView") -> "StaticText"
                    else -> "Element"
                }
                val actions = node.actionList
                val canFwd = node.isScrollable && actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
                val canBwd = node.isScrollable && actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }
                out += ScreenElement(
                    index = out.size + 1,
                    kind = kind,
                    label = safeLabel,
                    identifier = id,
                    x = cl,
                    y = ct,
                    width = cr - cl,
                    height = cb - ct,
                    isClickable = isActionable,
                    isEditable = node.isEditable,
                    isCheckable = node.isCheckable,
                    isKey = isKeyboardWindow,
                    isFocused = node.isFocused,
                    isPassword = isSensitive,
                    packageName = node.packageName?.toString().orEmpty(),
                    isScrollable = node.isScrollable,
                    canScrollForward = canFwd,
                    canScrollBackward = canBwd,
                )
            }
        }

        for (i in 0 until node.childCount) {
            collectElements(node.getChild(i), out, screenW, screenH, isKeyboardWindow)
        }
    }

    /**
     * Drops duplicate overlapping wrapper nodes with identical label/bounds so indices stay
     * compact and focused on actionable controls.
     */
    private fun deduplicateElements(raw: List<ScreenElement>): List<ScreenElement> {
        if (raw.size <= 1) return raw
        val kept = ArrayList<ScreenElement>(raw.size)
        for (el in raw) {
            val dupIdx = kept.indexOfFirst { prev ->
                prev.packageName == el.packageName &&
                    prev.label.equals(el.label, ignoreCase = true) &&
                    prev.isEditable == el.isEditable &&
                    prev.isCheckable == el.isCheckable &&
                    kotlin.math.abs(prev.centerX - el.centerX) <= 8.0 &&
                    kotlin.math.abs(prev.centerY - el.centerY) <= 8.0 &&
                    kotlin.math.abs(prev.width - el.width) <= 14.0 &&
                    kotlin.math.abs(prev.height - el.height) <= 14.0
            }
            if (dupIdx < 0) {
                kept.add(el)
            } else {
                val prev = kept[dupIdx]
                // Keep the richer / more actionable node (clickable, editable, or has resource ID).
                val elScore = (if (el.isClickable) 4 else 0) + (if (el.identifier.isNotBlank()) 2 else 0) + (if (el.label.isNotBlank()) 1 else 0)
                val prevScore = (if (prev.isClickable) 4 else 0) + (if (prev.identifier.isNotBlank()) 2 else 0) + (if (prev.label.isNotBlank()) 1 else 0)
                if (elScore > prevScore) {
                    kept[dupIdx] = el
                }
            }
        }
        return kept.mapIndexed { idx, el -> el.copy(index = idx + 1) }
    }

    private suspend fun dispatchTap(x: Float, y: Float) {
        StardiveSessionService.showPointerTap(x, y)
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 65L))
            .build()
        dispatchGestureSuspend(gesture)
    }

    private suspend fun dispatchScroll(direction: ScrollDirection, decidedFrom: Observation) {
        val width = decidedFrom.width.toFloat().coerceAtLeast(320f)
        val height = decidedFrom.height.toFloat().coerceAtLeast(480f)
        if (direction == ScrollDirection.UP) {
            val scrollables = collectScrollableNodes()
            val backwardCandidates = scrollables.filter { node ->
                node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }
            }
            for (node in backwardCandidates) {
                if (runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) }.getOrDefault(false)) {
                    return
                }
            }
            // If already at the top of a scrollable container or browser page, NEVER pull top-to-bottom
            // because Android Pull-to-Refresh triggers an unwanted page reload.
            if (scrollables.isNotEmpty() || InputTargetResolver.isBrowserPackage(decidedFrom.appPackage)) {
                return
            }
        }
        dispatchSwipe(direction.toPhysicalSwipeDirection(), width, height)
    }

    private fun collectScrollableNodes(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        val selfPkg = packageName
        val activeWindows = runCatching { windows }.getOrNull().orEmpty()
        for (window in activeWindows) {
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
            val root = window.root ?: continue
            if (root.packageName?.toString() == selfPkg && window.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                continue
            }
            collectScrollablesRecursive(root, out)
        }
        if (out.isEmpty()) {
            rootInActiveWindow?.let { collectScrollablesRecursive(it, out) }
        }
        return out
    }

    private fun collectScrollablesRecursive(
        node: AccessibilityNodeInfo?,
        out: MutableList<AccessibilityNodeInfo>,
    ) {
        if (node == null || out.size >= 40) return
        if (!node.isVisibleToUser) return
        if (node.isScrollable) {
            out += node
        }
        for (i in 0 until node.childCount) {
            collectScrollablesRecursive(node.getChild(i), out)
        }
    }

    private suspend fun dispatchSwipe(direction: SwipeDirection, width: Float, height: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val (sx, sy, ex, ey) = when (direction) {
            SwipeDirection.UP -> floatArrayOf(cx, height * 0.72f, cx, height * 0.28f)
            SwipeDirection.DOWN -> floatArrayOf(cx, height * 0.28f, cx, height * 0.72f)
            SwipeDirection.LEFT -> floatArrayOf(width * 0.80f, cy, width * 0.20f, cy)
            SwipeDirection.RIGHT -> floatArrayOf(width * 0.20f, cy, width * 0.80f, cy)
        }
        StardiveSessionService.showPointerSwipe(sx, sy, ex, ey)
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        dispatchGestureSuspend(gesture)
    }

    private suspend fun dispatchPathGesture(
        rawPoints: List<Pair<Double, Double>>,
        durationMs: Long,
        screenW: Float,
        screenH: Float,
    ) {
        if (rawPoints.size < 2) return
        val filtered = ArrayList<OverlayPoint>(rawPoints.size)
        for ((rx, ry) in rawPoints) {
            val x = rx.toFloat().coerceIn(8f, screenW - 8f)
            val y = ry.toFloat().coerceIn(16f, screenH - 16f)
            val prev = filtered.lastOrNull()
            if (prev == null || kotlin.math.hypot((x - prev.x).toDouble(), (y - prev.y).toDouble()) >= 0.75) {
                filtered.add(OverlayPoint(x, y))
            }
        }
        if (filtered.size == 1) {
            val last = rawPoints.last()
            val ex = last.first.toFloat().coerceIn(8f, screenW - 8f)
            val ey = last.second.toFloat().coerceIn(16f, screenH - 16f)
            val p0 = filtered.first()
            filtered.add(OverlayPoint(if (ex == p0.x && ey == p0.y) (ex + 2f).coerceAtMost(screenW - 8f) else ex, ey))
        }
        if (filtered.size < 2) return

        val clampedDuration = durationMs.coerceIn(220L, 4_000L)
        StardiveSessionService.showPointerPath(filtered, clampedDuration)

        val path = Path().apply {
            moveTo(filtered.first().x, filtered.first().y)
            for (i in 1 until filtered.size) {
                lineTo(filtered[i].x, filtered[i].y)
            }
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, clampedDuration))
            .build()
        val ok = dispatchGestureSuspend(gesture)
        if (!ok) {
            error("Unable to dispatch touch drawing stroke on screen.")
        }
    }

    private suspend fun dispatchGestureSuspend(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val ok = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null,
            )
            if (!ok && cont.isActive) cont.resume(false)
        }

    /** Executes a real Android Accessibility long-press gesture with configurable hold duration. */
    suspend fun performLongPress(x: Float, y: Float, holdDurationMs: Long): Boolean {
        val clampedHold = holdDurationMs.coerceIn(350L, 5_000L)
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, clampedHold))
            .build()
        return dispatchGestureSuspend(gesture)
    }

    /** Executes exactly two consecutive taps separated by [intervalMs] (never a third tap). */
    suspend fun performDoubleTap(x: Float, y: Float, intervalMs: Long = 110L): Pair<Boolean, Int> {
        val clampedGap = intervalMs.coerceIn(60L, 250L)
        val tap1Path = Path().apply { moveTo(x, y) }
        val tap1 = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(tap1Path, 0L, 50L))
            .build()
        if (!dispatchGestureSuspend(tap1)) return false to 0
        kotlinx.coroutines.delay(clampedGap)
        val tap2Path = Path().apply { moveTo(x, y) }
        val tap2 = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(tap2Path, 0L, 50L))
            .build()
        val ok2 = dispatchGestureSuspend(tap2)
        return ok2 to if (ok2) 2 else 1
    }

    /** Executes a real two-pointer smooth pinch-in / pinch-out gesture. */
    suspend fun performPinchZoom(
        p1Start: com.example.core.gaming.TouchPoint,
        p1End: com.example.core.gaming.TouchPoint,
        p2Start: com.example.core.gaming.TouchPoint,
        p2End: com.example.core.gaming.TouchPoint,
        durationMs: Long = 360L,
    ): Boolean {
        val clampedDur = durationMs.coerceIn(160L, 1_200L)
        val path1 = Path().apply {
            moveTo(p1Start.x, p1Start.y)
            lineTo(p1End.x, p1End.y)
        }
        val path2 = Path().apply {
            moveTo(p2Start.x, p2Start.y)
            lineTo(p2End.x, p2End.y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0L, clampedDur))
            .addStroke(GestureDescription.StrokeDescription(path2, 0L, clampedDur))
            .build()
        return dispatchGestureSuspend(gesture)
    }

    /** Executes a simultaneous 3-finger downward swipe screenshot gesture when supported by the OS. */
    suspend fun performThreeFingerScreenshot(
        tracks: List<Pair<com.example.core.gaming.TouchPoint, com.example.core.gaming.TouchPoint>>,
        durationMs: Long = 220L,
    ): Boolean {
        if (tracks.size < 3) return false
        val clampedDur = durationMs.coerceIn(120L, 600L)
        val builder = GestureDescription.Builder()
        tracks.take(3).forEach { (start, end) ->
            val path = Path().apply {
                moveTo(start.x, start.y)
                lineTo(end.x, end.y)
            }
            builder.addStroke(GestureDescription.StrokeDescription(path, 0L, clampedDur))
        }
        return dispatchGestureSuspend(builder.build())
    }

    /** Executes a smooth single-pointer swipe between two mapped coordinates. */
    suspend fun performSwipePointToPoint(
        start: com.example.core.gaming.TouchPoint,
        end: com.example.core.gaming.TouchPoint,
        durationMs: Long = 260L,
    ): Boolean {
        val path = Path().apply {
            moveTo(start.x, start.y)
            lineTo(end.x, end.y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 900L)))
            .build()
        return dispatchGestureSuspend(gesture)
    }

    /** Captures the current screen using authorized Android APIs (never bypasses FLAG_SECURE). */
    suspend fun takeAuthorizedScreenshotBytes(): ByteArray? {
        val check = observeInternal(includeImage = false, allowSensitiveBypass = false)
        if (check.privacyBlockedReason != null) return null
        val a11yShot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) captureScreenshotJpeg() else null
        return a11yShot ?: MediaProjectionCaptureService.captureJpeg()
    }

    /** Exposes this live AccessibilityService as a [com.example.core.gaming.TouchGestureBackend]. */
    fun asTouchGestureBackend(): com.example.core.gaming.TouchGestureBackend {
        val service = this
        return object : com.example.core.gaming.TouchGestureBackend {
            override val isReady: Boolean get() = instance.value === service
            override val unavailableReason: String = "Accessibility Service disconnected."

            override suspend fun dispatchTap(x: Float, y: Float, durationMs: Long): Boolean {
                val p = Path().apply { moveTo(x, y) }
                val g = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(p, 0L, durationMs.coerceIn(30L, 200L)))
                    .build()
                return dispatchGestureSuspend(g)
            }

            override suspend fun dispatchLongPress(x: Float, y: Float, holdDurationMs: Long): Boolean =
                performLongPress(x, y, holdDurationMs)

            override suspend fun dispatchDoubleTap(x: Float, y: Float, intervalMs: Long): Pair<Boolean, Int> =
                performDoubleTap(x, y, intervalMs)

            override suspend fun dispatchPinchZoom(
                p1Start: com.example.core.gaming.TouchPoint,
                p1End: com.example.core.gaming.TouchPoint,
                p2Start: com.example.core.gaming.TouchPoint,
                p2End: com.example.core.gaming.TouchPoint,
                durationMs: Long,
            ): Boolean = performPinchZoom(p1Start, p1End, p2Start, p2End, durationMs)

            override suspend fun dispatchThreeFingerScreenshot(
                tracks: List<Pair<com.example.core.gaming.TouchPoint, com.example.core.gaming.TouchPoint>>,
                durationMs: Long,
            ): Boolean = performThreeFingerScreenshot(tracks, durationMs)

            override suspend fun dispatchSwipe(
                start: com.example.core.gaming.TouchPoint,
                end: com.example.core.gaming.TouchPoint,
                durationMs: Long,
            ): Boolean = performSwipePointToPoint(start, end, durationMs)

            override suspend fun captureScreenshotFallback(): ByteArray? = takeAuthorizedScreenshotBytes()

            override suspend fun triggerSystemScreenshotApi(): Boolean =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                } else {
                    false
                }

            override suspend fun isProtectedScreen(): Boolean {
                val obs = observeInternal(includeImage = false, allowSensitiveBypass = false)
                return obs.privacyBlockedReason != null
            }
        }
    }

    private fun typeIntoTarget(
        text: String,
        explicitTarget: ScreenElement?,
        replace: Boolean,
    ) {
        val liveNodes = collectLiveCandidates()
        val candidates = liveNodes.map { it.second }
        val focusedIndex = candidates.indexOfFirst { it.isFocused && it.isEditable }.takeIf { it >= 0 }
        val targetHint = explicitTarget ?: lastTappedElement

        val resolvedIdx = InputTargetResolver.chooseTypingTargetIndex(
            focusedIndex = focusedIndex,
            lastTapped = targetHint,
            candidates = candidates,
            allowAddressBarFallback = false,
        )

        val target = if (resolvedIdx != null) {
            liveNodes[resolvedIdx].first
        } else {
            val osFocused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (osFocused != null && osFocused.isEditable) {
                val id = osFocused.viewIdResourceName?.substringAfterLast("/")?.orEmpty() ?: ""
                val lbl = osFocused.text?.toString().orEmpty()
                val pkg = osFocused.packageName?.toString().orEmpty()
                val tappedNonBar = targetHint != null &&
                    !InputTargetResolver.isAddressBar(targetHint.identifier, targetHint.label, targetHint.packageName)
                if (tappedNonBar && InputTargetResolver.isAddressBar(id, lbl, pkg)) {
                    error("Refused to type into the browser address bar because a page input was selected. Tap the exact field first.")
                }
                osFocused
            } else {
                error("No specific input field is focused. Pass 'element' to type_text or tap the exact field first.")
            }
        }

        // Ensure the resolved node actually holds input focus before mutating its text.
        if (!target.isFocused) {
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        }

        val existing = target.text?.toString().orEmpty()
        val finalText = if (replace || existing.isEmpty()) text else "$existing$text"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        val setOk = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk && target.isEditable) {
            if (!ClipboardAccess.isEnabled(this)) {
                error("Clipboard access is turned off in Settings → Permissions, so Stardive cannot paste into this field.")
            }
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("stardive", finalText))
            target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
    }

    private fun performImeEnter(): Boolean {
        val target = findFocusedEditableNode() ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return false
    }

    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) return focused
        val liveNodes = collectLiveCandidates()
        val focusedIdx = liveNodes.indexOfFirst { it.second.isFocused && it.second.isEditable }.takeIf { it >= 0 }
        val resolvedIdx = InputTargetResolver.chooseTypingTargetIndex(
            focusedIndex = focusedIdx,
            lastTapped = lastTappedElement,
            candidates = liveNodes.map { it.second },
            allowAddressBarFallback = true,
        )
        return resolvedIdx?.let { liveNodes[it].first }
    }

    private suspend fun clickKeyboardSubmitKey(sendOnly: Boolean = false): Boolean {
        val activeWindows = runCatching { windows }.getOrNull().orEmpty()
        val imeWindows = activeWindows.filter { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val imeCandidates = mutableListOf<Pair<AccessibilityNodeInfo, InputTargetResolver.LiveCandidate>>()
        for (w in imeWindows) {
            w.root?.let { traverseLiveNodes(it, imeCandidates) }
        }
        if (imeCandidates.isEmpty()) return false

        val imeActionTokens = if (sendOnly) {
            listOf("send", "send message", "भेजें")
        } else {
            listOf("search", "go", "enter", "done", "next", "send", "ime_action")
        }
        val (screenW, screenH) = currentDisplayBoundsPx()
        val match = imeCandidates.filter { (_, c) ->
            val id = c.identifier.lowercase()
            val lbl = c.label.lowercase().trim()
            val isActionKey = if (sendOnly) {
                lbl in imeActionTokens || id.contains("ime_action_send") || (id.contains("send") && !id.contains("newline") && !id.contains("enter"))
            } else {
                imeActionTokens.any { lbl == it || id.contains("ime_action") || id.contains("enter") || id.contains("search") }
            }
            isActionKey && c.right > screenW * 0.65 && c.bottom > screenH * 0.6
        }.maxByOrNull { (_, c) -> c.centerX + c.centerY }

        if (match != null) {
            val (node, cand) = match
            return clickLiveNodeOrGesture(node, cand)
        }
        return false
    }

    private suspend fun clickOnScreenSubmitOrSuggestion(
        queryText: String,
        preCollected: List<Pair<AccessibilityNodeInfo, InputTargetResolver.LiveCandidate>>? = null,
    ): Boolean {
        val liveNodes = preCollected ?: collectLiveCandidates()
        val q = queryText.trim().lowercase()

        // Prefer explicit Search/Go/Send submit buttons first.
        val buttonMatch = liveNodes.firstOrNull { (_, c) ->
            if (!c.isClickable || c.isEditable) return@firstOrNull false
            val id = c.identifier.lowercase()
            val lbl = c.label.lowercase()
            id.contains("search_go_btn") ||
                id.contains("search_submit") ||
                id.contains("submit") ||
                InputTargetResolver.isSendButton(c.identifier, c.label) ||
                lbl == "search" ||
                lbl == "go" ||
                lbl == "google search"
        }
        if (buttonMatch != null) {
            val (node, cand) = buttonMatch
            return clickLiveNodeOrGesture(node, cand)
        }

        // Next, look for an autocomplete suggestion row matching the query (Google Search / Chrome omnibox).
        if (q.length >= 2) {
            val suggestionMatch = liveNodes.firstOrNull { (_, c) ->
                if (c.isEditable || !c.isClickable) return@firstOrNull false
                val lbl = c.label.trim().lowercase()
                lbl == q || (lbl.startsWith(q) && lbl.length <= q.length + 24)
            }
            if (suggestionMatch != null) {
                val (node, cand) = suggestionMatch
                return clickLiveNodeOrGesture(node, cand)
            }
        }
        return false
    }

    private suspend fun dispatchTapBoolean(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 65L))
            .build()
        return dispatchGestureSuspend(gesture)
    }

    private fun openAppOrWebFallback(
        name: String,
        query: String = "",
        forceWeb: Boolean = false,
    ): OpenAppOutcome {
        val trimmed = name.trim()
        val target = trimmed.lowercase()
        val webFallback = AppWebFallback.fallbackFor(trimmed, query = query)

        // If the caller asked for a web fallback directly (e.g. YouTube app failed/looped),
        // explicitly asked for "<App> Web"/a website, passed a URL/domain, or requested a browser with a query,
        // launch the validated HTTPS URL immediately in Chrome instead of opening a bare browser app.
        val isDirectUrlOrBrowserQuery = AppWebFallback.sanitizeHttpsUrl(trimmed) != null ||
            (AppWebFallback.isBrowserAppName(trimmed) && query.isNotBlank())
        if ((forceWeb || AppWebFallback.isExplicitWebRequest(trimmed) || isDirectUrlOrBrowserQuery) && webFallback != null) {
            return openWebUrlInBrowser(webFallback)
        }

        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
        val knownPackages = AppWebFallback.knownPackagesFor(trimmed).toSet()
        val canonical = AppWebFallback.canonicalAppName(trimmed)
        val canonicalLower = canonical.lowercase()

        val best = apps.firstOrNull {
            it.loadLabel(pm).toString().equals(trimmed, ignoreCase = true) ||
                it.loadLabel(pm).toString().equals(canonical, ignoreCase = true)
        } ?: apps.firstOrNull {
            it.activityInfo.packageName in knownPackages
        } ?: apps.firstOrNull {
            val lbl = it.loadLabel(pm).toString().lowercase()
            lbl.contains(target) || (canonicalLower.length >= 3 && lbl.contains(canonicalLower))
        }

        if (best != null) {
            val launch = pm.getLaunchIntentForPackage(best.activityInfo.packageName)
                ?: if (webFallback != null) return openWebUrlInBrowser(webFallback) else error("Cannot launch \"$trimmed\"")
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
            return OpenAppOutcome(
                openedName = best.loadLabel(pm).toString().ifBlank { trimmed },
                usedWebFallback = false,
            )
        }

        // Direct package lookup fallback (helps if a launcher alias hides the label).
        for (pkg in knownPackages) {
            val direct = pm.getLaunchIntentForPackage(pkg)
            if (direct != null) {
                direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(direct)
                return OpenAppOutcome(openedName = trimmed, usedWebFallback = false)
            }
        }

        // Native app isn't installed -> automatically try its official web app (e.g. WhatsApp Web).
        if (webFallback != null) {
            return openWebUrlInBrowser(webFallback)
        }

        error("App \"$trimmed\" not found and no web version is configured")
    }

    private fun openWebUrlInBrowser(target: AppWebFallback.FallbackTarget): OpenAppOutcome {
        val safeUrl = AppWebFallback.sanitizeHttpsUrl(target.url)
            ?: error("Blocked unsafe URL scheme; only https:// links are allowed.")
        val uri = Uri.parse(safeUrl)
        val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.android.chrome")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchedChrome = runCatching {
            if (chromeIntent.resolveActivity(packageManager) != null) {
                startActivity(chromeIntent)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (!launchedChrome) {
            val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(fallbackIntent)
        }
        return OpenAppOutcome(
            openedName = target.displayName,
            usedWebFallback = true,
            webUrl = safeUrl,
            note = target.note,
        )
    }

    override fun installedAiAgents(): List<String> = ExternalAiBridge.discoverInstalled(packageManager)

    private suspend fun captureScreenshotJpeg(): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { cont ->
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val bytes = runCatching {
                                val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                    ?: return@runCatching null
                                val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                                val scale = (MAX_CAPTURE_DIM_PX / maxOf(soft.width, soft.height)).coerceAtMost(1f)
                                val scaled = if (scale < 1f) {
                                    Bitmap.createScaledBitmap(
                                        soft,
                                        (soft.width * scale).toInt().coerceAtLeast(1),
                                        (soft.height * scale).toInt().coerceAtLeast(1),
                                        true,
                                    )
                                } else soft
                                val out = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, CAPTURE_JPEG_QUALITY, out)
                                if (scaled !== soft) scaled.recycle()
                                soft.recycle()
                                hw.recycle()
                                result.hardwareBuffer.close()
                                out.toByteArray()
                            }.getOrNull()
                            if (cont.isActive) cont.resume(bytes)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            }
        }
    }

    private fun currentDisplayBoundsPx(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching {
                getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds
            }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val metrics = resources.displayMetrics
        return metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
    }

    companion object {
        private const val MAX_LIVE_CANDIDATES = 280
        private const val MAX_COLLECTED_ELEMENTS = 220
        private const val MAX_CAPTURE_DIM_PX = 1280f
        private const val CAPTURE_JPEG_QUALITY = 82
        private const val CONTENT_EVENT_THROTTLE_MS = 280L
        private const val SCREENSHOT_CACHE_TTL_MS = 1_200L

        private data class CachedShot(
            val revision: Long,
            val bytes: ByteArray,
            val capturedAtMs: Long,
        )

        @Volatile
        private var lastCachedShot: CachedShot? = null

        private val revisionCounter = AtomicLong(0L)
        private val _screenChanges = MutableStateFlow(ScreenChangeEvent())
        val screenChanges: StateFlow<ScreenChangeEvent> = _screenChanges.asStateFlow()

        private val _instance = MutableStateFlow<StardiveAccessibilityService?>(null)
        val instance: StateFlow<StardiveAccessibilityService?> = _instance.asStateFlow()
    }
}
