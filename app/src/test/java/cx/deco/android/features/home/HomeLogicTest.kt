package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLogicTest {
    @Test
    fun priorityFollowsTheRequestRatherThanTheInboxFilter() {
        fun priority(ref: String) = InboxItem.Wait(Me.Wait(bookId = "room", ref = ref)).requestPriority
        for (ref in listOf("a1", "b2")) assertEquals(RequestPriority.High, priority(ref))
        for (ref in listOf("m3", "t4")) assertEquals(RequestPriority.Medium, priority(ref))
        for (ref in listOf("e5", "u6", "r7", "")) assertNull(priority(ref))
    }

    private val me = Me(
        email = "dex@x",
        dm = "self",
        books = listOf(
            Book(id = "old", title = "Ação Comercial", updatedAt = 1.0),
            Book(id = "new", title = "Lançamento", updatedAt = 3.0, lastHumanId = 5, readId = 2),
            Book(id = "self", title = "", dm = true, updatedAt = 9.0),
            Book(id = "dm1", title = "x", dm = true, peerName = "Ana Souza", updatedAt = 2.0, lastAgentId = 4, readId = 1),
        ),
        waits = listOf(Me.Wait(bookId = "new", ref = "m5", ts = 10.0, text = "?"), Me.Wait(bookId = "new", ref = "t1", ts = 20.0)),
    )

    private fun title(b: Book) = roomTitle(b, me, "Você")

    @Test fun newestFirstAndTheSelfDmOnlyOnceItHasALine() {
        assertEquals(listOf("new", "dm1", "old"), homeRooms(me).map { it.id })
        val spoke = me.replacing("self") { it.copy(lastText = "nota") }
        assertEquals("self", homeRooms(spoke).first().id)
        assertEquals("Você", title(spoke.books.first { it.id == "self" }))
        assertEquals("Ana Souza", title(me.books.first { it.id == "dm1" }))
    }

    @Test fun anEmptyHomeSaysWhy() {
        val none = Me(email = "nova@x", books = emptyList())
        // No rooms: "Nada espera você." and the first room (the web's Home without the ask box).
        assertEquals(HomeEmpty.NoRooms, homeEmpty(none, emptyList(), "", searching = false))
        // The self-DM without a line is not a room on the list either.
        assertEquals(HomeEmpty.NoRooms, homeEmpty(Me(email = "nova@x", dm = "self", books = listOf(Book(id = "self", title = "", dm = true))), emptyList(), "", false))
        assertEquals(HomeEmpty.NoMatch, homeEmpty(none, emptyList(), "x", searching = false))
        assertEquals(HomeEmpty.AllRead, homeEmpty(me, emptyList(), "", searching = false))
        assertNull(homeEmpty(me, homeRooms(me), "", searching = false))
        assertNull(homeEmpty(none, emptyList(), "x", searching = true))
        assertNull(homeEmpty(none.copy(invites = listOf(Me.Invite(bookId = "b", title = "B", inviter = "ana@x"))), emptyList(), "", false))
    }

    @Test fun theSwitcherListsRoomsThenDms() {
        val (rooms, dms) = switcherRooms(me)
        assertEquals(listOf("new", "old"), rooms.map { it.id })
        assertEquals(listOf("dm1"), dms.map { it.id })
    }

    @Test fun searchFoldsAccentsAndCaseAndUnreadKeepsNews() {
        val rooms = homeRooms(me)
        assertEquals(listOf("old"), shownRooms(rooms, HomeFilter.All, " acao ", ::title).map { it.id })
        assertEquals(listOf("new"), shownRooms(rooms, HomeFilter.All, "LANÇ", ::title).map { it.id })
        assertEquals(listOf("new", "dm1"), shownRooms(rooms, HomeFilter.Unread, "", ::title).map { it.id })
    }

    @Test fun aTaskInReviewIsOneInboxRowTheTaskNotItsWait() {
        // The server lists it as a wait (ref t<task id>) and as a task: same id, one row, the one that approves.
        val task = Inbox.Task(bookId = "new", epicId = "e1", taskId = "1", title = "Revisar")
        val all = inboxItems(me, Inbox(waits = me.waits, tasks = listOf(task)))
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue(all.single { it.id == "new:t1" } is InboxItem.Task)
    }

    @Test fun inboxIsMeWaitsUntilTheInboxAnswersThenAllKindsNewestFirst() {
        assertEquals(listOf("new:t1", "new:m5"), inboxItems(me, null).map { it.id })
        val inbox = Inbox(
            waits = me.waits,
            mentions = listOf(Inbox.Mention(bookId = "old", msgId = 7, ts = 15.0, thread = "e9")),
            tasks = listOf(Inbox.Task(bookId = "new", epicId = "e1", taskId = "k", title = "Revisar")),
        )
        val all = inboxItems(me, inbox, hidden = setOf("new:t1"))
        assertEquals(listOf("old:d7", "new:m5", "new:tk"), all.map { it.id })
        assertEquals(listOf("new:m5"), all.ofKind(InboxKind.Ask).map { it.id })
        assertEquals(listOf("new:tk"), all.ofKind(InboxKind.Review).map { it.id })
        // An answer goes to the item's thread; a task's to its epic.
        assertEquals("e9", all[0].thread)
        assertEquals("e1", all[2].thread)
        assertEquals("main", all[1].thread)

        val resolved = inbox.without(all[0])
        assertTrue(resolved.mentions.isEmpty())
        assertEquals(1, me.withoutWait(all[1]).waits.size)
    }

    @Test fun localChangesForTheRoomMenu() {
        val read = me.replacing("new") { it.withRead() }
        assertEquals(Book.Unread.None, read.books.first { it.id == "new" }.unread)
        assertEquals(3, me.removing("old").books.size)
    }

    @Test fun newMessageMatchesPeopleAndTypedEmails() {
        val people = listOf(Me.Person("ana@x", "Ána"), Me.Person("bia@empresa.com", null))
        assertEquals(listOf("ana@x"), matchingPeople(people, "ana").map { it.email })
        assertEquals(listOf("bia@empresa.com"), matchingPeople(people, "EMPRESA").map { it.email })
        assertEquals("novo@x.com", typedEmail(" Novo@X.com "))
        assertNull(typedEmail("novo@x"))
        assertNull(typedEmail("a b@x.com"))
    }

    @Test fun busyAndLinks() {
        assertTrue(Book(id = "b", busyUntil = 2_000.0).isBusy(1_000))
        assertTrue(!Book(id = "b", busyUntil = 500.0).isBusy(1_000))
        assertEquals("https://chat.decocms.com/b/abc", roomLink("https://chat.decocms.com/", "abc"))
    }
}
