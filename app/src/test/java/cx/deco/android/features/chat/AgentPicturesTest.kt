package cx.deco.android.features.chat

import cx.deco.android.core.chat.RosterAgent
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** agents.picture: the roster's version → `/api/books/<room>/agent-avatar/<id>?v=` (web agentPictureOf). */
class AgentPicturesTest {
    private val origin = "https://chat.example.com/".toHttpUrl()

    @Test fun onlyAgentsWithAVersionHaveAPicture() {
        val roster = listOf(
            RosterAgent(email = "a@x", agentId = "a_1", avatar = 1766400000000.0),
            RosterAgent(email = "b@x", agentId = "a_2", avatar = null),
            RosterAgent(email = "c@x", agentId = null, avatar = 3.0),
        )
        assertEquals(
            mapOf("a_1" to "https://chat.example.com/api/books/room%201/agent-avatar/a_1?v=1766400000000"),
            AgentPictures.of(origin, "room 1", roster),
        )
    }
}
