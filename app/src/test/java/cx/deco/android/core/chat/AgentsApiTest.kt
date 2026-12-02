package cx.deco.android.core.chat

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The ✻ pane's and Agents na nuvem's routes and shapes (src/api.ts, shared/schemas.ts). */
class AgentsApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ChatApi

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = ChatApi(server.url("/"), OkHttpClient())
    }

    @After fun tearDown() = server.close()

    private fun ok(body: String = """{"ok":true}""") = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    private fun RecordedRequest.json(): JsonObject = ChatJson.parseToJsonElement(body!!.utf8()).jsonObject
    private fun RecordedRequest.line() = "$method ${url.encodedPath}"

    @Test fun agentsRoomDecodesTheServersShape() = runBlocking {
        ok(
            """{"claude_on":true,"sandboxes":[{"id":"s1","email":"dex@x","name":null,"state":"running","run_s":1,"rate":0.13,"disk_rate":null,"checked_at":null,"created_at":1}],
            "agents":[
              {"email":"dex@x","who":"Claude Opus 5.5","repo":"chat-android","seen_at":5,"listening":true,"all_rooms":false,
               "context":{"tokens":50000,"window":200000,"at":4,"limits":{"five_hour":{"p":42,"r":1900000000},"seven_day":{"p":18,"r":1900000001}}},
               "id":"ag1","client":"claude-code","machine":"m1","persona":"p1","delivery":true,"room":"Sala","role":null,"name":"claude"},
              {"email":"ana@x","who":"Codex","repo":null,"seen_at":null,"listening":false,"all_rooms":true,"context":null,"role":null,"name":"codex"}],
            "machines":[{"id":"m1","name":"MacBook","kind":"herdr-app","online":true,"seen_at":3,"on":true,"kinds":{"claude":"2.1","codex":"0.9"}},
                        {"id":"sb_s1","name":"dev","kind":"sandbox","online":true,"seen_at":null,"on":true}],
            "personas":[{"id":"p1","name":"claude","kind":"claude","machine":"m1","machine_name":"MacBook","online":true,"on":true,"listening":true}],
            "callable":[{"id":"p1","name":"claude","email":"dex@x","source":"agent","kind":"claude","machine":"m1","process":"ag1","on":true,"listening":true,"context":null}]}""",
        )
        val room = api.agentsRoom("b1")
        assertEquals("GET /api/books/b1/agents", server.takeRequest().line())
        assertTrue(room.claudeOn)
        val mine = room.agents.first()
        assertEquals("ag1", mine.agentId)
        assertEquals("p1", mine.persona)
        assertEquals(true, mine.delivery)
        assertEquals(25, mine.context?.percent)
        assertEquals(42.0, mine.context?.limits?.get("five_hour")?.p ?: 0.0, 0.0)
        val other = room.agents[1]
        assertNull(other.agentId)
        assertNull(other.delivery)
        assertEquals(setOf("claude", "codex"), room.machines.first().kinds!!.keys)
        assertEquals(3.0, room.machines.first().seenAt!!, 0.0)
        assertNull("an older app sends no kinds", room.machines[1].kinds)
        assertNull("a server from before #717", room.mine)
        assertTrue(room.machines[1].isSandbox)
        assertEquals("MacBook", room.personas.single().machineName)
        assertEquals("agent", room.callable.single().source)
    }

    @Test fun switchesGoWhereTheServerExpects() = runBlocking {
        ok("""{"ok":true,"claude_on":false}"""); ok(); ok(); ok(); ok()
        assertFalse(api.setClaude("b1", on = false))
        api.setDelivery("b1", on = true, persona = "p1")
        api.setDelivery("b1", on = false, machine = "sb_s1")
        api.setDelivery("b1", on = true, agent = "ag9")
        api.setDelivery("b1", on = false, all = true)

        val claude = server.takeRequest()
        assertEquals("POST /api/books/b1/claude", claude.line())
        assertEquals("false", claude.json()["on"]!!.jsonPrimitive.content)
        val persona = server.takeRequest()
        assertEquals("POST /api/books/b1/delivery", persona.line())
        assertEquals(setOf("on", "persona"), persona.json().keys)
        assertEquals("p1", persona.json()["persona"]!!.jsonPrimitive.content)
        assertEquals("sb_s1", server.takeRequest().json()["machine"]!!.jsonPrimitive.content)
        assertEquals("ag9", server.takeRequest().json()["agent"]!!.jsonPrimitive.content)
        val all = server.takeRequest().json()
        assertEquals(setOf("on", "all"), all.keys)
    }

    @Test fun roomAgentsDecodeWithTheConnectionThatRunsThem() = runBlocking {
        ok(
            """{"claude_on":true,"sandboxes":[],"agents":[{"email":"dex@x","who":"Claude","listening":true,"all_rooms":false,"context":null,"id":"c1","agent":"a_1","name":"claude"}],
            "machines":[{"id":"m1","name":"MacBook","kind":"herdr-app","online":false,"seen_at":3,"on":true,"kinds":{}}],
            "mine":[{"id":"a_1","name":"claude","kind":"claude","machine":"m1","machine_name":"MacBook","managed":true,"online":true,"on":true,"listening":true,
                     "working":false,"bound":true,"process":"c1","ran":true,"ended":false,"down_at":null,"switched_at":1,"server_now":2,"cli_old":false,"acks":true}]}""",
        )
        val room = api.agentsRoom("b1")
        val row = room.mine!!.single()
        assertEquals("a_1", row.id)
        assertEquals("MacBook", row.machineName)
        assertTrue(row.managed && row.on && row.listening)
        assertEquals("c1", row.process)
        assertEquals("a_1", room.agents.single().agent)
        assertEquals(emptyMap<String, String>(), room.machines.single().kinds)
    }

    @Test fun roomAgentsAddRenameRemove() = runBlocking {
        ok("""{"ok":true,"id":"a_2","name":"codex-2"}"""); ok(); ok()
        val added = api.addRoomAgent("b1", "m1", "codex", "codex-2")
        assertEquals("a_2", added.id)
        assertEquals("codex-2", added.name)
        api.renameRoomAgent("b1", "a_2", "revisor")
        api.removeRoomAgent("b1", "a_2")

        val create = server.takeRequest()
        assertEquals("POST /api/books/b1/room-agents", create.line())
        assertEquals(setOf("machine", "kind", "name"), create.json().keys)
        assertEquals("m1", create.json()["machine"]!!.jsonPrimitive.content)
        assertEquals("codex", create.json()["kind"]!!.jsonPrimitive.content)
        val rename = server.takeRequest()
        assertEquals("PATCH /api/books/b1/room-agents/a_2", rename.line())
        assertEquals("revisor", rename.json()["name"]!!.jsonPrimitive.content)
        assertEquals("DELETE /api/books/b1/room-agents/a_2", server.takeRequest().line())
    }

    @Test fun personasAddRenameRemove() = runBlocking {
        ok("""{"ok":true,"id":"p2","name":"revisor"}"""); ok(); ok()
        assertEquals("p2", api.createPersona("m1", "codex", "revisor", "b1"))
        api.renamePersona("p2", "critico")
        api.deletePersona("p2")

        val create = server.takeRequest()
        assertEquals("POST /api/personas", create.line())
        val body = create.json()
        assertEquals("m1", body["machine"]!!.jsonPrimitive.content)
        assertEquals("codex", body["kind"]!!.jsonPrimitive.content)
        assertEquals("revisor", body["name"]!!.jsonPrimitive.content)
        assertEquals("b1", body["book"]!!.jsonPrimitive.content)
        val rename = server.takeRequest()
        assertEquals("PATCH /api/personas/p2", rename.line())
        assertEquals("critico", rename.json()["name"]!!.jsonPrimitive.content)
        assertEquals("DELETE /api/personas/p2", server.takeRequest().line())
    }

    @Test fun aBlankNameIsLeftForTheServerToPick() = runBlocking {
        ok("""{"ok":true}""")
        assertNull(api.createPersona("m1", "claude", "  ", null))
        assertEquals(setOf("machine", "kind"), server.takeRequest().json().keys)
    }

    @Test fun refusalsCarryTheStatusAndTheServersWords() = runBlocking {
        server.enqueue(MockResponse.Builder().code(409).body("""{"error":"name taken"}""").build())
        val e = runCatching { api.createPersona("m1", "claude", "claude", "b1") }.exceptionOrNull() as ApiException
        assertEquals(409, e.status)
        assertEquals("name taken", e.message)
    }

    @Test fun sandboxesListAndActions() = runBlocking {
        ok(
            """{"connected":true,"claude":false,"studio":true,"studio_orgs":[{"slug":"deco","name":"deco.cx"}],
            "sandboxes":[{"id":"s1","name":null,"vm_id":"vm1","ready":false,"state":"starting","log":"…","created_at":1,"rate":0.13,"cost":0.5,"cost_unknown":null},
                         {"id":"s2","name":"site","vm_id":"","ready":true,"state":"running","created_at":2,"rate":0,"cost":0,"provider":"studio","title":"Site"}]}""",
        )
        ok(); ok(); ok(); ok(); ok("""{"ok":false,"log":"npm i","error":"exit 1"}"""); ok(); ok("""{"token":"t","url":"wss://api.freestyle.sh/v5/vms/vm1/pty?slug=claude&exec=x"}""")
        ok("""{"projects":[{"id":"pr1","title":"Loja"}]}""")

        val list = api.sandboxes("b1")
        assertTrue(list.connected)
        assertEquals("deco", list.studioOrgs.single().slug)
        assertTrue(list.sandboxes[0].preparing)
        assertFalse(list.sandboxes[0].costUnknown)
        assertTrue(list.sandboxes[1].isStudio)
        assertFalse(list.sandboxes[1].preparing)

        api.createSandbox("b1", name = "dev")
        api.createSandbox("b1", studioOrg = "deco", studioProject = "pr1")
        api.sandboxPower("s1", "pause")
        api.sandboxPower("s1", "start")
        val setup = api.sandboxSetup("s1")
        api.deleteSandbox("s1")
        val terminal = api.sandboxTerminal("s1")
        val projects = api.studioProjects("deco")

        assertEquals("GET /api/books/b1/sandboxes", server.takeRequest().line())
        val create = server.takeRequest()
        assertEquals("POST /api/books/b1/sandboxes", create.line())
        assertEquals("dev", create.json()["name"]!!.jsonPrimitive.content)
        val studio = server.takeRequest().json()["studio"]!!.jsonObject
        assertEquals("deco", studio["org"]!!.jsonPrimitive.content)
        assertEquals("pr1", studio["project"]!!.jsonPrimitive.content)
        assertEquals("POST /api/sandboxes/s1/pause", server.takeRequest().line())
        assertEquals("POST /api/sandboxes/s1/start", server.takeRequest().line())
        assertEquals("POST /api/sandboxes/s1/setup", server.takeRequest().line())
        assertEquals("exit 1", setup.error)
        assertEquals("DELETE /api/sandboxes/s1", server.takeRequest().line())
        assertEquals("POST /api/sandboxes/s1/terminal", server.takeRequest().line())
        assertEquals("t", terminal.token)
        assertEquals("GET /api/studio/orgs/deco/projects", server.takeRequest().line())
        assertEquals("Loja", projects.single().title)
    }

    @Test fun onlyPauseOrStartAreSent() {
        assertTrue(runCatching { runBlocking { api.sandboxPower("s1", "delete") } }.isFailure)
        assertEquals(0, server.requestCount)
    }

    @Test fun theAgentsPokeOfWsMeIsAnEvent() {
        assertEquals(RoomEvent.AgentsChanged("b1"), RoomEvent.parse("""{"jsonrpc":"2.0","method":"agents","params":{"book":"b1"}}"""))
        assertEquals(RoomEvent.AgentsChanged("*"), RoomEvent.parse("""{"jsonrpc":"2.0","method":"agents","params":{}}"""))
    }
}
