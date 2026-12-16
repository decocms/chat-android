package cx.deco.android.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `GET /api/books/<inbox>/agents`, the part "Seus agents" of the Inbox reads (decocms/chat shared/schemas.ts
 * `AgentsResult`): your agents in that room (`mine`), each with its switch and the plan usage its runner reported,
 * and your computers. iOS: `InboxAgents` in `App/Features/Home/SmartInbox.swift`.
 */
@Serializable
data class InboxAgents(
    val mine: List<Agent> = emptyList(),
    val machines: List<RoomMachine> = emptyList(),
) {
    /** One of your agents in this room (`RoomAgentRow`). */
    @Serializable
    data class Agent(
        val id: String,
        val name: String = "",
        val kind: String = "claude",
        val machine: String? = null,
        @SerialName("machine_name") val machineName: String? = null,
        val online: Boolean = false,
        val on: Boolean = false,
        val listening: Boolean = false,
        val working: Boolean = false,
        val usage: Usage? = null,
    )

    /** The plan usage of the account an agent runs with on its machine (5 hours, week), as its runner reported it. */
    @Serializable
    data class Usage(
        @SerialName("five_hour") val fiveHour: Window? = null,
        @SerialName("seven_day") val sevenDay: Window? = null,
    ) {
        /** [pct] = % used, [resetsAt] = when it resets (epoch s, 0 = unknown). */
        @Serializable
        data class Window(val pct: Double = 0.0, @SerialName("resets_at") val resetsAt: Double = 0.0)
    }
}
