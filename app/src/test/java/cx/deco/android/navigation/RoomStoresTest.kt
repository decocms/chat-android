package cx.deco.android.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.rail: switching rooms keeps each room's ViewModels; only the oldest beyond [RoomStores.KEEP] close. */
class RoomStoresTest {
    private class Probe : ViewModel() {
        var cleared = false
        override fun onCleared() { cleared = true }
    }

    private fun probe(stores: RoomStores, room: String): Probe =
        ViewModelProvider.create(stores.owner(room), viewModelFactory { initializer { Probe() } })[Probe::class]

    @Test fun aRoomComingBackFindsItsOwnModels() {
        val stores = RoomStores(keep = 3)
        val a = probe(stores, "a")
        val b = probe(stores, "b")
        assertNotSame(a, b)
        assertSame(a, probe(stores, "a"))
        assertEquals(emptyList<String>(), stores.trim())
        assertFalse(a.cleared)
    }

    @Test fun theOldestRoomBeyondKeepClosesNotTheOneInUse() {
        val stores = RoomStores(keep = 2)
        val a = probe(stores, "a")
        val b = probe(stores, "b")
        val c = probe(stores, "c")
        probe(stores, "a") // a used again: b is now the oldest
        assertEquals(listOf("b"), stores.trim(protect = setOf("a")))
        assertTrue(b.cleared)
        assertFalse(a.cleared)
        assertFalse(c.cleared)
        // b opens again with new models (the room redraws from the device's copy).
        assertNotSame(b, probe(stores, "b"))
    }

    @Test fun theProtectedRoomIsKeptEvenWhenOldest() {
        val stores = RoomStores(keep = 1)
        val a = probe(stores, "a")
        val b = probe(stores, "b")
        assertEquals(listOf("b"), stores.trim(protect = setOf("a")))
        assertFalse(a.cleared)
        assertTrue(b.cleared)
    }

    @Test fun clearClosesEveryRoom() {
        val stores = RoomStores()
        val a = probe(stores, "a")
        val b = probe(stores, "b")
        stores.clear()
        assertTrue(a.cleared && b.cleared)
        assertEquals(emptyList<String>(), stores.rooms)
    }
}
