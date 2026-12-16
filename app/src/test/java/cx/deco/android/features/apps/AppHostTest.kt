package cx.deco.android.features.apps

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Connection
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.AppDraft
import cx.deco.android.features.chat.AppQuote
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppHostTest {
    private class FakeEnv : AppEnv {
        override val roomId = "room1"
        override var state = RoomState(
            title = "deco.chat Android",
            me = "dex@deco.cx",
            names = mapOf("dex@deco.cx" to "Dex"),
            members = listOf("dex@deco.cx"),
            epics = listOf(Epic("e1", "Arquivos", tasks = listOf(Epic.Task("t1", "Viewer")))),
            byId = mapOf(1L to Message(1, author = "dex@deco.cx", text = "oi")),
        )
        override val thread = "main"
        override val theme = "dark"
        override val locale = "pt-BR"
        val commands = mutableListOf<Pair<String, JsonObject>>()
        val calls = mutableListOf<Triple<String, String, JsonElement>>()
        val links = mutableListOf<String>()
        val contexts = mutableListOf<String>()
        override suspend fun roomAudio(fileId: String) = "audio/mpeg" to byteArrayOf(0, 1, 2)
        override suspend fun roomFile(fileId: String) = "<!DOCTYPE html><p>$fileId</p>"
        override suspend fun appUI(connection: String, tool: String) = "<p>$tool</p>"
        override suspend fun callTool(connection: String, name: String, arguments: JsonElement): JsonElement {
            calls += Triple(connection, name, arguments)
            return buildJsonObject { put("called", name) }
        }
        override suspend fun setContext(connection: String, tool: String, text: String) { contexts += text }
        override suspend fun connections() = listOf(Connection("c1", "Studio", tools = listOf(Connection.Tool("TASK_LIST"))))
        override suspend fun command(method: String, params: JsonObject) { commands += method to params }
        override fun openLink(url: String) { links += url }
        var composer = false
        val drafts = mutableListOf<AppDraft>()
        override val canCompose get() = composer
        override fun compose(draft: AppDraft): Boolean { drafts += draft; return true }
    }

    private val env = FakeEnv()
    private val out = mutableListOf<JsonObject>()

    private fun TestScope.host(source: AppSource = AppSource.Room("placar", "f2")) =
        AppHost(source, env, this).also { h -> h.deliver = { out += ChatJson.parseToJsonElement(it).jsonObject } }

    private fun rpc(id: Int?, method: String, params: String = "{}") =
        """{"jsonrpc":"2.0",${if (id != null) "\"id\":$id," else ""}"method":"$method","params":$params}"""

    private fun answer(id: Int) = out.first { it["id"]?.jsonPrimitive?.content == "$id" }

    @Test fun initializeTellsTheAppWhereItRuns() = runTest {
        val h = host()
        h.receive(rpc(1, "ui/initialize", """{"protocolVersion":"2025-11-21"}"""))
        advanceUntilIdle()
        val result = answer(1)["result"]!!.jsonObject
        assertEquals("2025-11-21", result["protocolVersion"]!!.jsonPrimitive.content)
        val context = result["hostContext"]!!.jsonObject
        assertEquals("dark", context["theme"]!!.jsonPrimitive.content)
        assertEquals("deco.chat Android", context["room"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("Dex", context["user"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("mobile", context["platform"]!!.jsonPrimitive.content)
    }

    @Test fun afterInitializedTheAppGetsToolInputThenTheRoom() = runTest {
        val h = host()
        h.load()
        assertEquals("<!DOCTYPE html><p>f2</p>", h.html.value)
        h.receive(rpc(null, "ui/notifications/initialized"))
        advanceUntilIdle()
        assertEquals(listOf("ui/notifications/tool-input", "ui/notifications/tool-result"), out.map { it["method"]!!.jsonPrimitive.content })
        val text = out[1]["params"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        val room = ChatJson.parseToJsonElement(text).jsonObject
        assertEquals("deco.chat Android", room["room"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("oi", room["messages"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun aConnectionAppsFirstResultIsItsTool() = runTest {
        val h = host(AppSource.Connection("c1", "board", "Quadro"))
        h.load()
        h.receive(rpc(null, "ui/notifications/initialized"))
        advanceUntilIdle()
        assertEquals("board", out[1]["params"]!!.jsonObject["called"]!!.jsonPrimitive.content)
        h.receive(rpc(2, "tools/call", """{"name":"TASK_LIST","arguments":{"q":1}}"""))
        advanceUntilIdle()
        assertEquals("TASK_LIST", env.calls.last().second)
        assertEquals("TASK_LIST", answer(2)["result"]!!.jsonObject["called"]!!.jsonPrimitive.content)
        h.receive(rpc(3, "tools/list"))
        advanceUntilIdle()
        assertTrue(answer(3)["result"]!!.jsonObject["tools"]!!.jsonArray.isEmpty())
    }

    @Test fun postingAsYouAsksFirst() = runTest {
        val h = host()
        h.receive(rpc(5, "tools/call", """{"name":"deco_chat_post","arguments":{"text":"oi do app"}}"""))
        advanceUntilIdle()
        val consent = assertNotNull(h.consent.value).let { h.consent.value!! }
        assertEquals("postar", consent.what)
        assertEquals("oi do app", consent.detail)
        assertTrue(env.commands.isEmpty())
        consent.answer(true)
        advanceUntilIdle()
        assertNull(h.consent.value)
        val (method, params) = env.commands.single()
        assertEquals("msg", method)
        assertEquals("oi do app", params["text"]!!.jsonPrimitive.content)
        assertEquals("main", params["thread"]!!.jsonPrimitive.content)
        assertEquals("android", params["sent_via"]!!.jsonPrimitive.content)
        assertNotNull(answer(5)["result"])
    }

    @Test fun aComposeMessageFillsTheComposerWithoutAskingOrPosting() = runTest {
        env.composer = true
        val h = host()
        h.receive(rpc(1, "ui/initialize"))
        advanceUntilIdle()
        val context = answer(1)["result"]!!.jsonObject["hostContext"]!!.jsonObject
        assertEquals("true", context["deco-chat/compose"]!!.jsonPrimitive.content)
        assertEquals("true", context["vibebook/compose"]!!.jsonPrimitive.content)
        h.receive(
            rpc(
                2, "ui/message",
                """{"role":"user","content":[
                  {"type":"text","text":"  Linha 3 do contrato  ","_meta":{"deco-chat/compose":true,"deco-chat/reference":{"label":"Contrato   §3"}}},
                  {"type":"text","text":"O que acha disso?","_meta":{"vibebook/compose":true}}]}""",
            ),
        )
        advanceUntilIdle()
        assertNull(h.consent.value)
        assertTrue(env.commands.isEmpty())
        assertEquals(listOf(AppDraft("O que acha disso?", listOf(AppQuote("Contrato §3", "Linha 3 do contrato")))), env.drafts)
        assertNotNull(answer(2)["result"])
        // A message without the compose key is still a post, asked first.
        h.receive(rpc(3, "ui/message", """{"role":"user","content":[{"type":"text","text":"posta isso"}]}"""))
        advanceUntilIdle()
        assertEquals("posta isso", h.consent.value!!.detail)
        h.consent.value!!.answer(false)
        advanceUntilIdle()
        assertEquals(1, env.drafts.size)
    }

    @Test fun withoutAComposerTheHostDoesNotOfferIt() = runTest {
        val h = host()
        h.receive(rpc(1, "ui/initialize"))
        advanceUntilIdle()
        assertNull(answer(1)["result"]!!.jsonObject["hostContext"]!!.jsonObject["deco-chat/compose"])
        assertNull(AppHost.appDraft(ChatJson.parseToJsonElement("""[{"type":"text","text":"x","_meta":{"deco-chat/compose":true}},{"type":"text","text":"y"}]""").jsonArray))
    }

    @Test fun inlineAppsMeasureTheirPage() {
        assertTrue(AppHost.withShim("<p>x</p>", measure = true).contains("size-changed"))
        assertTrue(!AppHost.withShim("<p>x</p>").contains("size-changed"))
    }

    @Test fun cancelledWritesDoNothingAndAnswerAnError() = runTest {
        val h = host()
        h.receive(rpc(6, "tools/call", """{"name":"deco_chat_add_task","arguments":{"title":"Zoom","epic_id":"e1"}}"""))
        advanceUntilIdle()
        assertEquals("Arquivos: Zoom", h.consent.value!!.detail)
        h.consent.value!!.answer(false)
        advanceUntilIdle()
        assertTrue(env.commands.isEmpty())
        assertEquals("cancelado", answer(6)["error"]!!.jsonObject["message"]!!.jsonPrimitive.content)
    }

    @Test fun linksMustBeHttpAndAsk() = runTest {
        val h = host()
        h.receive(rpc(7, "ui/open-link", """{"url":"javascript:alert(1)"}"""))
        advanceUntilIdle()
        assertNotNull(answer(7)["error"])
        assertNull(h.consent.value)
        h.receive(rpc(8, "ui/open-link", """{"url":"https://decocms.com"}"""))
        advanceUntilIdle()
        assertEquals("abrir um link", h.consent.value!!.what)
        h.consent.value!!.answer(true)
        advanceUntilIdle()
        assertEquals(listOf("https://decocms.com"), env.links)
    }

    @Test fun displayModeSizeAndContext() = runTest {
        val h = host(AppSource.Connection("c1", "board", "Quadro"))
        h.receive(rpc(9, "ui/request-display-mode", """{"mode":"fullscreen"}"""))
        h.receive(rpc(null, "ui/notifications/size-changed", """{"height":520}"""))
        h.receive(rpc(10, "ui/update-model-context", """{"content":[{"type":"text","text":"3 tarefas"}]}"""))
        h.receive(rpc(11, "nope/what"))
        advanceUntilIdle()
        assertTrue(h.fullscreen.value)
        assertEquals(520, h.height.value)
        assertEquals(listOf("3 tarefas"), env.contexts)
        assertEquals("fullscreen", answer(9)["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        assertNotNull(answer(11)["error"])
    }

    @Test fun roomAudioReturnsMetadataAndBinarySeparately() = runTest {
        val h = host()
        h.receive(rpc(14, "tools/call", """{"name":"deco_chat_file","arguments":{"file_id":"0123456789abcdef"}}"""))
        h.receive(rpc(15, "tools/call", """{"name":"deco_chat_file","arguments":{"file_id":"../other"}}"""))
        advanceUntilIdle()
        val result = answer(14)["result"]!!.jsonObject
        assertEquals("AAEC", result["_decoAudioBase64"]!!.jsonPrimitive.content)
        assertEquals("3", result["structuredContent"]!!.jsonObject["size"]!!.jsonPrimitive.content)
        assertEquals("true", answer(15)["result"]!!.jsonObject["isError"]!!.jsonPrimitive.content)
    }

    @Test fun roomAppsListTheRoomTools() = runTest {
        val h = host()
        h.receive(rpc(12, "tools/list"))
        h.receive(rpc(13, "tools/call", """{"name":"deco_chat_connections"}"""))
        advanceUntilIdle()
        assertEquals(AppHost.ROOM_TOOLS, answer(12)["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content })
        assertTrue(answer(13).toString().contains("TASK_LIST"))
    }

    @Test fun theShimRunsFirstAndDeliveryIsAStringLiteral() {
        val html = AppHost.withShim("<!doctype html><meta http-equiv=\"Content-Security-Policy\" content=\"x\"><p>app</p>")
        assertTrue(html.startsWith("<!doctype html><script>(function(){"))
        assertTrue(html.indexOf("Content-Security-Policy") > html.indexOf("decoHost"))
        assertTrue(AppHost.withShim("<p>x</p>").startsWith("<script>"))
        val script = AppHost.deliverScript("""{"a":"'); alert(1); ('"}""")
        assertEquals("window.__decoDeliver(${JsonPrimitive("""{"a":"'); alert(1); ('"}""")})", script)
        assertTrue(script.startsWith("window.__decoDeliver(\"{\\\"a\\\""))
    }

    @Test fun roomAppsAreTheNewestPerNameAndPinnedAppsResolve() {
        val files = listOf(
            Attachment("f1", "apps/placar.html", "text/html", ts = 1.0),
            Attachment("f2", "apps/placar.html", "text/html", ts = 2.0),
            Attachment("f3", "apps/notes.txt", "text/plain", ts = 3.0),
            Attachment("f4", "outros/x.html", "text/html", ts = 4.0),
        )
        assertEquals(listOf("placar" to "f2"), AppsModel.roomApps(files).map { it.first to it.second.id })
        assertEquals(AppSource.Room("placar", "f2"), AppsModel.source(AppLaunch.Request("r", "room", "placar", "placar"), files, emptyList()))
        val c = Connection("abc123abc123", "Studio", apps = listOf(Connection.App("board", "Quadro")))
        assertEquals(AppSource.Connection("abc123abc123", "board", "Quadro"), AppsModel.source(AppLaunch.Request("r", "abc123abc123", "board", "x"), files, listOf(c)))
        assertNull(AppsModel.source(AppLaunch.Request("r", "zzz", "board", "x"), files, listOf(c)))
    }
}
