package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.ReviewAsk
import cx.deco.android.core.chat.ThreadBold
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.core.ui.StateBadge

/**
 * The phone home's Threads tab (web ThreadInbox + threadInbox.ts `followedThreadRows`, decocms/chat #1493): one row per
 * thread that is for you across your rooms, newest first, unread or not (`conversationOrder`). Pure, so the list can be
 * tested. iOS: `HomeModel.forYouRows` + `InboxList.swift`.
 */
object ThreadInbox {
    /** The web's page (INBOX_PAGE) and the server's most. */
    const val PAGE = 10
    const val PAGE_MAX = 50

    data class Row(
        val item: InboxThread,
        /** Bold: new since you read it, or a red number ([ThreadBold], as every list of threads). */
        val unread: Boolean,
        val badge: StateBadge.Mark?,
        /** Its red number (web `row.badge?.count`), for the Não lidas pill ([facts]). */
        val red: Int = 0,
        /**
         * The most urgent thing that waits on you there (web `inboxAsk`), a thread wait that asks you to close it
         * included ([Kind.Close]/[Kind.Stale], no message), or null: you only follow it.
         */
        val ask: Ask? = null,
    ) {
        val key: String get() = item.key

        /**
         * What you had seen when you said "Não tenho interesse" (web `inboxDismissSeenId`): the ask's message, else
         * the last line. A newer message than this brings the thread back (the server refuses with "thread changed").
         * A review's message is the agent's ask, not what you had seen: 0 (web `dismissSeenId`, decocms/chat#1660).
         */
        val seenId: Long get() = if (ask != null) (if (ask.kind == Kind.Review) 0L else ask.messageId ?: 0L) else item.last?.id ?: 0L

        /**
         * Where the row opens (web `inboxTarget`): the thread, by the one open rule (at what you last read), never at
         * the message that asks you; a task of yours in review opens at the agent's message that asks for the ok, lit
         * (decocms/chat#1660). Null: the thread as usual.
         */
        val openAt: Long? get() = ask?.takeIf { it.kind == Kind.Review }?.messageId
    }

    /** What an ask is (web threadInbox.ts `InboxAskKind`), most urgent first. */
    enum class Kind { Blocked, Question, Ask, Review, Broadcast, Close, Stale }

    /**
     * An ask (web threadInbox.ts `InboxAsk`): what kind, how urgent ([priority] 0 high: your agent waits; 1 medium: a
     * person, a review, a broadcast; 2 low: close or stalled), who asks ([person]), what is
     * asked ([text], flattened, none for a thread wait or a broadcast), the message to open, and how many more asks
     * the thread has ([more]).
     */
    data class Ask(
        val ref: String,
        val kind: Kind,
        val ts: Double,
        val messageId: Long?,
        /** The wait it was read from. */
        val wait: Me.Wait? = null,
        /** A person asks ([wait]'s author): a person's ask or broadcast, not an agent's. */
        val person: Boolean = false,
        val text: String = "",
        val more: Int = 0,
    ) {
        val priority: Int get() = when (kind) {
            Kind.Blocked, Kind.Question -> 0
            Kind.Ask, Kind.Review, Kind.Broadcast -> 1
            Kind.Close, Kind.Stale -> 2
        }
        val high: Boolean get() = priority == 0
    }

    private val MESSAGE_REF = Regex("^[mab](\\d+)$")

    private val THREAD_WAIT = Regex("^(todo|doing|review)\\|\\d+/\\d+$")

    /** An agent's opener before its question ("⏸ Seu agent espera você no terminal: …"): the row says it already. */
    private val AGENT_OPENER = Regex("^(?:Seu|Your) (?:agent|Claude)[^:]{0,60}:\\s*")

