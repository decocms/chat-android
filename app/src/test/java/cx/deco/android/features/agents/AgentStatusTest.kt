package cx.deco.android.features.agents

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.features.agents.AgentStatus.Action
import cx.deco.android.features.agents.AgentStatus.Kind
import cx.deco.android.features.agents.AgentStatus.RELAUNCH_MAX
import cx.deco.android.features.agents.AgentStatus.Status
import cx.deco.android.features.agents.AgentStatus.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** agents.status: the port of decocms/chat#1616 `scripts/agent-status.test.ts` (shared/agentStatus.ts, thread 7320b629). */
class AgentStatusTest {
    private val now = 1_800_000_000_000L

    /** A runner's agent on an online computer, switched on a minute ago. */
    private fun row(
        on: Boolean = true,
        online: Boolean = true,
        listening: Boolean = false,
        working: Boolean = false,
        managed: Boolean = true,
        bound: Boolean? = null,
        ran: Boolean? = null,
        ended: Boolean? = null,
        cliOld: Boolean? = null,
        downAt: Long? = null,
        switchedAt: Long? = now - 60_000,
        runnerAt: Long? = null,
        startedAt: Long? = null,
        retries: Int? = null,
        failReason: String? = null,
    ) = RoomAgentRow(
        id = "a_1", name = "claude", machine = "m1", machineName = "MacBook", managed = managed, online = online, on = on,
        listening = listening, working = working, bound = bound, ran = ran, ended = ended, cliOld = cliOld, downAt = downAt,
        switchedAt = switchedAt, runnerAt = runnerAt, startedAt = startedAt, serverNow = now, retries = retries, failReason = failReason,
    )

    private fun of(r: RoomAgentRow) = AgentStatus.of(r, now)

    @Test fun listeningAndWorkingAreOnWithNoButton() {
        assertEquals(Status(Kind.Listening, Tone.On), of(row(listening = true)))
        assertEquals(Status(Kind.Working, Tone.On), of(row(working = true)))
    }

    @Test fun offIsOnlyThePersonsSwitch() {
        assertEquals(Status(Kind.Off, Tone.Off), of(row(on = false)))
        // A drop never shows as off: the switch stays on and the line says what happens.
        assertEquals(Kind.Retrying, of(row(ended = true, ran = true, retries = 1)).kind)
    }

    @Test fun aRunnersAgentThatOpensSaysSo() {
        listOf(
            row(switchedAt = now - 2_000),
            row(switchedAt = now - 6_000, runnerAt = now - 4_000),
            row(switchedAt = now - 20_000, runnerAt = now - 18_000, startedAt = now - 15_000),
        ).forEach { assertEquals(Status(Kind.Starting, Tone.Wait), of(it)) }
    }

    @Test fun aComputerThatSleepsComesBackOnItsOwn() {
        assertEquals(Status(Kind.Asleep, Tone.Off), of(row(online = false)))
        assertEquals(Status(Kind.Asleep, Tone.Off), of(row(online = false, downAt = now - 30_000, switchedAt = now - 3_600_000)))
        // Asleep wins over a parked count: machineBack starts it again.
        assertEquals(Kind.Asleep, of(row(online = false, retries = RELAUNCH_MAX + 1, failReason = "ended")).kind)
    }

    @Test fun aDroppedAgentThatTheServerOpensAgainIsReconnecting() {
        assertEquals(
            Status(Kind.Retrying, Tone.Wait),
            of(row(switchedAt = now - 600_000, runnerAt = now - 590_000, startedAt = now - 580_000)),
        )
        // In a relaunch's wait (switched_at in the future).
        assertEquals(
            Status(Kind.Retrying, Tone.Wait),
            of(row(switchedAt = now + AgentStatus.relaunchDelay(3), retries = 3, failReason = "ended")),
        )
        assertEquals(Kind.Retrying, of(row(switchedAt = now - 6_000, runnerAt = now - 4_000, retries = 2, failReason = "bind")).kind)
        assertEquals(Kind.Retrying, of(row(retries = RELAUNCH_MAX, failReason = "ended", switchedAt = now)).kind)
    }

    @Test fun pastRelaunchMaxItNeedsThePerson() {
        assertEquals(
            Status(Kind.Stuck, Tone.Bad, Action.Retry),
            of(row(retries = RELAUNCH_MAX + 1, failReason = "ended", switchedAt = now - 3_600_000)),
        )
    }

    @Test fun anOldDecoChatAndAMissingClaudeCodeNeedThePerson() {
        assertEquals(Status(Kind.Update, Tone.Bad, Action.Update), of(row(cliOld = true)))
        assertEquals(
            Status(Kind.Install, Tone.Bad, Action.Install),
            of(row(retries = RELAUNCH_MAX + 1, failReason = "missing", switchedAt = now + 60_000)),
        )
    }

    @Test fun aSessionOpenedByHandWaitsThenCloses() {
        assertEquals(Status(Kind.Waiting, Tone.Wait), of(row(managed = false, switchedAt = now - 10_000)))
        assertEquals(Status(Kind.Closed, Tone.Bad), of(row(managed = false, switchedAt = now - 3_600_000, ended = true)))
        assertEquals(Status(Kind.Closed, Tone.Off), of(row(managed = false, on = false)))
        assertEquals(Kind.Off, of(row(managed = false, on = false, bound = true)).kind)
    }

