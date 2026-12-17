package cx.deco.android.features.room

import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The web's rules for "Deletar thread" and "Renomear thread" (shared/threadKill.ts, threadActions.ts), test data only. */
class ThreadActionsTest {
    // 1. canKillThread
    @Test fun withCanKillOnlyThoseInTheListMayDelete() {
        val epic = Epic("e1", "T", owner = "ana@x.com", canKill = listOf("bia@x.com", "ana@x.com"))
        assertTrue(ThreadActions.canKill(epic, "bia@x.com"))
        assertFalse(ThreadActions.canKill(epic, "caio@x.com"))
        // Your email in capitals is still you.
        assertTrue(ThreadActions.canKill(epic, "Bia@X.com"))
        // The list wins over the owner: an empty list means nobody.
        assertFalse(ThreadActions.canKill(epic.copy(canKill = emptyList()), "ana@x.com"))
    }

    @Test fun withoutCanKillOnlyTheOwner() {
        assertTrue(ThreadActions.canKill(Epic("e1", owner = "ana@x.com"), "ana@x.com"))
        assertTrue(ThreadActions.canKill(Epic("e1", owner = "Ana@X.com"), "ana@x.com"))
        assertFalse(ThreadActions.canKill(Epic("e1", owner = "bia@x.com"), "ana@x.com"))
        assertFalse(ThreadActions.canKill(Epic("e1", owner = null), "ana@x.com"))
        // An owner that is not an email (an agent's name) is nobody.
        assertFalse(ThreadActions.canKill(Epic("e1", owner = "claude"), "claude"))
    }

    @Test fun withoutAnEmailNobodyMayDelete() {
        val epic = Epic("e1", owner = "ana@x.com", canKill = listOf("ana@x.com"))
        assertFalse(ThreadActions.canKill(epic, ""))
        assertFalse(ThreadActions.canKill(epic, null))
    }

    // 2. canRenameThread
    private val room = RoomState(me = "ana@x.com", members = listOf("ana@x.com", "bia@x.com"), epics = listOf(Epic("e1", "Um")))

    @Test fun anyMemberRenamesAnExistingThreadButNotMainOrTheCall() {
        assertTrue(ThreadActions.canRename(room, "e1"))
        assertFalse(ThreadActions.canRename(room, MAIN_THREAD))
        assertFalse(ThreadActions.canRename(room.copy(epics = room.epics + Epic("call")), "call"))
        assertFalse(ThreadActions.canRename(room, "e9"))
        assertFalse(ThreadActions.canRename(room.copy(members = listOf("bia@x.com")), "e1"))
    }

    // 3. renamedTitle
    @Test fun whatIsSaved() {
        assertNull(ThreadActions.renamedTitle("", "Um"))
        assertNull(ThreadActions.renamedTitle("   ", "Um"))
        assertNull(ThreadActions.renamedTitle("Um", "Um"))
        assertNull(ThreadActions.renamedTitle("  Um  ", " Um"))
        assertEquals("Dois", ThreadActions.renamedTitle("  Dois \n", "Um"))
    }

    // Drawn changes: hidden rows and new titles over the room's copy.
    @Test fun drawnHidesDeletedAndShowsNewTitles() {
        val s = room.copy(epics = listOf(Epic("e1", "Um"), Epic("e2", "Dois")))
        val drawn = ThreadActions.Drawn(killed = setOf("e2"), titles = mapOf("e1" to "Novo")).over(s)
        assertEquals(listOf("e1"), drawn.epics.map { it.id })
        assertEquals("Novo", drawn.epic("e1")!!.title)
    }

    // The wire: can_kill is read; absent stays null (only the owner).
    @Test fun canKillIsReadFromTheWire() {
        val event = RoomEvent.parse(
            """{"method":"epics","params":{"epics":[{"id":"e1","title":"Um","owner":"ana@x.com","can_kill":["bia@x.com"]},{"id":"e2","title":"Dois"}]}}""",
        ) as RoomEvent.Epics
        assertEquals(listOf("bia@x.com"), event.epics[0].canKill)
        assertNull(event.epics[1].canKill)
        assertEquals(listOf("bia@x.com"), ChatJson.decodeFromString(Epic.serializer(), """{"id":"e1","can_kill":["bia@x.com"]}""").canKill)
    }

    // 6. Another person's delete or rename arrives as an epicsPatch: the row leaves, the title changes, nobody moves.
    @Test fun anotherPersonsDeleteAndRenameComeAsAPatch() {
        var s = room.copy(epics = listOf(Epic("e1", "Um"), Epic("e2", "Dois")))
        s = s.apply(RoomEvent.EpicsPatch(listOf(Epic("e1", "Um novo")), listOf("e1")), "e2")
        assertEquals(listOf("e1"), s.epics.map { it.id })
        assertEquals("Um novo", s.epic("e1")!!.title)
    }
}
