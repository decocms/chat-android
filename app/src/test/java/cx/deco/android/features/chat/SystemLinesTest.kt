package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** chat.system-lines: the cases of web chat/model.ts foldMessages/systemSummary and composer/asks.ts askLines. */
class SystemLinesTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val me = "me@deco.cx"
    private val ana = "ana@deco.cx"
    private val t0 = 1_766_160_000_000.0 // 2025-12-19 13:00 -03

    private fun presence(id: Long, text: String, ts: Double = t0 + id * 60_000, replyTo: Long? = null) =
        Message(id, author = ana, text = text, tag = "presence", ts = ts, replyTo = replyTo, quiet = true)

    private fun reminder(id: Long, text: String = "⏰ **standup** · lembrete de Ana\n\nbody") =
        Message(id, author = "ai", text = text, tag = "reminder", ts = t0 + id * 60_000)

    private fun deploy(id: Long) = Message(
        id, author = ana, kind = "agent", ts = t0 + id * 60_000,
        card = """{"root":"r","elements":{"r":{"type":"Card","props":{"title":"🚀 No ar: chat"},"children":["b"]},"b":{"type":"LinkButton","props":{"label":"abrir","url":"https://chat.decocms.com"}}}}""",
    )

    private fun ask(id: Long, closed: String = "") = Message(
        id, author = me, kind = "agent", ts = t0 + id * 60_000,
        text = "❓ Seu Claude pergunta · **Deploy**\n\nqual?",
        choices = """{"options":["a","b"]$closed}""",
    )

    private fun text(id: Long, author: String = ana) = Message(id, author = author, text = "oi", ts = t0 + id * 60_000)

    private fun lines(items: List<TimelineItem>) = items.filterIsInstance<TimelineItem.Line>()

    @Test fun presenceParts() {
        assertEquals(SystemLines.Parts("Ana", SystemLines.Kind.Start), SystemLines.presenceParts("＠claude de Ana começou a ouvir."))
        assertEquals(SystemLines.Parts("Ana", SystemLines.Kind.Stop), SystemLines.presenceParts("Ana's ＠claude stopped listening."))
        assertEquals(SystemLines.Parts("Bia", SystemLines.Kind.Join), SystemLines.presenceParts("Bia entrou na sala."))
        assertEquals(SystemLines.Parts(null, SystemLines.Kind.Other), SystemLines.presenceParts("algo"))
    }

    @Test fun reminderAndDeployParts() {
        val r = SystemLines.reminderParts("⏰ **standup** · lembrete de Ana\n\nbody")
        assertEquals("standup", r.name)
        assertEquals("· lembrete de Ana", r.head)
        assertEquals("body", r.body)
        assertEquals(SystemLines.Parts("Ana", SystemLines.Kind.Reminder), SystemLines.parts(reminder(1)))
        val d = SystemLines.deploy(deploy(1))!!
        assertEquals("No ar: chat", d.title)
        assertEquals("https://chat.decocms.com", d.url)
        assertEquals(SystemLines.Kind.Deploy, SystemLines.parts(deploy(1)).kind)
    }

    @Test fun anyRunOfSystemLinesFoldsIntoOneRow() {
        val list = listOf(
            text(1),
            presence(2, "＠claude de Ana começou a ouvir."),
            reminder(3),
            deploy(4),
            presence(5, "Bia entrou na sala."),
            text(6),
        )
        val rows = lines(Timeline.build(list, me, zone))
        assertEquals(3, rows.size)
        assertEquals(listOf(2L, 3L, 4L, 5L), rows[1].system!!.map { it.id })
        assertEquals("m-2", rows[1].key)
        // The line after the run is not grouped with the one before it.
        assertFalse(rows[2].grouped)
        assertNull(rows[0].system)
    }

    @Test fun aMovedMessagesTraceStaysApart() {
        val list = listOf(presence(1, "Bia entrou na sala."), presence(2, "↪ movida", replyTo = 9), presence(3, "Caio entrou na sala."))
        val rows = lines(Timeline.build(list, me, zone))
        assertEquals(3, rows.size)
        assertNull(rows[1].system)
    }

    @Test fun aReminderWithAThreadIsARowOfOneThatNothingJoins() {
        val list = listOf(reminder(1), presence(2, "Bia entrou na sala."), presence(3, "Caio entrou na sala."))
        val rows = lines(Timeline.build(list, me, zone, started = setOf(1L)))
        assertEquals(listOf(listOf(1L), listOf(2L, 3L)), rows.map { r -> r.system!!.map { it.id } })
    }

    @Test fun aNewDayBreaksTheRun() {
        val list = listOf(presence(1, "Bia entrou na sala."), presence(2, "Caio entrou na sala.", ts = t0 + 86_400_000.0))
        assertEquals(2, lines(Timeline.build(list, me, zone)).size)
    }

    @Test fun anAnsweredAskFoldsAndItsAnswerLeavesTheBody() {
        val answer = Message(3, author = me, text = "a", replyTo = 2, ts = t0 + 3 * 60_000)
        val list = listOf(presence(1, "Bia entrou na sala."), ask(2), answer, presence(4, "Caio entrou na sala."))
        val rows = lines(Timeline.build(list, me, zone, now = t0 + 5 * 60_000))
        assertEquals(1, rows.size)
        assertEquals(listOf(1L, 2L, 4L), rows[0].system!!.map { it.id })
        val done = SystemLines.askDone(me, ask(2), SystemLines.replies(list), t0)!!
        assertEquals(SystemLines.AskDone.State.Answered, done.state)
        assertEquals("a", done.label)
    }

    @Test fun anAskWithItsOwnThreadStillHidesTheAnswer() {
        // web composer/asks.ts askAnswer: the answer its line says leaves the body, grouped or alone.
        val answer = Message(3, author = me, text = "a", replyTo = 2, ts = t0 + 3 * 60_000)
        val rows = lines(Timeline.build(listOf(ask(2), answer), me, zone, started = setOf(2L), now = t0 + 5 * 60_000))
        assertEquals(listOf(listOf(2L)), rows.map { r -> r.system!!.map { it.id } })
    }

    @Test fun anOpenAskOrSomeoneElsesIsNotASystemLine() {
        val now = t0 + 3 * 60_000
        val ask = SystemLines.askLines(me, listOf(ask(2)), emptySet(), now)
        assertNull(ask(ask(2)))
        assertNull(SystemLines.askLines(ana, listOf(ask(2)), emptySet(), now)(ask(2)))
        // Closed in the terminal, or too old: it ended.
        assertEquals(SystemLines.AskLine.Group, ask(ask(2, ""","closed":"terminal"""")))
        assertEquals(SystemLines.AskLine.Group, SystemLines.askLines(me, listOf(ask(2)), emptySet(), t0 + 60 * 60_000)(ask(2)))
        // Another reply in its thread keeps it apart.
        val list = listOf(ask(2), Message(3, author = me, text = "a", replyTo = 2), Message(4, author = ana, text = "e?", replyTo = 2))
        assertEquals(SystemLines.AskLine.Alone, SystemLines.askLines(me, list, emptySet(), now)(ask(2)))
    }

    @Test fun permissionAnswers() {
        val perm = Message(2, author = me, kind = "agent", text = "⏸ Seu Claude pede permissão: **Bash** · rm", choices = """{"options":["Aprovar","Negar"]}""")
        fun done(answer: String) = SystemLines.askDone(me, perm, SystemLines.replies(listOf(Message(3, author = me, text = answer, replyTo = 2))), t0)!!
        assertEquals(SystemLines.AskDone.State.Approved, done("Aprovar").state)
        assertEquals(SystemLines.AskDone(SystemLines.AskDone.State.Denied, "perigoso", 0.0), done("Negar: perigoso"))
        assertEquals(SystemLines.AskView("permission", "Bash"), SystemLines.askView(perm))
    }

    @Test fun summary() {
        val same = SystemLines.summary(listOf(reminder(1), reminder(2)))
        assertTrue(same.same)
        val mixed = SystemLines.summary(listOf(presence(1, "Bia entrou na sala."), presence(2, "Caio entrou na sala."), reminder(3), deploy(4)))
        assertFalse(mixed.same)
        assertEquals(listOf("Bia", "Caio", "Ana"), mixed.people)
        assertEquals(listOf(SystemLines.Kind.Reminder to 1, SystemLines.Kind.Deploy to 1, SystemLines.Kind.Join to 2), mixed.kinds)
    }

    @Test fun span() {
        assertEquals("13:01", SystemLines.span(listOf(presence(1, "x")), zone))
        assertEquals("13:01–13:03", SystemLines.span(listOf(presence(1, "x"), presence(3, "y")), zone))
    }
}
