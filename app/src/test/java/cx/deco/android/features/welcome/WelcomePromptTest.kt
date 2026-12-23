package cx.deco.android.features.welcome

import cx.deco.android.core.chat.ChatJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The prompts are the web's, byte for byte (decocms/chat web/features/welcome/prompt.ts, #1657). web-prompts.json is
 * the web's own output (`welcomePrompt` run with bun): `inapp-room|noroom-<lang>-<agent>-e|n` = in the app, room "r1"
 * or none, email "ana@x.test" or ""; `first-<lang>-<agent>` = the first run with "Ana Lima" / ana@x.test.
 */
class WelcomePromptTest {
    private val origin = "https://chat.decocms.com"
    private val web: Map<String, String> by lazy {
        val text = javaClass.getResource("/welcome/web-prompts.json")!!.readText()
        ChatJson.parseToJsonElement(text).let { it as JsonObject }.mapValues { it.value.jsonPrimitive.content }
    }

    @Test fun theInAppPromptIsTheWebsByteForByte() {
        var n = 0
        for (lang in listOf("pt", "en")) for (agent in listOf("claude", "codex")) for (email in listOf("ana@x.test", "")) {
            val e = if (email.isEmpty()) "n" else "e"
            assertEquals("room $lang/$agent/$e", web.getValue("inapp-room-$lang-$agent-$e"), WelcomePrompt.inApp(agent, lang, origin, email, "r1"))
            assertEquals("noroom $lang/$agent/$e", web.getValue("inapp-noroom-$lang-$agent-$e"), WelcomePrompt.inApp(agent, lang, origin, email, null))
            n += 2
        }
        assertEquals(16, n)
    }

    @Test fun theFirstRunPromptIsTheWebsByteForByte() {
        for (lang in listOf("pt", "en")) for (agent in listOf("claude", "codex")) {
            assertEquals("$lang/$agent", web.getValue("first-$lang-$agent"), WelcomePrompt.of(agent, lang, origin, "Ana Lima", "ana@x.test"))
        }
    }

    @Test fun theInAppPromptListensInTheRoomAndNeverTakes() {
        val p = WelcomePrompt.inApp("claude", "pt", origin, "ana@x.test", "a6879c369533")
        assertTrue(p.startsWith("Oi! Sou ana@x.test e já uso o deco.chat (https://chat.decocms.com) com o meu time"))
        assertTrue(p.contains("deco-chat listen --room a6879c369533 --model"))
        assertTrue(p.contains("na sala https://chat.decocms.com/b/a6879c369533"))
        assertTrue(p.contains("NÃO use `--take`"))
        assertFalse(p.contains("Room: "))
    }

    @Test fun theAgentIsTheOnePickedInTheWelcomeElseClaude() {
        val store = object : WelcomeStore {
            val map = mutableMapOf<String, String>()
            override fun read(key: String) = map[key]
            override fun write(key: String, value: String) { map[key] = value }
        }
        assertEquals("claude", WelcomePrompt.pickedAgent(store, "ana@x.test"))
        store.write(WelcomeModel.progressKey("ana@x.test"), ChatJson.encodeToString(WelcomeModel.Progress.serializer(), WelcomeModel.Progress(pick = "codex")))
        assertEquals("codex", WelcomePrompt.pickedAgent(store, "ana@x.test"))
        assertEquals("claude", WelcomePrompt.pickedAgent(store, "bia@x.test"))
        assertEquals("claude", WelcomePrompt.pickedAgent(store, ""))
    }
}
