package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.core.chat.isSmartInboxId
import java.text.Normalizer
import java.util.Locale

/**
 * What the home shows, as pure functions of `/api/me` (JVM-testable). iOS:
 * the computed properties of `App/Features/Home/HomeModel.swift`.
 */

/** The home's chips: the list itself, rooms with news, and what waits on you (the Inbox). */
enum class HomeFilter(val key: String) { All("all"), Unread("unread"), Waiting("waiting") }

/** Rooms and DMs, newest activity first. Your self-DM only once it has a line. */
/**
 * web `conversationOrder` (shared/state/select.ts): the newest activity first, as WhatsApp; unread plays no part, only
 * in the bold (Gui and Gimenes, decocms/chat#1523). One rule for every list of threads and conversations, the home's
 * Salas and DMs and a room's threads (decocms/chat #1493).
 */
fun <T> conversationOrder(at: (T) -> Double): Comparator<T> = compareByDescending(at)

/**
 * web `notifiedFirst` (shared/state/select.ts, decocms/chat#1545): a list of threads with your notifications on top, the
 * rows with a red number ([red]: a mention, a reply to you, a task in review) first, then the others, each part in the
 * order it came ([conversationOrder]). Only the red number moves a row, not bold (thread 000df478).
 * Every list is newest first by default (Gimenes, deco.chat df22340d msg 4594, decocms/chat#1556); the ⇅ menu's
 * "Notificações primeiro" turns this order on (ListViews.arrange, thread df22340d).
 */
fun <T> notifiedFirst(rows: List<T>, red: (T) -> Int): List<T> {
    val (top, rest) = rows.partition { red(it) > 0 }
    return top + rest
}

fun homeRooms(me: Me?): List<Book> =
    me?.books.orEmpty()
        .filter { it.id != me?.dm || !it.lastText.isNullOrEmpty() }
        .sortedByDescending { it.updatedAt }

/**
 * The phone's foot bar splits the list (web `chatListOf`, decocms/chat #1489): Salas is your rooms, DMs your DMs and
 * groups (and the old chat channel), each newest first as [homeRooms]: unread plays no part in the order, only in the
 * bold (web `conversationOrder`, decocms/chat#1523, "igual WhatsApp"). The smart Inbox is in neither: it is the bar's
 * Inbox.
 */
fun isConversation(book: Book): Boolean = book.isDM || book.group || book.isChatChannel

private fun phoneList(me: Me?, dms: Boolean): List<Book> = homeRooms(me)
    .filter { !isSmartInboxId(it.id) && isConversation(it) == dms }

/** Salas: your rooms, newest first. */
fun phoneRooms(me: Me?): List<Book> = phoneList(me, dms = false)

/** The DMs tab: your DMs and groups, newest first. */
fun phoneDms(me: Me?): List<Book> = phoneList(me, dms = true)

/**
 * What the ⇅ menu knows of a DM or group ([ListViews.arrange]): it waits on you, and is notified, with a red number
 * (/api/me's count for it, or people's lines unread); you wrote last when its last line is yours. DMs have no done.
 */
fun dmFacts(book: Book, me: Me?): RowFacts {
    val notified = (me?.waitCount(book.id) ?: 0) > 0 || book.unread is Book.Unread.Human
    return RowFacts(waitsOnYou = notified, youWroteLast = me != null && book.lastBy == me.email, notified = notified)
}

/** The DMs list (newest first) as ⇅ shows it; [open] (the conversation on screen) is never left out. */
fun arrangeDms(books: List<Book>, view: ListView, me: Me?, open: String? = null): List<Book> =
    ListViews.arrange(books, view, ListViews.DMS, { dmFacts(it, me) }) { it.id == open }

/** A DM, a group or the old chat channel: a row of the DMs tab (web home/model.ts `isConversationRoom`). */
fun isConversationRoom(me: Me?, id: String): Boolean =
    isDmId(id) || isChatChannelId(id) || me?.books.orEmpty().any { it.id == id && isConversation(it) }

private val dmId = Regex("dm[0-9a-f]{20}")

/** web shared/dm.ts `isDmId`. */
fun isDmId(id: String): Boolean = dmId.matches(id)

/**
 * The numbers of the phone's bar, from the one count ([Me.counted], decocms/chat #1503 and #1509, web shared/state/
 * select.ts `badge`): what is unread for you there, to-dos and mentions left out. [threads], the threads that the
 * Inbox lists (not a main, not the smart Inbox's own, not done, not dismissed); [rooms] (Salas), the mains of your
 * rooms; [dms], the mains of your DMs and groups; [inbox] ("all": the Inbox tab, the switcher's Início), the three
 * summed. Your Inbox's own main is in none: it is no row of Salas or DMs.
 */
