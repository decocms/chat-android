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

    @Test fun aTaskInReviewIsAprovarPedirAjusteAndDepois() {
        val actions = WaitDone.actions(wait("tT9"))
        assertEquals(listOf(WaitDone.Label.Approve, WaitDone.Label.Adjust, WaitDone.Label.Later), actions.map { it.label })
        assertEquals(WaitDone.Effect.Command("task.status", mapOf("id" to "T9", "status" to "done")), actions[0].effect)
        assertEquals(WaitDone.Effect.Adjust(WaitDone.Effect.Command("task.status", mapOf("id" to "T9", "status" to "doing"))), actions[1].effect)
        assertEquals(WaitDone.Effect.Fold, actions[2].effect)
    }

    @Test fun otherKindsAreNotTheBars() {
        assertTrue(WaitDone.actions(wait("u1")).isEmpty())
        assertTrue(WaitDone.actions(wait("a3")).isEmpty())
        assertNull(WaitDone.first(listOf(wait("u1"), wait("e2"), wait("a3"))))
    }

    @Test fun theBarShowsTheHighestKindThenTheOldest() {
        val waits = listOf(wait("m2", ts = 1.0), wait("tT", ts = 0.5), wait("m1", ts = 0.5), wait("b5", ts = 9.0))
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
