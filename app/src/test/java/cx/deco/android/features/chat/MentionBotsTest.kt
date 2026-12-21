package cx.deco.android.features.chat

import cx.deco.android.core.chat.RosterAgent
import org.junit.Assert.assertEquals
import org.junit.Test

/** chat.channel-bots: the room's channel bots in the @ list by the roster's handle (decocms/chat#1378). */
class MentionBotsTest {
    private val roster = listOf(
        RosterAgent(email = "b@x", name = "Dex", kind = "channel", handle = "dex-bot"),
        RosterAgent(email = "c@x", name = "Status Page", kind = "channel"),
        RosterAgent(email = "ana@x", name = "claude", kind = "claude", agentId = "a_1", handle = "ana-claude"),
        RosterAgent(email = "d@x", name = "Old", kind = "channel", handle = "old", removed = true),
    )

    @Test fun aBotShowsByTheRostersHandle() {
        assertEquals(listOf("dex-bot", "statuspage"), Mentions.bots(roster, "@").map { it.first })
        assertEquals(listOf("dex-bot"), Mentions.bots(roster, "@dex").map { it.first })
    }

    @Test fun withoutAHandleItsNameIsFolded() {
        assertEquals(listOf("statuspage"), Mentions.bots(roster, "@status").map { it.first })
    }

    @Test fun agentsRemovedBotsAndThreadsAreNotBots() {
        assertEquals(emptyList<String>(), Mentions.bots(roster, "@ana").map { it.first })
        assertEquals(emptyList<String>(), Mentions.bots(roster, "@old").map { it.first })
        assertEquals(emptyList<String>(), Mentions.bots(roster, "#dex").map { it.first })
    }
}
