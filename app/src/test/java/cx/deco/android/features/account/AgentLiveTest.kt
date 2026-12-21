package cx.deco.android.features.account

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentUsage
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.CallableAgent
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** profile.agent-card: decocms/chat web/features/profile/agentLive.ts. */
class AgentLiveTest {
    private val now = 10_000_000L
    private val room = AgentsRoom(
        agents = listOf(RoomAgent(email = "ana@x", who = "claude-opus-4-5", name = "claude", agentId = "c1", seenAt = 9_000_000.0, listening = true, context = RoomAgent.Context(50_000.0, 200_000.0))),
        machines = listOf(RoomMachine(id = "m1", name = "MacBook")),
        callable = listOf(CallableAgent(id = "a_1", name = "claude", email = "ana@x", source = "agent", kind = "claude", machine = "m1", on = true, listening = true, process = "c1")),
        mine = listOf(RoomAgentRow(id = "a_1", name = "claude", machine = "m1", on = true, usage = AgentUsage(account = AgentUsage.Account("ana@corp.com", plan = "max 5x")))),
    )

    @Test fun whatTheRoomKnowsOfAnAgent() {
        val acks = listOf(Ack(msgId = 7, email = "ana@x", status = "doing", ts = (now - 60_000).toDouble(), note = "revisando o PR", name = "claude"))
        val live = AgentLive.of(room, acks, mapOf(7L to Message(id = 7, thread = "e1")), me = "ana@x", now = now, owner = "ana@x", name = "claude")!!
        assertEquals("claude-opus-4-5", live.model)
        assertEquals(true, live.on)
        assertTrue(live.listening)
        assertTrue(live.working)
        assertEquals("MacBook", live.machine)
        assertEquals(AgentLive.Task("revisando o PR", 7, "e1"), live.task)
        assertEquals("a_1", live.id)
        assertEquals(AgentLive.Account("ana@corp.com", null, "Max 5x"), AgentLive.account(live.usage))
        assertEquals(25, AgentLive.contextPercent(live.context!!.tokens!!, live.context!!.window!!))
    }

    @Test fun someoneElsesAgentHasNoSwitchUsageOrStaleTask() {
        val acks = listOf(Ack(msgId = 7, email = "ana@x", status = "doing", ts = (now - AgentLive.DOING_MS - 1).toDouble(), name = "claude"))
        val live = AgentLive.of(room, acks, emptyMap(), me = "bia@x", now = now, owner = "ana@x", name = "claude")!!
        assertNull(live.task)
        assertNull(live.id)
        assertNull(live.usage)
        assertNull(AgentLive.of(room, emptyList(), emptyMap(), "bia@x", now, "ana@x", "codex"))
        assertNull(AgentLive.of(null, emptyList(), emptyMap(), "bia@x", now, "ana@x", "claude"))
    }

    @Test fun namesAndModels() {
        assertEquals("ana-claude", AgentLive.fullName("claude", AgentLive.ownerHandle("Ana@x.com", null)))
        assertEquals("bruna-claude-2", AgentLive.fullName("claude-2", AgentLive.ownerHandle("b@x", "Bruna")))
        assertEquals("Claude Opus 4.5", AgentLive.prettyModel("claude-opus-4-5-20251101"))
        assertEquals("gpt-5", AgentLive.prettyModel("gpt-5"))
    }
}
