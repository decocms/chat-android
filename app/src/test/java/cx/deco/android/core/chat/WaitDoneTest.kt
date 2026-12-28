package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** composer.wait-done: web waits/doneAction.ts (doneActions, firstDone) and state/intents.ts `resolve` (decocms/chat#1534). */
class WaitDoneTest {
    private val room = "aaaaaaaaaaaa"
    private fun wait(ref: String, thread: String? = "tA1", ts: Double = 0.0, book: String = room) =
        Me.Wait(bookId = book, ref = ref, thread = thread, ts = ts)

    @Test fun aMessageForYouIsResponderThenFeitoWithUndo() {
        val actions = WaitDone.actions(wait("m12"))
        assertEquals(listOf(WaitDone.Label.Reply, WaitDone.Label.Done), actions.map { it.label })
        assertEquals(WaitDone.Effect.Compose, actions[0].effect)
        assertTrue(actions[0].primary)
        assertEquals(WaitDone.Effect.Resolve(undo = true), actions[1].effect)
        assertTrue(actions[1].check)
        assertEquals(actions.map { it.label }, WaitDone.actions(wait("b7")).map { it.label })
    }

    @Test fun aTaskInReviewHasNoCardAndNoActions() {
        // "Pedido de ok" (decocms/chat#1660): a t is the chip's, not the bar's.
        assertTrue(WaitDone.actions(wait("tT9")).isEmpty())
        assertNull(WaitDone.first(listOf(wait("tT9"))))
        assertEquals("m1", WaitDone.first(listOf(wait("tT9", ts = 0.1), wait("m1", ts = 5.0)))?.ref)
    }

    private fun review(ref: String, about: String?, text: String = "Ship it") = wait(ref).copy(about = about, text = text)

    @Test fun reviewJumpsAreTheTsWithAMessage_oldestAskFirst() {
        val waits = listOf(
            review("tB", """{"agent":"claude","msg":90}"""),
            wait("m5"),
            review("tA", """{"agent":"codex","msg":12}"""),
            review("tOld", null),
            review("tNoMsg", """{"agent":"claude"}"""),
            review("tBad", """{"msg":"7"}"""),
            review("tZero", """{"msg":0}"""),
        )
        val jumps = WaitDone.reviewJumps(waits)
        assertEquals(listOf("tA" to 12L, "tB" to 90L), jumps.map { it.wait.ref to it.msg })
        assertTrue(WaitDone.reviewJumps(listOf(wait("m1"), review("tOld", null))).isEmpty())
    }

    @Test fun theThreadsWaitsIncludeItsReviews() {
        val me = Me(email = "me@x.com", waits = listOf(wait("m1"), review("tT", """{"msg":3}"""), wait("e2"), wait("u4")))
        assertEquals(listOf("m1", "tT"), WaitDone.of(me, room, "tA1").map { it.ref })
    }

    @Test fun reviewChipSaysWhoAndWhatForOne_andHowManyForMore() {
        val one = WaitDone.reviewJumps(listOf(review("tA", """{"agent":"claude","msg":12}""", text = "  Fix   the login ")))
        assertEquals(WaitDone.ReviewChip.One("Claude", "Fix the login"), WaitDone.reviewChip(one))
        val nobody = WaitDone.reviewJumps(listOf(review("tA", """{"msg":12}""")))
        assertEquals(WaitDone.ReviewChip.One(null, "Ship it"), WaitDone.reviewChip(nobody))
        val two = WaitDone.reviewJumps(listOf(review("tA", """{"msg":12}"""), review("tB", """{"agent":"claude","msg":3}""")))
        assertEquals(WaitDone.ReviewChip.Many(2), WaitDone.reviewChip(two))
        assertNull(WaitDone.reviewChip(emptyList()))
    }

    @Test fun eachTapGoesToTheNextAsk_andWraps() {
        val jumps = WaitDone.reviewJumps(listOf(review("tB", """{"msg":90}"""), review("tA", """{"msg":12}""")))
        var at = 0
        val went = (1..3).map { WaitDone.jump(jumps, at)!!.also { at = it.second }.first }
        assertEquals(listOf(12L, 90L, 12L), went)
        assertNull(WaitDone.jump(emptyList(), 0))
        // "Ver" before the first tap and after a full round; "Próximo" in between. One ask is always "Ver".
        assertEquals(false, WaitDone.jumpHintNext(jumps, 0))
        assertEquals(true, WaitDone.jumpHintNext(jumps, 1))
        assertEquals(false, WaitDone.jumpHintNext(jumps.take(1), 0))
        assertEquals(12L, WaitDone.jump(jumps.take(1), 0)!!.first)
        assertEquals(0, WaitDone.jump(jumps.take(1), 0)!!.second)
    }

    @Test fun otherKindsAreNotTheBars() {
        assertTrue(WaitDone.actions(wait("u1")).isEmpty())
        assertTrue(WaitDone.actions(wait("a3")).isEmpty())
        assertNull(WaitDone.first(listOf(wait("u1"), wait("e2"), wait("a3"))))
    }

    @Test fun theBarShowsTheHighestKindThenTheOldest() {
        val waits = listOf(wait("m2", ts = 1.0), wait("tT", ts = 0.1), wait("m1", ts = 0.5), wait("b5", ts = 9.0))
        assertEquals("b5", WaitDone.first(waits)?.ref)
        assertEquals("m1", WaitDone.first(waits.filter { it.ref != "b5" })?.ref)
    }

    @Test fun theThreadsWaitsOnly() {
        val me = Me(email = "me@x.com", waits = listOf(wait("m1"), wait("m2", thread = null), wait("m3", book = "bbbbbbbbbbbb"), wait("u4")))
        assertEquals(listOf("m1"), WaitDone.of(me, room, "tA1").map { it.ref })
        assertEquals(listOf("m2"), WaitDone.of(me, room, MAIN_THREAD).map { it.ref })
    }

    @Test fun aHiddenWaitLeavesEveryListAndComesBackOnRefusal() {
        val m = wait("m1")
        val me = Me(email = "me@x.com", waits = listOf(m, wait("tT")))
        val hidden = HiddenWaits.apply(me, setOf(m.id))
        assertEquals(listOf("tT"), hidden.waits.map { it.ref })
        assertSame(me, HiddenWaits.apply(me, emptySet()))
        assertEquals(listOf("tT", "m1"), HiddenWaits.restore(hidden, m).waits.map { it.ref })
        // Brought back once, never twice.
        assertSame(me, HiddenWaits.restore(me, m))
    }

    @Test fun aSentOneStaysHiddenUntilApiMeNoLongerHasIt() {
        val m = wait("m1")
        assertEquals(setOf(m.id), HiddenWaits.pending(setOf(m.id), listOf(m)))
        assertTrue(HiddenWaits.pending(setOf(m.id), emptyList()).isEmpty())
    }
}
