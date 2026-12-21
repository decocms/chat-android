package cx.deco.android.features.account

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import cx.deco.android.designsystem.IconButton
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
 * "Seu agent" (user-center.box) on the home: with no Claude connected, the box says so. Draws nothing otherwise. No
 * "N precisam de você · Abrir Inbox" here: the bar's Inbox tab carries that number and opens the Inbox (decocms/chat
 * #1493, Gimenes msg 3484; the web keeps it on a computer's sidebar only).
 */
@Composable
fun UserCenterBox(model: UserCenterModel, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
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
