package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Optimistic

/**
 * chat.optimistic-send for reactions, the pure half (web chat/optimisticReactions.ts): a tap changes your chip at once,
 * its count and your highlight, before the room's `reactions` event. Each tap is one [Pending] over the room's copy; it
 * goes when the room's copy says the same (the echo), when the room refuses it (the chip rolls back) or when a newer tap
 * on the same chip takes its place.
 */
object PendingReactions {
    /** How long an answered (or lost) tap waits for the room's echo before the room's copy is drawn as it is. */
    const val CONFIRM_MS = Optimistic.CONFIRM_MS

    /** web REACTION_SHAKE_MS: how long a refused chip shakes. */
    const val SHAKE_MS = 600L

    data class Key(val id: Long, val emoji: String)

    /**
     * [want] = your reaction on, or off; [seq] tells a later toggle on the same chip from this one; [acked]: the room
     * answered (ok, or lost): only then may its echo end it (web createOverlay `acked`).
     */
    data class Pending(val want: Boolean, val seq: Long, val acked: Boolean = false)

    /**
     * One chip's toggles (web optimisticReactions `Line`): the room's `react` is a toggle, so one is in flight at a time;
     * taps meanwhile only change [want], and when it is answered ok another goes only if [want] is not where the room
     * now is ([base]): the last click wins.
     */
    class Line(var base: Boolean, var want: Boolean, var inflight: Long? = null)

    /** A tap that wants [want]: the line to send a toggle for, or null when it joined the toggle in flight. */
    fun tap(lines: MutableMap<Key, Line>, key: Key, want: Boolean): Line? {
        val line = lines[key]
        if (line?.inflight != null) {
            line.want = want
            return null
        }
        return Line(base = !want, want = want).also { lines[key] = it }
    }

    /** [line]'s toggle in flight was answered: true when one more toggle must go (you changed your mind meanwhile). */
    fun answered(lines: MutableMap<Key, Line>, key: Key, line: Line, outcome: Optimistic.Outcome): Boolean {
        if (lines[key] !== line) return false
        line.inflight = null
        val again = outcome == Optimistic.Outcome.Ok && run {
            line.base = !line.base
            line.want != line.base
        }
        if (!again) lines.remove(key)
        return again
    }

    /**
     * The tap [seq] of [key] was answered (web overlay `settle`): refused goes at once (the chip rolls back); ok or lost
     * stays drawn, now acked, unless the room's copy already says it ([confirmed]); a newer toggle is left alone.
     */
    fun settle(pending: Map<Key, Pending>, key: Key, seq: Long, outcome: Optimistic.Outcome, confirmed: Boolean): Map<Key, Pending> {
        val p = pending[key]?.takeIf { it.seq == seq } ?: return pending
        return when {
            outcome == Optimistic.Outcome.Refused || confirmed -> pending - key
            else -> pending + (key to p.copy(acked = true))
        }
    }

    private fun has(message: Message, emoji: String, me: String) = me in message.reactions[emoji].orEmpty()

    /** What a tap on [emoji] wants, from the chip as drawn (the room's copy with what is on its way). */
    fun want(message: Message, emoji: String, me: String, pending: Map<Key, Pending>): Boolean =
        !(pending[Key(message.id, emoji)]?.want ?: has(message, emoji, me))

    /** The rows with your taps on their way over the room's copy. */
    fun apply(rows: List<Message>, pending: Map<Key, Pending>, me: String?): List<Message> {
        if (me == null || pending.isEmpty()) return rows
        return rows.map { row ->
            var reactions = row.reactions
            for ((key, p) in pending) {
                if (key.id != row.id) continue
                val list = reactions[key.emoji].orEmpty()
                if ((me in list) == p.want) continue
                val next = if (p.want) list + me else list - me
                reactions = if (next.isEmpty()) reactions - key.emoji else reactions + (key.emoji to next)
            }
            if (reactions === row.reactions) row else row.copy(reactions = reactions)
        }
    }

    /** Does the room's copy say what [p] wants? */
    fun confirmed(key: Key, p: Pending, message: (Long) -> Message?, me: String?): Boolean =
        me != null && message(key.id)?.let { has(it, key.emoji, me) == p.want } == true

    /** The taps the room's copy does not say yet: an answered one it now says (its echo) goes. */
    fun unconfirmed(pending: Map<Key, Pending>, message: (Long) -> Message?, me: String?): Map<Key, Pending> {
        if (me == null || pending.isEmpty()) return pending
        return pending.filter { (key, p) -> !p.acked || !confirmed(key, p, message, me) }
    }

    /** [key]'s tap [seq] is over (no echo in [CONFIRM_MS]): its chip is the room's copy again, unless a newer tap came. */
    fun expire(pending: Map<Key, Pending>, key: Key, seq: Long): Map<Key, Pending> =
        if (pending[key]?.seq == seq) pending - key else pending
}
