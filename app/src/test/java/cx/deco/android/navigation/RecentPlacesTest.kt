package cx.deco.android.navigation

import cx.deco.android.core.Prefs
import cx.deco.android.navigation.RecentPlaces.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.search-recent: the cases of web navigation/recent.ts `place` and application/services.ts `recentPlaces`. */
class RecentPlacesTest {
    private class MapStore : Prefs.Store {
        val map = mutableMapOf<String, String?>()
        override fun string(key: String) = map[key]
        override fun putString(key: String, value: String?) { map[key] = value }
        override fun bool(key: String) = false
        override fun putBool(key: String, value: Boolean) = Unit
    }

    @Test fun newestFirst_dedupedByRoomAndThread_withTheLatestNames() {
        var list = emptyList<Place>()
        list = RecentPlaces.record(list, Place("r1", "main", "Sala"))
        list = RecentPlaces.record(list, Place("r1", "t1", "Sala", "Bug"))
        list = RecentPlaces.record(list, Place("r1", "main", "Sala nova"))
        assertEquals(listOf(Place("r1", "main", "Sala nova"), Place("r1", "t1", "Sala", "Bug")), list)
    }

    @Test fun keepsTen() {
        var list = emptyList<Place>()
        repeat(12) { list = RecentPlaces.record(list, Place("r$it", "main")) }
        assertEquals(RecentPlaces.KEPT, list.size)
        assertEquals("r11", list.first().roomId)
        assertEquals("r2", list.last().roomId)
    }

    @Test fun callAndPendingThreadsAreNotPlaces() {
        val list = listOf(Place("r1", "main"))
        assertEquals(list, RecentPlaces.record(list, Place("r2", "call")))
        assertEquals(list, RecentPlaces.record(list, Place("r2", "pre:abc")))
    }

    @Test fun theSearchShowsThree_withoutThePlaceOnScreen() {
        val list = listOf(Place("r1", "t2"), Place("r2", "main"), Place("r1", "t1"), Place("r3", "main"), Place("r4", "main"))
        // r1 on screen: its newest place (t2) is the one on screen; its older thread stays.
        assertEquals(listOf(Place("r2", "main"), Place("r1", "t1"), Place("r3", "main")), RecentPlaces.recent(list, "r1"))
        // Nothing on screen (the home): the first three.
        assertEquals(list.take(3), RecentPlaces.recent(list, null))
    }

    @Test fun perAccount_andForgottenOnSignOut() {
        val store = MapStore()
        val places = RecentPlaces(store)
        places.enter("me@x", Place("r1", "main", "Sala"))
        places.enter("other@x", Place("r9", "main", "Outra"))
        assertEquals(listOf(Place("r1", "main", "Sala")), RecentPlaces(store).places("me@x"))
        places.forget("me@x")
        assertTrue(places.places("me@x").isEmpty())
        assertEquals(1, places.places("other@x").size)
        places.enter("", Place("r1", "main"))
        assertTrue(places.places("").isEmpty())
    }

    /** The shell's top search (web SearchPalette `recentRow`): focused and empty lists Recentes; the search key opens the first. */
    @Test fun topSearch_focusedAndEmptyListsThem_andTheSearchKeyOpensTheFirst() {
        val recent = listOf(Place("r1", "main"), Place("r2", "t"))
        assertTrue(RecentPlaces.shown(focused = true, query = "", recent = recent))
        assertTrue(RecentPlaces.shown(focused = true, query = "  ", recent = recent))
        assertFalse(RecentPlaces.shown(focused = false, query = "", recent = recent))
        assertFalse(RecentPlaces.shown(focused = true, query = "sa", recent = recent))
        assertFalse(RecentPlaces.shown(focused = true, query = "", recent = emptyList()))
        assertEquals(Place("r1", "main"), RecentPlaces.onSearchKey("", recent))
        assertEquals(null, RecentPlaces.onSearchKey("sa", recent))
        assertEquals(null, RecentPlaces.onSearchKey("", emptyList()))
    }
}
