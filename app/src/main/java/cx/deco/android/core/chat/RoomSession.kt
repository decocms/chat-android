package cx.deco.android.core.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.UUID

/** Builds the person's sockets. The client carries the Bearer refresh ([ChatHttp]). */
class ChatRealtime(
    private val origin: HttpUrl,
    private val http: OkHttpClient,
    private val token: suspend () -> String,
    private val backoff: RoomSocket.Backoff = RoomSocket.Backoff(),
    /** session.expiry: a socket closed 4401 (the session ended): the auth gate checks it. */
    private val unauthorized: suspend (String) -> Unit = {},
) {
    /**
     * A plain WebSocket on the server as the person (Bearer), for a protocol that is not the room's
     * JSON-RPC: the doc editor's Yjs at `/yjs/<room>[~<epic>]` (documents.edit). [path] starts with `/`.
     */
    suspend fun raw(path: String, listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val url = origin.newBuilder().encodedPath(path).build()
        val request = okhttp3.Request.Builder().url(url).header("Authorization", "Bearer ${token()}").build()
        return http.newWebSocket(request, listener)
    }

    /** The person's channel: `me`, `presence`, `alert`. */
    fun me(): RoomSocket = RoomSocket(http, origin, "/ws-me", token = token, backoff = backoff, unauthorized = unauthorized)

    /** A room; on main unless [RoomSocket.thread] says another (RoomSession: the thread on screen; `thread.open` moves it). */
    fun room(roomId: String): RoomSocket = RoomSocket(http, origin, "/ws/$roomId", thread = MAIN_THREAD, token = token, backoff = backoff, unauthorized = unauthorized)

    /**
     * A room seen from the Home (the Inbox, the triage, a command from a list): `peek=1` and no `reads=1`, so the
     * server does not read the room or the `?t=` thread when it opens, does not count it as looking (Book
     * threadViewers) and moves no "seen" (decocms/chat#1627). Commands and posts still work; a post reads its thread
     * for its author. Showing a thread in the triage is not reading it (Dex, deco.chat thread 91d2d2bb).
     */
    fun peek(roomId: String, thread: String = MAIN_THREAD): RoomSocket =
        RoomSocket(http, origin, "/ws/$roomId", thread = thread, token = token, backoff = backoff, unauthorized = unauthorized, query = mapOf("peek" to "1"))

    /**
     * The call's own socket to a room (`call=1`, decocms/chat Book.isCallSocket): it hears only the
     * `call` event and takes only `call.*` commands, and it keeps the person in the room's call while
     * the room's own socket is closed (another screen, the app in the background).
     */
    fun call(roomId: String): RoomSocket =
        RoomSocket(http, origin, "/ws/$roomId", token = token, backoff = backoff, unauthorized = unauthorized, query = mapOf("call" to "1"))

    /**
     * One command to a room you are not looking at (the user center's "Aprovar"):
     * a peek socket (`peek=1`, looking is not reading) on [thread], the room's
     * first frame (8 s at most), the command and its answer, then closed.
     * Throws [SocketException.Offline] when the room never opened,
     * [SocketException.Unconfirmed] / [SocketException.Refused] as [RoomSocket.send].
     */
    suspend fun once(roomId: String, thread: String, method: String, params: JsonObject, openTimeoutMs: Long = 8_000) {
        val socket = peek(roomId, thread)
        val ready = CompletableDeferred<Unit>()
        socket.onEvent = { if (it is RoomEvent.State) ready.complete(Unit) }
        coroutineScope {
            socket.start(this)
            try {
                withTimeoutOrNull(openTimeoutMs) { ready.await() } ?: throw SocketException.Offline()
                socket.send(method, params)
            } finally {
                socket.stop()
            }
        }
    }
}

/**
 * One open room: its socket, the state folded from its events, and the
 * commands. iOS: the socket half of `RoomModel`. Nothing is appended locally
 * on send: the message comes back as a `msg` event like everyone else's.
 */
