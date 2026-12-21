package cx.deco.android.features.apps

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomAppShare
import cx.deco.android.features.chat.copy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A file's share state belongs to one account and room. Cards and the open app use the same state. */
internal class AppShareModel(
    private val api: ChatApi,
    private val roomId: String,
    private val fileId: String,
) : ViewModel() {
    data class State(
        val link: RoomAppShare? = null,
        val known: Boolean = false,
        val busy: Boolean = false,
        val failed: Boolean = false,
    )

    private val state = MutableStateFlow(State())
    val ui = state.asStateFlow()

    suspend fun refresh() = update { api.roomAppShare(roomId, fileId) }

    suspend fun publish(): RoomAppShare? {
        if (!state.value.known || state.value.link != null) return null
        return if (update { api.publishRoomApp(roomId, fileId) }) state.value.link else null
    }

    suspend fun revoke(): Boolean {
        val link = state.value.link ?: return false
        return update {
            api.revokeRoomAppShare(link.token)
            null
        }
    }

    private suspend fun update(action: suspend () -> RoomAppShare?): Boolean {
        val previous = state.value
        if (previous.busy) return false
        state.value = previous.copy(busy = true, failed = false)
        return try {
            state.value = State(link = action(), known = true)
            true
        } catch (cancelled: CancellationException) {
            state.value = previous
            throw cancelled
        } catch (_: Exception) {
            state.value = previous.copy(failed = true)
            false
        }
    }
}

@Composable
internal fun AppShareButton(roomId: String, fileId: String) {
    val container = LocalAppContainer.current
    val personal by container.me.state.collectAsStateWithLifecycle()
    val account = personal.me?.email ?: return
    val model = viewModel(key = "app-share/$account/$roomId/$fileId") {
        AppShareModel(container.api, roomId, fileId)
    }
    val state by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(model) { mutableStateOf(false) }
    LaunchedEffect(model) { model.refresh() }

    fun tell(text: Int) {
        if (container.me.state.value.me?.email == account) {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    fun copyLink(link: RoomAppShare) {
        if (container.me.state.value.me?.email == account) {
            copy(context, link.url)
            tell(R.string.apps_share_copied)
        }
    }

    fun turnOff() = scope.launch {
        if (model.revoke()) tell(R.string.apps_share_disabled)
    }

    val link = state.link
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("apps.share/$fileId")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_chat_link), stringResource(R.string.apps_share_access))
                if (link != null) Text(stringResource(R.string.apps_share_public))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val active = state.known && !state.busy
            DropdownMenuItem(
                text = { ShareOption(link == null && state.known, R.string.apps_share_private, R.string.apps_share_private_hint) },
                onClick = { turnOff() },
                enabled = active && link != null,
            )
            DropdownMenuItem(
                text = { ShareOption(link != null, R.string.apps_share_public, R.string.apps_share_public_hint) },
                onClick = { scope.launch { model.publish()?.let(::copyLink) } },
                enabled = active && link == null,
            )
            if (link != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.apps_share_copy)) },
                    onClick = { copyLink(link); open = false },
                    enabled = active,
                )
            }
            if (state.failed) DropdownMenuItem(
                text = {
                    Column {
                        Text(stringResource(R.string.apps_share_failed))
                        Text(stringResource(R.string.apps_share_retry), style = MaterialTheme.typography.bodySmall)
                    }
                },
                onClick = { scope.launch { model.refresh() } },
            )
        }
    }
}

@Composable
private fun ShareOption(selected: Boolean, title: Int, hint: Int) {
    Column {
        Text((if (selected) "✓ " else "") + stringResource(title))
        Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
    }
}
