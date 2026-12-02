package cx.deco.android.designsystem

import androidx.compose.ui.graphics.Color

/**
 * An agent's colours by the model behind it (web `lib/components/agent.ts` agentProvider and `--vb-agent-*` in
 * `styles/tailwind.css`): its tile (the face in a message, the "trabalhando nisso" card), what is drawn on the tile,
 * and its name over a message. Same values as chat-ios `Theme.agentTile` / `Theme.agentName`.
 */
enum class AgentKind {
    CLAUDE, CODEX, GEMINI, CURSOR, COPILOT;

    companion object {
        private val codex = Regex("""codex|gpt|openai|\bo[1-9]\b""", RegexOption.IGNORE_CASE)
        private val gemini = Regex("""gemini|antigravity|^agy$""", RegexOption.IGNORE_CASE)

        /** [via]: the model or client the agent runs on ("claude-code", "codex", "gemini-2.5"…); Claude when unknown. */
        fun of(via: String?): AgentKind {
            val value = via.orEmpty()
            return when {
                codex.containsMatchIn(value) -> CODEX
                gemini.containsMatchIn(value) -> GEMINI
                value.contains("cursor", ignoreCase = true) -> CURSOR
                value.contains("copilot", ignoreCase = true) -> COPILOT
                else -> CLAUDE
            }
        }
    }
}

object AgentColors {
    fun tile(kind: AgentKind, dark: Boolean): Color = when (kind) {
        AgentKind.CLAUDE -> if (dark) Color(0xFFE07F55) else Color(0xFFD97757)
        AgentKind.CODEX -> if (dark) Color(0xFFECECEC) else Color(0xFF111111)
        AgentKind.GEMINI -> Color(0xFF4F7CF0)
        AgentKind.CURSOR -> if (dark) Color(0xFFD9D9D9) else Color(0xFF2B2B2B)
        AgentKind.COPILOT -> Color(0xFF6E40C9)
    }

    /** The ✻ and the text on the tile. */
    fun onTile(kind: AgentKind, dark: Boolean): Color =
        if (dark && (kind == AgentKind.CODEX || kind == AgentKind.CURSOR)) Color(0xFF111111) else Color.White

    /** The agent's name over its message. */
    fun name(kind: AgentKind, dark: Boolean): Color = when (kind) {
        AgentKind.CLAUDE -> if (dark) Color(0xFFE07F55) else Color(0xFFA84A25)
        AgentKind.GEMINI -> if (dark) Color(0xFF7C9EF5) else Color(0xFF2F5FD6)
        AgentKind.COPILOT -> if (dark) Color(0xFFA283E6) else Color(0xFF6E40C9)
        AgentKind.CODEX, AgentKind.CURSOR -> tile(kind, dark)
    }
}

/** Web colours the room on a phone uses beyond the Material scheme (`--vb-input`, `secondary-hover`, brand purple). */
object RoomColors {
    /** `--vb-input`: the focused composer's outline, a file card's icon tile. */
    fun input(dark: Boolean) = if (dark) Color(0xFF2E2E2E) else Color(0xFFE4E3E1)

    /** `secondary-hover`: a file card. */
    fun card(dark: Boolean) = if (dark) Color(0xFF232323) else Color(0xFFEDECEA)

    /** `brand-purple`: your own reaction (15% fill, 60% border). */
    val brandPurple = Color(0xFFA595FF)

    /** `brand-purple-text`: the count on your own reaction. */
    fun brandPurpleText(dark: Boolean) = if (dark) Color(0xFFA595FF) else Color(0xFF6A58D6)
}
