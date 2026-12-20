package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Test

/** The phone bar's numbers come from one count: the same cases as web scripts/needs-you.test.ts (decocms/chat #1503). */
class TabCountsTest {
    private val dm = "dm" + "1".repeat(20)
    private val inbox = "si" + "2".repeat(20)
    private val group = "eeeeeeeeeeee"
    private val room = "aaaaaaaaaaaa"

    private fun me(counts: Map<String, Map<String, Int>>?, waits: List<Me.Wait> = emptyList()) =
        Me(email = "a@b.c", books = listOf(Book(id = group, group = true)), counts = counts, waits = waits)

    @Test fun nothingUnread() {
        assertEquals(TabCounts(), tabCounts(me(emptyMap())))
        assertEquals(0, tabCounts(null).inbox)
    }

    @Test fun eachTabCountsItsOwn_andInboxSumsThem() {
        val tabs = tabCounts(
            me(
                mapOf(
                    room to mapOf("main" to 1, "t0000001" to 1, "t0000002" to 1),
                    "bbbbbbbbbbbb" to mapOf("main" to 1),
                    dm to mapOf("main" to 1, "t0000003" to 1),
                    group to mapOf("main" to 1),
                ),
            ),
        )
        assertEquals(TabCounts(threads = 3, rooms = 2, dms = 2), tabs)
        assertEquals(7, tabs.inbox)
    }

    @Test fun smartInboxMainIsInNoTab_itsThreadsAreThreads() {
        val tabs = tabCounts(me(mapOf(inbox to mapOf("main" to 1, "t0000004" to 1))))
        assertEquals(TabCounts(threads = 1), tabs)
        assertEquals(1, tabs.inbox)
    }

    @Test fun aReadRoomLeavesSalasAndInbox() {
        val before = tabCounts(me(mapOf(room to mapOf("main" to 1), dm to mapOf("main" to 1))))
        val after = tabCounts(me(mapOf(dm to mapOf("main" to 1))))
        assertEquals(1, before.rooms)
        assertEquals(2, before.inbox)
        assertEquals(0, after.rooms)
        assertEquals(1, after.inbox)
    }

    /** An older server without counts: 1 per conversation with a u wait; mentions and to-dos count nothing. */
    @Test fun withoutCounts_onlyUnreadWaits() {
        val waits = listOf(
            Me.Wait(bookId = room, ref = "u1", thread = "t0000001"),
            Me.Wait(bookId = room, ref = "u2", thread = "t0000001"),
            Me.Wait(bookId = room, ref = "m3", thread = "t0000002"),
            Me.Wait(bookId = dm, ref = "u4"),
            Me.Wait(bookId = room, ref = "t5"),
        )
        assertEquals(TabCounts(threads = 1, dms = 1), tabCounts(me(null, waits)))
    }
}
