package cx.deco.android.features.voice

import cx.deco.android.features.call.AudioKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** voice.session: the hands-free state machine, step by step. */
class VoiceFlowTest {
    private val thread = VoiceDest("r1", "e1", "Android · Voz")
    private val routed = VoiceDest("r2", "main", "Android · Push", routed = true)
    private val reply = VoiceReply("Pronto, os testes passaram.", "Pronto, os testes passaram. " + "Detalhe. ".repeat(20))
    private val summary = VoiceLine.Reply(reply.summary, full = false, offer = true)

    private fun run(state: VoiceState, vararg events: VoiceEvent): VoiceFlow.Step =
        events.fold(VoiceFlow.Step(state)) { step, e -> VoiceFlow.reduce(step.state, e) }

    private fun inThread() = VoiceState(dest = thread)

    @Test fun openingListensAndAPauseSendsToTheThread() {
        val open = VoiceFlow.reduce(inThread(), VoiceEvent.Open)
        assertEquals(VoicePhase.Listening(), open.state.phase)
        assertTrue("the microphone opens by itself", VoiceFlow.ear(open.state))
        assertEquals("Auto = the thread it was opened in", thread, open.state.context)
        val partial = VoiceFlow.reduce(open.state, VoiceEvent.Partial("roda os"))
        assertEquals("roda os", (partial.state.phase as VoicePhase.Listening).heard)
        val heard = VoiceFlow.reduce(partial.state, VoiceEvent.Heard(" roda os testes "))
        assertEquals(VoicePhase.Sending("roda os testes", thread), heard.state.phase)
        assertTrue(VoiceEffect.Post("roda os testes", thread) in heard.effects)
        assertFalse("no router inside a thread", heard.effects.any { it is VoiceEffect.Route })
        assertFalse("closed while sending", VoiceFlow.ear(heard.state))
        val sent = VoiceFlow.reduce(heard.state, VoiceEvent.Sent(thread))
        assertEquals(VoicePhase.Listening(), sent.state.phase)
        assertTrue("listening again after the send", VoiceFlow.ear(sent.state))
        assertTrue(sent.state.waiting)
        assertTrue(VoiceEffect.Chime(Earcon.Sent) in sent.effects)
        assertTrue(VoiceEffect.Presence(thread) in sent.effects)
        assertEquals(VoiceStatus.Waiting, VoiceStatus.of(sent.state))
    }

    @Test fun silenceOpensTheEarAgainQuietly() {
        val open = VoiceFlow.reduce(inThread(), VoiceEvent.Open).state
        val quiet = VoiceFlow.reduce(open, VoiceEvent.Heard(""))
        assertEquals(open, quiet.state)
        assertTrue(quiet.effects.isEmpty())
        assertTrue(VoiceFlow.ear(quiet.state))
    }

    @Test fun theMainButtonMutesAndUnmutes() {
        val open = run(inThread(), VoiceEvent.Open, VoiceEvent.Partial("roda"))
        val muted = VoiceFlow.reduce(open.state, VoiceEvent.Mute)
        assertTrue(muted.state.muted)
        assertFalse(VoiceFlow.ear(muted.state))
        assertEquals("muting keeps the words: they are still sent", VoicePhase.Listening(heard = "roda"), muted.state.phase)
        assertEquals(VoiceStatus.Muted, VoiceStatus.of(VoiceFlow.reduce(VoiceFlow.reduce(inThread(), VoiceEvent.Open).state, VoiceEvent.Mute).state))
        val back = VoiceFlow.reduce(muted.state, VoiceEvent.Mute)
        assertFalse(back.state.muted)
        assertTrue(VoiceFlow.ear(back.state))
    }

