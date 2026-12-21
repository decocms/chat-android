package cx.deco.android.core.chat

import cx.deco.android.features.home.ThreadInbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** web shared/state/select.ts `threadBold` (decocms/chat#1535, scripts/state-facts.test.ts "thread bold"). */
class ThreadBoldTest {
    @Test fun newSinceYourReadPointRedNumberAndDismissed() {
        assertTrue(ThreadBold.bold(red = 0, lastId = 9, readId = 5))
        assertFalse(ThreadBold.bold(red = 0, lastId = 9, readId = 9))
        assertTrue(ThreadBold.bold(red = 1, lastId = 9, readId = 9))
        assertFalse(ThreadBold.bold(red = 1, lastId = 9, readId = 5, dismissed = true))
    }

    private val bruno = InboxThread.Last(id = 9, author = "bruno@x.com", text = "revisei")
    private fun thread(last: InboxThread.Last, readId: Long?) =
        InboxThread(bookId = "r", room = "Room", thread = "t1", title = "Plano", last = last, ts = 1.0, readId = readId)
    private fun bold(item: InboxThread, reads: Map<String, Long> = emptyMap()) =
        ThreadInbox.rows(listOf(item), Me(email = "me@x.com"), reads = reads).single().unread

    @Test fun threadsListUsesTheReadPoint() {
        // New for you with no red number: bold (the list drew only the red number before).
        assertTrue(bold(thread(bruno, readId = 5)))
        assertFalse(bold(thread(bruno, readId = 9)))
        // A row from before read_id, and your own last line, are read; your agent's line is news.
        assertFalse(bold(thread(bruno, readId = null)))
        assertFalse(bold(thread(bruno.copy(author = "me@x.com"), readId = 2)))
        assertTrue(bold(thread(bruno.copy(author = "me@x.com", kind = "agent"), readId = 2)))
    }

    @Test fun readingHereIsPlainAtOnceUntilThePageCatchesUp() {
        assertFalse(bold(thread(bruno, readId = 5), reads = mapOf("r/t1" to 9L)))
        // A newer line after the read is new again.
        assertTrue(bold(thread(bruno.copy(id = 12), readId = 5), reads = mapOf("r/t1" to 9L)))
        assertEquals(9L, thread(bruno, readId = null).readPoint("me@x.com"))
    }
}
