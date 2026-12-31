package cx.deco.android.features.chat

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.InboxChat
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Receipt
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.account.AgentLive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the timeline draws, top to bottom. iOS: the `ForEach` in
 * `RoomView.timeline` (grouping, Hoje/Ontem, folded reminders, hidden lines).
 */
sealed interface TimelineItem {
    val key: String

    /**
     * [ts]: the first message of the day, for its label. [first]: that message's id. The same date can
     * come back further down: messages are in id order, and their times are not always in order (a room
     * with 18/11 · 19/11 · 18/11 · 19/11), so the key carries the message under it, not only the date.
     */
    data class Day(val date: LocalDate, val ts: Double, val first: Long) : TimelineItem {
        override val key get() = "day-$date-$first"
    }

    /**
     * [grouped]: same author as the line above within 5 min (no face, no name). [runs]: reminder runs folded into it.
     * A send carries its client id, so the room's copy keeps the key of its unsent row (chat.optimistic-send, web
     * outbox.ts rowKey): it takes the row's place without a second pop-in.
     */
    /**
     * [system]: a run of system lines drawn as one centred row (chat.system-lines, web foldMessages `system`); the
     * row is the run's first message, so its key does not change while the run grows. A system line that keeps its
     * own row (a reply, a thread) is a run of one.
     */
    data class Line(val message: Message, val grouped: Boolean, val runs: Int = 1, val system: List<Message>? = null) : TimelineItem {
        override val key get() = message.clientId?.let { "c-${message.author}-$it" } ?: "m-${message.id}"
    }
}

object Timeline {
    private const val GROUP_MS = 5 * 60 * 1000

    /**
     * [started]: the messages that threads came from (an epic's `fromMsg`). [now]: for an ask too old to answer.
     */
    fun build(
        messages: List<Message>,
        me: String?,
        zone: ZoneId = ZoneId.systemDefault(),
        started: Set<Long> = emptySet(),
        now: Double = System.currentTimeMillis().toDouble(),
    ): List<TimelineItem> {
        val standalone = SystemLines.standalone(messages, started)
        val ask = SystemLines.askLines(me, messages, started, now)
        // Your answer to your Claude's question: its line says it, grouped or alone (web composer/asks.ts askAnswer, threadBody).
        val answers = SystemLines.replies(messages).let { replies ->
            messages.filter { ask(it) != null }.mapNotNullTo(HashSet()) { SystemLines.answerOf(it, replies)?.id }
        }
        val shown = messages.filterNot { isHidden(it, me) || it.id in answers }
        val out = mutableListOf<TimelineItem>()
        var i = 0
        var previous: Message? = null
        var previousSystem = false
        while (i < shown.size) {
            val message = shown[i]
            val kind = ask(message)
            val day = date(message, zone)
            if (SystemLines.isSystemLine(message) || kind != null) {
                // chat.system-lines (web foldMessages): system lines in a row on the same day fold into one row; a
                // standalone one (or an ask with its own thread) is a row of one that nothing joins.
                val run = mutableListOf(message)
                if (SystemLines.isSystemLine(message, standalone) || kind == SystemLines.AskLine.Group) {
                    while (i + run.size < shown.size && SystemLines.joins(run.last(), shown[i + run.size], standalone, ask, zone)) run += shown[i + run.size]
                }
                if (previous == null || date(previous, zone) != day) out += TimelineItem.Day(day, message.ts, message.id)
                out += TimelineItem.Line(message, grouped = false, system = run)
                previous = run.last()
                previousSystem = true
                i += run.size
                continue
            }
            var runs = 1
            if (message.tag == "reminder") {
                // chat.notices: a run of the same reminder shows once, "rodou N×".
                while (i + runs < shown.size && shown[i + runs].tag == "reminder" && head(shown[i + runs]) == head(message)) runs++
            }
            if (previous == null || date(previous, zone) != day) out += TimelineItem.Day(day, message.ts, message.id)
            // The web's `continues` (room-shell.phone-layout): same author, same kind, under 5 min, not a reply
            // nor a poll; a new day breaks the run.
            val grouped = previous != null && !previousSystem && date(previous, zone) == day && message.replyTo == null &&
                previous.author == message.author && previous.kind == message.kind &&
                previous.agentName == message.agentName && message.ts - previous.ts < GROUP_MS &&
                previous.poll == null && message.poll == null &&
                !isNotice(previous) && !isNotice(message) &&
                // In your Inbox, chat's official notice and chat's summary are two lines, each with its own mark.
                InboxChat.isNotice(previous) == InboxChat.isNotice(message)
            out += TimelineItem.Line(message, grouped, runs)
            previous = shown[i + runs - 1]
            previousSystem = false
            i += runs
        }
        return out
    }

