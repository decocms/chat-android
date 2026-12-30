package cx.deco.android.features.rooms

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.CallableAgent
import cx.deco.android.core.chat.RosterAgent
import cx.deco.android.core.ui.Tint
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.features.account.AgentLive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Ícone da sala" (decocms/chat#1759): the ideas word for word as the web's, the banner's rules, the agent request. */
class RoomIconIdeasTest {
    private fun line(ideas: List<RoomIconIdeas.Idea>) =
        ideas.joinToString("|") { "${it.kind.name.lowercase()}:${it.text}:${it.tint.id}" }

    /**
     * `room_icon_ideas.json` is what decocms/chat's `iconIdeas` answered (tools/room-icon-ideas/fixture.sh, run with bun
     * on ac9e4e00): 540 name / color / round cases, every keyword of the emoji table, accents, CJK, one word and none.
     */
    @Test fun sameIdeasAsTheWeb() {
        val text = javaClass.classLoader!!.getResource("room_icon_ideas.json")!!.readText()
        val cases = Json.parseToJsonElement(text).jsonArray
        assertTrue(cases.size >= 500)
        val wrong = cases.mapNotNull { case ->
            val row = case as JsonArray
            val title = row[0].jsonPrimitive.content
            val tint = row[1].jsonPrimitive.contentOrNull
            val round = row[2].jsonPrimitive.int
            val want = row[3].jsonPrimitive.content
            val got = line(RoomIconIdeas.ideas(title, tint, round))
            if (got == want) null else "\"$title\" $tint $round: want $want, got $got"
        }
        assertEquals(wrong.take(5).joinToString("\n"), 0, wrong.size)
    }

    @Test fun initials() {
        assertEquals("AC", RoomIconIdeas.initials("Aurora Casa · lançamento"))
        assertEquals("Fi", RoomIconIdeas.initials("Financeiro"))
        assertEquals("PM", RoomIconIdeas.initials("Plano de marketing")) // "de" is a small word
        assertEquals("ÉC", RoomIconIdeas.initials("ética e compliance"))
        assertEquals("#", RoomIconIdeas.initials("  ·  "))
        assertEquals("#", RoomIconIdeas.initials("the of and"))
        assertEquals("B", RoomIconIdeas.initials("a b")) // "a" is small too
    }

    @Test fun emojiFromTheNameFirst() {
        val emojis = RoomIconIdeas.emojis("Lançamento da loja")
        assertEquals(listOf("🚀", "🛍️"), emojis.take(2))
        // then the twelve for any room, each once
        assertEquals(14, emojis.size)
        assertEquals(emojis.size, emojis.toSet().size)
    }

    @Test fun moreIdeasChangeEmojiAndColors() {
        val first = RoomIconIdeas.ideas("Produto", "pink", 0)
        val next = RoomIconIdeas.ideas("Produto", "pink", 1)
        assertEquals(listOf(RoomIconIdeas.Kind.Emoji, RoomIconIdeas.Kind.Initials, RoomIconIdeas.Kind.Emoji), first.map { it.kind })
        // round 0: the initials on the room's own color; each idea on another color
        assertEquals(Tint.PINK, first[1].tint)
        assertEquals(3, first.map { it.tint }.toSet().size)
        assertNotEquals(first[0].text, next[0].text)
        assertNotEquals(first.map { it.tint }, next.map { it.tint })
        assertEquals(first[1].text, next[1].text)
    }

    @Test fun inkReadsOnEveryRoomColor() {
        Tint.entries.forEach { t ->
            assertEquals(t.name, if (t == Tint.PURPLE) DecoColors.roomTintForeground else DecoColors.roomTintInk, t.ink)
        }
    }

    private val now = 1_767_000_000_000L
    private fun room(
        owner: String? = "ana@x",
        created: Double = (now - 3_600_000).toDouble(),
        icon: Double? = null,
        dm: Boolean = false,
        group: Boolean = false,
    ) = Book(id = "r1", title = "Produto", owner = owner, createdAt = created, icon = icon, dm = dm, group = group)

