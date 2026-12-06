package cx.deco.android.features.voice

/**
 * voice.session, the pure half: what the voice mode is doing and what it does next. Every input is a [VoiceEvent];
 * [VoiceFlow.reduce] answers the new [VoiceState] and the [VoiceEffect]s to run (route, post, say, a timer…).
 * [VoiceModel] runs them and feeds their results back as events. No Android here, so the loop is unit-tested.
 *
 * Hands-free, like a call (decocms/chat thread dee0bfc1, msg 525): while you are not muted the microphone is open
 * ([VoiceFlow.ear]); when you stop talking what you said goes out by itself, and the microphone opens again after
 * each step. While the voice speaks the microphone stays open too (barge-in, [VoiceFlow.mic]): with a headset on
 * ([VoiceState.headset]) your first words cut the voice; on the phone's speaker or earpiece it only listens for your
 * voice over its own echo ([BargeIn]) and, when you talk over it, the voice stops and what you say is the next
 * prompt. The one button is mute; hanging up ends the session.
 *
 * Your turn comes first ([VoiceFlow.userTurn]): from the moment the microphone hears your voice ([VoiceEvent.Speech])
 * until what you said is sent or dropped, and then [VoiceFlow.GRACE_MS] more, nothing new is read aloud and no
 * earcon plays; answers wait in order ([VoiceState.held]) and are read when you are done. Mute only closes the
 * microphone: what you already said is still sent.
 */

/** Where the voice's messages go: a room's thread, with the words the voice says for it ("Sala · Thread"). */
data class VoiceDest(
    val room: String,
    val thread: String,
    val title: String,
    /** Picked by the ask router (`routed` on the post: an answer by someone else comes back to the Home). */
    val routed: Boolean = false,
    /** An agent picked by name: the message starts with its @mention, so that agent takes it. */
    val agent: String? = null,
)

/** What the voice says when an agent finishes: a short [summary], and the [full] text for "Quer ouvir tudo?". */
data class VoiceReply(val summary: String, val full: String) {
    /** The full text says more than the summary: worth offering. */
    val more: Boolean get() = full.length > summary.length + MORE_SLACK

    private companion object {
        const val MORE_SLACK = 20
    }
}

/** A line the voice says. The words are [VoicePhrases]'; [Reply] carries its own text. */
sealed interface VoiceLine {
    data class Reply(val text: String, val full: Boolean, val offer: Boolean) : VoiceLine
    data class Destination(val title: String) : VoiceLine
    data object Started : VoiceLine
    data object NotListening : VoiceLine

    /** The router picked [title], where no agent of yours listens: not sent. */
    data class NoAgent(val title: String) : VoiceLine
    data object SendFailed : VoiceLine
    data object NoRoom : VoiceLine
    data object Cancelled : VoiceLine
}

/** Why the ear stopped by itself. */
enum class EarProblem { Blocked, Unavailable, Failed }

sealed interface VoicePhase {
    /**
     * The loop's resting state: the microphone is open (unless muted). [heard] = the words of what you are saying
     * now; [offer] = right after "Quer ouvir tudo?" (a "sim" reads it all).
     */
    data class Listening(
        val heard: String = "",
        val offer: Boolean = false,
        /** You stopped talking: what you said is on its way (the transcript, then the send). */
        val ending: Boolean = false,
        /** The microphone hears your voice (before any word is recognized): your turn has started. */
        val speaking: Boolean = false,
    ) : VoicePhase

    /** Outside a thread: the ask router picks the room (`POST /api/route`). */
    data class Routing(val text: String) : VoicePhase

    /** "Mando pra <sala>": once said ([counting]) 3 s pass, then it goes, unless you say "cancela". */
    data class Confirming(val text: String, val dest: VoiceDest, val counting: Boolean = false) : VoicePhase

    data class Sending(val text: String, val dest: VoiceDest) : VoicePhase

    data class Speaking(val line: VoiceLine) : VoicePhase

    /** Hung up. */
    data object Closed : VoicePhase
}

