package cx.deco.android.features.voice

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * voice.session end to end with a fake ear, voice and server: the hands-free loop, from what you say to what the
 * phone says back (listening → route/confirm → sent → working → done → speaking → listening again).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceModelTest {
    private val me = "dex@x"
    private val now = 1_800_000_000_000L

    private class FakeEar : Ear {
        var events: ((Ear.Event) -> Unit)? = null
        var rooms = mutableListOf<String?>()
        var listens = 0
        var cancels = 0
        var open = false
        override fun listen(room: String?, events: (Ear.Event) -> Unit) {
            open = true
            listens++
            rooms += room
            this.events = events
        }
        override fun cancel() {
            open = false
            cancels++
        }
        override fun release() = Unit
        fun say(text: String) {
            check(open) { "the ear is closed" }
            open = false
            events!!(Ear.Event.Heard(text))
        }
    }

    private class FakeMouth : Mouth {
        val said = mutableListOf<String>()
        val chimes = mutableListOf<Earcon>()
        private var done: (() -> Unit)? = null
        override fun say(text: String, done: () -> Unit) {
            said += text
            this.done = done
        }
        override fun hush() {
            done = null
        }
        override fun chime(earcon: Earcon) {
            chimes += earcon
        }
        override fun release() = Unit
        fun finishLine() = done!!.invoke()
    }

    private inner class FakeBackend(var listening: Boolean? = true, private val pick: VoiceDest? = null) : VoiceBackend {
        val room = MutableStateFlow(RoomState(me = me))
        val posts = mutableListOf<Triple<VoiceDest, String, String>>()
        val files = mutableListOf<List<String>>()
        val uploads = mutableListOf<Pair<String, String>>()
        val routes = mutableListOf<String>()
        var nextId = 100L
        /** The server's clock: each event a little later. */
        var clock = now.toDouble()
        override suspend fun route(text: String): VoiceDest? = pick.also { routes += text }
        override suspend fun upload(room: String, file: VoiceFile): String {
            uploads += room to file.name
            return "f-${file.name}"
        }
        override suspend fun post(dest: VoiceDest, text: String, clientId: String, files: List<String>): Long {
            posts += Triple(dest, text, clientId)
            this.files += files
            val id = nextId++
            room.value = room.value.copy(byId = room.value.byId + (id to Message(id = id, thread = dest.thread, author = me, ts = ++clock, text = text, clientId = clientId)))
            return id
        }
        override suspend fun listening(dest: VoiceDest): Boolean? = listening
        override fun room(roomId: String, thread: String): StateFlow<RoomState> = room
        override fun anyRoom(): String = "newest"

        fun agent(id: Long, text: String, thread: String = "e1", tag: String? = null) {
            room.value = room.value.copy(byId = room.value.byId + (id to Message(id = id, thread = thread, author = me, kind = "agent", ts = ++clock, text = text, tag = tag)))
        }
        fun ack(msg: Long, status: String, note: String? = null) {
            room.value = room.value.copy(acks = room.value.acks + Ack(msgId = msg, email = me, who = "Claude", status = status, ts = ++clock, note = note))
        }
    }

    private val phrases = VoicePhrases(
        destination = { "Mando pra $it." },
        started = "Claude começou.",
        notListening = "Seu Claude não está ouvindo nessa sala; deixei a mensagem lá.",
        sendFailed = "Não consegui mandar.",
        noRoom = "Não achei uma sala.",
        cancelled = "Cancelado.",
        offer = "Quer ouvir tudo?",
        words = VoiceText.Words("(código, veja no app)", { "tabela com $it linhas" }, { "Opções: $it." }, "ou", "Claude terminou.", { "Claude espera: $it" }),
    )

    private fun TestScope.model(backend: FakeBackend, ear: FakeEar, mouth: FakeMouth, dest: VoiceDest?): Pair<VoiceModel, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        return VoiceModel(scope, backend, ear, mouth, phrases, dest, me = { me }, now = { now }) to scope
    }

    private val thread = VoiceDest("r1", "e1", "Android · Voz")

    @Test fun inAThreadFromWordsToTheSpokenAnswerAndAFollowUp() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        assertEquals("the microphone opens by itself", listOf<String?>("r1"), ear.rooms)
        ear.say("roda os testes")
        assertFalse("closed while sending", ear.open)
        runCurrent()
        assertEquals("roda os testes", backend.posts.single().second)
        assertEquals(thread, backend.posts.single().first)
        assertTrue(model.state.value.waiting)
        assertTrue("open again after the send, no tap", ear.open)
        assertEquals(listOf(Earcon.Sent), mouth.chimes)

        backend.ack(100, "doing")
        runCurrent()
        assertEquals(listOf(Earcon.Sent, Earcon.Started), mouth.chimes)
        assertEquals("Claude começou.", mouth.said.last())
        assertFalse("paused while the voice speaks", ear.open)
        mouth.finishLine()
        assertTrue(ear.open)
        assertEquals(VoiceStatus.Working, VoiceStatus.of(model.state.value))

        val long = "Os testes passaram. " + "Mais um detalhe do relatório. ".repeat(15)
        backend.agent(101, long, tag = "done")
        runCurrent()
        assertEquals(listOf(Earcon.Sent, Earcon.Started, Earcon.Done), mouth.chimes)
        assertTrue(mouth.said.last().startsWith("Os testes passaram."))
        assertTrue(mouth.said.last().endsWith("Quer ouvir tudo?"))
        // The ack done after the post is the same finish: said once.
        backend.ack(100, "done")
        runCurrent()
        assertEquals(2, mouth.said.size)

        mouth.finishLine()
        assertEquals(VoicePhase.Listening(offer = true), model.state.value.phase)
        ear.say("agora abre o PR")
        runCurrent()
        assertEquals(listOf("roda os testes", "agora abre o PR"), backend.posts.map { it.second })
        assertTrue("same thread", backend.posts.all { it.first == thread })
        assertTrue("one client_id per message", backend.posts.map { it.third }.distinct().size == 2)
        scope.cancel()
    }

    @Test fun fromTheHomeTheRoomIsSaidAndSentAfterThreeSeconds() = runTest {
        val routed = VoiceDest("r2", "main", "Android · Push", routed = true)
        val backend = FakeBackend(pick = routed)
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, null)
        model.send(VoiceEvent.Open)
        assertEquals("Whisper runs in a room of yours before one is picked", listOf<String?>("newest"), ear.rooms)
        ear.say("o push quebrou")
        runCurrent()
        assertEquals(listOf("o push quebrou"), backend.routes)
        assertEquals("Mando pra Android · Push.", mouth.said.last())
        mouth.finishLine()
        advanceTimeBy(2_900)
        runCurrent()
        assertTrue("3 s to cancel", backend.posts.isEmpty())
        advanceTimeBy(200)
        runCurrent()
        assertEquals(routed, backend.posts.single().first)
        scope.cancel()
    }

    @Test fun noAgentListeningIsSaidAfterTheSend() = runTest {
        val backend = FakeBackend(listening = false)
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("oi")
        runCurrent()
        assertEquals("Seu Claude não está ouvindo nessa sala; deixei a mensagem lá.", mouth.said.last())
        assertEquals(false, model.state.value.waiting)
        scope.cancel()
    }

    @Test fun blockedAndChoicesAreSpoken() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("faz o deploy")
        runCurrent()
        backend.ack(100, "blocked", note = "permitir git push?")
        runCurrent()
        assertEquals("Claude espera: permitir git push?", mouth.said.last())
        mouth.finishLine()
        ear.say("ok")
        runCurrent()
        val id = 101L
        backend.room.value = backend.room.value.copy(
            byId = backend.room.value.byId + (
                id + 1 to Message(id = id + 1, thread = "e1", author = me, kind = "agent", ts = ++backend.clock, text = "Qual ambiente?", choices = """{"options":["staging","produção"]}""")
                ),
        )
        runCurrent()
        assertEquals("Qual ambiente? Opções: staging ou produção.", mouth.said.last())
        scope.cancel()
    }

    @Test fun silenceJustListensAgainAndABrokenEarBacksOff() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("")
        assertEquals("a pause with nothing said opens the next utterance", 2, ear.listens)
        assertTrue(backend.posts.isEmpty())
        assertTrue(mouth.said.isEmpty())
        // An ear that ends at once again and again waits before the next try.
        ear.say("")
        ear.say("")
        assertFalse(ear.open)
        advanceTimeBy(2_100)
        runCurrent()
        assertTrue(ear.open)
        scope.cancel()
    }

    @Test fun mutingClosesTheMicrophoneAndHangingUpEndsIt() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        model.send(VoiceEvent.Mute)
        assertFalse(ear.open)
        model.send(VoiceEvent.Mute)
        assertTrue(ear.open)
        model.send(VoiceEvent.HangUp)
        assertTrue(model.closed.value)
        scope.cancel()
    }

    @Test fun attachmentsAndAnAgentGoWithTheNextPrompt() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        model.attach(VoiceFile("tela.png", "image/png", byteArrayOf(1)))
        model.send(VoiceEvent.Pick(thread.copy(agent = "codex")))
        ear.say("o que tem de errado nessa tela?")
        runCurrent()
        assertEquals(listOf("r1" to "tela.png"), backend.uploads)
        assertEquals(listOf("f-tela.png"), backend.files.single())
        assertEquals("the agent's @name first", "@codex o que tem de errado nessa tela?", backend.posts.single().second)
        assertTrue("sent once", model.files.value.isEmpty())
        scope.cancel()
    }
}
