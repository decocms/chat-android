package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl

class RoomStateTest {
    @Test fun botsHaveTheirOwnIdentityEvenWhenNotificationsAreSilent() {
        val hook = ChatJson.decodeFromString<Message>(
            """{"id":7,"kind":"agent","agent_kind":"webhook","agent_id":"a_42","agent_name":"GitHub","author":"hook-42@webhook.invalid","quiet":true}"""
        )
        assertEquals("GitHub", RoomState().name(hook) { _, _ -> error("synthetic owner") })
        assertTrue(!cx.deco.android.features.chat.Timeline.isNotice(hook))
        assertTrue(cx.deco.android.features.chat.Timeline.isNotice(hook.copy(agentKind = null)))
        val origin = "https://example.org".toHttpUrl()
        val images = cx.deco.android.core.ui.ChatImages
        assertEquals("https://example.org/api/books/room/hook-avatar/a_42", images.bot(origin, "room", hook))
        assertNull(images.bot(origin, "room", hook.copy(agentId = "..")))
        val channel = hook.copy(agentKind = "channel", author = "bot-0123456789abcdef@channel.invalid")
        assertEquals("https://example.org/api/books/room/bot-avatar/0123456789abcdef", images.bot(origin, "room", channel))
        assertNull(images.bot(origin, "room", channel.copy(author = "ana@x")))
    }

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

    @Test fun anEpicsPatchReplacesTheChangedAndFollowsTheOrder() {
        val e1 = Epic("e1", "Um", tasks = listOf(Epic.Task("t1", "x")))
        val e2 = Epic("e2", "Dois")
        var s = RoomState().apply(RoomEvent.State(snapshot.copy(epics = listOf(e1, e2))), MAIN_THREAD)
        val toggled = e1.copy(tasks = listOf(Epic.Task("t1", "x", done = true)))
        s = s.apply(RoomEvent.EpicsPatch(listOf(toggled), listOf("e2", "e1")), MAIN_THREAD)
        assertEquals(listOf("e2", "e1"), s.epics.map { it.id })
        assertEquals(1, s.epic("e1")!!.tasksDone)
        // A thread left out of the order is gone (deleted); an unknown id in it is skipped.
        s = s.apply(RoomEvent.EpicsPatch(emptyList(), listOf("e1", "zz")), MAIN_THREAD)
        assertEquals(listOf("e1"), s.epics.map { it.id })
    }

    @Test fun docVersionsAreKeptByThreadNewestFirst() {
        var s = RoomState()
        s = s.apply(RoomEvent.DocVersions("e1", listOf(DocVersion(1, ts = 1.0), DocVersion(2, ts = 2.0))), MAIN_THREAD)
        assertEquals(listOf(2L, 1L), s.docVersions["e1"]!!.map { it.id })
        val old = DocVersionText(1, "e1", "# antes", emptyList(), 1.0)
        s = s.apply(RoomEvent.DocVersionOpened(old), MAIN_THREAD)
        assertEquals(old, s.docVersion)
    }
}
