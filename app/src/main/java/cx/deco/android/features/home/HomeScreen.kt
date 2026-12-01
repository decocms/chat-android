package cx.deco.android.features.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.Placeholder

/**
 * Home: the inbox of rooms. iOS: `App/Features/Home/` (HomeView, HomeModel,
 * InboxList, …). For now: who you are (`/api/me`) above the rooms placeholder.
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
            when (val s = state) {
                HomeModel.State.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp).testTag(A11y.Home.LOADING), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is HomeModel.State.Failed -> Column(Modifier.padding(24.dp).testTag(A11y.Home.ERROR)) {
                    Text(stringResource(R.string.home_me_failed), color = DecoColors.destructive, fontWeight = FontWeight.SemiBold)
                    Text(s.message, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = model::load) { Text(stringResource(R.string.retry)) }
                }
                is HomeModel.State.Loaded -> AccountCard(s)
            }
            Placeholder(stringResource(R.string.home_empty), Modifier.weight(1f))
        }
    }
}

@Composable
private fun AccountCard(state: HomeModel.State.Loaded) {
    val me = state.me
    val name = me.name?.takeIf { it.isNotBlank() } ?: me.email.substringBefore('@')
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag(A11y.Home.ACCOUNT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, me.email, state.photo)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            state.handle?.let { Text("@$it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(me.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Avatar(name: String, email: String, photo: android.graphics.Bitmap?) {
    val modifier = Modifier.size(48.dp).clip(CircleShape)
    if (photo != null) {
        Image(photo.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(avatarColor(email)), contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** iOS `Avatar.color(for:)`: djb2 over the email's code points. */
internal fun avatarColor(email: String): Color {
    var hash = 5381u
    email.codePoints().forEach { hash = hash * 33u + it.toUInt() }
    return DecoColors.avatarPalette[(hash % DecoColors.avatarPalette.size.toUInt()).toInt()]
}
