package cx.deco.android.features.welcome

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Grant
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomMachine
import cx.deco.android.features.welcome.WelcomeModel.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** onboarding.welcome-chat: decocms/chat web/features/welcome/model.ts (its model.test.ts cases). */
class WelcomeModelTest {
    private val start = listOf(Line.Guide("hi"), Line.Guide("what"), Line.Guide("ask"), Line.Connect)

    @Test fun beforeAPickTheGuideAsksWhichAi() {
        assertEquals(start, WelcomeModel.script(WelcomeModel.Progress(), WelcomeModel.NO_LIVE, "Pular"))
    }

    @Test fun aPickGivesThePromptAndWaits() {
        val p = WelcomeModel.Progress(pick = "codex", pickedAt = 1)
        assertEquals(start + listOf(Line.You("ChatGPT"), Line.Guide("webCopy"), Line.Prompt), WelcomeModel.script(p, WelcomeModel.NO_LIVE, "Pular"))
        // A computer of yours with it: one tap instead of the prompt.
        val machine = WelcomeModel.Live(machine = WelcomeModel.Live.Machine("m1", "MacBook"))
        assertEquals(start + listOf(Line.You("ChatGPT"), Line.Machine), WelcomeModel.script(p, machine, "Pular"))
    }

    @Test fun onlineTheGuideGoesOnToRoomsHowAndCreate() {
        val p = WelcomeModel.Progress(pick = "claude", pickedAt = 1)
        val live = WelcomeModel.Live(online = "claude")
        assertEquals(
            start + listOf(
                Line.You("Claude"), Line.Guide("webCopy"), Line.Prompt, Line.Guide("agentIn"), Line.Guide("showChat"),
                Line.Guide("roomsIn"), Line.Rooms, Line.Guide("roomsOpen"), Line.Org, Line.Guide("how"), Line.How,
                Line.Guide("createOrPick"), Line.Create,
            ),
            WelcomeModel.script(p, live, "Pular", WelcomeModel.Facts(2, 3)),
        )
        // Still reading the company's rooms: the guide waits.
        assertEquals(Line.Rooms, WelcomeModel.script(p, live, "Pular", WelcomeModel.Facts(2, null)).last())
    }

    @Test fun skippedWithNoRoomsItAsksForOneAndLands() {
        val p = WelcomeModel.Progress(skipped = true, landed = WelcomeModel.RoomRef("r1", "Q1"))
        assertEquals(
            start + listOf(
                Line.You("Pular"), Line.Guide("skipped"), Line.Guide("how"), Line.How, Line.Guide("createAsk"), Line.Create,
                Line.You("Q1"), Line.Guide("landing"),
            ),
            WelcomeModel.script(p, WelcomeModel.NO_LIVE, "Pular", WelcomeModel.Facts(0, 0)),
        )
    }

    /** "Conectar depois" while waiting (deco.chat thread 84a670d1): the pick stays, and the guide goes on as on a skip. */
    @Test fun connectLaterWhileWaitingKeepsThePickAndGoesOn() {
        val p = WelcomeModel.Progress(pick = "claude", pickedAt = 1, skipped = true)
        assertEquals(
            start + listOf(
                Line.You("Claude"), Line.Guide("webCopy"), Line.Prompt, Line.You("Conectar depois"), Line.Guide("skipped"),
                Line.Guide("roomsIn"), Line.Rooms, Line.Guide("how"), Line.How, Line.Guide("createOrPick"), Line.Create,
            ),
            WelcomeModel.script(p, WelcomeModel.NO_LIVE, "Conectar depois", WelcomeModel.Facts(1, 0)),
        )
        // On the one-tap Conectar card too.
        val machine = WelcomeModel.Live(machine = WelcomeModel.Live.Machine("m1", "MacBook"))
        assertEquals(
            start + listOf(Line.You("Claude"), Line.Machine, Line.You("Conectar depois"), Line.Guide("skipped"), Line.Guide("roomsIn"), Line.Rooms),
            WelcomeModel.script(p, machine, "Conectar depois", WelcomeModel.Facts(1, null)),
        )
    }

