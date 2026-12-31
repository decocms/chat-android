package cx.deco.android.features.home

import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.TriagePeek
import cx.deco.android.core.chat.TriagePeekResult
import cx.deco.android.core.chat.TriageThread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * inbox.triage-focus (decocms/chat #1618, #1643, #1648; chat-desktop#482): the focus mode's rules, sends that stamp only
 * once the server took them, another action that reopens a concluded thread, peeks and threads.
 */
class TriageFocusTest {
    private val need = InboxBrief.Need("b1/e1", "b1", "Produto", "e1", "Plano", verb = "decide", who = "Bia", line = "Qual?")
    private val done = InboxBrief.Done("b2/e2", "b2", "Loja", "e2", "Review", proof = "delivered")
    private val stuck = InboxBrief.Stuck("b3/e3", "b3", "Loja", "e3", "Frete")
    private val brief = InboxBrief(v = 1, needs = listOf(need), done = listOf(done), stuck = listOf(stuck))

    private class Port : BriefPort {
        val sent = mutableListOf<String>()
        val threadsAsked = mutableListOf<String>()
        var peeked = 0
        var remindOk = true
        override suspend fun reopen(row: InboxBrief.Row) = true.also { sent += "reopen:${row.key}" }
        override suspend fun done(rows: List<InboxBrief.Row>) = true.also { rows.forEach { sent += "done:${it.key}" } }
        override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = true.also { sent += "snooze:${row.key}" }
        override suspend fun remind(row: InboxBrief.Row, text: String) = remindOk.also { if (it) sent += "reply:${row.key}:$text" }
        override suspend fun keep(row: InboxBrief.Row) = true.also { sent += "keep:${row.key}" }
        override suspend fun dismiss(rows: List<InboxBrief.Row>, via: String) = true.also { rows.forEach { sent += "dismiss:$via:${it.key}" } }
        override suspend fun peek(rows: List<InboxBrief.Row>): List<TriagePeek> {
            peeked++
            return rows.map { TriagePeek(bookId = it.book, thread = it.thread, summary = "Agora ${it.title}") }
        }
        override suspend fun thread(row: InboxBrief.Row): TriageThread {
            threadsAsked += row.key
            return TriageThread(listOf(Message(id = 1, thread = row.thread, author = "bia@deco.cx", text = "oi")), more = true)
        }
    }

    private fun model(scope: CoroutineScope, port: Port) = InboxBriefModel(brief, port, scope)

    @Test
    fun dDismissesPrivatelyAndThenOnlyConcluirIsLeft() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Dismissed)
        yield()
        assertEquals("sent at once, from the triage", listOf("dismiss:triage:${need.key}"), port.sent)
        assertEquals(Brief.Did.Dismissed, m.state.value.items[0].did)
        assertEquals("then it goes on", 1, m.state.value.at)
        m.go(0)
        m.settle(Brief.Did.Snoozed, 1L)
        m.settle(Brief.Did.Kept)
        m.settle(Brief.Did.Dismissed)
        m.replyStarted(need.key)
        yield()
        assertEquals("a dismissed item takes only Concluir", 1, port.sent.size)
        m.settle(Brief.Did.Done)
        yield()
        assertEquals("nothing to take back before Concluir", listOf("done:${need.key}"), port.sent.drop(1))
        assertEquals(Brief.Did.Done, m.state.value.items[0].did)
        m.exit()
        assertEquals(1, m.state.value.counts.done)
        assertEquals(0, m.state.value.counts.dismissed)
    }

    @Test
    fun dOnAConcludedThreadReopensItFirstAndOnASnoozedOneEndsTheSnooze() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        m.go(0)
        m.settle(Brief.Did.Dismissed)
        yield()
        assertEquals(listOf("done:${need.key}", "reopen:${need.key}", "dismiss:triage:${need.key}"), port.sent)
        m.go(1)
        m.settle(Brief.Did.Snoozed, 9L)
        yield()
        m.go(1)
        m.settle(Brief.Did.Dismissed)
        yield()
        assertEquals("the snooze ends at once, then the dismissal", listOf("snooze:${done.key}", "snooze:${done.key}", "dismiss:triage:${done.key}"), port.sent.drop(3))
        assertEquals(Brief.Did.Dismissed, m.state.value.items[1].did)
        m.exit()
    }

    @Test
    fun canSettleFollowsTheWeb() {
        assertTrue(Brief.canSettle(null, Brief.Did.Dismissed))
        assertTrue(Brief.canSettle(Brief.Did.Done, Brief.Did.Dismissed))
        assertTrue(Brief.canSettle(Brief.Did.Snoozed, Brief.Did.Snoozed))
        assertFalse(Brief.canSettle(Brief.Did.Done, Brief.Did.Done))
        assertTrue(Brief.canSettle(Brief.Did.Dismissed, Brief.Did.Done))
        assertFalse(Brief.canSettle(Brief.Did.Dismissed, Brief.Did.Snoozed))
        assertFalse(Brief.canSettle(Brief.Did.Dismissed, Brief.Did.Kept))
        assertFalse(Brief.canSettle(Brief.Did.Dismissed, Brief.Did.Dismissed))
    }

    @Test
    fun eachActionGoesAtOnceAndTheExitHasNothingToUndo() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        assertEquals("sent at once, as a reply", listOf("done:${need.key}"), port.sent)
        m.settle(Brief.Did.Snoozed, 123L)
        yield()
        assertEquals(listOf("done:${need.key}", "snooze:${done.key}"), port.sent)
        assertEquals(2, m.state.value.at)
        m.exit()
        val s = m.state.value
        assertNull(s.triage)
        assertFalse("something still waits: the summary, with Continuar triagem (decocms/chat#1763)", s.end)
        assertEquals(2, s.doneToday)
        assertEquals(Brief.Counts(done = 1, snoozed = 1, replied = 0, kept = 0), s.counts)
        assertNull(s.failure)
        delay(60)
        assertEquals("nothing more goes later", 2, port.sent.size)
    }

    @Test
    fun goingBackKeepsTheStampAndAnotherActionTakesItsPlace() = runBlocking {
        val port = Port()
        val m = InboxBriefModel(brief, port, this, now = { 1_000L })
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        m.go(0)
        assertEquals(0, m.state.value.at)
        assertEquals(Brief.Did.Done, m.state.value.items[0].did)
        m.settle(Brief.Did.Done)
        yield()
        assertEquals("the same action is not sent twice", 1, port.sent.size)
        m.go(0)
        m.settle(Brief.Did.Snoozed, 123L)
        yield()
        assertEquals("the concluded thread opens again first", listOf("done:${need.key}", "reopen:${need.key}", "snooze:${need.key}"), port.sent)
        assertEquals("one receipt an item: the last", listOf(Brief.receipt(need, Brief.Did.Snoozed, 1_000L, until = 123L)), m.state.value.receipts)
        m.go(0)
        m.settle(Brief.Did.Snoozed, 456L)
        yield()
        assertEquals("Adiar again: another day, nothing to take back", listOf("snooze:${need.key}"), port.sent.drop(3))
        assertEquals(456L, m.state.value.receipts.single().until)
        m.go(0)
        m.settle(Brief.Did.Done)
        yield()
        assertEquals("a snooze ends before Concluir", listOf("snooze:${need.key}", "done:${need.key}"), port.sent.drop(4))
        assertEquals(Brief.Did.Done, m.state.value.items[0].did)
    }

    @Test
    fun theStampComesOnlyOnceTheServerTookIt() = runBlocking {
        val answer = CompletableDeferred<Boolean>()
        val port = object : BriefPortStub() {
            override suspend fun done(rows: List<InboxBrief.Row>) = answer.await()
        }
        val m = InboxBriefModel(brief, port, this)
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        var item = m.state.value.items[0]
        assertTrue("on its way", item.saving)
        assertNull("no stamp yet", item.did)
        assertEquals("the triage waits on it", 0, m.state.value.at)
        m.settle(Brief.Did.Snoozed, 1L)
        assertTrue("its actions wait for the answer", m.state.value.receipts.isEmpty())
        answer.complete(true)
        yield()
        item = m.state.value.items[0]
        assertFalse(item.saving)
        assertEquals(Brief.Did.Done, item.did)
        assertEquals("then it goes on", 1, m.state.value.at)
        m.exit()
    }

    @Test
    fun aRefusalStaysOnItsItemAfterYouMovedOn() = runBlocking {
        val answer = CompletableDeferred<Boolean>()
        val port = object : BriefPortStub() {
            override suspend fun done(rows: List<InboxBrief.Row>) = answer.await()
        }
        val m = InboxBriefModel(brief, port, this)
        m.startTriage()
        m.settle(Brief.Did.Done)
        m.go(1)
        answer.complete(false)
        yield()
        assertEquals("you stay where you are", 1, m.state.value.at)
        val first = m.state.value.items[0]
        assertTrue(first.failed)
        assertNull(first.did)
        assertFalse(m.state.value.items[1].failed)
        m.exit()
    }

    @Test
    fun reopenedButTheNewActionRefusedLeavesItOpen() = runBlocking {
        val port = object : BriefPortStub() {
            var snoozeOk = false
            override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = snoozeOk
        }
        val m = InboxBriefModel(brief, port, this)
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        m.go(0)
        m.settle(Brief.Did.Snoozed, 1L)
        yield()
        val item = m.state.value.items[0]
        assertNull("open on the server now", item.did)
        assertTrue(item.failed)
        m.exit()
    }

    @Test
    fun stepsTakeBackWhatTheRoutesLetGo() {
        val s = InboxBriefModel.Companion
        val act = InboxBriefModel.Step.Act
        assertEquals(listOf(act), s.steps(null, Brief.Did.Done, "e1"))
        assertEquals(listOf(InboxBriefModel.Step.Reopen, act), s.steps(Brief.Did.Done, Brief.Did.Kept, "e1"))
        assertEquals("main is never done", listOf(act), s.steps(Brief.Did.Done, Brief.Did.Snoozed, "main"))
        assertEquals(listOf(InboxBriefModel.Step.Unsnooze, act), s.steps(Brief.Did.Snoozed, Brief.Did.Done, "e1"))
        assertEquals(listOf(act), s.steps(Brief.Did.Snoozed, Brief.Did.Snoozed, "e1"))
        assertEquals(listOf(act), s.steps(Brief.Did.Kept, Brief.Did.Done, "e1"))
        assertEquals(listOf(InboxBriefModel.Step.Reopen, act), s.steps(Brief.Did.Done, Brief.Did.Dismissed, "e1"))
        assertEquals(listOf(InboxBriefModel.Step.Unsnooze, act), s.steps(Brief.Did.Snoozed, Brief.Did.Dismissed, "e1"))
        assertEquals(listOf(act), s.steps(Brief.Did.Dismissed, Brief.Did.Done, "e1"))
    }

    @Test
    fun aFailedSendBringsTheItemBackWithNaoDeuParaSalvar() = runBlocking {
        val port = object : BriefPortStub() {
            var ok = false
            override suspend fun reopen(row: InboxBrief.Row) = ok
            override suspend fun done(rows: List<InboxBrief.Row>) = ok
            override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = ok
        }
        val m = InboxBriefModel(brief, port, this)
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        var item = m.state.value.items[0]
        assertNull("still open", item.did)
        assertTrue(item.failed)
        assertTrue(m.state.value.receipts.isEmpty())
        // A handled item whose change fails keeps what went before.
        port.ok = true
        m.go(0)
        m.settle(Brief.Did.Done)
        yield()
        assertFalse(m.state.value.items[0].failed)
        port.ok = false
        m.go(0)
        m.settle(Brief.Did.Snoozed, 1L)
        yield()
        item = m.state.value.items[0]
        assertEquals("the reopen was refused: still concluded", Brief.Did.Done, item.did)
        assertTrue(item.failed)
        m.exit()
        assertEquals("the summary says so too", InboxBriefModel.Failure.Save, m.state.value.failure)
    }

    @Test
    fun keepOpenOnlyOnARowThatLooksDone() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Kept)
        yield()
        assertTrue("a need is not kept open", m.state.value.receipts.isEmpty())
        m.go(1)
        m.settle(Brief.Did.Kept)
        yield()
        assertEquals(Brief.Did.Kept, m.state.value.items[1].did)
        assertEquals(listOf("keep:${done.key}"), port.sent)
        assertTrue(InboxBriefModel.allows(done, Brief.Did.Kept))
        assertFalse(InboxBriefModel.allows(need, Brief.Did.Kept))
        assertFalse(InboxBriefModel.allows(stuck, Brief.Did.Kept))
        assertTrue(InboxBriefModel.allows(done, Brief.Did.Snoozed))
        m.exit()
    }

    @Test
    fun theLastOpenItemEndsTheTriageByItself() = runBlocking {
        val m = model(this, Port())
        m.startTriage()
        m.go(2)
        m.settle(Brief.Did.Done)
        yield()
        // Wraps around to the first item still open.
        assertEquals(0, m.state.value.at)
        m.settle(Brief.Did.Done)
        yield()
        m.settle(Brief.Did.Done)
        yield()
        assertTrue("its stamp shows first", m.state.value.triage != null)
        delay(InboxBriefModel.END_DELAY_MS + 100)
        assertNull(m.state.value.triage)
        assertTrue(m.state.value.end)
        assertEquals(3, m.state.value.counts.done)
    }

    @Test
    fun aReplyHoldsItsItemAStampAfterTheYesAndMovesOnAfterTheBeat() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        delay(20)
        val asked = port.threadsAsked.size
        m.replyStarted(need.key)
        assertTrue("the item's other actions wait", m.state.value.items[0].saving)
        m.settle(Brief.Did.Done)
        yield()
        assertTrue("no action while the reply is on its way", port.sent.isEmpty())
        // Refused: "Não enviada" in the thread, no stamp, the item stays and is free again.
        m.replySent(need.key, ok = false)
        assertNull(m.state.value.items[0].did)
        assertFalse(m.state.value.items[0].saving)
        assertEquals(0, m.state.value.at)
        // Tentar de novo, and the yes: the stamp at once, the thread read again, the next item after the beat.
        m.replyStarted(need.key)
        m.replySent(need.key, ok = true)
        assertEquals(Brief.Did.Replied, m.state.value.items[0].did)
        delay(20)
        assertEquals("the thread again, with the server's copy", asked + 1, port.threadsAsked.size)
        assertEquals("it stays on the item for the beat", 0, m.state.value.at)
        delay(InboxBriefModel.REPLY_BEAT_MS)
        assertEquals(1, m.state.value.at)
        m.exit()
        assertEquals(1, m.state.value.counts.replied)
    }

    @Test
    fun aReplyMovesOnOnlyFromItsOwnItem() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.replyStarted(need.key)
        m.go(2)
        m.replySent(need.key, ok = true)
        delay(InboxBriefModel.REPLY_BEAT_MS + 50)
        assertEquals("one receipt", 1, m.state.value.receipts.size)
        assertEquals("you stay where you went", 2, m.state.value.at)
        m.exit()
    }

    @Test
    fun peeksComeInOneRequestAndThreadsForTheItemOnScreenAndTheNext() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        delay(20)
        assertEquals(1, port.peeked)
        assertEquals("Agora Plano", m.state.value.peeks[need.key]?.summary)
        assertEquals(listOf(need.key, done.key), port.threadsAsked)
        m.go(1)
        delay(20)
        assertEquals("one request a thread", listOf(need.key, done.key, stuck.key), port.threadsAsked)
        assertEquals(true, m.state.value.threads[need.key]?.more)
        m.exit()
    }

    private open class BriefPortStub : BriefPort {
        override suspend fun reopen(row: InboxBrief.Row) = true
        override suspend fun done(rows: List<InboxBrief.Row>) = true
        override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = true
        override suspend fun remind(row: InboxBrief.Row, text: String) = true
        override suspend fun keep(row: InboxBrief.Row) = true
        override suspend fun dismiss(rows: List<InboxBrief.Row>, via: String) = true
    }

    @Test
    fun nextOpenWrapsAndEnds() {
        val keys = listOf("a", "b", "c")
        assertEquals(2, Brief.nextOpen(keys, 0) { it != "b" })
        assertEquals(0, Brief.nextOpen(keys, 2) { it == "a" })
        assertEquals(-1, Brief.nextOpen(keys, 1) { false })
    }

    @Test
    fun snoozeTimes() {
        val zone = ZoneId.of("America/Sao_Paulo")
        fun at(y: Int, mo: Int, d: Int, h: Int = 15) = LocalDateTime.of(y, mo, d, h, 0).atZone(zone).toInstant().toEpochMilli()
        // Wednesday 23/12/2026 → Monday 28; a Monday goes to the next one.
        assertEquals(at(2026, 12, 28, 9), Brief.nextMondayAt9(at(2026, 12, 23), zone))
        assertEquals(at(2027, 1, 4, 9), Brief.nextMondayAt9(at(2026, 12, 28), zone))
        assertEquals(at(2026, 12, 28, 9), Brief.nextMondayAt9(at(2026, 12, 27), zone))
        val picked = LocalDateTime.of(2027, 1, 7, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(at(2027, 1, 7, 9), Brief.dayAt9(picked, zone))
    }

    @Test
    fun theServersShapesDecode() {
        val peek = ChatJson.decodeFromString(
            TriagePeekResult.serializer(),
            """{"items":[{"book_id":"b1","thread":"e1","summary":"A B sai antes.","summary_ts":null,"last_ts":5,"stale":true,
               "prs":[{"url":"https://github.com/decocms/chat/pull/1","repo":"chat","n":1}],
               "files":[{"id":"f1","name":"a.png","type":"image/png"}]}]}""",
        ).items.single()
        assertEquals("b1/e1", peek.key)
        assertTrue(peek.stale)
        assertTrue(peek.files.single().image)
        assertEquals(1, peek.prs.single().n)
        val thread = ChatJson.decodeFromString(
            TriageThread.serializer(),
            """{"messages":[{"id":7,"thread":"e1","author":"bia@deco.cx","ts":1,"text":"oi","reactions":{},"files":[]}],
               "names":{"bia@deco.cx":"Bia"},"me":"ana@deco.cx","more":true}""",
        )
        assertEquals(7L, thread.messages.single().id)
        assertEquals("Bia", thread.names["bia@deco.cx"])
        assertTrue(thread.more)
    }
}
