package cx.deco.android.features.notifications

import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import kotlinx.serialization.Serializable

/**
 * One system notification to show: what the server would have pushed
 * (src/book.ts `notify`: a DM, a mention, someone waiting on your answer,
 * your agent asking), found by comparing two looks at /api/me + /api/inbox.
 */
data class Notice(
    val kind: Kind,
    val roomId: String,
    /** Who wrote (a name or an email); null for your agent. */
    val who: String?,
    /** The room's title; null in a DM. */
    val room: String?,
    val text: String,
    val thread: String? = null,
    val messageId: Long? = null,
) {
    enum class Kind { Dm, Mention, Ask, Agent, Review }

    /** One notification per room, replaced by the next (the web's tag `vb-<room>`). */
    val tag: String get() = "vb-$roomId"
}

/** What was there at the last look: waits and mentions by key, each DM's last human message. */
@Serializable
data class Seen(
    val waits: Set<String> = emptySet(),
    val mentions: Set<String> = emptySet(),
    val dms: Map<String, Long> = emptyMap(),
) {
    fun encode(): String = ChatJson.encodeToString(serializer(), this)

    companion object {
        fun decode(raw: String): Seen? = runCatching { ChatJson.decodeFromString(serializer(), raw) }.getOrNull()

        fun of(me: Me, inbox: Inbox?): Seen = Seen(
            waits = me.waits.map { it.id }.toSet() + inbox?.waits.orEmpty().map { it.id },
            mentions = inbox?.mentions.orEmpty().map { "${it.bookId}:${it.ref}" }.toSet(),
            dms = me.books.filter { it.isDM }.associate { it.id to it.lastHumanId },
        )
    }
}

object Notices {
    /** At most this many notifications from one look; more would be noise (they fold per room anyway). */
    const val MAX = 6

    /**
     * What is new since [before]. Nothing on the first look (null): it only
     * sets the baseline, so turning notifications on never floods the tray.
     */
    fun new(before: Seen?, me: Me, inbox: Inbox?): List<Notice> {
        if (before == null) return emptyList()
        val out = mutableListOf<Notice>()
        val waits = (me.waits + inbox?.waits.orEmpty()).distinctBy { it.id }
        for (wait in waits.sortedBy { it.ts }) {
            if (wait.id in before.waits) continue
            out += notice(wait) ?: continue
        }
        for (m in inbox?.mentions.orEmpty().sortedBy { it.ts }) {
            if ("${m.bookId}:${m.ref}" in before.mentions) continue
            out += Notice(
                Notice.Kind.Mention, m.bookId, m.authorName ?: m.author, m.room, m.text.orEmpty(),
                thread = m.thread, messageId = m.msgId,
            )
        }
        for (book in me.books) {
            if (!book.isDM || book.lastHumanId <= book.readId) continue
            if (book.lastHumanId <= (before.dms[book.id] ?: 0)) continue
            // Your own message (another device), or your self-DM.
            if (book.lastBy == me.email || book.peerName == null && book.lastBy == null) continue
            out += Notice(
                Notice.Kind.Dm, book.id, book.peerName ?: book.lastByName ?: book.lastBy, null, book.lastText.orEmpty(),
                messageId = book.lastHumanId,
            )
        }
        // One per room: the newest says the most; then keep the last few.
        return out.reversed().distinctBy { it.roomId }.take(MAX).reversed()
    }

    /** A wait's ref: m<msg> an ask, r<msg> an answer to yours, a/b<msg> your agent, t<task> a review, e<epic> your thread. */
    private fun notice(wait: Me.Wait): Notice? {
        val kind = when (wait.ref.firstOrNull()) {
            'm', 'r' -> Notice.Kind.Ask
            'a', 'b' -> Notice.Kind.Agent
            't' -> Notice.Kind.Review
            else -> return null // e<epic>: a thread of yours, not news.
        }
        val msg = if (kind == Notice.Kind.Review) null else wait.ref.drop(1).toLongOrNull()
        return Notice(
            kind, wait.bookId,
            who = if (kind == Notice.Kind.Agent) null else wait.authorName ?: wait.author?.takeIf { it.isNotEmpty() },
            room = wait.room,
            text = wait.text ?: wait.topic.orEmpty(),
            thread = wait.thread?.takeIf { it.isNotEmpty() },
            messageId = msg,
        )
    }
}

/** Where a notification's tap goes: a room, its thread, its message (the Room route). */
data class RoomLink(val roomId: String, val thread: String? = null, val messageId: Long? = null) {
    val threadOrNull: String? get() = thread?.takeIf { it != MAIN_THREAD && it.isNotEmpty() }
}