    fun date(message: Message, zone: ZoneId): LocalDate = Instant.ofEpochMilli(message.ts.toLong()).atZone(zone).toLocalDate()

    private fun head(message: Message) = message.text.substringBefore('\n')

    /** Drawn as one discreet line, not a message (chat.notices, chat.call-lines). */
    fun isNotice(message: Message) = (message.quiet && !message.isBot) || message.tag in setOf("reminder", "issue", "call")

    /** @vibe's routine lines stay out of the chat, as on the web. */
    fun isHidden(message: Message, me: String?): Boolean {
        if (message.author == "ai" && (message.tag == "notice" || message.tag == "done" || message.text.startsWith("↩ Reabri"))) return true
        if (message.tag == "fire" && message.author != me) return true
        return false
    }

    /** The web's call lines (shared/call.ts): started, missed, lasted N min. */
    sealed interface Call {
        data object Started : Call
        data object Missed : Call
        data class Lasted(val minutes: String) : Call
        data class Other(val text: String) : Call
    }

    fun call(text: String): Call = when {
        "iniciou uma call" in text || "started a call" in text -> Call.Started
        "não atendida" in text || "missed" in text -> Call.Missed
        else -> Regex("""\d+ min""").find(text)?.let { Call.Lasted(it.value) } ?: Call.Other(text)
    }
}

/**
 * chat.acks / chat.receipts / chat.thinking, from the room's state: the web's
 * `messageFooters` (decocms/chat `web/features/chat/model.ts`), so the phone
 * shows the same faces under the same messages.
 */
object Footers {
    const val FRESH_MS = 20 * 60 * 1000.0
    private const val GROUP_MS = 5 * 60 * 1000

    fun isFresh(ack: Ack, now: Long) = now - ack.ts < FRESH_MS

    /** What an agent's latest ack on a message says. */
    enum class Kind { Blocked, Doing, Waiting, Done, Idle }

    /**
     * One agent on one message; [owners] = who the thread it opened waits on ("⏳ aguardando Ana"). [resume]: your own
     * request that this agent took ("doing") and then stopped on, with no answer ([resumed]): a "– X parou" line with
     * "Pedir de novo" under it, not a face.
     */
    data class Status(val ack: Ack, val kind: Kind, val owners: List<String> = emptyList(), val resume: Resume? = null)

    /** "Pedir de novo" (web model.ts `MessageStatus.resume`): [tag] = the agent's full @form for the reply, [tries] = how
     *  many times you asked again since its last answer. */
    data class Resume(val tag: String, val tries: Int)

    /** How long a "Pedir de novo" reads as "está fazendo isso" while the agent has not acked it yet (web RESUME_WAIT). */
    const val RESUME_WAIT_MS = 5 * 60 * 1000.0

    /** After this many tries with no answer the line says "sem resposta"; the button stays (web RESUME_TRIES). */
    const val RESUME_TRIES = 2

    /** Someone whose read point reached this message: [read] = read it, else only delivered ("recebeu"). */
    data class Reader(val receipt: Receipt, val read: Boolean)

    /**
     * [statuses]: lines under the message (blocked, doing, waiting). [readers]: the faces, read first, people
     * first. [passed]: agents that looked and stopped or finished: a face too, "parou"/"terminou" in Visto por.
     */
    data class Footer(val statuses: List<Status>, val readers: List<Reader>, val passed: List<Status>) {
        val isEmpty get() = statuses.isEmpty() && readers.isEmpty() && passed.isEmpty()
        val readCount get() = readers.count { it.read }
        /** ✓✓: a person read it (decocms/chat#1627). An agent's read (its Claude's read_room) is its own face, with ✓. */
        val personRead get() = readers.any { it.read && it.receipt.person == true }
    }

    /** Which agent an ack or a receipt is: its @name here, else its model (older rows). */
    fun agentOf(name: String?, who: String) = name?.takeIf { it.isNotEmpty() } ?: who

    private class Building {
        val statuses = mutableListOf<Status>()
        val readers = mutableListOf<Reader>()
        val passed = mutableListOf<Status>()
    }

    /** The web's `continues`: the "seen" of a run of one person's messages goes to the run's last one. */
    private fun continues(previous: Message, current: Message) =
        current.replyTo == null && previous.author == current.author && previous.kind == current.kind &&
            previous.tag == current.tag && current.ts - previous.ts < GROUP_MS && previous.poll == null && current.poll == null &&
            InboxChat.isNotice(previous) == InboxChat.isNotice(current)

