package cx.deco.android.features.account

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.SentVia
import cx.deco.android.core.chat.params
import cx.deco.android.core.ui.Avatar
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.put
import java.util.UUID


/**
 * The user center on the phone (user-center.box, user-center.agent-ask):
 * "Seu agent" with what your agents ask you, on top of the home's list. Web
 * `features/user-center/`; iOS `UserCenterBox`. The face, its count and the
 * account menu are the home's (`features/home/HomeScreen.kt`).
 */
class UserCenterModel(private val api: ChatApi, private val realtime: ChatRealtime, private val me: MeRepository) : ViewModel() {
    data class State(
        /** Whether a Claude of yours is connected (any grant); null = not known yet. */
        val agentConnected: Boolean? = null,
        /** The ask being answered. */
        val busy: String? = null,
        /** The ask whose answer the room did not take. */
        val failed: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    val account: StateFlow<MeRepository.State> = me.state

    private var check: Job? = null

    /** A first agent can connect outside the app while Home is in the background. */
    fun onResume() {
        if (state.value.agentConnected == true) return
        check?.cancel()
        check = viewModelScope.launch {
            val connected = try {
                api.grants().isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (connected != null) _state.update { it.copy(agentConnected = connected) }
        }
    }

    /**
     * "Aprovar": the option as a reply to the question, in its thread, as the
     * room's own buttons do; the room clears the wait, and /api/me is read again.
     */
    fun approve(ask: Me.Wait) {
        val option = AccountRules.askApprove(ask) ?: return
        val replyTo = AccountRules.askMessage(ask) ?: return
        if (_state.value.busy != null) return
        _state.update { it.copy(busy = ask.id, failed = null) }
        viewModelScope.launch {
            val thread = ask.thread ?: MAIN_THREAD
            val ok = try {
                realtime.once(
                    ask.bookId,
                    thread,
                    "msg",
                    params {
                        put("thread", thread)
                        put("text", option)
                        put("files", JsonArray(emptyList()))
                        put("reply_to", replyTo)
                        put("client_id", UUID.randomUUID().toString())
                        put("sent_via", SentVia.ANDROID)
                    },
                )
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            _state.update { it.copy(busy = null, failed = if (ok) null else ask.id) }
            if (ok) me.load()
        }
    }
}

/**
 * "Seu agent" (user-center.box, user-center.agent-ask): whether your Claude is
 * connected, and the oldest question your agents wait on you for, from any
 * room. A permission gets "Aprovar" (answered right here) and "Detalhes";
 * anything else "Responder". Both open the message ([onOpen]: room, thread,
 * message). Shows only when there is a question or no agent is connected.
 */
@Composable
fun UserCenterBox(model: UserCenterModel, onOpen: (roomId: String, thread: String, messageId: Long?) -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val asks = AccountRules.agentAsks(account.me)
    if (asks.isEmpty() && state.agentConnected != false) return
    val ask = asks.firstOrNull()
    Surface(modifier.fillMaxWidth().testTag(A11y.Home.USER_CENTER), shape = Radius.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✻", color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        asks.size > 1 -> pluralStringResource(R.plurals.agents_need_you, asks.size, asks.size)
                        asks.size == 1 -> stringResource(R.string.agent_needs_you)
                        else -> stringResource(R.string.your_agent)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                when (state.agentConnected) {
                    true -> Text(stringResource(R.string.agent_connected), style = MaterialTheme.typography.labelSmall, color = DecoColors.success)
                    false -> Text(stringResource(R.string.agent_not_connected), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    null -> Unit
                }
            }
            if (ask != null) AskRow(ask, state, model, onOpen)
        }
    }
}

@Composable
private fun AskRow(ask: Me.Wait, state: UserCenterModel.State, model: UserCenterModel, onOpen: (String, String, Long?) -> Unit) {
    val approve = AccountRules.askApprove(ask)
    val open = { onOpen(ask.bookId, ask.thread ?: MAIN_THREAD, AccountRules.askMessage(ask)) }
    Surface(Modifier.fillMaxWidth().testTag(A11y.Home.agentAsk(ask.id)), shape = Radius.controlShape, color = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ask.room.orEmpty(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(AccountRules.askLine(ask), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (approve != null) {
                    Button(
                        onClick = { model.approve(ask) },
                        enabled = state.busy == null,
                        colors = ButtonDefaults.buttonColors(containerColor = DecoColors.success, contentColor = Color.White),
                        modifier = Modifier.testTag(A11y.Home.askApprove(ask.id)),
                    ) { Text(if (state.busy == ask.id) stringResource(R.string.ask_approving) else approve) }
                    OutlinedButton(onClick = open, modifier = Modifier.testTag(A11y.Home.askDetails(ask.id))) { Text(stringResource(R.string.ask_details)) }
                } else {
                    OutlinedButton(onClick = open, modifier = Modifier.testTag(A11y.Home.askReply(ask.id))) { Text(stringResource(R.string.ask_reply)) }
                }
            }
            if (state.failed == ask.id) {
                Text(stringResource(R.string.ask_failed), style = MaterialTheme.typography.bodySmall, color = DecoColors.destructive)
            }
        }
    }
}