    @Test fun outsideAThreadTheRouterPicksAndThreeSecondsPassUnlessYouSayCancela() {
        val routing = run(VoiceState(), VoiceEvent.Open, VoiceEvent.Heard("o push do android quebrou"))
        assertEquals(VoicePhase.Routing("o push do android quebrou"), routing.state.phase)
        assertTrue(VoiceEffect.Route("o push do android quebrou") in routing.effects)

        val routedStep = VoiceFlow.reduce(routing.state, VoiceEvent.Routed(routed))
        val confirming = routedStep.state.phase as VoicePhase.Confirming
        assertFalse("the 3 s start once the room is said", confirming.counting)
        assertFalse("the ear waits while the voice says it", VoiceFlow.ear(routedStep.state))
        assertTrue(VoiceEffect.Say(VoiceLine.Destination("Android · Push")) in routedStep.effects)
        assertEquals(VoiceStatus.Confirming("Android · Push"), VoiceStatus.of(routedStep.state))

        val said = VoiceFlow.reduce(routedStep.state, VoiceEvent.Spoken(VoiceLine.Destination("Android · Push")))
        assertTrue((said.state.phase as VoicePhase.Confirming).counting)
        assertTrue("listening for cancela", VoiceFlow.ear(said.state))
        assertTrue(VoiceEffect.Start(VoiceTimer.Confirm, 3_000) in said.effects)

        val elapsed = VoiceFlow.reduce(said.state, VoiceEvent.ConfirmElapsed)
        assertTrue(VoiceEffect.Post("o push do android quebrou", routed) in elapsed.effects)
        val sent = VoiceFlow.reduce(elapsed.state, VoiceEvent.Sent(routed))
        assertEquals("later messages stay in the routed thread", routed, sent.state.dest)

        val cancelled = run(said.state, VoiceEvent.Heard("cancela"))
        assertEquals(VoicePhase.Speaking(VoiceLine.Cancelled), cancelled.state.phase)
        assertTrue(VoiceEffect.Clear(VoiceTimer.Confirm) in cancelled.effects)
        assertFalse(VoiceFlow.reduce(cancelled.state, VoiceEvent.ConfirmElapsed).effects.any { it is VoiceEffect.Post })
        assertNull(cancelled.state.dest)
    }

    @Test fun whileConfirmingMandaSendsNowAndMoreWordsJoinThePrompt() {
        val counting = run(VoiceState(), VoiceEvent.Open, VoiceEvent.Heard("oi"), VoiceEvent.Routed(routed), VoiceEvent.Spoken(VoiceLine.Destination(routed.title))).state
        assertTrue(VoiceEffect.Post("oi", routed) in VoiceFlow.reduce(counting, VoiceEvent.Heard("manda")).effects)
        assertTrue(VoiceEffect.Post("oi", routed) in VoiceFlow.reduce(counting, VoiceEvent.Tap).effects)
        val more = VoiceFlow.reduce(counting, VoiceEvent.Heard("e olha o log"))
        assertEquals("oi e olha o log", (more.state.phase as VoicePhase.Confirming).text)
        assertTrue("the 3 s start over", VoiceEffect.Start(VoiceTimer.Confirm, 3_000) in more.effects)
    }

