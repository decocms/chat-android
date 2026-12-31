package cx.deco.android.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `GET /api/books/:id/agents` whole (shared/schemas.ts `AgentsResult`): your
 * switch here, everyone's agents, your machines and your agents (personas).
 * iOS: `AgentsRoom` in `ChatAPI.swift`.
 */
@Serializable
data class AgentsRoom(
    /** A seat of yours here (not a sandbox's) is on: "Ligar agent" reads it. */
    @SerialName("claude_on") val claudeOn: Boolean = false,
    val agents: List<RoomAgent> = emptyList(),
    val machines: List<RoomMachine> = emptyList(),
    val personas: List<RoomPersona> = emptyList(),
    val callable: List<CallableAgent> = emptyList(),
    /**
     * Your agents in this room (shared/schemas.ts `RoomAgentRow`, decocms/chat#717): the runner's
     * and the ones opened by hand, with their switch. null = a server from before it ([personas]).
     */
    val mine: List<RoomAgentRow>? = null,
    /** Everyone's agents here by the tag that names them ([RosterAgent.handle]): "Criar com o seu agent" mentions yours. */
    val roster: List<RosterAgent> = emptyList(),
)

/** One of your computers (`deco-chat herdr`) or sandboxes in this room, with its switch here. */
@Serializable
data class RoomMachine(
    val id: String,
    val name: String = "",
    /** herdr, herdr-app or sandbox. */
    val kind: String = "",
    val online: Boolean = false,
    val on: Boolean = false,
    /** The agent CLIs it has → version (claude, codex, agy, opencode); null = an older CLI, empty = none installed. */
    val kinds: Map<String, String>? = null,
    /** Last time its app was heard from (ms). */
    @SerialName("seen_at") val seenAt: Double? = null,
) {
    val isSandbox: Boolean get() = kind == "sandbox"
}

/**
 * One of your agents in this room (src/agentEntity.ts, `/api/books/:id/room-agents`): its name
 * is its @ in every room; its switch here is the delivery switch with `{ agent: id }`.
 */
@Serializable
data class RoomAgentRow(
    /** `a_…` */
    val id: String,
    val name: String = "",
    val kind: String = "claude",
    val machine: String? = null,
    @SerialName("machine_name") val machineName: String? = null,
    /** Its machine's runner opens it (added for that machine); else a session opened by hand. */
    val managed: Boolean = false,
    val online: Boolean = false,
    val on: Boolean = false,
    val listening: Boolean = false,
    val working: Boolean = false,
    /** The connection that runs it now ([RoomAgent.agentId]), when one does. */
    val process: String? = null,
    /** Its client's plan usage on its machine (5 hours, week), as its runner last reported it; null = unknown. */
    val usage: AgentUsage? = null,
    /** agents.off-reason: why the server turned its switch off (src/switchSettle.ts); null when its person did, or it is on. */
    @SerialName("off_reason") val offReason: String? = null,
    /** With [offReason]: the last lines its terminal showed when its runner gave up opening it. */
    @SerialName("off_detail") val offDetail: String? = null,
    // agents.status (decocms/chat#1616, shared/agentStatus.ts): what the status line reads. All optional: an older
    // server sends none of them, and the line falls back to what [on], [online] and [listening] say.
    /** A session bound it after its switch was turned on (it ran in this turn on). */
    val ran: Boolean? = null,
    /** That session ended since. */
    val ended: Boolean? = null,
    /** Since when its machine's hub is down (epoch ms), when it is. */
    @SerialName("down_at") val downAt: Long? = null,
    /** A live session runs it. */
    val bound: Boolean? = null,
    /** Its machine's runner is older than the desired list (it opens nothing). */
    @SerialName("cli_old") val cliOld: Boolean? = null,
    /** Its opening stages here (epoch ms, the server's clock; [serverNow] is that clock at the answer). */
    @SerialName("switched_at") val switchedAt: Long? = null,
    @SerialName("runner_at") val runnerAt: Long? = null,
    @SerialName("started_at") val startedAt: Long? = null,
    @SerialName("server_now") val serverNow: Long? = null,
    /** A runner's agent that is on and failed since it last listened: how many times the server opened it again. */
    val retries: Int? = null,
    /** With [retries]: why its last start failed (the [offReason] enum). */
    @SerialName("fail_reason") val failReason: String? = null,
    /** With [failReason] `missing`: its machine's platform (`win32`, `darwin`, `linux`), for the install command. */
    @SerialName("fail_detail") val failDetail: String? = null,
)

