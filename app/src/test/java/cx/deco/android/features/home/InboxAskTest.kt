package cx.deco.android.features.home

import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** inbox.priority: the same cases as web threadInbox.ts `waitAsk` / `inboxAsk`. */
class InboxAskTest {
    private fun wait(ref: String, ts: Double = 1.0, author: String? = null, text: String? = null) =
        Me.Wait(bookId = "r", ref = ref, thread = "t1", author = author, authorName = author?.let { "Ana" }, text = text, ts = ts)

    @Test fun kindsByRef() {
        assertEquals(ThreadInbox.Kind.Blocked, ThreadInbox.waitAsk(wait("b5"))?.kind)
        assertEquals(ThreadInbox.Kind.Question, ThreadInbox.waitAsk(wait("a5"))?.kind)
        assertEquals(ThreadInbox.Kind.Ask, ThreadInbox.waitAsk(wait("m5"))?.kind)
        assertEquals(ThreadInbox.Kind.Review, ThreadInbox.waitAsk(wait("t5"))?.kind)
        assertEquals(ThreadInbox.Kind.Broadcast, ThreadInbox.waitAsk(wait("c5", text = "ack|"))?.kind)
        assertEquals(ThreadInbox.Kind.Close, ThreadInbox.waitAsk(wait("et1", text = "review|3/3"))?.kind)
        assertEquals(ThreadInbox.Kind.Stale, ThreadInbox.waitAsk(wait("et1", author = "ai", text = "doing|1/3"))?.kind)
        assertNull(ThreadInbox.waitAsk(wait("et1", text = "doing|1/3")))
        assertNull(ThreadInbox.waitAsk(wait("u5")))
    }

    @Test fun messageAndText() {
        val ask = ThreadInbox.waitAsk(wait("a42", text = "Seu agent espera você no terminal:  pode   rodar?"))!!
        assertEquals(42L, ask.messageId)
        assertEquals("pode rodar?", ask.text)
        assertEquals(false, ask.person)
        assertEquals(true, ThreadInbox.waitAsk(wait("m7", author = "ana@x.com"))!!.person)
        assertEquals(false, ThreadInbox.waitAsk(wait("m7", author = "ai"))!!.person)
        assertEquals("", ThreadInbox.waitAsk(wait("et1", text = "review|3/3"))!!.text)
    }

    @Test fun mostUrgentThenNewest_withMore() {
        val ask = ThreadInbox.ask(listOf(wait("m1", ts = 9.0), wait("a2", ts = 1.0), wait("b3", ts = 2.0), wait("u4", ts = 10.0)))!!
        assertEquals("b3", ask.ref)
        assertEquals(2, ask.more)
        assertNull(ThreadInbox.ask(listOf(wait("u4"))))
    }

    @Test fun aCloseWaitIsTheRowsAsk_andARowOfItsOwn() {
        val me = Me(email = "me", waits = listOf(wait("et1", text = "review|2/2").copy(topic = "Deploy")))
        val rows = ThreadInbox.rows(emptyList(), me)
        assertEquals(listOf("r/t1"), rows.map { it.key })
        assertEquals(ThreadInbox.Kind.Close, rows.single().ask?.kind)
        assertEquals(0L, rows.single().seenId)
    }

    @Test fun aReviewOpensAtTheAgentsAsk_butIsNotWhatYouSaw() {
        // decocms/chat#1660: a t row goes to the agent's message that asks for the ok (about.msg), lit; "Não tenho
        // interesse" does not count it as seen (web dismissSeenId 0 for a review).
        val t = wait("tT9").copy(about = """{"agent":"claude","msg":77}""")
        assertEquals(77L, ThreadInbox.waitAsk(t)!!.messageId)
        assertNull(ThreadInbox.waitAsk(wait("tT9"))!!.messageId)
        val row = ThreadInbox.rows(emptyList(), Me(email = "me", waits = listOf(t))).single()
        assertEquals(77L, row.openAt)
        assertEquals(0L, row.seenId)
        // Another kind opens the thread as usual (never at the message that asks you), and keeps its seen id.
        val m = ThreadInbox.rows(emptyList(), Me(email = "me", waits = listOf(wait("m42")))).single()
        assertNull(m.openAt)
        assertEquals(42L, m.seenId)
        // A review with no message opens as usual.
        assertNull(ThreadInbox.rows(emptyList(), Me(email = "me", waits = listOf(wait("tT9")))).single().openAt)
    }

    @Test fun doneHereLeavesTheList() {
        val threads = listOf(InboxThread(bookId = "r", thread = "t9", ts = 1.0))
        assertEquals(1, ThreadInbox.rows(threads, Me(email = "me")).size)
        assertEquals(0, ThreadInbox.rows(threads, Me(email = "me"), done = setOf("r/t9")).size)
    }
}
