package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every red number comes from one count ([Me.counted]): the same cases as web scripts/needs-you.test.ts and
 * state-facts.test.ts (decocms/chat #1503, #1509).
 */
class TabCountsTest {
    private val dm = "dm" + "1".repeat(20)
    private val inbox = "si" + "2".repeat(20)
    private val group = "eeeeeeeeeeee"
    private val room = "aaaaaaaaaaaa"

    private fun me(
        counts: Map<String, Map<String, Int>>?,
        waits: List<Me.Wait> = emptyList(),
        quiet: Set<String> = emptySet(),
        books: List<Book> = listOf(Book(id = group, group = true)),
    ) = Me(email = "a@b.c", books = books, counts = counts, waits = waits, quiet = quiet)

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

    /** The smart Inbox is in no tab: its main is no row of Salas or DMs, its threads no row of the Inbox. */
    @Test fun smartInboxIsInNoTab() {
        val tabs = tabCounts(me(mapOf(inbox to mapOf("main" to 1, "t0000004" to 1))))
        assertEquals(TabCounts(), tabs)
        assertEquals(0, tabs.inbox)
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

    /** decocms/chat #1509: a dismissed thread (a `thread_dismissed` wait) is in no number, not even its room's. */
    @Test fun aDismissedThreadCountsInNoNumber_notEvenItsRooms() {
        val counts = mapOf(room to mapOf("main" to 1, "t0000001" to 1))
        val wait = Me.Wait(bookId = room, ref = "ut0000001", thread = "t0000001", threadDismissed = 1)
        val dismissed = me(counts, listOf(wait))
        assertEquals(TabCounts(rooms = 1), tabCounts(dismissed))
        assertEquals(1, dismissed.waitCount(room))
        assertEquals(1, appIcon(dismissed))
        // Before, the room still counted it.
        assertEquals(2, me(counts).waitCount(room))
        assertEquals(TabCounts(threads = 1, rooms = 1), tabCounts(me(counts)))
    }

    /** decocms/chat #1509: a done thread (the Inbox's, or marked done here) and one dismissed here count nowhere. */
    @Test fun aDoneOrLocallyDismissedThreadCountsInNoNumber() {
        val counts = mapOf(room to mapOf("t0000001" to 1, "t0000002" to 1), dm to mapOf("main" to 1))
        val quiet = me(counts, quiet = setOf("$room/t0000001", "$room/t0000002"))
        assertEquals(TabCounts(dms = 1), tabCounts(quiet))
        assertEquals(0, quiet.waitCount(room))
        assertEquals(0, Rail.signals(quiet, listOf(Book(id = room))).waits)
        // A room's main always counts, whatever is quiet.
        assertEquals(1, me(counts, quiet = setOf("$dm/main")).waitCount(dm))
    }

    /** web select.ts `roomUnread`: "Marcar como lido" only with a red number or news in the main. */
    @Test fun markReadOnlyWithANumberOrMainNews() {
        val quietRoom = Book(id = room)
        assertFalse(roomUnread(me(emptyMap()), quietRoom))
        assertTrue(roomUnread(me(mapOf(room to mapOf("t0000001" to 1))), quietRoom))
        assertTrue(roomUnread(me(emptyMap()), Book(id = room, lastHumanId = 5, readId = 4)))
        assertTrue(roomUnread(me(emptyMap()), Book(id = room, lastAgentId = 5, readId = 4)))
        // A dismissed thread's number is gone, so there is nothing to read.
        val wait = Me.Wait(bookId = room, ref = "ut0000001", thread = "t0000001", threadDismissed = 1)
        assertFalse(roomUnread(me(mapOf(room to mapOf("t0000001" to 1)), listOf(wait)), quietRoom))
        // A task alone (no u) is nothing to read.
        assertFalse(roomUnread(me(null, listOf(Me.Wait(bookId = room, ref = "t9"))), quietRoom))
    }

    private fun appIcon(me: Me) = cx.deco.android.features.notifications.AppBadge.count(me)
}
