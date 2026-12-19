package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * system.unconfirmed for a thread's state (web room-sidebar/session.ts `edit` + `patchOf`/`shows`): the new state is
 * drawn over the room's copy at once (done follows it), until the room's copy shows it; a refused one is dropped.
 */
class ThreadStatusDrawnTest {
    private val room = RoomState(
        me = "me@x",
        loaded = true,
        epics = listOf(Epic("a", title = "A", status = "todo"), Epic("b", title = "B", status = "doing")),
    )

    @Test fun nothingDrawnIsTheRoomsCopy() {
        assertSame(room, ThreadActions.Drawn().over(room))
    }

    @Test fun aNewStateShowsAtOnceWithDone() {
        val shown = ThreadActions.Drawn(statuses = mapOf("a" to "done")).over(room)
        assertEquals("done", shown.epic("a")?.status)
        assertTrue(shown.epic("a")!!.done)
        assertEquals("doing", shown.epic("b")?.status)

        val reopened = ThreadActions.Drawn(statuses = mapOf("a" to "todo"))
            .over(room.copy(epics = listOf(Epic("a", status = "done", done = true))))
        assertEquals("todo", reopened.epic("a")?.status)
        assertFalse(reopened.epic("a")!!.done)
    }

    @Test fun stateAndTitleDrawTogether() {
        val shown = ThreadActions.Drawn(titles = mapOf("a" to "Novo"), statuses = mapOf("a" to "review")).over(room)
        assertEquals("Novo", shown.epic("a")?.title)
        assertEquals("review", shown.epic("a")?.status)
    }

    @Test fun theRoomsCopyConfirmsIt() {
        assertFalse(ThreadActions.showsStatus(room.epic("a"), "done"))
        assertTrue(ThreadActions.showsStatus(Epic("a", status = "done"), "done"))
        // The thread left the room: nothing to wait for.
        assertTrue(ThreadActions.showsStatus(null, "done"))
    }
}
