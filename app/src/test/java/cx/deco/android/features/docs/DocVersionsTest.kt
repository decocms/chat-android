package cx.deco.android.features.docs

import cx.deco.android.core.chat.DocVersion
import cx.deco.android.core.chat.DocVersionText
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** documents.versions as the web's picker (web/features/documents/DocumentVersions.svelte). */
class DocVersionsTest {
    // Newest first, as RoomState keeps them; the server's ids are not the numbers people see.
    private val versions = listOf(DocVersion(id = 41, ts = 300.0), DocVersion(id = 17, ts = 200.0), DocVersion(id = 9, ts = 100.0))

    @Test fun aVersionIsNumberedByItsPlaceNewestHighest() {
        assertEquals(3, DocRules.versionNumber(versions, 41))
        assertEquals(2, DocRules.versionNumber(versions, 17))
        assertEquals(1, DocRules.versionNumber(versions, 9))
        assertNull(DocRules.versionNumber(versions, 5))
    }

    @Test fun whoWroteItIsNamedAsTheWeb() {
        val names = mapOf("ana@deco.cx" to "Ana")
        assertEquals(
            "Ana, Claude, editor ao vivo, tarefas, rui@deco.cx",
            DocRules.versionBy(listOf("ana@deco.cx", "agent", "yjs", "tasks", "rui@deco.cx"), { names[it] ?: it }, "Claude", "editor ao vivo", "tarefas"),
        )
    }

    @Test fun seeInTheChatGoesToTheDocsThreadAtThatMoment() {
        fun m(id: Long, thread: String) = Message(id = id, author = "a", ts = id.toDouble(), text = "", thread = thread)
        val messages = listOf(m(3, "e1"), m(5, MAIN_THREAD), m(7, "e1"), m(9, MAIN_THREAD), m(12, "e1"))
        // The newest message of the doc's thread up to msg_id 10 is 7, not main's 9 nor the later 12.
        assertEquals("e1" to 7L, DocRules.versionInChat(messages, "e1", 10))
        // The room's doc is the main conversation.
        assertEquals(MAIN_THREAD to 5L, DocRules.versionInChat(messages, "", 6))
        // Nothing before it: the version's own message id.
        assertEquals("e1" to 2L, DocRules.versionInChat(messages, "e1", 2))
        // An older server without msg_id: no button.
        assertNull(DocRules.versionInChat(messages, "e1", null))
    }

    /** Review of #94: the room's last `docVersion` counts only for the doc on screen (web: `docVersionOpen.epic === key`). */
    @Test fun anOpenedVersionShowsOnlyOverItsOwnDoc() {
        val v = DocVersionText(3, "e1", "# antes", listOf("ana@x"), 5.0)
        assertEquals(v, DocRules.openedVersion(v, 3, "e1"))
        assertNull(DocRules.openedVersion(v, 3, "e2"))
        assertNull(DocRules.openedVersion(v, 4, "e1"))
        assertNull(DocRules.openedVersion(null, 3, "e1"))
    }
}
