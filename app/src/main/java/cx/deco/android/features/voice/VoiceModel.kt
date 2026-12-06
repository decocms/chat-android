package cx.deco.android.features.voice

import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.Choices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** The microphone: one utterance at a time, its live words, then the final text (refined by Whisper when it can be). */
interface Ear {
    sealed interface Event {
        data class Partial(val text: String) : Event
        data class Level(val level: Float) : Event

        /** You stopped talking: the transcript ([Heard]) is on its way. */
        data object Ending : Event

        /** Guarding, you talked over the voice: the ear is an utterance now ([promote] done by itself), your first words kept. */
        data object BargeIn : Event

        /** The microphone hears your voice (before any word): your turn started. */
        data object Speech : Event

        /**
         * The utterance ended (you went quiet, or [finish]); blank = nothing was said. The ear is closed after it.
         * [text] = the phone's recognizer's words, [whisper] = the server's transcript (null = not asked or failed),
         * [voicedMs] = how long your voice was heard over the voice's echo (null = not measured), [bargeIn] = the turn
         * began by talking over the voice. [VoiceCheck] decides what of it is sent.
         */
        data class Heard(val text: String, val whisper: String? = null, val voicedMs: Int? = null, val bargeIn: Boolean = false) : Event
        data class Failed(val problem: EarProblem) : Event
    }

    /**
     * Opens the microphone for one utterance; [events] come on the main thread until [Event.Heard] or [cancel]. [room]
     * is where Whisper runs. [guard] = only listen for you talking over the voice ([Mic.Guard]): no words, no
     * transcript, until [Event.BargeIn] or [promote].
     */
    fun listen(room: String?, guard: Boolean, events: (Event) -> Unit)

    /** A guarding ear becomes an utterance on the same recording (the voice finished: no gap in listening). */
    fun promote()

    /** The voice started saying a line: a guarding ear learns its echo. */
    fun voiceStarted() = Unit

    /** Muted mid-utterance: stop listening and deliver what was said so far ([Event.Heard] still comes). */
    fun finish() = cancel()

    /** Close it and deliver nothing. */
    fun cancel()

    fun release()
}

/** The voice: the system's text to speech, in the app's language, and the earcons. */
interface Mouth {
    /**
     * Says [text]; [started] runs when its sound starts, [done] (on the main thread) when it was said or could not be.
     * A line cut by [hush] calls neither again.
     */
    fun say(text: String, started: () -> Unit = {}, done: () -> Unit)
    fun hush()
    fun chime(earcon: Earcon)
    fun release()
}

/** The words the voice says ([VoiceLine] → text) and the readout's words, in the app's language. */
data class VoicePhrases(
    val destination: (String) -> String,
    val started: String,
    val notListening: String,
    /** "Nenhum agent seu está ouvindo em %s; não mandei." */
    val noAgent: (String) -> String = { notListening },
    val sendFailed: String,
    val noRoom: String,
    val cancelled: String,
    val offer: String,
    val words: VoiceText.Words,
) {
    fun of(line: VoiceLine): String = when (line) {
        is VoiceLine.Reply -> if (line.offer) "${line.text} $offer" else line.text
        is VoiceLine.Destination -> destination(line.title)
        VoiceLine.Started -> started
        VoiceLine.NotListening -> notListening
        is VoiceLine.NoAgent -> noAgent(line.title)
        VoiceLine.SendFailed -> sendFailed
        VoiceLine.NoRoom -> noRoom
        VoiceLine.Cancelled -> cancelled
    }
}

/** A photo or file for the next prompt ("+"), uploaded into the room it goes to when it is sent. */
class VoiceFile(val name: String, val type: String, val bytes: ByteArray)

/** The server side of the voice: routing, posting, presence and the live room. */
interface VoiceBackend {
    /** Where a prompt said outside a thread goes: the ask router's pick, else the newest room; null = no room. */
    suspend fun route(text: String): VoiceDest?

    /** Posts [text] in [dest] with [clientId] (via "voice") and the room files [files]; the message's id. */
    suspend fun post(dest: VoiceDest, text: String, clientId: String, files: List<String> = emptyList()): Long?

    /** Uploads an attachment into [room]: its file id. */
    suspend fun upload(room: String, file: VoiceFile): String

    /** Is an agent of yours listening in [dest]'s room? null = can't tell. */
    suspend fun listening(dest: VoiceDest): Boolean?

    /** The room's live state (the open room's session, or one the voice opens). */
    fun room(roomId: String, thread: String): StateFlow<RoomState>

