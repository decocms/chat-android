package cx.deco.android.features.account

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.ui.Avatar
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


/**
 * The user center on the phone (user-center.box, user-center.agent-ask):
 * "Seu agent" and how many questions your agents wait on you for, on top of
 * the home's list. Web `features/user-center/`; iOS `UserCenterBox`. The face,
 * its count and the account menu are the home's (`features/home/HomeScreen.kt`).
 */
class UserCenterModel(private val api: ChatApi, private val me: MeRepository) : ViewModel() {
    data class State(
        /** Whether a Claude of yours is connected (any grant); null = not known yet. */
        val agentConnected: Boolean? = null,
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
}

/**
 * "Seu agent" (user-center.box) on the home. Your agents' questions are one quiet line, "N precisam de você ·
 * Abrir Inbox", that opens the smart Inbox: its summary is the one place to act on them (decocms/chat #1355, web
 * `InboxShortcut`; it replaced the inline Aprovar / Responder of each ask). With no question and no Claude connected,
 * the box says so. Draws nothing otherwise.
 */
@Composable
fun UserCenterBox(model: UserCenterModel, onOpenInbox: () -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val asks = AccountRules.agentAsks(account.me)
    if (asks.isNotEmpty()) {
        InboxShortcut(asks.size, onOpenInbox, modifier)
        return
    }
    if (state.agentConnected != false) return
    Surface(modifier.fillMaxWidth().testTag(A11y.Home.USER_CENTER), shape = Radius.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("✻", color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.your_agent), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.agent_not_connected), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "2 precisam de você · Abrir Inbox": a red dot, the count, and the link (web `user-center/InboxShortcut.svelte`). */
@Composable
fun InboxShortcut(count: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth()
            .clip(Radius.controlShape)
            .clickable(onClick = onOpen)
            .heightIn(min = 36.dp)
            .padding(horizontal = 10.dp)
            .testTag(A11y.Brief.INBOX_SHORTCUT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(DecoColors.destructive))
        Text(
            pluralStringResource(R.plurals.inbox_shortcut_needs, count, count),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        Text("·", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.inbox_shortcut_open),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