/**
 * The plan usage of the account an agent runs with on its machine (decocms/chat shared/subscriptionUsage.ts
 * `UsageEntry`): account-level, so every agent of that account on that computer says the same.
 */
@Serializable
data class AgentUsage(
    @SerialName("five_hour") val fiveHour: Window? = null,
    @SerialName("seven_day") val sevenDay: Window? = null,
    /** When it was read (epoch ms). */
    val at: Double = 0.0,
    /** Codex's plan_type ("plus", "pro"), when it says. */
    val plan: String? = null,
    val account: Account? = null,
) {
    /** [pct] = % used (0-100), [resetsAt] = when it resets (epoch s, 0 = unknown). */
    @Serializable
    data class Window(val pct: Double = 0.0, @SerialName("resets_at") val resetsAt: Double = 0.0)

    /** The account it belongs to: its email, and its plan ("Max 5x") and org when known. */
    @Serializable
    data class Account(val email: String = "", val plan: String? = null, val org: String? = null)
}

/** One of your agents (src/personas.ts): its name is its @ in every room. */
@Serializable
data class RoomPersona(
    val id: String,
    val name: String = "",
    val kind: String = "claude",
    val machine: String = "",
    @SerialName("machine_name") val machineName: String = "",
    val online: Boolean = false,
    val on: Boolean = false,
    /** A process of it waits on this room now. */
    val listening: Boolean = false,
)

/** Every @name you can call here (shared/callable.ts). */
@Serializable
data class CallableAgent(
    val id: String,
    val name: String = "",
    val email: String = "",
    /** agent, session or sandbox. */
    val source: String = "",
    val kind: String? = null,
    val machine: String? = null,
    val on: Boolean = false,
    val listening: Boolean = false,
    /** The connection that runs it now ([RoomAgent.agentId]), when one does. */
    val process: String? = null,
    /** How full its context is, as its process reports it. */
    val context: RoomAgent.Context? = null,
)

/** `GET /api/books/:id/sandboxes` (shared/schemas.ts `SandboxesResult`): your cloud machines in a room. */
@Serializable
data class SandboxList(
    /** Your freestyle.sh key is saved. */
    val connected: Boolean = false,
    /** Your Claude token is saved. */
    val claude: Boolean = false,
    val studio: Boolean = false,
    @SerialName("studio_orgs") val studioOrgs: List<StudioOrg> = emptyList(),
    val sandboxes: List<SandboxCard> = emptyList(),
)

@Serializable
data class StudioOrg(val slug: String, val name: String = "")

/** One sandbox (shared/schemas.ts `SandboxCard`). */
@Serializable
data class SandboxCard(
    val id: String,
    val name: String? = null,
    @SerialName("vm_id") val vmId: String = "",
    val ready: Boolean = false,
    val state: String? = null,
    val error: String? = null,
    val log: String? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    /** US$ per hour now. */
    val rate: Double? = null,
    /** US$ so far. */
    val cost: Double? = null,
    @SerialName("cost_unknown") val costUnknown: Boolean = false,
    /** "studio" = a deco Studio agent: no VM to pause, price or open a terminal on. */
    val provider: String? = null,
    /** A Studio agent's name in Studio; [name] is its @handle. */
    val title: String? = null,
) {
    val isStudio: Boolean get() = provider == "studio"
    val running: Boolean get() = state == "running"

    /** Still setting up, or between states (starting, pausing…): look again soon. */
    val preparing: Boolean get() = !ready || (!running && state.orEmpty().endsWith("ing"))
}

@Serializable
data class StudioProject(val id: String, val title: String = "")

/** `POST /api/sandboxes/:id/terminal`: a one-time pty credential and its socket URL. */
@Serializable
data class SandboxTerminal(val token: String, val url: String)

/** `POST /api/sandboxes/:id/setup`. */
@Serializable
data class SandboxSetup(val ok: Boolean = false, val log: String = "", val error: String? = null)