    /** Where Whisper runs before a room is chosen (any room of yours). */
    fun anyRoom(): String?

    /** A few names people say in [roomId] (for Whisper's prompt, [VoiceCheck.hint]); at most [VoiceCheck.MAX_NAMES]. */
    fun names(roomId: String): List<String> = emptyList()
}

/**
 * voice.session: runs [VoiceFlow] — the ear, the voice, the router, the post, the room's acks. [dest] = the thread it
 * was opened in (contextual destination); null = the router picks the room. The ear is opened and closed to follow
 * [VoiceFlow.ear]: after each utterance it opens again by itself (hands-free).
 */
class VoiceModel(
    private val scope: CoroutineScope,
    private val backend: VoiceBackend,
    private val ear: Ear,
    private val mouth: Mouth,
    private val phrases: VoicePhrases,
    dest: VoiceDest?,
    private val me: () -> String?,
    private val now: () -> Long = System::currentTimeMillis,
    readAll: Boolean = false,
    bargeIn: Boolean = true,
    /** A turn [VoiceCheck] refused; [text] only for debug builds' logs. */
    private val dropped: (reason: VoiceCheck.Drop, text: String) -> Unit = { _, _ -> },
) {
    private val _state = MutableStateFlow(VoiceState(dest = dest, context = dest, readAll = readAll, bargeIn = bargeIn))
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)
    /** The microphone's loudness, 0…1, for the ✻. */
    val level: StateFlow<Float> = _level.asStateFlow()

    /** The text the voice is saying now (shown faintly under the status). */
    private val _saying = MutableStateFlow("")
    val saying: StateFlow<String> = _saying.asStateFlow()

    /** "+": files that go with the next prompt. */
    private val _files = MutableStateFlow<List<VoiceFile>>(emptyList())
    val files: StateFlow<List<VoiceFile>> = _files.asStateFlow()

    /** Runs once when the session ends (the backend's sockets stop). */
    var onDispose: () -> Unit = {}

    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    private val timers = mutableMapOf<VoiceTimer, Job>()
    private var earTicket = 0
    /** What the ear is doing now (Off = closed). */
    private var earMode = Mic.Off
    private val earOn: Boolean get() = earMode != Mic.Off
    private var earAt = 0L
    private var quickEmpty = 0
    private var reopen: Job? = null
    private var sayTicket = 0
    private var watching: Job? = null
    private var watchRoom: String? = null
    private val sent = mutableListOf<VoiceWatch.Sent>()
    private val said = mutableSetOf<String>()
    private var clientId: String? = null
    /** The open ear heard your voice or words: closing it must finish it, not throw it away. */
    private var earSpeech = false
    /** Muted mid-utterance: the ear finishes what you said; the next one waits for its [Ear.Event.Heard]. */
    private var draining: Job? = null
    /** What the voice read aloud lately (echo rejection, [VoiceCheck.echo]); [end] null = still reading. */
    private class Readout(val text: String, var end: Long?)
    private val readouts = ArrayDeque<Readout>()

    fun send(event: VoiceEvent) {
        val step = VoiceFlow.reduce(_state.value, event)
        _state.value = step.state
        step.effects.forEach(::run)
        syncEar()
    }

    fun attach(file: VoiceFile) {
        _files.value = _files.value + file
    }

    fun detach(file: VoiceFile) {
        _files.value = _files.value - file
    }

    /** Whisper's prompt ([VoiceCheck.hint]): the thread's title and a few names of its room. */
    fun hint(): String {
        val dest = _state.value.dest
        return VoiceCheck.hint(dest?.title, dest?.room?.let(backend::names).orEmpty())
    }

    /** What the voice said in the last [ECHO_WINDOW_MS] (the line being said included). */
    private fun recentlySaid(): List<String> {
        val t = now()
        return readouts.filter { it.end == null || t - it.end!! <= ECHO_WINDOW_MS }.map { it.text }
    }

    private fun readoutEnded() {
        val t = now()
        readouts.forEach { if (it.end == null) it.end = t }
    }

    /** Opens, turns or closes the microphone to match the state; an utterance that ended opens the next one. */
    private fun syncEar() {
        if (_closed.value) return
        val mode = VoiceFlow.mic(_state.value)
        // Guarding and now an utterance (the voice finished, or you cut it): the same recording goes on.
        if (mode == Mic.Turn && earMode == Mic.Guard) {
            earMode = Mic.Turn
            earAt = now()
            ear.promote()
            return
        }
        // An utterance that heard you and must close (mute, or the voice about to speak): what you said is finished
        // and sent, never thrown away; the next ear opens after its transcript.
        if (mode != Mic.Turn && earMode == Mic.Turn && earSpeech) {
            drain()
            return
        }
        // An utterance open and the voice starts on the speaker: it becomes a guard (open again, in that mode).
        if (mode == Mic.Guard && earMode == Mic.Turn) {
            earMode = Mic.Off
            earTicket++
            ear.cancel()
            _level.value = 0f
        }
        val want = mode != Mic.Off
        if (want && !earOn && reopen == null && draining == null) {
            // An ear that ends at once again and again (a broken recognizer) waits a little before the next try.
            if (quickEmpty >= QUICK_TRIES) {
                reopen = scope.launch {
                    delay(REOPEN_BACKOFF_MS)
                    reopen = null
                    quickEmpty = 0
                    syncEar()
                }
                return
            }
            earMode = mode
            earAt = now()
            earSpeech = false
            val ticket = ++earTicket
            ear.listen(_state.value.dest?.room ?: backend.anyRoom(), guard = mode == Mic.Guard) { event -> if (ticket == earTicket) heard(event) }
        } else if (!want && (earOn || reopen != null)) {
            reopen?.cancel()
            reopen = null
            if (earOn) {
                earMode = Mic.Off
                earTicket++
                ear.cancel()
            }
            _level.value = 0f
        }
    }

    /** Closes the ear by finishing its utterance ([Ear.finish]): its [Ear.Event.Heard] still counts. */
    private fun drain() {
        if (draining != null) return
        earMode = Mic.Off
        _level.value = 0f
        val ticket = earTicket
        draining = scope.launch {
            delay(DRAIN_MS)
            // The ear never answered: let it go and listen again (never stuck on "Enviando…").
            draining = null
            if (ticket != earTicket) return@launch
            earTicket++
            earSpeech = false
            ear.cancel()
            send(VoiceEvent.Heard(""))
        }
        ear.finish()
    }

    private fun heard(event: Ear.Event) {
        when (event) {
            is Ear.Event.Partial -> {
                if (event.text.isNotBlank()) earSpeech = true
                send(VoiceEvent.Partial(event.text))
            }
            is Ear.Event.Level -> _level.value = event.level
            Ear.Event.Speech -> {
                earSpeech = true
                send(VoiceEvent.Speech)
            }
            Ear.Event.Ending -> {
                earSpeech = true
                send(VoiceEvent.Ending)
            }
            Ear.Event.BargeIn -> {
                // The ear turned itself into an utterance; the flow stops the voice.
                earMode = Mic.Turn
                earAt = now()
                earSpeech = true
                send(VoiceEvent.BargeIn)
            }
            is Ear.Event.Heard -> {
                earMode = Mic.Off
                earSpeech = false
                draining?.cancel()
                draining = null
                _level.value = 0f
                val verdict = VoiceCheck.decide(VoiceCheck.Utterance(event.text, event.whisper, event.voicedMs, event.bargeIn), hint(), recentlySaid())
                verdict.dropped?.let { dropped(it, event.whisper?.takeIf { w -> w.isNotBlank() } ?: event.text) }
                quickEmpty = if (verdict.text.isBlank() && verdict.dropped == null && now() - earAt < QUICK_MS) quickEmpty + 1 else 0
                send(VoiceEvent.Heard(verdict.text))
            }
            is Ear.Event.Failed -> {
                earMode = Mic.Off
                earSpeech = false
                draining?.cancel()
                draining = null
                _level.value = 0f
                send(VoiceEvent.EarFailed(event.problem))
            }
        }
    }

    private fun run(effect: VoiceEffect) {
        when (effect) {
            is VoiceEffect.Route -> scope.launch {
                val dest = try {
                    backend.route(effect.text)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (dest != null) watch(dest)
                send(if (dest != null) VoiceEvent.Routed(dest) else VoiceEvent.RouteFailed)
            }
            is VoiceEffect.Post -> post(effect)
            is VoiceEffect.Say -> {
                val ticket = ++sayTicket
                val text = phrases.of(effect.line)
                _saying.value = text
                readoutEnded()
                readouts.addLast(Readout(text, null))
                while (readouts.size > READOUTS_KEPT) readouts.removeFirst()
                mouth.say(text, started = { if (ticket == sayTicket && earMode == Mic.Guard) ear.voiceStarted() }) {
                    if (ticket == sayTicket) {
                        _saying.value = ""
                        readoutEnded()
                    }
                    send(VoiceEvent.Spoken(effect.line))
                }
            }
            VoiceEffect.Hush -> {
                sayTicket++
                _saying.value = ""
                readoutEnded()
                mouth.hush()
            }
            is VoiceEffect.Chime -> mouth.chime(effect.earcon)
            is VoiceEffect.Start -> {
                timers.remove(effect.timer)?.cancel()
                timers[effect.timer] = scope.launch {
                    delay(effect.ms)
                    timers.remove(effect.timer)
                    send(
                        when (effect.timer) {
                            VoiceTimer.Confirm -> VoiceEvent.ConfirmElapsed
                            VoiceTimer.Offer -> VoiceEvent.OfferElapsed
                            VoiceTimer.Grace -> VoiceEvent.GraceElapsed
                        },
                    )
                }
            }
            is VoiceEffect.Clear -> timers.remove(effect.timer)?.cancel()
            is VoiceEffect.Presence -> scope.launch {
                val listening = try {
                    backend.listening(effect.dest)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (listening == false) send(VoiceEvent.NotListening)
            }
            VoiceEffect.Close -> close()
        }
    }

    private fun post(effect: VoiceEffect.Post) {
        // One client_id per text: a retry of the same send is answered with the first message.
        val id = clientId ?: UUID.randomUUID().toString().also { clientId = it }
        val dest = effect.dest
        val text = dest.agent?.let { "@$it ${effect.text}" } ?: effect.text
        val files = _files.value
        scope.launch {
            watch(dest)
            val posted = try {
                val ids = files.map { backend.upload(dest.room, it) }
                backend.post(dest, text, id, ids)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                send(VoiceEvent.SendFailed)
                clientId = null
                return@launch
            }
            clientId = null
            _files.value = _files.value - files.toSet()
            if (posted != null) {
                val ts = backend.room(dest.room, dest.thread).value.byId[posted]?.ts ?: now().toDouble()
                sent += VoiceWatch.Sent(posted, ts)
            }
            send(VoiceEvent.Sent(dest))
            check()
        }
    }
    /** Follows [dest]'s room: its acks and posts tell when the agent starts and finishes. */
    private fun watch(dest: VoiceDest) {
        if (watchRoom == dest.room) return
        watching?.cancel()
        watchRoom = dest.room
        sent.clear()
        watching = scope.launch { backend.room(dest.room, dest.thread).collect { check(it) } }
    }

    private fun check(room: RoomState? = null) {
        val dest = _state.value.dest ?: return
        if (!_state.value.waiting || sent.isEmpty()) return
        val live = room ?: backend.room(dest.room, dest.thread).value
        // The message's own time, once its msg event is in (the server's clock, like the acks').
        for (i in sent.indices) live.byId[sent[i].id]?.ts?.let { sent[i] = sent[i].copy(ts = it) }
        val signal = VoiceWatch.check(live, me() ?: live.me, dest.thread, sent.toList(), now())
        if (signal.started) send(VoiceEvent.Started)
        val finish = signal.finish ?: return
        if (!said.add(finish.key)) return
        val reply = when (finish) {
            is VoiceWatch.Finish.Blocked -> VoiceText.blocked(finish.note, phrases.words)
            is VoiceWatch.Finish.Post -> {
                val message = finish.message
                if (message == null) {
                    VoiceReply(phrases.words.done, phrases.words.done)
                } else {
                    VoiceText.reply(message.text, message.speech, Choices.of(message)?.options.orEmpty(), phrases.words)
                }
            }
        }
        send(VoiceEvent.Finished(reply))
    }

    private fun close() {
        if (_closed.value) return
        _closed.value = true
        timers.values.forEach { it.cancel() }
        timers.clear()
        watching?.cancel()
        reopen?.cancel()
        draining?.cancel()
        draining = null
        earTicket++
        ear.release()
        mouth.release()
    }

    /** Hung up: everything stops. */
    fun dispose() {
        if (_state.value.phase != VoicePhase.Closed) send(VoiceEvent.HangUp)
        close()
        onDispose()
        scope.cancel()
    }
}

private const val QUICK_MS = 1_000L
private const val QUICK_TRIES = 3
private const val REOPEN_BACKOFF_MS = 2_000L

/** Muted mid-utterance, the longest the ear may take to deliver it (Whisper's own timeout is 15 s). */
private const val DRAIN_MS = 20_000L

/** What was read aloud this recently can't come back as yours (echo). */
private const val ECHO_WINDOW_MS = 30_000L
private const val READOUTS_KEPT = 4
