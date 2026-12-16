package cx.deco.android.features.notifications

import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import kotlinx.serialization.Serializable

/**
 * One system notification to show: what the server would have pushed
 * (src/book.ts `notify`, shared/threadForYou.ts `unreadWaitTargets`: a DM, a
 * mention, @room, a reply to your message, a reminder, your agent asking),
 * found by comparing two looks at /api/me + /api/inbox. Taking part in a
 * thread or someone waiting on your answer without naming you is no notice
 * (decocms/chat#1325).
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
    /** Message: a conversation that became unread for you (a `u` wait: the server's push), or an answer to yours (r). */
    enum class Kind { Dm, Mention, Message, Agent }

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
        val dms = me.books.filter { it.isDM }.mapTo(HashSet()) { it.id }
        for (wait in waits.sortedBy { it.ts }) {
            if (wait.id in before.waits) continue
            out += notice(wait, wait.bookId in dms) ?: continue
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

    /**
     * A wait's ref: u<thread> the conversation became unread for you, r<msg> an answer to yours, a/b<msg> your agent
     * asks. The server writes a `u` wait exactly where it pushes: a mention (your own agent's too), @room, a reply to
     * your message, a person's DM line, a reminder. Not news: m<msg> (someone waits on your answer: the server pushes
     * no ask), t<task> (a review), e<epic> (your thread), a `u` wait with no author (a task in review, or your agent's
     * ask, told by its a/b wait) and a DM's `u` wait (the DM's own notice says it).
     */
    private fun notice(wait: Me.Wait, dm: Boolean): Notice? {
        val kind = when (wait.ref.firstOrNull()) {
            'u' -> if (dm || wait.author.isNullOrEmpty()) return null else Notice.Kind.Message
            'r' -> Notice.Kind.Message
            'a', 'b' -> Notice.Kind.Agent
            else -> return null
        }
        val msg = if (wait.ref.startsWith("u")) null else wait.ref.drop(1).toLongOrNull()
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
