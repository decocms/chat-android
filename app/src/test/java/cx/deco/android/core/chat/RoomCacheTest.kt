package cx.deco.android.core.chat

import cx.deco.android.core.LocalCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.room-cache: what is kept, for how long, and how the room's answer replaces it. */
class RoomCacheTest {
    private class MemoryCache : LocalCache {
        val files = mutableMapOf<String, ByteArray>()
        override fun read(name: String) = files[name]
        override fun write(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun clear() = files.clear()
        override fun names() = files.keys.toList()
        override fun delete(name: String) { files.remove(name) }
    }

    private var now = 1_000_000_000L
    private val files = MemoryCache()
    private val cache = RoomCache(files) { now }

    private fun msg(id: Long, thread: String = MAIN_THREAD) = Message(id = id, thread = thread, author = "ana@x", text = "m$id")

    private val loaded = RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@x",
                book = RoomSnapshot.BookInfo("Sala"),
                messages = listOf(msg(10), msg(11), msg(12, "e1")),
                epics = listOf(Epic("e1", "Thread")),
                full = listOf("e1"),
                at = 5_000.0,
                eh = "h1",
                rev = 77,
            ),
        ),
        MAIN_THREAD,
    )

    @Test fun aSavedRoomDrawsAtOnceAndKnowsItIsACopy() {
        cache.save("dex@x", "r1", loaded)
        val back = cache.load("dex@x", "r1")!!
        assertTrue(back.loaded)
        assertTrue(back.cached)
        assertEquals("Sala", back.title)
        assertEquals(listOf(10L, 11L), back.messages(MAIN_THREAD).map { it.id })
        assertEquals("Thread", back.epic("e1")?.title)
        assertFalse(back.hasOlder("e1"))
        assertEquals(mapOf("since" to "12", "at" to "5000", "eh" to "h1", "rev" to "77"), back.resumeQuery())
    }

    @Test fun notForAnotherAccountNotAfterSevenDaysAndNeverALostRoom() {
        cache.save("dex@x", "r1", loaded)
        assertNull(cache.load("ana@x", "r1"))
        assertNotNull(cache.load(null, "r1"))
        now += RoomCache.MAX_AGE_MS + 1
        assertNull(cache.load("dex@x", "r1"))
        assertTrue(files.files.isEmpty())

        cache.save("dex@x", "r2", loaded.copy(lost = true))
        assertNull(cache.load("dex@x", "r2"))
        cache.save("dex@x", "r3", RoomState())
        assertNull(cache.load("dex@x", "r3"))
    }

    @Test fun keepsTheNewestMessagesAndAThreadCutIsNoLongerWhole() {
        val many = (1L..(RoomCache.MAX_MESSAGES + 10)).map { msg(it, if (it <= 20) "e1" else MAIN_THREAD) }
        val state = loaded.copy(byId = many.associateBy { it.id }, complete = setOf("e1", MAIN_THREAD))
        cache.save("dex@x", "r1", state)
        val back = cache.load("dex@x", "r1")!!
        assertEquals(RoomCache.MAX_MESSAGES, back.byId.size)
        assertEquals(11L, back.byId.keys.min())
        assertTrue(back.hasOlder("e1"))
        assertFalse(back.hasOlder(MAIN_THREAD))
    }

    @Test fun forgetsRoomsYouAreNoLongerIn() {
        cache.save("dex@x", "r1", loaded)
        cache.save("dex@x", "r2", loaded)
        files.write("me.json", ByteArray(1))
        cache.keep(listOf("r2"))
        assertEquals(setOf("room-r2.json", "me.json"), files.files.keys)
    }

    @Test fun theRoomsAnswerReplacesACopyItCouldNotResumeFrom() {
        val copy = cache.run { save("dex@x", "r1", loaded); load("dex@x", "r1")!! }
        val full = copy.apply(RoomEvent.State(RoomSnapshot(me = "dex@x", messages = listOf(msg(30)), epics = emptyList())), MAIN_THREAD)
        assertEquals(listOf(30L), full.byId.keys.toList())
        assertFalse(full.cached)
        assertTrue(full.hasOlder("e1"))
    }

    @Test fun aResumeAddsWhatChangedAndKeepsTheThreadsWhenTheySayTheSame() {
        val copy = cache.run { save("dex@x", "r1", loaded); load("dex@x", "r1")!! }
        val resumed = copy.apply(
            RoomEvent.State(
                RoomSnapshot(
                    me = "dex@x",
                    messages = listOf(msg(11).copy(text = "editada"), msg(13)),
                    epics = emptyList(),
                    resume = true,
                    epicsSame = true,
                    at = 9_000.0,
                ),
            ),
            MAIN_THREAD,
        )
        assertEquals(listOf(10L, 11L, 12L, 13L), resumed.byId.keys.sorted())
        assertEquals("editada", resumed.message(11)?.text)
        assertEquals("Thread", resumed.epic("e1")?.title)
        assertFalse(resumed.cached)
        assertEquals("9000", resumed.resumeQuery()["at"])
        assertEquals("h1", resumed.resumeQuery()["eh"])
    }

    @Test fun nothingToResumeFromSendsNothing() {
        assertEquals(emptyMap<String, String>(), RoomState().resumeQuery())
        assertEquals(emptyMap<String, String>(), loaded.copy(at = null).resumeQuery())
        // docs/replica.md: resume only from a copy that has the room's change-log position.
        assertEquals(emptyMap<String, String>(), loaded.copy(rev = null).resumeQuery())
    }

    @Test fun aResumeMovesTheChangeLogAndMergesTheWindowsAcks() {
        val acked = loaded.copy(acks = listOf(Ack(10, "a@x", status = "done"), Ack(12, "a@x", status = "working")))
        val resumed = acked.apply(
            RoomEvent.State(
                RoomSnapshot(
                    me = "dex@x",
                    messages = listOf(msg(13)),
                    epics = emptyList(),
                    resume = true,
                    epicsSame = true,
                    rev = 90,
                    acks = listOf(Ack(12, "a@x", status = "done")),
                ),
            ),
            MAIN_THREAD,
        )
        assertEquals("90", resumed.resumeQuery()["rev"])
        assertEquals(mapOf(10L to "done", 12L to "done"), resumed.acks.associate { it.msgId to it.status })
    }

    @Test fun aCopyWithoutRevIsReplacedByTheRoomsAnswer() {
        val old = cache.run { save("dex@x", "r1", loaded.copy(rev = null)); load("dex@x", "r1")!! }
        assertNull(old.rev)
        assertEquals(emptyMap<String, String>(), old.resumeQuery())
        val full = old.apply(RoomEvent.State(RoomSnapshot(me = "dex@x", messages = listOf(msg(30)), epics = emptyList(), rev = 5)), MAIN_THREAD)
        assertEquals(listOf(30L), full.byId.keys.toList())
        assertEquals(5L, full.rev)
    }

    @Test fun aRoomBuiltForAnotherPersonIsNeitherSavedNorLoaded() {
        cache.save("ana@x", "r1", loaded)
        assertNull(cache.load("ana@x", "r1"))
        assertNull(cache.load("dex@x", "r1"))
        // A row of another account is not deleted by load (only by keep or clear).
        files.write(RoomCache.name("r2"), ChatJson.encodeToString(RoomCache.Saved.serializer(), cache.snapshot("dex@x", "r2", loaded)!!.copy(account = null)).encodeToByteArray())
        assertNull(cache.load("ana@x", "r2"))
        assertNotNull(cache.load("dex@x", "r2"))
    }

    @Test fun aRoomYouLostLeavesTheDevice() {
        cache.save("dex@x", "r1", loaded)
        cache.save("dex@x", "r1", loaded.copy(lost = true))
        assertTrue(files.files.isEmpty())
    }

    @Test fun anotherPersonsPrivateAskSavedBeforeTheServerHidItNeverDraws() {
        val ask = Message(id = 20, author = "ana@x", kind = "agent", text = "⏸ Seu Claude pede permissão para rodar `rm`", choices = "{}")
        val answer = Message(id = 21, author = "ana@x", text = "Aprovar", replyTo = 20)
        val mine = Message(id = 22, author = "dex@x", kind = "agent", text = "❓ Seu Claude pergunta: qual branch?")
        val saved = cache.snapshot("dex@x", "r1", loaded)!!.copy(messages = listOf(msg(10), ask, answer, mine))
        files.write(RoomCache.name("r1"), ChatJson.encodeToString(RoomCache.Saved.serializer(), saved).encodeToByteArray())
        val back = cache.load("dex@x", "r1")!!
        assertEquals(listOf(10L, 22L), back.byId.keys.sorted())
        // And a state that somehow has one is not written back with it.
        val leaked = back.copy(byId = back.byId + (20L to ask) + (21L to answer))
        assertEquals(listOf(10L, 22L), cache.snapshot("dex@x", "r1", leaked)!!.messages.map { it.id })
    }
}
