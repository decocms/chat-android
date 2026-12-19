package cx.deco.android.features.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** room-sidebar.draft-row: the threads a list marks with "Rascunho: …" (web composer/drafts.ts `unsent`). */
class DraftsTest {
    @Test fun unsentIsOneLinePerThreadWithoutTheOpenOneOrBlanks() {
        Drafts.write = { it.run() }
        val room = "draftstest-room"
        Drafts.save(room, mapOf("main" to "oi\n\n  tudo   bem?", "t1" to "rascunho", "t2" to "   "))
        assertEquals(mapOf("main" to "oi tudo bem?", "t1" to "rascunho"), Drafts.unsent(room))
        assertEquals(mapOf("main" to "oi tudo bem?"), Drafts.unsent(room, except = "t1"))
        Drafts.save(room, emptyMap())
    }

    @Test fun aChangedDraftMovesTheRevision() {
        Drafts.write = { it.run() }
        val room = "draftstest-rev"
        val before = Drafts.changes.value
        Drafts.save(room, mapOf("t1" to "a"))
        assertTrue(Drafts.changes.value > before)
        val after = Drafts.changes.value
        Drafts.save(room, mapOf("t1" to "a"))
        assertEquals(after, Drafts.changes.value)
        Drafts.save(room, emptyMap())
    }
}
