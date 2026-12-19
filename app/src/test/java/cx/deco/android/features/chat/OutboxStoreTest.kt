package cx.deco.android.features.chat

import cx.deco.android.core.LocalCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat.optimistic-send on disk (web outbox.ts `storageOutbox`): a restart brings the unsent back as "Não enviada". */
class OutboxStoreTest {
    private class Memory : LocalCache {
        val files = HashMap<String, ByteArray>()
        override fun read(name: String) = synchronized(files) { files[name] }
        override fun write(name: String, bytes: ByteArray) = synchronized(files) { files[name] = bytes }
        override fun clear() = synchronized(files) { files.clear() }
    }

    private fun item(id: String, failed: Boolean = false) =
        Outbox.Item(clientId = id, thread = "main", text = "oi $id", replyTo = null, files = emptyList(), ts = 1.0, failed = failed)

    @Test fun aRestartBringsEachBackAsNotSent() {
        val disk = Memory()
        OutboxStore.install(disk)
        OutboxStore.save("r1", listOf(item("a"), item("b", failed = true)))
        // The write runs on the store's thread: wait for it, then read as a new process would.
        repeat(100) { if (disk.read("outbox.json") == null) Thread.sleep(10) }
        Thread.sleep(50)
        OutboxStore.install(disk)
        val back = OutboxStore.of("r1")
        assertEquals(listOf("a", "b"), back.map { it.clientId })
        assertTrue(back.all { it.failed })
        assertEquals(emptyList<Outbox.Item>(), OutboxStore.of("r2"))
    }

    @Test fun theRoomsCopyTakesItsPlace() {
        val out = listOf(item("a", true), item("b", true))
        assertEquals(listOf("b"), Outbox.unechoed(out, setOf("a")).map { it.clientId })
        assertTrue(Outbox.unechoed(out, emptySet()) === out)
    }

    @Test fun atMostMaxComeBack() {
        val many = (1..Outbox.MAX + 5).map { item("m$it") }
        val back = Outbox.restored(many)
        assertEquals(Outbox.MAX, back.size)
        assertEquals("m6", back.first().clientId)
    }
}