    @Test fun bannerOnlyForTheOwnerOfANewRoomWithNoIcon() {
        assertTrue(RoomIconIdeas.showsHint(room(), "ana@x", now, hidden = false))
        assertFalse("someone else", RoomIconIdeas.showsHint(room(), "bia@x", now, hidden = false))
        assertFalse("signed out", RoomIconIdeas.showsHint(room(), null, now, hidden = false))
        assertFalse("✕", RoomIconIdeas.showsHint(room(), "ana@x", now, hidden = true))
        assertFalse("has an icon", RoomIconIdeas.showsHint(room(icon = 3.0), "ana@x", now, hidden = false))
        assertFalse("a DM", RoomIconIdeas.showsHint(room(dm = true), "ana@x", now, hidden = false))
        assertFalse("a group", RoomIconIdeas.showsHint(room(group = true), "ana@x", now, hidden = false))
        assertFalse("no room", RoomIconIdeas.showsHint(null, "ana@x", now, hidden = false))
        assertFalse("unknown age", RoomIconIdeas.showsHint(room(created = 0.0), "ana@x", now, hidden = false))
        assertFalse("from the future", RoomIconIdeas.showsHint(room(created = (now + 60_000).toDouble()), "ana@x", now, hidden = false))
        val week = RoomIconIdeas.HINT_MS
        assertTrue("last minute", RoomIconIdeas.showsHint(room(created = (now - week + 60_000).toDouble()), "ana@x", now, hidden = false))
        assertFalse("7 days", RoomIconIdeas.showsHint(room(created = (now - week).toDouble()), "ana@x", now, hidden = false))
    }

    @Test fun closeHidesForThatPersonAndRoomOnly() {
        var stored: String? = null
        val store = IconHintStore({ stored }, { stored = it })
        assertFalse(store.hidden("ana@x", "r1"))
        store.hide("ana@x", "r1")
        assertTrue(store.hidden("ana@x", "r1"))
        assertFalse(store.hidden("bia@x", "r1"))
        assertFalse(store.hidden("ana@x", "r2"))
        // the newest 200 only
        repeat(IconHintStore.KEEP) { store.hide("ana@x", "room$it") }
        assertFalse(store.hidden("ana@x", "r1"))
        assertTrue(store.hidden("ana@x", "room199"))
        // stored text that is not a list: nothing hidden, and the next ✕ starts a new list
        stored = "{oops"
        assertFalse(store.hidden("ana@x", "room199"))
        store.hide("ana@x", "r9")
        assertTrue(store.hidden("ana@x", "r9"))
    }

    private val me = "ana@x"
    private fun agent(id: String, on: Boolean = true, listening: Boolean = false, email: String = me, name: String = "claude") =
        CallableAgent(id = id, name = name, email = email, source = "agent", on = on, listening = listening)

    @Test fun requestGoesToYourAgentThatIsOnListeningFirst() {
        val room = AgentsRoom(
            callable = listOf(
                agent("a1", name = "claude"),
                agent("a2", name = "codex", listening = true),
                agent("b1", email = "bia@x", listening = true),
                agent("a3", on = false, listening = true),
            ),
            roster = listOf(
                RosterAgent(email = me, name = "claude", agentId = "a1", handle = "ana-claude"),
                RosterAgent(email = me, name = "codex", agentId = "a2", handle = "ana-codex"),
            ),
        )
        assertEquals("ana-codex", RoomIconIdeas.requestAgentTag(room, me))
        // a removed roster row is not its handle: the full form instead
        val removed = room.copy(roster = listOf(RosterAgent(email = me, name = "codex", agentId = "a2", handle = "old", removed = true)))
        assertEquals(AgentLive.fullName("codex", AgentLive.ownerHandle(me, null)), RoomIconIdeas.requestAgentTag(removed, me))
        assertEquals("ana-codex", RoomIconIdeas.requestAgentTag(removed, me))
        // none of yours on: no request
        assertNull(RoomIconIdeas.requestAgentTag(AgentsRoom(callable = listOf(agent("a3", on = false), agent("b1", email = "bia@x"))), me))
    }

    @Test fun requestText() {
        assertEquals(
            "@ana-claude cria 3 opções de ícone pra esta sala (\"Produto\"): quadradas, PNG de 256 px, até 256 KB cada, desenhadas aí na minha máquina. Envia as 3 aqui e me pede pra escolher; quando eu escolher, aplica com set_room_icon (file_id).",
            RoomIconIdeas.requestText(en = false, tag = "ana-claude", title = " Produto "),
        )
        assertEquals(
            "@ana-claude make 3 icon options for this room (\"this room\"): square, 256 px PNG, at most 256 KB each, drawn on my machine. Upload the 3 here and ask me to pick one; when I pick, set it with set_room_icon (file_id).",
            RoomIconIdeas.requestText(en = true, tag = "ana-claude", title = "  "),
        )
        assertTrue(RoomIconIdeas.requestText(en = false, tag = "x", title = "").contains("(\"esta sala\")"))
    }

    @Test fun newRoomTitleIsTheFirstLine() {
        assertEquals("Lançar o app", RoomIconIdeas.draftTitle("  Lançar o app\ncom a ana@x"))
        assertEquals(120, RoomIconIdeas.draftTitle("x".repeat(300)).length)
    }
}
