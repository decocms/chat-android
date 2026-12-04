package cx.deco.android.features.chat

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InteractiveTest {
    private val ask = Message(
        id = 5, author = "dex@x", text = "Qual ícone?", kind = "agent", agentName = "claude-2",
        choices = """{"options":["Z3a","Z3b","Z3c"],"multi":true}""",
    )

    @Test fun choicesParse() {
        assertEquals(Choices(listOf("a", "b"), false, null), Choices.parse("""{"options":["a","b"]}"""))
        assertEquals(Choices.Closed.Terminal, Choices.parse("""{"options":["a"],"closed":"terminal"}""")!!.closed)
        assertEquals(Choices.Closed.Yes, Choices.parse("""{"options":["a"],"closed":true}""")!!.closed)
        assertNull(Choices.parse("nope"))
        // A person's message never asks.
        assertNull(Choices.of(ask.copy(kind = null)))
        assertTrue(Choices.isPermissionAsk(ask.copy(text = "⏸ Seu Claude quer rodar `make`", choices = """{"options":["Aprovar","Negar"]}""")))
        assertFalse(Choices.isPermissionAsk(ask))
    }

    private val card = """{"root":"c","state":{"n":3,"${'$'}file":"data/score.json"},"elements":{
        "c":{"type":"Card","props":{"title":"Placar"},"children":["f","ch"]},
        "f":{"type":"Field","props":{"label":"ok","value":{"${'$'}state":"/n"}}},
        "t":{"type":"Text","props":{"content":"Total: ${'$'}{/n} de ${'$'}{/total}"}},
        "ch":{"type":"Chart","props":{"kind":"bar","data":[{"label":"a","value":27},{"label":"b","value":23.5}]}},
        "s":{"type":"LineChart","props":{"labels":["x","y"],"series":[{"name":"ios","values":[1,2]},{"name":"android","values":[3,null]}]}},
        "sp":{"type":"Sparkline","props":{"values":[1,5,3]}}}}"""

    @Test fun cardsResolveStateTemplatesAndTheBoundFile() {
        val spec = CardSpec.parse(card)!!
        assertEquals("c", spec.root)
        assertEquals(listOf("f", "ch"), spec.elements["c"]!!.children)
        assertEquals("3", spec.text(spec.elements["f"]!!.props["value"]))
        val file = JsonObject(mapOf("total" to JsonPrimitive(10), "n" to JsonPrimitive(4)))
        assertEquals("Total: 4 de 10", spec.text(spec.elements["t"]!!.props["content"], file))
        assertEquals("Total: 3 de ", spec.text(spec.elements["t"]!!.props["content"]))
    }

    @Test fun chartPoints() {
        val spec = CardSpec.parse(card)!!
        assertEquals(listOf(CardSpec.Point("a", 27.0, ""), CardSpec.Point("b", 23.5, "")), spec.points(spec.elements["ch"]!!))
        assertEquals(
            listOf(CardSpec.Point("x", 1.0, "ios"), CardSpec.Point("y", 2.0, "ios"), CardSpec.Point("x", 3.0, "android")),
            spec.points(spec.elements["s"]!!),
        )
        assertEquals(listOf(1.0, 5.0, 3.0), spec.points(spec.elements["sp"]!!).map { it.value })
    }

    @Test fun boundFileAndLinks() {
        val files = listOf(Attachment("a", "score.json", ts = 1.0), Attachment("b", "data_score.json", ts = 5.0), Attachment("c", "other.json", ts = 9.0))
        assertEquals("b", CardSpec.boundFile("data/score.json", files)!!.id)
        assertNull(CardSpec.boundFile("missing.json", files))
        assertEquals("https://o/b/r1?t=e1", CardSpec.link("#ee1", "https://o", "r1"))
        assertEquals("https://o/b/r1#m4", CardSpec.link("#m4", "https://o", "r1"))
        assertEquals("https://x.com", CardSpec.link("https://x.com", "https://o", "r1"))
        assertNull(CardSpec.parse("{}"))
    }

    @Test fun onlyTheAgentsHumanAnswersAndAPickFillsTheReply() = runTest(UnconfinedTestDispatcher()) {
        val room = FakeRoom()
        room.state.value = RoomState().apply(RoomEvent.State(RoomSnapshot(me = "dex@x", messages = listOf(ask))), MAIN_THREAD)
        val model = ChatModel(room, backgroundScope)
        assertTrue(model.canAnswer(ask))
        model.pick("Z3a", ask)
        model.pick("Z3c", ask)
        assertEquals("Z3a · Z3c", model.ui.value.draft(MAIN_THREAD))
        assertEquals(5L, model.ui.value.replyingTo)
        model.pick("Z3a", ask)
        assertEquals("Z3c", model.ui.value.draft(MAIN_THREAD))
        // Someone else's agent: not yours to answer.
        assertFalse(model.canAnswer(ask.copy(author = "ana@x")))
        // Answered: the reply by its human closes it.
        val reply = Message(id = 6, author = "dex@x", text = "Z3c", replyTo = 5)
        room.state.value = room.state.value.apply(RoomEvent.NewMessage(reply), MAIN_THREAD)
        assertEquals(reply, model.answer(ask))
        assertFalse(model.canAnswer(ask))
        assertFalse(model.canAnswer(ask.copy(id = 7, choices = """{"options":["a"],"closed":true}""")))
    }

    @Test fun answerNowVoteAndClose() = runTest(UnconfinedTestDispatcher()) {
        val room = FakeRoom()
        val model = ChatModel(room, backgroundScope)
        model.answerNow("Aprovar", ask.copy(thread = "e1"))
        model.vote("p1", 1)
        model.closePoll("p1")
        runCurrent()
        val (method, params) = room.commands[0]
        assertEquals("msg", method)
        assertEquals("Aprovar", params["text"]!!.jsonPrimitive.content)
        assertEquals("e1", params["thread"]!!.jsonPrimitive.content)
        assertEquals("5", params["reply_to"]!!.jsonPrimitive.content)
        assertNotNull(params["client_id"])
        assertEquals("android", params["sent_via"]!!.jsonPrimitive.content)
        assertEquals(0, params["files"]!!.jsonArray.size)
        assertEquals("vote" to "1", room.commands[1].first to room.commands[1].second["opt"]!!.jsonPrimitive.content)
        assertEquals("poll.close", room.commands[2].first)
    }
}
