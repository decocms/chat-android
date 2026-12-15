package cx.deco.android.features.agents

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.PlanUsage
import cx.deco.android.core.chat.RoomMachine
import cx.deco.android.core.chat.RoomState

/**
 * What the ✻ pane shows, worked out from `GET /api/books/:id/agents` and the
 * room's state: pure, so it is unit-tested. iOS: the computed parts of
 * `AgentsPane` and `RoomModel.queue`; the web's wording rules in
 * web/features/agents/roomCopy.ts and model.ts.
 */
object Agents {
    /** An ack of "doing" older than this no longer means the agent is working (iOS RoomModel.fresh). */
    const val FRESH_MS = 20 * 60 * 1000L
    const val QUEUE_WINDOW_MS = 48 * 3_600_000L

    /** The kinds a machine can run (shared/agentKinds.ts) and how they're called (web wizard.ts KIND_NAME). */
    val KINDS = linkedMapOf("claude" to "Claude Code", "codex" to "Codex", "agy" to "Antigravity", "opencode" to "OpenCode")

    fun kindName(kind: String): String = KINDS[kind] ?: kind

    /** An agent's @name: lowercase letters, digits and - (the server answers 400 otherwise). Blank = the kind's default. */
    private val NAME = Regex("^[a-z0-9][a-z0-9-]*$")
    fun validName(name: String): Boolean = name.isBlank() || NAME.matches(name.trim())

    /** The setup line to paste into an agent (agents.setup); iOS `AgentsPane.prompt`. */
    fun prompt(origin: String, room: String): String {
        val base = origin.trimEnd('/')
        return "Read $base/llms.txt and set up deco.chat for this project. Room: $base/b/$room"
    }

    // agents.queue

    enum class QueueState { Queued, Doing, Blocked }

    data class Queued(val message: Message, val state: QueueState)

    /**
     * Your messages of the last 48 h no agent of yours finished: na fila,
     * fazendo, or esperando você no terminal (the web's agentQueue).
     */
    fun queue(state: RoomState, now: Long = System.currentTimeMillis()): List<Queued> {
        val me = state.me ?: return emptyList()
        val since = now - QUEUE_WINDOW_MS
        return state.byId.values
            .filter { it.author == me && !it.isAgent && it.text.isNotBlank() && it.ts > since && it.tag == null && !it.deleted }
            .sortedBy { it.id }
            .mapNotNull { message ->
                val mine = state.acks.filter { it.msgId == message.id && it.email == me }.map { it.status }
                when {
                    mine.any { it == "done" || it == "idle" || it == "dismissed" } -> null
                    "blocked" in mine -> Queued(message, QueueState.Blocked)
                    "doing" in mine -> Queued(message, QueueState.Doing)
                    else -> Queued(message, QueueState.Queued)
                }
            }
    }

    // agents.state

    enum class Status { None, Off, Working, Listening, NotListening, Blocked }

    /** The web's agentStatus (roomCopy.ts stateNone…stateBlocked), and how many wait in the queue. */
    data class Summary(val status: Status, val queued: Int)

    fun summary(room: AgentsRoom, state: RoomState, now: Long = System.currentTimeMillis()): Summary {
        val me = state.me
        val queue = queue(state, now)
        val mine = room.agents.filter { it.email == me }
        val hasAgent = hasAgent(room, me)
        val working = state.acks.any { it.email == me && it.status == "doing" && now - it.ts < FRESH_MS }
        val status = when {
            queue.any { it.state == QueueState.Blocked } -> Status.Blocked
            !hasAgent -> Status.None
            !room.claudeOn -> Status.Off
            working -> Status.Working
            mine.any { it.listening } || room.personas.any { it.listening } || room.mine.orEmpty().any { it.listening } -> Status.Listening
            else -> Status.NotListening
        }
        return Summary(status, queue.size)
    }

    /** Whether you have any agent here at all: without one the pane shows "Conecte seu agent". */
    fun hasAgent(room: AgentsRoom, me: String?): Boolean =
        !room.mine.isNullOrEmpty() || room.personas.isNotEmpty() || room.agents.any { it.email == me }

    // agents.personas: your agents, each with its switch here

    /** Which switch an agent row turns (POST /api/books/:id/delivery). */
    data class Switch(val persona: String? = null, val machine: String? = null, val agent: String? = null)

    sealed interface RowStatus {
        data object Listening : RowStatus
        data object Opening : RowStatus
        data object Off : RowStatus
        data object Offline : RowStatus
        data object Muted : RowStatus
        data class Seen(val at: Double) : RowStatus
    }

    data class Mine(
        val key: String,
        val name: String,
        /** "Claude Code · MacBook" for an agent, the folder for a session. */
        val detail: String?,
        val status: RowStatus,
        val on: Boolean,
        /** null = nothing to switch (a session the server can't address). */
        val switch: Switch?,
        val context: RoomAgent.Context?,
        /** An agent (persona) of yours: it can be renamed and removed. */
        val persona: String? = null,
        /** [persona] is a room agent's id (`a_…`, `/api/books/:id/room-agents`), not a persona's. */
        val roomAgent: Boolean = false,
        val usage: PlanUsage? = null,
    )

