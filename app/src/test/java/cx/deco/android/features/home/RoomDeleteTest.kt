package cx.deco.android.features.home

import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** navigation.room-delete: who is offered "Apagar sala" (web RoomMenu) and how a refusal reads. */
class RoomDeleteTest {
    private val room = Book("b1", "Sala", owner = "dex@deco.cx")

    @Test fun onlyTheOwnerSeesIt() {
        assertTrue(RoomDelete.offered(room, "dex@deco.cx"))
        assertTrue(RoomDelete.offered(room, "Dex@Deco.cx"))
        assertFalse(RoomDelete.offered(room, "ana@deco.cx"))
        assertFalse(RoomDelete.offered(room, null))
        // A room /api/me lists without an owner: nobody.
        assertFalse(RoomDelete.offered(room.copy(owner = null), "dex@deco.cx"))
        assertFalse(RoomDelete.offered(room.copy(owner = ""), ""))
    }

    @Test fun neverInADmOrAGroup() {
        assertFalse(RoomDelete.offered(room.copy(dm = true), "dex@deco.cx"))
        assertFalse(RoomDelete.offered(room.copy(group = true), "dex@deco.cx"))
    }

    @Test fun meReadsTheGroupMark() {
        // /api/me: `group: 1` on a group conversation (books.grp), absent elsewhere.
        val me = ChatJson.decodeFromString<Me>(
            """{"email":"dex@deco.cx","books":[{"id":"g1","owner":"dex@deco.cx","group":1},{"id":"b1","owner":"dex@deco.cx"}]}""",
        )
        assertEquals(listOf(false, true), me.books.map { RoomDelete.offered(it, me.email) })
    }

    @Test fun refusalsSayWhyInTheServersWords() {
        assertEquals(RoomDelete.Issue.NotOwner, RoomDelete.issue(ApiException(403, "x", "Só o dono da sala pode apagar a sala.")))
        assertEquals(RoomDelete.Issue.Conversation, RoomDelete.issue(ApiException(400, "x", "Uma conversa não pode ser apagada, só arquivada.")))
        assertEquals(RoomDelete.Issue.Gone, RoomDelete.issue(ApiException(404, "Sala não encontrada.", "Sala não encontrada.")))
        assertEquals(RoomDelete.Issue.Failed, RoomDelete.issue(ApiException(500, "HTTP 500")))
        assertEquals(RoomDelete.Issue.Failed, RoomDelete.issue(IOException("offline")))
    }

    @Test fun aServerWithoutTheRouteSaysSoNotGone() {
        // Before decocms/chat#1147 is deployed: Hono's bare 404 (no JSON `error`), or a 405.
        assertEquals(RoomDelete.Issue.Unavailable, RoomDelete.issue(ApiException(404, "HTTP 404")))
        assertEquals(RoomDelete.Issue.Unavailable, RoomDelete.issue(ApiException(405, "HTTP 405")))
    }
}
