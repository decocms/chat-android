package cx.deco.android.features.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * voice.turn: nothing is read over you. "Você me interrompe também quando eu estou falando. Se chega outra mensagem,
 * outra resposta." An answer (or a status line, or an earcon) that comes during your turn waits, in order, until
 * your turn is sent or dropped and [VoiceFlow.GRACE_MS] more. Pure: the gate is [VoiceFlow.reduce].
 */
class VoiceTurnGateTest {
    private val thread = VoiceDest("r1", "e1", "Android · Voz")
    private val first = VoiceReply("Primeira resposta.", "Primeira resposta.")
    private val second = VoiceReply("Segunda resposta.", "Segunda resposta.")

    private fun run(state: VoiceState, vararg events: VoiceEvent): VoiceFlow.Step =
        events.fold(VoiceFlow.Step(state)) { step, e -> VoiceFlow.reduce(step.state, e) }

    /** A prompt sent, the pause over: the agent is on it and the voice is free. */
    private fun waiting() = run(VoiceState(dest = thread), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed).state

    private fun line(reply: VoiceReply) = VoiceLine.Reply(reply.full, full = true, offer = false)

    private fun VoiceFlow.Step.says() = effects.filterIsInstance<VoiceEffect.Say>().map { it.line }
    private fun VoiceFlow.Step.sounds() = effects.filterIsInstance<VoiceEffect.Chime>()

    @Test fun anAnswerDoesNotStartWhileYourVoiceIsHeardBeforeAnyWord() {
        // The bug: before the first recognized word (or with Whisper alone) the voice was "free" and read over you.
        val talking = VoiceFlow.reduce(waiting(), VoiceEvent.Speech).state
        assertTrue(VoiceFlow.userTurn(talking))
        val came = VoiceFlow.reduce(talking, VoiceEvent.Finished(first))
        assertTrue("not read, no earcon", came.effects.isEmpty())
        assertEquals(listOf(first), came.state.held)
        assertEquals("the microphone stays an utterance", Mic.Turn, VoiceFlow.mic(came.state))
    }

    @Test fun nothingIsReadWhileYouTalkTranscribeOrSend() {
        val w = waiting()
        val states = mapOf(
            "words" to run(w, VoiceEvent.Partial("e também")).state,
            "transcribing" to run(w, VoiceEvent.Speech, VoiceEvent.Ending).state,
            "sending" to run(w, VoiceEvent.Heard("e roda o lint")).state,
        )
        for ((name, state) in states) {
            assertTrue(name, VoiceFlow.userTurn(state))
            val came = VoiceFlow.reduce(state, VoiceEvent.Finished(first))
            assertTrue(name, came.says().isEmpty())
            assertTrue(name, came.sounds().isEmpty())
            assertEquals(name, listOf(first), came.state.held)
        }
        assertFalse(VoiceFlow.userTurn(w))
    }

    @Test fun afterYourTurnIsSentTheAnswerWaitsAShortPauseThenIsRead() {
        val held = run(waiting(), VoiceEvent.Speech, VoiceEvent.Finished(first), VoiceEvent.Heard("e roda o lint")).state
        val sent = VoiceFlow.reduce(held, VoiceEvent.Sent(thread))
        assertTrue(sent.says().isEmpty())
        assertTrue(VoiceEffect.Start(VoiceTimer.Grace, VoiceFlow.GRACE_MS) in sent.effects)
        assertEquals(listOf(Earcon.Sent), sent.sounds().map { it.earcon })
        val read = VoiceFlow.reduce(sent.state, VoiceEvent.GraceElapsed)
        assertEquals(listOf(line(first)), read.says())
        assertEquals(listOf(Earcon.Done), read.sounds().map { it.earcon })
        assertEquals(VoicePhase.Speaking(line(first)), read.state.phase)
    }

