package cx.deco.android.features.home

import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.InboxBrief
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The summary v5 (decocms/chat#1673/#1674, mock v5, Pamela m7690): row actions at once with no undo, "Dispensar" (private;
 * a main clears its waits), "voltou: …", "Dispensar N paradas…", and the end ("Tudo em dia" once, then one line; "X de Y ·
 * faltam N" with "Continuar").
 */
class InboxBriefV5Test {
    private val need = InboxBrief.Need("b1/e1", "b1", "Produto", "e1", "Plano", verb = "decide", refs = listOf("w1"))
    private val main = InboxBrief.Need("b2/main", "b2", "Loja", "main", "Loja", verb = "reply", refs = listOf("w2", "w3"))
    private val back = InboxBrief.Need("b3/e3", "b3", "Loja", "e3", "Frete", verb = "approve", back = "agent")
    private val done = InboxBrief.Done("b4/e4", "b4", "Loja", "e4", "Review", proof = "delivered")
    private val stuck = InboxBrief.Stuck("b5/e5", "b5", "Loja", "e5", "Contrato")
    private fun sweep(n: InboxBrief.Need, why: String) = InboxBrief.Sweep(n.key, n.book, n.room, n.thread, n.title, n.since, n.verb, why, n.refs)
    private val beyond = InboxBrief.Sweep("b9/e9", "b9", "Produto", "e9", "Antiga", verb = "review", why = "resolved")
    private val brief = InboxBrief(
        v = 1, needs = listOf(need, main, back), done = listOf(done), stuck = listOf(stuck),
        total = InboxBrief.Total(needs = 4, done = 1, stuck = 1),
        sweep = listOf(sweep(need, "read"), sweep(main, "moved"), beyond),
    )

    private class Port(var ok: Boolean = true) : BriefPort {
        val sent = mutableListOf<String>()
        override suspend fun reopen(row: InboxBrief.Row) = ok.also { sent += "reopen:${row.key}" }
        override suspend fun done(rows: List<InboxBrief.Row>) = ok.also { rows.forEach { sent += "done:${it.key}" } }
        override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = ok.also { sent += "snooze:${row.key}" }
        override suspend fun remind(row: InboxBrief.Row, text: String) = ok
        override suspend fun keep(row: InboxBrief.Row) = ok.also { sent += "keep:${row.key}" }
        override suspend fun dismiss(rows: List<InboxBrief.Row>, via: String) = ok.also { rows.forEach { sent += "dismiss:$via:${it.key}" } }
    }

    @Test
    fun theServersNewFieldsDecode() {
        val raw = """{"state":{"inbox_brief":{"v":1,"day":"2026-12-23","at":1,"name":"Ana",
            "needs":[{"key":"b/t","book":"b","room":"R","thread":"t","title":"T","since":1,"verb":"approve","refs":["w"],"back":"mention"}],
            "done":[],"stuck":[],"total":{"needs":1,"done":0,"stuck":0},
            "sweep":[{"key":"b/t","book":"b","room":"R","thread":"t","title":"T","since":1,"verb":"reply","why":"moved","refs":[]}]}}}"""
        val b = InboxBrief.of(raw)!!
        assertEquals(Brief.Back.Mention, Brief.back(b.needs[0]))
        assertEquals(Brief.Why.Moved, Brief.why(b.sweep[0]))
        // A brief from before #1673: no sweep, no back.
        val old = InboxBrief.of(
            """{"state":{"inbox_brief":{"v":1,"needs":[{"key":"b/t","book":"b","title":"T","verb":"reply","refs":[]}],"done":[],"stuck":[]}}}""",
        )!!
        assertTrue(old.sweep.isEmpty())
        assertNull(Brief.back(old.needs[0]))
        assertNull("a reason this app does not know", Brief.back(b.needs[0].copy(back = "later")))
        // ChatJson keeps the shape it got.
        assertTrue((ChatJson.parseToJsonElement(raw) as JsonObject)["state"]!!.jsonObject.containsKey("inbox_brief"))
    }

    @Test
    fun boxesAreShortAndTheSweepLeavesTheCountToo() {
        assertEquals(3, Brief.ROWS_NEEDS)
        assertEquals(2, Brief.ROWS_DONE)
        assertEquals(2, Brief.ROWS_STUCK)
        assertEquals(listOf(need.key, main.key, beyond.key), Brief.sweepRows(brief, emptyList()).map { it.key })
        val g = Brief.groups(brief, listOf(need.key, beyond.key))
        assertEquals("one in the card and one past it left", 2, g.total.needs)
        assertEquals(listOf(main.key), Brief.sweepRows(brief, listOf(need.key, beyond.key)).map { it.key })
    }

    @Test
    fun dismissIsPrivateOnAThreadAndClearsTheWaitsOnAMain() {
        val plan = Brief.dismissPlan(listOf(need, main, sweep(main, "moved")))
        assertEquals(listOf(need.key), plan.threads.map { it.key })
        assertEquals(
            "a main's waits, from a need or a sweep row",
            listOf(Triple("b2", "w2", null), Triple("b2", "w3", null), Triple("b2", "w2", null), Triple("b2", "w3", null)),
            plan.waits,
        )
    }

    @Test
    fun rowActionsGoAtOnceWithNoUndoAndARefusalComesBack() = runBlocking {
        val port = Port()
        val m = InboxBriefModel(brief, port, this)
        m.hold(need.key)
        assertEquals(need, m.state.value.heldRow)
        m.dismiss(need)
        yield()
        assertEquals("sent at once", listOf("dismiss:row:${need.key}"), port.sent)
        assertNull("the sheet closes", m.state.value.heldRow)
        assertFalse(need.key in m.state.value.groups.needs.map { it.key })
        m.snooze(back)
        m.conclude(done)
        yield()
        assertEquals(listOf("snooze:${back.key}", "done:${done.key}"), port.sent.drop(1))
        assertEquals(Brief.Counts(done = 1, snoozed = 1, replied = 0, kept = 0, dismissed = 1), m.state.value.counts)
        port.ok = false
        m.dismiss(main)
        yield()
        val s = m.state.value
        assertTrue("refused: it is back", main.key in s.groups.needs.map { it.key })
        assertEquals(InboxBriefModel.Failure.Dismiss, s.failure)
        assertEquals(1, s.counts.dismissed)
    }

    @Test
    fun theSweepListStartsAllCheckedAndSendsOnlyWhatStays() = runBlocking {
        val port = Port()
        val m = InboxBriefModel(brief, port, this)
        m.openSweep()
        assertTrue(m.state.value.sweeping)
        assertEquals(setOf(need.key, main.key, beyond.key), m.state.value.picked)
        m.pick(main.key, false)
        m.confirmSweep()
        yield()
        assertFalse(m.state.value.sweeping)
        assertEquals(listOf("dismiss:sweep:${need.key}", "dismiss:sweep:${beyond.key}"), port.sent)
        assertEquals(2, m.state.value.counts.dismissed)
        assertEquals(listOf(main.key), m.state.value.sweep.map { it.key })
        m.openSweep()
        m.cancelSweep()
        assertEquals("Cancelar sends nothing", 2, port.sent.size)
    }

    @Test
    fun aWholeTriageEndsInTudoEmDiaThenOneLine() = runBlocking {
        var clock = 0L
        val m = InboxBriefModel(brief, Port(), this, now = { clock })
        m.startTriage()
        repeat(m.state.value.items.size) {
            m.settle(Brief.Did.Done)
            yield()
        }
        clock = 4 * 60_000L
        m.exit()
        var s = m.state.value
        assertEquals(InboxBriefModel.End.Card, s.endKind)
        assertEquals(InboxBriefModel.Progress(5, 5, emptyList()), s.progress)
        assertEquals(4, s.last?.took)
        m.endShown()
        s = m.state.value
        assertEquals("seen once: one line", InboxBriefModel.End.Line, s.endKind)
        m.back()
        assertNull(m.state.value.endKind)
    }

    @Test
    fun stoppedMidwayShowsWhatIsLeftAndContinuarKeepsItsStart() = runBlocking {
        var clock = 1_000L
        val m = InboxBriefModel(brief, Port(), this, now = { clock })
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        m.settle(Brief.Did.Dismissed)
        yield()
        m.exit()
        var s = m.state.value
        assertEquals(InboxBriefModel.End.Partial, s.endKind)
        assertEquals(5, s.progress.total)
        assertEquals(2, s.progress.done)
        assertEquals(listOf(back.key, done.key, stuck.key), s.progress.rest.map { it.key })
        m.endShown()
        assertEquals("midway is not 'seen'", InboxBriefModel.End.Partial, m.state.value.endKind)
        clock = 9_000L
        m.startTriage(resume = true)
        s = m.state.value
        assertEquals(listOf(back.key, done.key, stuck.key), s.triage?.keys)
        assertEquals("a continue keeps its first start", 1_000L, s.last?.started)
        assertEquals(5, s.last?.keys?.size)
    }

    @Test
    fun aRowActionWaitsForNothing() = runBlocking {
        val answer = CompletableDeferred<Boolean>()
        val port = object : BriefPort {
            override suspend fun reopen(row: InboxBrief.Row) = true
            override suspend fun done(rows: List<InboxBrief.Row>) = answer.await()
            override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = true
            override suspend fun remind(row: InboxBrief.Row, text: String) = true
            override suspend fun keep(row: InboxBrief.Row) = true
            override suspend fun dismiss(rows: List<InboxBrief.Row>, via: String) = true
        }
        val m = InboxBriefModel(brief, port, this)
        m.conclude(need)
        assertFalse("it leaves before the answer", need.key in m.state.value.groups.needs.map { it.key })
        answer.complete(false)
        yield()
        assertTrue(need.key in m.state.value.groups.needs.map { it.key })
        assertEquals(InboxBriefModel.Failure.Done, m.state.value.failure)
    }
}
