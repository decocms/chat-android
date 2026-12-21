package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** profile.bot-card: a channel bot's id from its owner (shared/channelBot.ts channelBotId) and its card's line. */
class RoomBotTest {
    @Test fun aChannelBotsOwnerGivesItsId() {
        assertEquals("0123456789abcdef", RoomBot.idOf("bot-0123456789abcdef@channel.invalid"))
        assertNull(RoomBot.idOf("ana@x.com"))
        assertNull(RoomBot.idOf("bot-0123@channel.invalid"))
    }

    @Test fun theRoomsListDecodesWhoCreatedItAndWhen() {
        val bot = ChatJson.decodeFromString<RoomBot>(
            """{"id":"0123456789abcdef","agent_id":"a_1","name":"dex","url":"https://x","created_by":"u","created_by_name":"Ana","created_at":1700000000000,"status":"active","avatar_url":null}""",
        )
        assertEquals("Ana", bot.createdByName)
        assertEquals(1.7e12, bot.createdAt, 0.0)
    }
}
