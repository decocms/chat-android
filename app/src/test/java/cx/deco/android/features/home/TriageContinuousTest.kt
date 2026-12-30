package cx.deco.android.features.home

import cx.deco.android.core.LocalCache
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.TriageThread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * decocms/chat#1763 on Android (chat-ux inbox.triage-continuous, inbox.brief-undo, inbox.brief-dismissed): what comes
 * back to the queue and where, "Feito hoje", the 5 s "Desfazer" and its way back, "Dispensadas hoje" with "Trazer de
 * volta", and "Feito hoje" kept on this device.
 */
class TriageContinuousTest {
    private val need = InboxBrief.Need("b1/e1", "b1", "Produto", "e1", "Plano", since = 100.0, verb = "decide", refs = listOf("w1"))
    private val need2 = InboxBrief.Need("b2/e2", "b2", "Loja", "e2", "Frete", since = 100.0, verb = "approve", refs = listOf("w2"))
    private val main = InboxBrief.Need("b3/main", "b3", "Vendas", "main", "Vendas", verb = "reply", refs = listOf("w3"))
    private val done = InboxBrief.Done("b4/e4", "b4", "Loja", "e4", "Review", since = 100.0)
    private val stuck = InboxBrief.Stuck("b5/e5", "b5", "Loja", "e5", "Contrato", since = 100.0)
    private val gone1 = InboxBrief.Dismissed("b6/e6", "b6", "Marketing", "e6", "Pauta", since = 50.0)
    private val brief = InboxBrief(
        v = 1, needs = listOf(need, need2, main), done = listOf(done), stuck = listOf(stuck), dismissed = listOf(gone1),
    )

    private class Port(var ok: Boolean = true, var undoOk: Boolean = true, override val canUndismiss: Boolean = true) : BriefPort {
        val sent = mutableListOf<String>()
        var refreshed = 0
        val threads = mutableListOf<String>()
        /** Holds Concluir on its way until it completes. */
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun thread(row: InboxBrief.Row): TriageThread? = null.also { threads += row.key }
        override suspend fun reopen(row: InboxBrief.Row) = undoOk.also { sent += "reopen:${row.key}" }
        override suspend fun done(rows: List<InboxBrief.Row>): Boolean {
            gate?.await()
            return ok.also { rows.forEach { sent += "done:${it.key}" } }
        }
        override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = ok.also { sent += "snooze:${row.key}" }
        override suspend fun unsnooze(row: InboxBrief.Row, nowMs: Long) = undoOk.also { sent += "unsnooze:${row.key}:$nowMs" }
        override suspend fun remind(row: InboxBrief.Row, text: String) = ok
        override suspend fun keep(row: InboxBrief.Row) = ok.also { sent += "keep:${row.key}" }
        override suspend fun unkeep(row: InboxBrief.Row) = undoOk.also { sent += "unkeep:${row.key}" }
        override suspend fun dismiss(rows: List<InboxBrief.Row>, via: String) = ok.also { rows.forEach { sent += "dismiss:$via:${it.key}" } }
        override suspend fun undismiss(row: InboxBrief.Row, via: String) = undoOk.also { sent += "undismiss:$via:${row.key}" }
        override suspend fun refresh() {
            refreshed++
        }
    }

    private fun model(scope: CoroutineScope, port: Port, clock: () -> Long = { 1_000L }) = InboxBriefModel(brief, port, scope, now = clock)

    // ---- the rules ----

    @Test
    fun whatComesBackIsANewAskANewVoltouOrANewerLine() {
        val r = Brief.receipt(need, Brief.Did.Done, 1_000L)
        assertFalse("the same ask", Brief.cameBack(need, r))
        assertTrue("a new ask", Brief.cameBack(need.copy(refs = listOf("w1", "w9")), r))
        assertTrue("a new voltou", Brief.cameBack(need.copy(back = "mention"), r))
        assertFalse("an older receipt (no at) never brings one back", Brief.cameBack(need.copy(refs = listOf("w9")), r.copy(at = null)))
        val d = Brief.receipt(done, Brief.Did.Kept, 1_000L)
        assertFalse(Brief.cameBack(done, d))
        assertTrue("a newer line", Brief.cameBack(done.copy(since = 2_000.0), d))
        assertTrue(Brief.cameBack(stuck.copy(since = 2_000.0), Brief.receipt(stuck, Brief.Did.Snoozed, 1_000L)))
    }

