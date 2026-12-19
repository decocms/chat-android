package cx.deco.android.features.chat

import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * chat.system-lines, the pure part (decocms/chat `web/features/chat/model.ts` isSystemLine, standaloneLines,
 * systemJoins, presenceParts, systemParts, systemSummary and foldMessages' `system`; `web/features/composer/asks.ts`
 * askDone/askLines; iOS `SystemLines.swift`, desktop `src/notices.rs`): any run of system lines (presence lines,
 * chat's reminders, deploy banners, your Claude's answered questions) on the same day is one row. A moved message's
 * trace (a presence line that replies to the message) keeps its own row.
 */
object SystemLines {
    /**
     * Who ran a reminder and how it ended (web model.ts ackStatuses, as SystemLine.svelte's popover reads it): each
     * agent's latest ack on [line], dismissed ones left out, oldest first, as "fez", "parou", "fazendo", "espera você"
     * or "aguardando" (an idle run whose thread, started from [line], still has open tasks with an owner).
     */
    fun runs(state: RoomState, line: Message, now: Long): List<Footers.Status> {
        val owners = Footers.owners(state, line.id)
        return state.acks.filter { it.msgId == line.id }
            .groupBy { "${Footers.agentOf(it.name, it.who)}|${it.email}" }.values
            .map { rows -> rows.maxBy { it.ts } }
            .filter { it.status != "dismissed" }
            .sortedBy { it.ts }
            .map { ack -> Footers.Status(ack, Footers.kind(ack, owners, now), owners) }
    }

    /** What one system line says (web SystemKind), in the order a folded row counts them. */
    enum class Kind { Reminder, Deploy, Ask, Start, Stop, Join, Other }

    /** An answered question in the chat (web AskLineKind): it folds with the system lines, or keeps a line of its own. */
    enum class AskLine { Group, Alone }

    /** How an answered question ended (web AskDone). */
    data class AskDone(val state: State, val label: String, val ts: Double) {
        enum class State { Approved, Denied, Answered, Terminal, Dismissed }
    }

    /** A reminder that chat posted for its owner (web vibeReminder; src/book.ts fireReminders). */
    fun isVibeReminder(m: Message) = m.tag == "reminder" && m.author == "ai"

    /** A deploy banner (web deployParts): a card whose root's title starts with 🚀; its first http(s) LinkButton. */
    data class Deploy(val title: String, val label: String?, val url: String?)

