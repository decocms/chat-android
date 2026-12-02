package cx.deco.android.designsystem

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentColorsTest {
    @Test fun theModelPicksTheKindAsOnTheWeb() {
        assertEquals(AgentKind.CLAUDE, AgentKind.of("claude-code"))
        assertEquals(AgentKind.CLAUDE, AgentKind.of(null))
        assertEquals(AgentKind.CODEX, AgentKind.of("codex"))
        assertEquals(AgentKind.CODEX, AgentKind.of("gpt-5"))
        assertEquals(AgentKind.CODEX, AgentKind.of("o3"))
        assertEquals(AgentKind.GEMINI, AgentKind.of("Gemini 2.5"))
        assertEquals(AgentKind.GEMINI, AgentKind.of("agy"))
        assertEquals(AgentKind.CURSOR, AgentKind.of("cursor-agent"))
        assertEquals(AgentKind.COPILOT, AgentKind.of("GitHub Copilot"))
    }

    @Test fun claudeIsTheWebsOrangeTileAndBrownName() {
        // room-shell.phone-layout: Claude #d97757, its name #a84a25 (dark #e07f55).
        assertEquals(Color(0xFFD97757), AgentColors.tile(AgentKind.CLAUDE, dark = false))
        assertEquals(Color(0xFFA84A25), AgentColors.name(AgentKind.CLAUDE, dark = false))
        assertEquals(Color(0xFFE07F55), AgentColors.name(AgentKind.CLAUDE, dark = true))
        assertEquals(Color.White, AgentColors.onTile(AgentKind.CLAUDE, dark = true))
        assertEquals(Color(0xFF111111), AgentColors.onTile(AgentKind.CODEX, dark = true))
    }
}