    @Test
    fun theQueueGrowsRightAfterTheItemOnScreen() {
        assertEquals(listOf("a", "b", "x", "c") to 1, Brief.growQueue(listOf("a", "b", "c"), 1, listOf("x")))
        assertEquals("one already there moves next", listOf("a", "b", "d", "c") to 1, Brief.growQueue(listOf("a", "b", "c", "d"), 1, listOf("d")))
        assertEquals("the item on screen stays", listOf("a", "b", "c") to 1, Brief.growQueue(listOf("a", "b", "c"), 1, listOf("b")))
        assertEquals("moving one from before keeps the item", listOf("b", "a", "c") to 0, Brief.growQueue(listOf("a", "b", "c"), 1, listOf("a")))
    }

    @Test
    fun undoStepsFollowTheWeb() {
        assertEquals(Brief.UndoStep.Reopen, Brief.undoStep(Brief.Did.Done, "e1"))
        assertEquals(Brief.UndoStep.Undismiss, Brief.undoStep(Brief.Did.Dismissed, "e1"))
        assertEquals(Brief.UndoStep.Unsnooze, Brief.undoStep(Brief.Did.Snoozed, "main"))
        assertEquals(Brief.UndoStep.Unkeep, Brief.undoStep(Brief.Did.Kept, "e1"))
        assertNull("a main is never done", Brief.undoStep(Brief.Did.Done, "main"))
        assertNull("nor dismissed", Brief.undoStep(Brief.Did.Dismissed, "main"))
        assertNull("a reply stays in the thread", Brief.undoStep(Brief.Did.Replied, "e1"))
        assertNull(Brief.undoStep(Brief.Did.Reminded, "e1"))
    }

    @Test
    fun theDismissedListIsTodaysPlusHereMinusWhatCameBack() {
        val here = Brief.receipt(need2, Brief.Did.Dismissed, 5_000L)
        val batch = Brief.Receipt("sweep:2:1", "", Brief.Did.Dismissed, n = 2, at = 1L)
        val onMain = Brief.receipt(main, Brief.Did.Dismissed, 6_000L)
        var list = Brief.dismissedList(brief, listOf(here, batch, onMain), listOf(need2.key, main.key), emptyList(), emptyMap(), 0L)
        assertEquals("here first, then the summary's; no batch, no main", listOf(need2.key, gone1.key), list.map { it.key })
        assertEquals(5_000.0, list[0].since, 0.0)
        list = Brief.dismissedList(brief, listOf(here), listOf(need2.key), listOf(gone1.key), emptyMap(), 0L)
        assertEquals("brought back", listOf(need2.key), list.map { it.key })
        list = Brief.dismissedList(brief, listOf(here), emptyList(), emptyList(), emptyMap(), 0L)
        assertEquals("in the summary again (undone)", listOf(gone1.key), list.map { it.key })
        assertEquals("a batch counts each row", 3, Brief.doneToday(listOf(here, batch)))
    }

    @Test
    fun theNewFieldsDecode() {
        val raw = """{"state":{"inbox_brief":{"v":1,"needs":[{"key":"b/t","book":"b","title":"T","verb":"reply","refs":[],"back":"restored"}],
            "done":[],"stuck":[],"dismissed":[{"key":"c/u","book":"c","room":"R","thread":"u","title":"U","since":5}]}}}"""
        val b = InboxBrief.of(raw)!!
        assertEquals(Brief.Back.Restored, Brief.back(b.needs[0]))
        assertEquals(listOf(InboxBrief.Dismissed("c/u", "c", "R", "u", "U", 5.0)), b.dismissed)
    }

    // ---- the continuous queue ----

