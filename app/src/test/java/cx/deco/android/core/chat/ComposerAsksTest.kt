package cx.deco.android.core.chat

import cx.deco.android.core.chat.ComposerAsks.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** composer.agent-ask: web features/composer/asks.ts (composerAsks, heldByComposer, askView, answerText, askReplyText). */
class ComposerAsksTest {
    private val me = "me@x.com"
    private val members = listOf(me, "ana@x.com")
    private val now = 1_000_000_000.0
    private val yesNo = """{"options":["Aprovar","Negar"]}"""

    private fun ask(
        id: Long,
        text: String = "⏸ Seu Claude pede permissão: **Bash** · Publica o tema\n`shopify theme push`",
        author: String = me,
        choices: String? = yesNo,
        ts: Double = now - 60_000,
        thread: String = "main",
        kind: String? = "agent",
    ) = Message(id = id, thread = thread, author = author, ts = ts, text = text, kind = kind, choices = choices)

    private fun asks(vararg list: Message, who: List<String> = members) = ComposerAsks.composerAsks(me, who, list.toList(), "main", now)

    @Test fun onlyYourClaudesOpenAsksWithTheHooksOpeners() {
        val plan = ask(2, "⏸ Seu Claude quer seguir com este plano\n\n1. faz")
        val question = ask(3, "❓ Seu Claude pergunta · **Tema**\nQual?", choices = """{"options":["A","B"]}""")
        assertEquals(listOf(1L, 2L, 3L), asks(question, plan, ask(1)).map { it.id })
        assertTrue(asks(ask(4, "Seu Claude pede permissão")).isEmpty())
        assertTrue(asks(ask(5, "⏸ Outra coisa")).isEmpty())
        assertTrue(asks(ask(6, author = "ana@x.com")).isEmpty())
        assertTrue(asks(ask(7, kind = null)).isEmpty())
        assertTrue(asks(ask(8, choices = null)).isEmpty())
        assertTrue(asks(ask(9, choices = """{"options":["só uma"]}""")).isEmpty())
        assertTrue(asks(ask(10, thread = "other")).isEmpty())
    }

    @Test fun notAMemberSeesNone() = assertTrue(asks(ask(1), who = listOf("ana@x.com")).isEmpty())

    @Test fun answeredClosedDismissedOrExpiredLeave() {
        val answered = ask(1)
        val reply = Message(id = 2, author = me, text = "Aprovar", replyTo = 1, ts = now)
        assertTrue(asks(answered, reply).isEmpty())
        // Someone else's reply does not answer it.
        assertEquals(1, asks(answered, Message(id = 3, author = "ana@x.com", text = "oi", replyTo = 1)).size)
        assertTrue(asks(ask(4, choices = """{"options":["Aprovar","Negar"],"closed":true}""")).isEmpty())
        assertTrue(asks(ask(5, choices = """{"options":["Aprovar","Negar"],"closed":"dismissed"}""")).isEmpty())
        assertTrue(asks(ask(6, choices = """{"options":["Aprovar","Negar"],"closed":"terminal"}""")).isEmpty())
        assertEquals(1, asks(ask(7, choices = """{"options":["Aprovar","Negar"],"closed":false}""")).size)
        // 15 min (ASK_LIFE_MS): just under stays, over leaves.
        assertEquals(1, asks(ask(8, ts = now - ComposerAsks.ASK_LIFE_MS + 1)).size)
        assertTrue(asks(ask(9, ts = now - ComposerAsks.ASK_LIFE_MS - 1)).isEmpty())
        assertTrue(asks(ask(10).copy(deleted = true)).isEmpty())
    }

    @Test fun heldByComposerHidesOnlyTheWaitingOne() {
        val waiting = ask(1)
        val replies = ComposerAsks.replies(listOf(waiting))
        assertTrue(ComposerAsks.heldByComposer(me, members, waiting, replies, now))
        assertFalse(ComposerAsks.heldByComposer(me, members, waiting, replies, now + ComposerAsks.ASK_LIFE_MS))
        assertFalse(ComposerAsks.heldByComposer("ana@x.com", members, waiting, replies, now))
    }

