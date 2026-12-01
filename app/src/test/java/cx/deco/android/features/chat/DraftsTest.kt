package cx.deco.android.features.chat

import cx.deco.android.core.LocalCache
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DraftsTest {
    /** A disk that outlives the process: what [Drafts.install] reads on the next launch. */
    private class Disk : LocalCache {
        val files = mutableMapOf<String, ByteArray>()
        override fun read(name: String) = files[name]
        override fun write(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun clear() = files.clear()
    }

    private val disk = Disk()
    private var clock = 1_000L

    @Before fun setUp() {
        Drafts.write = { it.run() }
        Drafts.now = { clock++ }
        Drafts.install(disk)
        Drafts.clear()
    }

    @After fun tearDown() {
        Drafts.clear()
        Drafts.install(Disk())
    }

    /** A new process: the in-memory copy is gone, only the disk is left. */
    private fun relaunch() = Drafts.install(disk)

    @Test fun draftsSurviveTheProcess() {
        Drafts.save("r1", mapOf(MAIN_THREAD to "oi", "t1" to "rascunho da thread", "t2" to ""))
        relaunch()
        assertEquals(mapOf(MAIN_THREAD to "oi", "t1" to "rascunho da thread"), Drafts.of("r1"))
        assertEquals(emptyMap<String, String>(), Drafts.of("r2"))
        Drafts.save("r1", mapOf(MAIN_THREAD to "oi"))
        relaunch()
        assertEquals(mapOf(MAIN_THREAD to "oi"), Drafts.of("r1"))
    }

    @Test fun theOldestGoFirstPastTheLimit() {
        repeat(Drafts.MAX_STORED) { Drafts.save("r$it", mapOf(MAIN_THREAD to "d$it")) }
        Drafts.save("r0", mapOf(MAIN_THREAD to "d0")) // unchanged: keeps its age
        Drafts.save("new", mapOf(MAIN_THREAD to "novo"))
        relaunch()
        assertEquals(emptyMap<String, String>(), Drafts.of("r0"))
        assertEquals(mapOf(MAIN_THREAD to "d1"), Drafts.of("r1"))
        assertEquals(mapOf(MAIN_THREAD to "novo"), Drafts.of("new"))
    }

    @Test fun signOutForgetsThem() {
        Drafts.save("r1", mapOf(MAIN_THREAD to "segredo"))
        Drafts.clear()
        assertNull(disk.read("drafts.json"))
        relaunch()
        assertEquals(emptyMap<String, String>(), Drafts.of("r1"))
    }

    @Test fun aBrokenFileLosesOnlyTheDrafts() {
        disk.write("drafts.json", "{not json".encodeToByteArray())
        relaunch()
        assertEquals(emptyMap<String, String>(), Drafts.of("r1"))
    }

    @Test fun draftsOfThreadsThatAreGoneAreOrphans() {
        val drafts = mapOf(MAIN_THREAD to "main", "call" to "na chamada", "alive" to "ok", "gone" to "perdido", "blank" to " ")
        val state = RoomState(loaded = true, epics = listOf(Epic("alive", "Viva")))
        assertEquals(listOf("gone" to "perdido"), Drafts.orphans(drafts, state))
        // Before the room's state arrives nothing is orphaned.
        assertTrue(Drafts.orphans(drafts, RoomState()).isEmpty())
    }
}
