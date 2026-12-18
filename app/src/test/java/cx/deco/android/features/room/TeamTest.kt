package cx.deco.android.features.room

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentUsage
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.CallableAgent
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

/** Mirrors web/features/room-sidebar/teamMarks.ts, profile/agentLive.ts and agents/planPace.ts (decocms/chat#1374). */
class TeamTest {
    private val now = 1_800_000_000_000L
    private val hour = Team.HOUR

    @Test fun anotherPersonsAgentsAreTheirProcessesMostActiveFirst() {
        val room = AgentsRoom(
            agents = listOf(
                RoomAgent("bob@x", who = "claude-opus-5-5", name = "claude", listening = false, seenAt = 1.0),
                RoomAgent("bob@x", who = "codex", name = "codex", listening = true, repo = "a"),
                RoomAgent("bob@x", who = "claude-sonnet-4-5", name = "docs", listening = true, repo = "b"),
                RoomAgent("ana@x", who = "claude", name = "claude", listening = true),
            ),
        )
        // @docs works (a fresh "doing" ack): it leads, then the listening @codex, then the idle @claude.
        val acks = listOf(Ack(1, "bob@x", status = "doing", ts = (now - 60_000).toDouble(), name = "docs"))
        val marks = Team.marks(room, acks, "bob@x", me = "ana@x", now = now)
        assertEquals(listOf("docs", "codex", "claude"), marks.map { it.name })
        assertEquals(listOf(Team.State.Working, Team.State.Listening, Team.State.Off), marks.map { it.state })
        assertEquals("Claude Opus 5.5", marks.last().model)
        // Never plan usage nor a machine for someone else's agents.
        assertTrue(marks.all { it.usage == null && it.machine == null })
    }

    @Test fun aStaleDoingAckIsNotWork() {
        val room = AgentsRoom(agents = listOf(RoomAgent("bob@x", who = "claude", name = "claude", listening = true)))
        val acks = listOf(Ack(1, "bob@x", status = "doing", ts = (now - Team.DOING_MS - 1).toDouble(), name = "claude"))
        assertEquals(Team.State.Listening, Team.marks(room, acks, "bob@x", "ana@x", now).single().state)
        // A later "done" ends the work even when the doing is fresh.
        val done = listOf(
            Ack(1, "bob@x", status = "doing", ts = (now - 2000).toDouble(), name = "claude"),
            Ack(1, "bob@x", status = "done", ts = (now - 1000).toDouble(), name = "claude"),
        )
        assertEquals(Team.State.Listening, Team.marks(room, done, "bob@x", "ana@x", now).single().state)
        assertEquals(Team.State.Working, Team.marks(room, done.take(1), "bob@x", "ana@x", now).single().state)
    }

    @Test fun yourAgentsComeFromYourListWithTheirUsageAndMachine() {
        val usage = AgentUsage(sevenDay = AgentUsage.Window(38.0, ((now + 3 * 24 * hour) / 1000).toDouble()), at = now.toDouble(), account = AgentUsage.Account("ana@x", "max"))
        val room = AgentsRoom(
            agents = listOf(RoomAgent("ana@x", who = "claude-opus-5-5", name = "claude", agentId = "p1", seenAt = 5.0, context = RoomAgent.Context(18.0, 100.0))),
            machines = listOf(RoomMachine("m1", "testmac")),
            callable = listOf(
                CallableAgent("a1", "claude", "ana@x", "agent", kind = "claude", machine = "m1", on = true, listening = true, process = "p1"),
                CallableAgent("a2", "codex", "ana@x", "agent", kind = "codex", machine = "m1", on = false),
                CallableAgent("b1", "claude", "bob@x", "agent", kind = "claude", on = true, listening = true),
            ),
            mine = listOf(
                RoomAgentRow("a1", "claude", "claude", machine = "m1", machineName = "testmac", on = true, listening = true, working = true, usage = usage),
                RoomAgentRow("a2", "codex", "codex", machine = "m1", machineName = "testmac", on = false),
            ),
        )
        val marks = Team.marks(room, emptyList(), "ana@x", me = "ana@x", now = now)
        assertEquals(listOf("claude", "codex"), marks.map { it.name })
        val lead = marks.first()
        assertEquals(Team.State.Working, lead.state)
        assertEquals("testmac", lead.machine)
        assertEquals(18, lead.context)
        assertEquals(usage, lead.usage)
        assertEquals("Claude Code", lead.provider)
        assertEquals("ana@x · Max · Opus 5.5", Team.planLine(lead))
        assertEquals(Team.State.Off, marks[1].state)
        assertEquals("Codex", marks[1].provider)
    }

