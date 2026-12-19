package cx.deco.android.features.chat

import cx.deco.android.core.LocalCache
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.SocketException
import java.util.concurrent.Executors
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * chat.optimistic-send, the pure half (web composer/outbox.ts): your sends the room has not echoed yet, and how they
 * join the thread's rows. A row of the outbox is a message of yours with a negative id (never a room id), carrying its
 * client id; the room's copy (the same client id) takes its place.
 */
object Outbox {
    /** At most this many unsent messages are kept: a longer outbox drops its oldest (web MAX_OUTBOX). */
    const val MAX = 50

    @Serializable
    data class Item(
        /** The send's client id: the same on each retry. */
        val clientId: String,
        val thread: String,
        val text: String,
        val replyTo: Long?,
        /** Already uploaded: the row shows them as the room's copy will. */
        val files: List<Attachment>,
        /** Milliseconds: its time in the chat until the room's copy replaces it. */
        val ts: Double,
        /** The room did not confirm it (no answer, or offline): Tentar de novo / Apagar. */
        val failed: Boolean = false,
    )

    fun add(outbox: List<Item>, item: Item): List<Item> = (outbox + item).takeLast(MAX)

    fun replace(outbox: List<Item>, item: Item): List<Item> =
        if (outbox.none { it.clientId == item.clientId }) outbox else outbox.map { if (it.clientId == item.clientId) item else it }

    /**
     * A failed send stays to send again when its answer was lost (it may have run, and the same client id makes a
     * resend safe: no answer, or the socket dropped first) or when it never left (offline). A refusal is not retried (web outbox.ts `retryable`).
     */
    fun retryable(error: Throwable): Boolean =
        error is SocketException.Unconfirmed || error is SocketException.Offline || (error is SocketException.Refused && error.lost)

    /** The row of an unsent message: yours, with a negative id. */
    fun message(item: Item, me: String, index: Int) = Message(
        id = -(index + 1).toLong(),
        thread = item.thread,
        author = me,
        ts = item.ts,
        text = item.text,
        replyTo = item.replyTo,
        files = item.files.map { Message.File(it.id, it.name, it.type) },
        clientId = item.clientId,
    )

    /** The thread's rows with its unsent messages at the end, without one the room already has (its client id). */
    fun withOutbox(list: List<Message>, outbox: List<Item>, thread: String, me: String?): List<Message> {
        if (me == null) return list
        val mine = outbox.filter { it.thread == thread }
        if (mine.isEmpty()) return list
        val echoed = list.mapNotNullTo(HashSet()) { m -> m.clientId?.takeIf { m.author == me && m.kind != "agent" } }
        return list + mine.filterNot { it.clientId in echoed }.mapIndexed { i, item -> message(item, me, i) }
    }

    /** Is this row an unsent message of yours? */
    fun isOutgoing(message: Message) = message.id < 0 && message.clientId != null

    /**
     * What comes back from the disk after a restart (web outbox.ts `storageOutbox`): each one "Não enviada", with
     * Tentar de novo / Apagar (it may have landed; the same client id makes the retry safe).
     */
    fun restored(items: List<Item>): List<Item> = items.takeLast(MAX).map { it.copy(failed = true) }

    /** The ones the room has after all (its copy, the same client id): they go. */
    fun unechoed(outbox: List<Item>, echoed: Set<String>): List<Item> =
        if (outbox.none { it.clientId in echoed }) outbox else outbox.filterNot { it.clientId in echoed }
}

/**
 * chat.optimistic-send on disk (web composer/outbox.ts, localStorage `vb:outbox:`): each room's unsent messages in the
 * files dir, as the drafts (Drafts.kt), so closing the app brings them back as "Não enviada". At most [Outbox.MAX] per
 * room; the app [install]s a store and [clear]s it on sign-out, so they are the account's; without one (tests) nothing
 * is kept.
 */
object OutboxStore {
    private const val FILE = "outbox.json"
    private val serializer = MapSerializer(String.serializer(), ListSerializer(Outbox.Item.serializer()))
    private val lock = Any()
    private var store: LocalCache? = null
    private var rooms: MutableMap<String, List<Outbox.Item>>? = null
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "outbox").apply { isDaemon = true } }

    fun install(store: LocalCache) = synchronized(lock) {
        this.store = store
        rooms = null
    }

    private fun loaded(): MutableMap<String, List<Outbox.Item>> = rooms ?: run {
        val bytes = store?.read(FILE)
        val read = bytes?.let { runCatching { ChatJson.decodeFromString(serializer, it.decodeToString()) }.getOrNull() }
        (read?.toMutableMap() ?: mutableMapOf()).also { rooms = it }
    }

    /** A room's unsent messages, as a restart brings them back. */
    fun of(room: String): List<Outbox.Item> = synchronized(lock) { Outbox.restored(loaded()[room].orEmpty()) }

    /** Saves a room's outbox as it is now. */
    fun save(room: String, items: List<Outbox.Item>) {
        val target = store ?: return
        val snapshot = synchronized(lock) {
            val all = loaded()
            val kept = items.takeLast(Outbox.MAX)
            if (all[room].orEmpty() == kept) return
            if (kept.isEmpty()) all.remove(room) else all[room] = kept
            all.toMap()
        }
        val bytes = ChatJson.encodeToString(serializer, snapshot).encodeToByteArray()
        executor.execute { target.write(FILE, bytes) }
    }

    /** Forgets every unsent message (sign-out). */
    fun clear() {
        synchronized(lock) { rooms = mutableMapOf() }
        val target = store ?: return
        executor.execute { target.clear() }
    }
}
