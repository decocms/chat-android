package cx.deco.android.features.agents

/**
 * agents.off-reason (decocms/chat shared/agentStageText.ts): what an agent's row says when the server turned its switch
 * off with a reason (`off_reason`), and what its person does to fix it (Cecilia: every error tells the user what to do).
 * The row shows "desligou: {message}" and the fix under it, in full. The copy is web's, in pt and en; [lang] comes from
 * the app's resources (`agents_stage_lang`).
 */
object AgentStageText {
    data class Vars(
        /** The machine's name as the row shows it. */
        val machine: String,
        /** The client's name ("Claude Code"). */
        val agent: String,
        val kind: String,
        /** Its machine's runner opens it; false for a session opened by hand. */
        val managed: Boolean,
        /** What its terminal showed when its runner gave up opening it (off_detail); with `missing`, its platform. */
        val detail: String? = null,
    )

    data class Text(val message: String, val fix: String)

    val REASONS = listOf("offline", "cli", "runner", "bind", "listen", "ended", "session", "missing")

    private val MESSAGE = mapOf(
        "pt" to mapOf(
            "offline" to "máquina offline",
            "cli" to "o deco.chat da {machine} está desatualizado",
            "runner" to "o runner não respondeu",
            "bind" to "o {agent} abriu, mas não assumiu este agent",
            "listen" to "o {agent} não começou a ouvir",
            "ended" to "caiu: o {agent} parou de ouvir",
            "session" to "sem sessão do {agent}",
            "missing" to "o {agent} não está instalado em {machine}",
        ),
        "en" to mapOf(
            "offline" to "machine offline",
            "cli" to "deco.chat on {machine} is out of date",
            "runner" to "the runner did not answer",
            "bind" to "{agent} opened but did not take this agent",
            "listen" to "{agent} did not start listening",
            "ended" to "dropped: {agent} stopped listening",
            "session" to "no {agent} session",
            "missing" to "{agent} is not installed on {machine}",
        ),
    )

    private val FIX = mapOf(
        "pt" to mapOf(
            "offline" to "Abra o app deco.chat em {machine} (ou rode deco-chat watch) e ligue de novo.",
            "cli" to "Atualize o app deco.chat em {machine} (ou rode npm i -g @decocms/chat@latest) e ligue de novo.",
            "runner" to "Reinicie o app deco.chat (ou o deco-chat watch) em {machine} e ligue de novo.",
            "bind" to "Ligue de novo. Se falhar, abra o {agent} em {machine} e veja se ele pede login ou confirmação.",
            "listen" to "Ligue de novo. Se falhar, abra o {agent} na pasta da sala e {listen}.",
            "ended" to "Ligue de novo: o app abre o {agent} outra vez.",
            "session" to "Abra o {agent} na pasta da sala e {listen}.",
            "missing" to "Instale o {agent} em {machine} e ligue de novo.",
        ),
        "en" to mapOf(
            "offline" to "Open the deco.chat app on {machine} (or run deco-chat watch) and turn it on again.",
            "cli" to "Update the deco.chat app on {machine} (or run npm i -g @decocms/chat@latest) and turn it on again.",
            "runner" to "Restart the deco.chat app (or deco-chat watch) on {machine} and turn it on again.",
            "bind" to "Turn it on again. If it fails, open {agent} on {machine} and check whether it asks for a login or a confirmation.",
            "listen" to "Turn it on again. If it fails, open {agent} in the room's folder and {listen}.",
            "ended" to "Turn it on again: the app opens {agent} again.",
            "session" to "Open {agent} in the room's folder and {listen}.",
            "missing" to "Install {agent} on {machine} and turn it on again.",
        ),
    )

    private const val CLAUDE_UNIX = "curl -fsSL https://claude.ai/install.sh | bash"
    private const val CLAUDE_WIN = "irm https://claude.ai/install.ps1 | iex"

