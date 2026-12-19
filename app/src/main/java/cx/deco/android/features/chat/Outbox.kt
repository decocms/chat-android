package cx.deco.android.features.chat

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.SocketException

/**
 * chat.optimistic-send, the pure half (web composer/outbox.ts): your sends the room has not echoed yet, and how they
 * join the thread's rows. A row of the outbox is a message of yours with a negative id (never a room id), carrying its
 * client id; the room's copy (the same client id) takes its place.
 */
object Outbox {
    /** At most this many unsent messages are kept: a longer outbox drops its oldest (web MAX_OUTBOX). */
    const val MAX = 50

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
}
