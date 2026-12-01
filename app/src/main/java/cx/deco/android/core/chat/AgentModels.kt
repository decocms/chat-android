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
    /** The agent CLIs it has → version (claude, codex, agy, opencode); empty = an older CLI. */
    val kinds: Map<String, String> = emptyMap(),
) {
    val isSandbox: Boolean get() = kind == "sandbox"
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
