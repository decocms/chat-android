package cx.deco.android.features.home

import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.StateBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** A red number is on its row, and first in its list under ⇅ Notificações primeiro (web scripts/state-facts.test.ts, decocms/chat#1545). */
class NotifiedFirstTest {
    @Test fun aUWaitIsTheRowsNumberAtEveryLevel_anMWaitIsTheAt() {
        for (level in listOf("mentions", "activity", "verbose")) {
            assertEquals(StateBadge.Mark.Count(1), StateBadge.of(listOf("utA1"), 1, level))
            assertEquals(StateBadge.Mark.Mention, StateBadge.of(listOf("utA1", "m7"), 1, level))
            assertNull(StateBadge.of(emptyList(), 0, level))
        }
    }

    private data class L(val key: String, val at: Double, val red: Int = 0)

    private fun order(lines: List<L>) = notifiedFirst(lines.sortedWith(conversationOrder { it.at })) { it.red }.map { it.key }

    @Test fun theRowsWithARedNumberFirst_eachPartNewestFirst_boldAloneMovesNothing() {
        assertEquals(
            listOf("mention", "reply", "new", "agent"),
            order(listOf(L("new", 90.0), L("reply", 10.0, 1), L("agent", 80.0), L("mention", 30.0, 1))),
        )
    }

    @Test fun theInboxsRows_underNotificationsFirst_aThreadUnreadForYouIsOnTopOfNewerThreads_withItsNumber() {
        // a reply to you in an old thread (a u wait, no m wait), at "Só menções", under a newer thread; the default
        // (Recentes) keeps it under it, ⇅ Notificações primeiro puts it on top (ListViewTest)
        val me = Me(email = "me", waits = listOf(Me.Wait(bookId = "B", ref = "utOld", thread = "tOld")), counts = mapOf("B" to mapOf("tOld" to 1)))
        val rows = ThreadInbox.rows(listOf(InboxThread(bookId = "B", thread = "tNew", ts = 990.0), InboxThread(bookId = "B", thread = "tOld", ts = 100.0)), me)
        val lines = ThreadInbox.lines(rows, emptyList(), me)
        assertEquals(listOf("B/tNew", "B/tOld"), lines.map { (it as ThreadInbox.Line.Thread).row.key })
        val notif = ListViews.arrange(lines, ListView(sort = ListSort.Notif), ListViews.INBOX, { ThreadInbox.facts(it, me) })
        assertEquals(listOf("B/tOld", "B/tNew"), notif.map { (it as ThreadInbox.Line.Thread).row.key })
        assertEquals(StateBadge.Mark.Count(1), rows.first { it.item.thread == "tOld" }.badge)
    }

    @Test fun theOpenRowKeepsItsPlaceWhileYouReadIt_untilAnotherOpens() {
        fun drawnAt(keys: List<String>) = keys.withIndex().associate { it.value to it.index }
        fun line(key: String, at: Double, red: Int) =
            ThreadInbox.Line.Thread(ThreadInbox.Row(InboxThread(bookId = "r", thread = key, ts = at), unread = false, badge = null, red = red))
        fun keys(lines: List<ThreadInbox.Line>) = lines.map { (it as ThreadInbox.Line.Thread).row.item.thread }
        fun sorted(lines: List<ThreadInbox.Line>) = notifiedFirst(lines.sortedWith(conversationOrder { it.at })) { it.red }
        var lines = listOf(line("b", 50.0, 1), line("a", 90.0, 0), line("c", 40.0, 0))
        val first = sorted(lines)
        assertEquals(listOf("b", "a", "c"), keys(first))
        var held = ThreadInbox.openPlace(null, "thread:r/b", drawnAt(first.map { it.key }))
        // reading b takes its number: by the rule it would go under a
        lines = listOf(line("b", 50.0, 0), line("a", 90.0, 0), line("c", 40.0, 0))
        assertEquals(listOf("b", "a", "c"), keys(ThreadInbox.keepOpen(sorted(lines), held)))
        assertSame(held, ThreadInbox.openPlace(held, "thread:r/b", emptyMap()))
        // another opens: b goes to its place
        held = ThreadInbox.openPlace(held, "thread:r/c", drawnAt(listOf("thread:r/b", "thread:r/a", "thread:r/c")))
        assertEquals(listOf("a", "b", "c"), keys(ThreadInbox.keepOpen(sorted(lines), held)))
        assertNull(ThreadInbox.openPlace(held, null, drawnAt(listOf("thread:r/a"))))
    }
}
