package cx.deco.android.features.room

import cx.deco.android.R
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomSocket
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Collections

/**
 * "Deletar thread" and "Renomear thread" (decocms/chat threadActions.ts killThread / renameThread) against a real
 * WebSocket (MockWebServer upgrade) with test data: what is drawn at once, what is sent, the notice and its "Desfazer",
 * and what a refusal brings back.
 */
class ThreadKillRenameTest {
    @get:Rule val main = MainDispatcherRule()
    private lateinit var server: MockWebServer
    private val room = FakeRoom()

    /** dex@x owns e1; bia@x owns e2. The room answers every command, except the methods in [refuse]. */
    private class FakeRoom : WebSocketListener() {
        val received: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
        val refuse: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(
                """{"jsonrpc":"2.0","method":"state","params":{"me":"dex@x","members":["dex@x","bia@x"],"epics":[""" +
                    """{"id":"e1","title":"Corrigir login","owner":"dex@x"},{"id":"e2","title":"Da Bia","owner":"bia@x"}]}}""",
            )
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = webSocket.close(code, null).let {}

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = ChatJson.parseToJsonElement(text).jsonObject
            received += frame
            val id = frame["id"]!!.jsonPrimitive.content
            val method = frame["method"]!!.jsonPrimitive.content
            webSocket.send(
                if (method in refuse) {
                    """{"jsonrpc":"2.0","id":"$id","error":{"message":"unknown epic"}}"""
                } else {
                    """{"jsonrpc":"2.0","id":"$id","result":null}"""
                },
            )
        }

