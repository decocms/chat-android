package cx.deco.android.features.chat

import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.MessageVersion
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SocketException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A room that records what the chat asks of it and answers as told. */
class FakeRoom(override val roomId: String = "r${System.nanoTime()}") : ChatRoom {
    data class Sent(val text: String, val thread: String, val replyTo: Long?, val clientId: String, val files: List<String>)

    override val state = MutableStateFlow(RoomState(me = "dex@x", loaded = true))
    override val thread = MutableStateFlow(MAIN_THREAD)
    override val loadingOlder = MutableStateFlow(false)
    override val events = MutableSharedFlow<RoomEvent>(extraBufferCapacity = 16)
    val sent = mutableListOf<Sent>()
    val commands = mutableListOf<Pair<String, JsonObject>>()
    var failWith: Exception? = null
    var opened = mutableListOf<String>()

    override fun open(thread: String) {
        opened += thread
        this.thread.value = thread
    }
    override fun loadOlder() = Unit
    override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) {
        sent += Sent(text, thread, replyTo, clientId, files)
        failWith?.let { throw it }
    }
    override suspend fun command(method: String, params: JsonObject) {
        commands += method to params
        failWith?.let { throw it }
    }
    val uploads = mutableListOf<String>()
    override suspend fun upload(bytes: ByteArray, name: String, type: String): cx.deco.android.core.chat.Attachment {
        uploads += name
        failWith?.let { throw it }
        return cx.deco.android.core.chat.Attachment("up${uploads.size}", name, type, bytes.size.toDouble())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatModelTest {
    private lateinit var room: FakeRoom
    private lateinit var scope: TestScope
    private lateinit var model: ChatModel

    @Before fun setUp() {
        room = FakeRoom()
        scope = TestScope(UnconfinedTestDispatcher())
        model = ChatModel(room, scope.backgroundScope)
    }

    @Test fun sendPostsTheDraftWithItsReplyAndClearsIt() = scope.runTest {
        model.setDraft("  oi  ")
        model.reply(7)
        model.send()
        runCurrent()
        val sent = room.sent.single()
        assertEquals("oi", sent.text)
        assertEquals(7L, sent.replyTo)
        assertEquals(MAIN_THREAD, sent.thread)
        assertEquals("", model.ui.value.draft(MAIN_THREAD))
        assertNull(model.ui.value.replyingTo)
    }

    @Test fun anAppsDraftFillsTheComposerAndQuotesGoFirst() = scope.runTest {
        model.setDraft("Minha ideia")
        // From an app of this room, through the inbox (another room's draft is not ours).
        assertTrue(ComposerInbox.send(room.roomId, MAIN_THREAD, AppDraft("Do app", listOf(AppQuote("Contrato §3", "Linha 3")))))
        ComposerInbox.send("other-room", MAIN_THREAD, AppDraft("não"))
        runCurrent()
        assertEquals("Minha ideia\n\nDo app", model.ui.value.draft(MAIN_THREAD))
        assertEquals(listOf(AppQuote("Contrato §3", "Linha 3")), model.ui.value.quotes[MAIN_THREAD])
        assertTrue(room.sent.isEmpty())
        // The same excerpt twice is one chip; "Remover trecho" takes one out.
        model.compose(AppDraft("", listOf(AppQuote("Contrato §3", "Linha 3"), AppQuote("Anexo", "Tabela"))))
        assertEquals(2, model.ui.value.quotes[MAIN_THREAD]!!.size)
        model.removeQuote(1)
        model.send()
        runCurrent()
        assertEquals("Linha 3\n\nMinha ideia\n\nDo app", room.sent.single().text)
        assertEquals("", model.ui.value.draft(MAIN_THREAD))
        assertTrue(model.ui.value.quotes[MAIN_THREAD].isNullOrEmpty())
    }

    @Test fun tooLongKeepsTheDraftAndSaysSo() = scope.runTest {
        model.setDraft("x".repeat(4001))
        model.send()
        runCurrent()
        assertTrue(room.sent.isEmpty())
        assertEquals(ChatNotice.TooLong, model.ui.value.sendError)
        assertEquals(4001, model.ui.value.draft(MAIN_THREAD).length)
    }

    @Test fun offlineKeepsTheDraft() = scope.runTest {
        room.failWith = SocketException.Offline()
        model.setDraft("oi")
        model.send()
        runCurrent()
        assertEquals(ChatNotice.Offline, model.ui.value.sendError)
        assertEquals("oi", model.ui.value.draft(MAIN_THREAD))
    }

    @Test fun unconfirmedResendsWithTheSameClientIdAndSettlesWhenItShowsUp() = scope.runTest {
        room.failWith = SocketException.Unconfirmed()
        model.setDraft("oi")
        model.reply(3)
        model.send()
        runCurrent()
        val pending = model.ui.value.unconfirmed!!
        assertEquals("oi", model.ui.value.draft(MAIN_THREAD))
        model.resend()
        runCurrent()
        assertEquals(room.sent[0].clientId, room.sent[1].clientId)
        assertEquals(3L, room.sent[1].replyTo)
        // The first send did land: its message comes back with the client id.
        room.events.emit(RoomEvent.NewMessage(Message(id = 9, author = "dex@x", text = "oi", clientId = pending.clientId)))
        runCurrent()
        assertNull(model.ui.value.unconfirmed)
        assertEquals("", model.ui.value.draft(MAIN_THREAD))
    }

    @Test fun someoneElsesMessageDoesNotSettleIt() = scope.runTest {
        room.failWith = SocketException.Unconfirmed()
        model.setDraft("oi")
        model.send()
        runCurrent()
        room.events.emit(RoomEvent.NewMessage(Message(id = 9, author = "ana@x", text = "oi", clientId = "other")))
        runCurrent()
        assertTrue(model.ui.value.unconfirmed != null)
    }

    @Test fun draftsArePerThreadAndOutliveTheModel() = scope.runTest {
        model.setDraft("no main")
        model.open("e1")
        model.setDraft("na thread")
        assertEquals("no main", model.ui.value.draft(MAIN_THREAD))
        assertEquals("na thread", model.ui.value.draft("e1"))
        val again = ChatModel(room, backgroundScope)
        assertEquals("na thread", again.ui.value.draft("e1"))
    }

    @Test fun editSavesThroughMsgEdit() = scope.runTest {
        val mine = Message(id = 5, author = "dex@x", text = "antes")
        assertTrue(model.isMine(mine))
        assertFalse(model.isMine(mine.copy(kind = "agent")))
        model.startEditing(mine)
        assertEquals("antes", model.ui.value.draft(MAIN_THREAD))
        model.setDraft("depois")
        model.send()
        runCurrent()
        assertTrue(room.sent.isEmpty())
        val (method, params) = room.commands.single()
        assertEquals("msg.edit", method)
        assertEquals("depois", params["text"]!!.jsonPrimitive.content)
        assertNull(model.ui.value.editing)
        assertEquals("", model.ui.value.draft(MAIN_THREAD))
    }

    @Test fun aRefusedEditStaysOpenWithAToast() = scope.runTest {
        room.failWith = SocketException.Refused("não pode")
        model.startEditing(Message(id = 5, author = "dex@x", text = "antes"))
        model.send()
        runCurrent()
        assertEquals(5L, model.ui.value.editing)
        assertEquals(ChatNotice.Failed("não pode"), model.ui.value.notice)
    }

    @Test fun createThreadOpensItAndUndoIsOfferedForFiveSeconds() = scope.runTest {
        model.createThread(Message(id = 4, text = "**Ícone** novo do app"), "Nova thread", id = "abcd1234")
        runCurrent()
        val (method, params) = room.commands.single()
        assertEquals("epic", method)
        assertEquals("Ícone novo do app", params["title"]!!.jsonPrimitive.content)
        assertEquals("4", params["from"]!!.jsonPrimitive.content)
        assertEquals("abcd1234", room.thread.value)
        assertEquals("abcd1234", model.ui.value.madeThread)
        advanceTimeBy(5_001)
        runCurrent()
        assertNull(model.ui.value.madeThread)
    }

    @Test fun undoDeletesTheThreadAndGoesBackToMain() = scope.runTest {
        model.createThread(Message(id = 4, text = "x"), "Nova thread", id = "abcd1234")
        runCurrent()
        model.undoThread()
        runCurrent()
        assertEquals(MAIN_THREAD, room.thread.value)
        assertEquals("epic.del", room.commands.last().first)
    }

    @Test fun historyArrivesAsAnEvent() = scope.runTest {
        model.askHistory(Message(id = 5))
        runCurrent()
        assertEquals("msg.history", room.commands.single().first)
        room.events.emit(RoomEvent.History(5, listOf(MessageVersion("edit", "v1", "dex@x", 1.0))))
        runCurrent()
        assertEquals(5L, model.ui.value.history!!.first)
        model.closeHistory()
        assertNull(model.ui.value.history)
    }

    @Test fun reactSendsTheToggle() = scope.runTest {
        model.react(5, "🎉")
        runCurrent()
        val (method, params) = room.commands.single()
        assertEquals("react", method)
        assertEquals("🎉", params["emoji"]!!.jsonPrimitive.content)
    }
}
