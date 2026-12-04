package cx.deco.android.features.notifications

import cx.deco.android.core.LocalCache
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.MAIN_THREAD
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * car.notifications: one conversation per room thread (Element X: one notification per room
 * and per thread), so a reply from the car goes to the thread it answers. Everything a
 * notification needs that must not collide with another conversation's is derived here.
 */
data class ConversationKey(val room: String, val thread: String = MAIN_THREAD) {
    val id: String get() = "$room:$thread"

    val isMain: Boolean get() = thread == MAIN_THREAD

    /** The notification's tag (its id is [ConversationNotifications.ID]); never the plain notifications' `vb-<room>`. */
    val tag: String get() = "conv:$id"

    /** The "Não enviado" notice's tag, beside the conversation's. */
    val unsentTag: String get() = "unsent:$id"

    /**
     * A PendingIntent's requestCode for [action] (reply, read, open), the same in every process:
     * String.hashCode is specified. The intents also carry [id] in their data, so two
     * conversations whose codes collide still get distinct PendingIntents.
     */
    fun requestCode(action: String): Int = "$id/$action".hashCode()

    companion object {
        fun parse(id: String?): ConversationKey? {
            val cut = id?.indexOf(':') ?: return null
            if (cut <= 0 || cut == id.length - 1) return null
            return ConversationKey(id.substring(0, cut), id.substring(cut + 1))
        }
    }
}

/** What the car reads aloud. Pure. */
object Speech {
    /** The server's short [speech]; without one, the body without its Markdown. */
    fun of(speech: String?, body: String): String = speech?.trim()?.takeIf { it.isNotEmpty() } ?: plain(body)

    private val FENCE = Regex("```[\\s\\S]*?(```|$)")
    private val IMAGE = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val LINE_MARK = Regex("(?m)^\\s{0,3}(#{1,6}\\s+|>\\s?|[-*+]\\s+(\\[[ xX]]\\s+)?)")
    private val EMPHASIS = Regex("(\\*\\*|__|~~|`)")
    private val SPACE = Regex("\\s+")

    /** Markdown → a line a voice can say: no code blocks, marks, link targets or extra space. */
    fun plain(markdown: String): String = markdown
        .replace(FENCE, " … ")
        .replace(IMAGE, "$1")
        .replace(LINK, "$1")
        .replace(LINE_MARK, "")
        .replace(EMPHASIS, "")
        .replace(SPACE, " ")
        .trim()
}

/** One message of a conversation as the notification shows it. */
@Serializable
data class ConversationMessage(
    /** The server's message id (null for your own reply until its `msg` comes back). */
    val id: Long? = null,
    /** Person.key: the author's email/id, else "name:<name>". */
    val author: String,
    val name: String,
    val bot: Boolean = false,
    val text: String,
    val ts: Long,
    /** Your reply from the car (MessagingStyle's user). */
    val self: Boolean = false,
    /** Your reply's client_id: a retried send is not shown twice. */
    val clientId: String? = null,
)

/** A room thread's unread messages, newest last. */
@Serializable
data class Conversation(
    val room: String,
    val thread: String = MAIN_THREAD,
    val roomTitle: String? = null,
    val threadTitle: String? = null,
    val dm: Boolean = false,
    val messages: List<ConversationMessage> = emptyList(),
    val updated: Long = 0,
) {
    val key: ConversationKey get() = ConversationKey(room, thread)

    /** The newest message from the server: what "Marcar como lida" reads up to. */
    val lastId: Long? get() = messages.mapNotNull { it.id }.maxOrNull()

    /** The other side of a DM (its last author that isn't you). */
    val peer: String? get() = messages.lastOrNull { !it.self }?.name

    /**
     * "Sala · Thread" (the room alone on main). A DM's main thread has none (the car says
     * who wrote); a DM's thread is "<peer> · Thread".
     */
    val title: String?
        get() {
            val where = if (dm) peer else roomTitle
            val thread = threadTitle?.takeIf { thread != MAIN_THREAD }
            if (dm && thread == null) return null
            return listOfNotNull(where?.takeIf { it.isNotBlank() }, thread).joinToString(PushMessage.SEPARATOR).ifEmpty { null }
        }

    /** A room is a group; so is a DM's thread (Element X: `isGroupConversation = roomIsGroup || isThread`). */
    val group: Boolean get() = !dm || thread != MAIN_THREAD
}

