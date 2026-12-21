package cx.deco.android.core.chat

import cx.deco.android.core.chat.BroadcastRecipient.Filter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

/** dms.broadcasts, the sender's tracking: decocms/chat shared/broadcast.ts and web/features/broadcasts/model.ts. */
class BroadcastTrackTest {
    private val card = """{"root":"card","elements":{},"state":{"broadcast_track":{"v":1,"id":"b1","title":"Férias","mode":"ack","due":"2026-12-19",
        "total":5,"created_at":1700000000000,"sent_at":null,"closed_at":null,"nudged_at":1700000000000,
        "counts":{"queued":1,"failed":0,"pending":2,"done":1,"read":3,"replied":1,"dismissed":1},
        "pending":[{"email":"ana@x.com","name":"Ana","avatar":null},{"email":"bia@x.com","name":null,"avatar":2}],"rev":4}}}"""

    @Test fun readsTheTrackOfAMessagesCard() {
        val t = BroadcastTrack.of(card)!!
        assertEquals("b1", t.id)
        assertEquals(true, t.ack)
        assertEquals(4, t.counts.active)
        assertEquals(3, t.counts.waiting)
        assertEquals(0.25f, t.counts.progress, 0.001f)
        assertEquals("Ana, bia", t.waitingNames())
        assertNull(BroadcastTrack.of("""{"state":{"broadcast_track":{"v":2,"id":"b","total":1,"counts":{},"pending":[]}}}"""))
        assertNull(BroadcastTrack.of("""{"root":"card"}"""))
    }

    @Test fun lembrarWorksOnceIn24Hours() {
        val at = 1_700_000_000_000.0
        assertEquals(at.toLong() + BroadcastTrack.NUDGE_MS, BroadcastTrack.nudgeNextAt(at, at.toLong() + 1000))
        assertNull(BroadcastTrack.nudgeNextAt(at, at.toLong() + BroadcastTrack.NUDGE_MS))
        assertNull(BroadcastTrack.nudgeNextAt(null, 0))
    }

    @Test fun verTodosFiltersAndCounts() {
        val rows = listOf(
            BroadcastRecipient("a", status = "pending", bookId = "r1"),
            BroadcastRecipient("b", status = "queued"),
            BroadcastRecipient("c", status = "done", repliedAt = 1.0, doneAt = 2.0),
            BroadcastRecipient("d", status = "dismissed", bookId = "r2"),
        )
        val counts = BroadcastRecipient.counts(rows)
        assertEquals(mapOf(Filter.Pending to 2, Filter.Done to 1, Filter.Replied to 1, Filter.Out to 1), counts)
        assertEquals(Filter.Pending, BroadcastRecipient.firstFilter(counts))
        assertEquals(Filter.Done, BroadcastRecipient.firstFilter(mapOf(Filter.Done to 1)))
        assertEquals(1, BroadcastRecipient.nudgeCount(BroadcastTrack.Counts(pending = 5), rows))
        assertEquals(5, BroadcastRecipient.nudgeCount(BroadcastTrack.Counts(pending = 5), null))
        assertEquals("pending", rows[3].undismissed().status)
        assertEquals("done", rows[2].copy(status = "dismissed").undismissed().status)
        assertEquals("queued", rows[1].copy(status = "dismissed").undismissed().status)
    }

    @Test fun whenLabelIsTimeTodayWeekdayThisWeekElseTheDay() {
        val zone = ZoneOffset.UTC
        val now = 1_766_318_400_000L // 2025-12-21 12:00 UTC, a Sunday
        assertEquals("09:05", BroadcastTrack.whenLabel(now - (2 * 3600 + 55 * 60) * 1000L, false, now, zone))
        assertEquals("sex. 12:00", BroadcastTrack.whenLabel(now - 2 * 86_400_000L, false, now, zone))
        assertEquals("01/12 12:00", BroadcastTrack.whenLabel(now - 20 * 86_400_000L, false, now, zone))
    }
}
