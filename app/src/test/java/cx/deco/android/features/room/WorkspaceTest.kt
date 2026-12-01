package cx.deco.android.features.room

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** inbox.workspace: which thing an Inbox item opens beside its thread (web itemArtifact). */
class WorkspaceTest {
    private val deck = Attachment("f1", "deck.pdf", "application/pdf", ts = 1.0)
    private val oldBoard = Attachment("a0", "apps/board.html", "text/html", ts = 1.0)
    private val board = Attachment("a1", "apps/board.html", "text/html", ts = 5.0)
    private val known = listOf(deck, oldBoard, board)
    private fun msg(id: Long, text: String = "m$id", files: List<Message.File> = emptyList()) = Message(id = id, thread = "e1", text = text, files = files)

    @Test fun theAskedMessagesOwnFileFirst() {
        val messages = listOf(msg(1, files = listOf(Message.File("f1", "deck.pdf"))), msg(2, "olha o [[app:room/board]]"))
        assertEquals(Workspace.Artifact.File(board), Workspace.primary(messages, known, focus = 2, doc = null))
    }

    @Test fun elseTheNewestAroundIt() {
        val messages = listOf(msg(1, files = listOf(Message.File("f1", "deck.pdf"))), msg(2, "o que acha?"), msg(3, "veja apps/board.html"))
        assertEquals(Workspace.Artifact.File(board), Workspace.primary(messages, known, focus = 2, doc = null))
        val far = listOf(msg(1, files = listOf(Message.File("f1")))) + (2L..10L).map { msg(it) }
        assertNull(Workspace.primary(far, known, focus = 10, doc = null))
    }

    @Test fun elseTheDocWhenTheAskTalksAboutIt() {
        val messages = listOf(msg(1, "pode revisar o doc?"))
        assertEquals(Workspace.Artifact.Doc, Workspace.primary(messages, known, focus = 1, doc = "# Plano"))
        assertNull(Workspace.primary(messages, known, focus = 1, doc = ""))
        assertNull(Workspace.primary(listOf(msg(1, "ok")), known, focus = 1, doc = "# Plano"))
    }

    @Test fun theItemsMessage() {
        assertEquals(42L, Workspace.messageOf("m42"))
        assertEquals(7L, Workspace.messageOf("a7"))
        assertNull(Workspace.messageOf("t-abc"))
    }
}
