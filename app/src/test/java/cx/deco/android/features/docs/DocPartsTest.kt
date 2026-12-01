package cx.deco.android.features.docs

import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Decision
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class DocPartsTest {
    @Test fun splitsMermaidCardsAndAppsOutOfTheMarkdown() {
        val doc = """
            # Plano

            O que entrega.

            ```mermaid
            graph TD; A-->B
            ```

            ```card
            {"root":"c","elements":{"c":{"type":"Card","props":{"title":"Placar"}}}}
            ```

            [[app:room/placar|g]]
            [[app:a1b2c3d4e5f6/weather]]
        """.trimIndent()
        val parts = DocParts.parse(doc)
        assertEquals(DocPart.Markdown("# Plano\n\nO que entrega.\n"), parts[0])
        assertEquals(DocPart.Mermaid("graph TD; A-->B"), parts[1])
        assertTrue((parts[2] as DocPart.Card).json.contains("Placar"))
        assertEquals(DocPart.App("room", "placar", AppSize.G), parts[3])
        assertTrue((parts[3] as DocPart.App).isRoomApp)
        assertEquals(DocPart.App("a1b2c3d4e5f6", "weather", AppSize.M), parts[4])
        assertEquals(5, parts.size)
    }

    @Test fun aMarkerInsideCodeOrProseStaysText() {
        val doc = "```\n[[app:room/x]]\n```\nveja [[app:room/x]] aqui"
        assertEquals(listOf(DocPart.Markdown(doc)), DocParts.parse(doc))
        // An unclosed mermaid fence is just text.
        assertEquals(listOf(DocPart.Markdown("```mermaid\ngraph")), DocParts.parse("```mermaid\ngraph"))
    }

    @Test fun inAThreadTheTarefasChecklistIsTheLiveList() {
        val doc = "# T\n\n## Tarefas\n\n- [ ] um\n- [x] dois\nnota\n\n## Depois\n\n- [ ] não é tarefa"
        val parts = DocParts.parse(doc, liveTasks = true)
        assertEquals(DocPart.Markdown("# T\n\n## Tarefas"), parts[0])
        assertEquals(DocPart.Tasks, parts[1])
        val rest = (parts[2] as DocPart.Markdown).text
        assertFalse(rest.contains("um"))
        assertTrue(rest.contains("nota"))
        assertTrue(rest.contains("- [ ] não é tarefa"))
        // Without a thread (the room's doc) the checklist is plain Markdown.
        assertEquals(listOf(DocPart.Markdown(doc)), DocParts.parse(doc, liveTasks = false))
        assertTrue(DocParts.hasTasksSection(doc))
        assertFalse(DocParts.hasTasksSection("# T"))
    }

    @Test fun markdownBlocks() {
        val blocks = DocMarkdown.parse("# Título\n\ntexto\ncontinua\n\n- [x] feito\n  - sub\n1. um\n> citação\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n---\n```kt\nval x\n```")
        assertEquals(MdBlock.Heading(1, "Título"), blocks[0])
        assertEquals(MdBlock.Paragraph("texto\ncontinua"), blocks[1])
        assertEquals(MdBlock.Item("feito", 0, checked = true), blocks[2])
        assertEquals(MdBlock.Item("sub", 1), blocks[3])
        assertEquals(MdBlock.Item("um", 0, number = "1"), blocks[4])
        assertEquals(MdBlock.Quote("citação"), blocks[5])
        assertEquals(MdBlock.Table(listOf("a", "b"), listOf(listOf("1", "2"))), blocks[6])
        assertEquals(MdBlock.Rule, blocks[7])
        assertEquals(MdBlock.Code("val x", "kt"), blocks[8])
    }

    @Test fun inlineRuns() {
        val spans = DocMarkdown.inline("a **b** *c* `d` ~~e~~ [f](https://x.y) https://z.w.")
        assertTrue(spans.any { it.text == "b" && it.bold })
        assertTrue(spans.any { it.text == "c" && it.italic })
        assertTrue(spans.any { it.text == "d" && it.code })
        assertTrue(spans.any { it.text == "e" && it.strike })
        assertTrue(spans.any { it.text == "f" && it.url == "https://x.y" })
        assertTrue(spans.any { it.text == "https://z.w" && it.url == "https://z.w" })
        // snake_case words aren't italic; a lone * is text.
        assertEquals("um_nome_aqui 2 * 3", DocMarkdown.inline("um_nome_aqui 2 * 3").joinToString("") { it.text })
        assertTrue(DocMarkdown.inline("um_nome_aqui").none { it.italic })
    }

    @Test fun cardsParseReadOnly() {
        val spec = DocCardSpec.parse("""{"root":"c","elements":{"c":{"type":"Card","props":{"title":"Placar"},"children":["t"]},"t":{"type":"Table","props":{"columns":[{"header":"Nome","field":"n"}],"rows":[{"n":"Ana"}]}}}}""")!!
        assertEquals("Placar", spec.elements["c"]!!.text("title"))
        assertEquals(listOf("t"), spec.elements["c"]!!.children)
        assertEquals(listOf("Nome") to listOf(listOf("Ana")), DocCardSpec.tableRows(spec.elements["t"]!!.props))
        assertNull(DocCardSpec.parse("{nope"))
        assertNull(DocCardSpec.parse("""{"root":"x","elements":{}}"""))
    }

    @Test fun mermaidIsEscapedAndRoomAppsAreTheNewestFile() {
        val html = DocHtml.mermaid("A-->B<script>", dark = true)
        assertTrue(html.contains("A--&gt;B&lt;script&gt;"))
        assertTrue(html.contains("theme:'dark'"))
        val files = listOf(Attachment("f1", "apps/placar.html", ts = 1.0), Attachment("f2", "apps/placar.html", ts = 2.0), Attachment("f3", "outro.html"))
        assertEquals("f2", DocHtml.roomAppFile(files, "placar")!!.id)
        assertNull(DocHtml.roomAppFile(files, "nada"))
    }

    @Test fun commandsHaveTheServersShape() {
        val task = Epic.Task("t1", "Velho", owner = "ana@x", due = "sexta")
        assertEquals("doc", DocCommands.save("", "x").method)
        assertNull(DocCommands.save("", "x").params["epic"])
        assertEquals("e1", DocCommands.save("e1", "x").params["epic"]!!.jsonPrimitive.content)
        assertNull(DocCommands.addTask("e1", "   "))
        assertEquals("nova", DocCommands.addTask("e1", " nova ")!!.params["title"]!!.jsonPrimitive.content)

        assertEquals(emptyList<Command>(), DocCommands.editTask(task, "Velho", "ana@x", "sexta"))
        val rename = DocCommands.editTask(task, "Novo", "ana@x", "sexta").single()
        assertEquals("task.rename", rename.method)
        // Only what changed goes in the assign; no owner is "" (the web's "sem dono").
        val assign = DocCommands.editTask(task, "Velho", null, "sexta").single()
        assertEquals("task.assign", assign.method)
        assertEquals("", assign.params["owner"]!!.jsonPrimitive.content)
        assertNull(assign.params["due"])
        val both = DocCommands.editTask(task, "Novo", "ana@x", "")
        assertEquals(listOf("task.rename", "task.assign"), both.map { it.method })
        assertEquals("", both[1].params["due"]!!.jsonPrimitive.content)

        assertEquals("true", DocCommands.enableReminder(cx.deco.android.core.chat.Reminder("r1"), true).params["on"]!!.jsonPrimitive.content)
        assertEquals("decision.del", DocCommands.deleteDecision(Decision(4)).method)
    }

    @Test fun rules() {
        assertEquals("", DocRules.docKey(MAIN_THREAD, roomDoc = false))
        assertEquals("e1", DocRules.docKey("e1", roomDoc = false))
        assertEquals("", DocRules.docKey("e1", roomDoc = true))
        assertEquals("bom-dia", DocRules.reminderName(" bom/dia.MD "))

        val zone = ZoneId.of("America/Sao_Paulo")
        val now = 1_764_600_000_000L // 2025-12-01 11:40 in São Paulo
        val day = 86_400_000.0
        val days = DocRules.byDay(listOf(Decision(1, ts = now - 2 * day), Decision(2, ts = now - 1000.0), Decision(3, ts = now - day)), now, zone, Locale.forLanguageTag("pt-BR"))
        assertEquals(listOf("Hoje", "Ontem"), days.take(2).map { it.first })
        assertEquals(listOf(2L, 3L, 1L), days.flatMap { it.second }.map { it.id })
    }
}
