package cx.deco.android.features.voice

import cx.deco.android.features.voice.VoiceCheck.Drop
import cx.deco.android.features.voice.VoiceCheck.Utterance
import cx.deco.android.features.voice.VoiceCheck.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * voice.transcript: what a finished utterance may post as you. The two garbage messages Whisper posted as Dex right
 * after a reply was read aloud on the speaker, each refused by every rule that applies to it, and real pt-BR prompts
 * that must still go out.
 */
class VoiceCheckTest {
    /** Posted as Dex: Whisper repeating its prompt (the thread's "Sala · Thread" title and the rooms' names). */
    private val regurgitated = "Dex, Dex, Guilherme · Dié · Dex, Guilherme ·"

    /** Posted as Dex: a name salad made up on the echo canceller's residue. */
    private val salad = "Adela Rênis es, deco Service Show & Bangladesh Camcari do site em Pulsando Glückrez Apa Sunacin si tanto na época certa ali."

    /** The old prompt: "<room> · <thread>" and "deco.chat" + up to 30 room titles. */
    private val oldPrompt = "Dex, Guilherme · Dié, deco.chat, Dex, Guilherme, chat-ux, Android, deco Service Show, Bangladesh, site, " +
        (1..24).joinToString(", ") { "Sala $it" }

    /** The new prompt for the same thread: its title's parts and a few names. */
    private val hint = VoiceCheck.hint("Dex, Guilherme · Dié", listOf("Dex", "Guilherme", "Gimenes"))

    private val readout = "Pronto: a tela de voz está no PR, com os testes da máquina de estados passando. Quer ouvir tudo?"
    private val reply = "Recebi sua mensagem dentro da thread por voz, tudo certo por aqui."

    private val positives = listOf(
        "Testando aqui a mensagem dentro dessa thread por voz.",
        "Roda os testes e abre o PR.",
        "Pede pro Guilherme e pro Dex revisarem o PR do Gimenes.",
        "Manda pro Android o log do crash de ontem.",
        "Qual é o status do deploy do chat?",
        "Sim.",
        "Não, valeu.",
        "Ok, pode seguir.",
    )

    private fun decide(u: Utterance, said: List<String> = listOf(readout)) = VoiceCheck.decide(u, hint, said)

    // 1. The prompt

    @Test fun thePromptIsTheTitleInPlainWordsAndAFewNamesNeverTheRoomList() {
        assertEquals("Dex, Guilherme, Dié, Gimenes", hint)
        assertFalse(hint.contains('·'))
        assertEquals("claude, Android, Voz", VoiceCheck.hint("@claude · Android · Voz"))
        val many = VoiceCheck.hint("Sala · Thread", (1..30).map { "Pessoa $it" })
        assertEquals("at most 5 names", 2 + VoiceCheck.MAX_NAMES, many.split(", ").size)
        assertTrue(oldPrompt.length > hint.length * 5)
    }

    // 2. Whisper repeating its prompt

    @Test fun theTitlesDotIsNeverYours() {
        assertTrue(VoiceCheck.hallucinated(regurgitated, hint))
        assertTrue("even with no prompt at all", VoiceCheck.hallucinated(regurgitated, ""))
        assertEquals(Verdict("", Drop.Hallucination), decide(Utterance("", regurgitated, voicedMs = 2_000)))
    }

    @Test fun mostlyThePromptsWordsIsRefused() {
        val plain = regurgitated.replace(" ·", ",")
        assertTrue("5 of 6 words are the prompt's", VoiceCheck.hallucinated(plain, hint))
        assertTrue("the old prompt, too", VoiceCheck.hallucinated(plain, oldPrompt))
        assertTrue(VoiceCheck.hallucinated("Dié, Gimenes.", hint))
    }

    @Test fun onlyNamesIsRefused() {
        val plain = regurgitated.replace(" ·", ",")
        assertTrue(VoiceCheck.onlyNames(plain, ""))
        assertTrue(VoiceCheck.hallucinated(plain, ""))
        assertFalse("a real word first", VoiceCheck.onlyNames("Sim, Dex.", ""))
        assertFalse(VoiceCheck.onlyNames("Sim.", hint))
    }

    @Test fun aNameSaladNobodyElseHeardIsRefused() {
        assertTrue(VoiceCheck.salad(salad, hint))
        assertTrue(VoiceCheck.salad(salad, oldPrompt))
        // Plenty of voice, but the recognizer heard nothing: not posted.
        assertEquals(Verdict("", Drop.Hallucination), decide(Utterance("", salad, voicedMs = 3_000)))
    }

    @Test fun refusedWhisperFallsBackToTheRecognizersRealWords() {
        assertEquals(Verdict("acho que está bom assim"), decide(Utterance("acho que está bom assim", salad, voicedMs = 2_000)))
        assertEquals(Verdict("manda o relatório"), decide(Utterance("manda o relatório", regurgitated, voicedMs = 2_000)))
        // The recognizer's own words are names only: nothing goes.
        assertEquals(Verdict("", Drop.Hallucination), decide(Utterance("Dex Guilherme", regurgitated, voicedMs = 2_000)))
    }

    // 3. Whisper needs your voice