    /**
     * Your open thread's wait (`e` ref, shared/threadWait.ts) that asks you to act (web `urgentThreadWait`): all its
     * tasks done ("review", ready to close) or @vibe called you because it stood still (author "ai", stalled).
     */
    fun urgentThreadWait(wait: Me.Wait): Boolean {
        if (!wait.ref.startsWith("e")) return false
        val status = THREAD_WAIT.find(wait.text.orEmpty())?.groupValues?.get(1) ?: return false
        return status == "review" || wait.author == "ai"
    }

    /** One wait as an ask, or null when it asks nothing of you (web `waitAsk`: `u` unread only; `e` not urgent). */
    fun waitAsk(wait: Me.Wait): Ask? {
        val kind = when (wait.ref.firstOrNull()) {
            'b' -> Kind.Blocked
            'a' -> Kind.Question
            'm' -> Kind.Ask
            't' -> Kind.Review
            'c' -> Kind.Broadcast
            else -> if (urgentThreadWait(wait)) (if (wait.author == "ai") Kind.Stale else Kind.Close) else null
        } ?: return null
        val person = (kind == Kind.Ask || kind == Kind.Broadcast) && !wait.author.isNullOrEmpty() && wait.author != "ai"
        val text = if (kind == Kind.Close || kind == Kind.Stale || kind == Kind.Broadcast) "" else
            wait.text.orEmpty().replace(Regex("\\s+"), " ").trim().replace(AGENT_OPENER, "")
        return Ask(
            wait.ref, kind, wait.ts,
            // A task in review goes to the agent's message that asks for the ok (its about.msg, decocms/chat#1660).
            MESSAGE_REF.find(wait.ref)?.groupValues?.get(1)?.toLongOrNull()
                ?: if (kind == Kind.Review) ReviewAsk.of(wait.about).msg?.takeIf { it > 0 } else null,
            wait = wait,
            person = person,
            text = text,
        )
    }

    /** The most urgent ask among a thread's waits, then the newest, with how many more there are (web `inboxAsk`). */
    fun ask(waits: List<Me.Wait>): Ask? {
        val asks = waits.mapNotNull(::waitAsk).sortedWith(compareBy<Ask> { it.priority }.thenByDescending { it.ts })
        return asks.firstOrNull()?.copy(more = asks.size - 1)
    }

    /** What asks something of you, for a row of its own (web `threadInboxRows`: `waitAsk` not null). */
    private fun asks(wait: Me.Wait) = waitAsk(wait) != null

    private fun Me.Wait.key() = "$bookId/${thread ?: MAIN_THREAD}"