    @Test fun theLinesAndButtonsOfTheApprovedTable() {
        val a = "Claude Code"
        assertEquals("ouvindo", AgentStatus.text("pt", Kind.Listening, a))
        assertEquals("listening", AgentStatus.text("en", Kind.Listening, a))
        assertEquals("computador dormindo · volta sozinho", AgentStatus.text("pt", Kind.Asleep, a))
        assertEquals("computer asleep · comes back on its own", AgentStatus.text("en", Kind.Asleep, a))
        assertEquals("abrindo o Claude Code…", AgentStatus.text("pt", Kind.Starting, a))
        assertEquals("opening Claude Code…", AgentStatus.text("en", Kind.Starting, a))
        assertEquals("reconectando sozinho…", AgentStatus.text("pt", Kind.Retrying, a))
        assertEquals("reconnecting on its own…", AgentStatus.text("en", Kind.Retrying, a))
        assertEquals("não conseguiu reconectar", AgentStatus.text("pt", Kind.Stuck, a))
        assertEquals("couldn't reconnect", AgentStatus.text("en", Kind.Stuck, a))
        assertEquals("sessão fechada · reabra no terminal", AgentStatus.text("pt", Kind.Closed, a))
        assertEquals("desligado", AgentStatus.text("pt", Kind.Off, a))
        assertEquals("off", AgentStatus.text("en", Kind.Off, a))
        assertEquals("Tentar de novo", AgentStatus.button("pt", Action.Retry))
        assertEquals("Try again", AgentStatus.button("en", Action.Retry))
        assertEquals("Atualizar", AgentStatus.button("pt", Action.Update))
        assertEquals("Instalar", AgentStatus.button("pt", Action.Install))
        // A phone names the machine in the lines about it.
        assertEquals("Mac de teste dormindo · volta sozinho", AgentStatus.text("pt", Kind.Asleep, a, "Mac de teste"))
        assertEquals("deco.chat out of date on MacBook", AgentStatus.text("en", Kind.Update, a, "MacBook"))
        assertEquals("Claude Code não instalado em MacBook", AgentStatus.text("pt", Kind.Install, a, "MacBook"))
        assertEquals("ouvindo", AgentStatus.text("pt", Kind.Listening, a, "Mac de teste"))
    }

    @Test fun theCommandsThatAtualizarAndInstalarCopy() {
        assertEquals("npm i -g @decocms/chat@latest", AgentStatus.command(Action.Update, "claude"))
        assertTrue(AgentStatus.command(Action.Install, "claude", "darwin").contains("install.sh"))
        assertTrue(AgentStatus.command(Action.Install, "claude", "win32").contains("install.ps1"))
        assertEquals("npm i -g @openai/codex", AgentStatus.command(Action.Install, "codex"))
    }

    @Test fun theHeaderPutsWhatNeedsYouFirst() {
        val all = listOf(
            of(row(listening = true)),
            of(row(retries = 1, failReason = "ended", switchedAt = now + 60_000)),
            of(row(retries = RELAUNCH_MAX + 1, failReason = "ended")),
        )
        assertEquals("1 precisa de você · 1 ouvindo · 1 reconectando", AgentStatus.summary("pt", AgentStatus.counts(all)))
        assertEquals("1 needs you · 1 listening · 1 reconnecting", AgentStatus.summary("en", AgentStatus.counts(all)))
        val two = listOf(of(row(cliOld = true)), of(row(cliOld = true)))
        assertEquals("2 precisam de você", AgentStatus.summary("pt", AgentStatus.counts(two)))
        assertEquals("2 need you", AgentStatus.summary("en", AgentStatus.counts(two)))
        val off = listOf(of(row(on = false)), of(row(on = false)))
        assertEquals("desligados nesta sala", AgentStatus.summary("pt", AgentStatus.counts(off)))
        assertEquals("1 dormindo", AgentStatus.summary("pt", AgentStatus.counts(off + of(row(online = false)))))
        assertNull(AgentStatus.summary("pt", AgentStatus.counts(emptyList())))
    }

    @Test fun theRowReadsTheNewFieldsAndKeepsTheSwitchAsIntent() {
        val room = ChatJson.decodeFromString<AgentsRoom>(
            """{"mine":[{"id":"a_1","name":"claude","kind":"claude","machine":"m1","machine_name":"MacBook Air","managed":true,
               "on":true,"online":true,"listening":false,"switched_at":$now,"server_now":$now,
               "retries":9,"fail_reason":"missing","fail_detail":"win32"}]}""",
        )
        val mine = Agents.mine(room, me = "me", now = now).single()
        assertEquals(true, mine.on)
        assertEquals(Agents.Live(Status(Kind.Install, Tone.Bad, Action.Install), "claude", "Claude Code", "MacBook Air", "win32"), mine.live)
        assertTrue(AgentStatus.command(Action.Install, mine.live!!.kind, mine.live!!.platform).contains("install.ps1"))
    }

    @Test fun aClosedSessionHasNoSwitch() {
        val room = AgentsRoom(mine = listOf(row(managed = false, on = false)))
        val mine = Agents.mine(room, me = "me", now = now).single()
        assertEquals(Kind.Closed, mine.live?.status?.kind)
        assertNull(mine.switch)
        val open = Agents.mine(AgentsRoom(mine = listOf(row(listening = true))), me = "me", now = now).single()
        assertEquals(Agents.Switch(agent = "a_1"), open.switch)
    }
}
