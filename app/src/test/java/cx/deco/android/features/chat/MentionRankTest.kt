package cx.deco.android.features.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** composer.mentions: the @ list ranks as the web's mentionRank (decocms/chat web/features/composer/model.ts). */
class MentionRankTest {
    @Test fun theTiers() {
        // A person whose name is only the first name: the surname is only in the handle.
        val r = { q: String -> MentionRank.rank(q, "janedoe", listOf("Jane"), "jane@example.com") }
        assertEquals(0, r("janedoe"))
        assertEquals(1, r("jan"))
        assertEquals(4, r("do"))
        assertEquals(4, r("doe"))
        assertEquals(4, r("DOE"))
        assertNull("the email's domain never counts", r("example"))
        assertNull("one character matches only at a start", r("d"))
        assertEquals(1, r("j"))
        assertEquals(3, MentionRank.rank("smi", "mary", listOf("Mary"), "m.smith@example.com"))
    }

    @Test fun accentsAndCaseNeverCount() {
        val r = { q: String -> MentionRank.rank(q, "jsilva", listOf("João Silva"), "js@example.com") }
        assertEquals(2, r("joao"))
        assertEquals(2, r("JOÃO"))
        assertEquals(2, r("silva"))
        assertEquals(1, r("jsi"))
        assertEquals(4, r("ilva"))
    }

    @Test fun anAgentByItsFullFormOrName() {
        val r = { q: String -> MentionRank.rank(q, "janedoe-claude", listOf("Jane · claude", "claude"), "jane@example.com") }
        assertEquals(2, r("claude"))
        assertEquals(0, r("janedoeclaude"))
        assertEquals(4, r("doecl"))
    }

    @Test fun theRoomTag() {
        val r = { q: String -> MentionRank.rank(q, "room", listOf("todos na sala"), "") }
        assertEquals(0, r("room"))
        assertEquals(2, r("sala"))
        assertEquals(2, r("todos"))
    }

    @Test fun peopleFindsAPieceOfAHandleAndPutsItsStartFirst() {
        val members = listOf("vik@example.com", "jane@example.com", "kim@example.com")
        val handles = mapOf("vik@example.com" to "vikroe", "jane@example.com" to "janedoe", "kim@example.com" to "kimvik")
        val names = mapOf("vik@example.com" to "Vik", "jane@example.com" to "Jane", "kim@example.com" to "Kim")
        val people = { q: String -> MentionRank.people(q, members, { handles[it].orEmpty() }, { names[it].orEmpty() }) }
        assertEquals(listOf("jane@example.com"), people("ed"))
        assertEquals(listOf("jane@example.com"), people("doe"))
        assertEquals(listOf("vik@example.com", "kim@example.com"), people("vik"))
        assertEquals(listOf("kim@example.com"), people("k"))
        assertEquals(listOf("vik@example.com", "kim@example.com"), people("VÍK"))
        assertEquals(members, people(""))
    }
}
