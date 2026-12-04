package cx.deco.android.features.car

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RouteSuggestion
import cx.deco.android.features.home.homeRooms
import cx.deco.android.features.home.roomTitle
import cx.deco.android.features.notifications.Conversation
import cx.deco.android.features.notifications.ConversationKey
import cx.deco.android.features.notifications.ConversationStore
import cx.deco.android.features.notifications.PushMessage
import cx.deco.android.features.notifications.Speech

/**
 * car.app (Android Auto templated messaging, labs): what the car's conversation list shows, as pure
 * functions of what the app already reads (`/api/me`, `/api/inbox`, `GET /api/books/:id/messages` and
 * the push conversations of car.notifications). [CarHomeScreen] turns a [CarThread] into a
 * `ConversationItem`; nothing here touches Android, so it is all JVM-tested.
 */

/** A conversation the list may show: a room's main thread, or one of its threads with news. */
data class CarTarget(
    val key: ConversationKey,
    /** The room's name as the home lists it (a DM: the other person). */
    val roomTitle: String,
    val threadTitle: String? = null,
    val dm: Boolean = false,
    /** Newest activity (epoch ms): the list's order. */
    val activity: Double = 0.0,
    /** The room's read mark (`/api/me` read_id): main-thread messages up to it are read. */
    val readId: Long = 0,
    /** Message ids known unread in a thread (its push conversation, an @mention). */
    val unread: Set<Long> = emptySet(),
    /** The room's face ([CarAvatars.room]); null = its title's initial. */
    val avatar: CarAvatar? = null,
)

/** One message as the car reads it. */
data class CarLine(
    val id: Long?,
    /** Person.key: the author's email; an agent is "<email>#<agent name>" (its owner's agents stay apart). */
    val author: String,
    val name: String,
    val bot: Boolean,
    /** You wrote it (the ConversationItem's self). */
    val self: Boolean,
    val text: String,
    val ts: Long,
    val read: Boolean,
)

/** One `ConversationItem`: what [CarHomeScreen] builds, and where its reply and "Marcar como lida" go. */
data class CarThread(
    /** The item's id: a room's main thread is the room id, as its conversation shortcut (car.notifications); a thread is "room:thread". */
    val id: String,
    val key: ConversationKey,
    val title: String,
    val group: Boolean,
    val lines: List<CarLine>,
    /** The item's icon: the room's (a DM: the other person's). */
    val avatar: CarAvatar = CarAvatars.fallback(key.room, title),
) {
    /** The newest message shown: "Marcar como lida" reads up to it. */
    val upTo: Long? get() = lines.mapNotNull { it.id }.maxOrNull()
}

/** The words a [CarThread] needs, from the app's strings (the car reads them aloud). */
data class CarLabels(
    /** Your self-DM's name on the list ("Você"). */
    val you: String,
    /** A thread whose title is unknown. */
    val thread: String,
    /** A message that is only files: "Arquivo: a.pdf". */
    val file: String,
    /** An agent with no name. */
    val agent: String,
)

object CarConversations {
    /** The list's length: the guidelines ask for 5 to 10 conversations. */
    const val MAX_CONVERSATIONS = 8

    /** Messages per conversation (the guidelines: up to 5). */
    const val MAX_MESSAGES = 5

    /** What the car reads of one message: a long agent answer is cut (Play rule MF-4, short-form). */
    const val MAX_CHARS = 300

    /** Messages asked per conversation: room for the quiet and deleted ones that are skipped. */
    const val PAGE = 15

    /** The "Novo prompt…" item's id: no room or shortcut has it (room ids are [a-z0-9]). */
    const val NEW_PROMPT_ID = "deco:new-prompt"

    /** The "Novo prompt…" item's only message is from this sender, a bot. */
    const val ROUTER_KEY = "deco:router"

