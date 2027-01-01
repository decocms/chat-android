package cx.deco.android.features.room

import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomSocket
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.Seen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A phone's threads list over the room's main chat does not read it (decocms/chat#1861): a read is what a person looked
 * at in that thread. What counts is what the room's socket tells the server: `t` and `covered` as it opens, and each
 * `thread.open`. "main" below is main read; "main covered" is main open under the list, and not read.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ListKeepsMainUnreadTest {
    /** A room's socket on loopback: it writes down what the app says and answers each command. */
    private class Room : AutoCloseable {
        val said = CopyOnWriteArrayList<String>()
        private val sockets = CopyOnWriteArrayList<Socket>()
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val origin get() = "http://127.0.0.1:${server.localPort}"

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    sockets += socket
                    thread(isDaemon = true) { runCatching { serve(socket) } }
                }
            }
        }

        private fun serve(socket: Socket) {
            val input = DataInputStream(socket.getInputStream())
            val out = socket.getOutputStream()
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.readUnsignedByte().toChar())
            val lines = head.split("\r\n")
            val url = (origin + lines.first().split(" ")[1]).toHttpUrl()
            val key = lines.first { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }.substringAfter(":").trim()
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
            )
            said += "open " + url.queryParameter("t") + if (url.queryParameter("covered") == "1") " covered" else ""
            out.write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray(),
            )
            out.flush()
            while (true) {
                val op = input.readUnsignedByte() and 0x0f
                var size = input.readUnsignedByte() and 0x7f
                if (size == 126) size = input.readUnsignedShort()
                val mask = ByteArray(4).also(input::readFully)
                val body = ByteArray(size).also(input::readFully)
                for (i in body.indices) body[i] = (body[i].toInt() xor mask[i % 4].toInt()).toByte()
                if (op == 8) return socket.close()
                if (op != 1) continue
                val frame = Json.parseToJsonElement(String(body)).jsonObject
                if (frame.getValue("method").jsonPrimitive.content == "thread.open") {
                    val params = frame.getValue("params").jsonObject
                    said += params.getValue("thread").jsonPrimitive.content +
                        if (params["covered"]?.jsonPrimitive?.content == "true") " covered" else ""
                }
                val answer = """{"jsonrpc":"2.0","id":${frame.getValue("id")},"result":{}}""".toByteArray()
                out.write(byteArrayOf(0x81.toByte(), answer.size.toByte()) + answer)
                out.flush()
            }
        }

        fun drop() = sockets.forEach { it.close() }

        override fun close() {
            server.close()
            drop()
        }
    }

    private val room = Room()
    private val app = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + app)
    private val http = OkHttpClient()

    /** The room model's own work runs on the main thread. */
    @Before
    fun main() = Dispatchers.setMain(app)

    @After
    fun end() {
        scope.cancel()
        Dispatchers.resetMain()
        room.close()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }

    /** The room as the screen opens it: [list] = on its threads list. */
    private suspend fun enter(thread: String = MAIN_THREAD, list: Boolean = false, state: RoomState = RoomState()): RoomModel {
        val realtime = ChatRealtime(room.origin.toHttpUrl(), http, token = { "token" }, backoff = RoomSocket.Backoff(10, 20))
        val model = withContext(app) {
            RoomModel("r1", thread, MutableStateFlow(true)) { RoomSession("r1", realtime.room("r1"), scope, thread, state, listOver = list) }
        }
        withTimeout(10_000) { model.session.connected.first { it } }
        quiet()
        return model
    }

    /** Waits until the app has nothing more to say. */
    private suspend fun quiet() {
        var size = -1
        while (size != room.said.size) {
            size = room.said.size
            delay(150)
        }
    }

    /** What the app says while [does] and after it. */
    private suspend fun says(does: () -> Unit): List<String> {
        val before = room.said.size
        withContext(app) { does() }
        quiet()
        return room.said.drop(before)
    }

    @Test
    fun `a room opened from the home on its list does not read main`() = runBlocking {
        val model = enter(list = true)
        assertEquals(listOf("open main covered"), room.said.toList())
        // The screen says the same again: nothing new to tell.
        assertEquals(emptyList<String>(), says { model.session.showList(true) })
    }

    @Test
    fun `Chat shows main and reads it, and the list covers it again`() = runBlocking {
        val model = enter(list = true)
        assertEquals(listOf("main"), says { model.session.showList(false) })
        assertEquals(listOf("main covered"), says { model.session.showList(true) })
    }

    @Test
    fun `a thread of the list is read, and main is not read on the way`() = runBlocking {
        val model = enter(list = true)
        assertEquals(
            listOf("t1"),
            says {
                model.open("t1", fromList = true)
                model.session.showList(false)
            },
        )
        // Back: the list again, over main.
        assertTrue(model.backToList)
        assertEquals(
            listOf("main covered"),
            says {
                model.back()
                model.session.showList(true)
            },
        )
    }

    @Test
    fun `the room's icon in a thread opens the list and does not read main, and Back returns to the thread`() = runBlocking {
        val model = enter(thread = "t1")
        assertEquals(
            listOf("main covered"),
            says {
                model.open(MAIN_THREAD, list = true)
                model.session.showList(true)
            },
        )
        assertFalse(model.backToList)
        assertEquals(
            listOf("t1"),
            says {
                model.back()
                model.session.showList(false)
            },
        )
    }

    @Test
    fun `a new ask of the open room goes to its list or to a thread without reading main`() = runBlocking {
        val model = enter(thread = "t1")
        assertEquals(listOf("main covered"), says { model.open(MAIN_THREAD, record = false, list = true) })
        assertEquals(listOf("t2"), says { model.open("t2", list = false) })
    }

    @Test
    fun `a socket that comes back under the list does not read main`() = runBlocking {
        enter(list = true)
        assertEquals(listOf("open main covered"), says { room.drop() }.distinct())
    }

    @Test
    fun `without the list everything is said as before`() = runBlocking {
        val model = enter()
        assertEquals(listOf("open main"), room.said.toList())
        assertEquals(listOf("t1"), says { model.open("t1") })
        assertEquals(listOf("main"), says { model.back() })
    }

    @Test
    fun `a line that comes to main under the list is unread, until the server says you saw it`() = runBlocking {
        val start = RoomState(me = "ana@x.com", loaded = true, seen = emptyList())
        val session = enter(list = true, state = start).session
        session.apply(RoomEvent.NewMessage(Message(id = 7, thread = MAIN_THREAD, author = "bia@x.com", text = "oi")))
        assertTrue(MAIN_THREAD in session.state.value.unreadThreads)
        assertFalse(session.state.value.sawAll(MAIN_THREAD))
        // A server without `covered` read main as you opened the room, as before: the app draws it read.
        session.apply(RoomEvent.Receipts(emptyList(), listOf(Seen("ana@x.com", MAIN_THREAD, read = 7))))
        assertFalse(MAIN_THREAD in session.state.value.unreadThreads)
        assertTrue(session.state.value.sawAll(MAIN_THREAD))
    }
}