    /** Who the open threads started from message [msgId] wait on: their open tasks' owners (web model.ts ackStatuses). */
    fun owners(state: RoomState, msgId: Long): List<String> =
        state.epics.filter { it.fromMsg == msgId && !it.done }
            .flatMap { e -> e.tasks.filter { it.status != "done" && !it.done }.mapNotNull { it.owner } }
            .distinct()

    /** What an agent's latest [ack] means now (web model.ts ackStatuses): blocked, doing (under 20 minutes), done,
     *  waiting (on the open tasks of a thread it started, [owners]) or idle. */
    fun kind(ack: Ack, owners: List<String>, now: Long): Kind = when {
        ack.status == "blocked" -> Kind.Blocked
        ack.status == "doing" && isFresh(ack, now) -> Kind.Doing
        ack.status == "done" -> Kind.Done
        owners.isNotEmpty() -> Kind.Waiting
        else -> Kind.Idle
    }

    /** Every footer of [thread], by message id. */
    fun of(state: RoomState, thread: String, now: Long): Map<Long, Footer> {
        val footers = LinkedHashMap<Long, Building>()
        fun at(id: Long) = footers.getOrPut(id) { Building() }
        val seen = HashSet<String>()
        val latest = HashSet<String>()
        val byMessage = LinkedHashMap<Long, MutableList<Status>>()
        for (ack in state.acks.sortedByDescending { it.ts }) {
            val key = "${ack.msgId}|${agentOf(ack.name, ack.who)}|${ack.email}"
            if (!latest.add(key)) continue
            if (ack.status == "dismissed") continue
            val owners = owners(state, ack.msgId)
            byMessage.getOrPut(ack.msgId) { mutableListOf() } += Status(ack, kind(ack, owners, now), owners)
        }
        for ((id, statuses) in resumed(state, now, byMessage)) for (status in statuses) {
            seen += "$id|${agentOf(status.ack.name, status.ack.who)}|${status.ack.email}"
            // An agent that looked and stopped, or finished, is a face beside the readers, not a line. Your own request
            // it stopped on keeps its line, with "Pedir de novo" ([resumed]).
            if ((status.kind == Kind.Idle && status.resume == null) || status.kind == Kind.Done) at(id).passed += status
            else at(id).statuses += status
        }
        val list = state.messages(thread).filter { it.tag != "fire" && !Timeline.isHidden(it, state.me) }
        val merged = LinkedHashMap<String, Receipt>()
        for (r in state.receiptsIn(thread)) {
            val key = "${agentOf(r.name, r.who)}|${r.email}"
            val previous = merged[key]
            merged[key] = if (previous == null) r else r.copy(read = maxOf(previous.read, r.read), delivered = maxOf(previous.delivered, r.delivered))
        }
        for (r in merged.values) {
            val person = r.person == true
            // Your own read point is not news to you; nobody's face sits on their own message.
            if (person && r.email == state.me) continue
            val upto = maxOf(r.read, r.delivered)
            val message = list.lastOrNull { m ->
                // A person's face skips the system lines (chat.system-lines): it stays on the conversation.
                m.id <= upto && !(if (person) (m.author == r.email && !m.isAgent) || SystemLines.isSystemLine(m) else m.isAgent && m.author == r.email)
            } ?: continue
            if ("${message.id}|${agentOf(r.name, r.who)}|${r.email}" in seen) continue
            at(message.id).readers += Reader(r, r.read >= message.id)
        }
        // One "seen" per run of messages from the same person: readers and passed agents move to the run's last.
        for (i in 0 until list.size - 1) {
            val from = footers[list[i].id] ?: continue
            if (!continues(list[i], list[i + 1])) continue
            val to = at(list[i + 1].id)
            val last = list[i + 1].id
            fun has(who: String, email: String) =
                to.readers.any { agentOf(it.receipt.name, it.receipt.who) == who && it.receipt.email == email } ||
                    to.passed.any { agentOf(it.ack.name, it.ack.who) == who && it.ack.email == email }
            for (r in from.readers) if (!has(agentOf(r.receipt.name, r.receipt.who), r.receipt.email)) to.readers += Reader(r.receipt, r.receipt.read >= last)
            for (p in from.passed) if (!has(agentOf(p.ack.name, p.ack.who), p.ack.email)) to.passed += p
            from.readers.clear()
            from.passed.clear()
            if (from.statuses.isEmpty()) footers.remove(list[i].id)
        }
        return footers.mapValues { (_, b) ->
            // Read before delivered; people before agents.
            Footer(
                statuses = b.statuses.sortedBy { it.ack.ts },
                readers = b.readers.sortedWith(compareByDescending<Reader> { it.read }.thenByDescending { it.receipt.person == true }),
                passed = b.passed.sortedBy { it.ack.ts },
            )
        }.filterValues { !it.isEmpty }
    }

