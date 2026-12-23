package cx.deco.android.core.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * One of the person's WebSockets (`/ws/<room>?t=<thread>` or `/ws-me`), JSON-RPC 2.0.
 * iOS: `App/Core/Chat/RoomSocket.swift`; protocol: chat-desktop `docs/socket.md`.
 *
 * Reconnects on its own, backing off 1 s doubling to 30 s (each wait jittered
 * ×0.5–1.5) and reset by any frame, as the desktop and the web do; `rc` tells the server the last close
 * code; pings every 25 s (OkHttp fails the socket when a pong never comes).
 * A refusal at the door (403/404: not a member) is final: [onEvent] gets
 * [RoomEvent.AccessLost] and the loop ends.
 *
 * [onEvent] and [onConnected] run on the coroutine [start] was given, one at a time.
 */
class RoomSocket(
    http: OkHttpClient,
    origin: HttpUrl,
    path: String,
    thread: String? = null,
    private val token: suspend () -> String,
    private val backoff: Backoff = Backoff(),
    /** Extra query parameters on the upgrade (e.g. `peek=1`: looking is not reading). */
    query: Map<String, String> = emptyMap(),
    /**
     * session.expiry: the server closed the socket with 4401 (session ended, decocms/chat `shared/sessionEnd.ts`);
     * gets the token the socket used ([cx.deco.android.core.auth.AuthModel.tokenAfterRejection]). A refused
     * upgrade (HTTP 401) already went through the client's authenticator.
     */
    private val unauthorized: suspend (String) -> Unit = {},
) {
    data class Backoff(val initialMs: Long = 1_000, val maxMs: Long = 30_000) {
        companion object {
            /**
             * A retry's wait, jittered ×0.5–1.5 (the web's personal socket, chat-desktop#379): a deploy closes every
             * socket at once, and they must not all come back, and read /api/me, in the same second.
             */
            fun jittered(waitMs: Long, random: Random = Random.Default): Long = waitMs / 2 + MeReads.spread(waitMs, random)
        }
    }

    private val http = http.newBuilder().pingInterval(25, TimeUnit.SECONDS).build()
    private val url: HttpUrl = origin.newBuilder().addPathSegments(path.trimStart('/'))
        .apply {
            if (thread != null) addQueryParameter("t", thread)
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()

    var onEvent: (RoomEvent) -> Unit = {}
    var onConnected: (Boolean) -> Unit = {}

    /**
     * Read before every upgrade: extra query parameters for that attempt (a room's
     * `since`/`at`/`eh`, so the server sends only what changed). Null = none.
     */
    var resume: (() -> Map<String, String>)? = null

    /**
     * Read before every upgrade: the thread on screen, sent as `t` in place of the one given at construction. The
     * server reads that thread for you when the socket opens (decocms/chat Book `readThread` on `?t=`), so a room
     * socket must open on the thread you look at, never on main by default (deco.chat thread 91d2d2bb). Null = [thread].
     */
    var thread: (() -> String)? = null

    private val _connected = MutableStateFlow(false)
    /** True from the handshake until the socket drops. */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** Failed attempts in a row (the UI says "tentando de novo" from the 3rd). */
    @Volatile var failures = 0
        private set

    private var job: Job? = null
    @Volatile private var socket: WebSocket? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val nextId = AtomicInteger()

    val isRunning: Boolean get() = job?.isActive == true

    fun start(scope: CoroutineScope) {
        if (isRunning) return
        job = scope.launch { run() }
    }

    fun stop() {
        job?.cancel()
        job = null
        socket?.close(1000, null)
        socket = null
        failPending("desconectado")
        setConnected(false)
    }

    /**
     * Connects while [active] is true (the app in the foreground), drops the
     * socket while it is false; the returned job's cancellation stops it.
     */
    fun runWhile(scope: CoroutineScope, active: Flow<Boolean>): Job = scope.launch {
        try {
            active.distinctUntilChanged().collect { on -> if (on) start(scope) else stop() }
        } finally {
            stop()
        }
    }

    /**
     * Sends a command and waits for the server's answer (`result` or a refusal).
     * No answer in [timeoutMs] is [SocketException.Unconfirmed]: it may or may
     * not have landed (system.unconfirmed), so the caller must not assume either.
     */
    suspend fun send(method: String, params: JsonObject = JsonObject(emptyMap()), timeoutMs: Long = 10_000) {
        val ws = socket ?: throw SocketException.Offline()
        val id = "c-${nextId.incrementAndGet()}"
        val answer = CompletableDeferred<Unit>()
        pending[id] = answer
        val frame = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        if (!ws.send(frame.toString())) {
            pending.remove(id)
            throw SocketException.Offline()
        }
        val ok = try {
            withTimeoutOrNull(timeoutMs) { answer.await(); true }
        } finally {
            pending.remove(id)
        }
        if (ok == null) throw SocketException.Unconfirmed()
    }

    private sealed interface Signal {
        data object Open : Signal
        data class Frame(val text: String) : Signal
        data class Closed(val code: Int) : Signal
        data class Failed(val status: Int?) : Signal
    }

    private suspend fun run() {
        var wait = backoff.initialMs
        var lastClose = 0
        while (currentCoroutineContext().isActive) {
            val signals = Channel<Signal>(Channel.UNLIMITED)
            var ws: WebSocket? = null
            var end: Signal? = null
            var used: String? = null
            try {
                val extra = resume?.invoke().orEmpty()
                val shown = thread?.invoke()
                val target = if (lastClose == 0 && extra.isEmpty() && shown == null) url else url.newBuilder().apply {
                    shown?.let { setQueryParameter("t", it) }
                    if (lastClose != 0) addQueryParameter("rc", lastClose.toString())
                    extra.forEach { (k, v) -> addQueryParameter(k, v) }
                }.build()
                val request = Request.Builder().url(target).header("Authorization", "Bearer ${token().also { used = it }}").build()
                ws = http.newWebSocket(request, Listener(signals))
                socket = ws
                while (end == null) {
                    when (val signal = signals.receive()) {
                        // /ws-me may say nothing for a while: up is up from the handshake.
                        Signal.Open -> setConnected(true)
                        is Signal.Frame -> {
                            wait = backoff.initialMs
                            failures = 0
                            setConnected(true)
                            val event = RoomEvent.parse(signal.text) ?: continue
                            if (event is RoomEvent.Reply) resolve(event.id, event.error, event.code)
                            onEvent(event)
                        }
                        else -> end = signal
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                end = Signal.Closed(1006) // no token, no network: try again later
            } finally {
                ws?.close(1000, null)
                if (socket === ws) socket = null
            }
            failPending("desconectado")
            val status = (end as? Signal.Failed)?.status
            if (status == 403 || status == 404) {
                // Refused at the door: not a member. Retrying can't fix that.
                onEvent(RoomEvent.AccessLost(removed = false))
                setConnected(true)
                return
            }
            lastClose = (end as? Signal.Closed)?.code ?: 1006
            if (lastClose == SESSION_ENDED) used?.let { runCatching { unauthorized(it) } }
            failures++
            setConnected(false)
            delay(Backoff.jittered(wait))
            wait = minOf(wait * 2, backoff.maxMs)
        }
    }

    companion object {
        /** decocms/chat `shared/sessionEnd.ts` SESSION_ENDED: the socket's session has ended. */
        const val SESSION_ENDED = 4401
    }

    private fun setConnected(up: Boolean) {
        if (_connected.value == up) return
        _connected.value = up
        onConnected(up)
    }

    private fun resolve(id: String, error: String?, code: Int? = null) {
        val answer = pending.remove(id) ?: return
        if (error == null) answer.complete(Unit) else answer.completeExceptionally(SocketException.Refused(error, code))
    }

    private fun failPending(reason: String) {
        val waiting = pending.values.toList()
        pending.clear()
        waiting.forEach { it.completeExceptionally(SocketException.Refused(reason, lost = true)) }
    }

    private class Listener(private val signals: Channel<Signal>) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            signals.trySend(Signal.Open)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            signals.trySend(Signal.Frame(text))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
            signals.trySend(Signal.Closed(code))
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            signals.trySend(Signal.Closed(code))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            signals.trySend(Signal.Failed(response?.code))
        }
    }
}

sealed class SocketException(message: String) : IOException(message) {
    /** Not connected right now. */
    class Offline : SocketException("offline")
    /**
     * The room answered with an error, and its JSON-RPC code when it had one; or the socket dropped before it answered
     * ([lost]: it may or may not have landed).
     */
    class Refused(val reason: String, val code: Int? = null, val lost: Boolean = false) : SocketException(reason)
    /** No answer in time: it may or may not have landed. */
    class Unconfirmed : SocketException("unconfirmed")
}