    // web threadBody: the waiting question leaves the body whether or not the composer shows (a receive-only channel or
    // the Inbox with the agent off draw a notice there and no card); answered, closed or expired, it comes back as a line.
    @Test fun threadBodyLeavesTheWaitingAskOutEvenWithoutTheComposer() {
        val waiting = ask(1)
        val answered = ask(2)
        val answer = Message(id = 3, thread = "main", author = me, ts = now, text = "Aprovar", replyTo = 2)
        val closed = ask(4, choices = """{"options":["Aprovar","Negar"],"closed":true}""")
        val old = ask(5, ts = now - ComposerAsks.ASK_LIFE_MS - 1)
        val other = Message(id = 6, thread = "main", author = "ana@x.com", ts = now, text = "oi")
        val all = listOf(waiting, answered, answer, closed, old, other)
        assertEquals(listOf(2L, 3L, 4L, 5L, 6L), ComposerAsks.threadBody(me, members, all, all, now).map { it.id })
    }

    @Test fun askViewReadsKindHeaderAndBody() {
        assertEquals(ComposerAsks.View(Kind.Permission, "Bash", "Publica o tema\n\n`shopify theme push`"), ComposerAsks.askView(ask(1)))
        assertEquals(
            ComposerAsks.View(Kind.Plan, "", "1. faz"),
            ComposerAsks.askView(ask(2, "⏸ Seu Claude quer seguir com este plano\n\n1. faz\n\nSó vale a resposta da sua conta logada aqui.")),
        )
        assertEquals(ComposerAsks.View(Kind.Question, "Tema", "Qual?"), ComposerAsks.askView(ask(3, "❓ Seu Claude pergunta · **Tema**\nQual?")))
        assertEquals(
            ComposerAsks.View(Kind.Question, "", "Continuar?"),
            ComposerAsks.askView(ask(4, "❓ Seu Claude pergunta no terminal: Continuar?")),
        )
    }

    @Test fun answerTextOfOneManyOrTyped() {
        val one = ComposerAsks.Choices(listOf("A", "B", "C"), multi = false, closed = false)
        assertEquals("B", ComposerAsks.answerText(one, listOf(1), ""))
        assertEquals("outra", ComposerAsks.answerText(one, emptyList(), "  outra "))
        val many = one.copy(multi = true)
        assertEquals("A · C · mais", ComposerAsks.answerText(many, listOf(2, 0), "mais"))
    }

    @Test fun typedReplyToAPermissionOrPlanIsADeny() {
        val permission = ask(1)
        assertEquals("Negar: usa o outro", ComposerAsks.askReplyText(me, permission, "usa o outro"))
        // "ok" alone would read as an approval: it goes as a deny.
        assertEquals("Negar: ok mas não", ComposerAsks.askReplyText(me, permission, "ok mas não"))
        assertEquals("Aprovar", ComposerAsks.askReplyText(me, permission, "Aprovar"))
        assertEquals("negar, não", ComposerAsks.askReplyText(me, permission, "negar, não"))
        assertEquals("Negar: x", ComposerAsks.askReplyText(me, ask(2, "⏸ Seu Claude quer seguir com este plano\n1."), "x"))
        assertEquals("talvez", ComposerAsks.askReplyText(me, ask(3, "❓ Seu Claude pergunta\nQual?"), "talvez"))
        assertEquals("oi", ComposerAsks.askReplyText(me, Message(id = 4, author = me, text = "oi"), "oi"))
        assertEquals("x", ComposerAsks.askReplyText(me, null, "x"))
    }
    // Several questions: the slider (web ComposerAsk.svelte step, advance, sendAll)

    @Test fun arrowsGoRoundTheQuestionsAndRevisar() {
        val open = listOf(1L, 2L, 3L)
        val review = ComposerAsks.REVIEW
        assertEquals(2L, ComposerAsks.step(open, 1L, 1))
        assertEquals(review, ComposerAsks.step(open, 3L, 1))
        assertEquals(1L, ComposerAsks.step(open, review, 1))
        assertEquals(review, ComposerAsks.step(open, 1L, -1))
        assertEquals(3L, ComposerAsks.step(open, review, -1))
    }