data class TabCounts(val threads: Int = 0, val rooms: Int = 0, val dms: Int = 0) {
    val inbox: Int get() = threads + rooms + dms
}

fun tabCounts(me: Me?): TabCounts {
    var threads = 0
    var rooms = 0
    var dms = 0
    for ((room, list) in me?.counted.orEmpty()) for (thread in list) when {
        isSmartInboxId(room) -> Unit
        thread != MAIN_THREAD -> threads++
        isConversationRoom(me, room) -> dms++
        else -> rooms++
    }
    return TabCounts(threads, rooms, dms)
}

/**
 * The room has something to read (web select.ts `roomUnread`): its red number, or new messages in its main. "Marcar
 * como lido" (and "Marcar pasta como lida" for any room of the folder) is offered only then.
 */
fun roomUnread(me: Me?, book: Book): Boolean = (me?.waitCount(book.id) ?: 0) > 0 || book.unread != Book.Unread.None

/**
 * A room's name, the same in every list (web home/model.ts `rowTitle`, decocms/chat#1517): the other person in a DM,
 * [you] in your self-DM, a group's title or, with none, its people's names.
 */
fun roomTitle(book: Book, me: Me?, you: String): String = when {
    book.isDM && book.id == me?.dm -> you
    book.isDM -> book.peerName?.takeIf { it.isNotBlank() } ?: book.title
    book.group && book.title.isBlank() -> book.members.orEmpty().split(',').map { it.trim() }
        .filter { it.isNotEmpty() && it != me?.email }
        .joinToString(", ") { email -> me?.people.orEmpty().firstOrNull { it.email == email }?.name?.takeIf { it.isNotBlank() } ?: email.substringBefore('@') }
    else -> book.title
}

