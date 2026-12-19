package cx.deco.android.features.notifications

import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** notifications.app-icon: web notifications/appBadge.ts (`appBadgeCount`, `createAppBadge`) and its test. */
class AppBadgeTest {
    @Test fun theNumberIsTheSumOfCounts_notTheLengthOfWaits() {
        val waits = (1..5).map { Me.Wait(bookId = "a", ref = "m$it", thread = "t1") }
        val me = Me(email = "me", waits = waits, counts = mapOf("a" to mapOf("t1" to 3, "t2" to 1), "b" to mapOf("main" to 1, "t3" to 0)))
        assertEquals(3, AppBadge.count(me))
    }

    @Test fun signedOutOrNothingUnreadIsZero() {
        assertEquals(0, AppBadge.count(null))
        assertEquals(0, AppBadge.count(Me(email = "me", counts = emptyMap())))
    }

    @Test fun changesOnlyWhenTheNumberChanges_andZeroClears() {
        val gate = AppBadge.Gate()
        assertEquals(3, gate.next(3))
        assertNull(gate.next(3))
        assertEquals(1, gate.next(1))
        assertEquals(0, gate.next(0))
        assertNull(gate.next(0))
        assertNull(gate.next(-2)) // negative is 0, already shown
    }

    @Test fun afterSignOutTheNextNumberIsAppliedAgain() {
        val gate = AppBadge.Gate()
        assertEquals(0, gate.next(0))
        gate.reset()
        assertEquals(0, gate.next(0))
    }
}
