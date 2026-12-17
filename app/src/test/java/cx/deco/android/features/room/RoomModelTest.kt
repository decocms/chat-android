package cx.deco.android.features.room

import cx.deco.android.R
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomSocket
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.Suggestion
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
import java.util.Collections

/** The room shell's commands, against a real WebSocket (MockWebServer upgrade). */
@OptIn(ExperimentalCoroutinesApi::class)
class RoomModelTest {
    @get:Rule val main = MainDispatcherRule()
    private lateinit var server: MockWebServer
    private val room = FakeRoom()

    private class FakeRoom : WebSocketListener() {
        val received: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"jsonrpc":"2.0","method":"state","params":{"me":"dex@x","epics":[{"id":"e1","title":"T"}],"suggestions":[{"title":"S","tasks":["a"]}]}}""")
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = webSocket.close(code, null).let {}

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = ChatJson.parseToJsonElement(text).jsonObject
            received += frame
            val id = frame["id"]!!.jsonPrimitive.content
            val refused = frame["method"]!!.jsonPrimitive.content == "suggestion"
            webSocket.send(if (refused) """{"jsonrpc":"2.0","id":"$id","error":{"message":"suggestion changed"}}""" else """{"jsonrpc":"2.0","id":"$id","result":null}""")
        }

        fun frames(method: String) = received.filter { it["method"]?.jsonPrimitive?.content == method }
    }

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        server.enqueue(MockResponse.Builder().webSocketUpgrade(room).build())
    }

    @After fun tearDown() {
        server.close()
    }

    private fun model(thread: String = MAIN_THREAD) = main.model {
        RoomModel("r1", thread, MutableStateFlow(true)) { scope ->
            val socket = RoomSocket(OkHttpClient(), server.url("/"), "/ws/r1", MAIN_THREAD, token = { "tok" }, backoff = RoomSocket.Backoff(50, 200))
            RoomSession("r1", socket, scope, thread)
        }
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    @Test fun aDeepLinkedThreadIsOpenedOnceTheSocketIsUp() = runBlocking {
        val m = model(thread = "e1")
        until("thread.open sent") { room.frames("thread.open").isNotEmpty() }
        assertEquals("e1", room.frames("thread.open").single()["params"]!!.jsonObject["thread"]!!.jsonPrimitive.content)
        assertEquals("e1", m.session.thread.value)
        m.session.stop()
    }

    @Test fun aMessageSaysItWasSentFromAndroid() = runBlocking {
        val m = model()
        until("state") { m.session.state.value.loaded }
        m.session.send("oi", clientId = "k1")
        val msg = room.frames("msg").single()["params"]!!.jsonObject
        assertEquals("oi", msg["text"]!!.jsonPrimitive.content)
        assertEquals("android", msg["sent_via"]!!.jsonPrimitive.content)
        m.session.stop()
    }

    @Test fun statusOrderAndSuggestionGoOutAsRoomCommands() = runBlocking {
        val m = model()
        until("state") { m.session.state.value.loaded }
        m.setStatus("e1", "done")
        until("epic.status") { room.frames("epic.status").isNotEmpty() }
        val status = room.frames("epic.status").single()["params"]!!.jsonObject
        assertEquals("done", status["status"]!!.jsonPrimitive.content)
        assertEquals("menu", status["via"]!!.jsonPrimitive.content)
        until("notice") { m.notice.value?.res == R.string.thread_marked_done }

        m.reorder(listOf("e2", "e1"))
        until("epic.order") { room.frames("epic.order").isNotEmpty() }
        assertEquals(listOf("e2", "e1"), room.frames("epic.order").single()["params"]!!.jsonObject["ids"]!!.jsonArray.map { it.jsonPrimitive.content })

        m.answer(0, Suggestion("S", listOf("a")), accept = true)
        until("suggestion") { room.frames("suggestion").isNotEmpty() }
        val s = room.frames("suggestion").single()["params"]!!.jsonObject
        assertEquals("S", s["expected"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("true", s["accept"]!!.jsonPrimitive.content)
        // The room refused it: the toast says why instead of "sent".
        until("refusal shown") { m.notice.value?.text == "suggestion changed" }
        m.session.stop()
    }

    /** Review of #94: "Ver na conversa" (and Decisões, Busca, Agents) opens the thread at the message, not at its end. */
    @Test fun openingAThreadAtAMessageScrollsTheChatThere() = runBlocking {
        val m = model()
        until("state") { m.session.state.value.loaded }
        m.openAt("e1", 42)
        assertEquals("e1", m.session.thread.value)
        assertEquals(42L, m.session.focus.value)
        m.openAt("e2", null)
        assertEquals("e2", m.session.thread.value)
        assertEquals(42L, m.session.focus.value)
        m.session.stop()
    }

    @Test fun backWalksTheThreadsOpenedBeforeAndMainForgetsThem() = runBlocking {
        val m = model()
        until("state") { m.session.state.value.loaded }
        m.open("e1")
        m.open("e2")
        assertEquals("e1", m.previous.value)
        assertTrue(m.back())
        assertEquals("e1", m.session.thread.value)
        assertEquals(MAIN_THREAD, m.previous.value)
        assertTrue(m.back())
        assertEquals(MAIN_THREAD, m.session.thread.value)
        assertNull(m.previous.value)
        assertTrue(!m.back())

        // ← to main (no history) does not come back to the thread.
        m.open("e1")
        m.open(MAIN_THREAD, record = false)
        assertNull(m.previous.value)
        m.session.stop()
    }

    @Test fun theRoomIsKeptOnceItSettles() = runBlocking {
        val saved = Collections.synchronizedList(mutableListOf<RoomState>())
        val m = RoomModel("r1", MAIN_THREAD, MutableStateFlow(true), persist = { saved += it }) { scope ->
            val socket = RoomSocket(OkHttpClient(), server.url("/"), "/ws/r1", MAIN_THREAD, token = { "tok" }, backoff = RoomSocket.Backoff(50, 200))
            RoomSession("r1", socket, scope, MAIN_THREAD)
        }
        until("saved") { saved.isNotEmpty() }
        assertEquals("dex@x", saved.last().me)
        m.session.stop()
    }

    @Test fun theSameButtonClosesThePane() = runBlocking {
        val m = model()
        m.togglePane("people")
        assertEquals("people", m.pane.value)
        m.togglePane("doc")
        assertEquals("doc", m.pane.value)
        m.togglePane("doc")
        assertNull(m.pane.value)
        m.session.stop()
    }
}
