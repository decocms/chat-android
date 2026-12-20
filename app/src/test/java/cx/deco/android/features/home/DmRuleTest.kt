package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The DM rule (decocms/chat#1517, Gimenes's A, msg 4088): one row's bold, number and name for every list. */
class DmRuleTest {
    private val you = "dm" + "0".repeat(20)
    private val bruno = "dm" + "1".repeat(20)
    private val carla = "dm" + "2".repeat(20)
    private val group = "eeeeeeeeeeee"

    private fun me(vararg books: Book, counts: Map<String, Map<String, Int>> = emptyMap(), waits: List<Me.Wait> = emptyList()) =
        Me(
            email = "eu@x", dm = you, books = books.toList(), counts = counts, waits = waits,
            people = listOf(Me.Person("ana@x", "Ana Lima"), Me.Person("bia@x", "Bia Souza")),
        )

    @Test fun ownDmIsNewOnlyForYourAgentsNews() {
        val own = Book(id = you, dm = true, members = "eu@x", readId = 5, lastAgentId = 9, lastText = "ok")
        assertEquals(Book.Unread.None, own.unread)
        assertEquals(Book.Unread.Agent, own.copy(lastNewsId = 7).unread)
        // another person's DM keeps every line
        assertEquals(Book.Unread.Agent, Book(id = carla, dm = true, members = "eu@x,carla@x", readId = 5, lastAgentId = 9).unread)
    }

    @Test fun aWaitAloneIsNotBoldAndTheOrderIsTimeOnly() {
        val read = Book(id = carla, dm = true, members = "eu@x,carla@x", readId = 5, lastHumanId = 5, updatedAt = 2.0, lastText = "oi")
        val red = Book(id = bruno, dm = true, members = "eu@x,bruno@x", readId = 5, lastHumanId = 5, updatedAt = 1.0, lastText = "oi")
        val m = me(read, red, counts = mapOf(bruno to mapOf("main" to 1)), waits = listOf(Me.Wait(bookId = carla, ref = "t1")))
        assertFalse(roomUnread(m, read))
        assertTrue(roomUnread(m, red))
        // the DMs tab: newest first, unread or not (decocms/chat#1523)
        assertEquals(listOf(carla, bruno), phoneDms(m).map { it.id })
        // the rail: its row's red number, not a count of messages
        assertEquals(listOf(Rail.FreshDm(red, 1)), Rail.freshDms(m, current = null))
    }

    @Test fun youOnlyOnceWrittenAndOnTheRailForItsNews() {
        val unwritten = Book(id = you, dm = true, members = "eu@x")
        assertTrue(phoneDms(me(unwritten)).isEmpty())
        val news = Book(id = you, dm = true, members = "eu@x", readId = 5, lastAgentId = 9, lastNewsId = 7, lastText = "feito")
        assertEquals(listOf(you), phoneDms(me(news)).map { it.id })
        assertEquals(listOf(Rail.FreshDm(news, 0)), Rail.freshDms(me(news), current = null))
        assertTrue(Rail.freshDms(me(news), current = you).isEmpty())
    }

    @Test fun aGroupWithNoTitleIsItsPeoplesNames() {
        val g = Book(id = group, group = true, members = "eu@x,ana@x,bia@x,caio@x")
        assertEquals("Ana Lima, Bia Souza, caio", roomTitle(g, me(g), "Você"))
        assertEquals("Viagem", roomTitle(g.copy(title = "Viagem"), me(g), "Você"))
    }
}
