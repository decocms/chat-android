package cx.deco.android.debug

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.AgentUsage
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.CallableAgent
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomAgentRow
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomMachine
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.features.room.Header
import cx.deco.android.features.room.Member
import cx.deco.android.features.room.Team
import cx.deco.android.features.room.TeamAgentsSheet

private const val ME = "ana@example.test"
private const val BRUNA = "bruna@example.test"
private const val COLEGA = "colega@example.test"

/**
 * Pessoas with design "B" (decocms/chat#1374), the web's test data: you ("ana") with 5 agents and their plan usage,
 * Bruna Teste with 5, Colega de Teste with 2. `list` = the rows, `menu` = Colega's ⋮ open, `sheet` = Bruna's agents,
 * `mine` = your agents (Uso, pace, projection, mini bars). Nothing talks to a server.
 */
@Composable
fun TeamGallery(mode: String) {
    val now = remember { System.currentTimeMillis() }
    val state = remember {
        RoomState().apply(
            RoomEvent.State(
                RoomSnapshot(
                    me = ME,
                    members = listOf(ME, BRUNA, COLEGA),
                    online = listOf(ME),
                    names = mapOf(ME to "ana", BRUNA to "Bruna Teste", COLEGA to "Colega de Teste"),
                    acks = listOf(Ack(1, ME, "claude-opus-5-5", "doing", (now - 2 * 60_000).toDouble(), name = "claude")),
                ),
            ),
            MAIN_THREAD,
        )
    }
    val room = remember { sampleAgents(now) }
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Header(stringResource(R.string.people_online, 1))
            Member(ME, true, state, room, null, onAgents = {}, onDm = {}, onRemove = {}, now = now)
            Header(stringResource(R.string.people_offline, 2))
            Member(BRUNA, false, state, room, null, onAgents = {}, onDm = {}, onRemove = {}, now = now)
            Member(COLEGA, false, state, room, null, onAgents = {}, onDm = {}, onRemove = {}, menuOpen = mode == "menu", now = now)
        }
        val who = when (mode) {
            "sheet" -> BRUNA
            "mine" -> ME
            else -> null
        }
        if (who != null) {
            TeamAgentsSheet(who, state.displayName(who), Team.marks(room, state.acks, who, ME, now), mine = who == ME, onDismiss = {})
        }
    }
}

private fun sampleAgents(now: Long): AgentsRoom {
    val h = Team.HOUR
    fun usage(five: Double, week: Double, fiveLeftH: Long, weekLeftH: Long, account: Boolean = false) = AgentUsage(
        fiveHour = AgentUsage.Window(five, ((now + fiveLeftH * h) / 1000).toDouble()),
        sevenDay = AgentUsage.Window(week, ((now + weekLeftH * h) / 1000).toDouble()),
        at = (now - 60_000).toDouble(),
        account = if (account) AgentUsage.Account(ME, "max") else null,
    )
    val mine = listOf(
        RoomAgentRow("a1", "claude", "claude", "m1", "testmac", on = true, online = true, listening = true, process = "p1", usage = usage(64.0, 38.0, 2, 90, account = true)),
        RoomAgentRow("a2", "claude-api", "claude", "m1", "testmac", on = true, online = true, listening = true, usage = usage(8.0, 12.0, 4, 120)),
        RoomAgentRow("a3", "codex", "codex", "m1", "testmac", on = false, online = true, usage = usage(22.0, 31.0, 3, 100)),
        RoomAgentRow("a4", "codex-ci", "codex", "m1", "testmac", on = false, online = true),
        RoomAgentRow("a5", "claude-docs", "claude", "m1", "testmac", on = false, online = true, usage = usage(0.0, 54.0, 5, 60)),
    )
    fun other(email: String, name: String, who: String) =
        RoomAgent(email, who = who, name = name, listening = true, seenAt = (now - 30_000).toDouble(), context = if (name == "claude") RoomAgent.Context(18.0, 100.0) else null)
    return AgentsRoom(
        agents = listOf(
            RoomAgent(ME, who = "claude-opus-5-5", name = "claude", agentId = "p1", listening = true, seenAt = now.toDouble(), context = RoomAgent.Context(18.0, 100.0)),
            other(BRUNA, "claude", "claude-opus-5-5"),
            other(BRUNA, "codex", "codex"),
            other(BRUNA, "claude-api", "claude-sonnet-4-5"),
            other(BRUNA, "codex-ci", "codex-mini"),
            other(BRUNA, "claude-docs", "claude-haiku-4-5"),
            other(COLEGA, "claude", "claude-opus-5-5"),
            other(COLEGA, "codex", "codex"),
        ),
        machines = listOf(RoomMachine("m1", "testmac")),
        callable = mine.map { CallableAgent(it.id, it.name, ME, "agent", it.kind, "m1", it.on, it.listening, process = it.process) },
        mine = mine,
    )
}
