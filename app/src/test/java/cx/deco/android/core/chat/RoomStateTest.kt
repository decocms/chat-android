package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomStateTest {
    private fun msg(id: Long, thread: String = MAIN_THREAD, author: String = "ana@x") = Message(id = id, thread = thread, author = author, text = "m$id")

    private val snapshot = RoomSnapshot(
        me = "dex@x",
        book = RoomSnapshot.BookInfo("Sala"),
        messages = listOf(msg(10), msg(11)),
        members = listOf("dex@x", "ana@x"),
        full = listOf("e1"),
    )

    @Test fun aReconnectSnapshotKeepsOlderPages() {
        var s = RoomState().apply(RoomEvent.State(snapshot), MAIN_THREAD)
        s = s.apply(RoomEvent.Older(MAIN_THREAD, listOf(msg(1), msg(2)), more = false), MAIN_THREAD)
        s = s.apply(RoomEvent.State(snapshot.copy(messages = listOf(msg(11), msg(12)))), MAIN_THREAD)
        assertEquals(listOf(1L, 2L, 10L, 11L, 12L), s.messages(MAIN_THREAD).map { it.id })
        assertTrue(!s.hasOlder(MAIN_THREAD))
        assertTrue(s.loaded)
        assertEquals("Sala", s.title)
    }

    @Test fun aMessageElsewhereMarksItsThreadUnread() {
        var s = RoomState().apply(RoomEvent.State(snapshot), MAIN_THREAD)
        s = s.apply(RoomEvent.NewMessage(msg(20, thread = "e1")), MAIN_THREAD)
        s = s.apply(RoomEvent.NewMessage(msg(21, thread = "e2", author = "dex@x")), MAIN_THREAD)
        s = s.apply(RoomEvent.NewMessage(msg(22)), MAIN_THREAD)
        assertEquals(setOf("e1"), s.unreadThreads)
    }

    @Test fun editsReactionsAndDeletes() {
        var s = RoomState().apply(RoomEvent.State(snapshot), MAIN_THREAD)
        s = s.apply(RoomEvent.Edited(10, "novo", deleted = false), MAIN_THREAD)
        s = s.apply(RoomEvent.Reactions(10, mapOf("🎉" to listOf("dex@x"))), MAIN_THREAD)
        s = s.apply(RoomEvent.Edited(11, "", deleted = true), MAIN_THREAD)
        assertEquals("novo", s.message(10)!!.text)
        assertTrue(s.message(10)!!.edited)
        assertEquals(listOf("dex@x"), s.message(10)!!.reactions["🎉"])
        assertTrue(s.message(11)!!.deleted)
        // An event for a message not loaded changes nothing.
        assertEquals(s, s.apply(RoomEvent.Edited(999, "x", false), MAIN_THREAD))
    }

    @Test fun losingMembershipShowsAccessLost() {
        var s = RoomState().apply(RoomEvent.State(snapshot), MAIN_THREAD)
        assertNull(s.lost)
        s = s.apply(RoomEvent.Members(listOf("ana@x"), emptyMap(), emptyMap(), emptyList(), emptyList(), emptyList()), MAIN_THREAD)
        assertEquals(true, s.lost)
    }

    @Test fun ackRowsMergeByAgentAndTheLatestWins() {
        val a1 = Ack(msgId = 10, email = "dex@x", who = "Claude", status = "doing", ts = 1.0, name = "claude-2")
        val a2 = a1.copy(status = "done", ts = 2.0)
        val other = a1.copy(name = "claude-3")
        var s = RoomState().apply(RoomEvent.Acks(listOf(a1, other), merge = false), MAIN_THREAD)
        s = s.apply(RoomEvent.Acks(listOf(a2), merge = true), MAIN_THREAD)
        assertEquals(listOf("doing", "done"), s.acks(10).map { it.status })
        assertEquals(2, s.acks.size)
    }

    @Test fun nestedListsSubThreadsUnderTheirParent() {
        val epics = listOf(Epic("a"), Epic("c", parent = "a"), Epic("b"), Epic("d", parent = "missing"))
        assertEquals(listOf("a" to 0, "c" to 1, "b" to 0, "d" to 0), RoomState().nested(epics).map { it.first.id to it.second })
    }
}
