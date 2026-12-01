package cx.deco.android.features.docs

import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomSocket
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

/** The doc pane's model against a real WebSocket (MockWebServer upgrade) and the files route. */
@OptIn(ExperimentalCoroutinesApi::class)
class DocsModelTest {
    private lateinit var server: MockWebServer
    private val room = FakeRoom()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Owns the models: cleared in tearDown so nothing of theirs resumes on a Main that is gone. */
    private val store = ViewModelStore()
    private val sessions = mutableListOf<RoomSession>()
    private val models = mutableListOf<DocsModel>()

    /** Answers every command; doc.versions and doc.version answer like the Book does. */
    private class FakeRoom : WebSocketListener() {
        val received: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"jsonrpc":"2.0","method":"state","params":{"me":"dex@x","epics":[{"id":"e1","title":"T"}]}}""")
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = webSocket.close(code, null).let {}

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = ChatJson.parseToJsonElement(text).jsonObject
            received += frame
            val id = frame["id"]!!.jsonPrimitive.content
            when (frame["method"]!!.jsonPrimitive.content) {
                "doc.versions" -> webSocket.send("""{"jsonrpc":"2.0","method":"docVersions","params":{"epic":"e1","versions":[{"id":3,"by":["ana@x"],"msg_id":0,"ts":5,"size":9}]}}""")
                "doc.version" -> webSocket.send("""{"jsonrpc":"2.0","method":"docVersion","params":{"id":3,"epic":"e1","text":"# antes","by":["ana@x"],"msg_id":0,"ts":5}}""")
                "doc.get" -> webSocket.send("""{"jsonrpc":"2.0","method":"doc","params":{"epic":"e1","text":"# agora"}}""")
            }
            webSocket.send("""{"jsonrpc":"2.0","id":"$id","result":null}""")
        }

        fun methods() = synchronized(received) { received.map { it["method"]!!.jsonPrimitive.content } }
        fun frames(method: String) = synchronized(received) { received.filter { it["method"]?.jsonPrimitive?.content == method } }
    }

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        server = MockWebServer().apply { start() }
        server.enqueue(MockResponse.Builder().webSocketUpgrade(room).build())
    }

    @After fun tearDown() {
        // Cancelling is not finishing: a model's coroutine resumes on Main to end, so wait for that before
        // Main goes away (else the next runTest reports it as an uncaught exception).
        val jobs = models.map { it.viewModelScope.coroutineContext.job }
        store.clear()
        sessions.forEach { it.stop() }
        scope.cancel()
        runBlocking { withTimeout(5_000) { (jobs + scope.coroutineContext.job).forEach { it.join() } } }
        server.close()
        Dispatchers.resetMain()
    }

    private fun session(): RoomSession {
        val socket = RoomSocket(OkHttpClient(), server.url("/"), "/ws/r1", MAIN_THREAD, token = { "tok" }, backoff = RoomSocket.Backoff(50, 200))
        return RoomSession("r1", socket, scope).also { it.start(MutableStateFlow(true)); sessions += it }
    }

    private fun model(session: RoomSession): DocsModel =
        ViewModelProvider.create(store, viewModelFactory { initializer { DocsModel(session, ChatApi(server.url("/"), OkHttpClient()), "r1") } })[DocsModel::class].also { models += it }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    @Test fun prontoSavesTheWholeTextThenReadsItBack() = runBlocking {
        val session = session()
        val model = model(session)
        until("connected") { session.connected.value }
        model.edit("# antes")
        model.setDraft("# agora")
        val errors = mutableListOf<String>()
        model.done("e1") { errors += it }
        until("back to reading") { !model.ui.value.editing }
        assertEquals(listOf("doc", "doc.get"), room.methods().filter { it.startsWith("doc") })
        val saved = room.frames("doc").single()["params"]!!.jsonObject
        assertEquals("# agora", saved["text"]!!.jsonPrimitive.content)
        assertEquals("e1", saved["epic"]!!.jsonPrimitive.content)
        until("doc read back") { session.state.value.docs["e1"] == "# agora" }
        assertTrue(errors.isEmpty())
    }

    @Test fun versionsListAndOneOpensAboveTheDoc() = runBlocking {
        val session = session()
        val model = model(session)
        until("connected") { session.connected.value }
        model.showVersions("e1") {}
        until("versions") { session.state.value.docVersions["e1"]?.size == 1 }
        model.open(3) {}
        assertFalse(model.ui.value.versions)
        assertEquals(3L, model.ui.value.opened)
        until("old text") { session.state.value.docVersion?.text == "# antes" }
        model.restore("e1", "# antes") {}
        assertNull(model.ui.value.opened)
        until("restored as the doc") { room.frames("doc").any { it["params"]!!.jsonObject["text"]!!.jsonPrimitive.content == "# antes" } }
        until("and read back") { room.frames("doc.get").isNotEmpty() }
    }

    @Test fun aReminderWithoutWhenKeepsTheFormWithTheServersWords() = runBlocking {
        val session = session()
        server.enqueue(MockResponse.Builder().code(200).body("""{"id":"f1","reminder":{"ok":false,"error":"diga quando"}}""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"id":"f1","reminder":{"ok":true}}""").build())
        val model = model(session)
        until("connected") { session.connected.value } // the upgrade is the server's first answer
        model.newReminder()
        model.saveReminder {}
        assertEquals("", model.reminder.value!!.error) // no name, no text: nothing sent
        model.setReminder(name = "status", text = "poste o status")
        var saved = false
        model.saveReminder { saved = true }
        until("server's complaint") { model.reminder.value?.error == "diga quando" }
        model.setReminder(text = "todo dia às 9h, poste o status")
        model.saveReminder { saved = true }
        until("saved") { saved }
        assertNull(model.reminder.value)
    }
}