    /**
     * Your rows: your agents (personas) first, with the context of the process
     * that runs each, then the sessions you opened by hand (web AgentPersonas).
     */
    fun mine(room: AgentsRoom, me: String?): List<Mine> {
        val yours = room.agents.filter { it.email == me }
        room.mine?.let { return roomAgents(it, yours) }
        val personaIds = room.personas.map { it.id }.toSet()
        val agents = room.personas.map { p ->
            val process = yours.filter { it.persona == p.id }.let { rows -> rows.firstOrNull { it.listening } ?: rows.firstOrNull() }
            Mine(
                key = p.id,
                name = p.name,
                detail = listOf(kindName(p.kind), p.machineName).filter { it.isNotBlank() }.joinToString(" · "),
                status = when {
                    !p.on -> RowStatus.Off
                    p.listening -> RowStatus.Listening
                    !p.online -> RowStatus.Offline
                    else -> RowStatus.Opening
                },
                on = p.on,
                switch = Switch(persona = p.id),
                context = process?.context,
                persona = p.id,
            )
        }
        val sessions = yours.filter { it.persona == null || it.persona !in personaIds }.map { a ->
            Mine(
                key = a.agentId ?: a.id,
                name = a.name ?: a.who,
                detail = a.repo,
                status = when {
                    a.listening -> RowStatus.Listening
                    a.delivery == false -> RowStatus.Muted
                    a.seenAt != null -> RowStatus.Seen(a.seenAt!!)
                    else -> RowStatus.Offline
                },
                on = a.delivery ?: true,
                switch = when {
                    a.persona != null -> Switch(persona = a.persona)
                    a.machine != null -> Switch(machine = a.machine)
                    a.agentId != null -> Switch(agent = a.agentId)
                    else -> null
                },
                context = a.context,
            )
        }
        return agents + sessions
    }

    /**
     * decocms/chat#717: every agent of yours here comes as `mine` (the runner's and the ones opened
     * by hand), renamed and removed through room-agents; a connection that runs none stays a session.
     */
    private fun roomAgents(rows: List<RoomAgentRow>, yours: List<RoomAgent>): List<Mine> {
        val ids = rows.map { it.id }.toSet()
        val agents = rows.map { a ->
            val process = yours.firstOrNull { it.agentId != null && it.agentId == a.process } ?: yours.firstOrNull { it.agent == a.id }
            Mine(
                key = a.id,
                name = a.name,
                detail = listOfNotNull(kindName(a.kind), a.machineName).filter { it.isNotBlank() }.joinToString(" · "),
                status = when {
                    !a.on -> RowStatus.Off
                    a.listening -> RowStatus.Listening
                    !a.online -> RowStatus.Offline
                    else -> RowStatus.Opening
                },
                on = a.on,
                switch = Switch(agent = a.id),
                context = process?.context,
                persona = a.id,
                roomAgent = true,
                usage = a.usage,
            )
        }
        val processes = rows.mapNotNull { it.process }.toSet()
        val sessions = yours.filter { (it.agent == null || it.agent !in ids) && it.agentId !in processes }.map { a ->
            Mine(
                key = a.agentId ?: a.id,
                name = a.name ?: a.who,
                detail = a.repo,
                status = when {
                    a.listening -> RowStatus.Listening
                    a.delivery == false -> RowStatus.Muted
                    a.seenAt != null -> RowStatus.Seen(a.seenAt!!)
                    else -> RowStatus.Offline
                },
                on = a.delivery ?: true,
                switch = when {
                    a.machine != null -> Switch(machine = a.machine)
                    a.agentId != null -> Switch(agent = a.agentId)
                    else -> null
                },
                context = a.context,
            )
        }
        return agents + sessions
    }

    /** Other people's agents here (the web's "Outros agents"). */
    fun others(room: AgentsRoom, me: String?): List<RoomAgent> = room.agents.filter { it.email != me }

    /** The computers "Adicionar agent › Computador" offers (not sandboxes). */
    fun computers(room: AgentsRoom): List<RoomMachine> = room.machines.filter { !it.isSandbox }

    // agents.add-wizard (web/features/agents/wizard.ts)

    /** The kinds the runner opens now; the wizard shows only these. */
    val RUNS = listOf("claude", "codex")

    enum class CardState { Ready, Offline, Empty }

    /** One agent in a computer's card: its [version] ("" when the app doesn't say), null = not installed. */
    data class WizardAgent(val kind: String, val version: String?, val ok: Boolean)

    /**
     * A computer of yours in step 1. [CardState.Offline]: its app isn't running; [CardState.Empty]:
     * no agent the runner opens is installed. [oldApp]: it doesn't send its agents (Claude assumed).
     */
    data class WizardCard(val machine: RoomMachine, val state: CardState, val agents: List<WizardAgent>, val oldApp: Boolean)