data class VoiceState(
    val phase: VoicePhase = VoicePhase.Listening(),
    /** The thread the voice writes to: the picked or open thread, else the routed one once something went there. */
    val dest: VoiceDest? = null,
    /** "Contextual / Auto": the thread the voice was opened in (null = the router picks). */
    val context: VoiceDest? = null,
    /** The picker chose [dest] by hand (not Auto). */
    val picked: Boolean = false,
    /** The microphone is off (the main button). The voice still speaks. */
    val muted: Boolean = false,
    /** A message was sent and the agent has not finished it. */
    val waiting: Boolean = false,
    /** The agent acked `doing` for what is [waiting]. */
    val started: Boolean = false,
    /** Answers that came while you were talking or sending, oldest first: said one by one once the voice is free. */
    val held: List<VoiceReply> = emptyList(),
    /** A status line ("Claude começou", "não está ouvindo") that came during your turn: said once the voice is free. */
    val note: VoiceLine? = null,
    /** Your turn just ended (sent or dropped): a short pause before anything is read ([VoiceFlow.GRACE_MS]). */
    val grace: Boolean = false,
    /** The last answer, for "Quer ouvir tudo?". */
    val last: VoiceReply? = null,
    /** Why the ear stopped by itself; it stays muted until you unmute. */
    val problem: EarProblem? = null,
    /** A headset is on: the microphone stays open while the voice speaks, and speaking cuts in. */
    val headset: Boolean = false,
    /** Settings: read the whole answer instead of the summary and "Quer ouvir tudo?". */
    val readAll: Boolean = false,
    /** Settings: talking over the voice cuts it on the phone's speaker or earpiece too (not only with a headset). */
    val bargeIn: Boolean = true,
)

sealed interface VoiceEvent {
    /** The session started (the microphone allowed). */
    data object Open : VoiceEvent

    /** The main button: microphone on or off. */
    data object Mute : VoiceEvent

    /** A tap on the screen's ✻: cut the voice (barge-in), or send now while confirming. */
    data object Tap : VoiceEvent

    /** The headset's button (or a car's): [Tap] while the voice speaks or confirms, else [Mute]. */
    data object Button : VoiceEvent

    /** "Cancelar" while confirming. */
    data object Cancel : VoiceEvent

    /** ✕: hang up. */
    data object HangUp : VoiceEvent

    data class Partial(val text: String) : VoiceEvent

    /** The microphone hears your voice (no words yet): your turn started, nothing new is read over it. */
    data object Speech : VoiceEvent

    /** The pause after your turn ended: what waits may be read now. */
    data object GraceElapsed : VoiceEvent

    /** You talked over the voice on the speaker or earpiece ([BargeIn]): the ear already records what you say. */
    data object BargeIn : VoiceEvent

    /** You stopped talking: the end of speech, before the transcript ([Heard]) comes. */
    data object Ending : VoiceEvent

    /** What was said, final (refined by Whisper when it could be); blank = nothing (the ear opens again). */
    data class Heard(val text: String) : VoiceEvent

    data class EarFailed(val problem: EarProblem) : VoiceEvent

    data class Routed(val dest: VoiceDest) : VoiceEvent

    data object RouteFailed : VoiceEvent

    data object ConfirmElapsed : VoiceEvent

    data class Sent(val dest: VoiceDest) : VoiceEvent

    data object SendFailed : VoiceEvent

    /** No agent of yours listens in that room: the message stays there. */
    data object NotListening : VoiceEvent

    /** Your agent acked `doing`. */
    data object Started : VoiceEvent

    /** Your agent finished: `done: true`, ack done/idle, choices or blocked. */
    data class Finished(val reply: VoiceReply) : VoiceEvent

    /** The voice finished saying [line] (or could not say it). */
    data class Spoken(val line: VoiceLine) : VoiceEvent

    /** The window for "sim" after "Quer ouvir tudo?" ended. */
    data object OfferElapsed : VoiceEvent

    /** A headset came or went. */
    data class Headset(val on: Boolean) : VoiceEvent

    /** The picker: a thread or an agent; null = "Contextual / Auto". */
    data class Pick(val dest: VoiceDest?) : VoiceEvent

    /** Settings: read the whole answer. */
    data class ReadAll(val on: Boolean) : VoiceEvent

    /** Settings: talking over the voice cuts it without a headset too. */
    data class BargeInSetting(val on: Boolean) : VoiceEvent
}

