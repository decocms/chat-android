package cx.deco.android.features.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    @Test fun blocks() {
        val blocks = MarkdownBlock.parse(
            """
            # Plano
            Primeira linha
            segunda linha

            - login com escopo `person`
            2. salas
            > citado
            ```
            make loop
              indent
            ```
            | a | b |
            |---|:-:|
            | 1 | 2 |
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                MarkdownBlock.Heading("Plano", 1),
                MarkdownBlock.Paragraph("Primeira linha\nsegunda linha"),
                MarkdownBlock.Bullet("login com escopo `person`", "•"),
                MarkdownBlock.Bullet("salas", "2."),
                MarkdownBlock.Quote("citado"),
                MarkdownBlock.Code("make loop\n  indent"),
                MarkdownBlock.Table(listOf("a", "b"), listOf(listOf("1", "2"))),
            ),
            blocks,
        )
    }

    @Test fun anUnclosedFenceKeepsItsLines() {
        assertEquals(listOf(MarkdownBlock.Paragraph("oi"), MarkdownBlock.Code("x")), MarkdownBlock.parse("oi\n```\nx"))
    }

    @Test fun inlineMarks() {
        val spans = InlineMarkdown.parse("faz mais **simétrico** e *rápido*, `code` ~~não~~ snake_case_name")
        assertEquals(
            listOf(
                InlineSpan("faz mais "),
                InlineSpan("simétrico", bold = true),
                InlineSpan(" e "),
                InlineSpan("rápido", italic = true),
                InlineSpan(", "),
                InlineSpan("code", code = true),
                InlineSpan(" "),
                InlineSpan("não", strike = true),
                InlineSpan(" snake_case_name"),
            ),
            spans,
        )
    }

    @Test fun aLoneStarIsText() {
        assertEquals(listOf(InlineSpan("2 * 3 = 6 e 5*")), InlineMarkdown.parse("2 * 3 = 6 e 5*"))
    }

    @Test fun boldInsideItalicAndItalicInsideBold() {
        assertEquals(
            listOf(InlineSpan("a "), InlineSpan("b ", bold = true), InlineSpan("c", bold = true, italic = true)),
            InlineMarkdown.parse("a **b *c***").filter { it.text.isNotEmpty() }.let { it },
        )
    }

    @Test fun linksBareUrlsAndChips() {
        val context = RichContext(threads = mapOf("e1" to "Login"), rooms = mapOf("r1" to "Android"), files = mapOf("f9" to "briefing.pdf"))
        val spans = InlineMarkdown.parse(
            "veja [o PR](https://github.com/decocms/chat-ios/pull/3) e https://example.com/a. " +
                "https://chat.decocms.com/b/r1?t=e1 https://chat.decocms.com/b/r1 https://chat.decocms.com/b/r1#m42 " +
                "https://chat.decocms.com/api/books/r1/files/f9 https://chat.decocms.com/b/dm123",
            context,
        )
        val links = spans.filter { it.link != null }
        assertEquals(Chip.GitHub("decocms/chat-ios #3"), links[0].chip)
        assertEquals("o PR", links[0].text)
        assertEquals("https://example.com/a", links[1].link)
        assertNull(links[1].chip)
        assertEquals(Chip.Thread("Login"), links[2].chip)
        assertEquals(Chip.Room("Android"), links[3].chip)
        assertEquals(Chip.Message, links[4].chip)
        assertEquals(Chip.File("briefing.pdf"), links[5].chip)
        assertEquals(Chip.Dm, links[6].chip)
    }

    @Test fun githubChipKinds() {
        val c = RichContext()
        assertEquals(Chip.GitHub("o/r"), InlineMarkdown.chip("https://github.com/o/r", c))
        assertEquals(Chip.GitHub("o/r@abcdef1"), InlineMarkdown.chip("https://github.com/o/r/commit/abcdef1234", c))
        assertEquals(Chip.GitHub("o/r #7"), InlineMarkdown.chip("https://github.com/o/r/issues/7", c))
        assertNull(InlineMarkdown.chip("https://github.com/o/r/tree/main", c))
    }

    @Test fun mentionsLightUpYours() {
        val spans = InlineMarkdown.parse("oi @gui e @dex, mail a@b.com", RichContext(me = setOf("dex")))
        val mentions = spans.filter { it.mention }
        assertEquals(listOf("@gui", "@dex"), mentions.map { it.text })
        assertEquals(listOf(false, true), mentions.map { it.mine })
    }

    /** decocms/chat#1404: @room, @sala and @todos call everyone and draw purple, like your own mention. */
    @Test fun roomTagsAreRoomMentions() {
        val spans = InlineMarkdown.parse("@room oi, @Sala e @todos; @gui e @roomie", RichContext(me = setOf("dex")))
        val mentions = spans.filter { it.mention }
        assertEquals(listOf("@room", "@Sala", "@todos", "@gui", "@roomie"), mentions.map { it.text })
        assertEquals(listOf(true, true, true, false, false), mentions.map { it.room })
        assertEquals(listOf(false, false, false, false, false), mentions.map { it.mine })
    }

    @Test fun noMentionsOrLinksInsideCode() {
        val spans = InlineMarkdown.parse("`@gui https://x.com`")
        assertEquals(listOf(InlineSpan("@gui https://x.com", code = true)), spans)
    }

    @Test fun chatLinks() {
        assertEquals(ChatLink("r1", "e1", 42), ChatLink.parse("https://chat.decocms.com/b/r1?t=e1#m42"))
        assertEquals(ChatLink("r1", "e2"), ChatLink.parse("https://chat.decocms.com/b/r1#ee2"))
        assertEquals(ChatLink("r1", file = "f1"), ChatLink.parse("https://chat.decocms.com/b/r1#ff1"))
        assertNull(ChatLink.parse("https://example.com/b/r1"))
        assertEquals(ChatLink("r1"), ChatLink.parse("http://localhost:8787/b/r1", setOf("localhost")))
    }

    @Test fun jumboEmoji() {
        assertTrue(MarkdownBlock.isJumbo("🎉"))
        assertTrue(MarkdownBlock.isJumbo("👍🏽 ❤️ 🇧🇷"))
        assertTrue(MarkdownBlock.isJumbo("👨‍👩‍👧"))
        assertFalse(MarkdownBlock.isJumbo("🎉🎉🎉🎉"))
        assertFalse(MarkdownBlock.isJumbo("ok 🎉"))
        assertFalse(MarkdownBlock.isJumbo(""))
        // room-shell.phone-layout: one emoji is drawn at 31, two or three at 24.
        assertEquals(1, MarkdownBlock.jumboCount("🎉"))
        assertEquals(1, MarkdownBlock.jumboCount("👨‍👩‍👧"))
        assertEquals(3, MarkdownBlock.jumboCount("👍🏽 ❤️ 🇧🇷"))
        assertEquals(0, MarkdownBlock.jumboCount("🎉🎉🎉🎉"))
    }
}