class RoomSession(
    val roomId: String,
    private val socket: RoomSocket,
    private val scope: CoroutineScope,
    thread: String = MAIN_THREAD,
    initial: RoomState = RoomState(),
    /** A hidden app reads nothing (decocms/chat#1502): the socket lives only while the app is seen. Null = as [start]'s flow says (tests). */
    private val hiddenHere: HiddenHere? = null,
    /** The room opens on its threads list, over its main chat ([showList]). */
    listOver: Boolean = false,
) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<RoomState> = _state.asStateFlow()

    private val _thread = MutableStateFlow(thread)
    /** The thread on screen: "main" or an epic id. */
    val thread: StateFlow<String> = _thread.asStateFlow()

    private var list = listOver
    private val _covered = MutableStateFlow(listOver && thread == MAIN_THREAD)
    /**
     * A phone's threads list is over the main chat: main is the room's open thread and nobody sees it. The server is told
     * (`covered`, decocms/chat#1861): you are online, and it reads nothing until main shows or a thread opens. A server
     * without it ignores the word and reads main as before ([RoomState.sawAll] then says so).
     */
    val covered: StateFlow<Boolean> = _covered.asStateFlow()

    private val _loadingOlder = MutableStateFlow(false)
    val loadingOlder: StateFlow<Boolean> = _loadingOlder.asStateFlow()

    private val _events = MutableSharedFlow<RoomEvent>(extraBufferCapacity = 64)
    /** Every event as it arrives, after it is folded into [state] (for one-off answers like `history`). */
    val events: SharedFlow<RoomEvent> = _events.asSharedFlow()

    /**
     * chat.scroll-anchor: a message to scroll to and light up (the route's
     * `#m<id>`, a search hit); the chat clears it once shown.
     */
    val focus = MutableStateFlow<Long?>(null)

    /**
     * chat.unread-divider: your read point in the room when this session opened ([ReadPoint]: /api/me's `read_id`, or
     * a read here a moment ago), taken before its socket reads the room (web `openedReadPoint`). Null = unknown:
     * threads open at the end.
     */
    var readPoint: Long? = null

    /** Per thread, the newest message it had when you left it in this session: a later open starts after it. */
    private val seen = HashMap<String, Long>()

    fun seen(thread: String): Long? = seen[thread]

    fun markSeen(thread: String, id: Long) {
        seen[thread] = maxOf(seen[thread] ?: 0L, id)
    }

    val connected: StateFlow<Boolean> get() = socket.connected
    val failures: Int get() = socket.failures

    private var job: Job? = null
    private var everConnected = false

    /** Connects while [active] (the app in the foreground). */
    fun start(active: Flow<Boolean>) {
        if (job != null) return
        socket.onEvent = ::apply
        // navigation.room-cache: a socket that already has the room (a reconnect, a copy from the device) resumes from it.
        var openedCovered = false
        socket.resume = {
            openedCovered = _covered.value
            _state.value.resumeQuery() + if (openedCovered) mapOf("covered" to "1") else emptyMap()
        }
        // Every upgrade opens on the thread on screen: the server reads the `?t=` thread as you looking at it ("seen",
        // decocms/chat#1627), so opening on main marked main as seen for a person on another thread at each reconnect.
        socket.thread = { _thread.value }
        socket.onConnected = { up ->
            // A thread opened (or the list went) while the upgrade was on its way: tell the server where we are now.
            if (up && ((everConnected && _thread.value != MAIN_THREAD) || _covered.value != openedCovered)) {
                val now = here()
                scope.launch { runCatching { socket.send("thread.open", now) } }
            }
            if (up) everConnected = true
        }
        job = socket.runWhile(scope, hiddenHere?.gate(roomId, { _thread.value }, active) ?: active)
    }

    fun stop() {
        job?.cancel()
        job = null
        socket.stop()
    }

    fun apply(event: RoomEvent) {
        if (event is RoomEvent.Older) _loadingOlder.value = false
        if (event is RoomEvent.DocStale && state.value.docs.containsKey(event.epic ?: "")) {
            scope.launch { runCatching { socket.send("doc.get", docParams(event.epic)) } }
        }
        // Under the list, main is not on screen: its new line is unread, unless the server says you saw it.
        _state.update {
            val next = it.apply(event, if (_covered.value) "" else _thread.value)
            if (_covered.value && next.sawAll(MAIN_THREAD)) next.copy(unreadThreads = next.unreadThreads - MAIN_THREAD) else next
        }
        _events.tryEmit(event)
    }

    /**
     * Opens a thread: the server reads it for you, and its newest page comes in
     * when the room's first frame only had a few of its lines.
     */
    fun open(thread: String) {
        _thread.value = thread
        _covered.value = list && thread == MAIN_THREAD
        if (!_covered.value) _state.update { it.copy(unreadThreads = it.unreadThreads - thread) }
        val now = here()
        scope.launch {
            runCatching {
                socket.send("thread.open", now)
                val s = state.value
                if (s.hasOlder(thread) && s.messages(thread).size < 20) socket.send("older", params { put("thread", thread) })
            }
        }
    }

    /** The thread on screen, as `thread.open` says it. */
    private fun here() = params {
        put("thread", _thread.value)
        if (_covered.value) put("covered", true)
    }

    /**
     * The room's threads list shows ([on]) or not. Over the main chat it covers it ([covered]); when the chat shows, it
     * is read. To go to another thread, [open] it first: main is then not read on the way.
     */
    fun showList(on: Boolean) {
        list = on
        val over = on && _thread.value == MAIN_THREAD
        if (over == _covered.value) return
        _covered.value = over
        if (!over) _state.update { it.copy(unreadThreads = it.unreadThreads - MAIN_THREAD) }
        val now = here()
        scope.launch { runCatching { socket.send("thread.open", now) } }
    }

    /**
     * "Marcar como lida" / "Marcar como não lida" on [thread], drawn in the room's copy at once ([RoomState.unreadThreads]:
     * the bold of its row); the server's read state comes with the next `state` (and /api/me's `u` wait).
     */
    fun drawUnread(thread: String, unread: Boolean) {
        _state.update { it.copy(unreadThreads = if (unread) it.unreadThreads + thread else it.unreadThreads - thread) }
    }

    /** The page before the oldest message on screen (100 lines). */
    fun loadOlder() {
        val thread = _thread.value
        val s = state.value
        if (!s.hasOlder(thread) || _loadingOlder.value) return
        _loadingOlder.value = true
        val first = s.messages(thread).firstOrNull()?.id
        scope.launch {
            try {
                socket.send("older", params {
                    put("thread", thread)
                    if (first != null) put("before", first)
                })
            } catch (_: Exception) {
                _loadingOlder.value = false
            }
        }
    }

    /**
     * Sends a message in [thread]. Throws [SocketException.Unconfirmed] when the
     * room never answered: send again with the same [clientId] and the room
     * answers with the first message if it did land.
     */
    suspend fun send(
        text: String,
        thread: String = _thread.value,
        replyTo: Long? = null,
        clientId: String = UUID.randomUUID().toString(),
        files: List<String> = emptyList(),
    ) {
        socket.send("msg", params {
            put("thread", thread)
            put("text", text)
            put("client_id", clientId)
            put("sent_via", SentVia.ANDROID)
            if (replyTo != null) put("reply_to", replyTo)
            if (files.isNotEmpty()) putJsonArray("files") { files.forEach { add(JsonPrimitive(it)) } }
        })
    }

    /** Toggles your reaction; the new map comes back as a `reactions` event. */
    suspend fun react(id: Long, emoji: String) = socket.send("react", params { put("id", id); put("emoji", emoji) })

    suspend fun fetchDoc(epic: String?) = socket.send("doc.get", docParams(epic))

    /** Any other room command; its effect comes back as events. */
    suspend fun command(method: String, params: kotlinx.serialization.json.JsonObject) = socket.send(method, params)

    private fun docParams(epic: String?) = params { if (epic != null) put("epic", JsonPrimitive(epic)) }
}
