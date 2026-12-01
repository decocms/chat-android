package cx.deco.android.features.agents

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomMachine
import cx.deco.android.core.chat.RoomPersona
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentsTest {
    private val now = 1_800_000_000_000L
    private val me = "dex@x"

    private fun msg(id: Long, author: String = me, agent: Boolean = false, ago: Long = 60_000, text: String = "faz isso", tag: String? = null) =
        Message(id = id, author = author, ts = (now - ago).toDouble(), text = text, kind = if (agent) "agent" else null, tag = tag)

    private fun ack(id: Long, status: String, email: String = me, ago: Long = 1_000) =
        Ack(msgId = id, email = email, who = "Claude", status = status, ts = (now - ago).toDouble())

    private fun state(messages: List<Message>, acks: List<Ack> = emptyList()) =
        RoomState(me = me, byId = messages.associateBy { it.id }, acks = acks)

    @Test fun queueHasYourOpenAsksOfTheLast48h() {
        val s = state(
            listOf(
                msg(1),
                msg(2),
                msg(3),
                msg(4),
                msg(5, author = "ana@x"),
                msg(6, agent = true),
                msg(7, ago = 49 * 3_600_000L),
                msg(8, tag = "reminder"),
                msg(9, text = "  "),
                msg(10),
            ),
            acks = listOf(ack(2, "doing"), ack(3, "blocked"), ack(4, "done"), ack(10, "doing", email = "ana@x"), ack(1, "dismissed").copy(msgId = 99)),
        )
        val q = Agents.queue(s, now)
        assertEquals(listOf(1L, 2L, 3L, 10L), q.map { it.message.id })
        assertEquals(
            listOf(Agents.QueueState.Queued, Agents.QueueState.Doing, Agents.QueueState.Blocked, Agents.QueueState.Queued),
            q.map { it.state },
        )
    }

    @Test fun dismissedLeavesTheQueue() {
        assertTrue(Agents.queue(state(listOf(msg(1)), listOf(ack(1, "dismissed"))), now).isEmpty())
        assertTrue(Agents.queue(state(listOf(msg(1)), listOf(ack(1, "idle"))), now).isEmpty())
    }

    private val listening = RoomAgent(email = me, who = "Claude", listening = true, agentId = "ag1", persona = "p1", delivery = true, name = "claude")

    @Test fun statusFollowsTheWebsOrder() {
        val s = state(listOf(msg(1)))
        fun status(room: AgentsRoom, st: RoomState = s) = Agents.summary(room, st, now)
        assertEquals(Agents.Status.None, status(AgentsRoom(claudeOn = true)).status)
        assertEquals(Agents.Status.Off, status(AgentsRoom(claudeOn = false, agents = listOf(listening))).status)
        assertEquals(Agents.Status.Listening, status(AgentsRoom(claudeOn = true, agents = listOf(listening))).status)
        assertEquals(Agents.Status.NotListening, status(AgentsRoom(claudeOn = true, agents = listOf(listening.copy(listening = false)))).status)
        val working = state(listOf(msg(1)), listOf(ack(1, "doing")))
        assertEquals(Agents.Status.Working, status(AgentsRoom(claudeOn = true, agents = listOf(listening)), working).status)
        val stale = state(listOf(msg(1)), listOf(ack(1, "doing", ago = Agents.FRESH_MS + 1)))
        assertEquals(Agents.Status.Listening, status(AgentsRoom(claudeOn = true, agents = listOf(listening)), stale).status)
        val blocked = state(listOf(msg(1)), listOf(ack(1, "blocked")))
        assertEquals(Agents.Status.Blocked, status(AgentsRoom(), blocked).status)
        // Someone else's agent is not yours.
        assertEquals(Agents.Status.None, status(AgentsRoom(claudeOn = true, agents = listOf(listening.copy(email = "ana@x")))).status)
        // "N na fila"
        assertEquals(1, status(AgentsRoom(claudeOn = true, agents = listOf(listening))).queued)
    }

    @Test fun anAgentWithoutAProcessStillCountsAsYours() {
        val room = AgentsRoom(personas = listOf(RoomPersona(id = "p1", name = "claude")))
        assertTrue(Agents.hasAgent(room, me))
        assertFalse(Agents.hasAgent(AgentsRoom(agents = listOf(listening.copy(email = "ana@x"))), me))
    }

    @Test fun mineListsAgentsThenSessionsWithTheirSwitch() {
        val context = RoomAgent.Context(tokens = 10.0, window = 100.0)
        val room = AgentsRoom(
            agents = listOf(
                listening.copy(context = context),
                RoomAgent(email = me, who = "Claude", repo = "site", agentId = "ag2", machine = "m1", delivery = false, seenAt = 1.0),
                RoomAgent(email = me, who = "Claude", agentId = "ag3", seenAt = 2.0),
                RoomAgent(email = me, who = "Claude", agentId = "ag4", machine = "sb_s1", listening = true, name = "dev"),
                RoomAgent(email = "ana@x", who = "Codex"),
            ),
            personas = listOf(
                RoomPersona(id = "p1", name = "claude", kind = "claude", machineName = "MacBook", online = true, on = true, listening = true),
                RoomPersona(id = "p2", name = "revisor", kind = "codex", machineName = "MacBook", online = true, on = true),
                RoomPersona(id = "p3", name = "off", online = true, on = false),
                RoomPersona(id = "p4", name = "away", online = false, on = true),
            ),
        )
        val rows = Agents.mine(room, me)
        assertEquals(listOf("p1", "p2", "p3", "p4", "ag2", "ag3", "ag4"), rows.map { it.key })
        assertEquals("Claude Code · MacBook", rows[0].detail)
        assertEquals("Codex · MacBook", rows[1].detail)
        assertEquals(context, rows[0].context)
        assertEquals(
            listOf(Agents.RowStatus.Listening, Agents.RowStatus.Opening, Agents.RowStatus.Off, Agents.RowStatus.Offline, Agents.RowStatus.Muted, Agents.RowStatus.Seen(2.0), Agents.RowStatus.Listening),
            rows.map { it.status },
        )
        assertEquals(Agents.Switch(persona = "p2"), rows[1].switch)
        assertEquals(Agents.Switch(machine = "m1"), rows[4].switch)
        assertFalse(rows[4].on)
        assertEquals(Agents.Switch(agent = "ag3"), rows[5].switch)
        assertEquals(Agents.Switch(machine = "sb_s1"), rows[6].switch)
        assertEquals("p1", rows[0].persona)
        assertNull(rows[5].persona)
        assertEquals(listOf("ana@x"), Agents.others(room, me).map { it.email })
    }

    @Test fun computersAndTheirKinds() {
        val mac = RoomMachine(id = "m1", kind = "herdr-app", kinds = mapOf("opencode" to "1", "claude" to "2", "mystery" to "3"))
        val room = AgentsRoom(machines = listOf(mac, RoomMachine(id = "sb_s1", kind = "sandbox")))
        assertEquals(listOf("m1"), Agents.computers(room).map { it.id })
        assertEquals(listOf("claude", "opencode"), Agents.kinds(mac))
        assertEquals(listOf("claude"), Agents.kinds(RoomMachine(id = "old")))
        assertEquals(listOf("claude"), Agents.kinds(null))
    }

    @Test fun metersShowOnlyWhatIsKnownAndNotYetReset() {
        val nowS = now / 1000.0
        val ctx = RoomAgent.Context(
            tokens = 150.0,
            window = 200.0,
            limits = mapOf("five_hour" to RoomAgent.Limit(p = 42.0, r = nowS + 3600), "seven_day" to RoomAgent.Limit(p = 90.0, r = nowS - 1)),
        )
        val meters = Agents.meters(ctx, nowS)
        assertEquals(listOf(Agents.MeterKind.Context, Agents.MeterKind.FiveHour), meters.map { it.kind })
        assertEquals(75.0, meters[0].percent, 0.0)
        assertNull(meters[0].resetAt)
        assertEquals(nowS + 3600, meters[1].resetAt!!, 0.0)
        assertTrue(Agents.meters(null).isEmpty())
        assertTrue(Agents.meters(RoomAgent.Context()).isEmpty())
        assertEquals(Agents.Tone.Ok, Agents.tone(59.9))
        assertEquals(Agents.Tone.Warn, Agents.tone(60.0))
        assertEquals(Agents.Tone.Bad, Agents.tone(80.0))
    }

    @Test fun namesAndThePrompt() {
        assertTrue(Agents.validName(""))
        assertTrue(Agents.validName("revisor-2"))
        assertFalse(Agents.validName("Revisor"))
        assertFalse(Agents.validName("-x"))
        assertFalse(Agents.validName("a b"))
        assertEquals(
            "Read https://chat.decocms.com/llms.txt and set up deco.chat for this project. Room: https://chat.decocms.com/b/r1",
            Agents.prompt("https://chat.decocms.com/", "r1"),
        )
        assertEquals("Codex", Agents.kindName("codex"))
        assertEquals("other", Agents.kindName("other"))
    }
}
