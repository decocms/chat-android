package cx.deco.android.features.welcome

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Grant
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomMachine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** onboarding.welcome-chat: decocms/chat web/features/welcome/session.ts. */
class WelcomeSessionTest {
    /** The fake server never suspends: a launch runs to its end at once. */
    private val eager = CoroutineScope(Dispatchers.Unconfined)

    private class Store : WelcomeStore {
        val kept = mutableMapOf<String, String>()
        override fun read(key: String) = kept[key]
        override fun write(key: String, value: String) { kept[key] = value }
    }

    private class Server(var rooms: Map<String, AgentsRoom>) : WelcomeServer {
        val posts = mutableListOf<Pair<String, String>>()
        val added = mutableListOf<Triple<String, String, String>>()
        val turnedOn = mutableListOf<String>()
        override suspend fun smartInbox() = "inbox"
        override suspend fun agentsRoom(roomId: String) = rooms[roomId] ?: AgentsRoom()
        override suspend fun grants() = emptyList<Grant>()
        override suspend fun addAgent(roomId: String, machine: String, kind: String): String? { added += Triple(roomId, machine, kind); return "ana-claude" }
        override suspend fun turnOn(roomId: String, agent: String) { turnedOn += agent }
        override suspend fun post(roomId: String, text: String) { posts += roomId to text }
    }

    private val online = AgentsRoom(
        machines = listOf(RoomMachine(id = "m", name = "MacBook", online = true, kinds = mapOf("claude" to "2"))),
        mine = listOf(RoomAgentRow(id = "a", name = "ana-claude", kind = "claude", online = true)),
    )

    @Test fun progressIsKeptPerPerson() = runBlocking {
        val store = Store()
        val one = WelcomeSession("ana@x.com", store, Server(emptyMap()), eager, now = { 5 })
        one.pick("claude")
        val again = WelcomeSession("ana@x.com", store, Server(emptyMap()), eager)
        assertEquals("claude", again.state.value.progress.pick)
        assertEquals(5L, again.state.value.progress.pickedAt)
        assertEquals(null, WelcomeSession("bia@x.com", store, Server(emptyMap()), eager).state.value.progress.pick)
    }

    @Test fun landingCallsYourAgentWithYourRequest() = runBlocking {
        val server = Server(mapOf("inbox" to online, "r1" to AgentsRoom(mine = listOf(RoomAgentRow(id = "s", name = "ana-claude", kind = "claude", on = false)))))
        val session = WelcomeSession("ana@x.com", Store(), server, eager, now = { 10 })
        session.pick("claude")
        session.read()
        assertEquals("ana-claude", session.state.value.live.online)
        session.land(WelcomeModel.RoomRef("r1", "Q1"), made = true, idea = "q1") { "@$it oi" }
        assertTrue(session.state.value.progress.finished)
        assertEquals(listOf("s"), server.turnedOn)
        assertEquals(listOf("r1" to "@ana-claude oi"), server.posts)
        assertEquals("called", WelcomeLanding.current.value?.agent?.status)
    }

    @Test fun withNoSeatItIsMadeOnYourComputer() = runBlocking {
        val server = Server(mapOf("inbox" to online))
        val session = WelcomeSession("ana@x.com", Store(), server, eager)
        session.pick("claude")
        session.read()
        session.land(WelcomeModel.RoomRef("r2", "Site"), made = false, idea = "") { "@$it oi" }
        assertEquals(listOf(Triple("r2", "m", "claude")), server.added)
        assertEquals("called", WelcomeLanding.current.value?.agent?.status)
    }

    @Test fun skippedThereIsNoCallAndChatWelcomes() = runBlocking {
        val server = Server(emptyMap())
        val session = WelcomeSession("ana@x.com", Store(), server, eager)
        session.skip()
        session.land(WelcomeModel.RoomRef("r3", "X"), made = true, idea = "x", kickoff = null)
        assertEquals(emptyList<Pair<String, String>>(), server.posts)
        assertEquals(null, WelcomeLanding.current.value?.agent)
        assertEquals("r3", WelcomeLanding.current.value?.room)
    }

    /** "Conectar depois" while waiting (thread 84a670d1): the AI you picked stays, so the later connect opens on it. */
    @Test fun connectLaterKeepsThePick() = runBlocking {
        val store = Store()
        val session = WelcomeSession("ana@x.com", store, Server(emptyMap()), eager, now = { 7 })
        session.pick("codex")
        session.skip()
        assertEquals("codex", session.state.value.progress.pick)
        assertTrue(session.state.value.progress.skipped)
        val again = WelcomeSession("ana@x.com", store, Server(emptyMap()), eager)
        assertEquals("codex", again.state.value.progress.pick)
        assertTrue(again.state.value.progress.skipped)
    }

    @Test fun connectAddsThePickedAgentOnYourComputerInYourInbox() = runBlocking {
        val server = Server(mapOf("inbox" to online.copy(mine = emptyList())))
        val session = WelcomeSession("ana@x.com", Store(), server, eager)
        session.pick("claude")
        session.read()
        session.connect()
        assertEquals(listOf(Triple("inbox", "m", "claude")), server.added)
        assertEquals("idle", session.state.value.connecting)
    }
}
