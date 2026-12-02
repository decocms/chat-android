package cx.deco.android.features.room

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.R
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.Suggestion
import cx.deco.android.core.chat.params
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * One open room: its session (socket + state, shared with ChatPane and the
 * panes through `LocalRoomSession`), which pane is open, the drawer's tab and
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
    newSession: (CoroutineScope) -> RoomSession,
) : ViewModel() {
    val session: RoomSession = newSession(viewModelScope)

    /** navigation.history: the threads opened before this one, the newest last. */
    private val history = ArrayDeque<String>()
    private val _previous = MutableStateFlow<String?>(null)
    /** The thread system back returns to (null = none: back leaves the thread or the room). */
    val previous: StateFlow<String?> = _previous.asStateFlow()

    private val _pane = MutableStateFlow<String?>(null)
    /** The open pane's [RoomPane.id]; null = just the chat. */
    val pane: StateFlow<String?> = _pane.asStateFlow()

    private val _tab = MutableStateFlow(RoomShell.Tab.Open)
    /** The drawer's tab, kept while the room is open (room-sidebar.tabs). */
    val tab: StateFlow<RoomShell.Tab> = _tab.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    /** A short message: a string resource with an argument, or the server's own words. */
    data class Notice(@param:StringRes val res: Int? = null, val arg: String? = null, val text: String? = null, val id: Long = System.nanoTime())

    init {
        session.start(foreground)
        if (persist != null) {
            viewModelScope.launch(Dispatchers.IO) {
                session.state.filter { it.loaded && (!it.cached || it.lost != null) }.debounce(SAVE_AFTER_MS).collect { persist.invoke(it) }
            }
        }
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

    fun closePane() {
        _pane.value = null
    }

    fun selectTab(tab: RoomShell.Tab) {
        _tab.value = tab
    }

    /**
     * Switches the thread on screen (RoomSession.open: the server reads it for
     * you). [record] = it enters the history, so back returns to the one before.
     */
    fun open(thread: String, record: Boolean = true) {
        val current = session.thread.value
        if (thread == current) return
        if (record) {
            history.remove(thread)
            history.addLast(current)
            while (history.size > HISTORY) history.removeFirst()
        } else {
            history.clear()
        }
        _previous.value = history.lastOrNull()
        session.open(thread)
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

    fun clearNotice(notice: Notice) {
        if (_notice.value?.id == notice.id) _notice.value = null
    }

    /** room-sidebar.status / thread-menu: todo, doing, review or done. */
    fun setStatus(epic: String, status: String) = run(
        ok = when (status) {
            "done" -> R.string.thread_marked_done
            "todo" -> R.string.thread_reopened
            else -> null
        },
    ) {
        session.command("epic.status", params { put("id", epic); put("status", status); put("via", "menu") })
    }

    /** room-sidebar.reorder: the room's thread order, for everyone. */
    fun reorder(ids: List<String>, settled: () -> Unit = {}) = run(ok = R.string.threads_order_updated) {
        try {
            session.command("epic.order", params { putJsonArray("ids") { ids.forEach { add(JsonPrimitive(it)) } } })
        } finally {
            settled()
        }
    }

    /** room-sidebar.suggestions: accept (your agent is asked to make it) or dismiss, by index with what we saw. */
    fun answer(index: Int, suggestion: Suggestion, accept: Boolean) = run(ok = if (accept) R.string.suggestion_asked else null) {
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
    fun retryAccess() {
        session.stop()
        session.start(foreground)
    }

    private fun run(@StringRes ok: Int? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                if (ok != null) notify(ok)
            } catch (e: Exception) {
                notify(e.message ?: e.javaClass.simpleName)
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
    }
}