/**
 * The microphone's mode: [Off]; [Turn] = an utterance (live words, then the transcript); [Guard] = only listening
 * for you to talk over the voice (no recognizer, nothing sent), turned into a [Turn] on the same recording when you
 * do, so your first words are kept.
 */
enum class Mic { Off, Guard, Turn }

enum class VoiceTimer { Confirm, Offer, Grace }

enum class Earcon { Sent, Started, Done }

sealed interface VoiceEffect {
    data class Route(val text: String) : VoiceEffect
    data class Post(val text: String, val dest: VoiceDest) : VoiceEffect
    data class Say(val line: VoiceLine) : VoiceEffect

    /** Stop talking. */
    data object Hush : VoiceEffect

    data class Chime(val earcon: Earcon) : VoiceEffect
    data class Start(val timer: VoiceTimer, val ms: Long) : VoiceEffect
    data class Clear(val timer: VoiceTimer) : VoiceEffect

    /** Is an agent of yours listening in [dest]'s room? */
    data class Presence(val dest: VoiceDest) : VoiceEffect

    data object Close : VoiceEffect
}

object VoiceFlow {
    /** Time to cancel a routed send after "Mando pra <sala>" is said. */
    const val CONFIRM_MS = 3_000L

    /** How long a "sim" still means "read it all" after "Quer ouvir tudo?". */
    const val OFFER_MS = 8_000L

    /** After your turn is sent or dropped, how long before a waiting answer is read. */
    const val GRACE_MS = 500L

    data class Step(val state: VoiceState, val effects: List<VoiceEffect> = emptyList())

    /**
     * What the microphone does now: unmuted, resting (or counting down a send, to hear "cancela") it takes an
     * utterance; while the voice speaks, with a headset on it takes one too (your words cut the voice), and on the
     * phone's speaker or earpiece it guards (the voice is in the microphone too: only a voice clearly louder than its
     * echo cuts it, [BargeIn]); with that setting off it is closed while the voice speaks.
     */
    fun mic(state: VoiceState): Mic {
        if (state.muted) return Mic.Off
        return when (val phase = state.phase) {
            is VoicePhase.Listening -> Mic.Turn
            is VoicePhase.Confirming -> if (phase.counting) Mic.Turn else Mic.Off
            is VoicePhase.Speaking -> when {
                state.headset -> Mic.Turn
                state.bargeIn -> Mic.Guard
                else -> Mic.Off
            }
            else -> Mic.Off
        }
    }

    /** Whether the microphone is open now, in any mode. */
    fun ear(state: VoiceState): Boolean = mic(state) != Mic.Off

    /**
     * It is your turn: your voice is heard, words are coming, the transcript or the send is on its way (or the
     * router's pick waits for you). Nothing new is read and no sound plays now.
     */
    fun userTurn(state: VoiceState): Boolean = when (val phase = state.phase) {
        is VoicePhase.Listening -> phase.speaking || phase.heard.isNotBlank() || phase.ending
        is VoicePhase.Routing, is VoicePhase.Confirming, is VoicePhase.Sending -> true
        else -> false
    }

