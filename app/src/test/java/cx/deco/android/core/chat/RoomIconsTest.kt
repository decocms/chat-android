package cx.deco.android.core.chat

import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Room icons where they were missing (deco.chat thread 13af137f). */
class RoomIconsTest {
    private fun company(id: String, icon: Double?) = CompanyRooms.Room(id = id, title = id, icon = icon)

    @Test
    fun `your list's icon wins, else the company list's`() {
        val known = mapOf("r1" to 7.0)
        assertEquals(3.0, RoomIcons.version("r1", Book(id = "r1", icon = 3.0), known))
        // A room in your list without an icon has none: the company list does not put back an old one.
        assertNull(RoomIcons.version("r1", Book(id = "r1"), known))
        // Outside your list (opened by "Ver", just joined): the company rooms list's.
        assertEquals(7.0, RoomIcons.version("r1", null, known))
        assertNull(RoomIcons.version("r2", null, known))
    }

    @Test
    fun `a fresh company list replaces its rooms' icons and keeps the others`() {
        val known = mapOf("a" to 1.0, "b" to 2.0, "c" to 3.0)
        val merged = RoomIcons.merged(known, listOf(company("a", 10.0), company("b", null)))
        assertEquals(mapOf("a" to 10.0, "c" to 3.0), merged)
    }

    @Test
    fun `invites, company rooms and archived rooms read their icon`() {
        val invite = ChatJson.decodeFromString<Me.Invite>("""{"book_id":"r1","title":"Vendas","inviter":"a@x.com","icon":1766000000000}""")
        assertEquals(1766000000000.0, invite.icon)
        val room = ChatJson.decodeFromString<CompanyRooms>("""{"rooms":[{"id":"r2","title":"Ops","icon":5}]}""").rooms.single()
        assertEquals(5.0, room.icon)
        val archived = ChatJson.decodeFromString<ArchivedList>(
            """{"books":[{"id":"r3","title":"Mine","icon":9}],"org":[{"id":"r4","title":"Org","icon":null,"member":0}]}""",
        )
        assertEquals(9.0, archived.books.single().icon)
        assertNull(archived.org.single().icon)
        // An older server sends no icon on `books`: none.
        assertNull(ChatJson.decodeFromString<ArchivedList>("""{"books":[{"id":"r5"}]}""").books.single().icon)
    }
}