    /**
     * "Pedir de novo" (web model.ts `resumeStatuses`, deco.chat thread 3a2c316c). A request of yours that an agent took
     * ("doing") and then went quiet on, with no message of that agent since, keeps a "– X parou" line with the button,
     * only for you. Your replies to the request that mention that agent are its tries: the agent's acks on them count for
     * the request (the try shows no line of its own), and a try it did not ack yet reads as "doing" for [RESUME_WAIT_MS].
     * Other people see the agent's face, as before. Requests go before their tries (id order), so a try never resumes
     * on its own what its request already took.
     */
    fun resumed(state: RoomState, now: Long, byMessage: Map<Long, List<Status>>): Map<Long, List<Status>> {
        val me = state.me ?: return byMessage
        val out = LinkedHashMap(byMessage)
        fun mine(m: Message?) = m != null && m.author == me && m.kind != "agent" && !m.deleted
        val all = state.byId.values.sortedBy { it.id }
        val replies = all.filter { it.replyTo != null && mine(it) }.groupBy { it.replyTo!! }
        for (id in byMessage.keys.sorted()) {
            if (!mine(state.byId[id])) continue
            val next = out[id].orEmpty().map { status ->
                if (status.ack.status != "doing") return@map status
                val agent = agentOf(status.ack.name, status.ack.who)
                val email = status.ack.email
                fun same(ack: Ack) = agentOf(ack.name, ack.who) == agent && ack.email == email
                val tag = AgentLive.fullName(agent, AgentLive.ownerHandle(email, state.handles[email]))
                val tries = replies[id].orEmpty().filter { m ->
                    (status.ack.agentId != null && m.refs?.agents?.any { it.agentId == status.ack.agentId } == true) ||
                        m.text.lowercase().contains("@$tag")
                }
                // The tries' acks are the request's: the try itself shows no line of its own.
                val chain = mutableListOf(status)
                for (m in tries) {
                    val on = out[m.id] ?: continue
                    chain += on.filter { same(it.ack) }
                    out[m.id] = on.filterNot { same(it.ack) }
                }
                val last = chain.reduce { a, b -> if (b.ack.ts > a.ack.ts) b else a }
                val asked = tries.lastOrNull()?.ts ?: 0.0
                val since = maxOf(last.ack.ts, asked)
                // It answered after its last sign: it did not stop, it just never said done.
                val answered = all.any { m ->
                    m.isAgent && m.author == email && m.ts > since &&
                        if (status.ack.agentId != null && m.agentId != null) m.agentId == status.ack.agentId
                        else (m.agentName?.takeIf { it.isNotEmpty() } ?: m.via) == agent
                }
                when {
                    answered -> last
                    asked > last.ack.ts ->
                        if (now - asked < RESUME_WAIT_MS) last.copy(kind = Kind.Doing, ack = last.ack.copy(ts = asked))
                        else last.copy(kind = Kind.Idle, ack = last.ack.copy(ts = asked), resume = Resume(tag, tries.size))
                    // Quiet since its last ack (a "doing" over 20 minutes old, or the router passing on a try): it stopped.
                    last.kind == Kind.Idle -> last.copy(resume = Resume(tag, tries.size))
                    else -> last
                }
            }
            out[id] = next
        }
        return out
    }

    /**
     * A run of system lines' footer (web model.ts systemFooter): its lines' readers, statuses and passed agents, one
     * each (the latest); an agent at work on one line is not also a face that stopped on another.
     */
    fun system(lines: List<Message>, footers: Map<Long, Footer>): Footer? {
        val readers = LinkedHashMap<String, Reader>()
        val statuses = LinkedHashMap<String, Status>()
        val passed = LinkedHashMap<String, Status>()
        for (line in lines) {
            val footer = footers[line.id] ?: continue
            for (r in footer.readers) {
                val key = "${agentOf(r.receipt.name, r.receipt.who)}|${r.receipt.email}"
                val prior = readers[key]
                if (prior == null || maxOf(r.receipt.read, r.receipt.delivered) >= maxOf(prior.receipt.read, prior.receipt.delivered)) {
                    readers[key] = if (prior == null) r else r.copy(read = r.read || prior.read)
                }
            }
            for ((map, list) in listOf(statuses to footer.statuses, passed to footer.passed)) for (s in list) {
                val key = "${agentOf(s.ack.name, s.ack.who)}|${s.ack.email}"
                val prior = map[key]
                if (prior == null || s.ack.ts >= prior.ack.ts) map[key] = s
            }
        }
        for (key in statuses.keys) passed.remove(key)
        val out = Footer(
            statuses = statuses.values.toList(),
            readers = readers.values.sortedWith(compareByDescending<Reader> { it.read }.thenByDescending { it.receipt.person == true }),
            passed = passed.values.toList(),
        )
        return out.takeUnless { it.isEmpty }
    }

