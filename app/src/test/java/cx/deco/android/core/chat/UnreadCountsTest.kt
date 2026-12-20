package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** inbox.wait-badges: the red number from /api/me `counts` (web shared/needsYou.ts) and an alert's (personal.ts `alerted`). */
class UnreadCountsTest {
    private val waits = listOf(
        Me.Wait(bookId = "a", ref = "m1", thread = "t1"),
        Me.Wait(bookId = "a", ref = "m2", thread = "t1"),
        Me.Wait(bookId = "a", ref = "t9"),
    )

    @Test fun theNumberIsConversationsFromCounts_notWaits() {
        val me = Me(email = "me", waits = waits, counts = mapOf("a" to mapOf("t1" to 1, "t2" to 1), "b" to mapOf("main" to 1)))
        assertEquals(2, me.waitCount("a"))
        assertEquals(1, me.threadCount("a", "t1"))
        assertEquals(0, me.threadCount("a", MAIN_THREAD))
        assertEquals(1, me.waitCount("b"))
    }

    /** An older server without counts: 1 per conversation with a `u` wait (web needsYouCounts); asks count nothing. */
    @Test fun anOlderServerWithoutCountsCountsUnreadWaits() {
        val me = Me(email = "me", waits = waits + Me.Wait(bookId = "a", ref = "u4", thread = "t2") + Me.Wait(bookId = "a", ref = "u5", thread = "t2"))
        assertEquals(1, me.waitCount("a"))
    }

    @Test fun anAlertCountsItsConversationOnce_untilAReadThatAskedAfterIt() {
        val arrived = mapOf("b/t5" to 2_000L, "a/t1" to 2_000L)
        val counts = Arrived.counts(mapOf("a" to mapOf("t1" to 1)), arrived)!!
        val me = Me(email = "me", counts = counts)
        assertEquals(1, me.waitCount("a"))
        assertEquals(1, me.threadCount("b", "t5"))
        assertEquals(1, me.waitCount("b"))
        assertTrue(Arrived.after(arrived, asked = 1_000L).isNotEmpty())
        assertTrue(Arrived.after(arrived, asked = 3_000L).isEmpty())
        assertNull(Arrived.counts(null, arrived))
    }

    @Test fun theAlertDecodesItsUnreadConversation() {
        val event = RoomEvent.parse("""{"jsonrpc":"2.0","method":"alert","params":{"book":"b","thread":"t5","msg":7,"unread":1}}""")
        assertEquals(RoomEvent.Alert("b", "t5", true), event)
        assertEquals(RoomEvent.Alert("b", "main", false), RoomEvent.parse("""{"jsonrpc":"2.0","method":"alert","params":{"book":"b","thread":"main"}}"""))
    }
}
