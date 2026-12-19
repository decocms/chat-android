package cx.deco.android.features.chat

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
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

    /** web SystemLine.svelte stateLabel over model.ts ackStatuses: a run that stopped while the thread it started
     *  still has open tasks with an owner is "aguardando", not "parou". */
    @Test fun reminderRunsWaitOnTheThreadTheyStarted() {
        val line = reminder(5)
        val now = (t0 + 60 * 60_000).toLong()
        val acks = listOf(
            Ack(5, email = "claude@deco.cx", who = "claude", status = "seen", ts = t0 + 6 * 60_000, name = "claude-1"),
            Ack(5, email = "codex@deco.cx", who = "codex", status = "done", ts = t0 + 7 * 60_000),
            Ack(5, email = "gemini@deco.cx", who = "gemini", status = "doing", ts = t0 + 8 * 60_000), // over 20 min ago
            Ack(5, email = "bot@deco.cx", who = "bot", status = "blocked", ts = t0 + 9 * 60_000),
            Ack(5, email = "old@deco.cx", who = "old", status = "dismissed", ts = t0 + 10 * 60_000),
            Ack(6, email = "claude@deco.cx", who = "claude", status = "done", ts = t0 + 11 * 60_000, name = "claude-1"),
        )
        val open = Epic("e1", tasks = listOf(Epic.Task("t1", owner = ana), Epic.Task("t2", owner = me, done = true)), fromMsg = 5)
        fun kinds(state: RoomState) = SystemLines.runs(state, line, now).map { it.ack.who to it.kind }

        // No thread from the reminder: the stopped run is "parou".
        assertEquals(
            listOf("claude" to Footers.Kind.Idle, "codex" to Footers.Kind.Done, "gemini" to Footers.Kind.Idle, "bot" to Footers.Kind.Blocked),
            kinds(RoomState(acks = acks)),
        )
        // Its thread still has Ana's open task: the stopped runs wait on her.
        val waiting = RoomState(acks = acks, epics = listOf(open))
        assertEquals(
            listOf("claude" to Footers.Kind.Waiting, "codex" to Footers.Kind.Done, "gemini" to Footers.Kind.Waiting, "bot" to Footers.Kind.Blocked),
            kinds(waiting),
        )
        assertEquals(listOf(ana), SystemLines.runs(waiting, line, now).first().owners)
        // A done thread, or one with no open owned task, waits on nobody.
        assertEquals(Footers.Kind.Idle, SystemLines.runs(RoomState(acks = acks, epics = listOf(open.copy(done = true))), line, now).first().kind)
        assertEquals(Footers.Kind.Idle, SystemLines.runs(RoomState(acks = acks, epics = listOf(open.copy(tasks = listOf(Epic.Task("t3"))))), line, now).first().kind)
        // A fresh "doing" stays "fazendo".
        assertEquals(Footers.Kind.Doing, SystemLines.runs(waiting, line, (t0 + 9 * 60_000).toLong()).first { it.ack.who == "gemini" }.kind)
    }
}
