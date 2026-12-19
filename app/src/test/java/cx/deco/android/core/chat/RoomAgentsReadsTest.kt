package cx.deco.android.core.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `GET /api/books/:id/agents` read once and shared (web web/features/agents/room.ts `readPromise`), not on every ask. */
class RoomAgentsReadsTest {
    private var clock = 1_000L
    private val calls = mutableListOf<String>()
    private var gate: CompletableDeferred<Unit>? = null

    private fun reads() = RoomAgentsReads(
        fetch = { room ->
            calls += room
            gate?.await()
            "${room}#${calls.size}".encodeToByteArray()
        },
        now = { clock },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    )

    private suspend fun RoomAgentsReads.text(room: String) = read(room).decodeToString()

    @Test
    fun callersAtOnceShareOneRead() = runBlocking {
        val reads = reads()
        gate = CompletableDeferred()
        // The header, the Inbox composer, the ✻ pane and Pessoas ask at the same time.
        val all = List(4) { async(Dispatchers.Unconfined) { reads.text("r1") } }
        yield()
        gate!!.complete(Unit)
        assertEquals(List(4) { "r1#1" }, all.awaitAll())
        assertEquals(listOf("r1"), calls)
    }

    @Test
    fun aFreshCopyServesThenExpires() = runBlocking {
        val reads = reads()
        assertEquals("r1#1", reads.text("r1"))
        clock += RoomAgentsReads.FRESH_MS - 1
        assertEquals("r1#1", reads.text("r1"))
        clock += 1
        assertEquals("r1#2", reads.text("r1"))
        assertEquals(2, calls.size)
    }

    @Test
    fun roomsAreReadApart() = runBlocking {
        val reads = reads()
        reads.text("r1")
        reads.text("r2")
        reads.text("r1")
        assertEquals(listOf("r1", "r2"), calls)
    }

    @Test
    fun theNoticeOrYourActionDropsTheCopy() = runBlocking {
        val reads = reads()
        reads.text("r1")
        reads.text("r2")
        reads.invalidate("r1")
        assertEquals("r1#3", reads.text("r1"))
        assertEquals("r2#2", reads.text("r2"))
        reads.invalidate("*")
        assertEquals("r1#4", reads.text("r1"))
        assertEquals("r2#5", reads.text("r2"))
    }

    @Test
    fun aReadStartedBeforeTheNoticeIsNotShared() = runBlocking {
        val reads = reads()
        gate = CompletableDeferred()
        val old = async(Dispatchers.Unconfined) { reads.text("r1") }
        yield()
        reads.invalidate("r1")
        val fresh = async(Dispatchers.Unconfined) { reads.text("r1") }
        yield()
        gate!!.complete(Unit)
        old.await()
        assertEquals("r1#2", fresh.await())
        assertEquals(2, calls.size)
        // Neither is kept past the notice except the read that began after it.
        assertEquals("r1#2", reads.text("r1"))
        assertEquals(2, calls.size)
    }

    @Test
    fun aFailedReadIsNotKept() = runBlocking {
        var fail = true
        val reads = RoomAgentsReads(
            fetch = { room -> calls += room; if (fail) error("offline") else "ok".encodeToByteArray() },
            now = { clock },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        assertTrue(runCatching { reads.read("r1") }.isFailure)
        fail = false
        assertEquals("ok", reads.text("r1"))
        assertEquals(2, calls.size)
    }

    @Test
    fun noticesForTheRoomOrAllAreDebounced() = runBlocking {
        val changes = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val got = mutableListOf<Unit>()
        val job = launch { RoomAgentsReads.notices(changes, "r1", debounceMs = 50).collect { got += it } }
        changes.subscriptionCount.first { it > 0 }
        changes.emit("r1"); changes.emit("r2"); changes.emit("*"); changes.emit("r1")
        kotlinx.coroutines.delay(200)
        changes.emit("r2")
        kotlinx.coroutines.delay(200)
        assertEquals(1, got.size)
        changes.emit("*")
        kotlinx.coroutines.delay(200)
        assertEquals(2, got.size)
        job.cancel()
    }

    @Test
    fun waitingForYourAgentReadsEvery30sForTenMinutes() {
        val since = 0L
        assertFalse(RoomAgentsReads.waitRead(since, last = 0, now = 29_999))
        assertTrue(RoomAgentsReads.waitRead(since, last = 0, now = 30_000))
        assertTrue(RoomAgentsReads.waitRead(since, last = 540_000, now = 570_000))
        assertFalse(RoomAgentsReads.waitRead(since, last = 570_000, now = 600_000))
        // At most 20 reads, then the /ws-me notice alone.
        var last = since
        var n = 0
        for (now in 0L..700_000L step 1_000) if (RoomAgentsReads.waitRead(since, last, now)) { n++; last = now }
        assertEquals(19, n)
    }
}
