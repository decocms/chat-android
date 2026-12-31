package cx.deco.android.features.agents

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomAgentRow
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
        /** agents.status: a room agent's status line ([AgentStatus]); null for a session or an older server's persona. */
        val live: Live? = null,
    )

    /**
     * A room agent's status ([AgentStatus.of]) and what its line and button need: its kind, its client's name
     * ("Claude Code"), its computer (a phone always names it, decocms/chat#1616) and its platform for "Instalar".
     */
    data class Live(val status: AgentStatus.Status, val kind: String, val agent: String, val machine: String?, val platform: String? = null)

    /**
     * Your rows: your agents (personas) first, with the context of the process
     * that runs each, then the sessions you opened by hand (web AgentPersonas).
     */
    fun mine(room: AgentsRoom, me: String?, now: Long = System.currentTimeMillis()): List<Mine> {
        val yours = room.agents.filter { it.email == me }
        room.mine?.let { return roomAgents(it, yours, now) }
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

    /** agents.status: a room agent's line, its tone and its one button (decocms/chat#1616). */
    fun live(a: RoomAgentRow, now: Long): Live = Live(
        status = AgentStatus.of(a, now),
        kind = a.kind,
        agent = kindName(a.kind),
        machine = a.machineName?.takeIf { it.isNotBlank() } ?: a.machine?.takeIf { it.isNotBlank() },
        platform = a.failDetail,
    )

    /**
     * decocms/chat#717: every agent of yours here comes as `mine` (the runner's and the ones opened
     * by hand), renamed and removed through room-agents; a connection that runs none stays a session.
     * The switch is your intent ([RoomAgentRow.on]); a session opened by hand whose session is gone has none
     * (owner, msg 7481): only its terminal opens it again.
     */
    private fun roomAgents(rows: List<RoomAgentRow>, yours: List<RoomAgent>, now: Long): List<Mine> {
        val ids = rows.map { it.id }.toSet()
        val agents = rows.map { a ->
            val process = yours.firstOrNull { it.agentId != null && it.agentId == a.process } ?: yours.firstOrNull { it.agent == a.id }
            val live = live(a, now)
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
                switch = Switch(agent = a.id).takeIf { live.status.kind != AgentStatus.Kind.Closed },
                context = process?.context,
                persona = a.id,
                roomAgent = true,
                live = live,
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

    /** The names tried before a clash is said (web `bring`). */
    const val NAME_TRIES = 5

    /**
     * One tap adds with the next free name; a name in use that the list does not show (409, e.g. a person's) goes to
     * the next one, up to [NAME_TRIES] times. Returns the name it got; any other refusal is thrown.
     */
    suspend fun addWithFreeName(kind: String, taken: Set<String>, add: suspend (String) -> String?): String {
        val refused = mutableSetOf<String>()
        while (true) {
            val name = freeName(kind, taken + refused)
            try {
                return add(name) ?: name
            } catch (e: ApiException) {
                refused += name
                if (e.status != 409 || refused.size >= NAME_TRIES) throw e
            }
        }
    }

    /** Your agents here, by id: one more while the prompt waits means yours arrived (web `known`). */
    fun mineIds(room: AgentsRoom): Set<String> = (room.mine?.map { it.id } ?: room.personas.map { it.id }).toSet()

    /** The short prompt of "Adicionar agent" (web model.ts `connectPrompt`): llms.txt has the steps. */
    fun connectPrompt(origin: String, roomId: String): String {
        val base = origin.trimEnd('/')
        return "Read $base/llms.txt and set up deco.chat for this project. Room: $base/b/$roomId"
    }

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
    data class Meter(val kind: MeterKind, val percent: Double, val resetAt: Double?)

    /** Contexto, Sessão de 5h and Semana, each only when known and not reset yet. */
    fun meters(context: RoomAgent.Context?, nowSeconds: Double = System.currentTimeMillis() / 1000.0): List<Meter> {
        context ?: return emptyList()
        return listOfNotNull(
            context.percent?.let { Meter(MeterKind.Context, it.toDouble(), null) },
            context.limits?.get("five_hour")?.takeIf { it.r > nowSeconds }?.let { Meter(MeterKind.FiveHour, it.p, it.r) },
            context.limits?.get("seven_day")?.takeIf { it.r > nowSeconds }?.let { Meter(MeterKind.Week, it.p, it.r) },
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