    @Test fun startedChimesAndSaysClaudeComecouOnce() {
        val waiting = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed).state
        val started = VoiceFlow.reduce(waiting, VoiceEvent.Started)
        assertTrue(VoiceEffect.Chime(Earcon.Started) in started.effects)
        assertEquals(VoicePhase.Speaking(VoiceLine.Started), started.state.phase)
        assertEquals("no headset: the ear only guards while the voice speaks", Mic.Guard, VoiceFlow.mic(started.state))
        assertTrue(VoiceFlow.reduce(started.state, VoiceEvent.Started).effects.isEmpty())
        val quiet = VoiceFlow.reduce(started.state, VoiceEvent.Spoken(VoiceLine.Started))
        assertEquals(VoiceStatus.Working, VoiceStatus.of(quiet.state))
        assertTrue(VoiceFlow.ear(quiet.state))
    }

    @Test fun finishedSaysTheSummaryAndASimReadsItAll() {
        val waiting = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed).state
        val done = VoiceFlow.reduce(waiting, VoiceEvent.Finished(reply))
        assertEquals(VoicePhase.Speaking(summary), done.state.phase)
        assertTrue(VoiceEffect.Chime(Earcon.Done) in done.effects)
        assertTrue(VoiceEffect.Say(summary) in done.effects)
        assertFalse(done.state.waiting)

        val spoken = VoiceFlow.reduce(done.state, VoiceEvent.Spoken(summary))
        assertEquals(VoicePhase.Listening(offer = true), spoken.state.phase)
        assertTrue(VoiceFlow.ear(spoken.state))
        assertTrue(VoiceEffect.Start(VoiceTimer.Offer, 8_000) in spoken.effects)

        val yes = VoiceFlow.reduce(spoken.state, VoiceEvent.Heard("sim, quero"))
        assertEquals(VoicePhase.Speaking(VoiceLine.Reply(reply.full, full = true, offer = false)), yes.state.phase)
        assertFalse(yes.effects.any { it is VoiceEffect.Post })

        val no = VoiceFlow.reduce(spoken.state, VoiceEvent.Heard("não, valeu"))
        assertEquals(VoicePhase.Listening(), no.state.phase)
        assertFalse(no.effects.any { it is VoiceEffect.Post })

        // After the window a "sim" is a prompt like any other.
        val later = run(spoken.state, VoiceEvent.OfferElapsed, VoiceEvent.Heard("sim"))
        assertTrue(VoiceEffect.Post("sim", thread) in later.effects)
    }

    @Test fun readAllSaysTheWholeAnswerWithoutAsking() {
        val waiting = run(inThread().copy(readAll = true), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed).state
        val done = VoiceFlow.reduce(waiting, VoiceEvent.Finished(reply))
        assertEquals(VoicePhase.Speaking(VoiceLine.Reply(reply.full, full = true, offer = false)), done.state.phase)
    }

    @Test fun aFollowUpGoesToTheSameThread() {
        val listening = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed, VoiceEvent.Finished(reply), VoiceEvent.Spoken(summary)).state
        val next = VoiceFlow.reduce(listening, VoiceEvent.Heard("agora abre o PR"))
        assertTrue(VoiceEffect.Post("agora abre o PR", thread) in next.effects)
    }

    @Test fun aTapCutsTheVoiceAndListens() {
        val speaking = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed, VoiceEvent.Finished(reply)).state
        val barge = VoiceFlow.reduce(speaking, VoiceEvent.Tap)
        assertEquals(VoicePhase.Listening(), barge.state.phase)
        assertEquals(listOf(VoiceEffect.Hush), barge.effects)
        assertTrue(VoiceFlow.ear(barge.state))
        // The cut line's late "done" changes nothing.
        assertEquals(barge.state, VoiceFlow.reduce(barge.state, VoiceEvent.Spoken(summary)).state)
    }

    @Test fun theHeadsetButtonCutsTheVoiceElseMutes() {
        val speaking = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed, VoiceEvent.Finished(reply)).state
        assertEquals(VoicePhase.Listening(), VoiceFlow.reduce(speaking, VoiceEvent.Button).state.phase)
        val idle = VoiceFlow.reduce(inThread(), VoiceEvent.Open).state
        assertTrue(VoiceFlow.reduce(idle, VoiceEvent.Button).state.muted)
    }

    @Test fun withAHeadsetSpeakingCutsTheVoice() {
        val speaking = run(inThread(), VoiceEvent.Open, VoiceEvent.Headset(true), VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed, VoiceEvent.Finished(reply)).state
        assertTrue("the ear stays open over the voice", VoiceFlow.ear(speaking))
        val words = VoiceFlow.reduce(speaking, VoiceEvent.Partial("espera"))
        assertEquals(VoicePhase.Listening(heard = "espera"), words.state.phase)
        assertTrue(VoiceEffect.Hush in words.effects)
        val sent = VoiceFlow.reduce(speaking, VoiceEvent.Heard("espera, roda o lint"))
        assertTrue(VoiceEffect.Hush in sent.effects)
        assertTrue(VoiceEffect.Post("espera, roda o lint", thread) in sent.effects)
        // Without one the phone's own voice is in the microphone too: words don't cut it, only a guard does.
        val speaker = VoiceFlow.reduce(speaking, VoiceEvent.Headset(false)).state
        assertEquals(Mic.Guard, VoiceFlow.mic(speaker))
        assertEquals(Mic.Turn, VoiceFlow.mic(speaking))
    }

    @Test fun onlyAHeadsetRouteCountsAsAHeadset() {
        assertTrue(VoiceRoute.headset(AudioKind.Bluetooth))
        assertTrue(VoiceRoute.headset(AudioKind.Wired))
        assertFalse("a headset plugged in but the speaker chosen", VoiceRoute.headset(AudioKind.Speaker))
        assertFalse(VoiceRoute.headset(AudioKind.Earpiece))
    }

    @Test fun talkingWhileTheAgentWorksQueuesInTheSameThread() {
        val working = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed, VoiceEvent.Started, VoiceEvent.Spoken(VoiceLine.Started)).state
        val again = VoiceFlow.reduce(working, VoiceEvent.Heard("e roda o lint também"))
        assertTrue(VoiceEffect.Post("e roda o lint também", thread) in again.effects)
        val sent = VoiceFlow.reduce(again.state, VoiceEvent.Sent(thread))
        assertTrue("still working on it", sent.state.started)
        assertEquals(VoiceStatus.Working, VoiceStatus.of(sent.state))
    }

    @Test fun anAnswerThatArrivesWhileYouTalkWaitsForYou() {
        val talking = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed, VoiceEvent.Partial("e também")).state
        val held = VoiceFlow.reduce(talking, VoiceEvent.Finished(reply))
        assertTrue(held.effects.isEmpty())
        assertEquals(listOf(reply), held.state.held)
        // You stopped without saying anything after all: after a short pause it is said.
        val quiet = VoiceFlow.reduce(held.state, VoiceEvent.Heard(""))
        assertTrue(VoiceEffect.Start(VoiceTimer.Grace, VoiceFlow.GRACE_MS) in quiet.effects)
        assertTrue(quiet.effects.none { it is VoiceEffect.Say })
        val said = VoiceFlow.reduce(quiet.state, VoiceEvent.GraceElapsed)
        assertEquals(VoicePhase.Speaking(summary), said.state.phase)
        assertTrue(said.state.held.isEmpty())
    }

    @Test fun noAgentListeningIsSaid() {
        val sent = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed)
        val off = VoiceFlow.reduce(sent.state, VoiceEvent.NotListening)
        assertEquals(VoicePhase.Speaking(VoiceLine.NotListening), off.state.phase)
        assertFalse(off.state.waiting)
    }

    @Test fun aFailedSendIsSaidAndKeepsNoThread() {
        val failed = run(VoiceState(), VoiceEvent.Open, VoiceEvent.Heard("oi"), VoiceEvent.Routed(routed), VoiceEvent.Tap, VoiceEvent.SendFailed)
        assertEquals(VoicePhase.Speaking(VoiceLine.SendFailed), failed.state.phase)
        assertNull(failed.state.dest)
        assertFalse(failed.state.waiting)
    }

    @Test fun aBrokenMicrophoneMutesUntilYouUnmuteAndHangUpEnds() {
        val blocked = run(VoiceState(), VoiceEvent.Open, VoiceEvent.EarFailed(EarProblem.Blocked))
        assertEquals(EarProblem.Blocked, blocked.state.problem)
        assertFalse("no retry loop", VoiceFlow.ear(blocked.state))
        val retry = VoiceFlow.reduce(blocked.state, VoiceEvent.Mute)
        assertNull(retry.state.problem)
        assertTrue(VoiceFlow.ear(retry.state))
        val end = VoiceFlow.reduce(retry.state, VoiceEvent.HangUp)
        assertEquals(VoicePhase.Closed, end.state.phase)
        assertTrue(VoiceEffect.Close in end.effects)
        assertFalse(VoiceFlow.ear(end.state))
        assertTrue(VoiceFlow.reduce(end.state, VoiceEvent.Mute).effects.isEmpty())
    }

    @Test fun thePickerChoosesWhereItGoesAndAutoGoesBack() {
        val open = VoiceFlow.reduce(inThread(), VoiceEvent.Open).state
        val agent = thread.copy(title = "@claude · Android · Voz", agent = "claude")
        val picked = VoiceFlow.reduce(open, VoiceEvent.Pick(agent)).state
        assertEquals(agent, picked.dest)
        assertTrue(picked.picked)
        assertTrue(VoiceEffect.Post("oi", agent) in VoiceFlow.reduce(picked, VoiceEvent.Heard("oi")).effects)
        val auto = VoiceFlow.reduce(picked, VoiceEvent.Pick(null)).state
        assertEquals(thread, auto.dest)
        assertFalse(auto.picked)
        // From the Home, Auto is the router again.
        val home = run(VoiceState(), VoiceEvent.Open, VoiceEvent.Pick(routed), VoiceEvent.Pick(null)).state
        assertNull(home.dest)
    }

    // voice.barge-in on the speaker / earpiece

    private fun speakingOnSpeaker() =
        run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed, VoiceEvent.Finished(reply)).state

    @Test fun onTheSpeakerTheMicrophoneGuardsWhileTheVoiceSpeaks() {
        val speaking = speakingOnSpeaker()
        assertEquals(VoicePhase.Speaking(summary), speaking.phase)
        assertEquals(Mic.Guard, VoiceFlow.mic(speaking))
        assertTrue(VoiceFlow.ear(speaking))
        assertEquals("muted: closed", Mic.Off, VoiceFlow.mic(speaking.copy(muted = true)))
        assertEquals("setting off: closed while it speaks", Mic.Off, VoiceFlow.mic(speaking.copy(bargeIn = false)))
        assertEquals("a headset takes words", Mic.Turn, VoiceFlow.mic(speaking.copy(headset = true)))
        // Not while the destination is said (that is not a readout; "cancela" comes after it).
        val routing = run(VoiceState(), VoiceEvent.Open, VoiceEvent.Heard("oi"), VoiceEvent.Routed(routed)).state
        assertEquals(Mic.Off, VoiceFlow.mic(routing))
    }

    @Test fun aBargeInStopsTheVoiceDropsTheRestAndListens() {
        val speaking = speakingOnSpeaker()
        val cut = VoiceFlow.reduce(speaking, VoiceEvent.BargeIn)
        assertEquals("you are talking: your turn", VoicePhase.Listening(speaking = true), cut.state.phase)
        assertEquals(listOf(VoiceEffect.Hush), cut.effects)
        assertEquals("the ear records on", Mic.Turn, VoiceFlow.mic(cut.state))
        // The cut line's late "done" changes nothing (no offer, nothing said again).
        assertEquals(cut.state, VoiceFlow.reduce(cut.state, VoiceEvent.Spoken(summary)).state)
        // What you said is the next prompt, in the same thread.
        val next = VoiceFlow.reduce(cut.state, VoiceEvent.Heard("espera, roda o lint"))
        assertTrue(VoiceEffect.Post("espera, roda o lint", thread) in next.effects)
        // Outside Speaking a late barge-in changes nothing.
        val listening = VoiceFlow.reduce(inThread(), VoiceEvent.Open).state
        assertEquals(VoiceFlow.Step(listening), VoiceFlow.reduce(listening, VoiceEvent.BargeIn))
    }

    @Test fun aBargeInDuringAnyLineCutsIt() {
        val waiting = run(inThread(), VoiceEvent.Open, VoiceEvent.Heard("faz"), VoiceEvent.Sent(thread), VoiceEvent.GraceElapsed).state
        val started = VoiceFlow.reduce(waiting, VoiceEvent.Started).state
        assertEquals(VoicePhase.Speaking(VoiceLine.Started), started.phase)
        val cut = VoiceFlow.reduce(started, VoiceEvent.BargeIn)
        assertEquals(VoicePhase.Listening(speaking = true), cut.state.phase)
        assertTrue("still waiting for the agent", cut.state.waiting)
    }

    // voice.session: the end of speech shows at once

    @Test fun theEndOfSpeechSaysEnviandoAtOnce() {
        val talking = run(inThread(), VoiceEvent.Open, VoiceEvent.Partial("roda os testes")).state
        val ending = VoiceFlow.reduce(talking, VoiceEvent.Ending).state
        assertEquals(VoicePhase.Listening(heard = "roda os testes", ending = true), ending.phase)
        assertEquals(VoiceStatus.Ending, VoiceStatus.of(ending))
        // An answer that comes now waits: you are not free yet.
        val held = VoiceFlow.reduce(ending.copy(waiting = true), VoiceEvent.Finished(reply)).state
        assertEquals(listOf(reply), held.held)
        // The transcript sends it.
        val sent = VoiceFlow.reduce(ending, VoiceEvent.Heard("roda os testes"))
        assertEquals(VoicePhase.Sending("roda os testes", thread), sent.state.phase)
        // A blank transcript (nothing usable) listens again, not stuck on "Enviando…".
        val blank = VoiceFlow.reduce(ending, VoiceEvent.Heard(""))
        assertEquals(VoicePhase.Listening(), blank.state.phase)
        assertEquals(VoiceStatus.Listening, VoiceStatus.of(blank.state))
        // Muting does not drop it: the transcript is on its way and still sent.
        val muted = VoiceFlow.reduce(ending, VoiceEvent.Mute).state
        assertEquals(ending.phase, muted.phase)
        assertEquals(VoicePhase.Sending("roda os testes", thread), VoiceFlow.reduce(muted, VoiceEvent.Heard("roda os testes")).state.phase)
    }

    // voice.entry: the routed room has no agent of yours listening

    @Test fun routedToARoomWithNoAgentListeningCallsTheSendOff() {
        val routing = run(VoiceState(), VoiceEvent.Open, VoiceEvent.Heard("o push quebrou"))
        val routedStep = VoiceFlow.reduce(routing.state, VoiceEvent.Routed(routed))
        assertTrue("its presence is checked before the 3 s end", VoiceEffect.Presence(routed) in routedStep.effects)
        val counting = VoiceFlow.reduce(routedStep.state, VoiceEvent.Spoken(VoiceLine.Destination(routed.title))).state
        val off = VoiceFlow.reduce(counting, VoiceEvent.NotListening)
        assertEquals(VoicePhase.Speaking(VoiceLine.NoAgent(routed.title)), off.state.phase)
        assertTrue(VoiceEffect.Clear(VoiceTimer.Confirm) in off.effects)
        assertFalse(off.effects.any { it is VoiceEffect.Post })
        assertTrue(VoiceFlow.reduce(off.state, VoiceEvent.ConfirmElapsed).effects.none { it is VoiceEffect.Post })
    }
}