    @Test fun nothingFromTheRecognizerAndLittleVoiceIsRefused() {
        assertEquals(Verdict("", Drop.NoSpeech), decide(Utterance("", salad, voicedMs = 120)))
        assertEquals(Verdict("", Drop.Hallucination), decide(Utterance("", regurgitated, voicedMs = 120)))
        val real = "Testando aqui a mensagem dentro dessa thread por voz."
        assertEquals(Verdict("", Drop.NoSpeech), decide(Utterance("", real, voicedMs = VoiceCheck.MIN_VOICED_MS - 20)))
        assertEquals("enough voice: Whisper alone is fine", Verdict(real), decide(Utterance("", real, voicedMs = 1_800)))
        assertEquals("not measured (an older phone): the text rules only", Verdict(real), decide(Utterance("", real, voicedMs = null)))
        assertFalse(VoiceCheck.worthWhisper("", 120, bargeIn = false))
        assertTrue(VoiceCheck.worthWhisper("testando", 120, bargeIn = false))
    }

    @Test fun aBargeInNeedsYourVoiceAfterThePreRoll() {
        assertEquals(Verdict("", Drop.NoSpeechAfterBargeIn), decide(Utterance("", salad, voicedMs = 100, bargeIn = true)))
        assertEquals(Verdict("", Drop.NoSpeechAfterBargeIn), decide(Utterance("Dex Guilherme", regurgitated, voicedMs = 0, bargeIn = true)))
        assertEquals(
            "the recognizer heard the pre-roll's echo: still nothing of yours",
            Verdict("", Drop.NoSpeechAfterBargeIn), decide(Utterance("a tela de voz", null, voicedMs = 200, bargeIn = true)),
        )
        val real = "Espera, roda o lint também."
        assertEquals(Verdict(real), decide(Utterance("espera roda o lint também", real, voicedMs = 1_400, bargeIn = true)))
        assertFalse(VoiceCheck.worthWhisper("a tela", 100, bargeIn = true))
    }

    // 4. The voice's own words

    @Test fun whatWasJustReadAloudIsNotYours() {
        assertEquals(Verdict("", Drop.Echo), decide(Utterance("", "A tela de voz está no PR, com os testes.", voicedMs = 2_000)))
        assertEquals("garbled", Verdict("", Drop.Echo), decide(Utterance("", "tela de voz está no pé com os testes da máquina", voicedMs = 2_000)))
        assertEquals("the recognizer's echo too", Verdict("", Drop.Echo), decide(Utterance("quer ouvir tudo", null, voicedMs = 900)))
        assertEquals("one word of it", Verdict("", Drop.Echo), decide(Utterance("passando", null, voicedMs = 600)))
        assertTrue(VoiceCheck.echo(regurgitated.replace("·", ""), listOf("Dex, Dex, Guilherme, Dié, Dex, Guilherme")))
        // Long gone: not an echo any more (the model keeps only the last ~30 s).
        assertEquals(Verdict("A tela de voz está no PR."), decide(Utterance("", "A tela de voz está no PR.", voicedMs = 2_000), said = emptyList()))
    }

    @Test fun anAnswerThatReusesTheRepliesWordsIsYours() {
        val mine = "Testando aqui a mensagem dentro dessa thread por voz."
        assertFalse(VoiceCheck.echo(mine, listOf(reply)))
        assertEquals(Verdict(mine), decide(Utterance("testando aqui a mensagem dentro dessa thread por voz", mine, voicedMs = 2_500), said = listOf(reply)))
        // Short answers are never an echo, even when the reply said them.
        assertFalse(VoiceCheck.echo("Sim.", listOf("Sim, fiz o deploy.")))
        assertFalse(VoiceCheck.echo("Não.", listOf("Não consegui rodar os testes.")))
    }

    // Real prompts go out

    @Test fun realPromptsInPortugueseStillGoOut() {
        for (text in positives) {
            assertEquals(text, Verdict(text), decide(Utterance(text.lowercase().trimEnd('.', '?'), text, voicedMs = 1_500), said = listOf(readout, reply)))
            assertEquals("Whisper alone: $text", Verdict(text), decide(Utterance("", text, voicedMs = 1_500), said = listOf(readout, reply)))
            assertEquals("the recognizer alone: $text", Verdict(text), decide(Utterance(text, null, voicedMs = null), said = listOf(readout, reply)))
            assertFalse(text, VoiceCheck.hallucinated(text, hint))
            assertFalse(text, VoiceCheck.hallucinated(text, oldPrompt))
        }
        assertEquals("nothing heard: nothing, quietly", Verdict(""), decide(Utterance("", null, voicedMs = 0)))
    }

    // The loudness behind rule 3

    @Test fun rightAfterTheVoiceOnlyLouderThanItsEchoCounts() {
        val meter = SpeechMeter(echo = 2_000.0, tailMs = 1_000)
        repeat(50) { meter.feed(1_200.0, speech = true, ms = 20) } // the echo canceller's residue, 1 s
        assertEquals(0, meter.voicedMs)
        repeat(10) { meter.feed(1_200.0, speech = true, ms = 20) } // past the tail
        assertEquals(200, meter.voicedMs)
        repeat(10) { meter.feed(300.0, speech = false, ms = 20) }
        assertEquals("quiet frames never count", 200, meter.voicedMs)
        val loud = SpeechMeter(echo = 2_000.0)
        repeat(20) { loud.feed(6_000.0, speech = true, ms = 20) }
        assertEquals("you, over the echo", 400, loud.voicedMs)
    }
}
