package cx.deco.android.features.home

import cx.deco.android.core.Prefs
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.isSmartInboxId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ⇅ "Ordenar e mostrar" (web/iOS/desktop mock `arrange()`): the filter, the three orders, the DMs, the open row, storage. */
class ListViewTest {
    /** A row as it comes: newest first. */
    private data class R(
        val key: String,
        val you: Boolean = false,
        val mine: Boolean = false,
        val badge: Boolean = false,
        val done: Boolean = false,
    )

    private val rows = listOf(
        R("a", mine = true),
        R("b", you = true, badge = true),
        R("c", done = true, mine = true),
        R("d"),
        R("e", badge = true, you = true),
        R("f", done = true, badge = true),
    )

    private fun facts(r: R) = RowFacts(waitsOnYou = r.you, youWroteLast = r.mine, notified = r.badge, done = r.done)

    private fun keys(view: ListView, list: String = ListViews.INBOX, open: String? = null) =
        ListViews.arrange(rows, view, list, { facts(it) }) { it.key == open }.joinToString("") { it.key }

    @Test fun theDefaultIsAllAndRecent_andLeavesTheListAsItCame() {
        assertEquals(ListView(ListShow.All, ListSort.Recent), ListView.DEFAULT)
        assertTrue(ListView().isDefault)
        assertEquals("abcdef", keys(ListView.DEFAULT))
    }

    @Test fun waitingOnYou_onlyTheRowsThatWaitOnYou() {
        assertEquals("be", keys(ListView(show = ListShow.You)))
    }

    @Test fun waitingForAReply_youWroteLastAndNotDone() {
        // c is yours too, but done
        assertEquals("a", keys(ListView(show = ListShow.Them)))
    }

    @Test fun theOpenRowIsNeverLeftOutByTheFilter() {
        assertEquals("bde", keys(ListView(show = ListShow.You), open = "d"))
        assertEquals("ac", keys(ListView(show = ListShow.Them), open = "c"))
    }

    @Test fun notificationsFirst_theBadgedRowsOnTop_newestFirstInEachPart() {
        assertEquals("befacd", keys(ListView(sort = ListSort.Notif)))
    }

    @Test fun openFirst_theDoneRowsAtTheEnd_newestFirstInEachPart() {
        assertEquals("abdecf", keys(ListView(sort = ListSort.Open)))
    }

    @Test fun theFilterAndTheOrderTogether() {
        assertEquals("be", keys(ListView(ListShow.You, ListSort.Notif)))
        assertEquals("bde", keys(ListView(ListShow.You, ListSort.Open), open = "d"))
    }

    @Test fun theDmsHaveNoDone_openFirstReadsAsRecentThere() {
        assertEquals("abcdef", keys(ListView(sort = ListSort.Open), list = ListViews.DMS))
        assertEquals(ListView.DEFAULT, ListView(sort = ListSort.Open).on(ListViews.DMS))
        assertEquals(ListView(sort = ListSort.Open), ListView(sort = ListSort.Open).on(ListViews.room("r")))
    }

    @Test fun thePinnedInboxRowIsOutsideTheDmsOrderAndFilter() {
        // the Inbox's own room ("chat", pinned on top as the list's header) is never one of the DMs' rows
        val inbox = Book(id = "si0123456789abcdef0123", title = "chat", dm = true, updatedAt = 999.0, lastHumanId = 5)
        val dm = Book(id = "d1", dm = true, members = "me,ana", updatedAt = 10.0, lastBy = "me")
        val me = Me(email = "me", books = listOf(inbox, dm))
        val dms = phoneDms(me)
        for (view in listOf(ListView.DEFAULT, ListView(ListShow.You, ListSort.Notif), ListView(ListShow.Them))) {
            assertFalse(arrangeDms(dms, view, me).any { isSmartInboxId(it.id) })
        }
        assertEquals(listOf("d1"), arrangeDms(dms, ListView(show = ListShow.Them), me).map { it.id })
    }

