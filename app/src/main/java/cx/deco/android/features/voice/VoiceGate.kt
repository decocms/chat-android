package cx.deco.android.features.voice

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.agents.Agents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * voice.entry's gate: the voice mode talks to your agent, so in a room where no agent of yours listens what you say
 * would go nowhere (Dex talked and nobody answered). The entry is not dead: a tap there explains why and leads to
 * the room's agents (✻: connect, turn on, add), with "Abrir mesmo assim". From `GET /api/books/:id/agents` (each
 * agent's `listening`, refetched when /ws-me says this room's agents changed) and your fresh `doing` acks. Pure.
 */
enum class VoiceGate {
    /** An agent of yours listens here (or is working on something of yours). */
    Ready,

    /** No agent of yours in this room at all. */
    NoAgent,

    /** Your agent is switched off in this room. */
    Off,

    /** Your agent is here and on but not listening now (its machine is off, the session closed). */
    NotListening;

    companion object {
        fun of(agents: AgentsRoom, state: RoomState, me: String?, now: Long = System.currentTimeMillis()): VoiceGate {
            val who = state.me ?: me
            val listening = agents.agents.any { it.email == who && it.listening } ||
                agents.personas.any { it.listening } || agents.mine.orEmpty().any { it.listening }
            val working = state.acks.any { it.email == who && it.status == "doing" && now - it.ts < Agents.FRESH_MS }
            return when {
                listening || working -> Ready
                !Agents.hasAgent(agents, who) -> NoAgent
                !agents.claudeOn && agents.mine.orEmpty().none { it.on } -> Off
                else -> NotListening
            }
        }
    }
}

/** The agents of [roomId], refreshed when /ws-me says they changed; null until loaded (or when it can't be). */
@Composable
fun rememberRoomAgents(roomId: String): AgentsRoom? {
    val container = LocalAppContainer.current
    val agents by produceState<AgentsRoom?>(null, roomId) {
        value = loadAgents(container, roomId) ?: value
        container.me.agentsChanged.collect { if (it == roomId || it == "*") value = loadAgents(container, roomId) ?: value }
    }
    return agents
}

private suspend fun loadAgents(container: AppContainer, roomId: String): AgentsRoom? = try {
    withTimeoutOrNull(GATE_TIMEOUT_MS) { container.api.agentsRoom(roomId) }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/**
 * The room's voice entry: [open] when an agent of yours listens (or it can't be told: no answer), else the warning
 * ([VoiceGateDialog]) with a way to the agents pane ([onAgents], null = none here). Returns the tap.
 */
@Composable
fun rememberVoiceEntry(roomId: String, state: RoomState, onAgents: (() -> Unit)?, open: () -> Unit): () -> Unit {
    val container = LocalAppContainer.current
    val cached = rememberRoomAgents(roomId)
    val scope = rememberCoroutineScope()
    var gate by remember(roomId) { mutableStateOf<VoiceGate?>(null) }
    val current by rememberUpdatedState(state)
    val opener by rememberUpdatedState(open)
    gate?.let { reason ->
        VoiceGateDialog(
            reason,
            onAgents = onAgents?.let { go -> { gate = null; go() } },
            onAnyway = { gate = null; opener() },
            onDismiss = { gate = null },
        )
    }
    return {
        scope.launch {
            val me = container.me.state.value.me?.email
            fun check(agents: AgentsRoom?) = agents?.let { VoiceGate.of(it, current, me) }
            // A "not ready" from the cache is checked again (an agent that just started), never a "ready".
            val first = check(cached)
            val result = if (first == VoiceGate.Ready) first else check(loadAgents(container, roomId)) ?: first
            if (result == null || result == VoiceGate.Ready) opener() else gate = result
        }
    }
}

/** "Nenhum agent seu está ouvindo esta sala": why the voice mode would get no answer here, and what to do. */
@Composable
fun VoiceGateDialog(reason: VoiceGate, onAgents: (() -> Unit)?, onAnyway: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(A11y.Voice.GATE),
        title = {
            Text(
                stringResource(
                    when (reason) {
                        VoiceGate.NoAgent -> R.string.voice_gate_no_agent
                        VoiceGate.Off -> R.string.voice_gate_off
                        else -> R.string.voice_gate_not_listening
                    },
                ),
            )
        },
        text = {
            Column {
                Text(stringResource(R.string.voice_gate_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            if (onAgents != null) {
                Button(onClick = onAgents, modifier = Modifier.testTag(A11y.Voice.GATE_AGENTS)) {
                    Text(stringResource(if (reason == VoiceGate.NoAgent) R.string.voice_gate_connect else R.string.voice_gate_agents))
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.voice_gate_ok)) }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onAnyway, modifier = Modifier.testTag(A11y.Voice.GATE_ANYWAY)) { Text(stringResource(R.string.voice_gate_anyway)) }
                if (onAgents != null) TextButton(onClick = onDismiss) { Text(stringResource(R.string.voice_cancel)) }
            }
        },
    )
}

private const val GATE_TIMEOUT_MS = 4_000L