    /**
     * The rows (web `followedThreadRows`): your Inbox room's own threads, the ones you dismissed and the done ones are
     * left out ([done]: marked done here a moment ago, before the next read has it). A thread whose ask is not on a
     * page yet is a row of its own, from its wait, so everything that waits on you is in the list from the start
     * (web `threadInboxRows`). Never main: main and DMs are the other tabs'. [dismissed]: "Não tenho interesse" said
     * here, before /api/me has it (web `dismissals`). [reads]: threads read here, "room/thread" → the newest id read
     * (MeRepository.reads), over the page's `read_id` until it catches up (web intents.ts `read`).
     */
    fun rows(
        threads: List<InboxThread>,
        me: Me?,
        done: Set<String> = emptySet(),
        dismissed: Set<String> = emptySet(),
        reads: Map<String, Long> = emptyMap(),
    ): List<Row> {
        val waits = me?.waits.orEmpty()
        val gone = waits.filter { it.threadDismissed == 1 }.mapTo(HashSet()) { it.key() } + dismissed + done
        val byThread = waits.groupBy { it.key() }
        val level = me?.notificationLevel ?: "mentions"
        fun row(item: InboxThread): Row {
            val count = me?.threadCount(item.bookId, item.thread) ?: 0
            val here = byThread[item.key].orEmpty()
            val readId = maxOf(item.readPoint(me?.email), reads[item.key] ?: 0L)
            val bold = ThreadBold.bold(count, item.last?.id ?: 0L, readId)
            return Row(item, bold, StateBadge.of(here.map { it.ref }, count, level), red = count, ask = ask(here))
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

    /** web conversationOrder: the newest first, unread or not (decocms/chat#1523). */
    val order: Comparator<Row> = conversationOrder { it.item.ts }

    /** A line of a list of threads that has DMs and groups among them (web ThreadInbox `lines`). */
    sealed interface Line {
        val key: String
        val unread: Boolean
        val at: Double
        /** Its red number, for the Não lidas pill ([facts]). */
        val red: Int

        data class Thread(val row: Row) : Line {
            override val key get() = "thread:" + row.key
            override val unread get() = row.unread
            override val at get() = row.item.ts
            override val red get() = row.red
        }

        /** A DM or group with its red number (web InboxNav `red`: the room's, [Me.waitCount]). */
        data class Conversation(val book: Book, override val red: Int = 0) : Line {
            override val key get() = "dm:" + book.id
            override val unread get() = book.unread != Book.Unread.None
            override val at get() = book.updatedAt
        }
    }

    /**
     * The threads and the conversations in one list (web ThreadInbox `lines`), newest first (conversationOrder,
     * decocms/chat#1523, #1556); bold and the red number play no part: Não lidas filters them instead ([ListPills]).
     */
    fun lines(rows: List<Row>, conversations: List<Book>, me: Me? = null): List<Line> =
        (rows.map(Line::Thread) + conversations.map { Line.Conversation(it, me?.waitCount(it.id) ?: 0) })
            .sortedWith(conversationOrder { it.at })

    /**
     * A line's facts for the list's pills ([ListPills], web threadInbox.ts `threadFacts` and list-pills
     * `conversationFacts`): a thread is unread when bold or with a red number, waits on you when it asks you something,
     * and is open when not done; a DM or group is unread when bold or red, waits on you when red, and is never open.
     */
    fun facts(line: Line): ListRowFacts = when (line) {
        is Line.Thread -> ListRowFacts(
            at = line.at,
            unread = line.row.unread || line.red > 0,
            waitsOnYou = line.row.ask != null,
            open = !line.row.item.done,
        )
        is Line.Conversation -> ListPills.conversationFacts(line.at, line.red, line.unread)
    }

    /** The line open beside the list and the place it had when it opened (web threadInbox.ts `OpenPlace`). */
    data class OpenPlace(val key: String, val index: Int)

    /**
     * web `openPlace` (decocms/chat#1545): the open line keeps the place it was drawn at when it opened, until another
     * one opens (as the room's list, PhoneThreads `heldPlace`): a new message in it would move it to the top while you
     * read it. [drawn] is the list's order as last drawn (key → index). Nothing open, or a line not
     * drawn yet: none.
     */
    fun openPlace(held: OpenPlace?, open: String?, drawn: Map<String, Int>): OpenPlace? {
        if (open == null) return null
        if (held?.key == open) return held
        return drawn[open]?.let { OpenPlace(open, it) }
    }

    /** web `keepOpen`: the lines with the open one at its held place ([openPlace]). */
    fun <T : Line> keepOpen(lines: List<T>, held: OpenPlace?): List<T> {
        val line = held?.let { h -> lines.firstOrNull { it.key == h.key } } ?: return lines
        val out = lines.filter { it.key != held.key }.toMutableList()
        out.add(minOf(held.index, out.size), line)
        return out
    }

    /**
     * The order drawn last, kept while a page is on its way (web ThreadInbox `holding`, decocms/chat#1516): the lines
     * in [held] (key → place drawn) keep their order among themselves; a line that was not drawn goes to its sorted
     * place. The list moves once, when the page comes.
     */
    fun hold(sorted: List<Line>, held: Map<String, Int>): List<Line> {
        val kept = sorted.filter { it.key in held }.sortedBy { held.getValue(it.key) }
        var next = 0
        return sorted.map { if (it.key in held) kept[next++] else it }
    }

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
