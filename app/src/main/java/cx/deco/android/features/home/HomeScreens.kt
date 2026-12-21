package cx.deco.android.features.home

import cx.deco.android.core.ui.EmptyState
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.AvatarSize
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ArchivedRoom
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.CompanyRooms
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Runs [block]; a failure becomes its message. */
private suspend fun <T> catching(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** Salas arquivadas (home.archived): Abrir or Restaurar. iOS: `ArchivedView`. */
@Composable
fun ArchivedScreen(api: ChatApi, onBack: () -> Unit, onOpenRoom: (String) -> Unit) {
    var rooms by remember { mutableStateOf<List<ArchivedRoom>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api) {
        catching { api.archived() }.onSuccess { rooms = it }.onFailure { error = it.message ?: it.toString() }
    }
    Scaffold(topBar = { DecoTopBar(stringResource(R.string.home_archived), onBack = onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize().testTag(A11y.Home.ARCHIVED_LIST)) {
                if (rooms?.isEmpty() == true) {
                    item { EmptyState(stringResource(R.string.archived_empty), Modifier.fillParentMaxSize()) }
                }
                items(rooms.orEmpty(), key = { it.id }) { room ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(room.title)
                            room.archivedAt?.let { at ->
                                Text(
                                    stringResource(R.string.archived_at, DateUtils.getRelativeTimeSpanString(at.toLong()).toString()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(onClick = { onOpenRoom(room.id) }, contentPadding = SMALL) { Text(stringResource(R.string.archived_open)) }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    catching { api.setArchived(room.id, false) }
                                        .onSuccess { rooms = rooms?.filter { it.id != room.id } }
                                        .onFailure { error = it.message ?: it.toString() }
                                }
                            },
                            contentPadding = SMALL,
                            modifier = Modifier.testTag(A11y.Home.restore(room.id)),
                        ) { Text(stringResource(R.string.archived_restore)) }
                    }
                }
                error?.let { item { Text(it, color = DecoColors.destructive, modifier = Modifier.padding(16.dp)) } }
            }
            if (rooms == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

/** Salas da empresa (home.company-rooms): rooms open to your domain you didn't join. iOS: `CompanyRoomsView`. */
@Composable
fun CompanyRoomsScreen(api: ChatApi, onBack: () -> Unit, onOpenRoom: (String) -> Unit) {
    var result by remember { mutableStateOf<CompanyRooms?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api) {
        catching { api.companyRooms() }.onSuccess { result = it }.onFailure { error = it.message ?: it.toString() }
    }
    val title = result?.domain?.let { "@$it" } ?: stringResource(R.string.home_company)
    Scaffold(topBar = { DecoTopBar(title, onBack = onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize().testTag(A11y.Home.COMPANY_LIST)) {
                result?.takeIf { it.rooms.isEmpty() }?.let { r ->
                    item {
                        Muted(r.domain?.let { stringResource(R.string.company_empty_domain, it) } ?: stringResource(R.string.company_empty_none))
                    }
                }
                items(result?.rooms.orEmpty(), key = { it.id }) { room ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Not your room yet: /api/books/:id/icon is members-only (403), so its initial (web CompanyRoomRow).
                        RoomIcon(room.id, room.title, null, null, size = AvatarSize.row)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(room.title)
                                if (room.new == true) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.company_new),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.clip(RoundedCornerShape(Radius.sm)).background(MaterialTheme.colorScheme.primary)
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Text(
                                pluralStringResource(R.plurals.company_people, room.people, room.people),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    // A company room lets you in at once; otherwise this asks for access.
                                    catching { api.join(room.id) }.onSuccess { onOpenRoom(room.id) }.onFailure { error = it.message ?: it.toString() }
                                }
                            },
                            contentPadding = SMALL,
                            modifier = Modifier.testTag(A11y.Home.join(room.id)),
                        ) { Text(stringResource(R.string.company_join)) }
                    }
                }
                error?.let { item { Text(it, color = DecoColors.destructive, modifier = Modifier.padding(16.dp)) } }
            }
            if (result == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
}