    fun reduce(state: VoiceState, event: VoiceEvent): Step {
        val phase = state.phase
        if (phase == VoicePhase.Closed) return Step(state)
        return when (event) {
            VoiceEvent.Open -> Step(state.copy(phase = VoicePhase.Listening(), context = state.context ?: state.dest))
            VoiceEvent.Mute -> mute(state)
            VoiceEvent.Tap -> tap(state) ?: Step(state)
            VoiceEvent.Button -> tap(state) ?: mute(state)
            VoiceEvent.Cancel -> if (phase is VoicePhase.Confirming || phase is VoicePhase.Routing) cancel(state) else Step(state)
            VoiceEvent.HangUp -> Step(
                state.copy(phase = VoicePhase.Closed),
                listOf(VoiceEffect.Hush, VoiceEffect.Clear(VoiceTimer.Confirm), VoiceEffect.Clear(VoiceTimer.Offer), VoiceEffect.Close),
            )
            VoiceEvent.Speech -> if (phase is VoicePhase.Listening && !phase.speaking) Step(state.copy(phase = phase.copy(speaking = true))) else Step(state)
            VoiceEvent.GraceElapsed -> if (state.grace) settle(Step(state.copy(grace = false))) else Step(state)
            is VoiceEvent.Partial -> when {
                phase is VoicePhase.Listening -> Step(state.copy(phase = phase.copy(heard = if (phase.ending && event.text.isBlank()) phase.heard else event.text)))
                // Barge-in (a headset is on): your first words cut the voice.
                phase is VoicePhase.Speaking && event.text.isNotBlank() ->
                    Step(state.copy(phase = VoicePhase.Listening(heard = event.text)), listOf(VoiceEffect.Hush))
                else -> Step(state)
            }
            // Talking over the voice on the speaker: it stops, the rest of the readout is dropped, the ear records on.
            VoiceEvent.BargeIn -> if (phase is VoicePhase.Speaking) Step(state.copy(phase = VoicePhase.Listening(speaking = true)), listOf(VoiceEffect.Hush)) else Step(state)
            VoiceEvent.Ending -> if (phase is VoicePhase.Listening && !phase.ending) Step(state.copy(phase = phase.copy(ending = true))) else Step(state)
            is VoiceEvent.Heard -> heard(state, event.text.trim())
            is VoiceEvent.EarFailed -> Step(state.copy(muted = true, problem = event.problem, phase = rest(phase)))
            is VoiceEvent.Routed ->
                if (phase is VoicePhase.Routing) {
                    // Is an agent of yours listening there? If not, it is not sent (nobody would answer).
                    Step(
                        state.copy(phase = VoicePhase.Confirming(phase.text, event.dest)),
                        listOf(VoiceEffect.Hush, VoiceEffect.Say(VoiceLine.Destination(event.dest.title)), VoiceEffect.Presence(event.dest)),
                    )
                } else {
                    Step(state)
                }
            VoiceEvent.RouteFailed -> if (phase is VoicePhase.Routing) say(state.copy(phase = VoicePhase.Listening()), VoiceLine.NoRoom) else Step(state)
            VoiceEvent.ConfirmElapsed -> if (phase is VoicePhase.Confirming && phase.counting) send(state, phase.text, phase.dest) else Step(state)
            is VoiceEvent.Sent -> if (phase is VoicePhase.Sending) {
                // A message sent while the agent works is queued in the same thread: it is still working.
                val next = state.copy(phase = VoicePhase.Listening(), dest = event.dest, waiting = true, started = state.waiting && state.started)
                grace(Step(next, listOf(VoiceEffect.Chime(Earcon.Sent), VoiceEffect.Presence(event.dest))))
            } else {
                Step(state)
            }
            VoiceEvent.SendFailed -> if (phase is VoicePhase.Sending) say(state.copy(phase = VoicePhase.Listening()), VoiceLine.SendFailed) else Step(state)
            VoiceEvent.NotListening -> {
                // The router picked a room where no agent of yours listens: the send is called off.
                if (phase is VoicePhase.Confirming) {
                    return say(state.copy(phase = VoicePhase.Listening()), VoiceLine.NoAgent(phase.dest.title), listOf(VoiceEffect.Clear(VoiceTimer.Confirm)))
                }
                val next = state.copy(waiting = false, started = false, note = null)
                if (free(next)) say(next, VoiceLine.NotListening) else Step(next.copy(note = VoiceLine.NotListening))
            }
            VoiceEvent.Started -> {
                if (!state.waiting || state.started) return Step(state)
                val next = state.copy(started = true)
                // During your turn neither the line nor its earcon: both come once you are done (if still true).
                if (free(next)) say(next, VoiceLine.Started, listOf(VoiceEffect.Chime(Earcon.Started))) else Step(next.copy(note = VoiceLine.Started))
            }
            is VoiceEvent.Finished -> {
                // In order behind any answer still waiting; a "Claude começou" not said yet is old news.
                val next = state.copy(waiting = false, started = false, held = state.held + event.reply, note = state.note.takeIf { it != VoiceLine.Started })
                settle(Step(next))
            }
            is VoiceEvent.Spoken -> spoken(state, event.line)
            VoiceEvent.OfferElapsed ->
                if (phase is VoicePhase.Listening && phase.offer) settle(Step(state.copy(phase = phase.copy(offer = false)))) else Step(state)
            is VoiceEvent.Headset -> Step(state.copy(headset = event.on))
            is VoiceEvent.Pick -> {
                val dest = event.dest ?: state.context
                Step(state.copy(dest = dest, picked = event.dest != null))
            }
            is VoiceEvent.ReadAll -> Step(state.copy(readAll = event.on))
            is VoiceEvent.BargeInSetting -> Step(state.copy(bargeIn = event.on))
        }
    }

