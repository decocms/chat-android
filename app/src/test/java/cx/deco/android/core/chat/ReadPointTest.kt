package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ReadPoint: web scripts/state-facts.test.ts "read points" (decocms/chat#1537). */
class ReadPointTest {
    private val room = "aaaaaaaaaaaa"

    @Test fun theServersReadPointWhenNothingWasReadHere() {
        assertEquals(10L, ReadPoint.of(10L, emptyMap(), room))
    }

    @Test fun aReadAMomentAgoCountsBeforeApiMeHasIt() {
        // You read the room's thread up to 14 and left; /api/me still says 10: back in the room, the line goes after 14.
        val reads = mapOf("$room/tA1" to 14L)
        assertEquals(14L, ReadPoint.of(10L, reads, room))
        // /api/me caught up and went further: its read point.
        assertEquals(20L, ReadPoint.of(20L, reads, room))
    }

    @Test fun thisOpensOwnReadDoesNotHideTheLine() {
        var reads = mapOf("$room/main" to 14L)
        val opened = ReadPoint.of(10L, reads, room) // taken as the room opens
        reads = reads + ("$room/main" to 20L) // this open reads the room
        assertEquals(14L, opened)
        assertEquals(20L, ReadPoint.of(10L, reads, room))
    }

    @Test fun onlyTheRoomThatWasRead() {
        assertEquals(4L, ReadPoint.of(4L, mapOf("$room/main" to 14L), "bbbbbbbbbbbb"))
    }

    @Test fun aRoomOpenedBeforeApiMeCame() {
        assertNull(ReadPoint.of(null, emptyMap(), room))
        assertEquals(14L, ReadPoint.of(null, mapOf("$room/main" to 14L), room))
        assertEquals(0L, ReadPoint.of(0L, emptyMap(), room)) // known, never read: every line is unread
    }
}
