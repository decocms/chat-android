package cx.deco.android.core.chat

import cx.deco.android.features.home.ThreadInbox
import cx.deco.android.features.home.homeRooms
import org.junit.Assert.assertEquals
import org.junit.Test

/** inbox.send-to-top: the same cases as web home/personal.ts `sent` and threadInbox.ts `activity`. */
class SentActivityTest {
    private val books = listOf(Book("a", updatedAt = 3_000.0), Book("b", updatedAt = 2_000.0), Book("c", updatedAt = 1_000.0))

    @Test fun aSendMovesTheRoomToTheTop_evenWithTheClockBehind() {
        val activity = SentActivity.bump(emptyMap(), books, "c", MAIN_THREAD, now = 500.0)
        val me = Me(email = "me", books = SentActivity.books(books, activity))
        assertEquals(listOf("c", "a", "b"), homeRooms(me).map { it.id })
        // A later read of /api/me without the send yet cannot move it back down.
        assertEquals(listOf("c", "a", "b"), homeRooms(Me(email = "me", books = SentActivity.books(books, activity))).map { it.id })
    }

    @Test fun aSecondSendGoesAboveTheFirst() {
        var activity = SentActivity.bump(emptyMap(), books, "c", MAIN_THREAD, now = 500.0)
        activity = SentActivity.bump(activity, SentActivity.books(books, activity), "b", "t1", now = 600.0)
        assertEquals(listOf("b", "c", "a"), homeRooms(Me(email = "me", books = SentActivity.books(books, activity))).map { it.id })
    }

    @Test fun theInboxThreadGoesToTheTop_unreadOrNot() {
        val threads = listOf(
            InboxThread(bookId = "a", thread = "t1", ts = 3_000.0),
            InboxThread(bookId = "b", thread = "t2", ts = 2_000.0),
            InboxThread(bookId = "c", thread = "t3", ts = 1_000.0),
        )
        val me = Me(email = "me", counts = mapOf("b" to mapOf("t2" to 1)))
        val activity = SentActivity.bump(emptyMap(), books, "c", "t3", now = 500.0)
        val rows = ThreadInbox.rows(SentActivity.threads(threads, activity), me)
        // decocms/chat#1523: the newest first, unread or not.
        assertEquals(listOf("t3", "t1", "t2"), rows.map { it.item.thread })
    }
}
