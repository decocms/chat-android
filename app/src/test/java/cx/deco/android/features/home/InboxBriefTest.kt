package cx.deco.android.features.home

import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Collections

/** chat's summary of the day in the smart Inbox (decocms/chat #1355): decode, rules, and the model's undo and triage. */
class InboxBriefTest {
    @get:Rule val main = MainDispatcherRule()

    private val card = """
        {"root":"card","elements":{"card":{"type":"Card","props":{"title":"Resumo do dia"},"children":[]}},
         "state":{"inbox_brief":{"v":1,"day":"2026-12-17","at":1,"name":"Ana",
          "needs":[
            {"key":"b1/ep1","book":"b1","room":"Produto","thread":"ep1","title":"Plano do Q1","since":10,"verb":"decide","who":"chat","line":"Qual?","refs":["a7"],"msg":7},
            {"key":"b2/ep2","book":"b2","room":"Loja","thread":"ep2","title":"Frete","since":20,"verb":"reply","refs":["m3","m4"]}
          ],
          "done":[
            {"key":"b1/ep3","book":"b1","room":"Produto","thread":"ep3","title":"Review","since":5,"proof":"delivered"},
            {"key":"b1/ep4","book":"b1","room":"Produto","thread":"ep4","title":"Layout","since":4,"proof":"said","quote":"pronto pra fechar"}
          ],
          "stuck":[
            {"key":"b1/ep5","book":"b1","room":"Produto","thread":"ep5","title":"Webhook","since":1,"who":{"email":"bia@x.com","name":"Bia"},"line":"Bia?"}
          ],
          "total":{"needs":3,"done":2,"stuck":1}}}}
    """.trimIndent()

    private val brief get() = InboxBrief.of(card)!!

    @Test fun decodesTheBriefFromTheCardState() {
        val b = brief
        assertEquals("Ana", b.name)
        assertEquals(listOf("decide", "reply"), b.needs.map { it.verb })
        assertEquals(7L, b.needs[0].msg)
        assertEquals(listOf("m3", "m4"), b.needs[1].refs)
        assertEquals("said", b.done[1].proof)
        assertEquals("Bia", b.stuck.single().who!!.name)
        assertEquals(3, b.total!!.needs)
    }

    @Test fun anythingElseIsNotABrief() {
        assertNull(InboxBrief.of(null))
        assertNull(InboxBrief.of("""{"root":"c","elements":{},"state":{}}"""))
        assertNull(InboxBrief.of(card.replace("\"v\":1", "\"v\":2")))
        assertNull(InboxBrief.of(card.replace("\"needs\":[", "\"nope\":[")))
        assertNull(InboxBrief.of("not json \"inbox_brief\""))
    }

    @Test fun groupsDropWhatLeftAndKeepTheCappedTotals() {
        val g = Brief.groups(brief, listOf("b1/ep1", "b1/ep3"))
        assertEquals(listOf("b2/ep2"), g.needs.map { it.key })
        assertEquals(listOf("b1/ep4"), g.done.map { it.key })
        // 3 in all, 2 listed, 1 left here: 2 still need you (one the server did not list).
        assertEquals(2, g.total.needs)
        assertEquals(1, g.total.done)
        assertEquals(1, g.total.stuck)
    }

    @Test fun triageIsNeedsThenStuckNeverDone() {
        assertEquals(listOf("b1/ep1", "b2/ep2", "b1/ep5"), Brief.triageRows(brief, emptyList()).map { it.key })
        assertEquals(listOf("b1/ep5"), Brief.triageRows(brief, listOf("b1/ep1", "b2/ep2")).map { it.key })
    }