    /**
     * The conversations worth showing, newest activity first, at most [max]: the threads with unread
     * push messages ([stored], car.notifications), the threads that mention or wait on you ([inbox],
     * [Me.waits]) and every room's main thread ([homeRooms] order). Only rooms still in your list.
     */
    fun targets(me: Me, inbox: Inbox?, stored: List<Conversation>, labels: CarLabels, max: Int = MAX_CONVERSATIONS): List<CarTarget> {
        val books = me.books.associateBy { it.id }
        val found = LinkedHashMap<String, CarTarget>()
        fun offer(book: Book, thread: String, activity: Double, threadTitle: String? = null, unread: Set<Long> = emptySet()) {
            val key = ConversationKey(book.id, thread.ifBlank { MAIN_THREAD })
            val known = found[key.id]
            val title = roomTitle(book, me, labels.you)
            found[key.id] = known?.copy(
                activity = maxOf(known.activity, activity),
                threadTitle = known.threadTitle ?: threadTitle,
                unread = known.unread + unread,
            ) ?: CarTarget(
                key = key,
                roomTitle = title,
                threadTitle = threadTitle?.takeIf { it.isNotBlank() && !key.isMain },
                dm = book.isDM,
                activity = activity,
                readId = book.readId,
                unread = unread,
                avatar = CarAvatars.room(book, me, title),
            )
        }
        for (c in stored) {
            val book = books[c.room] ?: continue
            offer(book, c.thread, c.messages.maxOfOrNull { it.ts }?.toDouble() ?: c.updated.toDouble(), c.threadTitle, c.messages.filterNot { it.self }.mapNotNull { it.id }.toSet())
        }
        for (m in inbox?.mentions.orEmpty()) {
            val book = books[m.bookId] ?: continue
            offer(book, m.thread ?: MAIN_THREAD, m.ts, unread = setOf(m.msgId))
        }
        for (w in me.waits) {
            val book = books[w.bookId] ?: continue
            offer(book, w.thread ?: MAIN_THREAD, w.ts, threadTitle = w.topic)
        }
        for (book in homeRooms(me)) offer(book, MAIN_THREAD, book.updatedAt)
        return found.values.sortedByDescending { it.activity }.take(max)
    }

    /**
     * Who is who, for messages that carry only an email: people you know, the inbox's authors, the
     * rooms' last writers and the push conversations' authors. A missing name falls back to the email's
     * first part ([nameOf]).
     */
    fun names(me: Me, inbox: Inbox?, stored: List<Conversation>): Map<String, String> {
        val names = HashMap<String, String>()
        fun put(email: String?, name: String?) {
            if (!email.isNullOrBlank() && !name.isNullOrBlank()) names.putIfAbsent(email, name.trim())
        }
        me.people.forEach { put(it.email, it.name) }
        me.waits.forEach { put(it.author, it.authorName) }
        inbox?.mentions.orEmpty().forEach { put(it.author, it.authorName) }
        me.books.forEach { put(it.lastBy, it.lastByName) }
        // A DM's other person.
        me.books.filter { it.isDM }.forEach { book -> put(book.peer(me.email), book.peerName) }
        stored.flatMap { it.messages }.filterNot { it.self || it.bot }.forEach { put(it.author, it.name) }
        put(me.email, me.name)
        return names
    }

    fun nameOf(email: String, names: Map<String, String>): String = names[email] ?: email.substringBefore('@').ifBlank { email }

    /**
     * A thread's newest [MAX_MESSAGES] messages as the car reads them, oldest first: no deleted or quiet
     * lines (reminders, notes), no empty ones; Markdown made speakable ([Speech]) and cut at [MAX_CHARS].
     * Yours are [CarLine.self] (your agents' are theirs, and bots); an agent is named by its @name.
     */
    fun lines(target: CarTarget, messages: List<Message>, me: String, names: Map<String, String>, labels: CarLabels): List<CarLine> =
        messages.asSequence()
            .filter { it.thread == target.key.thread && !it.deleted && !it.quiet }
            .sortedBy { it.id }
            .mapNotNull { m -> line(target, m, me, names, labels) }
            .toList()
            .takeLast(MAX_MESSAGES)

