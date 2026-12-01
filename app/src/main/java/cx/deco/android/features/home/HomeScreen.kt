package cx.deco.android.features.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.designsystem.Placeholder

/**
 * Home: the inbox of rooms. iOS: `App/Features/Home/` (HomeView, HomeModel,
 * InboxList, …). For now: who you are (from MeRepository) above the rooms placeholder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    model: HomeModel,
    onOpenSettings: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val handle by model.handle.collectAsStateWithLifecycle()
    Scaffold(
        modifier = Modifier.testTag(A11y.Home.ROOT),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                actions = {
                    TextButton(onClick = onOpenSettings, modifier = Modifier.testTag(A11y.Home.SETTINGS)) {
                        Text(stringResource(R.string.settings_title))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val me = state.me
            when {
                me != null -> AccountCard(me, handle)
                state.error != null -> ErrorState(
                    title = stringResource(R.string.home_me_failed),
                    message = state.error,
                    onRetry = model::load,
                    modifier = Modifier.weight(1f),
                    tag = A11y.Home.ERROR,
                )
                else -> LoadingState(Modifier.weight(1f), tag = A11y.Home.LOADING)
            }
            if (me != null) Placeholder(stringResource(R.string.home_empty), Modifier.weight(1f))
        }
    }
}

@Composable
private fun AccountCard(me: Me, handle: String?) {
    val name = me.name?.takeIf { it.isNotBlank() } ?: me.email.substringBefore('@')
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag(A11y.Home.ACCOUNT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(email = me.email, name = name, size = 48.dp, photoVersion = me.avatar)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            handle?.let { Text("@$it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(me.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
