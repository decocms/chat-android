package cx.deco.android.core.chat

import cx.deco.android.features.home.ThreadInbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** decocms/chat#1504: opening a conversation reads it at once (web session.ts `readNow`, optimisticWaits.hideUnread). */
class ReadNowTest {
    private val me = Me(
        email = "me",
        counts = mapOf("r1" to mapOf("t1" to 2, MAIN_THREAD to 1), "r2" to mapOf("t1" to 1)),
        waits = listOf(
            Me.Wait(bookId = "r1", ref = "ut1", thread = "t1"),
            Me.Wait(bookId = "r1", ref = "m5", thread = "t1"),
            Me.Wait(bookId = "r2", ref = "ut1", thread = "t1"),
        ),
    )

    @Test fun onlyTheOpenedConversationGoes_anAskInItStays() {
        val read = ReadNow.apply(me, "r1", "t1")
        assertEquals(mapOf("r1" to mapOf(MAIN_THREAD to 1), "r2" to mapOf("t1" to 1)), read.counts)
        assertEquals(listOf("r1:m5", "r2:ut1"), read.waits.map { it.id })
        // A room's or a DM's main the same way; its room's last number takes the room out.
        assertEquals(mapOf("r2" to mapOf("t1" to 1)), ReadNow.apply(read, "r1", MAIN_THREAD).counts)
    }

    @Test fun aSuggestionOrNothingCountedChangesNothing() {
        assertSame(me, ReadNow.apply(me, "r1", "pre:x"))
        assertSame(me, ReadNow.apply(me, "r3", "t1"))
    }

    @Test fun backToTheThreadsListDrawsItReadInItsPlace() {
        // msg 3922's room: unread 3 and 4, then 1, 2, 5 (newest first); 4 is opened and read.
        val threads = (1..5).map { InboxThread(bookId = "r", thread = "t$it", ts = (10 - it).toDouble(), why = listOf("wrote")) }
        val before = Me(email = "me", counts = mapOf("r" to mapOf("t3" to 1, "t4" to 1)))
        assertEquals(listOf("t3", "t4", "t1", "t2", "t5"), ThreadInbox.rows(threads, before).map { it.item.thread })
        assertEquals(listOf("t3", "t1", "t2", "t4", "t5"), ThreadInbox.rows(threads, ReadNow.apply(before, "r", "t4")).map { it.item.thread })
    }
}
