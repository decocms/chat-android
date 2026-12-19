package cx.deco.android.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A room opened by itself (link, notification, rail) is said, so a tablet drops the lists beside it. */
class ShellAloneTest {
    @Test fun onlyRoomsOpenedByThemselvesAreAlone() {
        val model = ShellModel(clock = { 1L })
        model.open(Room("a"), ShellNav.From.Inside)
        assertNull(model.alone.value)
        model.open(Room("a"), ShellNav.From.Outside)
        assertEquals("a", model.alone.value?.first)
        val first = model.alone.value!!.second
        model.open(Room("b"), ShellNav.From.Rail)
        assertEquals("b", model.alone.value?.first)
        model.open(Room("a"), ShellNav.From.Outside)
        assertEquals("a", model.alone.value?.first)
        assert(model.alone.value!!.second > first)
    }
}
