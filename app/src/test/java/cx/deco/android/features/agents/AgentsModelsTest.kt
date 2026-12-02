package cx.deco.android.features.agents

import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.SandboxCard
import cx.deco.android.testing.MainDispatcherRule
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The panes' models and the terminal against MockWebServer (REST and a real WebSocket upgrade). */
@OptIn(ExperimentalCoroutinesApi::class)
class AgentsModelsTest {
    @get:Rule val main = MainDispatcherRule()
    private lateinit var server: MockWebServer
    private lateinit var api: ChatApi

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = ChatApi(server.url("/"), OkHttpClient())
    }

    @After fun tearDown() {
        server.close()
    }

    private fun ok(body: String = """{"ok":true}""") = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    private val none = """{"claude_on":false,"sandboxes":[],"agents":[]}"""
    private val one = """{"claude_on":true,"sandboxes":[],"agents":[{"email":"dex@x","who":"Claude","listening":true,"id":"ag1","delivery":true}]}"""

    @Test fun theSetupCardSaysWhenYourAgentConnects() = runBlocking {
        ok(none); ok(one)
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }) }
        model.refresh()
        assertFalse(model.state.value.justConnected)
        model.refresh()
        assertTrue(model.state.value.justConnected)
    }

    @Test fun anAgentAlreadyThereIsNotNews() = runBlocking {
        ok(one); ok(one)
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }) }
        model.refresh(); model.refresh()
        assertFalse(model.state.value.justConnected)
    }

    @Test fun wsMeAgentsPokeRefetchesThisRoomOnly() = runBlocking {
        ok(none); ok(one)
        val changes = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }, changes = changes) }
        until("subscribed") { changes.subscriptionCount.value > 0 }
        changes.emit("other-room")
        changes.emit("b1")
        until("loaded") { model.state.value.room != null }
        changes.emit("*")
        until("reloaded") { model.state.value.room?.claudeOn == true }
        assertEquals(2, server.requestCount)
    }

    @Test fun aRefusedSwitchStaysOnScreenAfterTheReload() = runBlocking {
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"this agent follows its sandbox's switch"}""").build())
        ok(one)
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }) }
        val row = Agents.Mine("ag1", "claude", null, Agents.RowStatus.Listening, true, Agents.Switch(agent = "ag1"), null)
        model.setDelivery(row, false)
        until("reloaded") { model.state.value.room != null && "ag1" !in model.state.value.busy }
        assertEquals(400, model.state.value.error?.status)
        assertEquals("this agent follows its sandbox's switch", model.state.value.error?.message)
        val sent = server.takeRequest()
        assertEquals("/api/books/b1/delivery", sent.url.encodedPath)
        assertEquals("false", ChatJson.parseToJsonElement(sent.body!!.utf8()).jsonObject["on"]!!.jsonPrimitive.content)
    }

    @Test fun addingAnAgentGoesToRoomAgentsThenReloads() = runBlocking {
        ok("""{"ok":true,"id":"a_2","name":"codex"}""")
        ok("""{"claude_on":true,"sandboxes":[],"agents":[],"mine":[{"id":"a_2","name":"codex","kind":"codex","managed":true,"online":true,"on":true,"listening":false}]}""")
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }) }
        var done = false
        model.addOnComputer("m1", "codex", "@codex ") { done = true }
        until("added and reloaded") { done && model.state.value.room?.mine?.single()?.id == "a_2" && AgentsModel.ADD !in model.state.value.busy }
        val sent = server.takeRequest()
        assertEquals("POST /api/books/b1/room-agents", "${sent.method} ${sent.url.encodedPath}")
        assertEquals("""{"machine":"m1","kind":"codex","name":"codex"}""", sent.body!!.utf8())
        assertEquals(listOf("a_2"), Agents.mine(model.state.value.room!!, "dex@x").map { it.key })
    }

    @Test fun aTakenNameKeepsTheWizardOpenWithWhy() = runBlocking {
        server.enqueue(MockResponse.Builder().code(409).body("""{"error":"name taken"}""").build())
        ok(none)
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }) }
        var done = false
        model.addOnComputer("m1", "claude", "claude") { done = true }
        until("refused") { model.state.value.error != null && AgentsModel.ADD !in model.state.value.busy }
        assertFalse(done)
        assertEquals(Agents.AddError.Taken, Agents.addError(model.state.value.error!!.status))
    }

    @Test fun renameAndRemoveARoomAgentGoThroughTheRoom() = runBlocking {
        ok(); ok(none); ok(); ok(none)
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }) }
        val row = Agents.Mine("a_1", "claude", null, Agents.RowStatus.Listening, true, Agents.Switch(agent = "a_1"), null, persona = "a_1", roomAgent = true)
        var renamed = false
        model.rename(row, " revisor ") { renamed = true }
        until("renamed") { renamed && "a_1" !in model.state.value.busy }
        val rename = server.takeRequest()
        assertEquals("PATCH /api/books/b1/room-agents/a_1", "${rename.method} ${rename.url.encodedPath}")
        assertEquals("""{"name":"revisor"}""", rename.body!!.utf8())
        server.takeRequest()
        model.remove(row)
        until("removed") { server.requestCount >= 4 && "a_1" !in model.state.value.busy }
        val remove = server.takeRequest()
        assertEquals("DELETE /api/books/b1/room-agents/a_1", "${remove.method} ${remove.url.encodedPath}")
    }

    @Test fun toggleUsesTheServersAnswer() = runBlocking {
        ok("""{"ok":true,"claude_on":true}"""); ok(one)
        val model = main.model { AgentsModel(api, "b1", me = { "dex@x" }) }
        model.setClaude(true)
        until("done") { model.state.value.room?.claudeOn == true && AgentsModel.TOGGLE !in model.state.value.busy }
        assertEquals("/api/books/b1/claude", server.takeRequest().url.encodedPath)
    }

    @Test fun pauseOrStartFollowsTheCardAndSetupShowsItsLog() = runBlocking {
        ok(); ok("""{"connected":true,"claude":true,"sandboxes":[]}""")
        ok("""{"ok":true,"log":"npm i ok"}"""); ok("""{"connected":true,"claude":true,"sandboxes":[]}""")
        val model = main.model { SandboxesModel(api, "b1") }
        model.power(SandboxCard(id = "s1", state = "running", ready = true))
        until("reloaded") { model.state.value.list != null && "s1" !in model.state.value.busy }
        assertEquals("/api/sandboxes/s1/pause", server.takeRequest().url.encodedPath)
        server.takeRequest()
        model.setup(SandboxCard(id = "s1", ready = false))
        until("log") { model.state.value.log == "npm i ok" }
        assertEquals("/api/sandboxes/s1/setup", server.takeRequest().url.encodedPath)
    }

    @Test fun studioProjectsLoadOncePerOrg() = runBlocking {
        ok("""{"projects":[{"id":"p1","title":"Loja"}]}""")
        val model = main.model { SandboxesModel(api, "b1") }
        model.loadProjects("deco")
        until("projects") { model.state.value.projects["deco"] != null }
        model.loadProjects("deco")
        delay(100)
        assertEquals(1, server.requestCount)
    }

    /** A pty that checks the subprotocols, answers the resize with a prompt, echoes input, then exits. */
    private class Pty : WebSocketListener() {
        val received: MutableList<String> = Collections.synchronizedList(mutableListOf())
        @Volatile var protocols: String? = null

        override fun onOpen(webSocket: WebSocket, response: Response) {
            protocols = response.request.header("Sec-WebSocket-Protocol")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            received += text
            // "é" split across two frames.
            val prompt = "\u001b[32mcafé\u001b[0m $ ".toByteArray()
            val cut = prompt.indexOf(0xC3.toByte()) + 1
            webSocket.send(ByteString.of(*prompt.copyOfRange(0, cut)))
            webSocket.send(ByteString.of(*prompt.copyOfRange(cut, prompt.size)))
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            received += bytes.utf8()
            if (bytes.utf8() == "exit\r") webSocket.send("""{"type":"exited"}""") else webSocket.send((bytes.utf8().trimEnd('\r') + "\r\n").encodeUtf8())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = webSocket.close(code, null).let {}
    }

    @Test fun terminalConnectsWithTheCredentialAndDrawsTheScreen() = runBlocking {
        val pty = Pty()
        ok("""{"token":"tok-1","url":"wss://api.freestyle.sh/v5/vms/vm1/pty?slug=claude&exec=x"}""")
        server.enqueue(MockResponse.Builder().webSocketUpgrade(pty).build())
        val scope = main.scope()
        val local = server.url("/pty")
        var checked: String? = null
        val session = TerminalSession(api, SandboxCard(id = "s1", vmId = "vm1", state = "running", ready = true), scope, OkHttpClient()) { url, vm ->
            // The real check still runs; then the socket goes to the local pty.
            checked = Sandboxes.terminalEndpoint(url, vm)?.toString()
            if (checked != null) local else null
        }
        session.connect(80, 24)
        until("connected") { session.state.value.phase == TerminalSession.Phase.Connected }
        assertNotNull(checked)
        until("prompt") { session.state.value.screen == "café $ " }
        assertEquals("freestyle-pty, freestyle-identity.dG9rLTE", pty.protocols)
        assertEquals("""{"type":"resize","cols":80,"rows":24}""", pty.received.first())

        session.send("ls\r")
        until("echo") { session.state.value.screen == "café $ ls" && session.state.value.cursorLine == 1 }
        // The prompt keeps its color: "café" in green (SGR 32), the rest plain.
        assertEquals(2, session.state.value.lines[0].first { it.text == "café" }.style.fg)
        session.send("exit\r")
        until("exited") { session.state.value.phase == TerminalSession.Phase.Exited }
        session.close()
    }

    @Test fun terminalRefusesAnEndpointThatIsNotFreestyles() = runBlocking {
        ok("""{"token":"tok-1","url":"wss://evil.example/v5/vms/vm1/pty?slug=claude&exec=x"}""")
        val scope = main.scope()
        val session = TerminalSession(api, SandboxCard(id = "s1", vmId = "vm1"), scope, OkHttpClient())
        session.connect(80, 24)
        until("failed") { session.state.value.phase == TerminalSession.Phase.Failed }
        assertEquals(1, server.requestCount)
        assertNull("nothing typed reaches anyone", runCatching { session.send("x") }.exceptionOrNull())
    }
}
