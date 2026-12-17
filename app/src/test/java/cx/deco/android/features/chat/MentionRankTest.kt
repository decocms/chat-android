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

    /** The table of decocms/chat scripts/composer.test.ts "mentionRank: the cases each client's port copies". */
    @Test fun thePortCases() {
        val jdoe = Triple("janedoe", "Jane", "jane@example.com")
        val carlos = Triple("carlos", "Carlos", "c@example.com")
        val joao = Triple("jsilva", "João Silva", "js@example.com")
        val soren = Triple("soren", "Søren Ørsted", "so@example.com")
        val cases = listOf(
            Triple("a-", carlos, null), // `.`, `_` and `-` do not count toward the two characters
            Triple("j.", jdoe, 1),
            Triple("o.", jdoe, null),
            Triple("oe", jdoe, 4),
            Triple("", jdoe, 0), // nothing typed: every row
            Triple("李", jdoe, null), // typed text that folds to nothing: no row
            Triple("ø", soren, null),
            Triple("joa\u0303o", joao, 2), // NFD typed, NFC name
            Triple("orsted", soren, null), // `ø` is dropped, not folded to `o`
            Triple("rsted", soren, 2), // and it starts a word
            Triple("ørsted", soren, 2),
            Triple("ren", soren, 2),
        )
        for ((typed, row, want) in cases) {
            assertEquals(typed, want, MentionRank.rank(typed, row.first, listOf(row.second), row.third))
        }
    }

    @Test fun peopleFindsAPieceOfAHandleAndPutsItsStartFirst() {
        // kim first: `vik` must sort vik (a handle start) above kim (a piece inside the handle).
        val members = listOf(
            "me@example.com", "kim@example.com", "vik@example.com", "jane@example.com", "ann@example.com", "mary@example.com",
        )
        val handles = mapOf(
            "me@example.com" to "me", "vik@example.com" to "vikroe", "jane@example.com" to "janedoe",
            "kim@example.com" to "kimvik", "ann@example.com" to "ann-smith", "mary@example.com" to "mary",
        )
        val names = mapOf(
            "me@example.com" to "Me", "vik@example.com" to "Vik", "jane@example.com" to "Jane",
            "kim@example.com" to "Kim", "ann@example.com" to "Ann", "mary@example.com" to "Mary Smith",
        )
        val people = { q: String ->
            MentionRank.people(q, members, "me@example.com", { handles[it].orEmpty() }, { names[it].orEmpty() })
        }
        assertEquals(listOf("jane@example.com"), people("ed"))
        assertEquals(listOf("jane@example.com"), people("doe"))
        assertEquals(listOf("vik@example.com", "kim@example.com"), people("vik"))
        assertEquals(listOf("vik@example.com", "kim@example.com"), people("VÍK"))
        assertEquals("a tie keeps the members' order", listOf("kim@example.com", "vik@example.com"), people("ik"))
        assertEquals(listOf("kim@example.com"), people("k"))
        assertEquals("`-` does not count as a character", listOf("kim@example.com"), people("k-"))
        assertEquals("text that folds to nothing lists no one", emptyList<String>(), people("李"))
        // A word of the name (2, "Mary Smith") before a word of the handle (3, "ann-smith"), whatever the order.
        assertEquals(listOf("mary@example.com", "ann@example.com"), people("smi"))
        assertEquals("you are not in your own list", members.drop(1), people(""))
    }
}
