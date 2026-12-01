package cx.deco.android.features.account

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
import cx.deco.android.core.chat.params
import cx.deco.android.core.ui.Avatar
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.put
import java.util.UUID

private val Green = Color(0xFF009A41)

/**
 * The user center on the phone (user-center.*): your face with the count of
 * what is for you (and the account menu), and "Seu agent" with what your
 * agents ask you. Web `features/user-center/`; iOS `UserCenterBox` and the
 * face menu in `HomeView`. The home (track A) places [AccountButton] in its
 * top bar and [UserCenterBox] above the list.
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

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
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
 * Your face in the home's top bar (user-center.account-menu, user-center.count):
 * the number of what is for you on it, and a menu with your email,
 * Configurações, the home's extra screens when given, and Sair deste aparelho.
 */
@Composable
fun AccountButton(
    me: Me?,
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit,
    onSignOut: () -> Unit,
    onOpenArchived: (() -> Unit)? = null,
    onOpenCompany: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val count = AccountRules.noticeCount(me)
    val label = stringResource(R.string.account_label)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag(A11y.Home.ACCOUNT).semantics { contentDescription = label }) {
            Box {
                Avatar(email = me?.email.orEmpty(), name = me?.name.orEmpty(), size = 34.dp, photoVersion = me?.avatar)
                if (count > 0) {
                    Text(
                        "$count",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 5.dp, y = (-4).dp)
                            .defaultMinSize(minWidth = 16.dp)
                            .background(DecoColors.destructive, CircleShape)
                            .padding(horizontal = 4.dp)
                            .testTag(A11y.Home.CENTER_COUNT),
                    )
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (me != null) {
                Text(me.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                HorizontalDivider()
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.profile_see_mine)) }, onClick = { open = false; onOpenProfile() }, modifier = Modifier.testTag(A11y.Account.MY_PROFILE))
            DropdownMenuItem(text = { Text(stringResource(R.string.settings_title)) }, onClick = { open = false; onOpenSettings() }, modifier = Modifier.testTag(A11y.Account.OPEN))
            onOpenArchived?.let { go -> DropdownMenuItem(text = { Text(stringResource(R.string.archived_rooms)) }, onClick = { open = false; go() }, modifier = Modifier.testTag(A11y.Home.ARCHIVED)) }
            onOpenCompany?.let { go -> DropdownMenuItem(text = { Text(stringResource(R.string.company_rooms)) }, onClick = { open = false; go() }, modifier = Modifier.testTag(A11y.Home.COMPANY)) }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sign_out_here), color = DecoColors.destructive) },
                onClick = { open = false; confirmSignOut = true },
                modifier = Modifier.testTag(A11y.Account.MENU_SIGN_OUT),
            )
        }
    }
    if (confirmSignOut) {
        ConfirmDialog(
            title = stringResource(R.string.sign_out_confirm),
            action = stringResource(R.string.sign_out),
            onConfirm = { confirmSignOut = false; onSignOut() },
            onDismiss = { confirmSignOut = false },
        )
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
    Surface(modifier.fillMaxWidth().testTag(A11y.Home.USER_CENTER), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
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
                    true -> Text(stringResource(R.string.agent_connected), style = MaterialTheme.typography.labelSmall, color = Green)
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
    Surface(Modifier.fillMaxWidth().testTag(A11y.Home.agentAsk(ask.id)), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ask.room.orEmpty(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(AccountRules.askLine(ask), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (approve != null) {
                    Button(
                        onClick = { model.approve(ask) },
                        enabled = state.busy == null,
                        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.White),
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
