package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Arquivar sala" for everyone: web shared/roomArchive.ts archiveScopeOf and the room meta's `archived`. */
class RoomArchiveTest {
    @Test fun aRoomIsArchivedForEveryone_aConversationOnlyForYou() {
        assertEquals("room", RoomArchive.scopeOf("b1e9be13fb69"))
        assertEquals("me", RoomArchive.scopeOf("b1e9be13fb69", dm = true))
        assertEquals("me", RoomArchive.scopeOf("b1e9be13fb69", group = true))
        assertEquals("me", RoomArchive.scopeOf("dm0123456789abcdef0123"))
        assertEquals("me", RoomArchive.scopeOf("si0123456789abcdef0123"))
        assertEquals("me", RoomArchive.scopeOf("ch0123456789abcdef0123"))
    }

    @Test fun theMetaEventArchivesAndRestores_aTitleChangeKeepsIt() {
        fun meta(params: String) = RoomEvent.parse("""{"jsonrpc":"2.0","method":"meta","params":$params}""")!!
        val archived = RoomState(title = "Sala").apply(meta("""{"archived":{"at":1700000000000,"by":"a@deco.cx"}}"""), MAIN_THREAD)
        assertEquals(RoomArchived(1.7e12, "a@deco.cx"), archived.archived)
        assertEquals("Sala", archived.title)
        val renamed = archived.apply(meta("""{"title":"Nova"}"""), MAIN_THREAD)
        assertEquals("Nova", renamed.title)
        assertEquals(archived.archived, renamed.archived)
        assertNull(renamed.apply(meta("""{"archived":null}"""), MAIN_THREAD).archived)
    }
}
