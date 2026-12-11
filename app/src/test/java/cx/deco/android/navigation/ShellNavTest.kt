package cx.deco.android.navigation

import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.navigation.ShellNav.From
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.rail: what the phone's shell shows (rail + Inbox / room), where Back goes, and links. */
class ShellNavTest {
    private val design = "design0001"
    private val produto = "produto0002"
    private val demo = "demo00003"

    private fun open(shell: Shell, target: Room, from: From, now: Long = 1) = ShellNav.open(shell, target, from, now)

    @Test fun aDeletedRoomLeavesTheScreenAndBacksHistory() {
        // navigation.room-delete: on screen → the Inbox (web: home); elsewhere it only leaves the history.
        val shell = open(open(Shell(), Room(design), From.Rail), Room(produto), From.Inside)
        assertEquals(listOf(design), shell.history.map { it.roomId })
        assertEquals(Shell(), ShellNav.without(shell, produto))
        val kept = ShellNav.without(shell, design)
        assertEquals(produto, ShellNav.selected(kept))
        assertTrue(kept.history.isEmpty())
        assertEquals(Shell(), ShellNav.back(kept))
        assertEquals(shell, ShellNav.without(shell, demo))
    }

    @Test fun nothingSelectedIsTheInboxAndBackThereLeavesTheApp() {
        val shell = Shell()
        assertNull(ShellNav.selected(shell))
        assertNull(ShellNav.back(shell))
        assertTrue(ShellNav.railVisible(400, shell.room, focused = false))
    }

    @Test fun aRailTapSelectsTheRoomAndReplacesWhatWasThere() {
        var shell = open(Shell(), Room(design), From.Rail, now = 10)
        assertEquals(design, ShellNav.selected(shell))
        assertEquals(10L, shell.room?.asked)
        shell = open(shell, Room(produto), From.Rail, now = 11)
        assertEquals(produto, ShellNav.selected(shell))
        // Rail taps don't stack: Back on the main conversation goes to the Inbox.
        assertEquals(Shell(), ShellNav.back(shell))
    }

    @Test fun onAPhoneARoomFillsTheScreenAndTheRailStaysOnTheInbox() {
        // Thread c3eb34b6 (Dex): below 600 the room's main conversation is full width too; ← or the edge brings the rail.
        val room = Room(design)
        val phone = ShellNav.COMPACT_DP - 1
        assertEquals(600, ShellNav.COMPACT_DP)
        assertTrue(ShellNav.railVisible(411, null, focused = false))
        assertFalse(ShellNav.railVisible(411, room, ShellNav.focused(MAIN_THREAD, paneOpen = false)))
        assertFalse(ShellNav.railVisible(phone, room, ShellNav.focused(MAIN_THREAD, paneOpen = false)))
        assertFalse(ShellNav.railVisible(411, room, ShellNav.focused("e1", paneOpen = false)))
        assertFalse(ShellNav.railVisible(411, room, ShellNav.focused(MAIN_THREAD, paneOpen = true)))
        // So the room shows its own ← (with the count), and Back on it reaches the Inbox, where the rail is.
        assertFalse(ShellNav.railBesideRoom(411))
        assertFalse(ShellNav.railBesideRoom(phone))
        val shell = open(Shell(), room, From.Rail)
        assertTrue(ShellNav.railVisible(411, ShellNav.back(shell)!!.room, focused = false))
    }

    @Test fun betweenPhoneAndTabletTheRailHidesOnlyWhileAThreadOrAPaneFillsTheScreen() {
        val room = Room(design)
        for (width in listOf(ShellNav.COMPACT_DP, 700, ShellNav.WIDE_DP - 1)) {
            assertTrue(ShellNav.railBesideRoom(width))
            assertTrue(ShellNav.railVisible(width, room, ShellNav.focused(MAIN_THREAD, paneOpen = false)))
            assertFalse(ShellNav.railVisible(width, room, ShellNav.focused("e1", paneOpen = false)))
            assertFalse(ShellNav.railVisible(width, room, ShellNav.focused(MAIN_THREAD, paneOpen = true)))
        }
        // Wide (tablet, unfolded): rail + room + thread side by side.
        assertTrue(ShellNav.railBesideRoom(ShellNav.WIDE_DP))
        assertTrue(ShellNav.railVisible(ShellNav.WIDE_DP, room, ShellNav.focused(MAIN_THREAD, paneOpen = false)))
        assertTrue(ShellNav.railVisible(ShellNav.WIDE_DP, room, ShellNav.focused("e1", paneOpen = true)))
    }

