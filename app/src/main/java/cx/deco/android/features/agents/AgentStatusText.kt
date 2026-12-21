package cx.deco.android.features.agents

import cx.deco.android.core.chat.AgentStatus

/**
 * agents.status (decocms/chat shared/agentStatus.ts, deco.chat thread 7320b629): the one short line next to an agent's
 * switch, its one button, and the summary under "Seus agents". The switch is the person's intent; the status says how
 * it is. Pure, so it is unit-tested; the language comes from `agents_stage_lang`, like [AgentStageText].
 */
object AgentStatusText {
    /** The command "Atualizar" copies (the deco.chat app on the computer). */
    const val UPDATE_COMMAND = "npm i -g @decocms/chat@latest"
    private const val CLAUDE_INSTALL = "curl -fsSL https://claude.ai/install.sh | bash"
    private const val CODEX_INSTALL = "npm i -g @openai/codex"

    private val LINES = mapOf(
        "pt" to mapOf(
            "listening" to "ouvindo",
            "working" to "trabalhando",
            "starting" to "abrindo o {agent}…",
            "retrying" to "reconectando sozinho…",
            "asleep" to "computador dormindo · volta sozinho",
            "login" to "o {agent} pede login",
            "ask" to "o {agent} espera sua resposta",
            "stuck" to "não conseguiu reconectar",
            "update" to "o deco.chat do computador está desatualizado",
            "install" to "o {agent} não está instalado",
            "closed" to "o {agent} fechou · abra de novo",
            "off" to "desligado",
        ),
        "en" to mapOf(
            "listening" to "listening",
            "working" to "working",
            "starting" to "opening {agent}…",
            "retrying" to "reconnecting on its own…",
            "asleep" to "computer asleep · comes back on its own",
            "login" to "{agent} needs a login",
            "ask" to "{agent} is waiting for you",
            "stuck" to "couldn't reconnect",
            "update" to "deco.chat on the computer is out of date",
            "install" to "{agent} is not installed",
            "closed" to "{agent} closed · open it again",
            "off" to "off",
        ),
    )

    private val BUTTONS = mapOf(
        "pt" to mapOf("login" to "Fazer login", "open" to "Abrir o {agent}", "retry" to "Tentar de novo", "update" to "Atualizar", "install" to "Instalar"),
        "en" to mapOf("login" to "Log in", "open" to "Open {agent}", "retry" to "Try again", "update" to "Update", "install" to "Install"),
    )

    /** The kinds whose action is on the computer: a phone says which one (" no MacBook" / " on MacBook"). */
    private val ON_COMPUTER = setOf("login", "ask", "update", "install")

    private fun lang(lang: String) = if (lang == "en") "en" else "pt"

    /**
     * The row's line, or null for a kind this build does not know (the caller falls back to the old line).
     * [agent] = the client's name ("Claude Code"); [machine] = its computer, named on a phone when the action is there.
     */
    fun line(lang: String, kind: String, agent: String, machine: String?): String? {
        val l = lang(lang)
        val text = LINES.getValue(l)[kind]?.replace("{agent}", agent) ?: return null
        if (kind !in ON_COMPUTER || machine.isNullOrBlank()) return text
        return text + (if (l == "en") " on " else " no ") + machine
    }

    /** The row's one button, or null when its action is none this build knows. */
    fun button(lang: String, action: String?, agent: String): String? =
        action?.let { BUTTONS.getValue(lang(lang))[it]?.replace("{agent}", agent) }

    /** What "Instalar" copies for [kind] (no platform in the row: macOS/Linux, the common case). */
    fun installCommand(kind: String): String = if (kind == "codex") CODEX_INSTALL else CLAUDE_INSTALL

    /** What a row's action does on a phone. */
    enum class Action { Focus, Retry, CopyUpdate, CopyInstall }

    fun action(action: String?): Action? = when (action) {
        "login", "open" -> Action.Focus
        "retry" -> Action.Retry
        "update" -> Action.CopyUpdate
        "install" -> Action.CopyInstall
        else -> null
    }

    /** The summary under "Seus agents" (shared/agentStatus.ts `agentStatusSummary`); null when no row has a status. */
    fun summary(lang: String, all: List<AgentStatus>): String? {
        if (all.isEmpty()) return null
        val pt = lang(lang) == "pt"
        if (all.all { it.kind == "off" }) return if (pt) "desligados nesta sala" else "off in this room"
        val on = all.count { it.tone == "on" }
        val busy = all.count { it.tone == "warn" }
        val need = all.count { it.needsYou }
        val parts = listOfNotNull(
            on.takeIf { it > 0 }?.let { if (pt) "$it ouvindo" else "$it listening" },
            busy.takeIf { it > 0 }?.let { if (pt) "$it conectando" else "$it connecting" },
            need.takeIf { it > 0 }?.let { if (pt) "$it precisa de você" else "$it need${if (it == 1) "s" else ""} you" },
        )
        return parts.joinToString(" · ").ifEmpty { if (pt) "ligados · esperando o computador" else "on · waiting for the computer" }
    }
}