        fun frames(method: String) = received.filter { it["method"]?.jsonPrimitive?.content == method }
        fun params(method: String) = frames(method).map { it["params"]!!.jsonObject }
    }

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        server.enqueue(MockResponse.Builder().webSocketUpgrade(room).build())
    }

    @After fun tearDown() {
        server.close()
    }

    private fun model(thread: String = MAIN_THREAD, undoMs: Long = ThreadActions.KILL_UNDO_MS) = main.model {
        RoomModel("r1", thread, MutableStateFlow(true), killUndoMs = undoMs) { scope ->
            val socket = RoomSocket(OkHttpClient(), server.url("/"), "/ws/r1", MAIN_THREAD, token = { "tok" }, backoff = RoomSocket.Backoff(50, 200))
            RoomSession("r1", socket, scope, thread)
        }
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    private fun RoomModel.loaded() = runBlocking { until("state") { session.state.value.loaded } }

    @Test fun deletingHidesTheRowAtOnceAndSendsEpicKillFromTheMenu() = runBlocking {
        val m = model().apply { loaded() }
        m.kill("e1", ThreadActions.VIA_MENU)
        // Optimistic: gone before the room answers.
        assertNull(m.shown().epic("e1"))
        assertNotNull(m.session.state.value.epic("e1"))
        until("epic.kill") { room.frames("epic.kill").isNotEmpty() }
        val p = room.params("epic.kill").single()
        assertEquals("e1", p["id"]!!.jsonPrimitive.content)
        assertEquals("menu", p["via"]!!.jsonPrimitive.content)
        // "Thread deletada" with "Desfazer".
        val notice = m.notice.value!!
        assertEquals(R.string.thread_killed, notice.res)
        assertEquals(R.string.thread_undo, notice.action!!.label)
        m.session.stop()
    }

    @Test fun deletingTheOpenThreadGoesBackToMainWithViaHeader() = runBlocking {
        val m = model(thread = "e1").apply { loaded() }
        until("e1 open") { room.frames("thread.open").isNotEmpty() }
        m.kill("e1", ThreadActions.VIA_HEADER)
        assertEquals(MAIN_THREAD, m.session.thread.value)
        // Back does not return to the deleted thread.
        assertNull(m.previous.value)
        until("epic.kill") { room.frames("epic.kill").isNotEmpty() }
        assertEquals("header", room.params("epic.kill").single()["via"]!!.jsonPrimitive.content)
        m.session.stop()
    }

    @Test fun onlyWhoMayDeleteDoes() = runBlocking {
        val m = model().apply { loaded() }
        m.kill("e2", ThreadActions.VIA_MENU)
        assertNotNull(m.shown().epic("e2"))
        assertNull(m.notice.value)
        m.rename("e1", "x") // a later command: the room has seen everything before it
        until("epic.rename") { room.frames("epic.rename").isNotEmpty() }
        assertTrue(room.frames("epic.kill").isEmpty())
        m.session.stop()
    }

    @Test fun undoWithinTheWindowSendsEpicRestore() = runBlocking {
        val m = model().apply { loaded() }
        m.kill("e1", ThreadActions.VIA_MENU)
        until("epic.kill") { room.frames("epic.kill").isNotEmpty() }
        m.notice.value!!.action!!.run()
        until("epic.restore") { room.frames("epic.restore").isNotEmpty() }
        assertEquals("e1", room.params("epic.restore").single()["id"]!!.jsonPrimitive.content)
        until("Thread de volta") { m.notice.value?.res == R.string.thread_restored }
        assertNull(m.notice.value!!.action)
        m.session.stop()
    }

    @Test fun afterTheWindowThereIsNoUndo() = runBlocking {
        val m = model(undoMs = 150).apply { loaded() }
        m.kill("e1", ThreadActions.VIA_MENU)
        assertNotNull(m.notice.value?.action)
        until("notice gone") { m.notice.value == null }
        assertTrue(room.frames("epic.restore").isEmpty())
        m.session.stop()
    }

    @Test fun aRefusedDeleteBringsTheRowBackWithTheError() = runBlocking {
        room.refuse += "epic.kill"
        val m = model().apply { loaded() }
        m.kill("e1", ThreadActions.VIA_MENU)
        assertNull(m.shown().epic("e1"))
        until("error shown") { m.notice.value?.res == R.string.thread_kill_failed }
        assertNull(m.notice.value!!.action)
        assertNotNull(m.shown().epic("e1"))
        m.session.stop()
    }

    @Test fun aRefusedUndoSaysSo() = runBlocking {
        room.refuse += "epic.restore"
        val m = model().apply { loaded() }
        m.kill("e1", ThreadActions.VIA_MENU)
        m.notice.value!!.action!!.run()
        until("undo error") { m.notice.value?.res == R.string.thread_restore_failed }
        m.session.stop()
    }

    @Test fun renamingSendsTheTrimmedTitleAndDrawsItAtOnce() = runBlocking {
        val m = model().apply { loaded() }
        m.rename("e1", "  Corrigir login no Android  ")
        assertEquals("Corrigir login no Android", m.shown().epic("e1")!!.title)
        until("epic.rename") { room.frames("epic.rename").isNotEmpty() }
        val p = room.params("epic.rename").single()
        assertEquals("e1", p["id"]!!.jsonPrimitive.content)
        assertEquals("Corrigir login no Android", p["title"]!!.jsonPrimitive.content)
        m.session.stop()
    }

    @Test fun nothingToSaveSendsNothing() = runBlocking {
        val m = model().apply { loaded() }
        m.rename("e1", "")
        m.rename("e1", "   ")
        m.rename("e1", "Corrigir login")
        m.rename("e1", "  Corrigir login ")
        m.rename(MAIN_THREAD, "Sala")
        m.rename("e1", "Agora sim") // the one that goes
        until("epic.rename") { room.frames("epic.rename").isNotEmpty() }
        assertEquals(listOf("Agora sim"), room.params("epic.rename").map { it["title"]!!.jsonPrimitive.content })
        m.session.stop()
    }

    @Test fun aTitleIsAtMost200Characters() = runBlocking {
        val m = model().apply { loaded() }
        m.rename("e1", "a".repeat(250))
        until("epic.rename") { room.frames("epic.rename").isNotEmpty() }
        assertEquals(200, room.params("epic.rename").single()["title"]!!.jsonPrimitive.content.length)
        m.session.stop()
    }

    @Test fun aRefusedRenameBringsTheOldTitleBackWithTheError() = runBlocking {
        room.refuse += "epic.rename"
        val m = model().apply { loaded() }
        m.rename("e1", "Novo")
        assertEquals("Novo", m.shown().epic("e1")!!.title)
        until("error shown") { m.notice.value?.res == R.string.thread_rename_failed }
        assertEquals("Corrigir login", m.shown().epic("e1")!!.title)
        m.session.stop()
    }
}