    private val INSTALL = mapOf(
        "pt" to mapOf(
            "unix" to "No terminal: $CLAUDE_UNIX",
            "win32" to "No PowerShell: $CLAUDE_WIN (precisa do Git for Windows). Se o instalador disser que a pasta .local\\bin não está no PATH, adicione %USERPROFILE%\\.local\\bin ao PATH.",
            "any" to "No macOS ou Linux: $CLAUDE_UNIX. No Windows (PowerShell): $CLAUDE_WIN (precisa do Git for Windows).",
            "npm" to "No terminal: {npm}",
        ),
        "en" to mapOf(
            "unix" to "In a terminal: $CLAUDE_UNIX",
            "win32" to "In PowerShell: $CLAUDE_WIN (it needs Git for Windows). If the installer says .local\\bin is not in your PATH, add %USERPROFILE%\\.local\\bin to PATH.",
            "any" to "On macOS or Linux: $CLAUDE_UNIX. On Windows (PowerShell): $CLAUDE_WIN (it needs Git for Windows).",
            "npm" to "In a terminal: {npm}",
        ),
    )

    /** The npm package of each client that installs with npm. */
    private val NPM = mapOf("codex" to "npm i -g @openai/codex")

    private val SHOWED = mapOf("pt" to "O terminal mostrava: \"{detail}\".", "en" to "The terminal showed: \"{detail}\".")

    private val LISTEN = mapOf(
        "pt" to mapOf("claude" to "rode /deco-chat:listen", "other" to "peça para ele ouvir esta sala"),
        "en" to mapOf("claude" to "run /deco-chat:listen", "other" to "ask it to listen to this room"),
    )

    private fun lang(lang: String) = if (lang == "en") "en" else "pt"

    /** web `fill`: {machine}, {agent}, {detail} and {listen}. */
    private fun fill(lang: String, text: String, vars: Vars): String {
        val words = mapOf(
            "machine" to vars.machine,
            "agent" to vars.agent,
            "detail" to vars.detail.orEmpty(),
            "listen" to LISTEN.getValue(lang).getValue(if (vars.kind == "claude") "claude" else "other"),
        )
        return Regex("""\{(\w+)}""").replace(text) { words[it.groupValues[1]].orEmpty() }
    }

    /** web `agentInstallHint`: how to install the client of this kind on a machine of this platform. */
    fun installHint(lang: String, kind: String, platform: String?): String {
        val t = INSTALL.getValue(lang(lang))
        if (kind != "claude") return NPM[kind]?.let { t.getValue("npm").replace("{npm}", it) }.orEmpty()
        return when (platform) {
            "win32" -> t.getValue("win32")
            "darwin", "linux" -> t.getValue("unix")
            else -> t.getValue("any")
        }
    }

    /** web `agentHandFix`: a session opened by hand that is not running: only its person's terminal brings it back. */
    fun handFix(lang: String, vars: Vars): String = lang(lang).let { l -> fill(l, FIX.getValue(l).getValue("session"), vars) }

    /** web `agentStageText`: the message and the fix of one reason; null for a reason this build does not know. */
    fun of(lang: String, reason: String, vars: Vars): Text? {
        val l = lang(lang)
        val message = MESSAGE.getValue(l)[reason] ?: return null
        if (reason == "missing") {
            return Text(
                fill(l, message, vars),
                listOf(fill(l, FIX.getValue(l).getValue("missing"), vars), installHint(l, vars.kind, vars.detail))
                    .filter { it.isNotEmpty() }.joinToString(" "),
            )
        }
        val fix = if (vars.managed) {
            fill(l, FIX.getValue(l).getValue(reason), vars) + (vars.detail?.takeIf { it.isNotEmpty() }?.let { " " + fill(l, SHOWED.getValue(l), vars) } ?: "")
        } else {
            handFix(l, vars)
        }
        return Text(fill(l, message, vars), fix)
    }
}
