package cx.deco.android.navigation

import cx.deco.android.core.Prefs
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.resume-thread: the cases of web navigation/recent.ts `visits` and application/services.ts `resumeRoom`. */
class ThreadVisitsTest {
    private class MapStore : Prefs.Store {
        val map = mutableMapOf<String, String?>()
        override fun string(key: String) = map[key]
        override fun putString(key: String, value: String?) { map[key] = value }
        override fun bool(key: String) = false
        override fun putBool(key: String, value: Boolean) = Unit
    }

    private var clock = 1_000L
    private val store = MapStore()
    private fun visits() = ThreadVisits(store) { clock++ }

    @Test fun theLastThreadOnScreenIsKept_perAccount_andOutlivesTheApp() {
        val v = visits()
        v.enter("me@x", "r1", "t1")
        v.enter("me@x", "r1", "t2")
        v.enter("other@x", "r1", "t9")
        val restarted = visits()
        assertEquals("t2", restarted.last("me@x", "r1"))
        assertEquals("t9", restarted.last("other@x", "r1"))
        // Two instances (the shell's and a room screen's) see each other's visits.
        v.enter("me@x", "r1", "t3")
        assertEquals("t3", restarted.last("me@x", "r1"))
        assertNull(restarted.last("me@x", "r2"))
    }

    @Test fun mainTheCallAndAThreadBeingMadeNeverResume() {
        val v = visits()
        v.enter("me", "r", "t1")
        v.enter("me", "r", "pre:abc")
        v.enter("me", "r", "call")
        assertEquals("t1", v.last("me", "r"))
        v.enter("me", "r", MAIN_THREAD)
        assertNull(v.last("me", "r"))
    }

    @Test fun onlyTheNewestRoomsAreKept() {
        val v = visits()
        repeat(ThreadVisits.ROOMS_KEPT + 1) { v.enter("me", "r$it", "t") }
        assertNull(visits().last("me", "r0"))
        assertEquals("t", visits().last("me", "r${ThreadVisits.ROOMS_KEPT}"))
    }

    @Test fun aRoomOpenedByItselfResumes_aLinkGoesWhereItSays() {
        assertEquals(Room("r", "t1", resumed = true), ThreadVisits.resume(Room("r"), null, "t1"))
        assertEquals(Room("r", "t2"), ThreadVisits.resume(Room("r", "t2"), null, "t1"))
        assertEquals(Room("r", messageId = 5), ThreadVisits.resume(Room("r", messageId = 5), null, "t1"))
        assertEquals(Room("r", pane = "doc"), ThreadVisits.resume(Room("r", pane = "doc"), null, "t1"))
        assertEquals(Room("r"), ThreadVisits.resume(Room("r"), null, null))
        // The room on screen again (a rail tap on it) goes to its main conversation, as before.
        assertEquals(Room("r"), ThreadVisits.resume(Room("r"), Room("r", "t1"), "t1"))
    }

    @Test fun aResumedThreadDeletedMeanwhileGivesWayToMain() {
        val live = RoomState(loaded = true, epics = listOf(Epic("t1")))
        assertFalse(ThreadVisits.gone(true, "t1", live))
        assertTrue(ThreadVisits.gone(true, "t2", live))
        assertFalse(ThreadVisits.gone(false, "t2", live))
        assertFalse(ThreadVisits.gone(true, "t2", live.copy(cached = true)))
        assertFalse(ThreadVisits.gone(true, "t2", RoomState()))
    }

    @Test fun everyRoomOpenedFromTheListsStaysBesideThem() {
        var beside = ShellNav.besideHome(emptyList(), "a", wide = true)
        beside = ShellNav.besideHome(beside, "b", wide = true)
        assertTrue(ShellNav.homeBeside(ShellNav.WIDE_DP, Room("a"), beside))
        assertTrue(ShellNav.homeBeside(ShellNav.WIDE_DP, Room("b"), beside))
        assertFalse(ShellNav.homeBeside(ShellNav.WIDE_DP - 1, Room("a"), beside))
        assertFalse(ShellNav.homeBeside(ShellNav.WIDE_DP, Room("c"), beside))
        assertEquals(listOf("b"), ShellNav.besideHome(beside, "a", wide = false))
    }
}
