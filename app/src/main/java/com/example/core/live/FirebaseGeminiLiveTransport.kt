package com.example.core.live

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveServerMessage
import com.google.firebase.ai.type.LiveServerSetupComplete
import com.google.firebase.ai.type.LiveServerToolCall
import com.google.firebase.ai.type.LiveServerToolCallCancellation
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.LiveSessionResumptionUpdate
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SessionResumptionConfig
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keyless Gemini 4 Live transport backed by Firebase AI Logic (`Firebase.ai`) and App Check.
 * Runs all connection, handshake, and receive work on [Dispatchers.IO] and always rethrows
 * real connection failures so the session controller never falsely enters RUNNING state.
 */
@OptIn(PublicPreviewAPI::class)
class FirebaseGeminiLiveTransport(
    private val scope: CoroutineScope,
    private val handshakeTimeoutMs: Long = DEFAULT_HANDSHAKE_TIMEOUT_MS,
) : LiveTransport {

    private val _events = MutableSharedFlow<LiveServerEvent>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: Flow<LiveServerEvent> = _events.asSharedFlow()

    private val setupReady = AtomicBoolean(false)
    private val closing = AtomicBoolean(false)
    private val reconnecting = AtomicBoolean(false)

    @Volatile
    private var activeConfig: LiveSetupConfig? = null

    @Volatile
    private var activeSession: LiveSession? = null

    @Volatile
    private var resumptionHandle: String? = null

    private var receiveJob: Job? = null
    private var writerJob: Job? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempts = 0

    private val outboundQueue = Channel<suspend (LiveSession) -> Unit>(
        capacity = 96,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    override val isSetupComplete: Boolean
        get() = setupReady.get()

    override suspend fun connect(config: LiveSetupConfig) = withContext(Dispatchers.IO) {
        closing.set(false)
        reconnectAttempts = 0
        resumptionHandle = config.resumptionHandle
        activeConfig = config
        startWriterLoop()
        openSession(config)
    }

    private suspend fun openSession(config: LiveSetupConfig) = withContext(Dispatchers.IO) {
        setupReady.set(false)
        val previous = activeSession
        activeSession = null
        if (previous != null) {
            runCatching { previous.close() }
        }

        try {
            val modelName = config.model.removePrefix("models/")
            Log.d(TAG, "Connecting Firebase AI Logic liveModel=$modelName")
            val generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                if (config.voiceName.isNotBlank()) {
                    speechConfig = SpeechConfig(voice = Voice(config.voiceName))
                }
                inputAudioTranscription = AudioTranscriptionConfig()
                outputAudioTranscription = AudioTranscriptionConfig()
            }
            val toolList = if (config.tools.isNotEmpty()) {
                val allowed = config.tools.map { it.name }.toSet()
                listOf(Tool.functionDeclarations(buildFirebaseDeclarations(allowed)))
            } else {
                emptyList()
            }
            val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                modelName = modelName,
                generationConfig = generationConfig,
                tools = toolList,
                systemInstruction = content { text(config.systemInstruction) },
            )

            val handle = resumptionHandle
            val session = withTimeout(handshakeTimeoutMs) {
                if (!handle.isNullOrBlank()) {
                    liveModel.connect(SessionResumptionConfig(handle))
                } else {
                    liveModel.connect()
                }
            }
            if (closing.get()) {
                runCatching { session.close() }
                throw CancellationException("Session closed during connect")
            }

            activeSession = session
            setupReady.set(true)
            reconnectAttempts = 0
            reconnecting.set(false)
            Log.d(TAG, "Firebase Live session connected (setupComplete)")
            _events.tryEmit(LiveServerEvent.SetupComplete)

            receiveJob?.cancel()
            receiveJob = scope.launch(Dispatchers.IO) {
                try {
                    session.receive().collect { message ->
                        handleServerMessage(message)
                    }
                    if (!closing.get() && !reconnecting.get()) {
                        if (!resumptionHandle.isNullOrBlank() && reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
                            scheduleReconnect("Live session closed")
                        } else {
                            _events.tryEmit(LiveServerEvent.Error("Firebase Live stream closed by server.", recoverable = false))
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    if (!closing.get()) {
                        val msg = formatFirebaseError(e, "Firebase Gemini Live stream ended")
                        Log.e(TAG, msg, e)
                        if (!resumptionHandle.isNullOrBlank() && reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
                            scheduleReconnect(msg)
                        } else {
                            _events.tryEmit(LiveServerEvent.Error(msg, recoverable = false))
                        }
                    }
                } finally {
                    setupReady.set(false)
                }
            }
        } catch (te: TimeoutCancellationException) {
            setupReady.set(false)
            val secs = (handshakeTimeoutMs / 1000L).coerceAtLeast(1L)
            val msg = "Firebase Live connection timed out after ${secs}s. Check network & App Check, or add your Gemini API key in Settings."
            if (!closing.get()) {
                Log.e(TAG, msg, te)
            }
            throw IllegalStateException(msg, te)
        } catch (ce: CancellationException) {
            setupReady.set(false)
            throw ce
        } catch (e: Exception) {
            setupReady.set(false)
            val msg = formatFirebaseError(e, "Failed to connect to Firebase Live")
            if (!closing.get()) {
                Log.e(TAG, msg, e)
            }
            throw IllegalStateException(msg, e)
        }
    }

    private fun startWriterLoop() {
        writerJob?.cancel()
        writerJob = scope.launch(Dispatchers.IO) {
            for (action in outboundQueue) {
                val session = activeSession ?: continue
                if (closing.get() || session.isClosed()) continue
                runCatching { action(session) }
                    .onFailure { e -> Log.w(TAG, "Outbound live frame failed: ${e.javaClass.simpleName}: ${e.localizedMessage}") }
            }
        }
    }

    private fun handleServerMessage(message: LiveServerMessage) {
        when (message) {
            is LiveServerSetupComplete -> {
                setupReady.set(true)
                _events.tryEmit(LiveServerEvent.SetupComplete)
            }

            is LiveServerContent -> {
                if (message.interrupted) {
                    _events.tryEmit(LiveServerEvent.Interrupted)
                }
                message.inputTranscription?.text?.takeIf { it.isNotEmpty() }?.let { text ->
                    _events.tryEmit(LiveServerEvent.InputTranscription(text = text, finished = false))
                }
                message.outputTranscription?.text?.takeIf { it.isNotEmpty() }?.let { text ->
                    _events.tryEmit(LiveServerEvent.OutputTranscription(text = text, finished = false))
                }
                message.content?.parts?.forEach { part ->
                    when (part) {
                        is TextPart -> if (part.text.isNotEmpty()) {
                            _events.tryEmit(LiveServerEvent.OutputText(part.text))
                        }
                        is InlineDataPart -> if (part.mimeType.startsWith("audio/") && part.inlineData.isNotEmpty()) {
                            _events.tryEmit(LiveServerEvent.AudioChunk(pcmBytes = part.inlineData, mimeType = part.mimeType))
                        }
                        else -> Unit
                    }
                }
                if (message.turnComplete) {
                    _events.tryEmit(LiveServerEvent.TurnComplete)
                }
            }

            is LiveServerToolCall -> {
                val calls = message.functionCalls.mapIndexed { index, fc ->
                    LiveFunctionCall(
                        id = fc.id?.takeIf { it.isNotBlank() } ?: "call_$index",
                        name = fc.name,
                        args = jsonMapToOrgJson(fc.args),
                    )
                }
                if (calls.isNotEmpty()) {
                    _events.tryEmit(LiveServerEvent.ToolCall(calls))
                }
            }

            is LiveServerToolCallCancellation -> {
                if (message.functionIds.isNotEmpty()) {
                    _events.tryEmit(LiveServerEvent.ToolCallCancellation(message.functionIds))
                }
            }

            is LiveServerGoAway -> {
                val left = message.timeLeft.toString()
                _events.tryEmit(LiveServerEvent.GoAway(timeLeft = left))
                scheduleReconnect("Server sent goAway ($left)")
            }

            is LiveSessionResumptionUpdate -> {
                val handle = message.newHandle?.takeIf { it.isNotBlank() }
                val resumable = message.resumable ?: (handle != null)
                if (resumable && handle != null) {
                    resumptionHandle = handle
                }
                _events.tryEmit(LiveServerEvent.SessionResumptionUpdate(newHandle = handle, resumable = resumable))
            }

            else -> Unit
        }
    }

    override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean {
        if (!setupReady.get() || closing.get() || pcm16Bytes.isEmpty()) return false
        return outboundQueue.trySend { session ->
            session.sendAudioRealtime(InlineData(pcm16Bytes, "audio/pcm;rate=$sampleRate"))
        }.isSuccess
    }

    override fun sendScreenImage(jpegBytes: ByteArray): Boolean {
        if (!setupReady.get() || closing.get() || jpegBytes.isEmpty()) return false
        return outboundQueue.trySend { session ->
            session.sendVideoRealtime(InlineData(jpegBytes, "image/jpeg"))
        }.isSuccess
    }

    override fun sendText(text: String): Boolean {
        val trimmed = text.trim()
        if (!setupReady.get() || closing.get() || trimmed.isEmpty()) return false
        return outboundQueue.trySend { session ->
            session.sendTextRealtime(trimmed)
        }.isSuccess
    }

    override fun sendAudioStreamEnd(): Boolean {
        if (!setupReady.get() || closing.get()) return false
        return outboundQueue.trySend { session ->
            session.sendStopActivityRealtime()
        }.isSuccess
    }

    override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean {
        if (!setupReady.get() || closing.get()) return false
        val responseJson = orgJsonToKxObject(payload)
        return outboundQueue.trySend { session ->
            session.sendFunctionResponse(
                listOf(
                    FunctionResponsePart(
                        name = name,
                        response = responseJson,
                        id = callId,
                    )
                )
            )
        }.isSuccess
    }

    private fun scheduleReconnect(reason: String) {
        if (closing.get() || !reconnecting.compareAndSet(false, true)) return
        val cfg = activeConfig ?: run {
            reconnecting.set(false)
            return
        }
        reconnectJob?.cancel()
        reconnectJob = scope.launch(Dispatchers.IO) {
            try {
                reconnectAttempts++
                if (reconnectAttempts > MAX_RECONNECT_ATTEMPTS) {
                    _events.tryEmit(LiveServerEvent.Error("Lost Firebase Live session: $reason", recoverable = false))
                    return@launch
                }
                _events.tryEmit(LiveServerEvent.Reconnecting(reconnectAttempts, reason))
                setupReady.set(false)
                val old = activeSession
                activeSession = null
                receiveJob?.cancel()
                runCatching { old?.close() }
                delay(minOf(2500L, reconnectAttempts * 450L))
                openSession(cfg)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!closing.get()) {
                    val msg = formatFirebaseError(e, "Failed to resume Firebase Live session")
                    Log.e(TAG, msg, e)
                    _events.tryEmit(LiveServerEvent.Error(msg, recoverable = false))
                }
            } finally {
                reconnecting.set(false)
            }
        }
    }

    override fun close() {
        closing.set(true)
        setupReady.set(false)
        reconnecting.set(false)
        reconnectJob?.cancel()
        reconnectJob = null
        receiveJob?.cancel()
        receiveJob = null
        writerJob?.cancel()
        writerJob = null
        outboundQueue.close()
        val session = activeSession
        activeSession = null
        if (session != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { session.close() }
            }
        }
    }

    companion object {
        private const val TAG = "FirebaseGeminiLive"
        private const val MAX_RECONNECT_ATTEMPTS = 3
        const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 15_000L

        internal fun formatFirebaseError(e: Throwable, fallback: String): String {
            val type = e.javaClass.simpleName
            val detail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
            val causeDetail = e.cause?.let { c ->
                val cm = c.localizedMessage?.takeIf { it.isNotBlank() } ?: c.javaClass.simpleName
                " (cause: $cm)"
            }.orEmpty()
            val combined = GeminiLiveProtocol.redactApiKey("$detail$causeDetail")
            val lower = combined.lowercase()
            val hint = when {
                "403" in lower || "appcheck" in lower || "app check" in lower || "attestation" in lower ->
                    " — App Check rejected this build. Register the debug token or switch to My Gemini API Key in Settings."
                "handshake" in lower ->
                    " — Server rejected Live setup ($type). Check App Check & Firebase AI Logic API status."
                else -> ""
            }
            return "$combined$hint"
        }

        private fun buildFirebaseDeclarations(allowedNames: Set<String> = emptySet()): List<FunctionDeclaration> {
            val all = listOf(
                "read_screen" to FunctionDeclaration(
                    name = "read_screen",
                    description = "Read the visible Android UI elements and current interactionMode (act or hint), optionally attaching a fresh screen snapshot. Automatically waits briefly if the website says please wait/fetching unless wait_if_loading=false.",
                    parameters = mapOf(
                        "include_image" to Schema.boolean(description = "Whether to also send a compressed screenshot"),
                        "wait_if_loading" to Schema.boolean(description = "Wait continuously if website says please wait / fetching / loading (default true)"),
                    ),
                    optionalParameters = listOf("include_image", "wait_if_loading"),
                ),
                "watch_screen" to FunctionDeclaration(
                    name = "watch_screen",
                    description = "Wait a few seconds and watch the screen continuously when a website or app says 'please wait', 'we are fetching', 'searching', or 'loading'. Automatically captures and sends burst photos the moment the screen changes so you can analyze real results without switching websites.",
                    parameters = mapOf(
                        "duration_seconds" to Schema.integer(description = "How many seconds to watch continuously (2 to 15, default 8)"),
                        "reason" to Schema.string(description = "What loading/fetching state or screen update you are watching for"),
                    ),
                    optionalParameters = listOf("duration_seconds", "reason"),
                ),
                "highlight" to FunctionDeclaration(
                    name = "highlight",
                    description = "Encircle one or more UI elements on screen with numbered glowing rings and a nearby action word (Click, Type, Slide, Open) without touching the screen.",
                    parameters = mapOf(
                        "elements" to Schema.array(
                            items = Schema.integer(description = "Element index from read_screen"),
                            description = "Element indices from read_screen to circle",
                        ),
                        "action" to Schema.string(description = "Action word shown next to the ring, e.g. Click, Type, Slide, Open, Toggle"),
                        "note" to Schema.string(description = "Short label shown next to the action word"),
                    ),
                    optionalParameters = listOf("action", "note"),
                ),
                "open_app" to FunctionDeclaration(
                    name = "open_app",
                    description = "Launch an installed Android app by name. If not installed or force_web=true (e.g. YouTube app errored), opens its web version in Chrome (optionally searching 'query'). Do NOT use bare open_app(app='Chrome') to open a website — use open_url instead.",
                    parameters = mapOf(
                        "app" to Schema.string(description = "App name, e.g. YouTube, YouTube Web, WhatsApp, Chrome, or Settings"),
                        "query" to Schema.string(description = "Optional search query for web fallback (e.g. YouTube video title)"),
                        "force_web" to Schema.boolean(description = "Set true to skip a broken native app and open its web version directly in Chrome"),
                    ),
                    optionalParameters = listOf("query", "force_web"),
                ),
                "open_url" to FunctionDeclaration(
                    name = "open_url",
                    description = "Open a real HTTPS website URL (or official portal/search link) directly in Chrome. Always use this when the user asks to open a website, AI site, link, or official form (after noting you can't fill sensitive details).",
                    parameters = mapOf(
                        "url" to Schema.string(description = "Official HTTPS URL to open, e.g. https://chatgpt.com or https://jeemain.nta.nic.in"),
                        "label" to Schema.string(description = "Short friendly name for the website or portal, e.g. ChatGPT or JEE Main Official Portal"),
                        "query" to Schema.string(description = "Optional search query if exact official URL is unknown (opens safe HTTPS Google Search)"),
                    ),
                    optionalParameters = listOf("url", "label", "query"),
                ),
                "tap" to FunctionDeclaration(
                    name = "tap",
                    description = "Tap a UI element by its element index from read_screen, or by x/y pixel coordinates ONLY when the target is genuinely visible on screen. NEVER guess coordinates or tap top-bar fallbacks when a target is missing. In Hint mode, encircles the target labeled 'Click'.",
                    parameters = mapOf(
                        "element" to Schema.integer(description = "Element index from read_screen"),
                        "x" to Schema.double(description = "Screen X coordinate in pixels"),
                        "y" to Schema.double(description = "Screen Y coordinate in pixels"),
                        "target" to Schema.string(description = "Exact visible label or visual description of what you are tapping (e.g. 'Play', 'red dot'). Never guess if missing."),
                        "allow_multiple" to Schema.boolean(description = "Set true ONLY when multiple taps are genuinely required (stepper, keypad, zoom) and not stuck"),
                    ),
                    optionalParameters = listOf("element", "x", "y", "target", "allow_multiple"),
                ),
                "type_text" to FunctionDeclaration(
                    name = "type_text",
                    description = "Type text into a specific editable input element (preferred) or the currently focused field. Set submit=true for search boxes so it searches immediately. Verifies twice after typing. In Hint mode, circles the field labeled 'Type'.",
                    parameters = mapOf(
                        "text" to Schema.string(description = "Text to type"),
                        "element" to Schema.integer(description = "Target editable element index from read_screen"),
                        "replace" to Schema.boolean(description = "Replace existing text (default true)"),
                        "submit" to Schema.boolean(description = "Press Enter / Search after typing (auto-enabled for search & URL bars)"),
                    ),
                    optionalParameters = listOf("element", "replace", "submit"),
                ),
                "scroll" to FunctionDeclaration(
                    name = "scroll",
                    description = "Scroll the visible page or list in a viewport direction: 'down' moves down the page to see lower content (finger swipes bottom-to-top, never reloads), 'up' moves up to see upper content (won't pull-to-refresh if already at top), 'left'/'right' scrolls horizontally.",
                    parameters = mapOf(
                        "direction" to Schema.enumeration(
                            values = listOf("down", "up", "left", "right"),
                            description = "Viewport scroll direction",
                        ),
                    ),
                ),
                "reload_page" to FunctionDeclaration(
                    name = "reload_page",
                    description = "Reload/refresh the current webpage or feed. ONLY call this when the user explicitly asks to reload or refresh (or a page failed to load) — NEVER call this to scroll.",
                    parameters = emptyMap(),
                ),
                "swipe" to FunctionDeclaration(
                    name = "swipe",
                    description = "Raw physical finger swipe (NOT page scroll direction): direction='down' drags top-to-bottom and triggers Pull-to-Refresh RELOAD if at the top of a page! Always use the `scroll` tool to scroll down/up a page.",
                    parameters = mapOf(
                        "direction" to Schema.enumeration(
                            values = listOf("up", "down", "left", "right"),
                            description = "Physical finger swipe direction",
                        ),
                    ),
                ),
                "draw_shape" to FunctionDeclaration(
                    name = "draw_shape",
                    description = "Draw a line, arrow, circle, oval, rectangle, square, triangle, star, house, heart, cloud, sun, tree, checkmark, cross, smiley, diamond, hexagon, polygon, or freehand polyline either as a real touch stroke inside a drawing/canvas/paint/notes app (mode='touch_gesture') or as a floating visual annotation over any screen (mode='overlay'). Supports screen pixel coordinates or normalized 0..1000 coordinates.",
                    parameters = mapOf(
                        "shape" to Schema.enumeration(
                            values = listOf(
                                "line", "arrow", "circle", "oval", "rectangle", "square", "triangle", "star",
                                "house", "heart", "cloud", "sun", "tree", "checkmark", "cross", "smiley",
                                "diamond", "hexagon", "polyline", "polygon",
                            ),
                            description = "Shape or stroke type to draw",
                        ),
                        "mode" to Schema.enumeration(
                            values = listOf("auto", "touch_gesture", "overlay"),
                            description = "'auto' (default) picks touch stroke inside drawing/paint/notes apps or visual overlay elsewhere",
                        ),
                        "x1" to Schema.double(description = "Start X (or bounding box left X)"),
                        "y1" to Schema.double(description = "Start Y (or bounding box top Y)"),
                        "x2" to Schema.double(description = "End X (or bounding box right X)"),
                        "y2" to Schema.double(description = "End Y (or bounding box bottom Y)"),
                        "cx" to Schema.double(description = "Center X for centered shapes"),
                        "cy" to Schema.double(description = "Center Y for centered shapes"),
                        "radius" to Schema.double(description = "Radius for circle/oval/star"),
                        "radius_y" to Schema.double(description = "Vertical radius for oval"),
                        "width" to Schema.double(description = "Width for rectangle/square/triangle/oval"),
                        "height" to Schema.double(description = "Height for rectangle/triangle/oval"),
                        "points" to Schema.array(
                            items = Schema.obj(
                                properties = mapOf(
                                    "x" to Schema.double(),
                                    "y" to Schema.double(),
                                ),
                            ),
                            description = "Vertices [{x, y}] for polyline or polygon",
                        ),
                        "normalized" to Schema.boolean(description = "True if coordinates are 0..1000 normalized instead of pixels"),
                        "color" to Schema.string(description = "Stroke color for overlay mode (e.g. #38BDF8, red, yellow, green)"),
                        "stroke_width" to Schema.double(description = "Overlay stroke width in dp"),
                        "filled" to Schema.boolean(description = "Soft translucent fill for overlay shapes"),
                        "label" to Schema.string(description = "Optional label pill above overlay shape"),
                        "clear_previous" to Schema.boolean(description = "Clear earlier overlay drawings first"),
                        "duration_seconds" to Schema.double(description = "How long overlay shape remains visible (default 25s)"),
                    ),
                    optionalParameters = listOf(
                        "mode", "x1", "y1", "x2", "y2", "cx", "cy", "radius", "radius_y",
                        "width", "height", "points", "normalized", "color", "stroke_width",
                        "filled", "label", "clear_previous", "duration_seconds",
                    ),
                ),
                "clear_drawings" to FunctionDeclaration(
                    name = "clear_drawings",
                    description = "Clear all overlay lines, arrows, and shapes drawn on screen.",
                    parameters = emptyMap(),
                ),
                "back" to FunctionDeclaration(
                    name = "back",
                    description = "Press the Android Back button.",
                    parameters = emptyMap(),
                ),
                "home" to FunctionDeclaration(
                    name = "home",
                    description = "Return to the Android Home screen.",
                    parameters = emptyMap(),
                ),
                "notify_user" to FunctionDeclaration(
                    name = "notify_user",
                    description = "Post a local notification reminder to the user.",
                    parameters = mapOf(
                        "title" to Schema.string(description = "Short notification title"),
                        "body" to Schema.string(description = "Notification message body"),
                    ),
                ),
                "choose_other_ai" to FunctionDeclaration(
                    name = "choose_other_ai",
                    description = "Show an open selector of alternate AI assistants (Gemini, Perplexity, Claude, ChatGPT, Copilot, Grok — native apps and Chrome Web AI) so the user can pick which assistant to send a YouTube video, webpage URL, or question to instead of auto-redirecting to ChatGPT.",
                    parameters = mapOf(
                        "question" to Schema.string(description = "Clear question or summary request for the chosen assistant"),
                        "url" to Schema.string(description = "Optional YouTube or webpage URL (auto-detected if omitted)"),
                    ),
                    optionalParameters = listOf("url"),
                ),
                "ask_other_ai" to FunctionDeclaration(
                    name = "ask_other_ai",
                    description = "Ask another AI agent installed on the phone (Claude, Gemini, ChatGPT, Perplexity, Copilot, or Grok — or Chrome web fallback) when unsure or stuck. Includes the website URL when analyzing a webpage. Set try_next=true after a poor response to switch to the next installed AI or Web AI.",
                    parameters = mapOf(
                        "question" to Schema.string(description = "Complete clear question or problem to ask the external AI agent"),
                        "url" to Schema.string(description = "Optional active website URL to include in the prompt when analyzing a webpage"),
                        "preferred_agent" to Schema.enumeration(
                            values = listOf("auto", "Gemini", "ChatGPT", "Claude", "Perplexity", "Copilot", "Grok"),
                            description = "Preferred AI app (default auto picks installed AI app or Chrome web fallback)",
                        ),
                        "try_next" to Schema.boolean(description = "True to skip already-tried AIs and try the next installed AI or Web AI"),
                        "excluded_agents" to Schema.array(
                            items = Schema.string(),
                            description = "Optional AI agent names already tried that should be skipped",
                        ),
                    ),
                    optionalParameters = listOf("url", "preferred_agent", "try_next", "excluded_agents"),
                ),
                "read_notifications" to FunctionDeclaration(
                    name = "read_notifications",
                    description = "Read currently active Android notifications on demand and summarize them directly (do not tell the user to swipe down).",
                    parameters = mapOf(
                        "app_filter" to Schema.string(description = "Optional app name or package filter"),
                        "limit" to Schema.integer(description = "Max notifications to return (default 10)"),
                    ),
                    optionalParameters = listOf("app_filter", "limit"),
                ),
                "reply_notification" to FunctionDeclaration(
                    name = "reply_notification",
                    description = "Reply to a monitored app notification via its RemoteInput reply action or save a draft for user approval. OTP, money, and private data are always blocked into a draft.",
                    parameters = mapOf(
                        "notification_key" to Schema.string(description = "notification_key from the incoming notification or read_notifications"),
                        "app_name" to Schema.string(description = "App display name"),
                        "sender" to Schema.string(description = "Sender or contact name"),
                        "incoming_text" to Schema.string(description = "Sanitized incoming message text for safety check"),
                        "reply_text" to Schema.string(description = "Reply message to send or draft"),
                        "auto_send" to Schema.boolean(description = "True only if the armed task explicitly authorized auto-reply"),
                        "is_group_chat" to Schema.boolean(description = "True if notification is from a group chat"),
                        "task_id" to Schema.string(description = "Optional originating task ID"),
                    ),
                    optionalParameters = listOf("app_name", "sender", "incoming_text", "auto_send", "is_group_chat", "task_id"),
                ),
                "draft_sms" to FunctionDeclaration(
                    name = "draft_sms",
                    description = "Create a Play-policy-compliant offline SMS draft (phone number + message) and optionally open the pre-filled Messages app via smsto:.",
                    parameters = mapOf(
                        "phone_number" to Schema.string(description = "Recipient phone number"),
                        "message" to Schema.string(description = "SMS text written strictly from user instructions without adding facts"),
                        "open_now" to Schema.boolean(description = "True to immediately open the pre-filled Messages app"),
                    ),
                    optionalParameters = listOf("open_now"),
                ),
                "open_permission_settings" to FunctionDeclaration(
                    name = "open_permission_settings",
                    description = "Open the exact Android settings screen when a required permission is missing.",
                    parameters = mapOf(
                        "permission" to Schema.enumeration(
                            values = listOf("notification_listener", "accessibility", "overlay", "exact_alarm", "app_details"),
                            description = "Missing permission to open settings for",
                        ),
                    ),
                ),
                "ask_other_ai_screenshot" to FunctionDeclaration(
                    name = "ask_other_ai_screenshot",
                    description = "Share the current screen picture (blocked on sensitive password/banking screens) with the next untried installed external AI assistant and a short plain question (automatically includes the website URL when on a browser). Set try_next=true if a previous response wasn't good to try another AI or Web AI.",
                    parameters = mapOf(
                        "question" to Schema.string(description = "Short plain question about the current screen or website"),
                        "url" to Schema.string(description = "Active website URL when analyzing a webpage (auto-detected if omitted)"),
                        "preferred_agent" to Schema.enumeration(
                            values = listOf("auto", "Gemini", "ChatGPT", "Claude", "Perplexity", "Copilot", "Grok"),
                            description = "Preferred AI app (default auto)",
                        ),
                        "try_next" to Schema.boolean(description = "True to skip already-tried AIs and try the next installed AI or Web AI"),
                        "excluded_agents" to Schema.array(
                            items = Schema.string(),
                            description = "Optional AI agent names already tried that should be skipped",
                        ),
                    ),
                    optionalParameters = listOf("url", "preferred_agent", "try_next", "excluded_agents"),
                ),
                "save_lesson" to FunctionDeclaration(
                    name = "save_lesson",
                    description = "Save a short learned lesson after a failure or user correction. Lessons cannot override safety checks.",
                    parameters = mapOf(
                        "scope" to Schema.string(description = "App or task category scope (e.g. chrome, alarms, notifications)"),
                        "mistake_summary" to Schema.string(description = "Brief summary of what went wrong"),
                        "lesson_rule" to Schema.string(description = "Concise rule to follow next time"),
                    ),
                    optionalParameters = listOf("scope", "mistake_summary"),
                ),
                "check_app_update" to FunctionDeclaration(
                    name = "check_app_update",
                    description = "Scan Stardive's GitHub releases (default https://github.com/1prabhash1/Stardive-.git) and compare versions.",
                    parameters = mapOf(
                        "repo_url" to Schema.string(description = "Optional GitHub repository URL"),
                    ),
                    optionalParameters = listOf("repo_url"),
                ),
                "show_visual_card" to FunctionDeclaration(
                    name = "show_visual_card",
                    description = "Display a sleek floating Visual Request card with title, multi-paragraph explanation, and optional PDF page.",
                    parameters = mapOf(
                        "title" to Schema.string(description = "Bold heading"),
                        "explanation" to Schema.string(description = "Detailed clear explanation in the user's language"),
                        "source_label" to Schema.string(description = "Optional short header label"),
                        "dark_surface" to Schema.boolean(description = "True for dark card, false for light card"),
                        "attach_current_page" to Schema.boolean(description = "Attach active PDF/book page bitmap if loaded"),
                    ),
                    optionalParameters = listOf("source_label", "dark_surface", "attach_current_page"),
                ),
                "read_pdf_book" to FunctionDeclaration(
                    name = "read_pdf_book",
                    description = "Read or turn pages of the loaded PDF/book in Stardive's Visual Reader and show its explanation.",
                    parameters = mapOf(
                        "action" to Schema.enumeration(values = listOf("status", "next", "prev", "goto"), description = "Reader action"),
                        "page_number" to Schema.integer(description = "1-based page number for goto"),
                        "explanation" to Schema.string(description = "Optional explanation to show on the Visual Card"),
                    ),
                    optionalParameters = listOf("page_number", "explanation"),
                ),
                "lookup_contact" to FunctionDeclaration(
                    name = "lookup_contact",
                    description = "Look up a contact phone number by name when Optional Contact Lookup permission is granted.",
                    parameters = mapOf("query" to Schema.string(description = "Contact display name")),
                ),
                "send_direct_sms" to FunctionDeclaration(
                    name = "send_direct_sms",
                    description = "Send a direct SMS when Optional Direct SMS permission is enabled and user confirmed sending.",
                    parameters = mapOf(
                        "phone_number" to Schema.string(description = "Recipient phone number"),
                        "message" to Schema.string(description = "SMS message body"),
                    ),
                ),
                "find_share_media" to FunctionDeclaration(
                    name = "find_share_media",
                    description = "Find media inside the user-granted SAF folder and optionally launch share sheet.",
                    parameters = mapOf(
                        "query" to Schema.string(description = "Filename search query"),
                        "share_first" to Schema.boolean(description = "True to immediately open share sheet for the first match"),
                    ),
                    optionalParameters = listOf("query", "share_first"),
                ),

                "create_task" to FunctionDeclaration(
                    name = "create_task",
                    description = "Save a scheduled or condition-triggered task to run later instead of right now.",
                    parameters = mapOf(
                        "summary" to Schema.string(description = "Short action-only title covering ALL steps without the trigger (e.g. 'Add alarms for 2:00 AM')"),
                        "full_instruction" to Schema.string(description = "Action-only standalone instruction keeping EVERY requested step verbatim WITHOUT the trigger condition (NEVER 'When battery drops to 10%...')"),
                        "trigger_type" to Schema.enumeration(
                            values = listOf("delay_minutes", "exact_time", "battery_percent", "charger", "call_event", "next_alarm", "notification_message", "all_of"),
                            description = "Kind of trigger",
                        ),
                        "target_app" to Schema.string(description = "App name to monitor when trigger_type is notification_message"),
                        "target_package" to Schema.string(description = "Optional package name when trigger_type is notification_message"),
                        "allow_groups" to Schema.boolean(description = "Whether group chat notifications match (default false)"),
                        "delay_minutes" to Schema.integer(description = "Delay in minutes"),
                        "time_spec" to Schema.string(description = "Target time like '21:00' or '9:00 PM' or '2026-12-22T21:00'"),
                        "battery_percent" to Schema.integer(description = "Battery percent threshold 0..100"),
                        "battery_comparator" to Schema.string(description = "at_or_below, at_or_above, or exact"),
                        "charger_connected" to Schema.boolean(description = "True when plugged in, false when unplugged"),
                        "call_type" to Schema.string(description = "incoming or ended"),
                        "next_alarm_offset_minutes" to Schema.integer(description = "Minutes offset from next alarm time"),
                        "conditions_json" to Schema.string(description = "JSON array of trigger objects when trigger_type is all_of"),
                        "repeat" to Schema.string(description = "none, daily, interval_minutes, or every_match"),
                        "repeat_interval_minutes" to Schema.integer(description = "Repeat interval in minutes"),
                        "offline_steps_json" to Schema.string(description = "JSON array of offline steps: set_alarm, sms_draft, notify, open_app, home, back"),
                        "needs_internet" to Schema.boolean(description = "False if offline steps need no AI; true if online AI needed"),
                        "is_retry_safe" to Schema.boolean(description = "False for sending messages, deleting, buying, or settings; true for safe opens/reminders"),
                        "expiry_minutes" to Schema.integer(description = "Optional expiry window in minutes"),
                    ),
                    optionalParameters = listOf(
                        "target_app",
                        "target_package",
                        "allow_groups",
                        "delay_minutes",
                        "time_spec",
                        "battery_percent",
                        "battery_comparator",
                        "charger_connected",
                        "call_type",
                        "next_alarm_offset_minutes",
                        "conditions_json",
                        "repeat",
                        "repeat_interval_minutes",
                        "offline_steps_json",
                        "needs_internet",
                        "is_retry_safe",
                        "expiry_minutes",
                    ),
                ),
                "go_to_rest" to FunctionDeclaration(
                    name = "go_to_rest",
                    description = "Enter Rest mode: close active audio, mic, and screen capture while keeping lightweight trigger watchers active.",
                    parameters = emptyMap(),
                ),
                "request_form_data" to FunctionDeclaration(
                    name = "request_form_data",
                    description = "ONLY call AFTER read_screen confirms a form textbox (`hasFormTextbox=true`) is actually visible on the current screen. Never call this on landing/button pages before a textbox appears.",
                    parameters = mapOf(
                        "title" to Schema.string(description = "Short name of the form or multi-step task, e.g. Registration Form"),
                        "missing_fields" to Schema.array(
                            items = Schema.string(description = "Missing visible textbox/field label"),
                            description = "List of missing visible textbox/field labels on the current screen to ask the user for now",
                        ),
                        "completed_fields" to Schema.array(
                            items = Schema.string(description = "Already filled field label"),
                            description = "Optional list of fields already filled",
                        ),
                        "question" to Schema.string(description = "Short, friendly spoken question asking for the visible missing textboxes"),
                    ),
                    optionalParameters = listOf("title", "completed_fields"),
                ),
                "control_stardive_app" to FunctionDeclaration(
                    name = "control_stardive_app",
                    description = "Control Stardive's own features: switch Online/Offline engine, switch Act/Hint mode, change speech voice, toggle skip-countdowns, switch Stardive's launcher app logo, or open a Stardive screen (live_call_translate, hint_tour, settings, permissions, offline_models, offline_speech).",
                    parameters = mapOf(
                        "action" to Schema.enumeration(
                            values = listOf("switch_logo", "set_interaction_mode", "set_engine_mode", "set_skip_countdowns", "set_voice", "open_screen"),
                            description = "Which Stardive setting or screen action to run",
                        ),
                        "value" to Schema.string(description = "Value for the action, e.g. solar/emerald/crimson/default, act/hint, online/offline, true/false, voice name, or screen key"),
                    ),
                    optionalParameters = listOf("value"),
                ),
            )
            return if (allowedNames.isEmpty()) {
                all.map { it.second }
            } else {
                all.filter { it.first in allowedNames }.map { it.second }
            }
        }

        private fun jsonMapToOrgJson(map: Map<String, JsonElement>): JSONObject {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, kxElementToAny(v)) }
            return obj
        }

        private fun kxElementToAny(el: JsonElement): Any = when (el) {
            is JsonNull -> JSONObject.NULL
            is JsonPrimitive -> when {
                el.isString -> el.content
                el.content.equals("true", ignoreCase = true) -> true
                el.content.equals("false", ignoreCase = true) -> false
                el.content.toLongOrNull() != null -> el.content.toLong()
                el.content.toDoubleOrNull() != null -> el.content.toDouble()
                else -> el.content
            }
            is JsonArray -> JSONArray().apply { el.forEach { put(kxElementToAny(it)) } }
            is JsonObject -> JSONObject().apply { el.forEach { (k, v) -> put(k, kxElementToAny(v)) } }
        }

        private fun orgJsonToKxObject(obj: JSONObject): JsonObject {
            val map = LinkedHashMap<String, JsonElement>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = anyToKxElement(obj.opt(k))
            }
            return JsonObject(map)
        }

        private fun anyToKxElement(value: Any?): JsonElement = when (value) {
            null, JSONObject.NULL -> JsonNull
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is String -> JsonPrimitive(value)
            is JSONObject -> orgJsonToKxObject(value)
            is JSONArray -> JsonArray((0 until value.length()).map { i -> anyToKxElement(value.opt(i)) })
            else -> JsonPrimitive(value.toString())
        }
    }
}