    /** The screen's tap or the headset's button: cut the voice, or send now. null = nothing to cut. */
    private fun tap(state: VoiceState): Step? = when (val phase = state.phase) {
        // A held answer waits: you cut the voice to talk.
        is VoicePhase.Speaking -> Step(state.copy(phase = VoicePhase.Listening()), listOf(VoiceEffect.Hush))
        is VoicePhase.Confirming -> send(state, phase.text, phase.dest, listOf(VoiceEffect.Clear(VoiceTimer.Confirm), VoiceEffect.Hush))
        else -> null
    }

    /**
     * Mute only closes the microphone: what you already said is still transcribed and sent (the ear finishes it), a
     * send goes on, the voice goes on reading (without barge-in). Unmuting clears an ear problem (it tries again).
     */
    private fun mute(state: VoiceState): Step {
        val muted = !state.muted
        return Step(state.copy(muted = muted, problem = if (muted) state.problem else null))
    }

    private fun cancel(state: VoiceState): Step =
        say(state.copy(phase = VoicePhase.Listening()), VoiceLine.Cancelled, listOf(VoiceEffect.Clear(VoiceTimer.Confirm)))

    private fun heard(state: VoiceState, text: String): Step {
        val phase = state.phase
        if (phase is VoicePhase.Confirming) {
            if (text.isEmpty()) return Step(state)
            if (VoiceText.isCancel(text)) return cancel(state)
            if (VoiceText.isYes(text)) return send(state, phase.text, phase.dest, listOf(VoiceEffect.Clear(VoiceTimer.Confirm)))
            // More words for the same prompt: they join it and the 3 s start over.
            return Step(
                state.copy(phase = phase.copy(text = "${phase.text} $text")),
                listOf(VoiceEffect.Start(VoiceTimer.Confirm, CONFIRM_MS)),
            )
        }
        // Barge-in with a headset: what you said while the voice spoke.
        val listening = when (phase) {
            is VoicePhase.Listening -> phase
            is VoicePhase.Speaking -> if (text.isEmpty()) return Step(state) else VoicePhase.Listening()
            else -> return Step(state)
        }
        val hush = if (phase is VoicePhase.Speaking) listOf(VoiceEffect.Hush) else emptyList()
        if (text.isEmpty()) {
            // Nothing (or nothing usable) said: listening again; after a turn, the pause before a waiting answer.
            val rest = Step(state.copy(phase = listening.copy(heard = "", ending = false, speaking = false)), hush)
            return if (userTurn(state)) grace(rest) else settle(rest)
        }
        val last = state.last
        val clear = hush + VoiceEffect.Clear(VoiceTimer.Offer)
        if (listening.offer && last != null && VoiceText.isYes(text)) {
            return say(state.copy(phase = VoicePhase.Listening()), VoiceLine.Reply(last.full, full = true, offer = false), clear)
        }
        if (listening.offer && VoiceText.isNo(text)) return grace(Step(state.copy(phase = VoicePhase.Listening()), clear))
        val dest = state.dest
        return if (dest != null) {
            send(state, text, dest, clear)
        } else {
            Step(state.copy(phase = VoicePhase.Routing(text)), clear + VoiceEffect.Route(text))
        }
    }

    private fun spoken(state: VoiceState, line: VoiceLine): Step {
        val phase = state.phase
        if (phase is VoicePhase.Confirming && line is VoiceLine.Destination && !phase.counting) {
            return Step(state.copy(phase = phase.copy(counting = true)), listOf(VoiceEffect.Start(VoiceTimer.Confirm, CONFIRM_MS)))
        }
        if (phase !is VoicePhase.Speaking || phase.line != line) return Step(state)
        return when (line) {
            is VoiceLine.Reply -> if (line.offer) {
                Step(state.copy(phase = VoicePhase.Listening(offer = true)), listOf(VoiceEffect.Start(VoiceTimer.Offer, OFFER_MS)))
            } else {
                settle(Step(state.copy(phase = VoicePhase.Listening())))
            }
            else -> settle(Step(state.copy(phase = VoicePhase.Listening())))
        }
    }

