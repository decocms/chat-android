package cx.deco.android.features.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** voice.readout: what the voice says for an agent's Markdown. */
class VoiceTextTest {
    private val words = VoiceText.Words(
        code = "(código, veja no app)",
        table = { "uma tabela com $it linhas" },
        options = { "Opções: $it." },
        or = "ou",
        done = "Claude terminou.",
        blocked = { "Claude está esperando você no terminal: $it" },
    )

    @Test fun codeBlocksAndLongInlineCodeAreNotRead() {
        val md = "Mudei o parser.\n\n```kotlin\nfun main() {\n  println(\"x\")\n}\n```\n\nRode `make test` e depois `./gradlew :app:testDebugUnitTest --tests cx.deco`."
        assertEquals(
            "Mudei o parser. (código, veja no app) Rode make test e depois (código, veja no app).",
            VoiceText.readout(md, words),
        )
    }

    @Test fun linksBecomeTheirDomain() {
        val md = "PR aberto: [#71](https://github.com/decocms/chat-android/pull/71), veja https://www.deco.cx/blog?x=1 e [https://play.google.com/console](https://play.google.com/console)"
        assertEquals("PR aberto: #71, veja deco.cx e play.google.com.", VoiceText.readout(md, words))
    }

    @Test fun marksHeadingsListsAndTablesAreSpokenPlainly() {
        val md = """
            ## Resultado
            - **build** ok
            - lint ~~falhou~~ passou
            > nota

            | teste | status |
            |---|---|
            | a | ok |
            | b | ok |
            ---
            Fim!
        """.trimIndent()
        assertEquals("Resultado. build ok. lint falhou passou. nota. uma tabela com 2 linhas. Fim!", VoiceText.readout(md, words))
    }

    @Test fun theSummaryIsCutAtASentenceNear300() {
        val sentence = "Esta frase tem mais ou menos sessenta caracteres no total. "
        val text = sentence.repeat(10).trim()
        val summary = VoiceText.summary(text)
        assertTrue(summary.length <= 300)
        assertTrue(summary.endsWith("total."))
        assertEquals(5, Regex("total\\.").findAll(summary).count())
        // One long sentence: cut at a word, with an ellipsis.
        val long = "palavra ".repeat(80).trim()
        val cut = VoiceText.summary(long)
        assertTrue(cut.endsWith("…"))
        assertTrue(cut.length <= 301)
        assertFalse(cut.contains("palavra palavr…"))
    }

    @Test fun aReplyHasTheSummaryAndTheOptions() {
        val r = VoiceText.reply("Qual caminho?", speech = null, options = listOf("merge", "rebase", "esperar"), words = words)
        assertEquals("Qual caminho? Opções: merge, rebase ou esperar.", r.summary)
        assertEquals(r.summary, r.full)
        assertFalse(r.more)
    }

    @Test fun theServersSpeechWinsForTheSummary() {
        val long = "Detalhe longo. ".repeat(40)
        val r = VoiceText.reply(long, speech = "Tudo certo, PR aberto.", options = emptyList(), words = words)
        assertEquals("Tudo certo, PR aberto.", r.summary)
        assertTrue(r.more)
        assertTrue(r.full.startsWith("Detalhe longo."))
    }

    @Test fun blockedSaysTheNote() {
        assertEquals("Claude está esperando você no terminal: permitir git push?", VoiceText.blocked("permitir git push?", words).summary)
        assertEquals("Claude está esperando você no terminal", VoiceText.blocked(null, words).summary)
    }

    @Test fun shortYesAndNo() {
        assertTrue(VoiceText.isYes("Sim"))
        assertTrue(VoiceText.isYes("quero sim"))
        assertTrue(VoiceText.isYes("yes please"))
        assertFalse(VoiceText.isYes("não quero"))
        assertTrue(VoiceText.isNo("não quero"))
        assertTrue(VoiceText.isNo("Não, obrigado."))
        // Longer is a new message, even with "sim" in it.
        assertFalse(VoiceText.isYes("sim mas antes roda os testes de novo"))
        assertFalse(VoiceText.isNo("não, roda os testes de novo agora"))
    }

    @Test fun cancelWordsAndTheGreetingsPartOfTheDay() {
        assertTrue(VoiceText.isCancel("cancela"))
        assertTrue(VoiceText.isCancel("Não, espera"))
        assertTrue(VoiceText.isCancel("stop"))
        assertFalse(VoiceText.isCancel("cancela a reunião de amanhã com o time de produto"))
        assertFalse(VoiceText.isCancel("manda"))
        assertEquals(VoiceText.Daypart.Morning, VoiceText.daypart(8))
        assertEquals(VoiceText.Daypart.Afternoon, VoiceText.daypart(15))
        assertEquals(VoiceText.Daypart.Evening, VoiceText.daypart(21))
        assertEquals(VoiceText.Daypart.Evening, VoiceText.daypart(2))
    }
}
