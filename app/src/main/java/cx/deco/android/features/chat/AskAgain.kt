package cx.deco.android.features.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomAgentsReads
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.designsystem.DecoButton
import cx.deco.android.features.account.AgentLive
import cx.deco.android.features.agents.Agents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * "Pedir de novo" (deco.chat thread 3a2c316c; web chat/MessageFooter.svelte, Message.svelte `askAgain`,
 * room-scope/controller.ts `agentSwitch`): what the "– X parou" line under your own request can do. [ask] replies to
 * the request with "@<agent> retoma isto?" ([ChatModel.askAgain]); [offRow] is your agent's row here when it is
 * switched off, and then the line offers "Ligar <agent>" ([turnOn], the same switch as "Seus agents").
 */
class ResumeActions(
    val asking: (Long) -> Boolean,
    val ask: (Message, String) -> Unit,
    val offRow: (Ack) -> Agents.Mine?,
    val turnOn: (Agents.Mine) -> Unit,
    val turningOn: (Agents.Mine) -> Boolean,
)

/**
 * Your agents' switches in this room, for "Ligar <agent>": read (the room's one agents read) only while a footer needs
 * them, again on the /ws-me `agents` notice for the room. [row]: web `ownAgentRow` (by its id, else its @name).
 */
@Stable
class OwnAgentSwitches(private val api: ChatApi, private val roomId: String, private val scope: CoroutineScope) {
    var rows by mutableStateOf<List<Agents.Mine>>(emptyList())
        private set
    var busy by mutableStateOf<Set<String>>(emptySet())
        private set

    suspend fun read(me: String?) {
        try {
            rows = Agents.mine(api.agentsRoom(roomId), me)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Warnings.log("agents", e)
        }
    }

    fun row(ack: Ack, me: String?): Agents.Mine? {
        if (me == null || ack.email != me) return null
        val agent = Footers.agentOf(ack.name, ack.who)
        return rows.firstOrNull { r -> if (ack.agentId != null && r.roomAgent) r.key == ack.agentId else r.name == agent }
    }

    /** Its switch on here (POST /api/books/:id/delivery), then the server's copy. [failed]: the room's snackbar. */
    fun turnOn(row: Agents.Mine, me: String?, failed: (Throwable, () -> Unit) -> Unit) {
        val switch = row.switch ?: return
        if (row.key in busy) return
        busy = busy + row.key
        scope.launch {
            try {
                api.setDelivery(roomId, true, persona = switch.persona, machine = switch.machine, agent = switch.agent)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Warnings.log("delivery", e)
                failed(e) { turnOn(row, me, failed) }
            } finally {
                read(me)
                busy = busy - row.key
            }
        }
    }
}

/** [OwnAgentSwitches] for the open room; read only while [needed] (a "parou" line of one of your agents is drawn). */
@Composable
fun rememberOwnAgentSwitches(api: ChatApi, roomId: String, me: String?, changes: Flow<String>, needed: Boolean): OwnAgentSwitches {
    val scope = rememberCoroutineScope()
    val switches = remember(api, roomId) { OwnAgentSwitches(api, roomId, scope) }
    LaunchedEffect(switches, me, needed) {
        if (!needed) return@LaunchedEffect
        switches.read(me)
        RoomAgentsReads.notices(changes, roomId).collect { switches.read(me) }
    }
    return switches
}

/**
 * The line under your request an agent stopped on: "– claude de Leo parou · há 25 min" (or "· sem resposta" after
 * [Footers.RESUME_TRIES] tries), then a small outline button: "↻ Pedir de novo", or "Ligar <agent>" when it is your
 * agent and off here. Without [actions] (a row that cannot act), the line alone.
 */
@Composable
internal fun ResumeLine(message: Message, status: Footers.Status, who: String, now: Long, actions: ResumeActions?) {
    val resume = status.resume ?: return
    val style = MaterialTheme.typography.labelSmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val tail = if (resume.tries >= Footers.RESUME_TRIES) stringResource(R.string.chat_ack_no_answer) else RelativeTime.relative(status.ack.ts, now)
    val text = stringResource(R.string.chat_ack_stopped, who) + " · " + tail
    val askText = stringResource(R.string.chat_ask_again_text, resume.tag)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, Modifier.weight(1f, fill = false), style = style, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (actions == null) return@Row
        val off = actions.offRow(status.ack)
        if (off != null) {
            val name = status.ack.name?.takeIf { it.isNotEmpty() } ?: AgentLive.prettyModel(status.ack.who)
            DecoButton.Base(
                onClick = { actions.turnOn(off) },
                variant = DecoButton.Variant.Outline,
                modifier = Modifier.testTag(A11y.Chat.resumeTurnOn(message.id)),
                enabled = !actions.turningOn(off),
                size = DecoButton.Size.Xs,
            ) {
                Text(stringResource(R.string.chat_turn_on_agent, name), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        } else {
            DecoButton.Base(
                onClick = { actions.ask(message, askText) },
                variant = DecoButton.Variant.Outline,
                modifier = Modifier.testTag(A11y.Chat.resumeAsk(message.id)),
                enabled = !actions.asking(message.id),
                size = DecoButton.Size.Xs,
            ) {
                Icon(painterResource(R.drawable.ic_files_reload), contentDescription = null, Modifier.size(IconSize.xs))
                Text(stringResource(R.string.chat_ask_again), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
