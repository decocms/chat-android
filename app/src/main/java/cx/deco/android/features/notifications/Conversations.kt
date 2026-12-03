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
    /** The server sent structured pushes for it: "Marcar como lida" can read this thread alone. */
    val structured: Boolean = false,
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
 * first. Cleared when the conversation is read (the car or the phone's "Marcar como lida"),
 * when its thread opens on screen, and on sign-out. Without [files] (tests) it lives in memory.
 */
class ConversationStore(private val files: LocalCache? = null, private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var loaded: MutableMap<String, Conversation>? = null

    private fun all(): MutableMap<String, Conversation> = loaded ?: run {
        val bytes = files?.read(FILE)?.takeIf { it.isNotEmpty() }
        val read = bytes?.let { runCatching { ChatJson.decodeFromString(SERIALIZER, it.decodeToString()) }.getOrNull() }
        read.orEmpty().associateByTo(LinkedHashMap()) { it.key.id }.also { loaded = it }
    }

    fun get(key: ConversationKey): Conversation? = synchronized(lock) { all()[key.id] }

    fun list(): List<Conversation> = synchronized(lock) { all().values.toList() }

    /** A push for this conversation: its message joins the unread ones (once, by message id). */
    fun add(push: PushMessage): Conversation? {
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
        return update(key) { before ->
            val base = before ?: Conversation(key.room, key.thread)
            val known = message.id != null && base.messages.any { it.id == message.id }
            base.copy(
                roomTitle = push.roomTitle ?: base.roomTitle,
                threadTitle = push.threadTitle ?: base.threadTitle,
                dm = push.dm,
                structured = base.structured || push.structured,
                messages = if (known) base.messages else base.messages + message,
            )
        }
    }

    /** Your reply from the car went out: it shows under the messages it answers. */
    fun addSelf(key: ConversationKey, text: String, clientId: String): Conversation? = update(key) { before ->
        val base = before ?: Conversation(key.room, key.thread)
        if (base.messages.any { it.clientId == clientId }) base
        else base.copy(messages = base.messages + ConversationMessage(author = SELF, name = SELF, text = text, ts = now(), self = true, clientId = clientId))
    }

    /** Read or opened: forget it, and say what it was (for the read's thread and upTo). */
    fun remove(key: ConversationKey): Conversation? = synchronized(lock) {
        val all = all()
        val gone = all.remove(key.id) ?: return null
        persist(all)
        gone
    }

    /** Signed out. */
    fun clear() = synchronized(lock) {
        loaded = LinkedHashMap()
        files?.delete(FILE)
        Unit
    }

    private fun update(key: ConversationKey, change: (Conversation?) -> Conversation): Conversation = synchronized(lock) {
        val all = all()
        val next = change(all[key.id]).let { it.copy(messages = it.messages.sortedBy { m -> m.ts }.takeLast(MAX_MESSAGES), updated = now()) }
        all.remove(key.id)
        all[key.id] = next
        while (all.size > MAX_CONVERSATIONS) all.remove(all.values.minBy { it.updated }.key.id)
        persist(all)
        next
    }

    /** Written at once, in the caller's thread: a push or a receiver may be the process's last act. */
    private fun persist(all: Map<String, Conversation>) {
        val target = files ?: return
        target.write(FILE, ChatJson.encodeToString(SERIALIZER, all.values.toList()).encodeToByteArray())
    }

    companion object {
        const val MAX_MESSAGES = 10
        const val MAX_CONVERSATIONS = 30
        const val SELF = "self"
        private const val FILE = "conversations.json"
        private val SERIALIZER = ListSerializer(Conversation.serializer())
    }
}