    @Test
    fun aThreadWithANewAnswerComesBackNextWithVoltou() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        yield()
        assertEquals("the summary is built again on open", 1, port.refreshed)
        m.settle(Brief.Did.Done)
        yield()
        assertEquals("on to the next", 1, m.state.value.at)
        assertEquals("the view builds it again soon", 1, m.state.value.refreshAsk)
        val newRow = InboxBrief.Need("b9/e9", "b9", "Novo", "e9", "Chegou agora", verb = "reply", refs = listOf("w9"))
        m.update(brief.copy(needs = listOf(need.copy(refs = listOf("w1", "w1b")), need2, main, newRow)))
        val s = m.state.value
        assertEquals("open again", null, s.items.first { it.key == need.key }.did)
        assertTrue(s.items.first { it.key == need.key }.answered)
        assertEquals("the item on screen stays", need2.key, s.items[s.at].key)
        assertEquals("what came, right after it", listOf(need.key, newRow.key), s.triage!!.keys.subList(s.at + 1, s.at + 3))
        assertEquals("the count keeps what you did", 1, s.doneToday)
        assertTrue(need.key !in s.gone)
        m.exit()
    }

    @Test
    fun settledRowsThatLeaveTheSummaryKeepTheirStamp() = runBlocking {
        val m = model(this, Port())
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        m.update(brief.copy(needs = listOf(need2, main)))
        val first = m.state.value.items.first()
        assertEquals(need.key, first.key)
        assertEquals(Brief.Did.Done, first.did)
        m.exit()
    }

    @Test
    fun exitMidwayIsTheSummaryAndNothingWaitingIsTudoEmDia() = runBlocking {
        val m = model(this, Port())
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        m.exit()
        assertNull(m.state.value.endKind)
        assertEquals(1, m.state.value.doneToday)
        m.startTriage()
        repeat(m.state.value.items.size) {
            m.settle(if (m.state.value.items[m.state.value.at].row is InboxBrief.Done) Brief.Did.Kept else Brief.Did.Snoozed, 9L)
            yield()
        }
        m.exit()
        assertEquals(InboxBriefModel.End.Card, m.state.value.endKind)
        assertEquals(5, m.state.value.doneToday)
        // A row that arrives later takes the summary back.
        m.update(brief.copy(needs = brief.needs + InboxBrief.Need("b9/e9", "b9", "Novo", "e9", "Novo", verb = "reply")))
        assertNull(m.state.value.endKind)
    }

    @Test
    fun aQueueThatGrewWhileConcluirWasOnItsWayStillMovesOn() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val m = model(this, Port().also { it.gate = gate })
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        val newRow = InboxBrief.Need("b9/e9", "b9", "Novo", "e9", "Chegou agora", verb = "reply", refs = listOf("w9"))
        m.update(brief.copy(needs = brief.needs + newRow))
        gate.complete(Unit)
        yield()
        yield()
        val s = m.state.value
        assertEquals("on to what came, not stuck on the settled item", newRow.key, s.items[s.at].key)
        m.exit()
    }

    @Test
    fun aThreadThatCameBackIsReadAgain() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        yield()
        m.settle(Brief.Did.Done)
        yield()
        yield()
        assertEquals(1, port.threads.count { it == need.key })
        m.update(brief.copy(needs = listOf(need.copy(refs = listOf("w1", "w1b")), need2, main)))
        yield()
        assertEquals("with the new answer in it", 2, port.threads.count { it == need.key })
        m.exit()
    }

    @Test
    fun actingAgainOnWhatCameBackCountsTheThreadOnce() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.conclude(need)
        yield()
        val back = need.copy(refs = listOf("w1", "w1b"))
        m.update(brief.copy(needs = listOf(back, need2, main)))
        port.ok = false
        m.snooze(back)
        yield()
        assertEquals("a refusal keeps what you did before", listOf(Brief.Did.Done), m.state.value.receipts.map { it.did })
        port.ok = true
        m.snooze(back)
        yield()
        assertEquals(listOf(Brief.Did.Snoozed), m.state.value.receipts.map { it.did })
        assertEquals(1, m.state.value.doneToday)
    }

    @Test
    fun theSummaryIsAskedOnceAfterAnAction() = runBlocking {
        val m = model(this, Port())
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        assertEquals(1, m.state.value.refreshAsk)
        m.refresh()
        assertEquals("asked: coming back to the screen does not ask again", 0, m.state.value.refreshAsk)
        m.exit()
    }

    // ---- a batch's rows come back one by one ----

    private val swept = InboxBrief.Sweep(need.key, need.book, need.room, need.thread, need.title, need.since, refs = need.refs)
    private val withSweep = brief.copy(sweep = listOf(swept, InboxBrief.Sweep(need2.key, need2.book, need2.room, need2.thread, need2.title, need2.since, refs = need2.refs)))

    @Test
    fun aRowOfDispensarNComesBackOnANewAskOrVoltou() = runBlocking {
        for (again in listOf(need.copy(refs = listOf("w1", "w9")), need.copy(back = "mention"))) {
            val m = InboxBriefModel(withSweep, Port(), this, now = { 1_000L })
            m.openSweep()
            m.confirmSweep()
            yield()
            assertNull("a batch has no Desfazer", m.state.value.undo)
            assertEquals(2, m.state.value.doneToday)
            m.update(withSweep.copy(needs = listOf(need, need2, main), total = InboxBrief.Total(needs = 3, done = 1, stuck = 1)))
            assertFalse("the same asks: still out", m.state.value.queue.any { it.key == need.key || it.key == need2.key })
            m.update(withSweep.copy(needs = listOf(again, need2, main)))
            assertTrue("what is new needs you", m.state.value.queue.any { it.key == need.key })
            assertFalse("only that one", m.state.value.queue.any { it.key == need2.key })
            assertEquals("the count keeps what you did", 2, m.state.value.doneToday)
            m.conclude(again)
            yield()
            assertEquals("settled again: each thread once", 2, m.state.value.doneToday)
        }
    }

    @Test
    fun aRowOfConcluirTodasComesBackOnANewerLineOrAnAsk() = runBlocking {
        val asks = InboxBrief.Need(done.key, done.book, done.room, done.thread, done.title, verb = "reply", refs = listOf("w4"))
        for (again in listOf(brief.copy(done = listOf(done.copy(since = 2_000.0))), brief.copy(done = emptyList(), needs = brief.needs + asks))) {
            val m = model(this, Port())
            m.concludeAll()
            yield()
            m.update(brief.copy(total = InboxBrief.Total(needs = 3, done = 1, stuck = 1)))
            assertFalse(m.state.value.queue.any { it.key == done.key })
            m.update(again)
            assertTrue(m.state.value.queue.any { it.key == done.key })
        }
    }

    @Test
    fun aRefusedActionOnABatchRowThatCameBackKeepsTheCount() = runBlocking {
        val port = Port()
        val m = InboxBriefModel(withSweep, port, this, now = { 1_000L })
        m.openSweep()
        m.confirmSweep()
        yield()
        val again = need.copy(refs = listOf("w1", "w9"))
        m.update(withSweep.copy(needs = listOf(again, need2, main)))
        port.ok = false
        m.snooze(again)
        yield()
        assertEquals(2, m.state.value.doneToday)
        assertTrue(m.state.value.queue.any { it.key == need.key })
    }

    @Test
    fun aBatchRowComesBackAfterARestartToo() = runBlocking {
        val store = CacheBriefStore(MemoryCache())
        val m = InboxBriefModel(withSweep, Port(), this, now = { 1_000L }, store = store, id = "inbox:20")
        m.openSweep()
        m.confirmSweep()
        yield()
        withTimeout(10_000) { while (store.load("inbox:20")?.receipts?.size != 1) delay(5) }
        val again = InboxBriefModel(withSweep, Port(), this, store = store, id = "inbox:20")
        assertFalse("the same asks: still out", again.state.value.queue.any { it.key == need.key })
        again.update(withSweep.copy(needs = listOf(need.copy(refs = listOf("w1", "w9")), need2, main)))
        assertTrue(again.state.value.queue.any { it.key == need.key })
    }

    @Test
    fun anEarlierItemThatComesBackBeforeTheEndIsNext() = runBlocking {
        val three = InboxBrief(v = 1, needs = listOf(need, need2, main), done = emptyList(), stuck = emptyList())
        val m = InboxBriefModel(three, Port(), this, now = { 1_000L })
        m.startTriage()
        repeat(3) {
            m.settle(Brief.Did.Snoozed, 9L)
            yield()
        }
        assertEquals("the last stamp shows", 2, m.state.value.at)
        m.update(three.copy(needs = listOf(need.copy(refs = listOf("w1", "w9")), need2, main)))
        delay(InboxBriefModel.END_DELAY_MS + 200)
        val s = m.state.value
        assertNotNull("not over", s.triage)
        assertEquals("on to what came back", need.key, s.items[s.at].key)
        assertNull(s.items[s.at].did)
        m.exit()
    }

    @Test
    fun talkBackMovesToTheItemsThereAre() {
        val went = mutableListOf<Int>()
        fun labels(at: Int, n: Int) = triageMoves(at, n, "next", "prev") { went += it }
        assertEquals(listOf("next"), labels(0, 3).map { it.label })
        assertEquals(listOf("next", "prev"), labels(1, 3).map { it.label })
        assertEquals(listOf("prev"), labels(2, 3).map { it.label })
        assertTrue(labels(0, 1).isEmpty())
        labels(1, 3).forEach { it.action() }
        assertEquals(listOf(2, 0), went)
    }

    // ---- Desfazer ----

    @Test
    fun theBarKeepsItsOwnTime() = runBlocking {
        var clock = 1_000L
        val m = model(this, Port(undoOk = false), clock = { clock })
        m.conclude(need)
        yield()
        assertEquals("5 s", 6_000L, m.state.value.undo?.until)
        clock = 3_000L
        m.runUndo()
        yield()
        assertEquals("10 s once failed", 13_000L, m.state.value.undo?.until)
    }

    @Test
    fun anUndoneDismissalBuildsTheSummaryAgainAndAReopenDoesNot() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.conclude(need)
        yield()
        m.runUndo()
        yield()
        yield()
        assertEquals("the waits it cleared are gone: a new summary would drop the row", 0, port.refreshed)
        m.dismiss(need2)
        yield()
        m.runUndo()
        yield()
        yield()
        assertEquals(1, port.refreshed)
    }

    @Test
    fun desfazerReopensAConcludedThreadAndItIsOpenAgain() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.conclude(need)
        yield()
        val u = m.state.value.undo
        assertNotNull(u)
        assertEquals(Brief.Did.Done, u!!.did)
        assertTrue(need.key in m.state.value.gone)
        m.runUndo()
        yield()
        assertEquals(listOf("done:${need.key}", "reopen:${need.key}"), port.sent)
        assertNull(m.state.value.undo)
        assertTrue("open again", need.key in m.state.value.groups.needs.map { it.key })
        assertEquals(0, m.state.value.doneToday)
    }

    @Test
    fun eachActionHasItsWayBack() = runBlocking {
        val port = Port()
        val m = model(this, port, clock = { 42L })
        m.snooze(need)
        yield()
        m.runUndo()
        yield()
        m.keep(done)
        yield()
        m.runUndo()
        yield()
        m.dismiss(need2)
        yield()
        m.runUndo()
        yield()
        assertEquals(
            listOf("snooze:${need.key}", "unsnooze:${need.key}:42", "keep:${done.key}", "unkeep:${done.key}", "dismiss:row:${need2.key}", "undismiss:undo:${need2.key}"),
            port.sent,
        )
    }

    @Test
    fun onlyTheLastActionAndNotABatchAMainOrAReply() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.conclude(need)
        yield()
        m.snooze(need2)
        yield()
        assertEquals("the next takes its place", need2.key, m.state.value.undo?.row?.key)
        m.dismiss(main)
        yield()
        assertNull("a main's dismissal has no way back", m.state.value.undo)
        m.snooze(need)
        yield()
        m.concludeAll()
        yield()
        assertEquals("a batch has none either; the bar of the one before stays", need.key, m.state.value.undo?.row?.key)
        val noUndismiss = model(this, Port(canUndismiss = false))
        noUndismiss.dismiss(need)
        yield()
        assertNull("no undismiss: no Desfazer of Dispensar", noUndismiss.state.value.undo)
        assertTrue(noUndismiss.state.value.dismissed.isEmpty())
    }

    @Test
    fun aFailedWayBackSaysSoAndTriesAgain() = runBlocking {
        val port = Port(undoOk = false)
        val m = model(this, port)
        m.conclude(need)
        yield()
        m.runUndo()
        yield()
        val u = m.state.value.undo!!
        assertEquals(InboxBriefModel.UndoPhase.Failed, u.phase)
        assertTrue("still concluded", need.key in m.state.value.gone)
        m.undoExpired(u.id - 1)
        assertNotNull("another bar's timer does nothing", m.state.value.undo)
        port.undoOk = true
        m.runUndo()
        yield()
        assertNull(m.state.value.undo)
        assertFalse(need.key in m.state.value.gone)
        m.conclude(need2)
        yield()
        m.undoExpired(m.state.value.undo!!.id)
        assertNull("its time ran out", m.state.value.undo)
    }

    @Test
    fun inTheTriageAnUndoPutsTheItemBackOnScreen() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.startTriage()
        m.settle(Brief.Did.Done)
        yield()
        assertEquals(1, m.state.value.at)
        assertNotNull(m.state.value.undo)
        m.runUndo()
        yield()
        val s = m.state.value
        assertEquals(0, s.at)
        assertNull(s.items[0].did)
        m.replyStarted(need.key)
        m.replySent(need.key, true)
        assertNull("a reply has no Desfazer", m.state.value.undo)
        m.exit()
        delay(InboxBriefModel.REPLY_BEAT_MS + 50)
    }

    // ---- Dispensadas hoje ----

    @Test
    fun trazerDeVoltaEndsTheDismissalAndTheListShrinks() = runBlocking {
        val port = Port()
        val m = model(this, port)
        m.dismiss(need2)
        yield()
        m.closeUndo()
        assertEquals(listOf(need2.key, gone1.key), m.state.value.dismissed.map { it.key })
        m.showDismissed(true)
        m.bringBack(m.state.value.dismissed[0])
        yield()
        yield()
        assertEquals("undismiss:list:${need2.key}", port.sent.last())
        assertTrue("back in the summary at once", need2.key in m.state.value.groups.needs.map { it.key })
        assertEquals(1, port.refreshed)
        assertTrue(m.state.value.showDismissed)
        m.bringBack(gone1)
        yield()
        assertTrue(m.state.value.dismissed.isEmpty())
        assertFalse("the last one closes the list", m.state.value.showDismissed)
        port.undoOk = false
        m.dismiss(need)
        yield()
        m.bringBack(m.state.value.dismissed[0])
        yield()
        assertEquals(InboxBriefModel.Failure.BringBack, m.state.value.failure)
        assertEquals(listOf(need.key), m.state.value.dismissed.map { it.key })
    }

    @Test
    fun dismissedAgainAfterTrazerDeVoltaIsInTheListAgain() = runBlocking {
        val m = model(this, Port())
        m.dismiss(need2)
        yield()
        m.bringBack(m.state.value.dismissed[0])
        yield()
        assertEquals(listOf(gone1.key), m.state.value.dismissed.map { it.key })
        m.dismiss(need2)
        yield()
        assertEquals(listOf(need2.key, gone1.key), m.state.value.dismissed.map { it.key })
    }

    // ---- Feito hoje, on this device ----

    private class MemoryCache : LocalCache {
        val files = HashMap<String, ByteArray>()
        override fun read(name: String) = files[name]
        override fun write(name: String, bytes: ByteArray) {
            files[name] = bytes
        }
        override fun clear() = files.clear()
    }

    @Test
    fun feitoHojeSurvivesARestartOnlyForTheNewestSummary() = runBlocking {
        val cache = MemoryCache()
        val store = CacheBriefStore(cache)
        val m = InboxBriefModel(brief, Port(), this, store = store, id = "inbox:20")
        m.conclude(need)
        // Saved off the main thread: wait for it, not for a time.
        withTimeout(10_000) { while (store.load("inbox:20")?.receipts?.size != 1) delay(5) }
        val again = InboxBriefModel(brief, Port(), this, store = store, id = "inbox:20")
        assertEquals(1, again.state.value.doneToday)
        assertTrue(need.key in again.state.value.gone)
        assertEquals("another summary starts at 0", 0, InboxBriefModel(brief, Port(), this, store = store, id = "inbox:21").state.value.doneToday)
        store.save("inbox:19", BriefSaved("inbox:19"))
        assertEquals("an older day's never takes the newest one's place", 1, store.load("inbox:20")?.receipts?.size)
    }
}
