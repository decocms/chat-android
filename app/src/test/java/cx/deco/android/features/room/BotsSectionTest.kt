package cx.deco.android.features.room

import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.RoomBot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** profile.bot-card's "Gerenciar" target: web hooks/BotsSection.svelte and botsApi.ts. */
class BotsSectionTest {
    @Test fun aBotUrlIsHttpsOn443() {
        assertFalse(Bots.urlProblem("https://example.com/deco"))
        assertFalse(Bots.urlProblem("https://example.com:443/events/{bot_id}"))
        assertFalse(Bots.urlProblem("https://example.com/e?id={bot_id}"))
        assertTrue(Bots.urlProblem("http://example.com/deco"))
        assertTrue(Bots.urlProblem("https://example.com:8443/deco"))
        assertTrue(Bots.urlProblem("https://{bot_id}.example.com/"))
        assertTrue(Bots.urlProblem("not a url"))
    }

    @Test fun aTakenHandleSaysWhoAndASuggestion() {
        val e = ApiException(409, "handle_taken", "handle_taken", """{"error":"handle_taken","taken_by":"person","handle":"dex","suggestion":"dex-bot"}""")
        assertEquals(Bots.Taken("person", "dex", "dex-bot"), Bots.taken(e))
        assertNull(Bots.taken(ApiException(400, "bad", "bad")))
    }

    @Test fun theInstallAnswerCarriesTheSecretsOnce() {
        val bot = ChatJson.decodeFromString<RoomBot>(
            """{"id":"0123456789abcdef","agent_id":"a_1","name":"dex-bot","url":"https://x","created_by":"u","created_at":1,"status":"active","avatar_url":null,"token":"tok","signing_secret":"sec","asked":"dex"}""",
        )
        assertEquals("tok", bot.token)
        assertEquals("sec", bot.signingSecret)
        assertEquals("dex", bot.asked)
    }
}
