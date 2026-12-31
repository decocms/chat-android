package cx.deco.android.features.agents

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomMachine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** agents.add-dialog: what each computer offers, the free name after a clash, and the prompt's film. */
class AddAgentTest {
    private fun machine(id: String, online: Boolean = true, kinds: Map<String, String>? = mapOf("claude" to "2")) =
        RoomMachine(id = id, name = id, kind = "herdr-app", online = online, kinds = kinds)

    private fun kinds(card: Agents.WizardCard) = card.agents.filter { it.ok }.map { it.kind }

    @Test
    fun `every computer offers each agent it has, the ready ones first`() {
        val cards = Agents.wizardCards(
            listOf(
                machine("off", online = false),
                machine("empty", kinds = emptyMap()),
                machine("both", kinds = mapOf("codex" to "1", "claude" to "2")),
                machine("old", kinds = null),
                machine("codex", kinds = mapOf("codex" to "1")),
            ),
        )
        assertEquals(listOf("both", "old", "codex", "off", "empty"), cards.map { it.machine.id })
        assertEquals(listOf(listOf("claude", "codex"), listOf("claude"), listOf("codex")), cards.take(3).map(::kinds))
        assertEquals(Agents.CardState.Offline, cards[3].state)
        assertEquals(Agents.CardState.Empty, cards[4].state)
    }

    @Test
    fun `a name in use that the list does not show goes to the next one`() = runBlocking {
        val tried = mutableListOf<String>()
        val name = Agents.addWithFreeName("claude", setOf("claude")) {
            tried += it
            if (tried.size < 3) throw ApiException(409, "taken")
            null
        }
        assertEquals(listOf("claude-2", "claude-3", "claude-4"), tried)
        assertEquals("claude-4", name)
    }

    @Test
    fun `a clash is said after five names, another refusal at once`() = runBlocking {
        suspend fun tries(status: Int): Int {
            var n = 0
            val thrown = runCatching { Agents.addWithFreeName("codex", emptySet()) { n++; throw ApiException(status, "no") } }.exceptionOrNull()
            assertEquals(status, (thrown as ApiException).status)
            return n
        }
        assertEquals(5, tries(409))
        assertEquals(1, tries(400))
        assertEquals(1, tries(500))
    }

    @Test
    fun `your new agent is one more id`() {
        val before = AgentsRoom(mine = listOf(RoomAgentRow(id = "a_1", name = "claude")))
        val after = AgentsRoom(mine = before.mine!! + RoomAgentRow(id = "a_2", name = "codex"))
        assertEquals(setOf("a_2"), Agents.mineIds(after) - Agents.mineIds(before))
    }

    @Test
    fun `the short prompt points at llms txt and this room`() =
        assertEquals(
            "Read https://chat.decocms.com/llms.txt and set up deco.chat for this project. Room: https://chat.decocms.com/b/abc",
            Agents.connectPrompt("https://chat.decocms.com/", "abc"),
        )

    @Test
    fun `the film types the command, opens, types the prompt and connects`() {
        val prompt = "Read this"
        assertEquals(Tutorial.Frame("", false, "", false, 0), Tutorial.frame(0, prompt))
        assertEquals("cl", Tutorial.frame(700 + 240, prompt).command)
        val opened = Tutorial.frame(700 + 720 + 450, prompt)
        assertTrue(opened.opened)
        assertFalse(opened.sent)
        val sentAt = 700L + 720 + 450 + 900 + prompt.length * 28 + 600
        assertEquals(prompt, Tutorial.frame(sentAt - 1, prompt).typed)
        assertEquals(1, Tutorial.frame(sentAt, prompt).lines)
        assertEquals(2, Tutorial.frame(sentAt + 1400, prompt).lines)
        assertEquals(3, Tutorial.frame(Tutorial.length(prompt) - 1, prompt).lines)
    }
}
