package cx.deco.android.features.home

import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.core.ui.StateBadge

/**
 * The phone home's Threads tab (web ThreadInbox + threadInbox.ts `followedThreadRows`, decocms/chat #1493): one row per
 * thread that is for you across your rooms, unread first, then newest (`conversationOrder`). Pure, so the list can be
 * tested. iOS: `HomeModel.forYouRows` + `InboxList.swift`.
 */
object ThreadInbox {
    /** The web's page (INBOX_PAGE) and the server's most. */
    const val PAGE = 10
    const val PAGE_MAX = 50

    data class Row(
        val item: InboxThread,
        /** Unread for you (the room's count for the thread, /api/me `counts`): bold, with the red number. */
        val unread: Boolean,
        val badge: StateBadge.Mark?,
    ) {
        val key: String get() = item.key
    }

    /** What asks something of you (web threadInbox.ts `waitAsk`): your agent (a, b), a person (m), a review (t), a broadcast (c). */
    private fun asks(wait: Me.Wait) = wait.ref.firstOrNull() in ASK_REFS

    private val ASK_REFS = setOf('a', 'b', 'm', 't', 'c')

    private fun Me.Wait.key() = "$bookId/${thread ?: MAIN_THREAD}"

    /**
     * The rows (web `followedThreadRows`): your Inbox room's own threads, the ones you dismissed and the done ones are
     * left out ([done]: marked done here a moment ago, before the next read has it). A thread whose ask is not on a
     * page yet is a row of its own, from its wait, so everything that waits on you is in the list from the start
     * (web `threadInboxRows`). Never main: main and DMs are the other tabs'.
     */
    fun rows(threads: List<InboxThread>, me: Me?, done: Set<String> = emptySet()): List<Row> {
        val waits = me?.waits.orEmpty()
        val dismissed = waits.filter { it.threadDismissed == 1 }.mapTo(HashSet()) { it.key() }
        val byThread = waits.groupBy { it.key() }
        val level = me?.notificationLevel ?: "mentions"
        fun row(item: InboxThread): Row {
            val count = me?.counts?.get(item.bookId)?.get(item.thread) ?: 0
            val refs = byThread[item.key].orEmpty().map { it.ref }
            return Row(item, count > 0, StateBadge.of(refs, count, level))
        }
        val seen = HashSet<String>()
        val out = ArrayList<Row>()
        for (item in threads) {
            if (isSmartInboxId(item.bookId) || item.key in dismissed || item.key in done) continue
            if (item.done || item.status == "done" || !seen.add(item.key)) continue
            out += row(item)
        }
        for ((key, list) in byThread) {
            if (key in seen || key in dismissed || key in done) continue
            val asking = list.filter(::asks)
            val first = asking.firstOrNull() ?: continue
            val thread = first.thread ?: MAIN_THREAD
            if (thread == MAIN_THREAD || isSmartInboxId(first.bookId)) continue
            val said = asking.firstOrNull { it.ref.startsWith("m") }
            out += row(
                InboxThread(
                    bookId = first.bookId,
                    room = first.room.orEmpty(),
                    thread = thread,
                    title = asking.firstNotNullOfOrNull { it.topic }.orEmpty(),
                    why = listOf("need"),
                    last = said?.let {
                        InboxThread.Last(
                            id = it.ref.drop(1).toLongOrNull() ?: 0,
                            author = it.author.orEmpty(),
                            authorName = it.authorName,
                            text = it.text.orEmpty(),
                        )
                    },
                    ts = asking.maxOf { it.ts },
                ),
            )
        }
        return out.sortedWith(order)
    }

    /** web conversationOrder: unread first, then the newest. */
    val order: Comparator<Row> = conversationOrder({ it.unread }, { it.item.ts })

    /** A page after the ones already read: each thread once (the newer copy wins), the newest first. */
    fun joined(shown: List<InboxThread>, page: List<InboxThread>): List<InboxThread> {
        val byKey = LinkedHashMap<String, InboxThread>()
        for (t in shown + page) {
            if (isSmartInboxId(t.bookId)) continue
            val had = byKey[t.key]
            if (had == null || t.ts >= had.ts) byKey[t.key] = t
        }
        return byKey.values.sortedByDescending { it.ts }
    }

    /** The first read asks for as many as the list already shows, so a refresh does not shrink it. */
    fun firstPageSize(shown: Int): Int = shown.coerceIn(PAGE, PAGE_MAX)
}
