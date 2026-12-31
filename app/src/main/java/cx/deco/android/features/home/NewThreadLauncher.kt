package cx.deco.android.features.home

import cx.deco.android.core.AppContainer
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.isOfficialChatId
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.core.chat.params
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.features.chat.ChatRoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.put

/**
 * Where "Nova thread" opens (web newThreadLauncher.ts NewThreadTarget). [Inbox]: the Inbox's + and its menus, with the
 * room picker. [Room]: a room's + (the room is fixed; the room's open [session] makes the thread, which opens there).
 */
sealed interface NewThreadTarget {
    data object Inbox : NewThreadTarget

    class Room(val room: String, val title: String, val session: RoomSession?, val onOpen: (String) -> Unit) : NewThreadTarget
}

/**
 * The room the launcher's composer writes to (web newThread.ts `startThread`, decocms/chat#1572): the picked room as the
 * room's own [ChatRoom], on a thread [id] that does not exist yet. The first send makes it, `epic` with that id and the
 * text's start as its title (`via: "inbox"` from the Inbox, for the server's count), then the message goes in it as the
 * room's composer sends one (files, mentions and all). A refused `epic` sends no message. [sent] turns true once the
 * message is in; [failed] when the room refused or the send did not go.
 */
class NewThreadRoom(
    private val inner: ChatRoom,
    val id: String,
    private val fallbackTitle: String,
    private val via: String? = null,
) : ChatRoom by inner {
    override val thread: StateFlow<String> = MutableStateFlow(id)

    override fun open(thread: String) = Unit

    private var made = false
    private val _sent = MutableStateFlow(false)
    val sent: StateFlow<Boolean> = _sent
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed

    override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) {
        _failed.value = false
        try {
            if (!made) {
                inner.command("epic", params {
                    put("title", NewThreadLauncher.title(text, fallbackTitle))
                    put("id", id)
                    if (via != null) put("via", via)
                })
                made = true
            }
            inner.send(text, id, replyTo, clientId, files)
            _sent.value = true
        } catch (e: Exception) {
            if (e !is CancellationException) _failed.value = true
            throw e
        }
    }
}

/**
 * "Nova thread" (decocms/chat#1572, Viktor's approved mock v2, deco.chat b1e9be13fb69): the pure parts of the launcher,
 * as web app-navigation/newThread.ts and newThreadLauncher.ts. The sheet is [NewThreadLauncherSheet].
 */
object NewThreadLauncher {
    /**
     * The picked room's session while the launcher shows its composer, outside a room (a room's + reuses the room's
     * own): a peek on main, started. Opening "Nova thread" is not looking at main, so it reads nothing and moves no
     * "seen" (Dex, deco.chat thread 91d2d2bb); the first message reads the new thread for its author, and opening the
     * thread afterwards is the room's normal session.
     */
    fun session(container: AppContainer, roomId: String, scope: CoroutineScope): RoomSession =
        container.roomSession(
            roomId, MAIN_THREAD, scope,
            initial = container.rooms.load(container.me.state.value.me?.email, roomId) ?: RoomState(),
            peek = true,
        ).also { it.start(container.foreground) }

    /** web RECENT_SLOTS: the recent rooms that ⌘1…⌘9 pick. */
    const val RECENT_SLOTS = 9

    /**
     * web newThread.ts `threadRooms`: the rooms a new thread can go to (no DM, no group conversation, no smart Inbox, no
     * chat channel), the one you opened last first, then the newest activity.
     */
    fun threadRooms(books: List<Book>): List<Book> =
        books.filter { !isConversation(it) && !isOfficialChatId(it.id) && !isSmartInboxId(it.id) }
            .sortedWith(compareByDescending<Book> { it.openedAt ?: 0.0 }.thenByDescending { it.updatedAt })

    data class Groups(val recent: List<Book>, val others: List<Book>)

    /** web `pickerGroups`: Recentes (the first nine of [threadRooms]' order) and Outras salas (the rest, by name). */
    fun pickerGroups(rooms: List<Book>): Groups =
        Groups(rooms.take(RECENT_SLOTS), rooms.drop(RECENT_SLOTS).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }))

    /** web `defaultRoom`: the room on screen when you can post a thread in it, else the one you opened last. */
    fun defaultRoom(rooms: List<Book>, onScreen: String?): String? =
        onScreen?.takeIf { id -> rooms.any { it.id == id } } ?: rooms.firstOrNull()?.id

    /** web `cycleRoom` (⌘↑ / ⌘↓): the room before or after [current] in [order], around the ends. */
    fun cycleRoom(order: List<String>, current: String?, step: Int): String? {
        if (order.isEmpty()) return null
        val at = current?.let { order.indexOf(it) } ?: -1
        if (at < 0) return if (step == 1) order.first() else order.last()
        return order[(at + step + order.size) % order.size]
    }

    /** The picker's search (web Command's filter): every word in the room's title. */
    fun matches(room: Book, query: String): Boolean =
        query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.all { room.title.contains(it, ignoreCase = true) }

    /** The launcher's draft, kept while the app lives: dismissing keeps it (web `keepDraft`). */
    data class Draft(val text: String, val room: String?)

    private val drafts = mutableMapOf<String, Draft>()

    /** web `draftKey`: the Inbox's launcher keeps its room too; a room's launcher has one draft per room. */
    fun draftKey(target: NewThreadTarget): String = when (target) {
        NewThreadTarget.Inbox -> "inbox"
        is NewThreadTarget.Room -> "room:${target.room}"
    }

    fun readDraft(key: String): Draft? = synchronized(drafts) { drafts[key] }

    fun keepDraft(key: String, draft: Draft) = synchronized(drafts) {
        if (draft.text.isNotBlank()) drafts[key] = draft else drafts.remove(key)
    }

    fun dropDraft(key: String) = synchronized(drafts) { drafts.remove(key) }

    /** web chat/model.ts `threadTitle`: the start of the text. */
    fun title(text: String, fallback: String): String = stripMarkdownForPreview(text.trim()).take(60).ifEmpty { fallback }

    /** web chat/model.ts `newThreadId`: a client id for the thread, so a retry does not make a second one. */
    fun newThreadId(): String = "%08x".format(kotlin.random.Random.nextLong(0, 0xFFFFFFFFL))
}
