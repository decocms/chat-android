package cx.deco.android.core.chat

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Broadcasts ("Comunicados", decocms/chat#1380, #1381), the recipient's side: the thread's `broadcast`, the `c` wait,
 * the due day's label, the card's state and who the done line names. iOS: Tests/BroadcastTests.swift.
 */
class BroadcastTest {
    private fun thread(
        mode: String = "done",
        due: String? = "2026-12-18",
        owner: String? = "gui@deco.cx",
        done: Boolean = false,
        status: String? = null,
    ) = Epic(
        id = "bc1",
        title = "Atualizar o cadastro",
        tasks = listOf(Epic.Task(id = "t1", title = "Atualizar o cadastro", done = done, owner = owner)),
        status = status,
        done = done,
        fromMsg = 1,
        broadcastJson = Broadcast(mode = mode, due = due, sender = "ana@x.com").toJson(),
    )

    private fun wait(ref: String, text: String) =
        Me.Wait(bookId = "dm1", ref = ref, thread = "bc1", author = "ana@x.com", authorName = "Ana Souza", text = text)

    @Test fun theThreadsBroadcastIsReadFromTheWireAndAWrongShapeIsNone() {
        val epics = ChatJson.decodeFromString<List<Epic>>(
            """
            [{"id":"bc1","title":"T","owner":null,"tasks":[{"id":"t1","title":"T","done":0,"owner":"gui@deco.cx"}],
              "broadcast":{"mode":"ack","due":null,"sender":"ana@x.com"}},
             {"id":"bc2","title":"U","broadcast":"sim"},
             {"id":"bc3","title":"V","broadcast":{"mode":"done"}},
             {"id":"e4","title":"W"}]
            """.trimIndent(),
        )
        assertEquals(Broadcast(mode = "ack", due = null, sender = "ana@x.com"), epics[0].broadcast)
        assertEquals(Broadcast.Mode.Ack, epics[0].broadcast?.kind)
        assertNull("a wrong shape is no broadcast, and the thread still loads", epics[1].broadcast)
        assertNull("no sender is no broadcast", epics[2].broadcast)
        assertNull(epics[3].broadcast)
        // The room cache keeps it.
        val again = ChatJson.decodeFromString<List<Epic>>(ChatJson.encodeToString(epics))
        assertEquals(epics[0].broadcast, again[0].broadcast)
    }

    @Test fun anyModeButAckIsDone() {
        assertEquals(Broadcast.Mode.Ack, Broadcast.mode("ack"))
        assertEquals(Broadcast.Mode.Done, Broadcast.mode("done"))
        assertEquals(Broadcast.Mode.Done, Broadcast.mode("later"))
        assertEquals(Broadcast.Mode.Done, Broadcast.mode(null))
    }

    @Test fun theCWaitIsReadBack() {
        assertEquals(Broadcast.Wait(Broadcast.Mode.Done, "2026-12-19"), Broadcast.wait(wait("ct1", "done|2026-12-19")))
        assertEquals(Broadcast.Wait(Broadcast.Mode.Ack, null), Broadcast.wait(wait("ct1", "ack|")))
        assertEquals("not a day", Broadcast.Wait(Broadcast.Mode.Done, null), Broadcast.wait(wait("ct1", "done|2026-02-30")))
        assertEquals("not a day", Broadcast.Wait(Broadcast.Mode.Done, null), Broadcast.wait(wait("ct1", "done|amanhã")))
        assertNull("an ask is no broadcast", Broadcast.wait(wait("m12", "done|2026-12-19")))
        assertNull("an open thread is no broadcast", Broadcast.wait(wait("e1", "review|3/3")))
    }

    @Test fun dueDayAsTheWebShowsIt() {
        assertEquals("sex., 18/12", Broadcast.dueLabel("2026-12-18", english = false))
        assertEquals("Fri, 12/18", Broadcast.dueLabel("2026-12-18", english = true))
        assertEquals("dom., 03/01", Broadcast.dueLabel("2027-01-03", english = false))
        assertEquals("not a day: as it is", "depois", Broadcast.dueLabel("depois", english = false))
    }

    @Test fun theCardKnowsWhoseButtonItIs() {
        val mine = Broadcast.card(thread(), "Gui@Deco.cx")!!
        assertTrue(mine.mine)
        assertFalse(mine.done)
        assertEquals("gui@deco.cx", mine.recipient)
        assertEquals("ana@x.com", mine.sender)
        assertEquals("2026-12-18", mine.due)
        assertEquals(Broadcast.State.MarkWhenDone, mine.state)
        assertEquals(Broadcast.State.ConfirmRead, Broadcast.card(thread(mode = "ack"), "gui@deco.cx")!!.state)
        val theirs = Broadcast.card(thread(), "ana@x.com")!!
        assertFalse("the sender sees it, without the button", theirs.mine)
        assertEquals(Broadcast.State.Pending, theirs.state)
        assertFalse("no recipient: nobody's", Broadcast.card(thread(owner = null), "gui@deco.cx")!!.mine)
        assertNull("a bad due day is none", Broadcast.card(thread(due = "2026-02-30"), null)!!.due)
        assertNull("not a broadcast", Broadcast.card(Epic(id = "e1", title = "Login"), "gui@deco.cx"))
    }

    @Test fun doneIsTheThreadOrItsTask() {
        assertEquals(Broadcast.State.Done, Broadcast.card(thread(status = "done"), "gui@deco.cx")!!.state)
        assertEquals(Broadcast.State.Acked, Broadcast.card(thread(mode = "ack", done = true), null)!!.state)
        assertFalse(Broadcast.card(thread(status = "doing"), null)!!.done)
    }

    @Test fun theDoneLineNamesTheRecipient() {
        assertEquals("gui@deco.cx", Broadcast.doneBy(thread(status = "done")))
        assertNull("not done: no line", Broadcast.doneBy(thread()))
        assertNull("not a broadcast", Broadcast.doneBy(Epic(id = "e1", title = "Login", status = "done")))
    }
}
