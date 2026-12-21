package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.features.room.PhoneThreads
import cx.deco.android.features.room.RoomPills
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sidebar's pills, version B (web scripts/list-pills.test.ts, decocms/chat#1564; Gimenes, deco.chat df22340d msgs
 * 4726, 4745): the ⇅ Mostrar filters are pills, and every list is newest first (msg 4594).
 */
class ListPillsTest {
    private data class Row(val id: String, val facts: ListRowFacts)

    private fun row(id: String, at: Double, unread: Boolean = false, waitsOnYou: Boolean = false, open: Boolean = true) =
        Row(id, ListRowFacts(at, unread, waitsOnYou, open))

    // Newest first is a, b, c, d, e. c and b are done threads, e is a DM.
    private val rows = listOf(
        row("c", 30.0, open = false, unread = true),
        row("a", 50.0),
        row("e", 10.0, unread = true, waitsOnYou = true, open = false),
        row("b", 40.0, open = false),
        row("d", 20.0, unread = true, waitsOnYou = true),
    )

    private fun ids(filter: ListFilter, keep: (Row) -> Boolean = { false }) =
        ListPills.arrange(rows, filter, Row::facts, keep).map { it.id }

    @Test fun theInbox_praVoceAndDmsShowEveryRow_theOtherThreeAreTheirOwnFilter() {
        assertEquals(listOf("all", "dms", "unread", "waiting", "open"), ListPills.INBOX.map { it.key })
        assertEquals(
            listOf(ListFilter.All, ListFilter.All, ListFilter.Unread, ListFilter.Waiting, ListFilter.Open),
            ListPills.INBOX.map(ListPills::inboxFilter),
        )
        // the phone's Threads tab: no DMs pill (the foot bar's DMs is that list)
        assertEquals(listOf("all", "unread", "waiting", "open"), ListPills.PHONE_INBOX.map { it.key })
    }

    @Test fun aRoom_praVoceTodasNaoLidas_andFixadosOnAWideScreenOnly() {
        assertEquals(listOf("you", "all", "unread", "pins"), ListPills.roomPills(true).map { it.key })
        assertEquals(listOf("you", "all", "unread"), ListPills.roomPills(false).map { it.key })
        assertEquals(
            listOf(ListFilter.All, ListFilter.All, ListFilter.Unread, ListFilter.All),
            ListPills.roomPills(true).map(ListPills::roomFilter),
        )
        // a phone has no Fixados: a pill picked on a wide screen shows Todas there
        assertEquals(RoomPill.All, RoomPills.active(RoomPill.Pins, pins = false))
        assertEquals(RoomPill.Pins, RoomPills.active(RoomPill.Pins, pins = true))
        assertEquals(RoomPill.Unread, RoomPills.active(RoomPill.Unread, pins = false))
    }

    @Test fun aStoredPill_theKnownOnesStay_anUnknownOrMissingOneIsPraVoce() {
        for (pill in ListPills.INBOX) assertEquals(pill, ListPills.inboxPill(pill.key))
        assertEquals(InboxPill.All, ListPills.inboxPill("you"))
        assertEquals(InboxPill.All, ListPills.inboxPill(null))
    }

    @Test fun everyFilterIsNewestFirst_doneOrNot_unreadOrNot() = assertEquals(listOf("a", "b", "c", "d", "e"), ids(ListFilter.All))

    @Test fun naoLidas_boldOrARedNumber() = assertEquals(listOf("c", "d", "e"), ids(ListFilter.Unread))

    @Test fun esperandoVoce_whatAsksYouSomething() = assertEquals(listOf("d", "e"), ids(ListFilter.Waiting))

    @Test fun abertas_openThreads_noDoneThreadAndNoDm() = assertEquals(listOf("a", "d"), ids(ListFilter.Open))

    @Test fun theOpenRowIsNeverLeftOut_inItsNewestFirstPlace() =
        assertEquals(listOf("a", "d", "e"), ids(ListFilter.Waiting) { it.id == "a" })

