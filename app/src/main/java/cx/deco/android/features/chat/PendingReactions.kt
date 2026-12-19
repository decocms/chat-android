package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message

/**
 * chat.optimistic-send for reactions, the pure half (web chat/optimisticReactions.ts): a tap changes your chip at once,
 * its count and your highlight, before the room's `reactions` event. Each tap is one [Pending] over the room's copy; it
 * goes when the room's copy says the same (the echo), when the room refuses it (the chip rolls back) or when a newer tap
 * on the same chip takes its place.
 */
object PendingReactions {
    /** How long an accepted tap waits for the room's echo before the room's copy is drawn as it is. */
    const val CONFIRM_MS = 5_000L

    data class Key(val id: Long, val emoji: String)

    /** [want] = your reaction on, or off; [seq] tells a later tap on the same chip from this one. */
    data class Pending(val want: Boolean, val seq: Long)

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

    /** The taps the room's copy does not say yet: one it now says (its echo) goes. */
    fun unconfirmed(pending: Map<Key, Pending>, message: (Long) -> Message?, me: String?): Map<Key, Pending> {
        if (me == null || pending.isEmpty()) return pending
        return pending.filter { (key, p) -> message(key.id)?.let { has(it, key.emoji, me) != p.want } ?: true }
    }

    /** [key]'s tap [seq] is over (refused, or no echo in time): its chip is the room's copy again, unless a newer tap came. */
    fun settle(pending: Map<Key, Pending>, key: Key, seq: Long): Map<Key, Pending> =
        if (pending[key]?.seq == seq) pending - key else pending
}