/**
 * The unread messages of each conversation, kept on disk (the process dies between pushes,
 * and a MessagingStyle notification has to be posted whole every time). At most
 * [MAX_MESSAGES] per conversation and [MAX_CONVERSATIONS] conversations, the oldest go
 * first. Cleared when the conversation is read (the car or the phone's "Marcar como lida"), when
 * its room or thread opens on screen, when its notification is swiped away ([dismiss]), when the server
 * says it was read elsewhere ([forgetRead]), and on sign-out. A push that made the thread unread starts
 * it over ([PushMessage.firstUnread]). Without [files] (tests) it lives in memory.
 *
 * Each change takes a `then` that runs inside the store's lock with the result: callers post or
 * cancel the notification there, so posts happen in the order of the changes (a slow repost
 * after your reply can't hide a newer message, and nothing posts a conversation back after
 * it was read).
 */
class ConversationStore(private val files: LocalCache? = null, private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var loaded: MutableMap<String, Conversation>? = null

    /** What [add] did: [fresh] = a new message (alert); false = FCM delivered one already shown (update quietly). */
    data class Added(val conversation: Conversation, val fresh: Boolean)

    private fun all(): MutableMap<String, Conversation> = loaded ?: run {
        val bytes = files?.read(FILE)?.takeIf { it.isNotEmpty() }
        val read = bytes?.let { runCatching { ChatJson.decodeFromString(SERIALIZER, it.decodeToString()) }.getOrNull() }
        read.orEmpty().associateByTo(LinkedHashMap()) { it.key.id }.also { loaded = it }
    }

    /** The conversation as it is now; [then] sees the same value, under the lock. */
    fun get(key: ConversationKey, then: (Conversation?) -> Unit = {}): Conversation? = synchronized(lock) {
        all()[key.id].also(then)
    }

    fun list(): List<Conversation> = synchronized(lock) { all().values.toList() }

    /** A push for this conversation: its message joins the unread ones (once, by message id). */
    fun add(push: PushMessage, then: (Added) -> Unit = {}): Added? {
        val key = push.key ?: return null
        val name = push.authorName?.takeIf { it.isNotBlank() } ?: push.author ?: push.title
        val message = ConversationMessage(
            id = push.link?.messageId,
            author = push.author ?: "name:$name",
            name = name,
            bot = push.agent,
            text = push.text,
            ts = push.ts ?: now(),
        )
        return synchronized(lock) {
            val stored = all()[key.id] ?: Conversation(key.room, key.thread)
            val known = message.id != null && stored.messages.any { it.id == message.id }
            // The server says this message made the thread unread (PushMessage.firstUnread): what the device kept
            // from before was read since, here or elsewhere. The car reads from this message on, not the old ones.
            val base = if (push.firstUnread && !known && message.id != null) {
                stored.copy(messages = stored.messages.filter { it.after(message) })
            } else {
                stored
            }
            val next = save(
                base.copy(
                    roomTitle = push.roomTitle ?: base.roomTitle,
                    threadTitle = push.threadTitle ?: base.threadTitle,
                    dm = push.dm,
                    messages = if (known) base.messages else base.messages + message,
                ),
            )
            Added(next, fresh = !known).also(then)
        }
    }

    /**
     * Your reply from the car went out: it shows under the messages it answers. Only in a
     * conversation still there; one read meanwhile stays gone ([then] gets null).
     */
    fun addSelf(key: ConversationKey, text: String, clientId: String, then: (Conversation?) -> Unit = {}): Conversation? = synchronized(lock) {
        val base = all()[key.id]
        val next = when {
            base == null -> null
            base.messages.any { it.clientId == clientId } -> base
            else -> save(base.copy(messages = base.messages + ConversationMessage(author = SELF, name = SELF, text = text, ts = now(), self = true, clientId = clientId)))
        }
        next.also(then)
    }

    /** Read or its thread opened: forget it, and say what it was. */
    fun remove(key: ConversationKey, then: (Conversation?) -> Unit = {}): Conversation? = synchronized(lock) {
        val all = all()
        val gone = all.remove(key.id)
        if (gone != null) persist(all)
        gone.also(then)
    }

    /**
     * Swiped away on the phone (the notification's delete intent): forgotten, so the next push does not
     * bring it back. Not when a newer message came after the notification that was swiped ([upTo] = the
     * newest message it showed): that one was not seen. [then] gets what went, or null.
     */
    fun dismiss(key: ConversationKey, upTo: Long?, then: (Conversation?) -> Unit = {}): Conversation? = synchronized(lock) {
        val all = all()
        val shown = all[key.id]?.takeIf { (it.lastId ?: 0) <= (upTo ?: 0) }
        if (shown != null) {
            all.remove(key.id)
            persist(all)
        }
        shown.also(then)
    }

    /**
     * What the server says is unread for you ([unread]: `/api/me` counts, `{room: {thread: n}}`) as of [asked]:
     * every other conversation was read elsewhere (the web, the Mac, another phone) and goes. One that changed
     * in the [READ_GRACE_MS] before [asked] stays: its push can arrive before the server's unread row is written.
     * [then] gets what went (its notifications are cancelled there).
     */
    fun forgetRead(unread: Map<String, Map<String, Int>>, asked: Long, then: (List<Conversation>) -> Unit = {}): List<Conversation> = synchronized(lock) {
        val all = all()
        val gone = all.values.filter { c -> (unread[c.room]?.get(c.thread) ?: 0) <= 0 && c.updated < asked - READ_GRACE_MS }
        gone.forEach { all.remove(it.key.id) }
        if (gone.isNotEmpty()) persist(all)
        gone.also(then)
    }

    /** The room opened on screen: all its threads were seen. */
    fun removeRoom(room: String, then: (List<Conversation>) -> Unit = {}): List<Conversation> = synchronized(lock) {
        val all = all()
        val gone = all.values.filter { it.room == room }
        gone.forEach { all.remove(it.key.id) }
        if (gone.isNotEmpty()) persist(all)
        gone.also(then)
    }

    /** Signed out. */
    fun clear() = synchronized(lock) {
        loaded = LinkedHashMap()
        files?.delete(FILE)
        Unit
    }

    /** Caller holds the lock. */
    private fun save(conversation: Conversation): Conversation {
        val all = all()
        val next = conversation.copy(messages = conversation.messages.sortedBy { it.ts }.takeLast(MAX_MESSAGES), updated = now())
        all.remove(next.key.id)
        all[next.key.id] = next
        while (all.size > MAX_CONVERSATIONS) all.remove(all.values.minBy { it.updated }.key.id)
        persist(all)
        return next
    }

    /** Written at once, in the caller's thread: a push or a receiver may be the process's last act. */
    private fun persist(all: Map<String, Conversation>) {
        val target = files ?: return
        target.write(FILE, ChatJson.encodeToString(SERIALIZER, all.values.toList()).encodeToByteArray())
    }

    /** Kept when a conversation starts over at [first]: what came after it (a newer message, your reply to it). */
    private fun ConversationMessage.after(first: ConversationMessage): Boolean =
        if (self) ts > first.ts else id != null && first.id != null && id > first.id

    companion object {
        const val MAX_MESSAGES = 10

        /** [forgetRead] leaves a conversation that changed this recently. */
        const val READ_GRACE_MS = 30_000L
        const val MAX_CONVERSATIONS = 30
        const val SELF = "self"
        private const val FILE = "conversations.json"
        private val SERIALIZER = ListSerializer(Conversation.serializer())
    }
}
