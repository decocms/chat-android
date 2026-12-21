package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.quotePreview
import org.junit.Assert.assertEquals
import org.junit.Test

/** A reply's quote line (web Message.svelte): whose face it shows and how a quoted card reads. */
class QuoteLineTest {
    @Test
    fun anAgentsLineIsQuotedByItsAgentNotItsPerson() {
        val agent = Message(id = 1, author = "pamela@x", text = "oi", kind = "agent", via = "claude", agentName = "claude")
        assertEquals(QuoteFace.Agent, QuoteFace.of(agent))
        assertEquals(QuoteFace.Person, QuoteFace.of(Message(id = 2, author = "pamela@x", text = "oi")))
        val bot = Message(id = 3, author = "bot-1@channel.invalid", text = "oi", kind = "agent", agentKind = "channel")
        assertEquals("a bot keeps its own face", QuoteFace.Person, QuoteFace.of(bot))
    }

    @Test
    fun aQuotedCardFenceReadsAsItsTitle() {
        val fenced = "```card\n{\"type\":\"Card\",\"title\":\"🚀 b82c8a2 · Inbox sem banner\",\"children\":[]}\n```"
        assertEquals("🚀 b82c8a2 · Inbox sem banner", quotePreview(fenced))
        val spec = "```card\n{\"root\":\"c\",\"elements\":{\"c\":{\"type\":\"Card\",\"props\":{\"title\":\"Deploy\"}}}}\n```\nfeito"
        assertEquals("the root's title, then the text after the fence", "Deploy feito", quotePreview(spec))
        assertEquals("unclosed fence", "Oi", quotePreview("```card {\"title\":\"Oi\"}"))
    }

    @Test
    fun anythingElseIsThePlainPreview() {
        assertEquals("oi **você**".replace("**", ""), quotePreview("oi **você**"))
        assertEquals("not JSON: as before", "card", quotePreview("```card\nnope\n```"))
        assertEquals("no title: as before", "card", quotePreview("```card\n{\"type\":\"Card\"}\n```"))
        assertEquals("another language", "kotlin", quotePreview("```kotlin\nval x = 1\n```"))
    }
}
