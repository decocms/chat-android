package cx.deco.android.features.voice

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.ApiException
import kotlinx.coroutines.CompletableDeferred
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
        /** Open only to hear a barge-in (the voice speaks on the speaker). */
        var guard = false
        var promotes = 0
        var voiceStarts = 0
        override fun listen(room: String?, guard: Boolean, events: (Ear.Event) -> Unit) {
            open = true
            this.guard = guard
            listens++
            rooms += room
            this.events = events
        }
        override fun promote() {
            check(open && guard) { "only a guard is promoted" }
            guard = false
            promotes++
        }
        override fun voiceStarted() {
            voiceStarts++
        }
        override fun cancel() {
            open = false
            guard = false
            cancels++
        }
        var finishes = 0
        /** Muted mid-utterance: what was said so far ([pending]) is delivered when [deliver] runs. */
        override fun finish() {
            open = false
            finishes++
        }
        override fun release() = Unit
        fun say(text: String) {
            check(open && !guard) { "the ear is not taking an utterance" }
            open = false
            events!!(Ear.Event.Heard(text))
        }
        /** The ear's full report: recognizer words, Whisper's text, how long your voice was heard, barge-in or not. */
        fun heard(text: String, whisper: String?, voicedMs: Int?, bargeIn: Boolean = false) {
            open = false
            events!!(Ear.Event.Heard(text, whisper, voicedMs, bargeIn))
        }
        /** The microphone hears your voice (no words yet). */
        fun speech() = events!!(Ear.Event.Speech)
        fun partial(text: String) = events!!(Ear.Event.Partial(text))
        /** You talk over the voice: the guard turns itself into an utterance. */
        fun bargeIn() {
            check(open && guard) { "no guard" }
            guard = false
            events!!(Ear.Event.BargeIn)
        }
        fun ending() = events!!(Ear.Event.Ending)
    }

    private class FakeMouth : Mouth {
        val said = mutableListOf<String>()
        val chimes = mutableListOf<Earcon>()
        private var done: (() -> Unit)? = null
        private var started: (() -> Unit)? = null
        override fun say(text: String, started: () -> Unit, done: () -> Unit) {
            said += text
            this.done = done
            this.started = started
        }
        fun startLine() = started!!.invoke()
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
        noAgent = { "Nenhum agent seu está ouvindo em $it; não mandei." },
        noRoom = "Não achei uma sala.",
        cancelled = "Cancelado.",
        offer = "Quer ouvir tudo?",
        words = VoiceText.Words("(código, veja no app)", { "tabela com $it linhas" }, { "Opções: $it." }, "ou", "Claude terminou.", { "Claude espera: $it" }),
    )

    private fun TestScope.model(backend: FakeBackend, ear: FakeEar, mouth: Mouth, dest: VoiceDest?): Pair<VoiceModel, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        return VoiceModel(scope, backend, ear, mouth, phrases, dest, me = { me }, now = { now }) to scope
    }

    private val thread = VoiceDest("r1", "e1", "Android · Voz")

    /** The pause after your turn ([VoiceFlow.GRACE_MS]) passes. */
    private fun TestScope.grace() {
        advanceTimeBy(VoiceFlow.GRACE_MS)
        runCurrent()
    }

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
        assertEquals("nothing right after your turn", listOf(Earcon.Sent), mouth.chimes)
        grace()
        assertEquals(listOf(Earcon.Sent, Earcon.Started), mouth.chimes)
        assertEquals("Claude começou.", mouth.said.last())
        assertTrue("on the speaker it only guards while the voice speaks", ear.open && ear.guard)
        mouth.finishLine()
        assertTrue("the guard goes on as the next utterance, no gap", ear.open && !ear.guard)
        assertEquals(1, ear.promotes)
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
        grace()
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
        grace()
        assertEquals("Claude espera: permitir git push?", mouth.said.last())
        mouth.finishLine()
        ear.say("ok")
        grace()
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

    @Test fun talkingOverTheVoiceOnTheSpeakerCutsItAndKeepsRecording() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("roda os testes")
        runCurrent()
        backend.agent(101, "Os testes passaram. " + "Mais um detalhe do relatório. ".repeat(15), tag = "done")
        grace()
        assertTrue(model.state.value.phase is VoicePhase.Speaking)
        assertTrue("guarding over the voice", ear.open && ear.guard)
        val cancels = ear.cancels
        mouth.startLine()
        assertEquals("the guard learns the voice's echo when its sound starts", 1, ear.voiceStarts)

        ear.bargeIn()
        assertEquals("the voice stops", VoicePhase.Listening(speaking = true), model.state.value.phase)
        assertEquals("the same recording: not closed and opened again", cancels, ear.cancels)
        assertEquals(0, ear.promotes)
        assertEquals("opened once as a guard, never again", 3, ear.listens)
        assertEquals("the rest of the readout is dropped", "", model.saying.value)

        ear.ending()
        assertEquals(VoiceStatus.Ending, VoiceStatus.of(model.state.value))
        ear.say("espera, roda o lint também")
        runCurrent()
        assertEquals("espera, roda o lint também", backend.posts.last().second)
        scope.cancel()
    }

    @Test fun withBargeInOffTheEarIsClosedWhileTheVoiceSpeaks() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        model.send(VoiceEvent.BargeInSetting(false))
        ear.say("roda os testes")
        runCurrent()
        backend.ack(100, "doing")
        grace()
        assertFalse(ear.open)
        mouth.finishLine()
        assertTrue(ear.open && !ear.guard)
        scope.cancel()
    }

    @Test fun aRoutedRoomWithNoAgentListeningIsNotSent() = runTest {
        val routed = VoiceDest("r2", "main", "Android · Push", routed = true)
        val backend = FakeBackend(listening = false, pick = routed)
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, null)
        model.send(VoiceEvent.Open)
        ear.say("o push do android quebrou")
        runCurrent()
        assertEquals("Nenhum agent seu está ouvindo em Android · Push; não mandei.", mouth.said.last())
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue("nothing posted", backend.posts.isEmpty())
        assertEquals(VoicePhase.Speaking(VoiceLine.NoAgent("Android · Push")), model.state.value.phase)
        scope.cancel()
    }

    // voice.mute: "Eu queria que o mute fosse só o mute" — it closes the microphone, it never cancels what you said.

    @Test fun muteWhileIdleListeningJustClosesTheMicrophone() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        model.send(VoiceEvent.Mute)
        assertFalse(ear.open)
        assertEquals("nothing said: nothing to finish", 0, ear.finishes)
        assertEquals(1, ear.cancels)
        model.send(VoiceEvent.Mute)
        assertTrue("unmute listens again", ear.open && !ear.guard)
        scope.cancel()
    }

    @Test fun muteMidUtteranceStillSendsWhatYouSaid() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.speech()
        ear.partial("roda os testes")
        model.send(VoiceEvent.Mute)
        assertEquals("the ear finishes the utterance, it is not thrown away", 1, ear.finishes)
        assertEquals(0, ear.cancels)
        assertFalse(ear.open)
        // Unmuting while the transcript is on its way does not open a second ear over it.
        model.send(VoiceEvent.Mute)
        model.send(VoiceEvent.Mute)
        assertEquals(1, ear.listens)
        ear.heard("roda os testes", "Roda os testes.", voicedMs = 1_200)
        runCurrent()
        assertEquals("Roda os testes.", backend.posts.single().second)
        assertTrue(model.state.value.muted)
        assertFalse("muted: the microphone stays closed after the send", ear.open)
        model.send(VoiceEvent.Mute)
        assertTrue(ear.open)
        scope.cancel()
    }

    @Test fun muteWhileSendingLetsTheSendFinish() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("roda os testes")
        assertTrue(model.state.value.phase is VoicePhase.Sending)
        model.send(VoiceEvent.Mute)
        runCurrent()
        assertEquals("roda os testes", backend.posts.single().second)
        assertTrue(model.state.value.waiting)
        assertFalse(ear.open)
        model.send(VoiceEvent.Mute)
        assertTrue(ear.open)
        scope.cancel()
    }

    @Test fun muteWhileReadingKeepsReadingWithoutBargeIn() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("roda os testes")
        runCurrent()
        backend.agent(101, "Os testes passaram.", tag = "done")
        grace()
        assertTrue(ear.open && ear.guard)
        model.send(VoiceEvent.Mute)
        assertFalse("no barge-in while muted", ear.open)
        assertTrue("the readout goes on", model.state.value.phase is VoicePhase.Speaking)
        assertEquals("Os testes passaram.", model.saying.value)
        mouth.finishLine()
        assertTrue(model.state.value.phase is VoicePhase.Listening)
        assertFalse(ear.open)
        model.send(VoiceEvent.Mute)
        assertTrue(ear.open && !ear.guard)
        scope.cancel()
    }

    @Test fun anEarThatNeverAnswersAfterMuteDoesNotHangTheSession() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val (model, scope) = model(backend, ear, mouth, thread)
        model.send(VoiceEvent.Open)
        ear.speech()
        model.send(VoiceEvent.Mute)
        model.send(VoiceEvent.Mute)
        assertFalse(ear.open)
        advanceTimeBy(21_000)
        runCurrent()
        assertTrue("listening again", ear.open)
        assertEquals(VoicePhase.Listening(), model.state.value.phase)
        scope.cancel()
    }

    // voice.transcript in the loop: Whisper's garbage never posts as you

    @Test fun whispersGarbageAndTheVoicesEchoAreDroppedQuietly() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val mouth = FakeMouth()
        val drops = mutableListOf<VoiceCheck.Drop>()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val model = VoiceModel(scope, backend, ear, mouth, phrases, VoiceDest("r1", "e1", "Dex, Guilherme · Dié"), me = { me }, now = { now }, dropped = { r, _ -> drops += r })
        model.send(VoiceEvent.Open)
        assertFalse("the prompt has no title separator", model.hint().contains('·'))
        ear.say("roda os testes")
        runCurrent()
        backend.agent(101, "Pronto, a tela de voz está no PR com os testes passando.", tag = "done")
        grace()
        mouth.finishLine()
        val posts = backend.posts.size
        // Right after the readout on the speaker: Whisper repeats its prompt, makes up a salad, hears the echo.
        ear.heard("", "Dex, Dex, Guilherme · Dié · Dex, Guilherme ·", voicedMs = 900)
        runCurrent()
        ear.heard("", "Adela Rênis es, deco Service Show & Bangladesh Camcari do site em Pulsando Glückrez Apa Sunacin si tanto na época certa ali.", voicedMs = 900)
        runCurrent()
        ear.heard("", "a tela de voz está no PR com os testes", voicedMs = 900)
        runCurrent()
        assertEquals("nothing posted", posts, backend.posts.size)
        assertEquals(listOf(VoiceCheck.Drop.Hallucination, VoiceCheck.Drop.Hallucination, VoiceCheck.Drop.Echo), drops)
        assertTrue("listening again, no sound", ear.open && model.state.value.phase is VoicePhase.Listening)
        assertEquals("nothing said about it", 1, mouth.said.size)
        // Then you speak for real.
        ear.heard("testando aqui a mensagem dentro dessa thread por voz", "Testando aqui a mensagem dentro dessa thread por voz.", voicedMs = 2_400)
        runCurrent()
        assertEquals("Testando aqui a mensagem dentro dessa thread por voz.", backend.posts.last().second)
        scope.cancel()
    }

    /** The cloud voice ([VoiceCloudMouth]) as the session's mouth: a fake server and player around the phone's. */
    private class Cloud(scope: CoroutineScope) {
        val phone = FakeMouth()
        val asked = mutableListOf<String>()
        val answers = mutableListOf<CompletableDeferred<ByteArray>>()
        val played = mutableListOf<String>()
        var playing: CompletableDeferred<Boolean>? = null
        val mouth = VoiceCloudMouth(
            phone,
            { _, text, _ -> asked += text; CompletableDeferred<ByteArray>().also { answers += it }.await() },
            object : VoiceCloudPlayer {
                override suspend fun play(audio: ByteArray, rate: Float, started: () -> Unit): Boolean {
                    played += audio.decodeToString()
                    started()
                    return CompletableDeferred<Boolean>().also { playing = it }.await()
                }
                override fun stop() {
                    playing?.cancel()
                    playing = null
                }
                override fun release() = Unit
            },
            language = { VoiceLanguage.PtBr }, room = { "r1" }, gate = VoiceCloudGate { 0L }, scope = scope,
        )
    }

    @Test fun theCloudVoiceWaitsForYourTurnAndABargeInCutsIt() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val cloud = Cloud(CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))
        val (model, scope) = model(backend, ear, cloud.mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("roda os testes")
        runCurrent()
        backend.agent(101, "Os testes passaram. " + "Mais um detalhe do relatório. ".repeat(15), tag = "done")
        runCurrent()
        assertTrue("held during your turn: the cloud is not even asked", cloud.asked.isEmpty())
        grace()
        assertEquals("the first sentence alone, to start fast", "Os testes passaram.", cloud.asked.single())
        cloud.answers[0].complete("a0".encodeToByteArray())
        runCurrent()
        assertEquals(listOf("a0"), cloud.played)
        assertEquals("the guard learns the echo when the cloud's sound starts", 1, ear.voiceStarts)
        assertEquals("the next chunk downloads while the first plays", 2, cloud.asked.size)

        ear.bargeIn()
        runCurrent()
        assertEquals(VoicePhase.Listening(speaking = true), model.state.value.phase)
        assertEquals("the sound stopped at once", null, cloud.playing)
        cloud.answers.forEach { it.complete("late".encodeToByteArray()) }
        runCurrent()
        assertEquals("nothing more plays after the barge-in", listOf("a0"), cloud.played)
        assertTrue(cloud.phone.said.isEmpty())
        scope.cancel()
    }

    @Test fun withoutTheServerRouteThePhoneReadsAndTheSessionGoesOn() = runTest {
        val backend = FakeBackend()
        val ear = FakeEar()
        val cloud = Cloud(CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))
        val (model, scope) = model(backend, ear, cloud.mouth, thread)
        model.send(VoiceEvent.Open)
        ear.say("roda os testes")
        runCurrent()
        backend.agent(101, "Os testes passaram.", tag = "done")
        grace()
        cloud.answers.single().completeExceptionally(ApiException(404, "not found"))
        runCurrent()
        assertEquals("Os testes passaram.", cloud.phone.said.single())
        cloud.phone.startLine()
        assertEquals(1, ear.voiceStarts)
        cloud.phone.finishLine()
        runCurrent()
        assertTrue("listening again after the phone read it", model.state.value.phase is VoicePhase.Listening)
        scope.cancel()
    }
}
