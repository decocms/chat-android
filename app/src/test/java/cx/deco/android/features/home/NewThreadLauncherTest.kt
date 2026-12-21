package cx.deco.android.features.home

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.ChatRoom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Nova thread" (web scripts/new-thread-launcher.test.ts and new-thread.test.ts, decocms/chat#1572). */
class NewThreadLauncherTest {
    private fun room(id: String, title: String = id, opened: Double? = null, updated: Double = 0.0, dm: Boolean = false, group: Boolean = false) =
        Book(id = id, title = title, openedAt = opened, updatedAt = updated, dm = dm, group = group)

    @Test
    fun threadRoomsAreRoomsOnlyOpenedLastFirst() {
        val books = listOf(
            room("a", opened = 10.0, updated = 99.0),
            room("b", opened = 30.0),
            room("c", updated = 50.0),
            room("d", updated = 60.0),
            room("dm" + "0".repeat(20), dm = true, opened = 100.0),
            room("g", group = true, opened = 90.0),
            room("si" + "0".repeat(20), opened = 80.0),
            room("ch" + "0".repeat(20), opened = 70.0),
        )
        assertEquals(listOf("b", "a", "d", "c"), NewThreadLauncher.threadRooms(books).map { it.id })
    }

    @Test
    fun pickerGroupsKeepNineRecentAndSortTheRestByName() {
        val rooms = (1..12).map { room("r$it", title = listOf("Zeta", "alpha", "Mid")[it % 3] + it) }
        val groups = NewThreadLauncher.pickerGroups(rooms)
        assertEquals(rooms.take(9), groups.recent)
        assertEquals(listOf("alpha10", "Mid11", "Zeta12"), groups.others.map { it.title })
    }

    @Test
    fun defaultRoomIsTheRoomOnScreenElseTheOneOpenedLast() {
        val rooms = listOf(room("a"), room("b"))
        assertEquals("b", NewThreadLauncher.defaultRoom(rooms, "b"))
        assertEquals("a", NewThreadLauncher.defaultRoom(rooms, "dm-not-a-room"))
        assertEquals("a", NewThreadLauncher.defaultRoom(rooms, null))
        assertNull(NewThreadLauncher.defaultRoom(emptyList(), "a"))
    }

    @Test
    fun cycleRoomGoesAroundTheEnds() {
        val order = listOf("a", "b", "c")
        assertEquals("b", NewThreadLauncher.cycleRoom(order, "a", 1))
        assertEquals("a", NewThreadLauncher.cycleRoom(order, "c", 1))
        assertEquals("c", NewThreadLauncher.cycleRoom(order, "a", -1))
        assertEquals("a", NewThreadLauncher.cycleRoom(order, null, 1))
        assertEquals("c", NewThreadLauncher.cycleRoom(order, "gone", -1))
        assertNull(NewThreadLauncher.cycleRoom(emptyList(), "a", 1))
    }

    @Test
    fun draftsAreKeptPerLauncherAndDroppedWhenEmpty() {
        val inbox = NewThreadLauncher.draftKey(NewThreadTarget.Inbox)
        val room = NewThreadLauncher.draftKey(NewThreadTarget.Room("r1", "Produto", null, {}))
        assertEquals("inbox", inbox)
        assertEquals("room:r1", room)
        NewThreadLauncher.keepDraft(inbox, NewThreadLauncher.Draft("oi", "r2"))
        assertEquals(NewThreadLauncher.Draft("oi", "r2"), NewThreadLauncher.readDraft(inbox))
        assertNull(NewThreadLauncher.readDraft(room))
        NewThreadLauncher.keepDraft(inbox, NewThreadLauncher.Draft("  ", "r2"))
        assertNull(NewThreadLauncher.readDraft(inbox))
        NewThreadLauncher.keepDraft(room, NewThreadLauncher.Draft("x", "r1"))
        NewThreadLauncher.dropDraft(room)
        assertNull(NewThreadLauncher.readDraft(room))
    }

    private class FakeRoom(val refuseEpic: Boolean = false) : ChatRoom {
        val sent = mutableListOf<Pair<String, JsonObject>>()
        override val roomId = "r1"
        override val state: StateFlow<RoomState> = MutableStateFlow(RoomState())
        override val thread: StateFlow<String> = MutableStateFlow("main")
        override val loadingOlder: StateFlow<Boolean> = MutableStateFlow(false)
        override val events: Flow<RoomEvent> = emptyFlow()
        override fun open(thread: String) = Unit
        override fun loadOlder() = Unit
        override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) {
            sent += "msg" to buildJsonObject { put("thread", thread); put("text", text); put("files", files.size) }
        }
        override suspend fun command(method: String, params: JsonObject) {
            sent += method to params
            if (refuseEpic && method == "epic") error("no")
        }
        override suspend fun upload(bytes: ByteArray, name: String, type: String): Attachment = error("unused")
    }

    @Test
    fun theFirstSendMakesTheThreadThenPostsInIt() = runBlocking {
        val inner = FakeRoom()
        val room = NewThreadRoom(inner, "abcd1234", "Thread", via = "inbox")
        assertEquals("abcd1234", room.thread.value)
        room.send("  Fechar o relatório @claude ", "abcd1234", null, "c1", listOf("f1"))
        assertEquals(listOf("epic", "msg"), inner.sent.map { it.first })
        assertEquals("abcd1234", inner.sent[0].second["id"]!!.jsonPrimitive.content)
        assertEquals("inbox", inner.sent[0].second["via"]!!.jsonPrimitive.content)
        assertEquals("Fechar o relatório @claude", inner.sent[0].second["title"]!!.jsonPrimitive.content)
        assertEquals("abcd1234", inner.sent[1].second["thread"]!!.jsonPrimitive.content)
        assertEquals(1, inner.sent[1].second["files"]!!.jsonPrimitive.content.toInt())
        assertEquals(true, room.sent.value)
        // A second send (a retry) does not make a second thread.
        room.send("de novo", "abcd1234", null, "c2", emptyList())
        assertEquals(listOf("epic", "msg", "msg"), inner.sent.map { it.first })
    }

    @Test
    fun aRefusedEpicSendsNoMessage() = runBlocking {
        val inner = FakeRoom(refuseEpic = true)
        val room = NewThreadRoom(inner, "abcd1234", "Thread")
        val thrown = runCatching { room.send("", "abcd1234", null, "c1", listOf("f1")) }
        assertEquals(true, thrown.isFailure)
        assertEquals(listOf("epic"), inner.sent.map { it.first })
        assertEquals("Thread", inner.sent[0].second["title"]!!.jsonPrimitive.content)
        assertNull(inner.sent[0].second["via"])
        assertEquals(true, room.failed.value)
        assertEquals(false, room.sent.value)
    }
}