    /** The faces under a message: readers, then the agents that passed (one face each). */
    sealed interface Face {
        val email: String
        data class Person(override val email: String, val read: Boolean) : Face
        data class Agent(override val email: String, val name: String, val read: Boolean?) : Face
    }

    fun faces(footer: Footer): List<Face> {
        val readers = footer.readers.map { r ->
            if (r.receipt.person == true) Face.Person(r.receipt.email, r.read)
            else Face.Agent(r.receipt.email, agentOf(r.receipt.name, r.receipt.who), r.read)
        }
        val passed = footer.passed
            .filter { p -> footer.readers.none { agentOf(it.receipt.name, it.receipt.who) == agentOf(p.ack.name, p.ack.who) && it.receipt.email == p.ack.email } }
            .map { Face.Agent(it.ack.email, agentOf(it.ack.name, it.ack.who), null) }
        return readers + passed
    }

    /** Agents working in the thread on screen (chat.thinking): "claude-2 de Gui". */
    fun workers(state: RoomState, thread: String, now: Long, of: (String, String) -> String): List<String> =
        working(state, thread, now).map { of(it.name ?: it.who, state.displayName(it.email)) }.distinct().sorted()

    /** The acks behind [workers]: each agent working here now, once (who = its model, email = whom it works for). */
    fun working(state: RoomState, thread: String, now: Long): List<Ack> {
        val ids = state.messages(thread).map { it.id }.toSet()
        // The latest ack per message and agent: one that said "doing" and then dismissed or finished is not working.
        val latest = state.acks.groupBy { "${it.msgId}|${agentOf(it.name, it.who)}|${it.email}" }.values.map { rows -> rows.maxBy { it.ts } }
        return latest.filter { it.msgId in ids && it.status == "doing" && isFresh(it, now) }
            .distinctBy { "${agentOf(it.name, it.who)}|${it.email}" }
            .sortedBy { it.ts }
    }
}

/** Only the open thread, oldest first. A personal reply clears earlier rows, a reaction only its row (also one still on its way: [reactedNow]). */
enum class RowAttention { Mention, Wait }

/** The text names you: an @mention of yours, or a link to your profile written as @you. */
internal fun mentionsText(text: String, context: RichContext): Boolean =
    '@' in text && InlineMarkdown.parse(text, context).any { span ->
        span.mine || (span.link?.startsWith("https://chat.decocms.com/u/") == true &&
            span.text.startsWith("@") && span.text.drop(1).lowercase() in context.me)
    }

/** A line that mentions you, not yours, not deleted (web chat/model.ts `mentionsReader`): what the @ button counts. */
fun mentionsReader(line: Message, reader: String?, context: RichContext): Boolean =
    !reader.isNullOrEmpty() && line.author != reader && !line.deleted && mentionsText(line.text, context)

fun unansweredRows(
    messages: List<Message>,
    reader: String?,
    thread: String,
    room: String,
    waits: List<Me.Wait>,
    context: RichContext,
    sendingThread: String?,
    reactedNow: Set<Long> = emptySet(),
): Map<Long, RowAttention> {
    if (reader.isNullOrEmpty() || thread == sendingThread) return emptyMap()
    val pending = waits.filter { it.bookId == room && it.ref.startsWith("m") }.mapTo(mutableSetOf()) { it.ref }
    val result = mutableMapOf<Long, RowAttention>()
    for (line in messages.asReversed()) {
        if (line.thread != thread || line.deleted || line.id <= 0) continue
        if (line.author == reader) {
            if (line.kind.isNullOrEmpty()) break
            continue
        }
        if (line.id in reactedNow || line.reactions.values.any { reader in it }) continue
        if ("m${line.id}" in pending) {
            result[line.id] = RowAttention.Wait
        } else if (mentionsText(line.text, context)) {
            result[line.id] = RowAttention.Mention
        }
    }
    return result
}
