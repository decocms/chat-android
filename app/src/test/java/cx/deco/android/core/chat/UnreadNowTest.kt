package cx.deco.android.core.chat

import cx.deco.android.features.home.ThreadInbox
import cx.deco.android.features.home.roomUnread
import cx.deco.android.features.room.PhoneThreads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Marcar como não lida" (deco.chat thread 04b8d09e msg 6266; decocms/chat Book.markThreadUnread, web intents.ts
 * `unread`): drawn at once as the server makes it, a `u<thread>` wait and its red 1, so the row is bold until you open it.
 */
class UnreadNowTest {
    private val book = Book(id = "r1", title = "Sala", lastHumanId = 5, readId = 5)

    @Test fun aReadThreadTurnsBold_withItsRedOne() {
        val item = InboxThread(bookId = "r1", thread = "t1", ts = 1.0, why = listOf("wrote"), last = InboxThread.Last(id = 5, author = "x"))
        val before = Me(email = "me", books = listOf(book), counts = emptyMap())
        val reads = mapOf("r1/t1" to 5L)
        assertFalse(ThreadInbox.rows(listOf(item), before, reads = reads).single().unread)

        val after = UnreadNow.apply(before, "r1", "t1", ts = 9.0)
        assertEquals(mapOf("r1" to mapOf("t1" to 1)), after.counts)
        assertEquals(listOf("r1:ut1"), after.waits.map { it.id })
        assertEquals("Sala", after.waits.single().room)
        val row = ThreadInbox.rows(listOf(item), after, reads = reads).single()
        assertTrue(row.unread)
        assertEquals(1, row.red)
    }

    @Test fun anOlderServerWithoutCounts_countsTheWait() {
        val after = UnreadNow.apply(Me(email = "me"), "r1", "t1")
        assertEquals(null, after.counts)
        assertEquals(1, after.threadCount("r1", "t1"))
    }

    @Test fun aReadRoomsMainTurnsUnread_andOpeningItReadsItAgain() {
        val before = Me(email = "me", books = listOf(book), counts = emptyMap())
        assertFalse(roomUnread(before, book))
        val unread = UnreadNow.apply(before, "r1", MAIN_THREAD)
        assertTrue(roomUnread(unread, book))
        assertEquals(1, unread.waitCount("r1"))
        // Opening it (ReadNow) takes the wait and the number.
        val read = ReadNow.apply(unread, "r1", MAIN_THREAD)
        assertFalse(roomUnread(read, book))
        assertTrue(read.waits.isEmpty())
    }

    @Test fun alreadyUnreadOrASuggestionChangesNothing() {
        val unread = UnreadNow.apply(Me(email = "me", counts = emptyMap()), "r1", "t1")
        assertSame(unread, UnreadNow.apply(unread, "r1", "t1"))
        val me = Me(email = "me")
        assertSame(me, UnreadNow.apply(me, "r1", "pre:x"))
    }

    @Test fun theRoomsListReadsTheSameBold() {
        val state = RoomState(me = "me", loaded = true, epics = listOf(Epic("t1", title = "T")))
        val read = Me(email = "me", counts = emptyMap())
        assertFalse(PhoneThreads.unread(state, read, "r1", "t1"))
        assertTrue(PhoneThreads.unread(state, UnreadNow.apply(read, "r1", "t1"), "r1", "t1"))
        // The room's own copy says it too (RoomSession.drawUnread).
        assertTrue(PhoneThreads.unread(state.copy(unreadThreads = setOf("t1")), read, "r1", "t1"))
        assertEquals(PhoneThreads.unread(state, read, "r1", "t1"), PhoneThreads.all(state, read, "r1").single().unread)
    }
}
