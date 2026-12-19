package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Optimistic.Outcome
import cx.deco.android.features.chat.PendingReactions.Key
import cx.deco.android.features.chat.PendingReactions.Pending
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat.optimistic-send for reactions: the cases of web chat/optimisticReactions.ts (apply, sync, a refusal). */
class PendingReactionsTest {
    private val me = "me@x"
    private val msg = Message(7, author = "ana@x", reactions = mapOf("👍" to listOf("ana@x")))

    @Test fun aTapChangesTheChipAtOnce_countAndYours() {
        val want = PendingReactions.want(msg, "👍", me, emptyMap())
        assertTrue(want)
        val drawn = PendingReactions.apply(listOf(msg), mapOf(Key(7, "👍") to Pending(want, 1)), me).single()
        assertEquals(listOf("ana@x", me), drawn.reactions["👍"])
    }

    @Test fun aNewEmojiAppearsAndTakingItBackRemovesTheChip() {
        val on = PendingReactions.apply(listOf(msg), mapOf(Key(7, "🎉") to Pending(true, 1)), me).single()
        assertEquals(listOf(me), on.reactions["🎉"])
        val mine = msg.copy(reactions = mapOf("🎉" to listOf(me)))
        assertEquals(false, PendingReactions.want(mine, "🎉", me, emptyMap()))
        val off = PendingReactions.apply(listOf(mine), mapOf(Key(7, "🎉") to Pending(false, 2)), me).single()
        assertEquals(emptyMap<String, List<String>>(), off.reactions)
    }

    @Test fun aSecondTapBeforeTheEchoReadsTheChipAsDrawn() {
        val pending = mapOf(Key(7, "👍") to Pending(true, 1))
        assertEquals(false, PendingReactions.want(msg, "👍", me, pending))
    }

    @Test fun theEchoConfirmsAnAnsweredTap_aRefusalRollsBack() {
        val key = Key(7, "👍")
        val pending = mapOf(key to Pending(true, 1))
        val echoed = msg.copy(reactions = mapOf("👍" to listOf("ana@x", me)))
        // Not answered yet: even the echo leaves it drawn (web overlay: only acked entries settle).
        assertEquals(pending, PendingReactions.unconfirmed(pending, { echoed }, me))
        // Answered ok, the room's copy does not say it yet: it stays, acked.
        val acked = PendingReactions.settle(pending, key, 1, Outcome.Ok, confirmed = false)
        assertEquals(mapOf(key to Pending(true, 1, acked = true)), acked)
        assertEquals(acked, PendingReactions.unconfirmed(acked, { msg }, me))
        // The echo: gone, the room's copy draws the same.
        assertEquals(emptyMap<Key, Pending>(), PendingReactions.unconfirmed(acked, { echoed }, me))
        // Refused: the chip is the room's copy again at once.
        val back = PendingReactions.settle(pending, key, 1, Outcome.Refused, confirmed = false)
        assertSame(msg, PendingReactions.apply(listOf(msg), back, me).single())
        // An older toggle's answer does not touch a newer one.
        val newer = mapOf(key to Pending(false, 2))
        assertEquals(newer, PendingReactions.settle(newer, key, 1, Outcome.Refused, confirmed = false))
        assertEquals(newer, PendingReactions.expire(newer, key, 1))
    }

    @Test fun aLostTapStaysDrawnUntilTheBackstop() {
        val key = Key(7, "👍")
        val pending = mapOf(key to Pending(true, 1))
        val lost = PendingReactions.settle(pending, key, 1, Outcome.Lost, confirmed = false)
        assertEquals(listOf("ana@x", me), PendingReactions.apply(listOf(msg), lost, me).single().reactions["👍"])
        assertEquals(10_000L, PendingReactions.CONFIRM_MS)
        assertSame(msg, PendingReactions.apply(listOf(msg), PendingReactions.expire(lost, key, 1), me).single())
    }

    @Test fun oneToggleInFlightPerChip_theLastClickWins() {
        val key = Key(7, "👍")
        val lines = HashMap<Key, PendingReactions.Line>()
        val line = PendingReactions.tap(lines, key, want = true)!!
        line.inflight = 1
        // Two more taps while it goes: they only change what is wanted, nothing more is sent.
        assertNull(PendingReactions.tap(lines, key, want = false))
        assertNull(PendingReactions.tap(lines, key, want = true))
        // Answered ok and the last click is where the room is now: nothing more goes, the line is over.
        assertFalse(PendingReactions.answered(lines, key, line, Outcome.Ok))
        assertTrue(lines.isEmpty())

        val again = PendingReactions.tap(lines, key, want = true)!!
        again.inflight = 2
        assertNull(PendingReactions.tap(lines, key, want = false))
        // You changed your mind: one more toggle goes, so the room ends where you clicked last.
        assertTrue(PendingReactions.answered(lines, key, again, Outcome.Ok))
        assertSame(again, lines[key])
        // A refused or lost toggle sends nothing more.
        again.inflight = 3
        assertFalse(PendingReactions.answered(lines, key, again, Outcome.Lost))
        assertTrue(lines.isEmpty())
    }
}
