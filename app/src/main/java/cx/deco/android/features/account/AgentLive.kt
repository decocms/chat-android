package cx.deco.android.features.account

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentUsage
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.features.chat.MentionRank
import kotlin.math.roundToInt

/**
 * profile.agent-card (decocms/chat web/features/profile/agentLive.ts): what the room already knows about one agent
 * (its roster, presence and acks), the live half of its card. No request of its own; every field is null when the
 * room does not say it.
 */
data class AgentLive(
    /** Its kind (claude, codex…) or the model it reported: picks its mark. */
    val kind: String?,
    /** The model its process reports (claude-opus-4-5…); null = no process here. */
    val model: String?,
    val sandbox: Boolean,
    /** Its switch here; null = not said (another person's agent: on while it runs). */
    val on: Boolean?,
    val listening: Boolean,
    val working: Boolean,
    val context: RoomAgent.Context?,
    /** Its machine's name (only your own agents say it). */
    val machine: String?,
    val seenAt: Double?,
    /** Its last "doing" ack, still fresh: what it works on, and where. */
    val task: Task?,
    /** Its `a_` id when it is yours (the switch's target). */
    val id: String?,
    /** Its client's plan usage on its machine; only your own agents say it. */
    val usage: AgentUsage?,
) {
    data class Task(val note: String?, val msgId: Long, val thread: String)

    /** web usageAccount: the account its plan usage belongs to, the plan capitalized. */
    data class Account(val email: String, val org: String?, val plan: String?)

    companion object {
        /** A "doing" ack older than this is not current work (chat/model.ts messageFooters says the same). */
        const val DOING_MS = 20 * 60_000L

        fun of(
            room: AgentsRoom?,
            acks: List<Ack>,
            messages: Map<Long, Message>,
            me: String?,
            now: Long,
            owner: String,
            name: String,
        ): AgentLive? {
            room ?: return null
            val row = room.callable.firstOrNull { it.email == owner && it.name == name }
            val process = room.agents.firstOrNull { row?.process != null && it.agentId == row.process }
                ?: room.agents.firstOrNull { it.email == owner && it.name == name }
            val mine = room.mine?.firstOrNull { owner == me && (it.id == row?.id || it.name == name) }
            if (row == null && process == null && mine == null) return null
            val machineId = row?.machine ?: mine?.machine ?: process?.machine
            val ack = acks.filter { it.email == owner && it.name == name }.maxByOrNull { it.ts }
            val task = if (ack?.status == "doing" && now - ack.ts < DOING_MS) {
                Task(ack.note, ack.msgId, messages[ack.msgId]?.thread ?: "main")
            } else null
            return AgentLive(
                kind = row?.kind ?: mine?.kind ?: process?.who,
                model = process?.who,
                sandbox = row?.source == "sandbox",
                on = row?.on ?: mine?.on ?: if (process != null) true else null,
                listening = row?.listening ?: mine?.listening ?: process?.listening ?: false,
                working = (mine?.working == true) || task != null,
                context = row?.context ?: process?.context,
                machine = mine?.machineName ?: room.machines.firstOrNull { it.id == machineId }?.name,
                seenAt = process?.seenAt,
                task = task,
                id = mine?.id ?: if (owner == me && row?.source == "agent") row.id else null,
                usage = mine?.usage,
            )
        }

        fun account(usage: AgentUsage?): Account? {
            val a = usage?.account ?: return null
            val plan = a.plan ?: usage.plan
            return Account(a.email, a.org, plan?.replaceFirstChar { it.uppercase() })
        }

        /** shared/refs/format.ts ownerHandle: the person's @handle, else their email's local part, folded. */
        fun ownerHandle(email: String, handle: String?): String =
            MentionRank.fold(handle?.takeIf { it.isNotEmpty() } ?: email.substringBefore('@'))

        /** shared/refs/format.ts agentFullName: `<handle>-<agent>` (`@bruna-claude`). */
        fun fullName(name: String, handle: String): String = MentionRank.fold("$handle-$name")

        /** web room-sidebar/model.ts contextPercent. */
        fun contextPercent(tokens: Double, window: Double): Int =
            if (tokens.isFinite() && window.isFinite() && window > 0) (tokens / window * 100).roundToInt().coerceIn(0, 100) else 0

        private val MODEL = Regex("^claude-(opus|sonnet|haiku|fable)-(\\d+)-(\\d+)(?:-\\d{8})?$", RegexOption.IGNORE_CASE)

        /** web chat/model.ts prettyModel: claude-opus-4-5 → Claude Opus 4.5. */
        fun prettyModel(value: String): String = MODEL.matchEntire(value)?.let { m ->
            val family = m.groupValues[1]
            "Claude ${family.replaceFirstChar { it.uppercase() }} ${m.groupValues[2]}.${m.groupValues[3]}"
        } ?: value
    }
}
