package cx.deco.android.features.apps

import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Connection
import cx.deco.android.core.chat.RoomState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppHostTest {
    @Test fun initializeSendsTheServerToolDescriptorAndUsesItsSchemaForArguments() = runBlocking {
        val ui = ChatJson.decodeFromString<ChatApi.AppUi>(
            """
            {
              "html": "<p>Example</p>",
              "tool": {
                "name": "overview",
                "title": "Overview",
                "description": "Activity summary",
                "inputSchema": {"type": "object", "properties": {"days": {"type": "integer"}}},
                "annotations": {"readOnlyHint": true}
              }
            }
            """.trimIndent(),
        )
        val env = TestEnv(ui)
        val source = AppSource.Connection(
            "connection", "overview", "Local title", mapOf("days" to "30", "extra" to "discard"),
        )
        val host = AppHost(source, env, this)

        host.load()

        assertEquals(ui.tool, initialize(host)["toolInfo"]?.jsonObject?.get("tool"))
        assertEquals(ChatJson.parseToJsonElement("""{"days":30}"""), withTimeout(1_000) { env.arguments.await() })
    }

    @Test fun initializeUsesTheConnectionToolWithAnObjectSchemaWhenNoDescriptorArrives() = runBlocking {
        val host = AppHost(AppSource.Connection("connection", "overview", "Overview"), TestEnv(), this)

        host.load()

        val expected = ChatJson.parseToJsonElement("""{"name":"overview","title":"Overview","inputSchema":{"type":"object"}}""")
        assertEquals(expected, initialize(host)["toolInfo"]?.jsonObject?.get("tool"))
    }

    @Test fun initializeOmitsToolInfoForRoomHtmlWithoutAnOpeningTool() = runBlocking {
        val host = AppHost(AppSource.Room("agenda", "file"), TestEnv(), this)

        host.load()

        assertFalse(initialize(host).containsKey("toolInfo"))
    }

    private suspend fun initialize(host: AppHost): JsonObject {
        val reply = CompletableDeferred<JsonObject>()
        host.deliver = { reply.complete(ChatJson.parseToJsonElement(it).jsonObject) }
        host.receive("""{"jsonrpc":"2.0","id":1,"method":"ui/initialize","params":{"protocolVersion":"2026-01-26"}}""")
        return withTimeout(1_000) { reply.await() }.getValue("result").jsonObject.getValue("hostContext").jsonObject
    }

    private class TestEnv(private val ui: ChatApi.AppUi = ChatApi.AppUi()) : AppEnv {
        override val roomId = "room"
        override val state = RoomState()
        override val thread = "main"
        override val theme = "light"
        override val locale = "en-US"
        val arguments = CompletableDeferred<JsonElement>()

        override suspend fun roomAudio(fileId: String): Pair<String, ByteArray> = error("Unexpected audio request")
        override suspend fun roomFile(fileId: String) = "<p>Room app</p>"
        override suspend fun appUI(connection: String, tool: String) = ui
        override suspend fun callTool(connection: String, name: String, arguments: JsonElement): JsonObject {
            this.arguments.complete(arguments)
            return buildJsonObject {}
        }
        override suspend fun setContext(connection: String, tool: String, text: String) = Unit
        override suspend fun connections() = emptyList<Connection>()
        override suspend fun command(method: String, params: JsonObject) = Unit
        override fun openLink(url: String) = Unit
    }
}
