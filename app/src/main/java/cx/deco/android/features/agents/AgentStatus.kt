package cx.deco.android.features.agents

import cx.deco.android.core.chat.RoomAgentRow

/**
 * agents.status: the status of one of your agents in a room, as "Seus agents" shows it (Pamela, deco.chat thread
 * 7320b629, decocms/chat#1616). The switch is your intent: only you change it, a drop never turns it off. The status is
 * one short line next to it: muted while the app handles it alone, strong with a red dot only when it needs you, and at
 * most one button. Ports of decocms/chat `shared/agentStage.ts` (the stage), `shared/agentStatus.ts` (the mapping) and
 * `shared/agentStageText.ts` (the words, pt and en). Pure, so it is unit-tested (AgentStatusTest).
 */
object AgentStatus {
    // shared/agentStage.ts

    enum class Stage { Off, Sending, Opening, Starting, Waiting, Reconnecting, Working, Listening, Failed }

    data class StageOf(val stage: Stage, val reason: String? = null)

    /** How long each stage may take before it is an error (STAGE_WAIT). */
    const val WAIT_SENDING = 45_000L
    const val WAIT_OPENING = 60_000L
    const val WAIT_STARTING = 120_000L
    const val WAIT_WAITING = 120_000L
    const val WAIT_RECONNECTING = 7 * 60_000L

    /** How many times in a row the server opens a runner's agent that failed again (src/switchSettle.ts). */
    const val RELAUNCH_MAX = 8

    /** The wait before the n-th relaunch in a row (n from 0): at once, then 1, 2, 4, 8, 16, 30, 30 minutes. */
    fun relaunchDelay(n: Int): Long = if (n <= 0) 0 else minOf(60_000L shl (n - 1).coerceAtMost(20), 30 * 60_000L)

    /** The stage of one agent at [now] (the app's clock), web `agentStage`. */
    fun stage(p: RoomAgentRow, now: Long): StageOf {
        if (!p.on) return StageOf(Stage.Off)
        if (p.listening) return StageOf(Stage.Listening)
        if (p.working) return StageOf(Stage.Working)
        // An age is never less than the server says (a client clock behind the server's).
        fun age(t: Long) = maxOf(now - t, (p.serverNow ?: 0L) - t)
        val down = p.downAt
        if (down != null && down != 0L && age(down) <= WAIT_RECONNECTING) return StageOf(Stage.Reconnecting)
        if (p.ended == true && (p.ran == true || !p.managed)) return StageOf(Stage.Failed, "ended")
        val sw = p.switchedAt ?: 0L
        if (!p.managed) {
            return if (sw != 0L && age(sw) <= WAIT_WAITING) StageOf(Stage.Waiting)
            else StageOf(Stage.Failed, if (p.ran == true) "ended" else "session")
        }
        if (!p.online) return StageOf(Stage.Failed, "offline")
        if (p.cliOld == true) return StageOf(Stage.Failed, "cli")
        // A stage counts only for the switch's latest turn on.
        val started = p.startedAt?.takeIf { it != 0L && it >= sw }
        val got = p.runnerAt?.takeIf { it != 0L && it >= sw }
        if (started != null) {
            return if (age(started) > WAIT_STARTING) {
                StageOf(Stage.Failed, if (p.bound == true) "listen" else if (p.ran == true) "ended" else "bind")
            } else {
                StageOf(Stage.Starting)
            }
        }
        if (got != null) return if (age(got) > WAIT_OPENING) StageOf(Stage.Failed, "runner") else StageOf(Stage.Opening)
        return if (sw == 0L || age(sw) > WAIT_SENDING) StageOf(Stage.Failed, "runner") else StageOf(Stage.Sending)
    }

    // shared/agentStatus.ts

    enum class Kind {
        /** Its own session waits on the room. */
        Listening,
        /** Its own session works on a message. */
        Working,
        /** Its machine's runner opens it. */
        Starting,
        /** A session opened by hand, switched on: the app waits for it to call. */
        Waiting,
        /** It dropped and the server opens it again with a growing wait. */
        Retrying,
        /** Its machine is offline or its hub dropped: it comes back on its own. */
        Asleep,
        /** The server opened it again RELAUNCH_MAX times and stopped: only its person starts it again. */
        Stuck,
        /** Its machine's deco.chat is too old to open it. */
        Update,
        /** Its machine does not have its client. */
        Install,
        /** A session opened by hand whose terminal closed: no switch, only its terminal opens it again. */
        Closed,
        /** Its person turned it off here. */
        Off,
    }