    fun deploy(m: Message): Deploy? {
        if (m.deleted) return null
        val raw = m.card ?: return null
        val o = runCatching { ChatJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val root = (o["root"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val elements = o["elements"] as? JsonObject ?: return null
        fun props(e: Any?) = (e as? JsonObject)?.get("props") as? JsonObject
        fun str(p: JsonObject?, key: String) = (p?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
        val title = str(props(elements[root]), "title")?.trimStart() ?: return null
        if (!title.startsWith("🚀")) return null
        val link = elements.values.firstNotNullOfOrNull { e ->
            val type = ((e as? JsonObject)?.get("type") as? JsonPrimitive)?.content
            val p = props(e)
            val url = str(p, "url")
            if (type == "LinkButton" && url != null && Regex("^https?://").containsMatchIn(url)) (str(p, "label") to url) else null
        }
        return Deploy(title.removePrefix("🚀").trimStart(), link?.first, link?.second)
    }

    /** web isSystemLine: a presence line (not a moved message's trace), a reminder of chat or a deploy banner, not [standalone]. */
    fun isSystemLine(m: Message, standalone: (Message) -> Boolean = { false }): Boolean =
        !m.deleted &&
            ((m.text.isNotEmpty() && ((m.tag == "presence" && m.replyTo == null) || isVibeReminder(m))) || deploy(m) != null) &&
            !standalone(m)

    /**
     * web standaloneLines: a reminder of chat or a deploy banner with a reply in its thread, or that started a thread
     * ([started]: the messages threads came from), is a conversation: it keeps a row of its own.
     */
    fun standalone(list: List<Message>, started: Set<Long>): (Message) -> Boolean {
        val replied = list.mapNotNullTo(HashSet()) { m -> m.replyTo?.let { "${m.thread}|$it" } }
        return { m -> (isVibeReminder(m) || deploy(m) != null) && ("${m.thread}|${m.id}" in replied || m.id in started) }
    }

    // ---- your Claude's asks (web composer/asks.ts) ----

    private val OPENER = Regex("^(⏸ Seu Claude (pede permissão|quer seguir)|❓ Seu Claude pergunta)")
    private val APPROVAL = Regex("""^\s*(aprovar|aprovo|sim|yes|allow|approve|ok)\b""", RegexOption.IGNORE_CASE)

    /** shared/room.ts ASK_LIFE_MS: too old to answer in the room. */
    const val ASK_LIFE_MS = 15 * 60_000.0

    /** web choicesOf, only what the fold needs: valid options, and how it was closed (true, "terminal", "auto", "dismissed"). */
    private fun closedOf(raw: String?): String? {
        if (raw == null || raw.length > 16384) return null
        val o = runCatching { ChatJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val options = o["options"] as? JsonArray ?: return null
        if (options.size !in 2..8 || options.any { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.let { s -> s.isBlank() || s.length > 120 } != false }) return null
        val closed = o["closed"] ?: return ""
        if (closed is JsonNull) return ""
        if (closed !is JsonPrimitive) return "true"
        if (closed.isString) return closed.content
        return if (closed.booleanOrNull == false || closed.content == "0") "" else "true"
    }

    /** web ownAsk: a question of your Claude. */
    fun ownAsk(me: String?, m: Message?) =
        m != null && m.kind == "agent" && me != null && m.author == me && OPENER.containsMatchIn(m.text) && closedOf(m.choices) != null

    /** web replyIndex: the replies (not an agent's) to each message, oldest first. */
    fun replies(list: List<Message>): Map<Long, List<Message>> =
        list.filter { it.replyTo != null && it.kind != "agent" }.groupBy { it.replyTo!! }.mapValues { (_, v) -> v.sortedBy { it.id } }

    /** web answerOf: the first reply of the message's own author. */
    fun answerOf(m: Message, replies: Map<Long, List<Message>>) = replies[m.id]?.firstOrNull { it.author == m.author }

    /** web askView: kind and header ("plan", "permission" with its tool, "question" with its header). */
    data class AskView(val kind: String, val header: String)

    fun askView(m: Message): AskView {
        val text = m.text.replace(Regex("""\n*Só vale a resposta da sua conta logada aqui\.?\s*$"""), "")
        if (text.startsWith("⏸ Seu Claude quer seguir")) return AskView("plan", "")
        val first = text.substringBefore('\n')
        if (text.startsWith("⏸")) {
            val head = first.replace(Regex("""^⏸ Seu Claude pede permissão:?\s*"""), "")
            return AskView("permission", Regex("""^\*\*([^*]+)\*\*""").find(head)?.groupValues?.get(1).orEmpty())
        }
        return AskView("question", Regex("""·\s*\*\*([^*]+)\*\*""").find(first)?.groupValues?.get(1).orEmpty())
    }

    /** web askDone: how your Claude's question ended, or null while it waits (or when it is not yours). */
    fun askDone(me: String?, m: Message, replies: Map<Long, List<Message>>, now: Double): AskDone? {
        if (!ownAsk(me, m)) return null
        val answer = answerOf(m, replies)
        if (answer != null) {
            val text = answer.text.replace(Regex("""\s+"""), " ").trim()
            fun short(v: String) = if (v.length > 80) v.take(79) + "…" else v
            if (askView(m).kind == "question") return AskDone(AskDone.State.Answered, short(text), answer.ts)
            if (APPROVAL.containsMatchIn(text)) return AskDone(AskDone.State.Approved, "", answer.ts)
            return AskDone(AskDone.State.Denied, short(text.replace(Regex("""^\s*negar\b:?\s*""", RegexOption.IGNORE_CASE), "")), answer.ts)
        }
        val closed = closedOf(m.choices)
        if (closed == "auto") return AskDone(AskDone.State.Approved, "", m.ts)
        if (closed == "dismissed") return AskDone(AskDone.State.Dismissed, "", m.ts)
        if (!closed.isNullOrEmpty() || now - m.ts > ASK_LIFE_MS) return AskDone(AskDone.State.Terminal, "", m.ts)
        return null
    }

    /**
     * web askLines: an answered question folds with the system lines ([AskLine.Group]) unless it started a thread or
     * has another reply in its thread ([AskLine.Alone]).
     */
    fun askLines(me: String?, list: List<Message>, started: Set<Long>, now: Double): (Message) -> AskLine? {
        val replies = replies(list)
        return { m ->
            if (m.deleted || askDone(me, m, replies, now) == null) null
            else if (m.id in started) AskLine.Alone
            else {
                val answer = answerOf(m, replies)
                if (replies[m.id].orEmpty().any { it.id != answer?.id && it.thread == m.thread }) AskLine.Alone else AskLine.Group
            }
        }
    }

    // ---- the fold ----

    /** web systemJoins: two system lines (or grouped asks) in a row, any kind, from anyone, on the same day. */
    fun joins(previous: Message, current: Message, standalone: (Message) -> Boolean, ask: (Message) -> AskLine?, zone: ZoneId): Boolean =
        (isSystemLine(previous, standalone) || ask(previous) == AskLine.Group) &&
            (isSystemLine(current, standalone) || ask(current) == AskLine.Group) &&
            Timeline.date(previous, zone) == Timeline.date(current, zone)

    /** Who and what a presence line says, read back from its text in pt or en (web presenceParts). */
    data class Parts(val who: String?, val kind: Kind)

    private val EN = Regex("""^(.+)'s ＠\S+ (started|stopped) listening\.$""")
    private val PT = Regex("""^＠\S+ de (.+) (começou a|parou de) ouvir\.$""")
    private val JOIN = Regex("""^(.+) (?:joined the room|entrou na sala)\.$""")

    fun presenceParts(text: String): Parts {
        EN.find(text)?.let { return Parts(it.groupValues[1], if (it.groupValues[2] == "started") Kind.Start else Kind.Stop) }
        PT.find(text)?.let { return Parts(it.groupValues[1], if (it.groupValues[2] == "começou a") Kind.Start else Kind.Stop) }
        JOIN.find(text)?.let { return Parts(it.groupValues[1], Kind.Join) }
        return Parts(null, Kind.Other)
    }

    /** A reminder's parts (web reminderParts): `⏰ **name** · lembrete de X\n\nbody`. */
    data class Reminder(val name: String?, val head: String, val body: String)

    fun reminderParts(text: String): Reminder {
        val heading = text.substringBefore("\n\n")
        val body = if ("\n\n" in text) text.substringAfter("\n\n") else ""
        val head = if (heading.startsWith("⏰")) heading.removePrefix("⏰").trimStart() else heading
        val m = Regex("""^\*\*([^*\n]+)\*\*\s*(.*)$""").find(head)
        if (m != null && '\n' !in head) return Reminder(m.groupValues[1], m.groupValues[2], body)
        return Reminder(null, head, body)
    }

    /** web systemParts: a deploy, an answered ask, a reminder's owner ("· lembrete de Ana"), or a presence line's person and kind. */
    fun parts(m: Message): Parts {
        if (deploy(m) != null) return Parts(null, Kind.Deploy)
        if (m.kind == "agent" && m.choices != null) return Parts(null, Kind.Ask)
        if (m.tag != "reminder") return presenceParts(m.text)
        val who = Regex("""^·\s*(?:lembrete de|reminder from)\s+(.+)$""").find(reminderParts(m.text).head)?.groupValues?.get(1)
        return Parts(who, Kind.Reminder)
    }

    /** web systemSummary: the people in order of appearance, how many lines of each kind, and whether all say the same. */
    data class Summary(val people: List<String>, val kinds: List<Pair<Kind, Int>>, val same: Boolean)

    fun summary(lines: List<Message>): Summary {
        val people = mutableListOf<String>()
        val counts = IntArray(Kind.entries.size)
        for (line in lines) {
            val (who, kind) = parts(line)
            counts[kind.ordinal]++
            if (who != null && who !in people) people += who
        }
        fun head(m: Message) = deploy(m)?.title ?: m.text.substringBefore('\n')
        val first = lines.firstOrNull()?.let(::head)
        return Summary(people, Kind.entries.filter { counts[it.ordinal] > 0 }.map { it to counts[it.ordinal] }, lines.all { head(it) == first })
    }

    private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

    fun hhmm(ts: Double, zone: ZoneId): String = HHMM.format(Instant.ofEpochMilli(ts.toLong()).atZone(zone))

    /** web SystemLine `span`: "14:02" or "14:02–14:30". */
    fun span(lines: List<Message>, zone: ZoneId): String {
        val a = hhmm(lines.first().ts, zone)
        val b = hhmm(lines.last().ts, zone)
        return if (a == b) b else "$a–$b"
    }
}
