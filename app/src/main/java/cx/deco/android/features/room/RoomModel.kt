package cx.deco.android.features.room

import cx.deco.android.features.chat.Warning
import cx.deco.android.features.chat.Warnings
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.R
import cx.deco.android.core.chat.InboxThreadsPage
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.features.docs.CanvasPane
import cx.deco.android.features.docs.DocPane
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.Optimistic
import cx.deco.android.core.chat.SocketException
import cx.deco.android.core.chat.Suggestion
import cx.deco.android.core.chat.params
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * One open room: its session (socket + state, shared with ChatPane and the
 * panes through `LocalRoomSession`), which pane is open, the sidebar's tab and
 * the toast. iOS: the shell half of `RoomModel`.
 *
 * [newSession] builds the session in this model's scope (the container's
 * `roomSession` in the app; a fake socket in tests).
 */
@OptIn(FlowPreview::class)
class RoomModel(
    val roomId: String,
    thread: String,
    private val foreground: Flow<Boolean>,
    /**
     * navigation.room-cache: keeps the room on the device (a second after it
     * settles, and when the room closes; a room lost is dropped). Null = nothing kept (tests).
     */
    private val persist: ((RoomState) -> Unit)? = null,
    /** room-sidebar.kill-thread: how long "Desfazer" is offered (shorter in tests). */
    private val killUndoMs: Long = ThreadActions.KILL_UNDO_MS,
    /** The room's Pra você from the server (`/api/inbox/threads?room=`, RoomForYou); null = never read (tests). */
    readForYou: (suspend (limit: Int, cursor: String?) -> InboxThreadsPage)? = null,
    /** Rooms whose followed threads the server projected again (MeRepository.followingProjected). */
    followingProjected: Flow<String> = emptyFlow(),
    /**
     * "Marcar como lida" / "Marcar como não lida" for you only: [ThreadReads.draw] in every list of the app at once
     * (MeRepository.readNow / unreadNow), then [ThreadReads.send] (`POST /api/books/:id/threads/:thread/read`). Null = no
     * read item (tests that don't need one).
     */
    private val reads: ThreadReads? = null,
    newSession: (CoroutineScope) -> RoomSession,
) : ViewModel() {
    val session: RoomSession = newSession(viewModelScope)

    /** room-sidebar Pra você: the server's threads for you here (web RoomScene `roomInbox`); read when the room opens. */
    val forYou = RoomForYou.Reader(viewModelScope, roomId, readForYou)

    /** navigation.history: the threads opened before this one, the newest last. */
    private val history = ArrayDeque<String>()
    private val _previous = MutableStateFlow<String?>(null)
    /** The thread system back returns to (null = none: back leaves the thread or the room). */
    val previous: StateFlow<String?> = _previous.asStateFlow()

    /**
     * The main entry in [history] is the room's threads list, not its main chat (web `?threads=1`, decocms/chat#1522):
     * a thread opened from the list goes back to the list.
     */
    private var mainIsList = false

    /** True when back returns to the room's threads list ([open] `fromList`). */
    val backToList: Boolean get() = history.lastOrNull() == MAIN_THREAD && mainIsList

    /** The room's lists as drawn: the open thread keeps its place (decocms/chat#1523, PhoneThreads.Hold). */
    val hold = PhoneThreads.Hold()

    private val _pane = MutableStateFlow<String?>(null)
    /** The open pane's [RoomPane.id]; null = just the chat. */
    val pane: StateFlow<String?> = _pane.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    /**
     * A short message: a string resource with an argument, or words already in the person's language. [action] = a
     * button on it ("Desfazer"): shown until the model clears the notice, not for the usual snackbar time. [warning] =
     * a failure: the room's warnings snackbar ([cx.deco.android.features.chat.WarningHost]: 8 s, [retry] as its
     * "Tentar de novo"), never the server's words.
     */
    data class Notice(
        @param:StringRes val res: Int? = null,
        val arg: String? = null,
        val text: String? = null,
        val id: Long = System.nanoTime(),
        val action: Action? = null,
        val warning: Warning? = null,
        val retry: (() -> Unit)? = null,
    ) {
        data class Action(@param:StringRes val label: Int, val run: () -> Unit)
    }

    private val _drawn = MutableStateFlow(ThreadActions.Drawn())
    /** Thread deletes and renames drawn before the room answers (ThreadActions.Drawn); the screen draws [shown]. */
    val drawn: StateFlow<ThreadActions.Drawn> = _drawn.asStateFlow()

    /** The room as drawn: its copy with the thread changes still in flight over it. */
    fun shown(state: RoomState = session.state.value): RoomState = _drawn.value.over(state)

    init {
        session.start(foreground)
        forYou.open()
        viewModelScope.launch { followingProjected.collect { forYou.followingProjected(it) } }
        if (persist != null) {
            viewModelScope.launch(Dispatchers.IO) {
                session.state.filter { it.loaded && (!it.cached || it.lost != null) }.debounce(SAVE_AFTER_MS).collect { persist.invoke(it) }
            }
        }
        // open_doc / open_canvas: an agent opened a doc, or its canvas, for you (web room-scope `openAgentDocument`).
        viewModelScope.launch { session.events.collect { if (it is RoomEvent.OpenDoc) openDoc(it) } }
        // The socket always opens on main: say where we are once it's up.
        if (thread != MAIN_THREAD) {
            viewModelScope.launch {
                session.connected.first { it }
                session.open(thread)
            }
        }
    }

    /** room-shell.panes: the same button closes it. */
    fun togglePane(id: String) {
        _pane.value = if (_pane.value == id) null else id
    }

    fun openPane(id: String) {
        _pane.value = id
    }

    /**
     * An agent's open_doc / open_canvas (web `openAgentDocument`): its thread opens, then the Doc or the Canvas tab on that
     * thread's doc; epic "" = the room's doc, beside the thread on screen.
     */
    fun openDoc(event: RoomEvent.OpenDoc) {
        if (event.epic.isNotEmpty()) open(event.epic)
        DocPane.show(roomId, roomDoc = event.epic.isEmpty())
        openPane(CanvasPane.paneOf(event))
    }

    fun closePane() {
        _pane.value = null
    }

    /**
     * Switches the thread on screen (RoomSession.open: the server reads it for
     * you). [record] = it enters the history, so back returns to the one before. [fromList] = opened from the room's
     * threads list over main, so back returns to the list.
     */
    fun open(thread: String, record: Boolean = true, fromList: Boolean = false) {
        val current = session.thread.value
        if (thread == current) return
        if (record) {
            if (current == MAIN_THREAD) mainIsList = fromList
            history.remove(thread)
            history.addLast(current)
            while (history.size > HISTORY) history.removeFirst()
        } else {
            history.clear()
        }
        _previous.value = history.lastOrNull()
        session.open(thread)
    }

    /** [open], then the chat scrolls to [messageId] ("Ver na conversa", Decisões, Busca, Agents, a doc's link). */
    fun openAt(thread: String, messageId: Long?) {
        open(thread)
        messageId?.let { session.focus.value = it }
    }

    /**
     * navigation.deep-links: the last ask (a link, a notification, a rail tap) this room followed. Kept here, not in
     * the screen, because in the phone's shell the model outlives the screen (RoomStores): a link to a room you left
     * a minute ago must still move it to the link's thread.
     */
    var followed: Long = 0

    /** navigation.history: back to the thread before; false when there is none. */
    fun back(): Boolean {
        val thread = history.removeLastOrNull() ?: return false
        _previous.value = history.lastOrNull()
        session.open(thread)
        return true
    }

    fun notify(text: String) {
        _notice.value = Notice(text = text)
    }

    fun notify(@StringRes res: Int, arg: String? = null) {
        _notice.value = Notice(res = res, arg = arg)
    }

    /**
     * [action] failed with no place on screen (the menu that asked is gone): the room's snackbar says "Não deu para
     * <ação>." (or "too many", or a known refusal's sentence: [Warnings.text]) with [retry]; the reason goes to the log.
     */
    fun failed(error: Throwable?, @StringRes action: Int, retry: (() -> Unit)? = null) {
        error?.let { Warnings.log("room", it) }
        _notice.value = Notice(res = Warnings.text(error, action), warning = Warnings.kind(error), retry = retry)
    }

    fun clearNotice(notice: Notice) {
        if (_notice.value?.id == notice.id) _notice.value = null
    }

    /**
     * room-sidebar.status / thread-menu: todo, doing, review or done. system.unconfirmed (web room-sidebar/session.ts
     * `edit` + EpicStatusChoices.svelte): the new state shows at once; refused, the room's copy comes back with
     * "Não deu para mudar o estado da thread." and Tentar de novo (the reason only in the log); lost, it stays drawn
     * until the room's copy shows it ([CONFIRM_MS] at most).
     */
    fun setStatus(epic: String, status: String) {
        if (shown().epic(epic) == null) return
        _drawn.update { it.copy(statuses = it.statuses + (epic to status)) }
        viewModelScope.launch {
            var answered = false
            val refused = refusal {
                session.command("epic.status", params { put("id", epic); put("status", status); put("via", "menu") })
                answered = true
            }
            if (refused == null) {
                if (answered) {
                    when (status) {
                        "done" -> notify(R.string.thread_marked_done)
                        "todo" -> notify(R.string.thread_reopened)
                    }
                }
                withTimeoutOrNull(CONFIRM_MS) { session.state.first { ThreadActions.showsStatus(it.epic(epic), status) } }
            } else {
                failed(refused, R.string.fail_thread_status) { setStatus(epic, status) }
            }
            _drawn.update { d -> if (d.statuses[epic] == status) d.copy(statuses = d.statuses - epic) else d }
        }
    }

    /**
     * room-sidebar.kill-thread: "Deletar thread", no confirmation. The row leaves at once, the open thread goes back
     * to main, `epic.kill` goes with [via] ("menu" = the row's menu, "header" = the open thread's ⋮), and the notice
     * offers "Desfazer" for [killUndoMs]. Refused (or never sent): the row comes back, and "Não deu para apagar a
     * thread." with Tentar de novo.
     */
    fun kill(epic: String, via: String) {
        val state = shown()
        val thread = state.epic(epic) ?: return
        if (!ThreadActions.canKill(thread, state.me)) return
        _drawn.update { it.copy(killed = it.killed + epic) }
        if (session.thread.value == epic) {
            open(MAIN_THREAD)
            history.remove(epic)
            _previous.value = history.lastOrNull()
        }
        val notice = Notice(res = R.string.thread_killed, action = Notice.Action(R.string.thread_undo) { undoKill(epic) })
        _notice.value = notice
        viewModelScope.launch {
            delay(killUndoMs)
            clearNotice(notice)
        }
        viewModelScope.launch {
            val refused = refusal { session.command("epic.kill", params { put("id", epic); put("via", via) }) }
            if (refused == null) {
                // The room's copy drops it with its answer; until then (or a lost answer) it stays hidden.
                withTimeoutOrNull(CONFIRM_MS) { session.state.first { it.epic(epic) == null } }
            } else if (_drawn.value.killed.contains(epic)) {
                failed(refused, R.string.fail_delete_thread) { kill(epic, via) }
            }
            _drawn.update { it.copy(killed = it.killed - epic) }
        }
    }

    /**
     * "Não tenho interesse" on a thread's menu (web threadActions.ts dismissThreadNotification): the room command
     * `thread.dismiss` with what you had seen ([seenId]); the room answers with its `threadFollow`. The notice says how
     * it went, in web's words.
     */
    fun dismiss(epic: String, seenId: Long, at: Double = System.currentTimeMillis().toDouble()) {
        forYou.dismissing(epic, at, seenId)
        viewModelScope.launch {
            var ok = false
            val res = try {
                session.command(
                    "thread.dismiss",
                    params {
                        put("id", epic)
                        put("seen_id", seenId)
                        put("client_id", java.util.UUID.randomUUID().toString().replace("-", ""))
                    },
                )
                ok = true
                R.string.thread_dismissed
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SocketException.Refused) {
                if (e.reason == "thread changed") R.string.threads_inbox_dismiss_changed else {
                    forYou.dismissed(epic, false)
                    return@launch failed(e, R.string.threads_inbox_dismiss_failed) { dismiss(epic, seenId) }
                }
            } catch (e: Exception) {
                forYou.dismissed(epic, false)
                return@launch failed(e, R.string.threads_inbox_dismiss_failed) { dismiss(epic, seenId) }
            }
            forYou.dismissed(epic, ok)
            notify(res)
        }
    }

    /** "Desfazer" on "Thread deletada": `epic.restore`; the thread comes back when the room sends its list. */
    private fun undoKill(epic: String) {
        _notice.value?.takeIf { it.action != null && it.res == R.string.thread_killed }?.let(::clearNotice)
        _drawn.update { it.copy(killed = it.killed - epic) }
        viewModelScope.launch {
            val refused = refusal { session.command("epic.restore", params { put("id", epic) }) }
            if (refused == null) notify(R.string.thread_restored) else failed(refused, R.string.thread_restore_failed) { undoKill(epic) }
        }
    }

    /**
     * room-shell.rename-thread: `epic.rename` with the title trimmed ([ThreadActions.renamedTitle]); nothing is sent
     * when there is nothing to save. [from] = the title the dialog opened with (default: the one drawn now). The new
     * title shows at once; refused, the old one comes back with "Não deu para renomear a thread." and Tentar de novo.
     */
    fun rename(epic: String, draft: String, from: String? = null) {
        val state = shown()
        val drawnTitle = state.epic(epic)?.title ?: return
        if (!ThreadActions.canRename(state, epic)) return
        val title = ThreadActions.renamedTitle(draft, from ?: drawnTitle)?.take(ThreadActions.MAX_TITLE) ?: return
        _drawn.update { it.copy(titles = it.titles + (epic to title)) }
        viewModelScope.launch {
            val refused = refusal { session.command("epic.rename", params { put("id", epic); put("title", title) }) }
            if (refused == null) {
                withTimeoutOrNull(CONFIRM_MS) { session.state.first { s -> s.epic(epic).let { it == null || it.title == title } } }
            } else {
                failed(refused, R.string.fail_rename_thread) { rename(epic, draft, from) }
            }
            _drawn.update { d -> if (d.titles[epic] == title) d.copy(titles = d.titles - epic) else d }
        }
    }

    /** Whether a thread menu has a read item ([setRead]). */
    val canMarkRead: Boolean get() = reads != null

    /**
     * "Marcar como lida" ([read]) / "Marcar como não lida" on [thread] (web rooms session `threadRead`, iOS
     * RoomModel.setThreadRead): drawn at once in the room's list ([RoomSession.drawUnread]) and the app's ([ThreadReads.draw]),
     * then sent; refused, the room's row is drawn as it was, /api/me is read again and the snackbar says so with Tentar
     * de novo. Unread stays until you open
     * it, so marking the open thread unread first goes back to the room's main (the open thread would read it again).
     */
    fun setRead(thread: String, read: Boolean) {
        val write = reads ?: return
        val wasUnread = thread in session.state.value.unreadThreads
        if (!read && session.thread.value == thread) open(MAIN_THREAD, record = false)
        val upto = session.state.value.messages(thread).lastOrNull()?.id ?: 0L
        session.drawUnread(thread, !read)
        write.draw(thread, read, upto)
        viewModelScope.launch {
            try {
                write.send(thread, read)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                session.drawUnread(thread, wasUnread)
                failed(e, if (read) R.string.home_mark_read_failed else R.string.fail_mark_unread) { setRead(thread, read) }
            }
            // The server's copy either way: its `u` wait (or none) replaces the one drawn.
            write.settle()
        }
    }

    /** The room's side of a thread's read item: how it is drawn across the app and how it is sent. */
    interface ThreadReads {
        /** Draws (room, [thread]) read up to [upto] or unread in every list now. */
        fun draw(thread: String, read: Boolean, upto: Long)
        suspend fun send(thread: String, read: Boolean)
        /** Reads /api/me again, so the server's state replaces the drawn one. */
        suspend fun settle() {}
    }

    /**
     * system.unconfirmed (web room-sidebar/session.ts + MutationStatus.svelte): the failure when the room surely did
     * not take it ([Optimistic.classify] Refused: the drawn change rolls back and the snackbar says "Não deu para
     * <ação>.", [failed]); null when done or maybe done (lost: it stays drawn until the room's copy shows it,
     * [CONFIRM_MS] at most). The web's optimistic outcome (web/features/optimistic classify).
     */
    private suspend fun refusal(block: suspend () -> Unit): Throwable? {
        val error = try {
            block()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        return if (Optimistic.classify(error) == Optimistic.Outcome.Refused) error ?: IllegalStateException("refused") else null
    }

    /** room-sidebar.suggestions: accept (your agent is asked to make it) or dismiss, by index with what we saw. */
    fun answer(index: Int, suggestion: Suggestion, accept: Boolean): Unit = run(R.string.fail_suggestion, ok = if (accept) R.string.suggestion_asked else null) {
        session.command("suggestion", params {
            put("i", index)
            putJsonObject("expected") {
                put("title", suggestion.title)
                putJsonArray("tasks") { suggestion.tasks.forEach { add(JsonPrimitive(it)) } }
                if (suggestion.why != null) put("why", suggestion.why)
            }
            put("accept", accept)
        })
    }

    /** room-shell.access-lost: "Verificar acesso novamente" reconnects; the room's `state` clears it. */
    fun retryAccess() = reconnect()

    /** The socket again now, its backoff from the start (the connection warning's "Tentar de novo"). */
    fun reconnect() {
        session.stop()
        session.start(foreground)
    }

    private fun run(@StringRes action: Int, @StringRes ok: Int? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                if (ok != null) notify(ok)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // "Não deu para <ação>." (Warnings), never the raw reason: that goes to the log.
                failed(e, action) { run(action, ok, block) }
            }
        }
    }

    override fun onCleared() {
        persist?.let { save ->
            val last = session.state.value
            if (last.loaded && (!last.cached || last.lost != null)) CoroutineScope(Dispatchers.IO).launch { save(last) }
        }
        session.stop()
    }

    private companion object {
        const val SAVE_AFTER_MS = 1_000L
        const val HISTORY = 50
        /** How long a change answered (or lost) stays drawn without the room's copy showing it (web CONFIRM_MS). */
        const val CONFIRM_MS = 10_000L
    }
}