    @Test fun aLinkToAThreadOpensItOverTheRoomWithNothingElseUnderneath() {
        var shell = open(Shell(), Room(design), From.Rail)
        shell = open(shell, Room(produto), From.Inside)
        shell = open(shell, Room(demo, threadId = "e42", messageId = 7), From.Outside, now = 99)
        val room = shell.room!!
        assertEquals(demo, room.roomId)
        assertEquals("e42", room.threadId)
        assertEquals(7L, room.messageId)
        assertEquals(99L, room.asked)
        // The thread is full screen; Back (the room's) returns to its main conversation (with the rail beside it on
        // a tablet), and Back there reaches the Inbox in one press: a link from outside drops what was before.
        assertFalse(ShellNav.railVisible(400, room, ShellNav.focused("e42", paneOpen = false)))
        assertTrue(ShellNav.railVisible(700, room, ShellNav.focused(MAIN_THREAD, paneOpen = false)))
        assertEquals(Shell(), ShellNav.back(shell))
    }

    @Test fun theSameLinkManyTimesFollowsTheOpenRoomInsteadOfStacking() {
        // Dex's bug (navigation.deep-links): the same link / notification twice stacked the room.
        var shell = open(Shell(), Room(design), From.Rail, now = 1)
        repeat(4) { shell = open(shell, Room(design, messageId = it.toLong()), From.Outside, now = 10L + it) }
        assertEquals(Room(design, messageId = 3, asked = 13), shell.room)
        assertEquals(emptyList<Room>(), shell.history)
        // A link in that room's chat to another thread of it moves the room, nothing is stacked.
        shell = open(shell, Room(design, threadId = "e1"), From.Inside, now = 20)
        assertEquals(Room(design, threadId = "e1", asked = 20), shell.room)
        assertEquals(emptyList<Room>(), shell.history)
    }

    @Test fun tappingTheOpenRoomOnTheRailStartsFreshLikeAnyRailTap() {
        var shell = open(Shell(), Room(design), From.Rail, now = 1)
        shell = open(shell, Room(produto), From.Inside, now = 2)
        assertEquals(listOf(design), shell.history.map { it.roomId })
        shell = open(shell, Room(produto), From.Rail, now = 3)
        assertEquals(emptyList<Room>(), shell.history)
        assertEquals(Shell(), ShellNav.back(shell))
    }

    @Test fun aLinkInsideTheAppKeepsTheRoomYouCameFromForBack() {
        var shell = open(Shell(), Room(design), From.Rail, now = 1)
        shell = open(shell, Room(produto, threadId = "e9"), From.Inside, now = 2)
        assertEquals(listOf(Room(design, asked = 1)), shell.history)
        shell = open(shell, Room(demo), From.Inside, now = 3)
        assertEquals(listOf(design, produto), shell.history.map { it.roomId })
        shell = ShellNav.back(shell)!!
        assertEquals(produto, ShellNav.selected(shell))
        shell = ShellNav.back(shell)!!
        assertEquals(design, ShellNav.selected(shell))
        // The room comes back as it was asked for (same ask: the screen keeps its thread and scroll).
        assertEquals(1L, shell.room?.asked)
        assertEquals(Shell(), ShellNav.back(shell))
        assertNull(ShellNav.back(Shell()))
    }

    @Test fun aRoomIsNeverTwiceInTheHistory() {
        var shell = open(Shell(), Room(design), From.Rail)
        shell = open(shell, Room(produto), From.Inside)
        shell = open(shell, Room(design), From.Inside)
        shell = open(shell, Room(produto), From.Inside)
        assertEquals(listOf(design), shell.history.map { it.roomId })
    }

    @Test fun theCubeAndARailTapClearTheWayBack() {
        var shell = open(Shell(), Room(design), From.Rail)
        shell = open(shell, Room(produto), From.Inside)
        assertEquals(Shell(), ShellNav.home())
        shell = open(shell, Room(demo), From.Rail)
        assertEquals(emptyList<Room>(), shell.history)
    }

    @Test fun anInboxItemFromNothingSelectedOpensWithoutHistory() {
        val shell = open(Shell(), Room(design, threadId = "e1", messageId = 5, workspace = true), From.Inside)
        assertEquals(emptyList<Room>(), shell.history)
        assertEquals(Shell(), ShellNav.back(shell))
    }
}
