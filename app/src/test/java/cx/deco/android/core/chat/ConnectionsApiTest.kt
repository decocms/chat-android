package cx.deco.android.core.chat

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Track F's REST: room files, MCP connections and their sign-in (apps.*, files.upload). */
class ConnectionsApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ChatApi

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = ChatApi(server.url("/"), OkHttpClient())
    }

    @After fun tearDown() = server.close()

    private fun respond(code: Int = 200, body: String = "{}", location: String? = null) =
        server.enqueue(MockResponse.Builder().code(code).body(body).apply { if (location != null) addHeader("Location", location) }.build())

    @Test fun uploadSendsTheBytesWithTypeAndEncodedName() = runBlocking {
        respond(body = """{"id":"f1","name":"notas da sala.md","type":"text/markdown","size":3,"author":"dex@deco.cx","ts":1}""")
        val file = api.upload("b1", "abc".toByteArray(), "notas da sala.md", "text/markdown")
        assertEquals("f1", file.id)
        val request = server.takeRequest()
        assertEquals("POST /api/books/b1/files", "${request.method} ${request.url.encodedPath}")
        assertEquals("notas%20da%20sala.md", request.headers["x-filename"])
        assertTrue(request.headers["content-type"]!!.startsWith("text/markdown"))
        assertEquals("abc", request.body!!.utf8())
    }

    @Test fun connectionsDecodeAppsToolsAndScope() = runBlocking {
        respond(
            body = """{"connections":[{"id":"abc123abc123","title":"deco Studio","host":"studio.decocms.com","scope":"room","owner":"g@deco.cx",
            "mine":false,"created_at":1,"auth":"identity","signed_in":true,"apps":[{"tool":"board","title":"Quadro","description":"Tarefas","screen":true}],
            "tools":[{"name":"TASK_LIST","description":"Lista","read_only":true,"app":false}],"context":{}}]}""",
        )
        val c = api.connections("b1").single()
        assertEquals("room", c.scope)
        assertTrue(c.signedIn)
        assertFalse(c.mine)
        assertEquals("Quadro", c.apps.single().title)
        assertEquals("TASK_LIST", c.tools.single().name)
        assertEquals("/api/books/b1/connections", server.takeRequest().url.encodedPath)
    }

    @Test fun connectSaysWhetherItNeedsSignInFirst() = runBlocking {
        respond(body = """{"ok":true,"connection":{"id":"c1","title":"X","host":"x.com","scope":"me","mine":true,"signed_in":false,"apps":[],"tools":[],"needs_sign_in":true}}""")
        val (connection, needs) = api.connect("b1", "https://x.com/mcp", "me", " X ")
        assertEquals("c1", connection?.id)
        assertTrue(needs)
        val body = ChatJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("https://x.com/mcp", body["url"]!!.jsonPrimitive.content)
        assertEquals("me", body["scope"]!!.jsonPrimitive.content)
        assertEquals("X", body["title"]!!.jsonPrimitive.content)
    }

    @Test fun aRefusedConnectionCarriesTheServersMessage() = runBlocking {
        respond(code = 400, body = """{"error":"URL inválida"}""")
        val error = runCatching { api.connect("b1", "https://x", "me", null) }.exceptionOrNull() as ApiException
        assertEquals(400, error.status)
        assertEquals("URL inválida", error.message)
    }

    @Test fun callToolReturnsTheResultAndUiTheHtml() = runBlocking {
        respond(body = """{"result":{"content":[{"type":"text","text":"ok"}]}}""")
        respond(body = """{"html":"<p>app</p>","tool":{"name":"board"}}""")
        val result = api.callTool("b1", "c1", "TASK_LIST", buildJsonObject { put("q", 1) })
        assertTrue(result.toString().contains("\"text\":\"ok\""))
        assertEquals("<p>app</p>", api.appUI("b1", "c1", "board"))
        val call = server.takeRequest()
        assertEquals("/api/books/b1/connections/c1/call", call.url.encodedPath)
        assertTrue(call.body!!.utf8().contains("\"arguments\":{\"q\":1}"))
        assertEquals("board", server.takeRequest().url.queryParameter("tool"))
    }

    @Test fun removeAndSignOutHitTheirRoutes() = runBlocking {
        respond(); respond(); respond()
        api.removeConnection("b1", "c1")
        api.signOutConnection("b1", "c1")
        api.setAppContext("b1", "c1", "board", "x".repeat(5000))
        assertEquals("DELETE /api/books/b1/connections/c1", server.takeRequest().let { "${it.method} ${it.url.encodedPath}" })
        assertEquals("/api/books/b1/connections/c1/signout", server.takeRequest().url.encodedPath)
        val context = ChatJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals(4000, context["text"]!!.jsonPrimitive.content.length)
    }

    @Test fun signinFollowsNoRedirectAndReturnsTheServersPage() = runBlocking {
        respond(code = 302, location = "https://auth.example.com/authorize?state=s1")
        assertEquals("https://auth.example.com/authorize?state=s1", api.connectionSignin("b1", "c1"))
        val request = server.takeRequest()
        assertEquals("/api/books/b1/connections/c1/signin", request.url.encodedPath)
        assertEquals(1, server.requestCount)
    }

    @Test fun finishingTheSigninOnlyCallsOurCallback() = runBlocking {
        val elsewhere = "https://evil.example.com/api/mcp-oauth/callback?code=1"
        assertFalse(api.finishConnectionSignin(elsewhere))
        assertFalse(api.finishConnectionSignin(server.url("/api/books/b1").toString()))
        assertEquals(0, server.requestCount)

        respond(code = 302, location = "/b/b1#app:c1")
        assertTrue(api.finishConnectionSignin(server.url("/api/mcp-oauth/callback?code=1&state=s").toString()))
        assertEquals("1", server.takeRequest().url.queryParameter("code"))

        respond(code = 400, body = "<html>erro</html>")
        assertFalse(api.finishConnectionSignin(server.url("/api/mcp-oauth/callback?code=2").toString()))
    }

    @Test fun connsEventBumpsTheVersionAndEpicsCarryTheirFiles() {
        assertEquals(RoomEvent.Connections, RoomEvent.parse("""{"jsonrpc":"2.0","method":"conns","params":{}}"""))
        val state = RoomState().apply(RoomEvent.Connections, MAIN_THREAD).apply(RoomEvent.Connections, MAIN_THREAD)
        assertEquals(2, state.connectionsVersion)

        val epics = RoomEvent.parse(
            """{"jsonrpc":"2.0","method":"epics","params":{"epics":[{"id":"e1","title":"T","files":[{"id":"f1","name":"a.png","type":"image/png","n":2}]},{"id":"e2"}]}}""",
        ) as RoomEvent.Epics
        assertEquals(2, epics.epics[0].files!!.single().n)
        assertNull(epics.epics[1].files)

        val pins = RoomEvent.parse("""{"jsonrpc":"2.0","method":"pins","params":{"pins":[{"id":"p1","kind":"live","ref":"https://x.dev","author":"g@deco.cx","ts":1}]}}""") as RoomEvent.Pins
        assertEquals("g@deco.cx", pins.pins.single().author)
    }
}
