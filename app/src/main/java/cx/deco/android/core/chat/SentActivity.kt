package cx.deco.android.core.chat

/**
 * inbox.send-to-top (web home/personal.ts `sent` / `bump`, application/threadInbox.ts `activity`): a message you send
 * moves its conversation to the top of the read rows at once (the unread stay above), before /api/me or the Inbox's
 * next read has it. Pure (JVM-testable); [MeRepository] keeps the map, by "room/thread", for [ACTIVITY_MS].
 */
object SentActivity {
    /** How long a send keeps its place without the server's copy (web ACTIVITY_MS). */
    const val ACTIVITY_MS = 30_000L

    fun key(room: String, thread: String) = "$room/$thread"

    /**
     * The map after a send in (room, thread): newer than every room drawn and every earlier send, so it goes to the top
     * even when this device's clock is behind the server's.
     */
    fun bump(activity: Map<String, Double>, books: List<Book>, room: String, thread: String, now: Double): Map<String, Double> {
        val at = maxOf(now, (books.maxOfOrNull { it.updatedAt } ?: 0.0) + 1, (activity.values.maxOrNull() ?: 0.0) + 1)
        return activity + (key(room, thread) to at)
    }

    /** The rooms as drawn: a room you just sent in is at least as new as that send. Max: a read without it cannot move it back down. */
    fun books(books: List<Book>, activity: Map<String, Double>): List<Book> {
        if (activity.isEmpty()) return books
        val newest = HashMap<String, Double>()
        for ((key, at) in activity) {
            val room = key.substringBefore('/')
            newest[room] = maxOf(newest[room] ?: 0.0, at)
        }
        return books.map { b -> newest[b.id]?.takeIf { it > b.updatedAt }?.let { b.copy(updatedAt = it) } ?: b }
    }

    /** The Inbox's threads: the one you just sent in sorts (and reads, "agora") as that new. */
    fun threads(threads: List<InboxThread>, activity: Map<String, Double>): List<InboxThread> {
        if (activity.isEmpty()) return threads
        return threads.map { t -> activity[key(t.bookId, t.thread)]?.takeIf { it > t.ts }?.let { t.copy(ts = it) } ?: t }
    }
}
