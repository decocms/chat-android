package cx.deco.android.features.auth

import cx.deco.android.core.chat.ChatApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class RoomGateModelTest {
    private lateinit var server: MockWebServer
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())
    @Volatile private var access = """{"state":"ask","title":"Sala do time","email":"dex@x"}"""
    private val changed = AtomicInteger()
    private lateinit var api: ChatApi

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val body = if (request.url.encodedPath.startsWith("/auth/room/")) access else """{"ok":true}"""
                    return MockResponse.Builder().body(body).build()
                }
            }
            start()
        }
        api = ChatApi(server.url("/"), OkHttpClient())
    }

    @After fun tearDown() {
        server.close()
        Dispatchers.resetMain()
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    private fun gate(known: Boolean = false, pollMs: Long = 50) = RoomGateModel(api, "r1", known, { changed.incrementAndGet() }, pollMs)

    @Test fun aMemberGoesStraightInWithoutAsking() = runBlocking {
        val model = gate(known = true)
        assertTrue(model.state.value.member)
        delay(100)
        assertTrue(requests.isEmpty())
    }

    @Test fun askThenOpensWhenLetIn() = runBlocking {
        val model = gate()
        until("ask") { model.state.value.access?.state == "ask" }
        assertEquals("Sala do time", model.state.value.access?.title)
        access = """{"state":"asked","title":"Sala do time"}"""
        model.requestAccess()
        until("asked") { model.state.value.access?.state == RoomGateModel.ASKED }
        assertEquals(1, requests.count { it.method == "POST" && it.url.encodedPath == "/api/books/r1/request" })
        // Someone in the room lets you in: the gate opens by itself.
        access = """{"state":"member","title":"Sala do time"}"""
        until("member") { model.state.value.member }
        assertEquals(1, changed.get())
    }

    @Test fun acceptAnInvite() = runBlocking {
        access = """{"state":"invited","title":"Lançamento","inviter":"Rafael"}"""
        val model = gate()
        until("invited") { model.state.value.access?.inviter == "Rafael" }
        model.accept()
        until("member") { model.state.value.member }
        val answer = requests.single { it.method == "POST" }
        assertEquals("/api/books/r1/invite", answer.url.encodedPath)
        assertTrue(answer.body!!.utf8().contains("\"yes\":true"))
        assertEquals(1, changed.get())
    }

    @Test fun declineAnInvite() = runBlocking {
        access = """{"state":"invited","title":"Lançamento"}"""
        val model = gate()
        until("invited") { model.state.value.access?.state == "invited" }
        model.decline()
        until("declined") { model.state.value.access?.state == RoomGateModel.DECLINED }
        assertTrue(requests.single { it.method == "POST" }.body!!.utf8().contains("\"yes\":false"))
    }

    @Test fun missingRoom() = runBlocking {
        access = """{"state":"missing","title":null}"""
        val model = gate()
        until("missing") { model.state.value.access?.state == "missing" }
        assertTrue(!model.state.value.member)
    }
}
