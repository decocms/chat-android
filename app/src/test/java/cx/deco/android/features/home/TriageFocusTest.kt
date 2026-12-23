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

    private fun model(scope: CoroutineScope, port: Port, hold: Long = 40) =
        InboxBriefModel(brief, port, scope, windowMs = 40, holdMs = hold)

    @Test
    fun whatTheTriageSettlesWaitsForTheExitsUndoThenGoes() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Done)
        m.settle(Brief.Did.Snoozed, 123L)
        assertTrue("nothing goes while you triage", port.sent.isEmpty())
        assertEquals(2, m.state.value.at)
        m.exit()
        val s = m.state.value
        assertNull(s.triage)
        assertTrue(s.end)
        assertEquals(Brief.Counts(done = 1, snoozed = 1, replied = 0, kept = 0), s.exit?.counts)
        assertTrue(s.exit!!.undoable)
        assertTrue("still held during Desfazer", port.sent.isEmpty())
        delay(120)
        assertEquals(listOf("done:${need.key}", "snooze:${done.key}"), port.sent)
        assertNull(m.state.value.exit)
    }

    @Test
    fun leavingTheScreenSendsWhatIsHeldAtOnce() = runBlocking {
        // During the exit's 8 s (web onDestroy → flush): no waiting for the timer.
        val port = Port()
        val m = model(this, port, hold = 60_000)
        m.startTriage()
        m.settle(Brief.Did.Done)
        m.exit()
        m.leave()
        yield()
        assertEquals(listOf("done:${need.key}"), port.sent)
        assertNull(m.state.value.exit)
        assertTrue("the receipt stays", m.state.value.end)
        m.undoTriage()
        assertEquals("sent things are not brought back", listOf(need.key), m.state.value.gone)

        // With the triage still open (backgrounded mid-triage): sent too, and the triage stays where it was.
        val port2 = Port()
        val m2 = model(this, port2, hold = 60_000)
        m2.startTriage()
        m2.settle(Brief.Did.Snoozed, 123L)
        m2.leave()
        yield()
        assertEquals(listOf("snooze:${need.key}"), port2.sent)
        assertEquals(1, m2.state.value.at)
        m2.exit()
        assertFalse("nothing left to undo", m2.state.value.exit!!.undoable)
        m2.leave()
        yield()
        assertEquals("sent once", 1, port2.sent.size)
    }

    @Test
    fun undoBringsBackEverythingTheTriageSettledAndSendsNothing() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Done)
        m.exit()
        m.undoTriage()
        delay(120)
        assertTrue(port.sent.isEmpty())
        val s = m.state.value
        assertTrue(s.gone.isEmpty())
        assertTrue(s.receipts.isEmpty())
        assertFalse(s.end)
        assertNull(s.exit)
        assertEquals(3, s.queue.size)
    }

    @Test
    fun goingBackKeepsTheStampAndAHandledItemTakesNoSecondAction() = runBlocking {
        val port = Port()
        val m = model(this, port, hold = 10_000)
        m.startTriage()
        m.settle(Brief.Did.Done)
        m.go(0)
        val s = m.state.value
        assertEquals(0, s.at)
        assertEquals(Brief.Did.Done, s.items[0].did)
        m.settle(Brief.Did.Snoozed)
        assertEquals(listOf(Brief.Receipt(need.key, need.title, Brief.Did.Done)), m.state.value.receipts)
        m.exit()
        m.undoTriage()
    }

    @Test
    fun keepOpenOnlyOnARowThatLooksDone() = runBlocking {
        val m = model(this, Port(), hold = 10_000)
        m.startTriage()
        m.settle(Brief.Did.Kept)
        assertTrue("a need is not kept open", m.state.value.receipts.isEmpty())
        m.go(1)
        m.settle(Brief.Did.Kept)
        assertEquals(Brief.Did.Kept, m.state.value.items[1].did)
        assertTrue(InboxBriefModel.allows(done, Brief.Did.Kept))
        assertFalse(InboxBriefModel.allows(need, Brief.Did.Kept))
        assertFalse(InboxBriefModel.allows(stuck, Brief.Did.Kept))
        assertTrue(InboxBriefModel.allows(done, Brief.Did.Snoozed))
        m.exit()
        m.undoTriage()
    }

    @Test
    fun theLastOpenItemEndsTheTriageByItself() = runBlocking {
        val m = model(this, Port(), hold = 10_000)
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
        assertEquals(3, m.state.value.exit?.counts?.done)
        m.undoTriage()
    }

    @Test
    fun aReplyGoesAtOnceAndMovesOnAFailedOneStays() = runBlocking {
        val port = Port()
        val m = model(this, port, hold = 10_000)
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
        assertFalse("a reply has nothing to undo", m.state.value.exit!!.undoable)
        assertEquals(1, m.state.value.exit!!.counts.replied)
        m.undoTriage()
    }

    @Test
    fun peeksComeInOneRequestAndThreadsForTheItemOnScreenAndTheNext() = runBlocking {
        val port = Port()
        val m = model(this, port, hold = 10_000)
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
