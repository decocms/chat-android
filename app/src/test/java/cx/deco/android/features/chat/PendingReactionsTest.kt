package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.features.chat.PendingReactions.Key
import cx.deco.android.features.chat.PendingReactions.Pending
import org.junit.Assert.assertEquals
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

    @Test fun theEchoConfirmsIt_aRefusalRollsBack() {
        val key = Key(7, "👍")
        val pending = mapOf(key to Pending(true, 1))
        // The room's copy does not say it yet: it stays.
        assertEquals(pending, PendingReactions.unconfirmed(pending, { msg }, me))
        // The echo: gone, the room's copy draws the same.
        val echoed = msg.copy(reactions = mapOf("👍" to listOf("ana@x", me)))
        assertEquals(emptyMap<Key, Pending>(), PendingReactions.unconfirmed(pending, { echoed }, me))
        // Refused: the chip is the room's copy again.
        val back = PendingReactions.settle(pending, key, 1)
        assertSame(msg, PendingReactions.apply(listOf(msg), back, me).single())
        // An older tap's answer does not undo a newer tap.
        val newer = mapOf(key to Pending(false, 2))
        assertEquals(newer, PendingReactions.settle(newer, key, 1))
    }
}