    @Test fun smallRules() {
        assertEquals(1, Brief.triageMinutes(1))
        assertEquals(2, Brief.triageMinutes(3))
        assertEquals(4, Brief.triageMinutes(8))
        assertEquals("@bia", Brief.remindTag(InboxBrief.Person("bia@x.com", "Bia")))
        assertEquals("@bias", Brief.remindTag(InboxBrief.Person("bia@x.com", "Bia", handle = "bias")))
        val counts = Brief.counts(
            listOf(
                Brief.Receipt("batch", "", Brief.Did.Done, n = 3),
                Brief.Receipt("a", "A", Brief.Did.Done),
                Brief.Receipt("b", "B", Brief.Did.Snoozed),
                Brief.Receipt("c", "C", Brief.Did.Replied),
                Brief.Receipt("d", "D", Brief.Did.Reminded, who = "Bia"),
            ),
        )
        assertEquals(Brief.Counts(done = 4, snoozed = 1, replied = 2), counts)
        val zone = ZoneId.of("America/Sao_Paulo")
        val now = LocalDateTime.of(2026, 12, 17, 23, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals(LocalDateTime.of(2026, 12, 18, 9, 0).atZone(zone).toInstant().toEpochMilli(), Brief.tomorrowAt9(now, zone))
        val day = 86_400_000.0
        assertTrue(Brief.late(brief.needs[0].copy(since = 0.0), (day + 1).toLong()))
        assertFalse(Brief.late(brief.needs[0].copy(since = 0.0), (day - 1).toLong()))
        assertFalse(Brief.late(brief.needs[1].copy(since = 0.0), (day * 3).toLong()))
    }

    private class FakePort(var ok: Boolean = true) : BriefPort {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override suspend fun done(rows: List<InboxBrief.Row>): Boolean {
            calls += "done:" + rows.joinToString(",") { it.key }
            return ok
        }
        override suspend fun snooze(row: InboxBrief.Row, untilMs: Long): Boolean {
            calls += "snooze:${row.key}"
            return ok
        }
        override suspend fun remind(row: InboxBrief.Row, text: String): Boolean {
            calls += "remind:${row.key}:$text"
            return ok
        }
    }

    private suspend fun until(what: String, check: () -> Boolean) = withTimeout(3_000) {
        while (!check()) delay(10)
    }.also { assertTrue(what, check()) }

    private fun model(port: BriefPort, windowMs: Long = 150) = InboxBriefModel(brief, port, main.scope(), windowMs)

    @Test fun concludeAllWaitsForTheUndoWindowThenSends() = runBlocking {
        val port = FakePort()
        val m = model(port)
        m.concludeAll()
        assertEquals(listOf("b1/ep3", "b1/ep4"), m.state.value.gone)
        assertNotNull(m.state.value.pending)
        assertTrue(port.calls.isEmpty())
        until("sent") { port.calls.isNotEmpty() }
        assertEquals(listOf("done:b1/ep3,b1/ep4"), port.calls)
        assertNull(m.state.value.pending)
        assertTrue(m.state.value.groups.done.isEmpty())
    }

    @Test fun undoPutsTheRowsBackAndSendsNothing() = runBlocking {
        val port = FakePort()
        val m = model(port)
        m.concludeAll()
        m.undo()
        assertTrue(m.state.value.gone.isEmpty())
        assertTrue(m.state.value.receipts.isEmpty())
        delay(400)
        assertTrue(port.calls.isEmpty())
    }

    @Test fun aRefusedSendPutsTheRowsBackWithAnError() = runBlocking {
        val m = model(FakePort(ok = false), windowMs = 20)
        m.concludeAll()
        until("failed") { m.state.value.failed }
        assertTrue(m.state.value.gone.isEmpty())
        assertEquals(2, m.state.value.groups.done.size)
    }

    @Test fun aSecondActionSendsTheFirstAtOnce() = runBlocking {
        val port = FakePort()
        val m = model(port, windowMs = 60_000)
        m.concludeAll()
        m.snooze(brief.needs[1])
        until("first sent") { port.calls.contains("done:b1/ep3,b1/ep4") }
        assertFalse(port.calls.any { it.startsWith("snooze") })
        m.undo()
        assertEquals(listOf("b1/ep3", "b1/ep4"), m.state.value.gone)
    }

    @Test fun triageGoesOneAtATimeWithReceiptsToTheEnd() = runBlocking {
        val port = FakePort()
        val m = model(port, windowMs = 20)
        m.startTriage()
        assertEquals("b1/ep1", m.state.value.current!!.first.key)
        assertEquals(0, m.state.value.current!!.second)
        m.act(InboxBriefModel.Act.Conclude)
        assertEquals("b2/ep2", m.state.value.current!!.first.key)
        val reply = m.act(InboxBriefModel.Act.Reply)
        assertEquals("b2/ep2", reply!!.key)
        assertEquals("b1/ep5", m.state.value.current!!.first.key)
        assertEquals(2, m.state.value.current!!.second)
        assertNull(m.act(InboxBriefModel.Act.Next))
        assertTrue(m.state.value.ended)
        assertEquals(listOf(Brief.Did.Done, Brief.Did.Replied), m.state.value.receipts.map { it.did })
        // Skipped, so it is left for later: "Fim da triagem · 1 concluída, 1 respondida, 1 para depois".
        assertEquals(listOf("b1/ep5"), m.state.value.queue.map { it.key })
        assertEquals(Brief.Counts(1, 0, 1), m.state.value.counts)
        until("sent") { port.calls.contains("done:b1/ep1") }
        m.stopTriage()
        assertNull(m.state.value.triage)
    }

    @Test fun undoInTheTriageBringsTheRowBackAsTheCurrentOne() = runBlocking {
        val m = model(FakePort(), windowMs = 60_000)
        m.startTriage()
        m.act(InboxBriefModel.Act.Snooze)
        assertEquals("b2/ep2", m.state.value.current!!.first.key)
        m.undo()
        assertEquals("b1/ep1", m.state.value.current!!.first.key)
        assertTrue(m.state.value.receipts.isEmpty())
    }

    @Test fun remindSendsTheConfirmedLineAndLeavesAReceipt() = runBlocking {
        val port = FakePort()
        val m = model(port)
        val stuck = brief.stuck.single()
        m.ask(stuck.key)
        assertEquals(stuck.key, m.state.value.asking)
        m.remind(stuck, "@bia consegue dar uma olhada aqui?")
        until("sent") { !m.state.value.sending && m.state.value.asking == null }
        assertEquals(listOf("remind:b1/ep5:@bia consegue dar uma olhada aqui?"), port.calls)
        assertEquals("b1/ep5", m.state.value.gone.single())
        assertEquals("Bia", m.state.value.receipts.single().who)
        assertEquals(Brief.Did.Reminded, m.state.value.receipts.single().did)
    }

    @Test fun aRefusedRemindKeepsTheRow() = runBlocking {
        val m = model(FakePort(ok = false))
        m.remind(brief.stuck.single(), "@bia?")
        until("failed") { m.state.value.failed }
        assertTrue(m.state.value.gone.isEmpty())
    }

    @Test fun anEditedBriefKeepsWhatWasDoneHere() {
        val m = model(FakePort(), windowMs = 60_000)
        m.concludeAll()
        m.update(brief.copy(name = "Ana Lima"))
        assertEquals("Ana Lima", m.state.value.brief.name)
        assertEquals(listOf("b1/ep3", "b1/ep4"), m.state.value.gone)
        m.undo()
    }
}
