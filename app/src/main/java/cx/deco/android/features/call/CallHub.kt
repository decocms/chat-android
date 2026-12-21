package cx.deco.android.features.call

import android.content.Context
import cx.deco.android.core.AppForeground
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSocket
import cx.deco.android.deco
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The call I am in: where it is (for the "Na call" strip and the notification) and its session. */
data class LiveCall(val room: String, val title: String, val isDm: Boolean, val session: CallSession)

/** A DM's call ringing me (/ws-me ring): who, until when. */
data class IncomingRing(val book: String, val from: String, val name: String, val avatar: Double?, val until: Double)

/** The ring of the moment, from /ws-me's notices: one at a time, the newest wins. Pure, JVM-tested. */
object Rings {
    fun next(now: IncomingRing?, notice: RoomEvent.Ring, clock: Long): IncomingRing? {
        val from = notice.from
        val until = notice.until
        return if (from != null && until != null && until > clock) {
            IncomingRing(notice.book, from, notice.name?.takeIf { it.isNotBlank() } ?: from.substringBefore('@'), notice.avatar, until)
        } else if (now?.book == notice.book) {
            null
        } else {
            now
        }
    }
}

/**
 * The call belongs to the app, not to the room's screen (like a voice channel): it goes on while
 * I read another room, go Home or put the app in the background, and ends only when I hang up.
 * The hub keeps the live call with a socket of its own to the room (`?call=1`), which carries the
 * room's word on who is in the call and keeps me in it after the room's own socket closes; a
 * foreground service ([CallService]) keeps the process and the microphone alive. Port of decocms/chat
 * web/features/call/hub.ts and ring.ts.
 */
