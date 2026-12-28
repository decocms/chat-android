package cx.deco.android.core.chat

/**
 * inbox.send-to-top (web home/personal.ts `sent` / `bump`, application/threadInbox.ts `activity`): a message you send
 * moves its conversation to the top at once (the newest first, decocms/chat#1523), before /api/me or the Inbox's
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

/**
 * inbox.wait-badges (web home/personal.ts `alerted`, waits/optimistic.ts `arrive`): a /ws-me alert said a conversation
 * became unread for you; its red number shows at once, before the "me" poke, the debounce and /api/me. Pure; [MeRepository]
 * keeps the map ("room/thread" → when it arrived, ms) until a read that started after it.
 */
object Arrived {
    /** How long an alert waits for a "me" poke before it reads /api/me itself (web CONFIRM_MS). */
    const val CONFIRM_MS = 10_000L

    /** [counts] with each arrived conversation counted 1. Null (an older server, no counts): nothing to add to. */
    fun counts(counts: Map<String, Map<String, Int>>?, arrived: Map<String, Long>): Map<String, Map<String, Int>>? {
        if (counts == null || arrived.isEmpty()) return counts
        val out = counts.mapValues { it.value.toMutableMap() }.toMutableMap()
        for (key in arrived.keys) {
            val room = key.substringBefore('/')
            val thread = key.substringAfter('/')
            val threads = out.getOrPut(room) { mutableMapOf() }
            if ((threads[thread] ?: 0) <= 0) threads[thread] = 1
        }
        return out
    }

    /** What a read of /api/me asked at [asked] (ms) leaves: only the alerts that came after it asked. */
    fun after(arrived: Map<String, Long>, asked: Long): Map<String, Long> = arrived.filterValues { it > asked }
}

/**
 * The conversation (room, thread) is read now (web root-room/session.ts `readNow`, waits/optimistic.ts `hideUnread`,
 * decocms/chat#1504): the room's socket reads the thread it opens at and each one picked there, so its number and its
 * news (`u<thread>`) go at once, before /api/me says so, and so do its mentions and asks of you (`m<id>`): the room's
 * thread read takes them (web intents.ts `read`, decocms/chat#1515). Pure; [MeRepository.readNow] applies it until
 * the next read.
 */
object ReadNow {
    fun apply(me: Me, room: String, thread: String): Me {
        if (thread.startsWith("pre:")) return me // a suggestion is no thread
        val threads = me.counts?.get(room)
        val counts = if (threads == null || thread !in threads) me.counts else {
            val left = threads - thread
            if (left.isEmpty()) me.counts - room else me.counts + (room to left)
        }
        val waits = me.waits.filterNot {
            it.bookId == room && (it.ref == "u$thread" || (it.ref.startsWith("m") && (it.thread ?: MAIN_THREAD) == thread))
        }
        return if (counts === me.counts && waits.size == me.waits.size) me else me.copy(counts = counts, waits = waits)
    }
}

/**
 * "Marcar como não lida" (a thread's menu; a room's menu: [MAIN_THREAD]), drawn at once as the server makes it (decocms/chat
 * Book.markThreadUnread, web intents.ts `unread`): the conversation's `u<thread>` wait and its red 1, so it is bold and
 * counted in every list until you open it ([ReadNow] takes them). Pure; [MeRepository.unreadNow] applies it until the
 * next read of /api/me brings the server's.
 */
object UnreadNow {
    fun apply(me: Me, room: String, thread: String, ts: Double = 0.0): Me {
        if (thread.startsWith("pre:")) return me // a suggestion is no thread
        val counts = me.counts?.let { all ->
            val threads = all[room].orEmpty()
            if ((threads[thread] ?: 0) > 0) all else all + (room to (threads + (thread to 1)))
        }
        val ref = "u$thread"
        val waits = if (me.waits.any { it.bookId == room && it.ref == ref }) me.waits else {
            val title = me.books.firstOrNull { it.id == room }?.title
            me.waits + Me.Wait(bookId = room, room = title, ref = ref, thread = thread, ts = ts)
        }
        return if (counts === me.counts && waits === me.waits) me else me.copy(counts = counts, waits = waits)
    }
}
