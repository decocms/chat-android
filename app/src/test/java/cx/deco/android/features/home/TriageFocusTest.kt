package cx.deco.android.features.home

import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.TriagePeek
import cx.deco.android.core.chat.TriagePeekResult
import cx.deco.android.core.chat.TriageThread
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

/** inbox.triage-focus (decocms/chat #1618, #1643, #1648): the focus mode's rules, held sends, peeks and threads. */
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
        override suspend fun done(rows: List<InboxBrief.Row>) = true.also { rows.forEach { sent += "done:${it.key}" } }
        override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = true.also { sent += "snooze:${row.key}" }
        override suspend fun remind(row: InboxBrief.Row, text: String) = remindOk.also { if (it) sent += "reply:${row.key}:$text" }
        override suspend fun keep(row: InboxBrief.Row) = true.also { sent += "keep:${row.key}" }
        override suspend fun peek(rows: List<InboxBrief.Row>): List<TriagePeek> {
            peeked++
            return rows.map { TriagePeek(bookId = it.book, thread = it.thread, summary = "Agora ${it.title}") }
        }
        override suspend fun thread(row: InboxBrief.Row): TriageThread {
            threadsAsked += row.key
            return TriageThread(listOf(Message(id = 1, thread = row.thread, author = "bia@deco.cx", text = "oi")), more = true)
        }
    }

    private fun model(scope: CoroutineScope, port: Port) = InboxBriefModel(brief, port, scope, windowMs = 40)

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
        assertTrue("the receipts and the end line", s.end)
        assertEquals(Brief.Counts(done = 1, snoozed = 1, replied = 0, kept = 0), s.counts)
        assertFalse(s.failed)
        delay(60)
        assertEquals("nothing more goes later", 2, port.sent.size)
    }

    @Test
    fun goingBackKeepsTheStampAndAnotherActionTakesItsPlace() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Done)
        m.go(0)
        assertEquals(0, m.state.value.at)
        assertEquals(Brief.Did.Done, m.state.value.items[0].did)
        m.settle(Brief.Did.Done)
        yield()
        assertEquals("the same action is not sent twice", 1, port.sent.size)
        m.go(0)
        m.settle(Brief.Did.Snoozed, 123L)
        yield()
        assertEquals(listOf("done:${need.key}", "snooze:${need.key}"), port.sent)
        assertEquals("one receipt an item: the last", listOf(Brief.Receipt(need.key, need.title, Brief.Did.Snoozed, until = 123L)), m.state.value.receipts)
        m.go(0)
        m.settle(Brief.Did.Snoozed, 456L)
        yield()
        assertEquals("Adiar again: another day", "snooze:${need.key}", port.sent.last())
        assertEquals(456L, m.state.value.receipts.single().until)
    }

    @Test
    fun aFailedSendBringsTheItemBackWithNaoDeuParaSalvar() = runBlocking {
        val port = object : BriefPortStub() {
            var ok = false
            override suspend fun done(rows: List<InboxBrief.Row>) = ok
            override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = ok
        }
        val m = InboxBriefModel(brief, port, this, windowMs = 40)
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        var item = m.state.value.items[0]
        assertNull("back to open", item.did)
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
        assertEquals(Brief.Did.Done, item.did)
        assertTrue(item.failed)
        m.exit()
        assertTrue("the summary says so too", m.state.value.failed)
    }

    @Test
    fun keepOpenOnlyOnARowThatLooksDone() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Kept)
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
        // Wraps around to the first item still open.
        assertEquals(0, m.state.value.at)
        m.settle(Brief.Did.Done)
        m.settle(Brief.Did.Done)
        assertTrue("its stamp shows first", m.state.value.triage != null)
        delay(InboxBriefModel.END_DELAY_MS + 100)
        assertNull(m.state.value.triage)
        assertTrue(m.state.value.end)
        assertEquals(3, m.state.value.counts.done)
    }

    @Test
    fun aReplyGoesAtOnceAndMovesOnAFailedOneStays() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        port.remindOk = false
        m.reply("Pode seguir.")
        delay(20)
        assertTrue(m.state.value.focusFailed)
        assertEquals(0, m.state.value.at)
        port.remindOk = true
        m.reply("Pode seguir.")
        delay(20)
        assertEquals(listOf("reply:${need.key}:Pode seguir."), port.sent)
        assertEquals(1, m.state.value.at)
        m.exit()
        assertEquals(1, m.state.value.counts.replied)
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
        override suspend fun done(rows: List<InboxBrief.Row>) = true
        override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = true
        override suspend fun remind(row: InboxBrief.Row, text: String) = true
        override suspend fun keep(row: InboxBrief.Row) = true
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