    @Test fun aDroppedTurnAlsoWaitsThePause() {
        val held = run(waiting(), VoiceEvent.Speech, VoiceEvent.Finished(first)).state
        val dropped = VoiceFlow.reduce(held, VoiceEvent.Heard(""))
        assertTrue(dropped.says().isEmpty())
        assertTrue(dropped.state.grace)
        assertEquals(listOf(line(first)), VoiceFlow.reduce(dropped.state, VoiceEvent.GraceElapsed).says())
    }

    @Test fun youStartingAgainDuringThePauseKeepsItWaiting() {
        val pause = run(waiting(), VoiceEvent.Speech, VoiceEvent.Finished(first), VoiceEvent.Heard("")).state
        val again = run(pause, VoiceEvent.Speech, VoiceEvent.GraceElapsed)
        assertTrue("you are talking again: not read", again.says().isEmpty())
        assertEquals(listOf(first), again.state.held)
        // That turn ends too: after its pause, read.
        val done = run(again.state, VoiceEvent.Heard(""), VoiceEvent.GraceElapsed)
        assertEquals(listOf(line(first)), done.says())
    }

    @Test fun answersWaitInOrderAndAreNeverDropped() {
        // Two answers come while you talk; your new message makes the older one stale, but it still comes, first.
        val held = run(waiting(), VoiceEvent.Speech, VoiceEvent.Finished(first), VoiceEvent.Finished(second)).state
        assertEquals(listOf(first, second), held.held)
        val sent = run(held, VoiceEvent.Heard("esquece, faz outra coisa"), VoiceEvent.Sent(thread))
        assertEquals("still both, in order", listOf(first, second), sent.state.held)
        val one = VoiceFlow.reduce(sent.state, VoiceEvent.GraceElapsed)
        assertEquals(listOf(line(first)), one.says())
        assertEquals(listOf(second), one.state.held)
        val two = VoiceFlow.reduce(one.state, VoiceEvent.Spoken(line(first)))
        assertEquals(listOf(line(second)), two.says())
        assertTrue(two.state.held.isEmpty())
        assertEquals(second, two.state.last)
    }

    @Test fun aNewAnswerWhileFreeStillComesAfterTheOnesWaiting() {
        val listening = run(waiting(), VoiceEvent.Speech, VoiceEvent.Finished(first), VoiceEvent.Heard("")).state
        // In the pause another answer comes: queued behind the first.
        val more = VoiceFlow.reduce(listening, VoiceEvent.Finished(second))
        assertTrue(more.says().isEmpty())
        assertEquals(listOf(first, second), more.state.held)
    }

    @Test fun claudeComecouAndItsEarconWaitForYouToo() {
        val talking = VoiceFlow.reduce(waiting(), VoiceEvent.Speech).state
        val started = VoiceFlow.reduce(talking, VoiceEvent.Started)
        assertTrue("no earcon over you", started.effects.isEmpty())
        assertEquals(VoiceLine.Started, started.state.note)
        val after = run(started.state, VoiceEvent.Heard(""), VoiceEvent.GraceElapsed)
        assertEquals(listOf(VoiceLine.Started), after.says())
        assertTrue(VoiceEffect.Chime(Earcon.Started) in after.effects)
        // The answer came first: "Claude começou" is old news and is not said; the answer is.
        val finished = run(started.state, VoiceEvent.Finished(first), VoiceEvent.Heard(""), VoiceEvent.GraceElapsed)
        assertEquals(listOf(line(first)), finished.says())
        assertNull(finished.state.note)
    }

    @Test fun notListeningWaitsForYouToo() {
        val talking = VoiceFlow.reduce(waiting(), VoiceEvent.Speech).state
        val off = VoiceFlow.reduce(talking, VoiceEvent.NotListening)
        assertTrue(off.effects.isEmpty())
        assertEquals(listOf(VoiceLine.NotListening), run(off.state, VoiceEvent.Heard(""), VoiceEvent.GraceElapsed).says())
    }

    @Test fun silenceWithNoTurnIsNotAPause() {
        val quiet = VoiceFlow.reduce(waiting(), VoiceEvent.Heard(""))
        assertFalse(quiet.state.grace)
        assertTrue(quiet.effects.isEmpty())
    }
}
