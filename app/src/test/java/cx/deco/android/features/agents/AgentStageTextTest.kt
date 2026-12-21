package cx.deco.android.features.agents

import cx.deco.android.core.chat.RoomAgentRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** agents.off-reason: decocms/chat shared/agentStageText.ts. */
class AgentStageTextTest {
    private val vars = AgentStageText.Vars(machine = "MacBook", agent = "Claude Code", kind = "claude", managed = true)

    @Test fun aMachineOfflineSaysOpenTheApp() {
        val text = AgentStageText.of("pt", "offline", vars)!!
        assertEquals("máquina offline", text.message)
        assertEquals("Abra o app deco.chat em MacBook (ou rode deco-chat watch) e ligue de novo.", text.fix)
    }

    @Test fun aRunnerThatGaveUpQuotesTheTerminal() {
        val text = AgentStageText.of("en", "bind", vars.copy(detail = "Do you trust this folder?"))!!
        assertEquals("Claude Code opened but did not take this agent", text.message)
        assertEquals(
            "Turn it on again. If it fails, open Claude Code on MacBook and check whether it asks for a login or a confirmation. " +
                "The terminal showed: \"Do you trust this folder?\".",
            text.fix,
        )
    }

    @Test fun aSessionByHandGetsTheHandFix() {
        val text = AgentStageText.of("pt", "ended", vars.copy(managed = false))!!
        assertEquals("caiu: o Claude Code parou de ouvir", text.message)
        assertEquals("Abra o Claude Code na pasta da sala e rode /deco-chat:listen.", text.fix)
    }

    @Test fun missingSaysHowToInstallOnItsPlatform() {
        val text = AgentStageText.of("pt", "missing", vars.copy(detail = "darwin"))!!
        assertEquals("o Claude Code não está instalado em MacBook", text.message)
        assertEquals("Instale o Claude Code em MacBook e ligue de novo. No terminal: curl -fsSL https://claude.ai/install.sh | bash", text.fix)
        assertEquals("No terminal: npm i -g @openai/codex", AgentStageText.installHint("pt", "codex", null))
    }

    @Test fun anUnknownReasonIsPlainOff() {
        assertNull(AgentStageText.of("pt", "later", vars))
        assertEquals(Agents.RowStatus.Off, Agents.offStatus(RoomAgentRow(id = "a_1", on = false, offReason = "later")))
        assertEquals(Agents.RowStatus.Off, Agents.offStatus(RoomAgentRow(id = "a_1", on = false)))
        val off = Agents.offStatus(RoomAgentRow(id = "a_1", machineName = "MacBook", managed = true, offReason = "cli")) as Agents.RowStatus.OffBecause
        assertEquals("cli", off.reason)
        assertEquals(vars, off.vars)
    }
}
