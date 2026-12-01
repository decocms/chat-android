package cx.deco.android.features.chat

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the timeline draws, top to bottom. iOS: the `ForEach` in
 * `RoomView.timeline` (grouping, Hoje/Ontem, folded reminders, hidden lines).
 */
sealed interface TimelineItem {
    val key: String

    /** [ts]: the first message of the day, for its label. */
    data class Day(val date: LocalDate, val ts: Double) : TimelineItem {
        override val key get() = "day-$date"
    }

    /** [grouped]: same author as the line above within 5 min (no face, no name). [runs]: reminder runs folded into it. */
    data class Line(val message: Message, val grouped: Boolean, val runs: Int = 1) : TimelineItem {
        override val key get() = "m-${message.id}"
    }
}

object Timeline {
    private const val GROUP_MS = 5 * 60 * 1000

    fun build(messages: List<Message>, me: String?, zone: ZoneId = ZoneId.systemDefault()): List<TimelineItem> {
        val shown = messages.filterNot { isHidden(it, me) }
        val out = mutableListOf<TimelineItem>()
        var i = 0
        var previous: Message? = null
        while (i < shown.size) {
            val message = shown[i]
            var runs = 1
            if (message.tag == "reminder") {
                // chat.notices: a run of the same reminder shows once, "rodou N×".
                while (i + runs < shown.size && shown[i + runs].tag == "reminder" && head(shown[i + runs]) == head(message)) runs++
            }
            val day = date(message, zone)
            if (previous == null || date(previous, zone) != day) out += TimelineItem.Day(day, message.ts)
            val grouped = previous != null && date(previous, zone) == day && message.replyTo == null &&
                previous.author == message.author && previous.isAgent == message.isAgent &&
                previous.agentName == message.agentName && message.ts - previous.ts < GROUP_MS &&
                !isNotice(previous) && !isNotice(message)
            out += TimelineItem.Line(message, grouped, runs)
            previous = shown[i + runs - 1]
            i += runs
        }
        return out
    }

    fun date(message: Message, zone: ZoneId): LocalDate = Instant.ofEpochMilli(message.ts.toLong()).atZone(zone).toLocalDate()

    private fun head(message: Message) = message.text.substringBefore('\n')

    /** Drawn as one discreet line, not a message (chat.notices, chat.call-lines). */
    fun isNotice(message: Message) = message.quiet || message.tag in setOf("reminder", "issue", "call")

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

/** chat.acks / chat.receipts / chat.thinking, from the room's state. iOS: `RoomModel` footers. */
object Footers {
    const val FRESH_MS = 20 * 60 * 1000.0

    fun isFresh(ack: Ack, now: Long) = now - ack.ts < FRESH_MS

    /** What an ack says under a message, or null when it says nothing. */
    sealed interface Line {
        data class Blocked(val who: String, val note: String?) : Line
        data class Doing(val who: String, val since: Double) : Line
        data class Stopped(val agent: String) : Line
        data class Done(val who: String) : Line
    }

    fun lines(state: RoomState, message: Message, now: Long, of: (String, String) -> String): List<Line> =
        state.acks(message.id).mapNotNull { ack ->
            val agent = ack.name ?: ack.who
            val who = of(agent, state.displayName(ack.email))
            when {
                ack.status == "blocked" -> Line.Blocked(who, ack.note)
                ack.status == "doing" && isFresh(ack, now) -> Line.Doing(who, ack.ts)
                ack.status == "doing" -> Line.Stopped(agent)
                ack.status == "done" -> Line.Done(who)
                else -> null
            }
        }

    /** Agents working in the thread on screen (chat.thinking): "claude-2 de Gui". */
    fun workers(state: RoomState, thread: String, now: Long, of: (String, String) -> String): List<String> {
        val ids = state.messages(thread).map { it.id }.toSet()
        return state.acks.filter { it.msgId in ids && it.status == "doing" && isFresh(it, now) }
            .map { of(it.name ?: it.who, state.displayName(it.email)) }
            .distinct().sorted()
    }

    /** "visto por n de m" on your own message: n readers out of the room's other people. */
    fun seen(state: RoomState, message: Message): Pair<List<String>, Int>? {
        if (message.author != state.me) return null
        val readers = state.readers(message)
        if (readers.isEmpty()) return null
        return readers to maxOf(0, state.members.size - 1)
    }
}