    @Test fun aDmWaitsOnYouWithItsRedNumber_andYouWroteLastWhenItsLastLineIsYours() {
        val me = Me(email = "me")
        val unread = Book(id = "u", dm = true, members = "me,ana", lastHumanId = 3, readId = 1, lastBy = "ana")
        val mine = Book(id = "m", dm = true, members = "me,bo", lastBy = "me")
        assertTrue(dmFacts(unread, me).waitsOnYou)
        assertTrue(dmFacts(unread, me).notified)
        assertFalse(dmFacts(unread, me).youWroteLast)
        assertTrue(dmFacts(mine, me).youWroteLast)
        assertFalse(dmFacts(mine, me).waitsOnYou)
    }

    @Test fun theInboxsLines_recentByDefault_notificationsFirstOnRequest() {
        // a reply to you in an old thread (a red number), under a newer thread
        val me = Me(email = "me", waits = listOf(Me.Wait(bookId = "B", ref = "utOld", thread = "tOld")), counts = mapOf("B" to mapOf("tOld" to 1)))
        val rows = ThreadInbox.rows(listOf(InboxThread(bookId = "B", thread = "tNew", ts = 990.0), InboxThread(bookId = "B", thread = "tOld", ts = 100.0)), me)
        val lines = ThreadInbox.lines(rows, emptyList(), me)
        fun keys(view: ListView) =
            ListViews.arrange(lines, view, ListViews.INBOX, { ThreadInbox.facts(it, me) }).map { (it as ThreadInbox.Line.Thread).row.key }
        assertEquals(listOf("B/tNew", "B/tOld"), keys(ListView.DEFAULT))
        assertEquals(listOf("B/tOld", "B/tNew"), keys(ListView(sort = ListSort.Notif)))
        assertEquals(listOf("B/tOld"), keys(ListView(show = ListShow.You)))
    }

    @Test fun storedForm_roundTrips_theDefaultIsNothing_anythingElseIsTheDefault() {
        for (show in ListShow.entries) for (sort in ListSort.entries) {
            val view = ListView(show, sort)
            assertEquals(view, ListViews.decode(ListViews.encode(view)))
        }
        assertNull(ListViews.encode(ListView.DEFAULT))
        assertEquals(ListView.DEFAULT, ListViews.decode(null))
        assertEquals(ListView.DEFAULT, ListViews.decode("what,ever"))
        assertEquals(ListView(show = ListShow.You), ListViews.decode("you"))
    }

    private class MapStore : Prefs.Store {
        val map = HashMap<String, String>()
        override fun string(key: String): String? = map[key]
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun bool(key: String): Boolean = false
        override fun putBool(key: String, value: Boolean) {}
    }

    @Test fun keptPerPersonAndPerList() {
        val disk = MapStore()
        val store = ListViewStore(disk)
        val room = ListViews.room("r1")
        store.set("ana@x", ListViews.INBOX, ListView(sort = ListSort.Notif))
        store.set("ana@x", room, ListView(show = ListShow.You))
        assertEquals(ListView(sort = ListSort.Notif), store.get("ana@x", ListViews.INBOX))
        assertEquals(ListView(show = ListShow.You), store.get("ana@x", room))
        // another list, another person, another room: the default
        assertEquals(ListView.DEFAULT, store.get("ana@x", ListViews.DMS))
        assertEquals(ListView.DEFAULT, store.get("bo@x", ListViews.INBOX))
        assertEquals(ListView.DEFAULT, store.get("ana@x", ListViews.room("r2")))
        assertEquals("listview.ana@x.room:r1", ListViews.key("ana@x", room))
        assertTrue("listview.ana@x.inbox" in disk.map)
        // Restaurar keeps nothing
        val before = store.changes.value
        store.set("ana@x", ListViews.INBOX, ListView.DEFAULT)
        assertFalse("listview.ana@x.inbox" in disk.map)
        assertTrue(store.changes.value > before)
    }

    @Test fun aStoredOpenFirstInTheDmsReadsAsRecent() {
        val disk = MapStore()
        disk.map[ListViews.key("ana@x", ListViews.DMS)] = "you,open"
        assertEquals(ListView(show = ListShow.You), ListViewStore(disk).get("ana@x", ListViews.DMS))
    }
}