    @Test fun equalTimesKeepTheOrderTheyCameIn() {
        val same = listOf(row("x", 5.0), row("y", 5.0), row("z", 5.0))
        assertEquals(listOf("x", "y", "z"), ListPills.arrange(same, ListFilter.All, Row::facts).map { it.id })
    }

    @Test fun shows_isTheOnePredicate() {
        val one = ListRowFacts(1.0, unread = true, waitsOnYou = false, open = true)
        assertTrue(ListPills.shows(ListFilter.All, one))
        assertTrue(ListPills.shows(ListFilter.Unread, one))
        assertFalse(ListPills.shows(ListFilter.Waiting, one))
        assertTrue(ListPills.shows(ListFilter.Open, one))
    }

    @Test fun counts_naoLidasAndEsperandoVoce() = assertEquals(ListPills.Counts(unread = 3, waiting = 2), ListPills.counts(rows, Row::facts))

    @Test fun aDm_unreadWhenBoldOrRed_waitingOnYouWhenRed_neverAnOpenThread() {
        assertEquals(ListRowFacts(7.0, unread = true, waitsOnYou = false, open = false), ListPills.conversationFacts(7.0, red = 0, unread = true))
        assertEquals(ListRowFacts(7.0, unread = true, waitsOnYou = true, open = false), ListPills.conversationFacts(7.0, red = 2, unread = false))
    }

    @Test fun anInboxThread_boldOrRedIsUnread_anAskWaitsOnYou_doneIsNotOpen() {
        fun thread(id: String, unread: Boolean = false, red: Int = 0, ask: Boolean = false, done: Boolean = false) =
            ThreadInbox.Line.Thread(
                ThreadInbox.Row(
                    InboxThread(bookId = "B", thread = id, ts = 100.0, done = done),
                    unread = unread,
                    badge = null,
                    red = red,
                    ask = if (ask) ThreadInbox.Ask("q1", ThreadInbox.Kind.Question, 100.0, 1L) else null,
                ),
            )
        assertEquals(ListRowFacts(100.0, unread = true, waitsOnYou = false, open = true), ThreadInbox.facts(thread("a", unread = true)))
        assertEquals(ListRowFacts(100.0, unread = true, waitsOnYou = true, open = false), ThreadInbox.facts(thread("b", red = 1, ask = true, done = true)))
        // the pills' numbers: its thread rows and its DM rows (web inboxCounts)
        val dm = ThreadInbox.Line.Conversation(Book(id = "dm", lastHumanId = 5, readId = 1), red = 1)
        assertEquals(
            ListPills.Counts(unread = 2, waiting = 2),
            ListPills.counts(listOf(thread("a", unread = true), thread("b", ask = true), dm), ThreadInbox::facts),
        )
    }

    @Test fun aRoom_naoLidasFiltersEveryThread_praVoceItsOwnRows_newestFirst_theOpenOneKept() {
        fun r(id: String, at: Double, unread: Boolean = false, done: Boolean = false) =
            PhoneThreads.Row(Epic(id, done = done), unread = unread, at = at, badge = null)
        val all = listOf(r("x", 30.0, unread = true, done = true), r("y", 20.0), r("z", 10.0, unread = true))
        val mine = listOf(r("y", 20.0))
        assertEquals(listOf("y"), RoomPills.rows(RoomPill.You, mine, all, open = "").map { it.epic.id })
        assertEquals(listOf("x", "y", "z"), RoomPills.rows(RoomPill.All, mine, all, open = "").map { it.epic.id })
        assertEquals(listOf("x", "z"), RoomPills.rows(RoomPill.Unread, mine, all, open = "").map { it.epic.id })
        assertEquals(listOf("x", "y", "z"), RoomPills.rows(RoomPill.Unread, mine, all, open = "y").map { it.epic.id })
        assertEquals(emptyList<String>(), RoomPills.rows(RoomPill.Pins, mine, all, open = "").map { it.epic.id })
        assertEquals(2, RoomPills.unread(all))
    }
}
