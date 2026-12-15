package cx.deco.android.features.agents

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.CallableAgent
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomMachine
import cx.deco.android.core.chat.RoomPersona
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import cx.deco.android.core.chat.PlanUsage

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

    @Test fun roomAgentsAreYourRowsWithTheirOwnSwitch() {
        val context = RoomAgent.Context(tokens = 10.0, window = 100.0)
        val room = AgentsRoom(
            agents = listOf(
                RoomAgent(email = me, who = "Claude", agentId = "c1", agent = "a_1", listening = true, context = context),
                RoomAgent(email = me, who = "Claude", agentId = "c9", repo = "site", seenAt = 3.0),
                RoomAgent(email = "ana@x", who = "Codex"),
            ),
            mine = listOf(
                RoomAgentRow(id = "a_1", name = "claude", kind = "claude", machine = "m1", machineName = "MacBook", managed = true, online = true, on = true, listening = true, process = "c1"),
                RoomAgentRow(id = "a_2", name = "codex", kind = "codex", machine = "m1", machineName = "MacBook", managed = true, online = true, on = true),
                RoomAgentRow(id = "a_3", name = "off", online = true, on = false),
                RoomAgentRow(id = "a_4", name = "away", machineName = "Mini", online = false, on = true),
            ),
        )
        val rows = Agents.mine(room, me)
        // c1 runs a_1, so it is not a session of its own; c9 runs nothing and stays one.
        assertEquals(listOf("a_1", "a_2", "a_3", "a_4", "c9"), rows.map { it.key })
        assertEquals("Codex · MacBook", rows[1].detail)
        assertEquals(context, rows[0].context)
        assertEquals(
            listOf(Agents.RowStatus.Listening, Agents.RowStatus.Opening, Agents.RowStatus.Off, Agents.RowStatus.Offline, Agents.RowStatus.Seen(3.0)),
            rows.map { it.status },
        )
        assertEquals(Agents.Switch(agent = "a_2"), rows[1].switch)
        assertTrue(rows[0].roomAgent && rows[0].persona == "a_1")
        assertFalse(rows[4].roomAgent)
        assertNull(rows[4].persona)
        assertTrue(Agents.hasAgent(AgentsRoom(mine = listOf(RoomAgentRow(id = "a_1"))), me))
        assertEquals(Agents.Status.Listening, Agents.summary(room.copy(claudeOn = true), state(emptyList()), now).status)
    }

    @Test fun wizardCardsReadyFirstThenOfflineAndEmpty() {
        val cards = Agents.wizardCards(
            listOf(
                RoomMachine(id = "off", name = "Mini", online = false, seenAt = 1.0, kinds = mapOf("claude" to "2.0.9")),
                RoomMachine(id = "empty", name = "Linux", online = true, kinds = emptyMap()),
                RoomMachine(id = "sb_1", name = "dev", kind = "sandbox", online = true),
                RoomMachine(id = "mac", name = "MacBook", online = true, kinds = mapOf("claude" to "2.1.334", "codex" to "0.171.0", "agy" to "1")),
                RoomMachine(id = "old", name = "192.168.15.6", online = true),
                RoomMachine(id = "half", name = "iMac", online = true, kinds = mapOf("codex" to "0.9")),
            ),
        )
        assertEquals(listOf("mac", "old", "half", "off", "empty"), cards.map { it.machine.id })
        assertEquals(
            listOf(Agents.CardState.Ready, Agents.CardState.Ready, Agents.CardState.Ready, Agents.CardState.Offline, Agents.CardState.Empty),
            cards.map { it.state },
        )
        // Only the kinds the runner opens, each with its version.
        val mac = cards[0]
        assertEquals(listOf(Agents.WizardAgent("claude", "2.1.334", true), Agents.WizardAgent("codex", "0.171.0", true)), mac.agents)
        // An older app says nothing: Claude Code assumed (no version), Codex not installed.
        val old = cards[1]
        assertTrue(old.oldApp)
        assertEquals(listOf(Agents.WizardAgent("claude", "", true), Agents.WizardAgent("codex", null, false)), old.agents)
        assertEquals(Agents.WizardAgent("claude", null, false), cards[2].agents[0])
        // Offline: what it had, none of it usable.
        assertEquals(listOf("2.0.9", null), cards[3].agents.map { it.version })
        assertTrue(cards[3].agents.none { it.ok })
        assertFalse(cards[4].oldApp)
        assertTrue(Agents.wizardCards(listOf(RoomMachine(id = "sb_1", kind = "sandbox"))).isEmpty())
    }

    @Test fun wizardNamesAndLabels() {
        assertEquals("claude", Agents.freeName("claude", emptyList()))
        assertEquals("claude-3", Agents.freeName("claude", listOf("claude", "claude-2", "codex")))
        assertEquals("codex", Agents.freeName("codex", listOf("claude")))
        val room = AgentsRoom(
            mine = listOf(RoomAgentRow(id = "a_1", name = "claude")),
            callable = listOf(
                CallableAgent(id = "x", name = "claude-2", email = me),
                CallableAgent(id = "y", name = "claude-3", email = "ana@x"),
            ),
        )
        assertEquals(setOf("claude", "claude-2"), Agents.takenNames(room, me))
        assertEquals("claude-3", Agents.freeName("claude", Agents.takenNames(room, me)))
        assertEquals("Computador", Agents.machineLabel("192.168.15.6", "Computador"))
        assertEquals("Computador", Agents.machineLabel("localhost", "Computador"))
        assertEquals("MacBook do Dex", Agents.machineLabel("MacBook do Dex", "Computador"))
        assertEquals(Agents.AddError.Taken, Agents.addError(409))
        assertEquals(Agents.AddError.BadName, Agents.addError(400))
        assertEquals(Agents.AddError.Failed, Agents.addError(500))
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

    @Test fun planProjectionUsesTheReadingAndRejectsResetOrStaleWindows() {
        val t = now / 1000.0
        val window = PlanUsage.Window(20.0, t + 9000)
        val sample = PlanUsage(now.toDouble(), short = window)
        fun pace(u: PlanUsage) = Agents.meters(null, t, u).single().pace
        assertEquals(Agents.Pace(0.5, left = 60), pace(sample))
        assertEquals(Agents.Pace(0.5), pace(sample.copy(short = window.copy(pct = 50.0))))
        assertTrue(pace(sample.copy(short = window.copy(pct = 80.0)))!!.out!! > now)
        assertNull(pace(sample.copy(at = now - 3600001.0)))
        assertNull(pace(sample.copy(week = PlanUsage.Window(3.0, t - 10))))
        assertNull(pace(sample.copy(short = window.copy(reset = t + 17000))))
        assertNull(pace(sample.copy(short = window.copy(pct = 100.0))))
        assertEquals(60, pace(PlanUsage(now.toDouble(), week = window.copy(reset = t + 302400)))?.left)
    }
}
