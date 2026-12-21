package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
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
        val room = NewThreadLauncher.draftKey(NewThreadTarget.Room("r1", "Produto", { _, _ -> }, {}))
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

    @Test
    fun startThreadSendsEpicThenMsgAndStopsOnARefusedEpic() = runBlocking {
        val sent = mutableListOf<Pair<String, JsonObject>>()
        val id = NewThreadLauncher.startThread({ m, p -> sent += m to p }, "  Fechar o relatório  ", "Thread", via = "inbox")
        assertEquals(listOf("epic", "msg"), sent.map { it.first })
        assertEquals(id, sent[0].second["id"]!!.jsonPrimitive.content)
        assertEquals("inbox", sent[0].second["via"]!!.jsonPrimitive.content)
        assertEquals("Fechar o relatório", sent[0].second["title"]!!.jsonPrimitive.content)
        assertEquals(id, sent[1].second["thread"]!!.jsonPrimitive.content)
        assertEquals("Fechar o relatório", sent[1].second["text"]!!.jsonPrimitive.content)

        sent.clear()
        val refused = NewThreadLauncher.startThread({ m, p -> sent += m to p; if (m == "epic") error("no") }, "oi", "Thread")
        assertNull(refused)
        assertEquals(listOf("epic"), sent.map { it.first })
        assertNull(NewThreadLauncher.startThread({ _, _ -> }, "   ", "Thread"))
    }
}
