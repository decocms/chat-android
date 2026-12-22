package cx.deco.android.features.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomAccess
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Where you stand with a room you may not be in yet (`/auth/room/:id`):
 * ask for access, accept or decline an invite, or "Sala não encontrada"
 * (auth.access-request, auth.invite-accept, auth.room-missing). iOS:
 * `App/Features/Room/RoomGate.swift`; web: the access page.
 */
class RoomGateModel(
    private val api: ChatApi,
    private val roomId: String,
    /** Already in your rooms (/api/me): straight in, no request. */
    known: Boolean,
    /** Called after joining or declining, so /api/me is read again. */
    private val onChanged: suspend () -> Unit,
    private val pollMs: Long = 15_000,
) : ViewModel() {
    /** [error] = "Não deu para <ação>." (a string resource); the raw reason only in the log. */
    data class State(val access: RoomAccess? = null, @param:androidx.annotation.StringRes val error: Int? = null, val busy: Boolean = false) {
        val member: Boolean get() = access?.state == MEMBER
    }

    private val _state = MutableStateFlow(State(access = if (known) RoomAccess(MEMBER) else null))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        if (!known) load()
    }

    fun load() {
        viewModelScope.launch {
            try {
                val access = api.access(roomId)
                _state.update { it.copy(access = access, error = null) }
                if (access.state == ASKED) waitForAccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cx.deco.android.features.chat.Warnings.log("gate", e)
                _state.update { it.copy(error = R.string.gate_load_failed) }
            }
        }
    }

    fun requestAccess() = act(R.string.gate_request_failed) {
        api.requestAccess(roomId)
        _state.update { it.copy(access = RoomAccess(ASKED, it.access?.title)) }
        waitForAccess()
    }

    fun accept() = act(R.string.home_accept_invite_failed) {
        api.answerInvite(roomId, yes = true)
        onChanged()
        _state.update { it.copy(access = RoomAccess(MEMBER, it.access?.title)) }
    }

    fun decline() = act(R.string.home_decline_invite_failed) {
        api.answerInvite(roomId, yes = false)
        _state.update { it.copy(access = RoomAccess(DECLINED, it.access?.title)) }
        onChanged()
    }

    /** Asked: keep checking, and open the room the moment someone lets you in (as the web's access page). */
    private fun waitForAccess() {
        viewModelScope.launch {
            while (_state.value.access?.state == ASKED) {
                delay(pollMs)
                val now = runCatching { api.access(roomId) }.getOrNull() ?: continue
                if (now.state != ASKED) {
                    if (now.state == MEMBER) onChanged()
                    _state.update { it.copy(access = now) }
                }
            }
        }
    }

    private fun act(@androidx.annotation.StringRes action: Int, block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cx.deco.android.features.chat.Warnings.log("gate", e)
                _state.update { it.copy(error = cx.deco.android.features.chat.Warnings.text(e, action)) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    companion object {
        const val MEMBER = "member"
        const val ASKED = "asked"
        /** Local only: you said no to the invite. */
        const val DECLINED = "declined"
    }
}

/**
 * The gate in front of a room: a member goes straight to [room]; anyone else
 * sees what fits. Wrap the room's destination with it.
 */
@Composable
fun RoomGate(model: RoomGateModel, onBack: () -> Unit, onOpenHome: () -> Unit, room: @Composable () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    if (state.member) return room()
    Scaffold(topBar = { DecoTopBar("", onBack = onBack, backTag = A11y.Room.BACK) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).testTag(A11y.Gate.ROOT), contentAlignment = Alignment.Center) {
            Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Gate(state, model, onOpenHome)
                val error = state.error
                if (error != null && state.access != null) {
                    Text(stringResource(error), style = MaterialTheme.typography.bodySmall, color = DecoColors.destructive, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun Gate(state: RoomGateModel.State, model: RoomGateModel, onOpenHome: () -> Unit) {
    val access = state.access
    val title = access?.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.room_title)
    when (access?.state) {
        null -> if (state.error != null) {
            Text(stringResource(state.error), color = DecoColors.destructive, textAlign = TextAlign.Center)
            TextButton(onClick = model::load) { Text(stringResource(R.string.retry)) }
        } else {
            CircularProgressIndicator()
        }
        "ask" -> {
            Title(title)
            Muted(stringResource(R.string.gate_not_in))
            Primary(stringResource(R.string.gate_ask), A11y.Gate.ASK, state.busy, model::requestAccess)
        }
        RoomGateModel.ASKED -> {
            Title(title)
            Text("✓ " + stringResource(R.string.gate_asked), color = DecoColors.success, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag(A11y.Gate.ASKED))
            Muted(stringResource(R.string.gate_asked_body))
        }
        "invited" -> {
            Title(title)
            Muted(access.inviter?.let { stringResource(R.string.gate_invited_by, it) } ?: stringResource(R.string.gate_invited))
            Primary(stringResource(R.string.gate_accept), A11y.Gate.ACCEPT, state.busy, model::accept)
            TextButton(onClick = model::decline, enabled = !state.busy, modifier = Modifier.testTag(A11y.Gate.DECLINE)) {
                Text(stringResource(R.string.gate_decline), color = DecoColors.destructive)
            }
        }
        RoomGateModel.DECLINED -> {
            Title(title)
            Muted(stringResource(R.string.gate_declined))
            TextButton(onClick = onOpenHome) { Text(stringResource(R.string.gate_open_home)) }
        }
        RoomGateModel.MEMBER -> CircularProgressIndicator()
        // "missing", "out" (as iOS), and anything newer than this app.
        else -> {
            Text("?", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.gate_missing),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag(A11y.Gate.MISSING),
            )
            Muted(stringResource(R.string.gate_missing_body))
            Primary(stringResource(R.string.gate_open_home), A11y.Gate.HOME, busy = false, onOpenHome)
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)

@Composable
private fun Muted(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

@Composable
private fun Primary(label: String, tag: String, busy: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !busy, modifier = Modifier.defaultMinSize(minWidth = 200.dp, minHeight = 48.dp).testTag(tag)) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}
