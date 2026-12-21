package cx.deco.android.features.room

import cx.deco.android.features.home.RoomPill
import cx.deco.android.core.chat.InboxThreadsPage
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.RoomState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The room's "Pra você" follows the server (web room-shell/RoomScene.svelte `createApplicationInbox(services,
 * undefined, roomId)`, application/inbox.ts): `GET /api/inbox/threads?limit=&room=` (src/forYou.ts) says which of the
 * room's threads are for you. While the server has not projected every followed thread (`scope_complete` false),
 * before its first read and when it fails, the room's own copy draws a bounded preview (web room-sidebar/inbox.ts
 * `scopedForYouPreview`).
 */
object RoomForYou {
    /** web application/inbox.ts `INBOX_PAGE`: a server page, and the local preview's step. */
    const val PAGE = 10

    /** web `THREADS_AGAIN_MS`: what waits on you changed, the list reads again (once per burst). */
    const val AGAIN_MS = 2_000L

    /** web ThreadDismissal: "Não tenho interesse" sent at [at] (ms) having seen [seenId]; [confirmed] = the room took it. */
    data class Dismissal(val at: Double, val seenId: Long, val confirmed: Boolean = false)

    enum class Phase { Idle, Loading, Ready, Error }

    /** web ScopedForYou: the server's thread ids for you in this room and how far it read. */
    data class Scope(
        val ids: Set<String> = emptySet(),
        val next: String? = null,
        val complete: Boolean = false,
        val phase: Phase = Phase.Idle,
        val more: Boolean = false,
        val dismissals: Map<String, Dismissal> = emptyMap(),
    )

    /**
     * The last read failed (web RoomScene `retry`, set while `roomInbox` is in phase "error"): the list's foot offers
     * "Tentar de novo" in place of the next page, and an empty Pra você says "Não deu para carregar as threads."
     * (web InboxList). The preview keeps drawing what the room's copy knows.
     */
    fun failed(scope: Scope): Boolean = scope.phase == Phase.Error

    /** web InboxList `picked`: the pill you last picked, for every room, while the app runs. */
    @Volatile var picked: RoomPill = RoomPill.You

    /**
     * web InboxList `landing` (`inboxLanding`): a room opens on the pill you last picked, but on Todas when Pra você has
     * nothing; Não lidas and Fixados stay picked from room to room.
     */
    fun landing(picked: RoomPill, you: Int): RoomPill =
        if (picked == RoomPill.You && you == 0) RoomPill.All else picked

    /**
     * web InboxList `wait`: the room's chip is decided once, when Pra você's read is in (not loading with nothing yet,
     * not failed); until then the list shows the picked chip.
     */
    fun landingWaits(scope: Scope, you: Int): Boolean =
        ((scope.phase == Phase.Idle || scope.phase == Phase.Loading) && you == 0) || failed(scope)

    /** "Pra você" empty: the room's open threads (web `openThreads` count), which "N threads abertas" shows in Todas. */
    fun openCount(all: List<PhoneThreads.Row>): Int = all.count { !it.epic.isDone }

    /** The threads that wait on you here (/api/me `waits`, web InboxRow `need`). */
    fun waiting(me: Me?, roomId: String): Set<String> =
        me?.waits?.filter { it.bookId == roomId }?.map { it.thread ?: MAIN_THREAD }?.toSet().orEmpty()

    /** web application/inbox.ts `signature`: what of /api/me's waits for this room makes the list read again. */
    fun waitsSignature(me: Me?, roomId: String): String =
        me?.waits?.filter { it.bookId == roomId }?.joinToString("|") { "${it.bookId},${it.thread},${it.ref},${it.ts}" }.orEmpty()

    /**
     * web `scopedForYouPreview`: while the server's scope is incomplete, the first [limit] threads the room's copy
     * finds for you ([local], in list order), the ones that wait on you aside (they are in anyway).
     */
    fun preview(local: List<PhoneThreads.Row>, need: Set<String>, complete: Boolean, limit: Int): Set<String> {
        if (complete) return emptySet()
        val out = LinkedHashSet<String>()
        for (row in local) {
            if (out.size >= limit) break
            if (row.epic.id !in need) out += row.epic.id
        }
        return out
    }

    /** The room's copy has more threads for you than the preview draws (web InboxList `localMore`). */
    fun localMore(local: List<PhoneThreads.Row>, need: Set<String>, complete: Boolean, preview: Set<String>): Boolean =
        !complete && local.count { it.epic.id !in need } > preview.size

    /**
     * web `scopedForYou`: a pending "Não tenho interesse" hides the row (confirmed, or nothing newer than what you
     * dismissed); else it is in iff open, not dismissed and (the server has it, it waits on you, or it is in the preview).
     */
    fun inScope(
        row: PhoneThreads.Row,
        lastId: Long,
        dismissed: Boolean,
        scope: Scope,
        need: Set<String>,
        preview: Set<String>,
    ): Boolean {
        val id = row.epic.id
        val action = scope.dismissals[id]
        if (action != null && (action.confirmed || (row.at <= action.at && lastId <= action.seenId))) return false
        return !row.epic.isDone && !dismissed && (id in scope.ids || id in need || id in preview)
    }

    /** Pra você as drawn: its [rows] (list order) and whether the room's copy has more preview to draw ([localMore]). */
    data class Tab(val rows: List<PhoneThreads.Row>, val localMore: Boolean)

    /**
     * web InboxList `whole`: every thread of the room ([PhoneThreads.all]) through [inScope], the preview being the
     * first [previewLimit] of the room's own for-you rows ([PhoneThreads.forYou]).
     */
    fun tab(
        state: RoomState,
        me: Me?,
        roomId: String,
        scope: Scope,
        previewLimit: Int,
        sending: Map<String, Double> = emptyMap(),
    ): Tab {
        val local = PhoneThreads.forYou(state, me, roomId, sending)
        val need = waiting(me, roomId)
        val preview = preview(local, need, scope.complete, previewLimit)
        val rows = PhoneThreads.all(state, me, roomId, sending).filter {
            inScope(it, ThreadActions.dismissSeenId(state, it.epic.id), it.epic.id in state.dismissedThreads, scope, need, preview)
        }
        return Tab(rows, localMore(local, need, scope.complete, preview))
    }

    /**
     * One room's reads of its Pra você (web createApplicationInbox with a room): the first page when the room opens,
     * again ~2 s after its waits change or a dismissal, the next page when the list's foot asks. [read] = null: never
     * reads (tests), the preview draws the tab.
     */
    class Reader(
        private val scope: CoroutineScope,
        private val roomId: String,
        private val read: (suspend (limit: Int, cursor: String?) -> InboxThreadsPage)?,
    ) {
        private val _state = MutableStateFlow(Scope())
        val state: StateFlow<Scope> = _state.asStateFlow()
        private var revision = 0
        private var again: Job? = null
        private var waits: String? = null

        fun open() {
            if (read != null && _state.value.phase == Phase.Idle) refresh()
        }

        /** The first page, as long as what is read already (a read after a change keeps the pages scrolled to). */
        fun refresh() {
            val read = read ?: return
            again?.cancel()
            val ticket = ++revision
            val shown = _state.value.ids.size
            _state.update { it.copy(phase = Phase.Loading, more = false) }
            scope.launch {
                val page = try {
                    read(minOf(50, maxOf(PAGE, shown)), null)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (ticket == revision) _state.update { it.copy(phase = Phase.Error) }
                    return@launch
                }
                if (ticket != revision) return@launch
                _state.update { landed(it, page, replace = true) }
            }
        }

        fun refreshSoon() {
            if (read == null) return
            again?.cancel()
            again = scope.launch {
                delay(AGAIN_MS)
                refresh()
            }
        }

        /** /api/me's waits for this room, each time they come: a change reads the list again (web `stopPersonal`). */
        fun waitsChanged(signature: String) {
            val before = waits
            waits = signature
            if (before != null && before != signature && _state.value.phase != Phase.Idle) refreshSoon()
        }

        /**
         * The server projected the threads you follow in [book] (/ws-me `{t:"room", kind:"state",
         * what:"threadFollowProjected"}`, src/book.ts `followingProjected`): this room's list reads again, once per
         * burst (web application/inbox.ts `stopFollowing`). Before the first read there is nothing to redo.
         */
        fun followingProjected(book: String) {
            if (book == roomId && _state.value.phase != Phase.Idle) refreshSoon()
        }

        /** The next page (web `loadMore`): its rows join, once each. */
        fun more() {
            val read = read ?: return
            val now = _state.value
            val cursor = now.next ?: return
            if (now.more || now.phase != Phase.Ready) return
            val ticket = revision
            _state.update { it.copy(more = true) }
            scope.launch {
                val page = try {
                    read(PAGE, cursor)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (ticket == revision) _state.update { it.copy(more = false) }
                    return@launch
                }
                if (ticket != revision) return@launch
                _state.update { landed(it, page, replace = false) }
            }
        }

        /** "Não tenho interesse" sent: the row hides at once (web `dismiss`). */
        fun dismissing(thread: String, at: Double, seenId: Long) {
            _state.update { it.copy(dismissals = it.dismissals + (thread to Dismissal(at, seenId))) }
        }

        /** The room answered: confirmed, the list reads again; refused, the row comes back. */
        fun dismissed(thread: String, ok: Boolean) {
            _state.update { s ->
                val action = s.dismissals[thread] ?: return@update s
                s.copy(dismissals = if (ok) s.dismissals + (thread to action.copy(confirmed = true)) else s.dismissals - thread)
            }
            if (ok) refreshSoon()
        }

        private fun landed(s: Scope, page: InboxThreadsPage, replace: Boolean): Scope {
            val matches = page.threads.all { it.bookId == roomId }
            val ids = page.threads.filter { it.bookId == roomId }.map { it.thread }.toSet()
            // A confirmed dismissal the server no longer lists is done (web `confirmFollowing`).
            val dismissals = s.dismissals.filterNot { (id, d) -> d.confirmed && id !in ids && replace }
            return s.copy(
                ids = if (replace) ids else s.ids + ids,
                next = if (matches) page.next else null,
                complete = matches && page.scopeComplete == true,
                phase = Phase.Ready,
                more = false,
                dismissals = dismissals,
            )
        }
    }
}
