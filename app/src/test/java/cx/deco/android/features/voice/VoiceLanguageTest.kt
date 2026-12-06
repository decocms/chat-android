package cx.deco.android.features.voice

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** voice.readout in pt-BR (the language of each line, the phone's best voice) and voice.entry's gate. */
class VoiceLanguageTest {
    // The language of a line

    @Test fun portugueseRepliesAreReadInPortuguese() {
        assertEquals(VoiceLanguage.PtBr, VoiceText.language("Pronto: os testes passaram e o PR está aberto."))
        assertEquals(VoiceLanguage.PtBr, VoiceText.language("Fiz o deploy do worker, mas a build do Android falhou no lint."))
        assertEquals("even in an English session", VoiceLanguage.PtBr, VoiceText.language("Não consegui rodar isso agora.", VoiceLanguage.En))
    }

    @Test fun englishRepliesAreReadInEnglish() {
        assertEquals(VoiceLanguage.En, VoiceText.language("Done: the tests pass and the PR is open for review."))
        assertEquals(VoiceLanguage.En, VoiceText.language("I fixed the build, it was the lint check that failed on CI."))
    }

    @Test fun tooLittleToTellKeepsTheSessionsLanguage() {
        assertEquals(VoiceLanguage.PtBr, VoiceText.language("PR #68"))
        assertEquals(VoiceLanguage.PtBr, VoiceText.language("Deploy ok."))
        assertEquals(VoiceLanguage.En, VoiceText.language("Deploy ok.", VoiceLanguage.En))
        // Portuguese with English tech words is Portuguese.
        assertEquals(VoiceLanguage.PtBr, VoiceText.language("O build do app passou, o lint e os testes também."))
    }

    @Test fun portugueseIsTheDefaultLanguage() {
        assertEquals(VoiceLanguage.PtBr, VoiceSettings().language)
        assertEquals(VoiceLanguage.PtBr, VoiceLanguage.of(null))
        assertEquals(VoiceLanguage.En, VoiceLanguage.of("en-US"))
        assertEquals("pt", VoiceLanguage.PtBr.whisper)
        assertEquals("BR", VoiceLanguage.PtBr.locale.country)
        assertEquals("pt", VoiceLanguage.PtBr.locale.language)
    }

    // The voice that reads it

    private fun voice(name: String, lang: String, country: String, quality: Int = 300, latency: Int = 300, network: Boolean = false, installed: Boolean = true) =
        VoiceVoices.Candidate(name, lang, country, quality, latency, network, installed)

    private val phone = listOf(
        voice("en-us-x-iol-local", "en", "US", quality = 400),
        voice("pt-pt-x-jfb-local", "pt", "PT", quality = 500),
        voice("pt-br-x-afs-network", "pt", "BR", quality = 500, latency = 400, network = true),
        voice("pt-br-x-ptd-local", "pt", "BR", quality = 400, latency = 200),
        voice("pt-br-x-pte-local", "pt", "BR", quality = 400, latency = 300),
        voice("pt-br-x-new-local", "pt", "BR", quality = 500, installed = false),
    )

    @Test fun thePortugueseVoiceIsBrazilianInstalledAndTheBest() {
        assertEquals("online: the very high quality network voice", "pt-br-x-afs-network", VoiceVoices.best(phone, VoiceLanguage.PtBr, online = true)?.name)
        assertEquals("offline: the local one, lowest latency", "pt-br-x-ptd-local", VoiceVoices.best(phone, VoiceLanguage.PtBr, online = false)?.name)
        assertEquals("en-us-x-iol-local", VoiceVoices.best(phone, VoiceLanguage.En, online = true)?.name)
        assertTrue(VoiceVoices.hasOwn(phone, VoiceLanguage.PtBr))
    }

    @Test fun threeLetterCodesCountToo() {
        val engine = listOf(voice("por-bra", "por", "BRA"), voice("eng-usa", "eng", "USA"))
        assertEquals("por-bra", VoiceVoices.best(engine, VoiceLanguage.PtBr, online = false)?.name)
        assertEquals("eng-usa", VoiceVoices.best(engine, VoiceLanguage.En, online = false)?.name)
    }

    @Test fun withoutABrazilianVoiceItSaysSo() {
        val noBr = listOf(voice("en-us", "en", "US"), voice("pt-pt", "pt", "PT"), voice("pt-br-x", "pt", "BR", installed = false))
        assertFalse(VoiceVoices.hasOwn(noBr, VoiceLanguage.PtBr))
        assertEquals("Portuguese from Portugal beats an English voice", "pt-pt", VoiceVoices.best(noBr, VoiceLanguage.PtBr, online = true)?.name)
        assertNull(VoiceVoices.best(listOf(voice("en-us", "en", "US")), VoiceLanguage.PtBr, online = true))
    }

    // voice.entry: is an agent of yours listening here?

    private val me = "dex@x"

    @Test fun aListeningAgentOfYoursOpensTheVoice() {
        val agents = AgentsRoom(claudeOn = true, agents = listOf(RoomAgent(email = me, listening = true)))
        assertEquals(VoiceGate.Ready, VoiceGate.of(agents, RoomState(me = me), me))
        val roomAgent = AgentsRoom(mine = listOf(RoomAgentRow(id = "a_1", on = true, listening = true)))
        assertEquals(VoiceGate.Ready, VoiceGate.of(roomAgent, RoomState(me = me), me))
    }

    @Test fun someoneElsesAgentIsNotYours() {
        val agents = AgentsRoom(claudeOn = false, agents = listOf(RoomAgent(email = "ana@x", listening = true)))
        assertEquals(VoiceGate.NoAgent, VoiceGate.of(agents, RoomState(me = me), me))
        assertEquals("before the room's socket says who you are", VoiceGate.NoAgent, VoiceGate.of(agents, RoomState(), me))
    }

    @Test fun anAgentThatIsOffOrNotListeningExplainsWhy() {
        val off = AgentsRoom(claudeOn = false, mine = listOf(RoomAgentRow(id = "a_1", on = false, listening = false)))
        assertEquals(VoiceGate.Off, VoiceGate.of(off, RoomState(me = me), me))
        val late = AgentsRoom(claudeOn = true, agents = listOf(RoomAgent(email = me, listening = false)))
        assertEquals(VoiceGate.NotListening, VoiceGate.of(late, RoomState(me = me), me))
    }

    @Test fun anAgentWorkingOnYourMessageCountsAsListening() {
        val now = 1_800_000_000_000L
        val late = AgentsRoom(claudeOn = true, agents = listOf(RoomAgent(email = me, listening = false)))
        val working = RoomState(me = me, acks = listOf(Ack(msgId = 1, email = me, status = "doing", ts = (now - 60_000).toDouble())))
        assertEquals(VoiceGate.Ready, VoiceGate.of(late, working, me, now))
        val stale = RoomState(me = me, acks = listOf(Ack(msgId = 1, email = me, status = "doing", ts = (now - 3_600_000).toDouble())))
        assertEquals(VoiceGate.NotListening, VoiceGate.of(late, stale, me, now))
    }
}