    /** On: it answers. Wait: the app handles it. Off: nothing to do. Bad: it needs you (red dot, strong line). */
    enum class Tone { On, Wait, Off, Bad }

    /** Retry: turn it off and on again (a new launch). Update and Install copy the command its machine needs. */
    enum class Action { Retry, Update, Install }

    data class Status(val kind: Kind, val tone: Tone, val action: Action? = null) {
        /** The header counts it as "precisa de você". */
        val needsYou: Boolean get() = tone == Tone.Bad
    }

    private fun of(kind: Kind): Status = Status(
        kind,
        when (kind) {
            Kind.Listening, Kind.Working -> Tone.On
            Kind.Starting, Kind.Waiting, Kind.Retrying -> Tone.Wait
            Kind.Asleep, Kind.Off -> Tone.Off
            Kind.Stuck, Kind.Update, Kind.Install, Kind.Closed -> Tone.Bad
        },
        when (kind) {
            Kind.Stuck -> Action.Retry
            Kind.Update -> Action.Update
            Kind.Install -> Action.Install
            else -> null
        },
    )

    /** The status of one agent at [now] (web `agentStatus`). */
    fun of(p: RoomAgentRow, now: Long): Status {
        val s = stage(p, now)
        // Opened by hand, its session gone: no switch can bring it back (on: it needs you; off: nothing to do here).
        if (!p.managed && p.bound != true && (s.stage == Stage.Off || s.stage == Stage.Failed)) {
            return if (s.stage == Stage.Off) Status(Kind.Closed, Tone.Off) else of(Kind.Closed)
        }
        if (s.stage == Stage.Off) return of(Kind.Off)
        if (s.stage == Stage.Listening) return of(Kind.Listening)
        if (s.stage == Stage.Working) return of(Kind.Working)
        if (s.stage == Stage.Reconnecting || s.reason == "offline") return of(Kind.Asleep)
        if (s.reason == "cli") return of(Kind.Update)
        if (!p.managed) return of(if (s.stage == Stage.Waiting) Kind.Waiting else Kind.Closed)
        val retries = p.retries ?: 0
        if (p.failReason == "missing" && retries > 0) return of(Kind.Install)
        if (retries > RELAUNCH_MAX) return of(Kind.Stuck)
        if (s.stage == Stage.Failed || retries > 0) return of(Kind.Retrying)
        return of(Kind.Starting)
    }

    /** The counts of the header under "Seus agents" (web `agentStatusCounts`). */
    data class Counts(val listening: Int, val starting: Int, val retrying: Int, val asleep: Int, val needsYou: Int, val off: Int)

    fun counts(all: List<Status>): Counts = Counts(
        listening = all.count { it.tone == Tone.On },
        starting = all.count { it.kind == Kind.Starting || it.kind == Kind.Waiting },
        retrying = all.count { it.kind == Kind.Retrying },
        asleep = all.count { it.kind == Kind.Asleep },
        needsYou = all.count { it.needsYou },
        off = all.count { it.kind == Kind.Off },
    )

    // shared/agentStageText.ts

    private fun lang(lang: String) = if (lang == "en") "en" else "pt"

    private val LINE = mapOf(
        "pt" to mapOf(
            Kind.Listening to "ouvindo",
            Kind.Working to "trabalhando",
            Kind.Starting to "abrindo o {agent}…",
            Kind.Waiting to "esperando a sessão do {agent}…",
            Kind.Retrying to "reconectando sozinho…",
            Kind.Asleep to "computador dormindo · volta sozinho",
            Kind.Stuck to "não conseguiu reconectar",
            Kind.Update to "deco.chat desatualizado",
            Kind.Install to "{agent} não instalado",
            Kind.Closed to "sessão fechada · reabra no terminal",
            Kind.Off to "desligado",
        ),
        "en" to mapOf(
            Kind.Listening to "listening",
            Kind.Working to "working",
            Kind.Starting to "opening {agent}…",
            Kind.Waiting to "waiting for the {agent} session…",
            Kind.Retrying to "reconnecting on its own…",
            Kind.Asleep to "computer asleep · comes back on its own",
            Kind.Stuck to "couldn't reconnect",
            Kind.Update to "deco.chat out of date",
            Kind.Install to "{agent} not installed",
            Kind.Closed to "session closed · reopen it in its terminal",
            Kind.Off to "off",
        ),
    )

