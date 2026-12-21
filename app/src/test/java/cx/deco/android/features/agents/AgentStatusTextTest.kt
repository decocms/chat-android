package cx.deco.android.features.agents

import cx.deco.android.core.chat.AgentStatus
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.ChatJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** agents.status: decocms/chat shared/agentStatus.ts, the contract of thread 7320b629. */
class AgentStatusTextTest {
    private fun status(kind: String, tone: String, action: String? = null, needsYou: Boolean = false) = AgentStatus(kind, tone, action, needsYou)

    @Test fun theRowDecodesTheServersStatusAndKeepsTheSwitchAsIntent() {
        val room = ChatJson.decodeFromString<AgentsRoom>(
            """{"mine":[{"id":"a_1","name":"claude","kind":"claude","machine":"m1","machine_name":"MacBook Air","managed":true,
               "on":true,"online":true,"listening":false,
               "status":{"kind":"login","tone":"bad","action":"login","needs_you":true},"attempts":2,"status_reason":"bind"}]}""",
        )
        val row = room.mine!!.single()
        assertEquals(status("login", "bad", "login", true), row.status)
        assertEquals(2, row.attempts)
        assertEquals("bind", row.statusReason)
        val mine = Agents.mine(room, me = "me@x").single()
        assertEquals(true, mine.on)
        assertEquals(Agents.Live(status("login", "bad", "login", true), "claude", "Claude Code", "MacBook Air"), mine.live)
    }

    @Test fun anOlderServerHasNoStatus() {
        val room = ChatJson.decodeFromString<AgentsRoom>("""{"mine":[{"id":"a_1","name":"claude","on":false,"off_reason":"cli"}]}""")
        val mine = Agents.mine(room, me = "me@x").single()
        assertNull(mine.live)
        assertEquals("cli", (mine.status as Agents.RowStatus.OffBecause).reason)
    }

    @Test fun aPhoneNamesTheComputerOnlyWhenTheActionIsThere() {
        assertEquals("o Claude Code pede login no MacBook Air", AgentStatusText.line("pt", "login", "Claude Code", "MacBook Air"))
        assertEquals("Codex is waiting for you on MacBook Air", AgentStatusText.line("en", "ask", "Codex", "MacBook Air"))
        assertEquals("o deco.chat do computador está desatualizado no MacBook", AgentStatusText.line("pt", "update", "Claude Code", "MacBook"))
        assertEquals("o Claude Code não está instalado", AgentStatusText.line("pt", "install", "Claude Code", null))
        assertEquals("não conseguiu reconectar", AgentStatusText.line("pt", "stuck", "Claude Code", "MacBook"))
        assertEquals("abrindo o Claude Code…", AgentStatusText.line("pt", "starting", "Claude Code", "MacBook"))
        assertEquals("ouvindo", AgentStatusText.line("pt", "listening", "Claude Code", "MacBook"))
        assertNull(AgentStatusText.line("pt", "later", "Claude Code", "MacBook"))
    }

    @Test fun oneButtonPerAction() {
        assertEquals("Fazer login", AgentStatusText.button("pt", "login", "Claude Code"))
        assertEquals("Open Codex", AgentStatusText.button("en", "open", "Codex"))
        assertEquals("Tentar de novo", AgentStatusText.button("pt", "retry", "Claude Code"))
        assertNull(AgentStatusText.button("pt", null, "Claude Code"))
        assertEquals(AgentStatusText.Action.Focus, AgentStatusText.action("login"))
        assertEquals(AgentStatusText.Action.Focus, AgentStatusText.action("open"))
        assertEquals(AgentStatusText.Action.Retry, AgentStatusText.action("retry"))
        assertEquals(AgentStatusText.Action.CopyUpdate, AgentStatusText.action("update"))
        assertEquals(AgentStatusText.Action.CopyInstall, AgentStatusText.action("install"))
        assertEquals("npm i -g @openai/codex", AgentStatusText.installCommand("codex"))
        assertEquals("curl -fsSL https://claude.ai/install.sh | bash", AgentStatusText.installCommand("claude"))
    }

    @Test fun theSummaryCountsListeningConnectingAndNeedsYou() {
        assertNull(AgentStatusText.summary("pt", emptyList()))
        assertEquals("desligados nesta sala", AgentStatusText.summary("pt", listOf(status("off", "off"))))
        assertEquals(
            "1 ouvindo · 1 conectando · 1 precisa de você",
            AgentStatusText.summary("pt", listOf(status("listening", "on"), status("retrying", "warn"), status("login", "bad", "login", true))),
        )
        assertEquals("2 need you", AgentStatusText.summary("en", listOf(status("stuck", "bad", "retry", true), status("ask", "bad", "open", true))))
        assertEquals("ligados · esperando o computador", AgentStatusText.summary("pt", listOf(status("asleep", "off"), status("off", "off"))))
    }
}
