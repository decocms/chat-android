package cx.deco.android.navigation

import cx.deco.android.navigation.ShellNav.From
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.rail: the shell's model as DecoNavHost drives it (links, notifications, Back, sign-out). */
class ShellModelTest {
    private var now = 100L
    private val model = ShellModel { now++ }

    @Test fun aNotificationOpensItsThreadAndTheShellsBackGoesToTheInbox() {
        model.open(Room("design01", threadId = "e1", messageId = 3), From.Outside)
        assertEquals("e1", model.shell.value.room?.threadId)
        // RoomScreen's own Back takes the thread to the main conversation first (RoomShellTest); the shell's Back,
        // on the main conversation, then leaves for the Inbox: a notification starts with no room to return to.
        assertTrue(model.back())
        assertNull(model.shell.value.room)
        assertFalse(model.back())
    }

    @Test fun forgettingTheOpenRoomGoesToTheInboxOnItsFirstTab() {
        model.open(Room("design01"), From.Rail)
        val asked = model.homeAsked.value
        model.forget("other001")
        assertEquals("design01", model.shell.value.room?.roomId)
        assertEquals(asked, model.homeAsked.value)
        model.forget("design01")
        assertNull(model.shell.value.room)
        assertTrue(model.homeAsked.value > asked)
    }

    @Test fun twoAsksInTheSameMillisecondStillDiffer() {
        val frozen = ShellModel { 500L }
        frozen.open(Room("design01", threadId = "e1"), From.Outside)
        val first = frozen.shell.value.room!!.asked
        frozen.open(Room("design01", threadId = "e2"), From.Outside)
        assertTrue(frozen.shell.value.room!!.asked > first)
        assertEquals("e2", frozen.shell.value.room?.threadId)
    }

    @Test fun theCubeAsksTheInboxTabAgain() {
        val before = model.homeAsked.value
        model.open(Room("design01"), From.Rail)
        model.home()
        assertNull(model.shell.value.room)
        assertTrue(model.homeAsked.value > before)
    }

    @Test fun signingOutForgetsTheRoomsAndCloses() {
        model.open(Room("design01"), From.Rail)
        model.stores.owner("design01")
        model.reset()
        assertNull(model.shell.value.room)
        assertEquals(emptyList<String>(), model.stores.rooms)
    }
}