    @Test fun theSkipSaysConectarDepois() {
        assertEquals("Conectar depois", WelcomeCopy.text("pt", "skip"))
        assertEquals("Connect later", WelcomeCopy.text("en", "skip"))
    }

    @Test fun liveReadsTheMachineTheAgentAndTheGrants() {
        val agents = AgentsRoom(
            machines = listOf(
                RoomMachine(id = "s", name = "Sandbox", kind = "sandbox", online = true, kinds = mapOf("claude" to "1")),
                RoomMachine(id = "m", name = "MacBook", online = true, kinds = mapOf("claude" to "2.0")),
            ),
            mine = listOf(RoomAgentRow(id = "a", name = "ana-claude", kind = "claude", online = false)),
        )
        val live = WelcomeModel.liveOf("claude", 1_000, agents, emptyList(), 2_000)
        assertEquals(WelcomeModel.Live.Machine("m", "MacBook"), live.machine)
        assertNull(live.online)
        assertTrue(WelcomeModel.liveOf("claude", 1_000, agents, emptyList(), 1_000 + WelcomeModel.LATE_MS + 1).late)
        val online = agents.copy(mine = listOf(RoomAgentRow(id = "a", name = "ana-claude", kind = "claude", online = true)))
        assertEquals("ana-claude", WelcomeModel.liveOf("claude", 1_000, online, emptyList(), 2_000).online)
        // A new grant not used yet is connecting; used, it is in.
        val fresh = Grant(id = "g", connectedAt = 1_500.0)
        assertTrue(WelcomeModel.liveOf("claude", 1_000, null, listOf(fresh), 2_000).connecting)
        assertEquals("claude", WelcomeModel.liveOf("claude", 1_000, null, listOf(fresh.copy(usedAt = 1_600.0)), 2_000).online)
        assertEquals(WelcomeModel.NO_LIVE, WelcomeModel.liveOf(null, 0, agents, emptyList(), 0))
    }

    @Test fun theGuidePausesAsIfYouReadTheLineBefore() {
        assertEquals(600L + 25 * 4, WelcomeModel.lineDelay(Line.Guide("what"), "one two three four"))
        assertEquals(1600L, WelcomeModel.lineDelay(Line.Guide("what"), "w ".repeat(100)))
        assertEquals(1600L + 1000, WelcomeModel.lineDelay(Line.Guide("how"), "w ".repeat(100)))
        assertEquals(150L, WelcomeModel.lineDelay(Line.You("x")))
        assertEquals(250L, WelcomeModel.lineDelay(Line.Prompt))
        assertEquals(0L, WelcomeModel.lineDelay(Line.Guide("how"), "x", reduced = true))
    }

    @Test fun theSuggestedTitleIsWhatItIsAbout() {
        assertEquals("Lançamento do Q1", WelcomeModel.suggestTitle("lançamento do Q1, com a bia@empresa.com"))
        assertEquals("Site novo", WelcomeModel.suggestTitle("site novo com o time"))
        assertEquals("", WelcomeModel.suggestTitle("   "))
        assertEquals(48, WelcomeModel.suggestTitle("a".repeat(80)).length)
    }

    @Test fun roomCardsAreYourRoomsNewestFirst() {
        val books = listOf(
            Book(id = "r1", title = "A", updatedAt = 1.0), Book(id = "r2", title = "B", updatedAt = 3.0),
            Book(id = "d", title = "DM", dm = true, updatedAt = 9.0), Book(id = "si0123456789abcdef0123", title = "Inbox", updatedAt = 9.0),
            Book(id = "r3", updatedAt = 2.0), Book(id = "r4", updatedAt = 0.5), Book(id = "r5", updatedAt = 0.1),
        )
        assertEquals(listOf("r2", "r3", "r1", "r4"), WelcomeModel.roomCards(books).map { it.id })
    }

    @Test fun theCopyFillsItsPlaceholders() {
        assertEquals("Oi, Ana! Eu sou o @chat e estou em toda sala do deco.chat.", WelcomeCopy.text("pt", "hi", mapOf("name" to "Ana")))
        assertEquals("Waiting for your Claude…", WelcomeCopy.text("en", "waiting", mapOf("client" to "Claude")))
        assertEquals("{count} pessoas", WelcomeCopy.text("pt", "people"))
    }
}
