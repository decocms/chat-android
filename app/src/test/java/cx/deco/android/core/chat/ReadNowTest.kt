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
            Me.Wait(bookId = "r1", ref = "m7", thread = "t2"),
            Me.Wait(bookId = "r2", ref = "ut1", thread = "t1"),
        ),
    )

    @Test fun onlyTheOpenedConversationGoes_withItsMentions() {
        val read = ReadNow.apply(me, "r1", "t1")
        assertEquals(mapOf("r1" to mapOf(MAIN_THREAD to 1), "r2" to mapOf("t1" to 1)), read.counts)
        // decocms/chat#1515: its mention (m) is read with it; another thread's stays.
        assertEquals(listOf("r1:m7", "r2:ut1"), read.waits.map { it.id })
        // A room's or a DM's main the same way; its room's last number takes the room out.
        assertEquals(mapOf("r2" to mapOf("t1" to 1)), ReadNow.apply(read, "r1", MAIN_THREAD).counts)
    }

    @Test fun aSuggestionOrNothingCountedChangesNothing() {
        assertSame(me, ReadNow.apply(me, "r1", "pre:x"))
        assertSame(me, ReadNow.apply(me, "r3", "t1"))
    }

    @Test fun backToTheThreadsListDrawsItReadInItsPlace() {
        // msg 3922's room, newest first (decocms/chat#1523: unread plays no part in the order); 4 is opened and read:
        // it stays where it was.
        val threads = (1..5).map { InboxThread(bookId = "r", thread = "t$it", ts = (10 - it).toDouble(), why = listOf("wrote")) }
        val before = Me(email = "me", counts = mapOf("r" to mapOf("t3" to 1, "t4" to 1)))
        assertEquals(listOf("t1", "t2", "t3", "t4", "t5"), ThreadInbox.rows(threads, before).map { it.item.thread })
        assertEquals(listOf("t1", "t2", "t3", "t4", "t5"), ThreadInbox.rows(threads, ReadNow.apply(before, "r", "t4")).map { it.item.thread })
    }

    @Test fun aPageOnItsWayKeepsTheOrderDrawn_aNewRowGoesToItsPlace() {
        // decocms/chat#1516: /api/me moved t5 up (newer now); its page is on its way, so the list keeps 1..4 and t5's
        // drawn place. A row that was not drawn (t6) goes where it sorts.
        val threads = (1..6).map { InboxThread(bookId = "r", thread = "t$it", ts = (10 - it).toDouble(), why = listOf("wrote")) }
        val drawn = ThreadInbox.lines(ThreadInbox.rows(threads.take(5), Me(email = "me")), emptyList())
        val held = drawn.withIndex().associate { (i, line) -> line.key to i }
        val newer = threads.map {
            when (it.thread) {
                "t5" -> it.copy(ts = 20.0)
                "t6" -> it.copy(ts = 9.5)
                else -> it
            }
        }
        val now = ThreadInbox.lines(ThreadInbox.rows(newer, Me(email = "me")), emptyList())
        assertEquals(listOf("t5", "t6", "t1", "t2", "t3", "t4"), now.map { (it as ThreadInbox.Line.Thread).row.item.thread })
        assertEquals(
            listOf("t1", "t6", "t2", "t3", "t4", "t5"),
            ThreadInbox.hold(now, held).map { (it as ThreadInbox.Line.Thread).row.item.thread },
        )
    }
}