    @Test fun anAnswerGoesToTheNextUnansweredThenRevisar() {
        val open = listOf(1L, 2L, 3L)
        assertEquals(2L, ComposerAsks.advance(open, setOf(1L), 1L))
        assertEquals(3L, ComposerAsks.advance(open, setOf(1L, 2L), 2L))
        // Round: the one skipped before comes back.
        assertEquals(1L, ComposerAsks.advance(open, setOf(2L, 3L), 3L))
        assertEquals(ComposerAsks.REVIEW, ComposerAsks.advance(open, setOf(1L, 2L, 3L), 2L))
    }

    @Test fun enviarTudoSendsOnlyTheAnsweredInThreadOrder() {
        val open = listOf(ask(1), ask(2), ask(3))
        val sent = ComposerAsks.toSend(open, { it.id }, mapOf(3L to "Negar", 1L to "Aprovar"))
        assertEquals(listOf(1L to "Aprovar", 3L to "Negar"), sent.map { (m, text) -> m.id to text })
        assertTrue(ComposerAsks.toSend(open, { it.id }, emptyMap()).isEmpty())
    }

    // "Aprovar sempre para <host>" (shared/approveRules.ts proposedRule, web asks.ts askRule)

    private fun target(tool: String, vararg hosts: String) =
        """{"options":["Aprovar","Negar"],"target":{"tool":"$tool","hosts":[${hosts.joinToString(",") { "\"$it\"" }}]}}"""

    @Test fun alwaysMakesTheRuleOfTheToolAndItsOneHost() {
        val nav = ask(1, "⏸ Seu Claude pede permissão: **mcp__browser__navigate**", choices = target("mcp__browser__navigate", "Studio.DecoCMS.com."))
        val rule = ComposerAsks.askRule(nav)!!
        assertEquals(ComposerAsks.Rule("mcp__browser__navigate", "studio.decocms.com"), rule)
        assertEquals("studio.decocms.com", ComposerAsks.alwaysTarget(rule))
        val noUrl = ask(2, "⏸ Seu Claude pede permissão: **Read**", choices = target("Read"))
        assertEquals(ComposerAsks.Rule("Read"), ComposerAsks.askRule(noUrl))
        assertEquals("Read", ComposerAsks.alwaysTarget(ComposerAsks.askRule(noUrl)!!))
    }

    @Test fun noRuleForBashTwoHostsAPlanAQuestionOrAnOldHook() {
        assertEquals(null, ComposerAsks.askRule(ask(1, choices = target("Bash"))))
        assertEquals(null, ComposerAsks.askRule(ask(2, "⏸ Seu Claude pede permissão: **WebFetch**", choices = target("WebFetch", "a.com", "b.com"))))
        assertEquals(null, ComposerAsks.askRule(ask(3, "⏸ Seu Claude quer seguir com este plano\n\n1. faz", choices = target("Read"))))
        assertEquals(null, ComposerAsks.askRule(ask(4, "❓ Seu Claude pergunta\nQual?", choices = target("Read"))))
        assertEquals(null, ComposerAsks.askRule(ask(5)))
        assertEquals(null, ComposerAsks.askRule(ask(6, choices = target("bad tool"))))
        assertEquals(null, ComposerAsks.askRule(ask(7, choices = target("Read", "no_underscore.com"))))
    }

    @Test fun alwaysSitsRightAfterAprovarAndOnlyOnASingleChoice() {
        val rule = ComposerAsks.Rule("Read")
        val c = ComposerAsks.choicesOf(target("Read"))!!
        assertEquals(
            listOf(ComposerAsks.Row.Option(0), ComposerAsks.Row.Always, ComposerAsks.Row.Option(1), ComposerAsks.Row.Type),
            ComposerAsks.rows(c, rule),
        )
        assertEquals(listOf(ComposerAsks.Row.Option(0), ComposerAsks.Row.Option(1), ComposerAsks.Row.Type), ComposerAsks.rows(c, null))
        val multi = c.copy(multi = true)
        assertFalse(ComposerAsks.Row.Always in ComposerAsks.rows(multi, rule))
    }
}