    private fun line(target: CarTarget, m: Message, me: String, names: Map<String, String>, labels: CarLabels): CarLine? {
        val text = speakable(m, labels) ?: return null
        val agent = m.isAgent || m.author == AI
        val name = when {
            m.author == AI -> VIBE
            m.isAgent -> m.agentName?.takeIf { it.isNotBlank() } ?: m.via?.takeIf { it.isNotBlank() } ?: labels.agent
            else -> nameOf(m.author, names)
        }
        val read = if (target.key.isMain) m.id <= target.readId && m.id !in target.unread else m.id !in target.unread && (target.unread.isEmpty() || m.id < target.unread.min())
        val self = !agent && m.author == me
        return CarLine(
            id = m.id,
            author = if (m.isAgent) "${m.author}#$name" else m.author.ifBlank { "name:$name" },
            name = name,
            bot = agent,
            self = self,
            text = text,
            ts = m.ts.toLong(),
            // What you wrote is never news to you.
            read = read || self,
        )
    }

    /** The push conversation's messages (car.notifications), when the room could not be read: offline, still something to hear. */
    fun lines(conversation: Conversation): List<CarLine> =
        conversation.messages.takeLast(MAX_MESSAGES).map {
            CarLine(it.id, if (it.self) ConversationStore.SELF else it.author, it.name, it.bot, it.self, cut(it.text), it.ts, read = it.self)
        }

    /** The text the car says for [m], or null when there is nothing to say. */
    fun speakable(m: Message, labels: CarLabels): String? {
        val spoken = Speech.plain(m.text)
        if (spoken.isNotEmpty()) return cut(spoken)
        val files = m.files.map { it.name }.filter { it.isNotBlank() }
        return if (files.isEmpty()) null else cut("${labels.file}: ${files.joinToString(", ")}")
    }

    /** At most [MAX_CHARS], cut at a word, with "…". */
    fun cut(text: String, max: Int = MAX_CHARS): String {
        if (text.length <= max) return text
        val head = text.take(max)
        val space = head.lastIndexOf(' ')
        return (if (space > max / 2) head.take(space) else head).trimEnd(' ', ',', ';', ':', '.') + "…"
    }

    /**
     * The `ConversationItem` of [target]. Null without a single message (the host refuses an empty
     * conversation). The title follows car.notifications' ("Sala · Thread"; a DM: the person).
     */
    fun thread(target: CarTarget, lines: List<CarLine>, labels: CarLabels): CarThread? {
        if (lines.isEmpty()) return null
        val key = target.key
        val title = if (key.isMain) {
            target.roomTitle
        } else {
            listOf(target.roomTitle, target.threadTitle ?: labels.thread).filter { it.isNotBlank() }.joinToString(PushMessage.SEPARATOR)
        }
        return CarThread(
            id = itemId(key),
            key = key,
            title = title.ifBlank { labels.thread },
            // A room is a group; so is a DM's thread (as car.notifications' Conversation.group).
            group = !target.dm || !key.isMain,
            lines = lines,
            avatar = target.avatar ?: CarAvatars.fallback(key.room, target.roomTitle),
        )
    }

    /**
     * Whether the list offers "Novo prompt…": signed in with a room to send to, and not while the app is
     * locked (Dex: a locked app answers only the conversation the car shows; a routed prompt goes elsewhere).
     */
    fun offersPrompt(lockOn: Boolean, locked: Boolean, rooms: Boolean): Boolean = rooms && !(lockOn && locked)

    /** A room's main thread = the room id, the id of its conversation shortcut (ConversationShortcuts); a thread = "room:thread". */
    fun itemId(key: ConversationKey): String = if (key.isMain) key.room else key.id

    /** "@vibe", the room's own assistant, writes as "ai". */
    private const val AI = "ai"
    private const val VIBE = "vibe"
}

/**
 * Where "Novo prompt…" sends what you said. The ask router (`POST /api/route`, the home's "O que vamos
 * resolver?") picks a room and maybe a thread; with no pick (it would open a new room, which the car
 * does not do by voice) or no answer, the room with the newest activity, on its main thread. Pure.
 */
object PromptRoute {
    data class Target(val key: ConversationKey, val routed: Boolean)

    fun of(suggestion: RouteSuggestion?, me: Me?): Target? {
        val pick = suggestion?.pick?.takeIf { it.bookId.isNotBlank() }
        if (pick != null) return Target(ConversationKey(pick.bookId, pick.epicId?.takeIf { it.isNotBlank() } ?: MAIN_THREAD), routed = true)
        val newest = homeRooms(me).firstOrNull() ?: return null
        return Target(ConversationKey(newest.id, MAIN_THREAD), routed = false)
    }
}