    @Test fun anOlderServerWithoutCallableUsesMine() {
        val room = AgentsRoom(mine = listOf(RoomAgentRow("a1", "claude", listening = true, machineName = "mac")))
        val marks = Team.marks(room, emptyList(), "ana@x", "ana@x", now)
        assertEquals("mac", marks.single().machine)
        assertEquals(Team.State.Listening, marks.single().state)
    }

    @Test fun noAgentsNoChip() {
        assertTrue(Team.marks(AgentsRoom(), emptyList(), "bob@x", "ana@x", now).isEmpty())
    }

    @Test fun metersSkipWindowsThatResetAndProjectThePace() {
        // 5h: 3 of 5 hours passed, 80 % used → out before the reset.
        val five = AgentUsage.Window(80.0, ((now + 2 * hour) / 1000).toDouble())
        // Week: 3.5 of 7 days passed, 20 % used → about 60 % left.
        val week = AgentUsage.Window(20.0, ((now + 84 * hour) / 1000).toDouble())
        val meters = Team.meters(AgentUsage(five, week, at = now.toDouble()), now)!!
        assertEquals(listOf(Team.Window.FiveHour, Team.Window.Week), meters.meters.map { it.window })
        val out = meters.meters[0].pace as Team.Pace.Out
        assertEquals(60.0, out.pace, 0.01)
        assertTrue(out.outMs in now..(now + 2 * hour))
        assertEquals(60, (meters.meters[1].pace as Team.Pace.Left).left)

        // A window that already reset is left out; none left = no usage.
        val gone = AgentUsage(fiveHour = AgentUsage.Window(50.0, ((now - 1000) / 1000).toDouble()), at = now.toDouble())
        assertNull(Team.meters(gone, now))
        assertNull(Team.meters(null, now))
    }

    @Test fun anOldReadingIsStaleAndHasNoProjection() {
        val week = AgentUsage.Window(20.0, ((now + 84 * hour) / 1000).toDouble())
        val meters = Team.meters(AgentUsage(sevenDay = week, at = (now - 2 * hour).toDouble()), now)!!
        assertTrue(meters.stale)
        assertNull(meters.meters.single().pace)
    }

    @Test fun outWhenReadsAsTheWebSaysIt() {
        // 2027-01-14 (a Thursday) 15:00 UTC.
        val out = java.time.ZonedDateTime.of(2027, 1, 14, 15, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals("às 15h", Team.outWhen(Team.Window.FiveHour, out, ZoneOffset.UTC, Locale.forLanguageTag("pt-BR")))
        assertEquals("quinta às 15h", Team.outWhen(Team.Window.Week, out, ZoneOffset.UTC, Locale.forLanguageTag("pt-BR")))
        assertEquals("Thursday at 3 PM", Team.outWhen(Team.Window.Week, out, ZoneOffset.UTC, Locale.US))
    }

    @Test fun prettyModel() {
        assertEquals("Claude Opus 5.5", Team.prettyModel("claude-opus-5-5"))
        assertEquals("Claude Sonnet 4.5", Team.prettyModel("claude-sonnet-4-5-20250929"))
        assertEquals("gpt-5", Team.prettyModel("gpt-5"))
    }
}
