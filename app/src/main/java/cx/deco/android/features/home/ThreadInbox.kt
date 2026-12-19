package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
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
        /** The most urgent thing that waits on you there (web `inboxAsk`), or null: you only follow it. */
        val ask: Ask? = null,
        /**
         * A thread wait of yours that asks you to close it (web `urgentThreadWait`: ready to close, or stalled): web's
         * lowest ask ("close"/"stale"), which has no message.
         */
        val closeAsk: Boolean = false,
    ) {
        val key: String get() = item.key

        /** The message a tap opens at (web `inboxTarget`): the one that asks you; null opens the thread as it is. */
        val target: Long? get() = ask?.messageId

        /**
         * What you had seen when you said "Não tenho interesse" (web `inboxDismissSeenId`): the ask's message, else
         * the last line. A newer message than this brings the thread back (the server refuses with "thread changed").
         */
        val seenId: Long get() = when {
            ask != null -> ask.messageId ?: 0L
            closeAsk -> 0L
            else -> item.last?.id ?: 0L
        }
    }

    /** An ask (web threadInbox.ts `InboxAsk`): how urgent ([high]: your agent waits) and the message to open. */
    data class Ask(val ref: String, val high: Boolean, val ts: Double, val messageId: Long?)

    /** What asks something of you (web threadInbox.ts `waitAsk`): your agent (a, b), a person (m), a review (t), a broadcast (c). */
    private fun asks(wait: Me.Wait) = wait.ref.firstOrNull() in ASK_REFS

    private val ASK_REFS = setOf('a', 'b', 'm', 't', 'c')

    private val MESSAGE_REF = Regex("^[mab](\\d+)$")

    private val THREAD_WAIT = Regex("^(todo|doing|review)\\|\\d+/\\d+$")

    /**
     * Your open thread's wait (`e` ref, shared/threadWait.ts) that asks you to act (web `urgentThreadWait`): all its
     * tasks done ("review", ready to close) or @vibe called you because it stood still (author "ai", stalled).
     */
    fun urgentThreadWait(wait: Me.Wait): Boolean {
        if (!wait.ref.startsWith("e")) return false
        val status = THREAD_WAIT.find(wait.text.orEmpty())?.groupValues?.get(1) ?: return false
        return status == "review" || wait.author == "ai"
    }

    /** The most urgent ask among a thread's waits, then the newest (web `inboxAsk`); null: none. */
    fun ask(waits: List<Me.Wait>): Ask? = waits.filter(::asks)
        .map { Ask(it.ref, it.ref[0] == 'a' || it.ref[0] == 'b', it.ts, MESSAGE_REF.find(it.ref)?.groupValues?.get(1)?.toLongOrNull()) }
        .sortedWith(compareByDescending<Ask> { it.high }.thenByDescending { it.ts })
        .firstOrNull()

    private fun Me.Wait.key() = "$bookId/${thread ?: MAIN_THREAD}"

    /**
     * The rows (web `followedThreadRows`): your Inbox room's own threads, the ones you dismissed and the done ones are
     * left out ([done]: marked done here a moment ago, before the next read has it). A thread whose ask is not on a
     * page yet is a row of its own, from its wait, so everything that waits on you is in the list from the start
     * (web `threadInboxRows`). Never main: main and DMs are the other tabs'. [dismissed]: "Não tenho interesse" said
     * here, before /api/me has it (web `dismissals`).
     */
    fun rows(threads: List<InboxThread>, me: Me?, done: Set<String> = emptySet(), dismissed: Set<String> = emptySet()): List<Row> {
        val waits = me?.waits.orEmpty()
        val gone = waits.filter { it.threadDismissed == 1 }.mapTo(HashSet()) { it.key() } + dismissed + done
        val byThread = waits.groupBy { it.key() }
        val level = me?.notificationLevel ?: "mentions"
        fun row(item: InboxThread): Row {
            val count = me?.counts?.get(item.bookId)?.get(item.thread) ?: 0
            val here = byThread[item.key].orEmpty()
            return Row(item, count > 0, StateBadge.of(here.map { it.ref }, count, level), ask(here), here.any(::urgentThreadWait))
        }
        val seen = HashSet<String>()
        val out = ArrayList<Row>()
        for (item in threads) {
            if (isSmartInboxId(item.bookId) || item.key in gone) continue
            if (item.done || item.status == "done" || !seen.add(item.key)) continue
            out += row(item)
        }
        for ((key, list) in byThread) {
            if (key in seen || key in gone) continue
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

    /** A line of a list of threads that has DMs and groups among them (web ThreadInbox `lines`). */
    sealed interface Line {
        val key: String
        val unread: Boolean
        val at: Double

        data class Thread(val row: Row) : Line {
            override val key get() = "thread:" + row.key
            override val unread get() = row.unread
            override val at get() = row.item.ts
        }

        data class Conversation(val book: Book) : Line {
            override val key get() = "dm:" + book.id
            override val unread get() = book.unread != Book.Unread.None
            override val at get() = book.updatedAt
        }
    }

    /** The threads and the conversations in one list, web conversationOrder: unread first, then the newest. */
    fun lines(rows: List<Row>, conversations: List<Book>): List<Line> =
        if (conversations.isEmpty()) rows.map(Line::Thread)
        else (rows.map(Line::Thread) + conversations.map(Line::Conversation))
            .sortedWith(conversationOrder({ it.unread }, { it.at }))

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