/** The web's `fold`: case and accents ignored. */
fun fold(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(COMBINING, "").lowercase(Locale.ROOT)

private val COMBINING = Regex("\\p{Mn}+")

/** The search narrows by title; the Unread chip keeps rooms with news. */
fun shownRooms(rooms: List<Book>, filter: HomeFilter, query: String, title: (Book) -> String): List<Book> {
    val q = fold(query.trim())
    return rooms.filter { book ->
        (filter != HomeFilter.Unread || book.unread != Book.Unread.None) &&
            (q.isEmpty() || fold(title(book)).contains(q))
    }
}

/** Why the home's list is empty: no rooms at all, nothing unread under the chip, or no title matches the search. */
enum class HomeEmpty { NoRooms, AllRead, NoMatch }

/**
 * What the empty list says, or null when something is listed ([shown] rooms, a [searching] result, an invite or a
 * request). No rooms and no search = "Nada espera você." with the first room one tap away (the web's Home since the
 * ask box left, decocms/chat#1163).
 */
fun homeEmpty(me: Me?, shown: List<Book>, query: String, searching: Boolean): HomeEmpty? = when {
    shown.isNotEmpty() || searching || !me?.invites.isNullOrEmpty() || !me?.requests.isNullOrEmpty() -> null
    query.isNotBlank() -> HomeEmpty.NoMatch
    homeRooms(me).isEmpty() -> HomeEmpty.NoRooms
    else -> HomeEmpty.AllRead
}

/** ThreadInbox.waitAsk on the web. Low-priority reminders and read signals have no badge. */
enum class RequestPriority { High, Medium }

val InboxItem.requestPriority: RequestPriority?
    get() = when (this) {
        is InboxItem.Task -> RequestPriority.Medium
        is InboxItem.Mention -> null
        is InboxItem.Wait -> when (ref.firstOrNull()) {
            'a', 'b' -> RequestPriority.High
            // c: a broadcast to mark done or read (decocms/chat#1381), a person's ask.
            'm', 't', 'c' -> RequestPriority.Medium
            else -> null
        }
    }

/** One thing waiting on you (inbox.global): an ask, a mention, a task in review. */
sealed interface InboxItem {
    enum class Kind { Ask, Review, Mention }

    val bookId: String
    val ref: String
    val room: String
    /** Where an answer goes: the item's thread, or the task's epic. */
    val thread: String
    val author: String?
    val text: String
    val ts: Double
    val kind: Kind
    val id: String get() = "$bookId:$ref"

    data class Wait(val wait: Me.Wait) : InboxItem {
        override val bookId get() = wait.bookId
        override val ref get() = wait.ref
        override val room get() = wait.room.orEmpty()
        override val thread get() = wait.thread ?: MAIN_THREAD
        override val author get() = wait.authorName ?: wait.author
        override val text get() = wait.text ?: wait.topic.orEmpty()
        override val ts get() = wait.ts
        override val kind get() = if (wait.ref.startsWith("t")) Kind.Review else Kind.Ask
    }

    data class Mention(val mention: Inbox.Mention) : InboxItem {
        override val bookId get() = mention.bookId
        override val ref get() = mention.ref
        override val room get() = mention.room.orEmpty()
        override val thread get() = mention.thread ?: MAIN_THREAD
        override val author get() = mention.authorName ?: mention.author
        override val text get() = mention.text.orEmpty()
        override val ts get() = mention.ts
        override val kind get() = Kind.Mention
    }

    data class Task(val task: Inbox.Task) : InboxItem {
        override val bookId get() = task.bookId
        override val ref get() = task.ref
        override val room get() = task.room.orEmpty()
        override val thread get() = task.epicId
        override val author: String? get() = null
        override val text get() = task.title
        override val ts get() = 0.0
        override val kind get() = Kind.Review
    }
}

/**
 * Everything waiting on you, newest first; [hidden] (the item being resolved,
 * still undoable) is gone already. Before `/api/inbox` answers, `/api/me`'s waits.
 */
fun inboxItems(me: Me?, inbox: Inbox?, hidden: Set<String> = emptySet()): List<InboxItem> {
    val all = if (inbox == null) {
        me?.waits.orEmpty().map(InboxItem::Wait)
    } else {
        // A task in review comes twice: as a wait (ref t<task id>) and as a task, with the same id. The task
        // row is the one with Approver/Rejeitar; two rows with one key also crashed the inbox's LazyColumn.
        val tasks = inbox.tasks.map(InboxItem::Task)
        val taskIds = tasks.mapTo(HashSet()) { it.id }
        inbox.waits.map(InboxItem::Wait).filter { it.id !in taskIds } + inbox.mentions.map(InboxItem::Mention) + tasks
    }
    // Your Inbox room's own threads are not "for you" elsewhere: it is where you read the others (web threadInbox.ts).
    return all.filter { it.id !in hidden && !isSmartInboxId(it.bookId) }.sortedByDescending { it.ts }
}

/** The inbox's segmented filter: Tudo / Pedidos / Revisões / Menções. */
enum class InboxKind(val key: String) { All("all"), Ask("ask"), Review("review"), Mention("mention") }

fun List<InboxItem>.ofKind(kind: InboxKind): List<InboxItem> = when (kind) {
    InboxKind.All -> this
    InboxKind.Ask -> filter { it.kind == InboxItem.Kind.Ask }
    InboxKind.Review -> filter { it.kind == InboxItem.Kind.Review }
    InboxKind.Mention -> filter { it.kind == InboxItem.Kind.Mention }
}

/** Takes an item out of `/api/inbox` and `/api/me`'s waits (resolved). */
fun Inbox.without(item: InboxItem): Inbox = copy(
    waits = waits.filter { InboxItem.Wait(it).id != item.id },
    mentions = mentions.filter { InboxItem.Mention(it).id != item.id },
    tasks = tasks.filter { InboxItem.Task(it).id != item.id },
)

fun Me.withoutWait(item: InboxItem): Me = copy(waits = waits.filter { it.id != item.id })

fun Me.replacing(id: String, change: (Book) -> Book): Me = copy(books = books.map { if (it.id == id) change(it) else it })

fun Me.removing(id: String): Me = copy(books = books.filter { it.id != id })

/** "Nova mensagem": people from your rooms matching [query] by name or email. */
fun matchingPeople(people: List<Me.Person>, query: String): List<Me.Person> {
    val q = query.trim()
    if (q.isEmpty()) return people
    val folded = fold(q)
    return people.filter { fold(it.name.orEmpty()).contains(folded) || it.email.contains(q, ignoreCase = true) }
}

/** An email typed whole in the new-message search, lowercased; null otherwise. */
fun typedEmail(query: String): String? = query.trim().lowercase(Locale.ROOT).takeIf { EMAIL.matches(it) }

private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

/** An agent is working in the room right now (navigation.room-badges ✻). */
fun Book.isBusy(nowMs: Long): Boolean = (busyUntil ?: 0.0) > nowMs

/** The shareable link of a room on [origin] (no trailing slash needed). */
fun roomLink(origin: String, roomId: String): String = origin.trimEnd('/') + "/b/" + roomId

/**
 * navigation.room-switcher: the rooms, then your DMs, as the list orders them
 * (web `RoomList`: Home, every room, then the DMs).
 */
fun switcherRooms(me: Me?): Pair<List<Book>, List<Book>> = homeRooms(me).partition { !it.isDM }
