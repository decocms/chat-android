package cx.deco.android.navigation

import cx.deco.android.core.chat.MAIN_THREAD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** web services.ts `roomHome` (decocms/chat#1522): a room opened by itself opens on its threads list. */
class RoomHomeTest {
    private fun home(target: Room) = ShellNav.roomHome(target, me = null)

    @Test fun aRoomByItselfOpensOnItsThreadsList() {
        assertTrue(home(Room("b1e9be13fb69")).threads)
    }

    @Test fun aPlaceNamedGoesThere() {
        assertFalse(home(Room("b1e9be13fb69", threadId = "e1")).threads)
        assertFalse(home(Room("b1e9be13fb69", threadId = MAIN_THREAD)).threads)
        assertFalse(home(Room("b1e9be13fb69", messageId = 7)).threads)
        assertFalse(home(Room("b1e9be13fb69", pane = "doc")).threads)
        assertFalse(home(Room("b1e9be13fb69", fileId = "f1")).threads)
        assertFalse(home(Room("b1e9be13fb69", workspace = true)).threads)
    }

    @Test fun dmsAndTheSmartInboxHaveNoList() {
        val dm = Room("dm" + "0".repeat(20))
        assertEquals(dm, home(dm))
        val inbox = Room("si" + "0".repeat(20))
        assertEquals(inbox, home(inbox))
    }
}
