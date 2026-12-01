package cx.deco.android.core.chat

import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Collections

/** The room socket against a real WebSocket server (MockWebServer upgrades). */
class RoomSocketTest {
    private lateinit var server: MockWebServer
    /** Cancelled and drained by the rule when the test ends. */
    @get:Rule val main = MainDispatcherRule()
    private val scope = main.scope(Dispatchers.Default)
    private val events: MutableList<RoomEvent> = Collections.synchronizedList(mutableListOf())
    private val fast = RoomSocket.Backoff(initialMs = 50, maxMs = 200)

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After fun tearDown() {
        server.close()
    }

    /** A room that sends `state` on open and answers commands with [answer] (null = never). */
    private inner class Room(private val answer: (method: String, id: String) -> String? = { _, id -> """{"jsonrpc":"2.0","id":"$id","result":null}""" }) :
        WebSocketListener() {
        val received: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
        @Volatile var socket: WebSocket? = null

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
            webSocket.send("""{"jsonrpc":"2.0","method":"state","params":{"me":"dex@x","messages":[{"id":1,"text":"oi"}]}}""")
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = webSocket.close(code, null).let {}

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = ChatJson.parseToJsonElement(text).jsonObject
            received += frame
            answer(frame["method"]!!.jsonPrimitive.content, frame["id"]!!.jsonPrimitive.content)?.let(webSocket::send)
        }
    }

    private fun socket(path: String = "/ws/room1", thread: String? = MAIN_THREAD) =
        RoomSocket(OkHttpClient(), server.url("/"), path, thread, token = { "tok" }, backoff = fast).also { s ->
            s.onEvent = { events += it }
        }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    @Test fun connectsWithTheBearerAndDeliversState() = runBlocking {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(Room()).build())
        val socket = socket()
        socket.start(scope)

        until("state arrives") { events.any { it is RoomEvent.State } }
        val upgrade = server.takeRequest()
        assertEquals("/ws/room1", upgrade.url.encodedPath)
        assertEquals("main", upgrade.url.queryParameter("t"))
        assertEquals("Bearer tok", upgrade.headers["Authorization"])
        assertEquals(null, upgrade.headers["Origin"])
        assertTrue(socket.connected.value)
        socket.stop()
        assertFalse(socket.connected.value)
    }

    @Test fun commandsWaitForTheirAnswer() = runBlocking {
        val room = Room { method, id ->
            if (method == "msg.delete") """{"jsonrpc":"2.0","id":"$id","error":{"code":-32000,"message":"não é sua"}}"""
            else """{"jsonrpc":"2.0","id":"$id","result":null}"""
        }
        server.enqueue(MockResponse.Builder().webSocketUpgrade(room).build())
        val socket = socket()
        socket.start(scope)
        until("connected") { socket.connected.value }

        socket.send("msg", params { put("thread", "main"); put("text", "oi"); put("client_id", "k1") })
        val sent = room.received.single()
        assertEquals("2.0", sent["jsonrpc"]!!.jsonPrimitive.content)
        assertEquals("msg", sent["method"]!!.jsonPrimitive.content)
        assertEquals("k1", sent["params"]!!.jsonObject["client_id"]!!.jsonPrimitive.content)

        val refused = assertThrows<SocketException.Refused> { runBlocking { socket.send("msg.delete", params { put("id", 1) }) } }
        assertEquals("não é sua", refused.reason)
        socket.stop()
    }

    @Test fun noAnswerIsUnconfirmedNotSuccess() = runBlocking {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(Room { _, _ -> null }).build())
        val socket = socket()
        socket.start(scope)
        until("connected") { socket.connected.value }
        assertThrows<SocketException.Unconfirmed> { runBlocking { socket.send("msg", params(), timeoutMs = 200) } }
        socket.stop()
        assertThrows<SocketException.Offline> { runBlocking { socket.send("msg") } }
        Unit
    }

    @Test fun reconnectsWithTheLastCloseCode() = runBlocking {
        val first = Room()
        server.enqueue(MockResponse.Builder().webSocketUpgrade(first).build())
        server.enqueue(MockResponse.Builder().webSocketUpgrade(Room()).build())
        val socket = socket()
        socket.start(scope)
        until("first state") { events.count { it is RoomEvent.State } == 1 }
        server.takeRequest()

        first.socket!!.close(4001, "bye")
        until("second state") { events.count { it is RoomEvent.State } == 2 }
        assertEquals("4001", server.takeRequest().url.queryParameter("rc"))
        socket.stop()
    }

    @Test fun eachUpgradeCarriesTheResumeParametersOfThatMoment() = runBlocking {
        val first = Room()
        server.enqueue(MockResponse.Builder().webSocketUpgrade(first).build())
        server.enqueue(MockResponse.Builder().webSocketUpgrade(Room()).build())
        val socket = socket()
        var since = 0
        socket.resume = { if (since == 0) emptyMap() else mapOf("since" to "$since", "at" to "123") }
        socket.start(scope)
        until("first state") { events.count { it is RoomEvent.State } == 1 }
        assertEquals(null, server.takeRequest().url.queryParameter("since"))

        since = 42
        first.socket!!.close(4001, "bye")
        until("second state") { events.count { it is RoomEvent.State } == 2 }
        val again = server.takeRequest().url
        assertEquals("42", again.queryParameter("since"))
        assertEquals("123", again.queryParameter("at"))
        assertEquals("4001", again.queryParameter("rc"))
        socket.stop()
    }

    @Test fun refusedAtTheDoorIsFinal() = runBlocking {
        server.enqueue(MockResponse.Builder().code(403).build())
        val socket = socket()
        socket.start(scope)
        until("access lost") { events.contains(RoomEvent.AccessLost(removed = false)) }
        delay(300) // several backoffs' worth: no retry
        assertEquals(1, server.requestCount)
        assertFalse(socket.isRunning)
    }

    @Test fun livesOnlyWhileTheAppIsInTheForeground() = runBlocking {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(Room()).build())
        server.enqueue(MockResponse.Builder().webSocketUpgrade(Room()).build())
        val foreground = MutableStateFlow(false)
        val socket = socket(path = "/ws-me", thread = null)
        val job = socket.runWhile(scope, foreground)
        delay(150)
        assertEquals(0, server.requestCount)

        foreground.value = true
        until("connected in the foreground") { socket.connected.value }
        assertEquals("/ws-me", server.takeRequest().url.encodedPath)

        foreground.value = false
        until("dropped in the background") { !socket.connected.value && !socket.isRunning }

        foreground.value = true
        until("back") { socket.connected.value }
        job.cancel()
        until("stopped with its job") { !socket.isRunning }
    }
}
