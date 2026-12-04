package cx.deco.android.core.chat

import cx.deco.android.core.LocalCache
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class MeRepositoryTest {
    private lateinit var server: MockWebServer
    /** Cancelled and drained by the rule when the test ends. */
    @get:Rule val main = MainDispatcherRule()
    private val scope = main.scope(Dispatchers.Default)
    private val meCalls = AtomicInteger()
    @Volatile private var meBody = """{"email":"dex@x","name":"Dex","books":[{"id":"b1","title":"Nova"}]}"""
    @Volatile private var person: WebSocket? = null

    private class MemoryCache : LocalCache {
        val files = mutableMapOf<String, ByteArray>()
        override fun read(name: String) = files[name]
        override fun write(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun clear() = files.clear()
        override fun names() = files.keys.toList()
        override fun delete(name: String) { files.remove(name) }
    }

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                    "/api/me" -> { meCalls.incrementAndGet(); MockResponse.Builder().body(meBody).build() }
                    "/ws-me" -> MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) { person = webSocket }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
                    }).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
            start()
        }
    }

    @After fun tearDown() {
        server.close()
    }

    private fun repo(cache: LocalCache? = null): MeRepository {
        val http = OkHttpClient()
        val realtime = ChatRealtime(server.url("/"), http, { "tok" }, RoomSocket.Backoff(50, 200))
        return MeRepository(ChatApi(server.url("/"), http), realtime, scope, cache, debounceMs = 50)
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    @Test fun drawsTheCacheThenTheServer() = runBlocking {
        val cache = MemoryCache().apply { write("me.json", """{"email":"dex@x","books":[{"id":"b0","title":"Velha"}]}""".toByteArray()) }
        val repo = repo(cache)
        repo.load()
        assertEquals("Nova", repo.state.value.me!!.books.single().title)
        assertEquals(meBody, cache.read("me.json")!!.decodeToString())

        repo.clear()
        assertNull(repo.state.value.me)
        assertNull(cache.read("me.json"))
    }

    @Test fun aRoomNoLongerInYourListLeavesTheDevice() = runBlocking {
        val cache = MemoryCache().apply {
            write(RoomCache.name("b1"), ByteArray(1))
            write(RoomCache.name("gone"), ByteArray(1))
        }
        repo(cache).load()
        assertEquals(setOf("me.json", RoomCache.name("b1")), cache.files.keys)
    }

    @Test fun aFailedRefreshKeepsTheLastList() = runBlocking {
        val repo = repo()
        repo.load()
        meBody = "not json"
        repo.load()
        assertEquals("Nova", repo.state.value.me!!.books.single().title)
        assertNull(repo.state.value.error)
    }

    /** car.notifications reads what is unread for you per conversation (counts) from each server answer, never the disk copy. */
    @Test fun aServerAnswerSaysWhatIsUnreadAndWhenItWasAsked() = runBlocking {
        val cache = MemoryCache().apply { write("me.json", """{"email":"dex@x","books":[]}""".toByteArray()) }
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"Nova"}],"counts":{"b1":{"main":1,"e1":1}}}"""
        val http = OkHttpClient()
        val realtime = ChatRealtime(server.url("/"), http, { "tok" }, RoomSocket.Backoff(50, 200))
        val repo = MeRepository(ChatApi(server.url("/"), http), realtime, scope, cache, debounceMs = 50, now = { 42L })
        val fresh = repo.load()!!
        assertEquals(42L, fresh.asked)
        assertEquals(mapOf("b1" to mapOf("main" to 1, "e1" to 1)), fresh.me.counts)
        // An older server (or cache) without counts: null, not "nothing unread".
        meBody = """{"email":"dex@x","books":[]}"""
        assertNull(repo.load()!!.me.counts)
        // A failed answer is no answer.
        meBody = "not json"
        assertNull(repo.load())
    }

    @Test fun refetchesWhenThePersonChannelSaysSo() = runBlocking {
        val repo = repo()
        repo.start(MutableStateFlow(true))
        // Every (re)connect refetches once.
        until("loaded on connect") { repo.state.value.me != null }
        val before = meCalls.get()

        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"Renomeada"}]}"""
        // A burst of changes is one refetch.
        repeat(3) { person!!.send("""{"jsonrpc":"2.0","method":"me","params":{"book":"b1"}}""") }
        person!!.send("""{"jsonrpc":"2.0","method":"presence","params":{"people":[{"email":"ana@x","online":true}],"all":true}}""")
        until("refetched") { repo.state.value.me?.books?.single()?.title == "Renomeada" }
        delay(200)
        assertEquals(before + 1, meCalls.get())
        assertEquals(setOf("ana@x"), repo.online.value)
        repo.stop()
    }
}
