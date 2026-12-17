package cx.deco.android.features.chat

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SocketException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ComposerTest {
    private val state = RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@x", members = listOf("dex@x", "gui@deco.cx", "rafael@deco.cx"),
                names = mapOf("gui@deco.cx" to "Gui Rodrigues", "rafael@deco.cx" to "Rafael"), handles = mapOf("gui@deco.cx" to "gui"),
                epics = listOf(Epic("e1", "Ícone do app"), Epic("e2", "Login", archived = true)),
            ),
        ),
        MAIN_THREAD,
    )

    @Test fun mentionsOfferPeopleAndThreads() {
        assertEquals("@gu", Mentions.token("oi @gu"))
        assertEquals("#", Mentions.token("veja #"))
        assertNull(Mentions.token("oi gui"))
        assertNull(Mentions.token("@gui "))
        assertEquals(listOf("gui@deco.cx"), Mentions.people(state, "@rod"))
        // You (dex@x) are not in your own @ list, as on the web.
        assertEquals(listOf("gui@deco.cx", "rafael@deco.cx"), Mentions.people(state, "@"))
        assertEquals(listOf("e1"), Mentions.threads(state, "#").map { it.id })
        assertEquals("@gui ", Mentions.handle(state, "gui@deco.cx"))
        assertEquals("@rafael ", Mentions.handle(state, "rafael@deco.cx"))
        assertEquals("oi @gui ", Mentions.insert("oi @gu", "@gui "))
    }

    @Test fun forwardQuoteAsTheWeb() {
        val messages = listOf(
            Message(id = 1, author = "gui@deco.cx", ts = 1_764_590_400_000.0, text = "linha 1\nlinha 2", files = listOf(Message.File("f1", "a.pdf"))),
            Message(id = 2, author = "rafael@deco.cx", ts = 1_764_590_460_000.0, text = "ok", files = listOf(Message.File("f2", "b.png"), Message.File("f3", "c.png"))),
        )
        val words = Forwarding.Words("Encaminhado de %1\$s", "Anexo: %1\$s", "Anexos: %1\$s")
        val quote = Forwarding.quote("Sala › Thread", messages, { state.displayName(it.author) }, words, ZoneOffset.UTC)
        assertEquals(
            "Encaminhado de Sala › Thread\n" +
                "> **Gui Rodrigues** · 12:00, 01/12/2025\n> linha 1\n> linha 2\n> Anexo: a.pdf\n" +
                ">\n" +
                "> **Rafael** · 12:01, 01/12/2025\n> ok\n> Anexos: b.png, c.png\n\n",
            quote,
        )
        assertEquals("Gui Rodrigues: linha 1\nlinha 2\n\nRafael: ok", Forwarding.copyText(messages) { state.displayName(it.author) })
    }

    @Test fun emojiSearchByName() {
        val list = listOf("😀" to "grinning face", "🎉" to "party popper")
        assertEquals(listOf("🎉"), Emoji.search("PARTY", list))
        assertEquals(2, Emoji.search(" ", list).size)
    }

    @Test fun attachmentsUploadWithinTheLimitsAndRideOnTheMessage() = runTest(UnconfinedTestDispatcher()) {
        val room = FakeRoom()
        val model = ChatModel(room, backgroundScope)
        model.attach(ByteArray(10), "a.pdf", "application/pdf")
        model.attach(ByteArray(10_000_001), "big.pdf", "application/pdf")
        assertEquals(ChatNotice.TooBig("big.pdf", 10), model.ui.value.notice)
        model.attach(ByteArray(10_000_001), "voz.m4a", "audio/mp4")
        runCurrent()
        assertEquals(listOf("a.pdf", "voz.m4a"), room.uploads)
        assertEquals(2, model.ui.value.attachments.size)
        model.detach("up2")
        // Files alone can be sent.
        assertTrue(model.canSend)
        model.send()
        runCurrent()
        assertEquals(listOf("up1"), room.sent.single().files)
        assertTrue(model.ui.value.attachments.isEmpty())
    }

    @Test fun atMostTenFiles() = runTest(UnconfinedTestDispatcher()) {
        val room = FakeRoom()
        val model = ChatModel(room, backgroundScope)
        repeat(11) { model.attach(ByteArray(1), "f$it", "text/plain") }
        runCurrent()
        assertEquals(10, model.ui.value.attachments.size)
        assertEquals(ChatNotice.TooManyFiles, model.ui.value.notice)
    }

    @Test fun aFailedUploadSaysWhy() = runTest(UnconfinedTestDispatcher()) {
        val room = FakeRoom().apply { failWith = SocketException.Refused("grande demais") }
        val model = ChatModel(room, backgroundScope)
        model.attach(ByteArray(1), "a", "text/plain")
        runCurrent()
        assertEquals(0, model.ui.value.uploading)
        assertEquals(ChatNotice.Failed("grande demais"), model.ui.value.notice)
    }

    @Test fun pollMarkDoneAndSelection() = runTest(UnconfinedTestDispatcher()) {
        val room = FakeRoom()
        val tasks = listOf(Epic.Task("t1", done = true), Epic.Task("t2", done = true))
        room.state.value = RoomState(me = "dex@x", epics = listOf(Epic("e1", tasks = tasks), Epic("e2", tasks = tasks, status = "done")),
            byId = mapOf(1L to Message(1, author = "a"), 2L to Message(2, author = "b"), 3L to Message(3, author = "c")))
        val model = ChatModel(room, backgroundScope)
        assertTrue(model.suggestsDone("e1"))
        assertFalse(model.suggestsDone("e2"))
        assertFalse(model.suggestsDone(MAIN_THREAD))
        model.createPoll(" Sexta tem deploy? ", listOf("Sim", " ", "Não"), multi = false)
        model.markDone("e1")
        runCurrent()
        val (poll, params) = room.commands[0]
        assertEquals("poll.create", poll)
        assertEquals("Sexta tem deploy?", params["question"]!!.jsonPrimitive.content)
        assertEquals(listOf("Sim", "Não"), params["options"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("epic.status", room.commands[1].first)
        assertEquals("done", room.commands[1].second["status"]!!.jsonPrimitive.content)
        model.startSelecting(3)
        model.toggleSelected(1)
        assertEquals(listOf(1L, 3L), model.selection().map { it.id })
        model.toggleSelected(3)
        assertEquals(listOf(1L), model.selection().map { it.id })
        model.stopSelecting()
        assertFalse(model.ui.value.selecting)
    }

    @Test fun appendAddsASpaceForWordsNotForEmoji() = runTest(UnconfinedTestDispatcher()) {
        val model = ChatModel(FakeRoom(), backgroundScope)
        model.setDraft("oi")
        model.append("🎉")
        model.append("tudo bem")
        assertEquals("oi🎉 tudo bem", model.ui.value.draft(MAIN_THREAD))
    }
}
