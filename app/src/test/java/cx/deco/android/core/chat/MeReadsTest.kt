package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The same cases as chat-desktop#379 `me_pokes_wait_for_the_gap` and `spread_stays_under_its_max`. */
class MeReadsTest {
    private val t0 = 1_000_000L
    private val wait = MeReads.POKE_WAIT_MS
    private val gap = MeReads.GAP_MS

    @Test fun theFirstPokeWithNoReadYetWaitsThePokeWait() {
        assertEquals(t0 + wait, MeReads.pokeDue(t0, null, null))
    }

    @Test fun aReadAlreadyDueStays_aBurstIsOneRead() {
        val due = t0 + wait
        assertEquals(due, MeReads.pokeDue(t0 + wait / 2, due, null))
        assertEquals(due, MeReads.pokeDue(t0 + wait / 2, due, t0 - 100))
    }

    @Test fun rightAfterAReadNotBeforeTheGap() {
        assertEquals(t0 + gap, MeReads.pokeDue(t0 + wait, null, t0))
    }

    @Test fun longAfterAReadThePokeWait() {
        val late = t0 + gap * 4
        assertEquals(late + wait, MeReads.pokeDue(late, null, t0))
    }

    @Test fun anAlertReadsNow_butNotBeforeTheGap_andNeverLaterThanAReadAlreadyDue() {
        val late = t0 + gap * 4
        assertEquals(late, MeReads.alertDue(late, null, t0))
        assertEquals(late, MeReads.alertDue(late, null, null))
        assertEquals(t0 + gap, MeReads.alertDue(t0, null, t0))
        assertEquals(t0 + wait, MeReads.alertDue(t0, t0 + wait, t0))
    }

    @Test fun aStreamOfPokesReadsAtMostOncePerGap() {
        // A poke every 100 ms for 6 s: before, a read every 300 ms + its round trip (~20 reads).
        var due: Long? = null
        var last: Long? = null
        var reads = 0
        for (ms in 0L until 6_000L step 100L) {
            val now = t0 + ms
            if (due != null && now >= due) {
                due = null
                last = now
                reads++
            }
            due = MeReads.pokeDue(now, due, last)
        }
        assertTrue("$reads reads in 6 s", reads in 1..4)
    }

    @Test fun spreadStaysUnderItsMax() {
        val random = Random(7)
        repeat(1_000) {
            val s = MeReads.spread(MeReads.RECONNECT_SPREAD_MS, random)
            assertTrue("$s", s in 0 until MeReads.RECONNECT_SPREAD_MS)
        }
        assertEquals(0L, MeReads.spread(0))
    }

    @Test fun theSocketRetryIsJitteredHalfToOneAndAHalf() {
        val random = Random(11)
        repeat(1_000) {
            val w = RoomSocket.Backoff.jittered(1_000, random)
            assertTrue("$w", w in 500L until 1_500L)
        }
    }
}
