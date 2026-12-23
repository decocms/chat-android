package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** navigation.rail-active: web railActivity.ts (isActiveRoom, foldQuiet), AppNavigation `looseQuiet`, search.ts `onlyRooms`. */
class RailActiveTest {
    private fun me(vararg books: Book) = Me(email = "me@x.com", books = books.toList())

    @Test fun activeIsAgentOnStarUnreadOrOpen() {
        val quiet = Book("q")
        val m = me(quiet)
        assertFalse(Rail.isActiveRoom(m, quiet, selected = null))
        assertTrue(Rail.isActiveRoom(m, quiet, selected = "q"))
        assertTrue(Rail.isActiveRoom(m, Book("a", agentOn = true), null))
        assertTrue(Rail.isActiveRoom(m, Book("s", favoriteAt = 1.0), null))
        assertTrue(Rail.isActiveRoom(m, Book("h", lastHumanId = 2, readId = 1), null))
        assertTrue(Rail.isActiveRoom(m, Book("g", lastAgentId = 2, readId = 1), null))
    }

    @Test fun openedInTheLast24hStaysOlderFolds() {
        // Rafael's case (thread ee29f46e, Pamela msg m7666): a room opened by a link and left stays on the rail
        val now = 1_800_000_000_000L
        val day = Rail.RECENT_OPEN_MS
        val at = { ms: Long -> Book("r", openedAt = ms.toDouble()) }
        assertTrue(Rail.isActiveRoom(null, at(now - 60_000), null, now))
        assertTrue(Rail.isActiveRoom(null, at(now - day + 1), null, now))
        assertFalse(Rail.isActiveRoom(null, at(now - day), null, now))
        assertFalse(Rail.isActiveRoom(null, at(now - 3 * day), null, now))
        assertFalse(Rail.isActiveRoom(null, Book("never"), null, now))
        val linked = ChatJson.decodeFromString<Book>("""{"id":"link","opened_at":${now - 2 * 3_600_000}}""")
        assertTrue(Rail.isActiveRoom(null, linked, null, now))
        // outside folders it is drawn, not in "Outras salas (N)"
        val entries = listOf(Rail.Entry.Room(linked), Rail.Entry.Room(at(now - 2 * day).copy(id = "old")))
        val (drawn, quiet) = Rail.drawn(entries) { Rail.isActiveRoom(null, it, null, now) }
        assertEquals(listOf("link"), drawn.map { it.id })
        assertEquals(listOf("old"), quiet)
    }

    @Test fun agentOnDecodesAndAnOlderServerReadsAsNo() {
        assertTrue(ChatJson.decodeFromString<Book>("""{"id":"r","agent_on":1}""").agentOn)
        assertFalse(ChatJson.decodeFromString<Book>("""{"id":"r","agent_on":0}""").agentOn)
        assertFalse(ChatJson.decodeFromString<Book>("""{"id":"r"}""").agentOn)
    }

    @Test fun aFolderShowsItsActiveRoomsInOrderAndCountsTheRest() {
        val rooms = listOf(Book("a"), Book("b", agentOn = true), Book("c"), Book("d", favoriteAt = 1.0))
        val active = { b: Book -> Rail.isActiveRoom(null, b, null) }
        val folded = Rail.foldQuiet(rooms, active, expanded = false)
        assertEquals(listOf("b", "d"), folded.shown.map { it.id })
        assertEquals(2, folded.quiet)
        val open = Rail.foldQuiet(rooms, active, expanded = true)
        assertEquals(listOf("a", "b", "c", "d"), open.shown.map { it.id })
        assertEquals(2, open.quiet)
    }

    @Test fun looseQuietRoomsGoToOutrasSalasAndFoldersStay() {
        val folder = Me.Folder(id = "f")
        val entries = listOf(
            Rail.Entry.Room(Book("a")),
            Rail.Entry.Folder(folder, listOf(Book("x"))),
            Rail.Entry.Room(Book("on", agentOn = true)),
            Rail.Entry.Room(Book("b")),
        )
        val (drawn, quiet) = Rail.drawn(entries) { Rail.isActiveRoom(null, it, null) }
        assertEquals(listOf("f", "on"), drawn.map { it.id })
        assertEquals(listOf("a", "b"), quiet)
    }

    @Test fun onlyRoomsKeepsTheGivenOrderAndMatchesTheName() {
        val m = me(Book("1", title = "Lab"), Book("2", title = "Eventos"), Book("3", title = "Outra"))
        assertEquals(listOf("2", "1"), Rail.onlyRooms(m, "", listOf("2", "1", "gone")).map { it.id })
        assertEquals(listOf("2"), Rail.onlyRooms(m, "even", listOf("1", "2")).map { it.id })
        assertEquals(emptyList<Book>(), Rail.onlyRooms(m, "outra", listOf("1", "2")))
    }
}