    /** The lines that name the machine when the row names machines (always on a phone). */
    private val ON_MACHINE = mapOf(
        "pt" to mapOf(
            Kind.Asleep to "{machine} dormindo · volta sozinho",
            Kind.Update to "deco.chat desatualizado em {machine}",
            Kind.Install to "{agent} não instalado em {machine}",
        ),
        "en" to mapOf(
            Kind.Asleep to "{machine} asleep · comes back on its own",
            Kind.Update to "deco.chat out of date on {machine}",
            Kind.Install to "{agent} not installed on {machine}",
        ),
    )

    private val BUTTON = mapOf(
        "pt" to mapOf(Action.Retry to "Tentar de novo", Action.Update to "Atualizar", Action.Install to "Instalar"),
        "en" to mapOf(Action.Retry to "Try again", Action.Update to "Update", Action.Install to "Install"),
    )

    private fun fill(text: String, vars: Map<String, String?>) =
        Regex("""\{(\w+)\}""").replace(text) { vars[it.groupValues[1]].orEmpty() }

    /** The line of a status (web `agentStatusText`). With [machine], a status about the machine names it. */
    fun text(lang: String, kind: Kind, agent: String, machine: String? = null): String {
        val l = lang(lang)
        val named = machine?.takeIf { it.isNotBlank() }?.let { ON_MACHINE.getValue(l)[kind] }
        return fill(named ?: LINE.getValue(l).getValue(kind), mapOf("agent" to agent, "machine" to machine))
    }

    /** The button of a status's action. */
    fun button(lang: String, action: Action): String = BUTTON.getValue(lang(lang)).getValue(action)

    private const val CLAUDE_UNIX = "curl -fsSL https://claude.ai/install.sh | bash"
    private const val CLAUDE_WIN = "irm https://claude.ai/install.ps1 | iex"
    private val NPM = mapOf("codex" to "npm i -g @openai/codex")

    /** What "Atualizar" and "Instalar" copy: the deco.chat CLI, or the client for its machine's platform (fail_detail). */
    fun command(action: Action, kind: String, platform: String? = null): String = when {
        action == Action.Update -> "npm i -g @decocms/chat@latest"
        kind != "claude" -> NPM[kind].orEmpty()
        platform == "win32" -> CLAUDE_WIN
        else -> CLAUDE_UNIX
    }

    /**
     * The header under "Seus agents" (web `agentStatusSummary`): "1 precisa de você · 1 ouvindo · 1 reconectando", what
     * needs you first. "desligados nesta sala" only when you turned them all off. Null when there is nothing to count.
     */
    fun summary(lang: String, c: Counts): String? {
        val pt = lang(lang) == "pt"
        val total = c.listening + c.starting + c.retrying + c.asleep + c.needsYou
        if (total == 0) return if (c.off > 0) (if (pt) "desligados nesta sala" else "off in this room") else null
        return listOfNotNull(
            c.needsYou.takeIf { it > 0 }?.let {
                if (pt) "$it ${if (it == 1) "precisa" else "precisam"} de você" else "$it ${if (it == 1) "needs" else "need"} you"
            },
            c.listening.takeIf { it > 0 }?.let { "$it ${if (pt) "ouvindo" else "listening"}" },
            c.starting.takeIf { it > 0 }?.let { "$it ${if (pt) "abrindo" else "opening"}" },
            c.retrying.takeIf { it > 0 }?.let { "$it ${if (pt) "reconectando" else "reconnecting"}" },
            c.asleep.takeIf { it > 0 }?.let { "$it ${if (pt) "dormindo" else "asleep"}" },
        ).joinToString(" · ")
    }
}
