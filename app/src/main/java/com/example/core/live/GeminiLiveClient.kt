package com.example.core.live

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Manages the Gemini Live WebSocket lifecycle for BYOK (user API key) and backend-relay modes:
 *  - Fetches a WebSocket grant (direct key or ephemeral backend token)
 *  - Sends setup -> waits (with timeout) for setupComplete on text OR binary UTF-8 frames
 *  - Handles goAway, errors, key redaction, and sessionResumption cleanly
 */
class GeminiLiveClient(
    private val tokenProvider: LiveSessionTokenProvider,
    private val scope: CoroutineScope,
    private val webSocketFactory: WebSocket.Factory = defaultWebSocketClient,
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
    private val generationCounter = AtomicLong(0L)

    @Volatile
    private var activeConfig: LiveSetupConfig? = null

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var resumptionHandle: String? = null

    @Volatile
    private var setupSignal: CompletableDeferred<Unit>? = null

    private var reconnectAttempts = 0
    private var reconnectJob: Job? = null

    override val isSetupComplete: Boolean
        get() = setupReady.get()

    override suspend fun connect(config: LiveSetupConfig) = withContext(Dispatchers.IO) {
        closing.set(false)
        reconnectAttempts = 0
        resumptionHandle = config.resumptionHandle
        activeConfig = config
        openSocketAndAwaitSetup(config)
    }

    private suspend fun openSocketAndAwaitSetup(config: LiveSetupConfig) {
        val gen = generationCounter.incrementAndGet()
        setupReady.set(false)
        val readySignal = CompletableDeferred<Unit>()
        setupSignal = readySignal

        val effectiveConfig = config.copy(resumptionHandle = resumptionHandle)
        val grant = tokenProvider.requestSessionToken(effectiveConfig.model)
        if (closing.get() || gen != generationCounter.get()) return

        safeLogD("Opening WebSocket for model=${effectiveConfig.model}")
        val req = Request.Builder().url(grant.wsUrl).build()
        val socket = webSocketFactory.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (closing.get() || gen != generationCounter.get()) {
                    webSocket.close(1000, "stale")
                    return
                }
                safeLogD("WebSocket opened (HTTP ${response.code}); sending setup")
                val setupPayload = GeminiLiveProtocol.buildSetupMessage(effectiveConfig).toString()
                val sent = webSocket.send(setupPayload)
                if (!sent) {
                    val msg = "Failed to send Gemini Live setup frame."
                    safeLogE(msg)
                    if (!readySignal.isCompleted) {
                        readySignal.completeExceptionally(IllegalStateException(msg))
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingText(gen, readySignal, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // Gemini Live API frequently delivers JSON control frames (including setupComplete)
                // as binary UTF-8 WebSocket frames rather than text frames.
                handleIncomingText(gen, readySignal, bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                val safeReason = GeminiLiveProtocol.redactApiKey(reason)
                safeLogW("WebSocket closing code=$code reason=$safeReason")
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (gen != generationCounter.get()) return
                setupReady.set(false)
                val safeReason = GeminiLiveProtocol.redactApiKey(reason).ifBlank {
                    "WebSocket closed (code $code)"
                }
                if (!closing.get()) {
                    safeLogW("WebSocket closed code=$code reason=$safeReason")
                    if (!readySignal.isCompleted) {
                        readySignal.completeExceptionally(IllegalStateException(safeReason))
                    } else if (!resumptionHandle.isNullOrBlank() && code != 1000) {
                        scheduleReconnect(reason = safeReason)
                    } else if (code != 1000) {
                        _events.tryEmit(LiveServerEvent.Error(safeReason, recoverable = false))
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen != generationCounter.get()) return
                setupReady.set(false)
                val codeInfo = response?.code?.let { " (HTTP $it)" }.orEmpty()
                val rawBody = runCatching {
                    response?.peekBody(512)?.string()?.trim()?.take(180)
                }.getOrNull().orEmpty()
                val bodySuffix = if (rawBody.isNotEmpty()) ": $rawBody" else ""
                val rawMsg = "${t.localizedMessage ?: t.javaClass.simpleName}$codeInfo$bodySuffix"
                val safeMsg = GeminiLiveProtocol.redactApiKey(rawMsg)
                if (!closing.get()) {
                    safeLogE("WebSocket failure: $safeMsg")
                }
                if (!readySignal.isCompleted) {
                    readySignal.completeExceptionally(IllegalStateException(safeMsg, sanitizeThrowable(t)))
                } else if (!closing.get()) {
                    if (!resumptionHandle.isNullOrBlank() && reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
                        scheduleReconnect(reason = safeMsg)
                    } else {
                        _events.tryEmit(LiveServerEvent.Error(safeMsg, recoverable = false))
                    }
                }
            }
        })

        activeSocket = socket
        try {
            withTimeout(handshakeTimeoutMs) {
                readySignal.await()
            }
        } catch (te: TimeoutCancellationException) {
            setupReady.set(false)
            runCatching { socket.cancel() }
            if (activeSocket === socket) activeSocket = null
            val secs = (handshakeTimeoutMs / 1000L).coerceAtLeast(1L)
            val msg = "Gemini Live connection timed out after ${secs}s waiting for server setup. Check your API key, model access, and network."
            safeLogE(msg)
            throw IllegalStateException(msg, te)
        } catch (ce: CancellationException) {
            runCatching { socket.cancel() }
            if (activeSocket === socket) activeSocket = null
            throw ce
        } catch (e: Exception) {
            setupReady.set(false)
            runCatching { socket.cancel() }
            if (activeSocket === socket) activeSocket = null
            val safeMsg = GeminiLiveProtocol.redactApiKey(e.localizedMessage ?: e.javaClass.simpleName)
            throw IllegalStateException(safeMsg)
        }
    }

    private fun handleIncomingText(
        gen: Long,
        readySignal: CompletableDeferred<Unit>,
        rawText: String,
    ) {
        if (gen != generationCounter.get()) return
        val parsed = GeminiLiveProtocol.parseServerMessage(rawText)
        for (event in parsed) {
            when (event) {
                LiveServerEvent.SetupComplete -> {
                    setupReady.set(true)
                    reconnectAttempts = 0
                    reconnecting.set(false)
                    safeLogD("Received setupComplete")
                    if (!readySignal.isCompleted) readySignal.complete(Unit)
                }
                is LiveServerEvent.SessionResumptionUpdate -> {
                    if (event.resumable && !event.newHandle.isNullOrBlank()) {
                        resumptionHandle = event.newHandle
                    }
                }
                is LiveServerEvent.GoAway -> {
                    _events.tryEmit(event)
                    scheduleReconnect(reason = "Server sent goAway (${event.timeLeft})")
                    continue
                }
                is LiveServerEvent.Error -> {
                    val safeMsg = GeminiLiveProtocol.redactApiKey(event.message)
                    safeLogE("Server error: $safeMsg")
                    if (!readySignal.isCompleted) {
                        readySignal.completeExceptionally(IllegalStateException(safeMsg))
                    }
                    _events.tryEmit(event.copy(message = safeMsg))
                    continue
                }
                else -> Unit
            }
            _events.tryEmit(event)
        }
    }

    override fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRate: Int): Boolean {
        if (!setupReady.get() || closing.get() || pcm16Bytes.isEmpty()) return false
        return activeSocket?.send(GeminiLiveProtocol.buildAudioInput(pcm16Bytes, sampleRate).toString()) == true
    }

    override fun sendScreenImage(jpegBytes: ByteArray): Boolean {
        if (!setupReady.get() || closing.get() || jpegBytes.isEmpty()) return false
        return activeSocket?.send(GeminiLiveProtocol.buildImageInput(jpegBytes).toString()) == true
    }

    override fun sendText(text: String): Boolean {
        val trimmed = text.trim()
        if (!setupReady.get() || closing.get() || trimmed.isEmpty()) return false
        return activeSocket?.send(GeminiLiveProtocol.buildTextInput(trimmed).toString()) == true
    }

    override fun sendAudioStreamEnd(): Boolean {
        if (!setupReady.get() || closing.get()) return false
        return activeSocket?.send(GeminiLiveProtocol.buildAudioStreamEnd().toString()) == true
    }

    override fun sendToolResponse(callId: String, name: String, payload: JSONObject): Boolean {
        if (!setupReady.get() || closing.get()) return false
        return activeSocket?.send(GeminiLiveProtocol.buildToolResponse(callId, name, payload).toString()) == true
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
                    _events.tryEmit(LiveServerEvent.Error("Lost Live session: $reason", recoverable = false))
                    return@launch
                }
                _events.tryEmit(LiveServerEvent.Reconnecting(reconnectAttempts, reason))
                val oldSocket = activeSocket
                activeSocket = null
                setupReady.set(false)
                oldSocket?.close(1000, "resuming")
                delay(minOf(2500L, reconnectAttempts * 450L))
                openSocketAndAwaitSetup(cfg)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!closing.get()) {
                    val safeMsg = GeminiLiveProtocol.redactApiKey(
                        e.localizedMessage ?: "Failed to resume Live session"
                    )
                    _events.tryEmit(LiveServerEvent.Error(safeMsg, recoverable = false))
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
        setupSignal?.cancel()
        setupSignal = null
        generationCounter.incrementAndGet()
        val socket = activeSocket
        activeSocket = null
        if (socket != null) {
            val closed = runCatching { socket.close(1000, "client_stop") }.getOrDefault(false)
            if (!closed) {
                runCatching { socket.cancel() }
            }
        }
    }

    private fun sanitizeThrowable(t: Throwable): Throwable? {
        val msg = t.message ?: return null
        val redacted = GeminiLiveProtocol.redactApiKey(msg)
        return if (redacted == msg) t else RuntimeException(redacted)
    }

    private fun safeLogD(msg: String) {
        runCatching { Log.d(TAG, GeminiLiveProtocol.redactApiKey(msg)) }
    }

    private fun safeLogW(msg: String) {
        runCatching { Log.w(TAG, GeminiLiveProtocol.redactApiKey(msg)) }
    }

    private fun safeLogE(msg: String) {
        runCatching { Log.e(TAG, GeminiLiveProtocol.redactApiKey(msg)) }
    }

    companion object {
        private const val TAG = "GeminiLiveClient"
        private const val MAX_RECONNECT_ATTEMPTS = 3
        const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 15_000L

        val defaultWebSocketClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
