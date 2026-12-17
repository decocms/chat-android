package cx.deco.android.features.chat

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat.message-actions: the web's rules for Abrir/Criar thread, Editar, Apagar and Histórico (web Message.svelte). */
class MessageMenuTest {
    private val mine = Message(id = 1, author = "dex@deco.cx", text = "oi")
    private val myAgent = Message(id = 2, author = "dex@deco.cx", text = "feito", kind = "agent")
    private val theirs = Message(id = 3, author = "ana@deco.cx", text = "olá", edited = true)
    private val starter = Message(id = 4, author = "dex@deco.cx", text = "vamos fazer X")

    private fun room(owner: String?) = RoomState(
        me = "dex@deco.cx",
        owner = owner,
        epics = listOf(Epic(id = "e1", title = "X", fromMsg = 4)),
    )

    @Test fun theOwnerIsReadFromTheStatesBook() {
        val state = RoomState().apply(
            RoomEvent.State(RoomSnapshot(me = "dex@deco.cx", book = RoomSnapshot.BookInfo("Sala", owner = "dex@deco.cx"))),
            MAIN_THREAD,
        )
        assertEquals("dex@deco.cx", state.owner)
        assertTrue(MessageMenu.isOwner(state))
    }

    @Test fun aMessageWithAThreadOpensItInsteadOfMakingAnother() {
        val state = room(owner = null)
        assertEquals("e1", MessageMenu.threadOf(state, starter))
        assertFalse(MessageMenu.canCreateThread(state, starter, MAIN_THREAD))
        assertNull(MessageMenu.threadOf(state, mine))
        assertTrue(MessageMenu.canCreateThread(state, mine, MAIN_THREAD))
        assertFalse("only from the main conversation", MessageMenu.canCreateThread(state, mine, "e1"))
    }

    @Test fun aMemberDeletesOnlyTheirOwnMessage() {
        val state = room(owner = "gui@deco.cx")
        assertTrue(MessageMenu.canDelete(state, mine))
        assertFalse("someone else's", MessageMenu.canDelete(state, theirs))
        assertFalse("your agent's", MessageMenu.canDelete(state, myAgent))
        assertFalse("a thread's first message", MessageMenu.canDelete(state, starter))
    }

    @Test fun theOwnerDeletesAnyMessageButAThreadsFirst() {
        val state = room(owner = "dex@deco.cx")
        assertTrue(MessageMenu.canDelete(state, theirs))
        assertTrue(MessageMenu.canDelete(state, myAgent))
        assertFalse(MessageMenu.canDelete(state, starter))
        assertFalse("already deleted", MessageMenu.canDelete(state, theirs.copy(deleted = true)))
    }

    @Test fun onlyTheOwnerSeesHistory() {
        assertTrue(MessageMenu.canSeeHistory(room(owner = "dex@deco.cx"), theirs))
        assertFalse(MessageMenu.canSeeHistory(room(owner = "gui@deco.cx"), theirs))
        assertFalse("never edited", MessageMenu.canSeeHistory(room(owner = "dex@deco.cx"), mine))
    }

    @Test fun editIsYourOwnTextNotYourAgents() {
        val state = room(owner = "dex@deco.cx")
        assertTrue(MessageMenu.canEdit(state, mine))
        assertFalse(MessageMenu.canEdit(state, myAgent))
        assertFalse("owning the room doesn't let you edit others", MessageMenu.canEdit(state, theirs))
    }
}