class CallHub(
    private val context: Context,
    private val api: CallApi,
    private val realtime: ChatRealtime,
    private val me: MeRepository,
    private val scope: CoroutineScope,
) {
    val prefs = CallPrefsStore(context)
    val audio = CallAudio(context, prefs)

    /** call.hold-music: alone in the call, a deco.records song for me (web holdMusic.ts, on the app's call). */
    val music = HoldMusic(scope, load = { runCatching { api.records() }.getOrDefault(emptyList()) }, player = { MediaHoldPlayer() }, timers = MainTimers(), storage = prefs.holdMusic)

    private val _live = MutableStateFlow<LiveCall?>(null)
    val live: StateFlow<LiveCall?> = _live.asStateFlow()

    /** ⋮'s "Call sem gravar" asked for this room's call: the call pane joins it without the recorder. */
    private val _plainAsk = MutableStateFlow<String?>(null)
    val plainAsk: StateFlow<String?> = _plainAsk.asStateFlow()

    fun askPlain(room: String) {
        _plainAsk.value = room
    }

    /** True once if "Call sem gravar" was asked for [room]. */
    fun takePlain(room: String): Boolean {
        if (_plainAsk.value != room) return false
        _plainAsk.value = null
        return true
    }

    /** The last call that ended with an error, by room (the stage says why and offers to try again). */
    private val _failed = MutableStateFlow<Pair<String, CallError>?>(null)
    val failed: StateFlow<Pair<String, CallError>?> = _failed.asStateFlow()

    private val _ring = MutableStateFlow<IncomingRing?>(null)
    val ring: StateFlow<IncomingRing?> = _ring.asStateFlow()

    /** The room whose stage is on screen now (the strip hides then). */
    val stageShown = MutableStateFlow<String?>(null)

    /** A click elsewhere (the strip, Atender) asked for this room's stage: the room screen opens it once it is up. */
    val stageRequest = MutableStateFlow<String?>(null)

    /** The call's notification was tapped: go to this room's stage (CallChrome navigates). */
    val openRequest = MutableStateFlow<String?>(null)

    fun openStage(room: String) {
        stageRequest.value = room
        openRequest.value = room
    }

    private var socket: RoomSocket? = null
    private var watch: Job? = null
    private var ringTimer: Job? = null
    private var media: WebRtcMedia? = null

    init {
        scope.launch {
            me.rings.collect { notice ->
                _ring.value = Rings.next(_ring.value, notice, System.currentTimeMillis())
                expireRing()
            }
        }
        scope.launch {
            AppForeground.visible.collect { visible -> _live.value?.session?.setBackground(!visible) }
        }
        scope.launch {
            _live.collectLatest { live ->
                music.live(live?.session)
                live?.session?.view?.collect { music.view(it) }
            }
        }
    }

    /** Joins this room's call (the microphone permission is granted). One call at a time: another room's hangs up. */
    fun join(room: String, title: String, isDm: Boolean, thread: String, muted: Boolean = false, record: Boolean = true) {
        val now = _live.value
        if (now?.room == room) return
        now?.session?.leave()
        _failed.value = null
        if (_ring.value?.book == room) _ring.value = null
        val media = WebRtcMedia(context).also { this.media = it }
        lateinit var session: CallSession
        val socket = realtime.call(room)
        session = CallSession(room, api, media, scope, send = { method, params -> socket.send(method, params) }, prefs = prefs)
        session.setMe(me.state.value.me?.email.orEmpty())
        socket.onEvent = { event ->
            when (event) {
                is RoomEvent.Call -> session.setPeers(event.call)
                is RoomEvent.AccessLost -> session.leave()
                else -> Unit
            }
        }
        this.socket = socket
        socket.start(scope)
        audio.onInput = { media.setInput(it) }
        audio.start()
        _live.value = LiveCall(room, title, isDm, session)
        session.setBackground(!AppForeground.visible.value)
        CallService.start(context)
        session.join(thread, muted, record)
        watch?.cancel()
        watch = scope.launch {
            var started = false
            session.view.collect { view ->
                if (view.active) started = true
                if (started && !view.active) {
                    ended(session, view.error)
                    return@collect
                }
            }
        }
    }

    /** The room's title changed: the strip and the notification follow. */
    fun retitle(room: String, title: String) {
        val now = _live.value ?: return
        if (now.room == room && title.isNotEmpty() && now.title != title) _live.value = now.copy(title = title)
    }

    fun leave() {
        _live.value?.session?.leave()
    }

    /** Shares my screen: the service takes the projection type first (Android wants it before the capture). */
    fun share(permission: Any) {
        val session = _live.value?.session ?: return
        CallService.projecting(true)
        session.share(permission)
    }

    /** A DM's call rings me: no. The caller stays in the call until they hang up. */
    fun decline(room: String) {
        if (_ring.value?.book == room) _ring.value = null
        scope.launch { runCatching { api.decline(room) } }
    }

    fun dismissFailed() {
        _failed.value = null
    }

    private fun ended(session: CallSession, error: CallError?) {
        if (_live.value?.session !== session) return
        watch?.cancel()
        socket?.stop()
        socket = null
        audio.stop()
        media = null
        _live.value = null
        if (error != null) _failed.value = session.roomId to error
        if (stageRequest.value == session.roomId) stageRequest.value = null
        CallService.stop(context)
    }

    private fun expireRing() {
        ringTimer?.cancel()
        val ring = _ring.value ?: return
        ringTimer = scope.launch {
            delay((ring.until - System.currentTimeMillis()).toLong().coerceAtLeast(0) + 50)
            if (_ring.value == ring) _ring.value = null
        }
    }

    companion object {
        @Volatile private var shared: CallHub? = null

        /** The app's one hub (the room's pane, the strip, the ring card and the service use it). */
        fun of(context: Context): CallHub = shared ?: synchronized(this) {
            shared ?: run {
                val app = context.deco
                CallHub(app, CallApi(app.origin, app.http), app.realtime, app.me, app.appScope).also { shared = it }
            }
        }

        /** Only when built already (the service must not build it). */
        val current: CallHub? get() = shared
    }
}