    private fun rest(phase: VoicePhase): VoicePhase = if (phase is VoicePhase.Listening) phase.copy(heard = "", ending = false, speaking = false) else phase

    private fun send(state: VoiceState, text: String, dest: VoiceDest, before: List<VoiceEffect> = emptyList()): Step =
        Step(state.copy(phase = VoicePhase.Sending(text, dest)), before + VoiceEffect.Post(text, dest))

    /** Not your turn (no voice heard, nothing being said or sent), not right after it, no answer being read: the voice may speak. */
    private fun free(state: VoiceState): Boolean = !state.grace && when (val phase = state.phase) {
        is VoicePhase.Listening -> !userTurn(state)
        is VoicePhase.Speaking -> phase.line !is VoiceLine.Reply
        else -> false
    }

    /** Your turn ended: [GRACE_MS] before anything waiting is read ([VoiceEvent.GraceElapsed] then [settle]s). */
    private fun grace(step: Step): Step =
        Step(step.state.copy(grace = true), step.effects + VoiceEffect.Start(VoiceTimer.Grace, GRACE_MS))

    /** Resting again: the oldest answer held while busy is said now, else a status line that waited. */
    private fun settle(step: Step): Step {
        val state = step.state
        if (!free(state)) return step
        state.held.firstOrNull()?.let { held ->
            return reply(state.copy(held = state.held.drop(1)), held, step.effects + VoiceEffect.Chime(Earcon.Done))
        }
        val note = state.note ?: return step
        val next = state.copy(note = null)
        return when (note) {
            // Only if the agent is still on it (no answer came meanwhile).
            VoiceLine.Started -> if (next.waiting && next.started) say(next, note, step.effects + VoiceEffect.Chime(Earcon.Started)) else Step(next, step.effects)
            else -> say(next, note, step.effects)
        }
    }

    /** Reads [reply] (the summary and "Quer ouvir tudo?", or all of it); it becomes the [VoiceState.last] answer. */
    private fun reply(state: VoiceState, reply: VoiceReply, before: List<VoiceEffect>): Step {
        val next = state.copy(last = reply)
        return if (next.readAll || !reply.more) {
            say(next, VoiceLine.Reply(reply.full, full = true, offer = false), before)
        } else {
            say(next, VoiceLine.Reply(reply.summary, full = false, offer = true), before)
        }
    }

    /** Says [line]; resting (or over another line) the phase becomes Speaking it. */
    private fun say(state: VoiceState, line: VoiceLine, before: List<VoiceEffect> = emptyList()): Step {
        val speaking = state.phase is VoicePhase.Listening || state.phase is VoicePhase.Speaking
        val next = if (speaking) state.copy(phase = VoicePhase.Speaking(line)) else state
        return Step(next, before + VoiceEffect.Hush + VoiceEffect.Say(line))
    }
}

/** voice.status: the line under the greeting (ouvindo / enviando pra X / Claude trabalhando… / falando). Pure. */
sealed interface VoiceStatus {
    data object Muted : VoiceStatus
    data object Listening : VoiceStatus
    data object Routing : VoiceStatus
    data class Confirming(val title: String) : VoiceStatus
    data class Sending(val title: String) : VoiceStatus

    /** You stopped talking: "Enviando…" at once, while the transcript comes. */
    data object Ending : VoiceStatus
    data object Waiting : VoiceStatus
    data object Working : VoiceStatus
    data object Speaking : VoiceStatus

    companion object {
        fun of(state: VoiceState): VoiceStatus = when (val phase = state.phase) {
            is VoicePhase.Routing -> Routing
            is VoicePhase.Confirming -> Confirming(phase.dest.title)
            is VoicePhase.Sending -> Sending(phase.dest.title)
            is VoicePhase.Speaking -> Speaking
            is VoicePhase.Listening, VoicePhase.Closed -> when {
                phase is VoicePhase.Listening && phase.ending -> Ending
                phase is VoicePhase.Listening && phase.heard.isNotBlank() -> Listening
                state.waiting && state.started -> Working
                state.waiting -> Waiting
                state.muted -> Muted
                else -> Listening
            }
        }
    }
}
