package cx.deco.android.core.chat

import cx.deco.android.core.LocalCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * `/api/me` kept fresh: the last good copy at once from the disk cache, the
 * server's after, and again whenever the person's channel (`/ws-me`) says it
 * changed: one read per burst of pokes, [debounceMs] after the first, and never
 * sooner than [MeReads.GAP_MS] after the previous read started; once on the
 * first connect, and a random 0–10 s after a reconnect ([MeReads], as the
 * desktop and the web do). iOS: the loading half of `HomeModel`.
 */
class MeRepository(
    private val api: ChatApi,
    private val realtime: ChatRealtime,
    private val scope: CoroutineScope,
    private val cache: LocalCache? = null,
    private val debounceMs: Long = MeReads.POKE_WAIT_MS,
    private val now: () -> Long = System::currentTimeMillis,
    /** A random wait in [0, max): a reconnect's read ([MeReads.spread]). */
    private val spread: (Long) -> Long = { MeReads.spread(it) },
) {
    /** One `/api/me` from the server (never the disk copy), and when it was asked (epoch ms). */
    data class Fresh(val me: Me, val asked: Long)

    data class State(
        val me: Me? = null,
        val loading: Boolean = true,
        /** Set only when there is nothing to show; a failed refresh keeps the last list. */
        val error: String? = null,
        /**
         * How many times the server's waits changed (web application/inbox.ts `personal.server` waits signature):
         * only a read of /api/me moves it, never a local read ([readNow]). The Threads list reads its page again on
         * it and keeps its order until that page comes (decocms/chat#1516).
         */
        val waitsRevision: Int = 0,
        /**
         * [me] is the account's saved copy ([AccountCopy]), not an /api/me answer yet: the unread line takes no read
         * point from it (web `fromCopy`, decocms/chat#1538).
         */
        val fromCopy: Boolean = false,
    )

    private val _state = MutableStateFlow(State())

    /** The Threads list's saved threads, in page order, drawn before its first page ([AccountCopy]); null: none. */
    private val _savedThreads = MutableStateFlow<List<InboxThread>?>(null)
    val savedThreads: StateFlow<List<InboxThread>?> = _savedThreads.asStateFlow()

    /** What the next [AccountCopy] holds: the last /api/me answer as it came, and the Threads list's last pages. */
    private var savedMe: kotlinx.serialization.json.JsonElement? = null
    private var savedAccount: String? = null
    private var savedInbox: List<InboxThread>? = null
    val state: StateFlow<State> = _state.asStateFlow()

    /** DM contacts with the app open (/ws-me presence). */
    private val _online = MutableStateFlow<Set<String>>(emptySet())
    val online: StateFlow<Set<String>> = _online.asStateFlow()

    /** Rooms with something for you while you're elsewhere (/ws-me alert). */
    private val _alerts = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val alerts: SharedFlow<String> = _alerts.asSharedFlow()

    /** Rooms whose agents or sandboxes changed (/ws-me agents; "*" = all): the ✻ panes refetch. */
    private val _agentsChanged = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val agentsChanged: SharedFlow<String> = _agentsChanged.asSharedFlow()

    /** Rooms whose followed threads the server projected again (/ws-me room notice): their Pra você reads again. */
    private val _followingProjected = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val followingProjected: SharedFlow<String> = _followingProjected.asSharedFlow()

    /** A DM's call ringing you, or that room's ring stopping (/ws-me ring; features/call). */
    private val _rings = MutableSharedFlow<RoomEvent.Ring>(extraBufferCapacity = 8)
    val rings: SharedFlow<RoomEvent.Ring> = _rings.asSharedFlow()

    /**
     * Each [Fresh] answer, as it comes: car.notifications forgets the conversations read elsewhere
     * (features/notifications DeviceAlerts.forgetRead).
     */
    private val _fresh = MutableSharedFlow<Fresh>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val fresh: SharedFlow<Fresh> = _fresh.asSharedFlow()

    /** inbox.send-to-top: your sends of the last [SentActivity.ACTIVITY_MS], by "room/thread" → when. */
    private val _activity = MutableStateFlow<Map<String, Double>>(emptyMap())
    val activity: StateFlow<Map<String, Double>> = _activity.asStateFlow()

    /**
     * The threads read here, "room/thread" → the newest message id read ([readNow]): the Threads list draws them plain
     * at once, over the page's `read_id` until it catches up (ThreadBold, web intents.ts `read`, decocms/chat#1535).
     */
    private val _reads = MutableStateFlow<Map<String, Long>>(emptyMap())
    val reads: StateFlow<Map<String, Long>> = _reads.asStateFlow()

    /**
     * You sent a message in (room, thread) (ChatModel.send, when it shows in the thread, before the room answers): it
     * goes to the top of the rooms/DMs and the Inbox at once (web personal.ts `sent`). A failed send keeps the place
     * until [SentActivity.ACTIVITY_MS], as the server's next read has it.
     */
    fun sent(room: String, thread: String) {
        val books = _state.value.me?.books.orEmpty()
        val next = SentActivity.bump(_activity.value, books, room, thread, now().toDouble())
        val key = SentActivity.key(room, thread)
        val at = next.getValue(key)
        _activity.value = next
        update { it.copy(books = SentActivity.books(it.books, next)) }
        scope.launch {
            delay(SentActivity.ACTIVITY_MS)
            _activity.update { if (it[key] == at) it - key else it }
        }
    }

    /** The room on screen (DeviceAlerts.openRoom): its alerts draw nothing (web onAlert skips the current room). */
    var openRoom: () -> String? = { null }

    /** Threads done or dismissed on this device ([setQuiet]): every copy of [Me] carries them ([Me.quiet]). */
    private var quiet: Set<String> = emptySet()

    /**
     * The threads this device knows are done or dismissed (HomeModel: the Inbox's done threads, "Marcar como feita"
     * and "Não tenho interesse" a moment ago): in no red number ([Me.counted], decocms/chat #1509).
     */
    fun setQuiet(keys: Set<String>) {
        if (keys == quiet) return
        quiet = keys
        update { it.copy(quiet = keys) }
    }

    /** composer.wait-done: waits resolved here while Desfazer can take them back ([hideWait]), by [Me.Wait.id]. */
    private var heldWaits: Set<String> = emptySet()

    /** Waits resolved here and sent, until /api/me no longer has them ([HiddenWaits.pending]). */
    private var sentWaits: Set<String> = emptySet()

    /** The server's last waits, to bring back one whose resolve was refused or undone. */
    private var serverWaitList: List<Me.Wait> = emptyList()

    /** What [hideWait] returns: [settle] once, true when the server resolved it, false to bring it back. */
    fun interface WaitHold {
        fun settle(ok: Boolean)
    }

    /**
     * composer.wait-done (web rooms/session.ts `hide`, state/intents.ts `resolve`): the wait leaves every list and
     * number now (Conversas, Pra você, the room's threads, the counts), also while Desfazer can take it back.
     */
    fun hideWait(room: String, ref: String): WaitHold {
        val id = Me.Wait(bookId = room, ref = ref).id
        heldWaits = heldWaits + id
        update { HiddenWaits.apply(it, setOf(id)) }
        var settled = false
        return WaitHold { ok ->
            if (settled) return@WaitHold
            settled = true
            heldWaits = heldWaits - id
            if (ok) {
                if (serverWaitList.any { it.id == id }) sentWaits = sentWaits + id
            } else {
                update { HiddenWaits.restore(it, serverWaitList.firstOrNull { w -> w.id == id }) }
            }
        }
    }

    /** POST /api/waits/resolve; true when the server took it. */
    suspend fun resolveWait(room: String, ref: String): Boolean = try {
        api.resolveWait(room, ref)
        scheduleLoad()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** composer.wait-done: a ✓ Feito that Desfazer can still take back (web Composer.svelte `undo`). */
    data class Done(val room: String, val thread: String, val ref: String)

    private val _done = MutableStateFlow<Done?>(null)
    val done: StateFlow<Done?> = _done.asStateFlow()
    private var doneJob: Job? = null
    private var doneHold: WaitHold? = null

    /**
     * ✓ Feito (web Composer.svelte `resolved(wait, "undo")`): the wait leaves every list now and goes to the server
     * after [WaitDone.UNDO_MS], unless [undoDone]; a second one, or leaving the thread ([flushDone]), sends the first at
     * once. If the server refuses, the wait comes back.
     */
    fun doneWait(room: String, thread: String, ref: String) {
        flushDone()
        doneHold = hideWait(room, ref)
        val done = Done(room, thread, ref)
        _done.value = done
        doneJob = scope.launch {
            delay(WaitDone.UNDO_MS)
            if (_done.value === done) flushDone()
        }
    }

    /** Desfazer: the wait is back in every list, and nothing goes to the server. */
    fun undoDone() {
        doneJob?.cancel()
        doneJob = null
        doneHold?.settle(false)
        doneHold = null
        _done.value = null
    }

    /** Sends the pending ✓ Feito now (Desfazer's time is up, another one, or the thread was left). */
    fun flushDone() {
        val done = _done.value ?: return
        val hold = doneHold
        val job = doneJob
        doneJob = null
        doneHold = null
        _done.value = null
        scope.launch { hold?.settle(resolveWait(done.room, done.ref)) }
        if (job !== null && job.isActive) job.cancel()
    }

    /** inbox.wait-badges: conversations an alert said are unread for you, "room/thread" → when (ms), until a read has them. */
    private var arrived: Map<String, Long> = emptyMap()
    private var arrivedCheck: Job? = null

    /**
     * A /ws-me alert said (room, thread) is unread for you now (web personal.ts `alerted`): the same tick moves it to
     * the top (as [sent]) and shows its red number, with the chime. The next /api/me that asked after it replaces it;
     * without a "me" poke, a read after [Arrived.CONFIRM_MS] does.
     */
    fun alerted(room: String, thread: String) {
        sent(room, thread)
        val me = _state.value.me ?: return
        if (me.counts == null || (me.counts[room]?.get(thread) ?: 0) > 0) return
        arrived = arrived + (SentActivity.key(room, thread) to now())
        update { it.copy(counts = Arrived.counts(it.counts, arrived)) }
        if (arrivedCheck?.isActive != true) arrivedCheck = scope.launch {
            delay(Arrived.CONFIRM_MS)
            arrivedCheck = null
            // Now, but not sooner than MeReads.GAP_MS after the last read started.
            if (arrived.isNotEmpty()) readAt(MeReads.alertDue(now(), pendingDue(), lastRead))
        }
    }

    /**
     * The room on screen reads (room, thread) (RoomScreen: the thread it opens at and each one picked there): its red
     * number goes at once (web session.ts `readNow`, decocms/chat#1504), so Back draws the list read in its place and
     * it does not sort itself when /api/me comes back. An alert's guess for it goes too. [upto]: the thread's newest
     * message on screen, so it is plain in every list at once ([reads]).
     */
    fun readNow(room: String, thread: String, upto: Long = 0L) {
        val key = SentActivity.key(room, thread)
        if (upto > (_reads.value[key] ?: 0L)) _reads.update { it + (key to upto) }
        arrived = arrived - key
        update { ReadNow.apply(it, room, thread) }
    }

    /**
     * "Marcar como não lida" on (room, thread) here ([UnreadNow]): bold and counted in every list at once, its local read
     * ([reads]) forgotten, until /api/me brings the server's `u` wait (or you open it: [readNow]).
     */
    fun unreadNow(room: String, thread: String) {
        val key = SentActivity.key(room, thread)
        if (key in _reads.value) _reads.update { it - key }
        update { UnreadNow.apply(it, room, thread, now().toDouble()) }
    }

    private var socket: RoomSocket? = null
    private var liveJob: Job? = null
    private var reload: Job? = null

    /** When [reload] reads (epoch ms); null when none is due. */
    private var reloadDue: Long? = null

    /** When the last /api/me read started (epoch ms): the next poke's read waits [MeReads.GAP_MS] from it. */
    private var lastRead: Long? = null

    /** /ws-me connected once already: the next connect is a reconnect. */
    private var connectedOnce = false
    private val loadLock = Mutex()

    /** The server's last waits, by what the Threads list's order reads ([State.waitsRevision]). */
    private var serverWaits: List<List<Any?>>? = null
    private var waitsRevision = 0

    /** The server's answer ([Fresh]), or null when it failed (the last good copy stays). */
    suspend fun load(): Fresh? = loadLock.withLock {
        if (_state.value.me == null) readCopy()
        if (_state.value.me == null) _state.update { it.copy(loading = true, error = null) }
        val asked = now()
        lastRead = asked
        try {
            val (fresh, raw) = api.meWithBytes()
            // Another account's copy is not this one's (web resetIdentity): it goes, with the threads it drew.
            if (savedAccount != null && !savedAccount.equals(fresh.email, ignoreCase = true)) {
                cache?.delete(AccountCopy.FILE)
                savedInbox = null
                _savedThreads.value = null
            }
            savedMe = runCatching { ChatJson.parseToJsonElement(raw.decodeToString()) }.getOrNull()
            savedAccount = fresh.email
            arrived = Arrived.after(arrived, asked)
            val waits = fresh.waits.map { listOf(it.bookId, it.thread, it.ref, it.ts, it.threadDismissed) }
            if (waits != serverWaits) waitsRevision++
            serverWaits = waits
            serverWaitList = fresh.waits
            sentWaits = HiddenWaits.pending(sentWaits, fresh.waits)
            _state.value = State(
                me = HiddenWaits.apply(fresh, heldWaits + sentWaits).copy(books = SentActivity.books(fresh.books, _activity.value), counts = Arrived.counts(fresh.counts, arrived), quiet = quiet),
                loading = false,
                waitsRevision = waitsRevision,
            )
            writeCopy()
            // navigation.room-cache (docs/replica.md "Prune"): a room no longer in your list leaves the device.
            cache?.let { runCatching { RoomCache(it).keep(fresh.books.map { b -> b.id }) } }
            Fresh(fresh, asked).also { _fresh.tryEmit(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep showing the last good list; say so only when there is none.
            _state.update { if (it.me == null) it.copy(loading = false, error = e.message ?: e.toString()) else it.copy(loading = false) }
            null
        }
    }

    /** The saved copy, drawn at once when it is still good ([AccountCopy.verdict]); else it goes. */
    private fun readCopy() {
        val cache = cache ?: return
        cache.delete(LEGACY_CACHE)
        val bytes = cache.read(AccountCopy.FILE)?.takeIf { it.isNotEmpty() }
        val copy = bytes?.let { runCatching { ChatJson.decodeFromString<AccountCopy>(it.decodeToString()) }.getOrElse { AccountCopy() } }
        val me = copy?.me?.let { runCatching { ChatJson.decodeFromJsonElement<Me>(it) }.getOrNull() }
        val verdict = AccountCopy.verdict(copy, null, now())
        if (verdict != AccountCopy.Verdict.Use || copy == null || me == null) {
            if (verdict == AccountCopy.Verdict.Drop || copy != null) cache.delete(AccountCopy.FILE)
            return
        }
        savedMe = copy.me
        savedAccount = copy.account
        savedInbox = copy.inbox
        _savedThreads.value = copy.inbox
        _state.value = State(me = me.copy(quiet = quiet), loading = false, fromCopy = true)
    }

    /**
     * The Threads list's pages as they came, in their order (HomeModel): saved with the next copy. Server copies only.
     */
    fun savedInbox(threads: List<InboxThread>) {
        savedInbox = threads.take(AccountCopy.THREADS)
        writeCopy()
    }

    /** Saves the copy once an /api/me answer says whose it is. */
    private fun writeCopy() {
        val cache = cache ?: return
        val me = savedMe ?: return
        if (_state.value.fromCopy) return
        val account = savedAccount ?: return
        val copy = AccountCopy.of(me, account, savedInbox, now())
        cache.write(AccountCopy.FILE, ChatJson.encodeToString(AccountCopy.serializer(), copy).encodeToByteArray())
    }

    /** Listens on /ws-me while [active] (the app in the foreground). */
    fun start(active: Flow<Boolean>) {
        if (liveJob != null) return
        val socket = realtime.me()
        socket.onEvent = { event ->
            when (event) {
                RoomEvent.MeChanged -> scheduleLoad()
                is RoomEvent.Alert -> {
                    if (event.unread && event.book != openRoom()) alerted(event.book, event.thread ?: MAIN_THREAD)
                    _alerts.tryEmit(event.book)
                }
                is RoomEvent.AgentsChanged -> {
                    // The shared copy goes first, so whoever reads on this notice reads the server (RoomAgentsReads).
                    api.agentReads.invalidate(event.book)
                    _agentsChanged.tryEmit(event.book)
                }
                is RoomEvent.FollowingProjected -> _followingProjected.tryEmit(event.book)
                is RoomEvent.Ring -> _rings.tryEmit(event)
                is RoomEvent.Presence -> _online.update { current ->
                    val base = if (event.all) emptySet() else current
                    base + event.people.filterValues { it }.keys - event.people.filterValues { !it }.keys
                }
                else -> Unit
            }
        }
        // Pokes may have been missed while it was down. A reconnect (not the first connect) reads after a random
        // 0..MeReads.RECONNECT_SPREAD_MS, so the apps a deploy disconnected do not all read /api/me at once.
        socket.onConnected = { up ->
            when {
                !up -> Unit
                !connectedOnce -> { connectedOnce = true; scheduleLoad() }
                else -> {
                    cx.deco.android.core.Connectivity.reconnected()
                    if (pendingDue() == null) readAt(now() + spread(MeReads.RECONNECT_SPREAD_MS))
                }
            }
        }
        this.socket = socket
        liveJob = socket.runWhile(scope, active)
    }

    fun stop() {
        liveJob?.cancel()
        liveJob = null
        socket?.stop()
        socket = null
    }

    /** A local change shown at once (mark read, archive), before the server's copy replaces it. */
    fun update(transform: (Me) -> Me) {
        _state.update { s -> s.me?.let { s.copy(me = transform(it)) } ?: s }
    }

    /** Signed out: nothing of this person stays. */
    fun clear() {
        stop()
        cache?.clear()
        _state.value = State()
        _savedThreads.value = null
        savedMe = null
        savedAccount = null
        savedInbox = null
        _reads.value = emptyMap()
        _online.value = emptySet()
        arrived = emptyMap()
        quiet = emptySet()
        doneJob?.cancel()
        doneJob = null
        doneHold = null
        _done.value = null
        heldWaits = emptySet()
        sentWaits = emptySet()
        serverWaitList = emptyList()
        arrivedCheck?.cancel()
        reload?.cancel()
        reload = null
        reloadDue = null
        lastRead = null
        connectedOnce = false
    }

    /** A "me" poke: one read per burst, and at most one per [MeReads.GAP_MS]. */
    fun scheduleLoad() {
        readAt(MeReads.pokeDue(now(), pendingDue(), lastRead, debounceMs))
    }

    /** The read already due, if any. */
    private fun pendingDue(): Long? = reloadDue?.takeIf { reload?.isActive == true }

    /** Reads /api/me at [due] (epoch ms); a read already due at that time stays. */
    private fun readAt(due: Long) {
        if (pendingDue() == due) return
        reload?.cancel()
        reloadDue = due
        reload = scope.launch {
            delay((due - now()).coerceAtLeast(0))
            // Changes during the load schedule another one.
            reload = null
            reloadDue = null
            load()
        }
    }

    private companion object {
        /** Before the account copy: `/api/me` alone, with no account, version or age. */
        const val LEGACY_CACHE = "me.json"
    }
}
