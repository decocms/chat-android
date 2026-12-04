package cx.deco.android.features.voice

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.agents.Agents

/**
 * voice.status: what your agent is doing with what the voice sent, read from the room's live state (the `acks`
 * and `msg` events of `/ws/<room>`). Started = an ack `doing`. Finished = a post with `done: true` or `choices`,
 * an ack `done`/`idle` (with the answer posted after it, if any), an ack `blocked` (its note), or an answer posted
 * while no ack says it is still working. Pure.
 */
object VoiceWatch {
    /** One message the voice sent: its id and the server's time. */
    data class Sent(val id: Long, val ts: Double)

    sealed interface Finish {
        /** Said once: the same key is never said twice (a post, then its ack done, is one finish). */
        val key: String

        data class Post(val message: Message?, override val key: String) : Finish
        data class Blocked(val note: String?, override val key: String) : Finish
    }

    data class Signal(val started: Boolean = false, val finish: Finish? = null)

    /** @vibe, the room's own assistant (and the hub router's answer), writes as "ai". */
    private const val ROUTER = "ai"

    fun check(state: RoomState, me: String?, thread: String, sent: List<Sent>, now: Long = System.currentTimeMillis()): Signal {
        if (me == null || sent.isEmpty()) return Signal()
        val ids = sent.map { it.id }.toSet()
        val first = sent.minOf { it.id }
        val last = sent.maxBy { it.id }
        // An agent that picks up a request in main may open a thread from it and answer there.
        val threads = setOf(thread) + state.epics.filter { it.fromMsg in ids }.map { it.id }
        val latest: Map<Long, Ack> = state.acks.filter { it.msgId in ids && it.email == me }
            .groupBy { it.msgId }.mapValues { (_, acks) -> acks.maxBy { it.ts } }
        val working = latest.values.any { it.status == "doing" && now - it.ts < Agents.FRESH_MS }
        val started = latest.values.any { it.status == "doing" }
        val answers = state.byId.values
            .filter { it.id > first && it.id !in ids && it.thread in threads && answer(it, me) }
            .sortedBy { it.id }
        val after = answers.filter { it.id > last.id }

        after.lastOrNull { it.tag == "done" || it.choices != null }?.let { return Signal(started, post(it)) }
        // Blocked since the last thing you said (your answer to it unblocks it in the room).
        latest.values.filter { it.status == "blocked" && it.ts > last.ts }.maxByOrNull { it.ts }?.let { ack ->
            return Signal(started, Finish.Blocked(ack.note, "ack:${ack.msgId}:${ack.ts}"))
        }
        if (working) return Signal(started)
        val mine = latest[last.id]
        if (mine != null && (mine.status == "done" || mine.status == "idle")) {
            val answer = after.lastOrNull()
            return Signal(started, if (answer != null) post(answer) else Finish.Post(null, "ack:${mine.msgId}:${mine.ts}"))
        }
        if (after.isNotEmpty() && mine?.status != "doing") return Signal(started, post(after.last()))
        return Signal(started)
    }

    private fun post(message: Message) = Finish.Post(message, "post:${message.id}")

    private fun answer(message: Message, me: String): Boolean =
        !message.deleted && !message.quiet && message.text.isNotBlank() &&
            ((message.isAgent && message.author == me) || message.author == ROUTER)
}