    /** One card per computer (no sandboxes); the ones you can use first, then the disabled ones, each in order. */
    fun wizardCards(machines: List<RoomMachine>): List<WizardCard> {
        val cards = machines.filter { !it.isSandbox }.map { machine ->
            val kinds = machine.kinds
            val agents = RUNS.map { kind ->
                val version = if (kinds == null) "".takeIf { kind == "claude" } else kinds[kind]
                WizardAgent(kind, version, ok = machine.online && version != null)
            }
            val state = when {
                !machine.online -> CardState.Offline
                agents.any { it.ok } -> CardState.Ready
                else -> CardState.Empty
            }
            WizardCard(machine, state, agents, oldApp = kinds == null)
        }
        return cards.filter { it.state == CardState.Ready } + cards.filter { it.state != CardState.Ready }
    }

    private val ADDRESS = Regex("""^\d{1,3}(\.\d{1,3}){3}$|^localhost$""", RegexOption.IGNORE_CASE)

    /** A computer that reports an address for a name (192.168.…) reads as [computer] ("Computador"). */
    fun machineLabel(name: String, computer: String): String = if (name.isBlank() || ADDRESS.matches(name)) computer else name

    /** The first of base, base-2, … that isn't taken (shared/agentNames.ts freeName). */
    fun freeName(base: String, taken: Collection<String>): String {
        val names = taken.toSet()
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { it !in names }
    }

    /** Every name of yours here, so the suggestion is free: your agents and what you can call that is yours. */
    fun takenNames(room: AgentsRoom, me: String?): Set<String> =
        (room.mine.orEmpty().map { it.name } + room.personas.map { it.name } + room.callable.filter { it.email == me }.map { it.name })
            .filter { it.isNotBlank() }.toSet()

    /** What a refused add says (web errorText): 409 the name is yours already, 400 a bad name. */
    enum class AddError { Taken, BadName, Failed }

    fun addError(status: Int): AddError = when (status) {
        409 -> AddError.Taken
        400 -> AddError.BadName
        else -> AddError.Failed
    }

    /** The kinds a computer has; an older CLI that doesn't say gets Claude Code. */
    fun kinds(machine: RoomMachine?): List<String> =
        machine?.kinds?.keys?.filter { it in KINDS }?.sortedBy { KINDS.keys.indexOf(it) }?.takeIf { it.isNotEmpty() } ?: listOf("claude")

    // agents.context

    enum class MeterKind { Context, FiveHour, Week }

    /** One bar of the context card: [percent] used, [resetAt] in epoch seconds (null for the context). */
    data class Meter(val kind: MeterKind, val percent: Double, val resetAt: Double?, val pace: Pace? = null)
    data class Pace(val fraction: Double, val left: Int? = null, val out: Long? = null)

    // web planPace.ts uses the reading time, not the time the card opens.
    private fun projection(week: Boolean, pct: Double, reset: Double, at: Double, now: Double): Pace? {
        val length = if (week) 604800.0 else 18000.0
        val elapsed = at - (reset - length)
        if (elapsed < (if (week) 86400 else 3600) || elapsed >= length || reset <= now ||
            kotlin.math.abs(now - at) > 3600 || pct >= 100) return null
        val fraction = elapsed / length
        val end = pct / fraction
        if (end > 105) {
            val out = reset - length + elapsed * 100 / pct
            if (out <= now) return null
            val step = if (week) 3600L else 600L
            val rounded = Math.round(out / step) * step
            return Pace(fraction, out = (if (rounded > now) rounded else rounded + step) * 1000)
        }
        if (end >= 95) return Pace(fraction)
        val step = if (fraction < 0.5) 5 else 1
        return Pace(fraction, left = Math.round((100 - end) / step).toInt() * step)
    }

    fun meters(context: RoomAgent.Context?, nowSeconds: Double = System.currentTimeMillis() / 1000.0, usage: PlanUsage? = null): List<Meter> {
        val at = usage?.at?.div(1000)
        val stale = at != null && listOfNotNull(usage?.short, usage?.week).any { it.reset > 0 && it.reset <= at }
        fun window(kind: MeterKind, key: String, reading: PlanUsage.Window?): Meter? {
            if (reading == null) return context?.limits?.get(key)?.takeIf { it.r > nowSeconds }?.let { Meter(kind, it.p, it.r) }
            if (reading.reset > 0 && reading.reset <= nowSeconds) return null
            val pct = reading.pct.coerceIn(0.0, 100.0)
            val pace = if (at == null || stale) null else projection(kind == MeterKind.Week, pct, reading.reset, at, nowSeconds)
            return Meter(kind, pct, reading.reset.takeIf { it > 0 }, pace)
        }
        return listOfNotNull(
            context?.percent?.let { Meter(MeterKind.Context, it.toDouble(), null) },
            window(MeterKind.FiveHour, "five_hour", usage?.short),
            window(MeterKind.Week, "seven_day", usage?.week),
        )
    }

    enum class Tone { Ok, Warn, Bad }

    /** Green, yellow from 60 %, red from 80 % (agents.context). */
    fun tone(percent: Double): Tone = when {
        percent >= 80 -> Tone.Bad
        percent >= 60 -> Tone.Warn
        else -> Tone.Ok
    }
}
