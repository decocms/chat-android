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
import cx.deco.android.core.chat.ArchivedList
import cx.deco.android.core.chat.ArchivedRoom
import cx.deco.android.core.LocalAppContainer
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

/**
 * Salas arquivadas (home.archived, web home/ArchivedPanel.svelte): the company's rooms archived for everyone, then
 * "Minhas" (the other rooms archived for everyone and the ones you archived only for yourself), then the archived
 * conversations. Each row says who archived it and when, with "Entrar" ("Ver" when you are not a member) and
 * "Restaurar" (members only; a room archived for everyone comes back for everyone). iOS: `ArchivedView`.
 */
@Composable
fun ArchivedScreen(api: ChatApi, onBack: () -> Unit, onOpenRoom: (String) -> Unit) {
    val container = LocalAppContainer.current
    val me = container.me.state.collectAsStateWithLifecycle().value.me?.email
    var view by remember { mutableStateOf<ArchivedList?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val resources = androidx.compose.ui.platform.LocalResources.current
    // "Não deu para <ação>." on screen; the raw reason only in the log (warnings pass 2).
    fun failed(e: Throwable, action: Int) {
        cx.deco.android.features.chat.Warnings.log("archived", e)
        error = resources.getString(action)
    }
    LaunchedEffect(api) {
        catching { api.archived() }.onSuccess { view = it }.onFailure { failed(it, R.string.home_archived_failed) }
    }
    fun ago(at: Double?) = at?.let { DateUtils.getRelativeTimeSpanString(it.toLong()).toString() }.orEmpty()

    @Composable
    fun byLine(room: ArchivedRoom): String {
        val count = room.members?.split(",")?.count { it.isNotBlank() } ?: 0
        return listOfNotNull(
            if (room.archivedBy == me) stringResource(R.string.archived_by_you, ago(room.archivedAt))
            else stringResource(
                R.string.archived_by,
                room.archivedByName?.split(" ")?.firstOrNull()?.takeIf { it.isNotEmpty() }
                    ?: room.archivedBy?.substringBefore("@").orEmpty(),
                ago(room.archivedAt),
            ),
            if (count == 1) stringResource(R.string.archived_member) else stringResource(R.string.archived_members, count),
            if (room.member) null else stringResource(R.string.archived_not_member),
        ).joinToString(" · ")
    }

    fun restore(id: String) {
        val now = view ?: return
        val forAll = (now.org + now.rooms).firstOrNull { it.id == id }
        if (pending != null || (forAll != null && !forAll.member)) return
        pending = id
        error = null
        scope.launch {
            catching { api.setArchived(id, false, if (forAll != null) "room" else null) }
                .onSuccess {
                    view = now.copy(
                        books = now.books.filter { it.id != id },
                        org = now.org.filter { it.id != id },
                        rooms = now.rooms.filter { it.id != id },
                    )
                    catching { container.me.load() }
                }
                .onFailure { failed(it, R.string.archived_restore_failed) }
            pending = null
        }
    }

    @Composable
    fun ArchivedRow(room: ArchivedRoom, line: String, member: Boolean, open: Int = if (member) R.string.archived_enter else R.string.archived_see) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            // Its icon as the room has it (web ArchivedPanel's Avatar), else the marble its title draws.
            RoomIcon(room.id, room.title, room.icon, null, size = AvatarSize.row)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(room.title)
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = { onOpenRoom(room.id) }, contentPadding = SMALL) {
                Text(stringResource(open))
            }
            if (member) {
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = { restore(room.id) },
                    enabled = pending == null,
                    contentPadding = SMALL,
                    modifier = Modifier.testTag(A11y.Home.restore(room.id)),
                ) { Text(stringResource(R.string.archived_restore)) }
            }
        }
    }

    @Composable
    fun ArchivedHeading(text: String) {
        Text(
            text,
            Modifier.padding(start = Spacing.screen, end = Spacing.screen, top = Spacing.xl, bottom = Spacing.xs),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Scaffold(topBar = { DecoTopBar(stringResource(R.string.home_archived), onBack = onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val v = view
            val mine = v?.books.orEmpty().filter { !it.dm && !it.group }
            val dms = v?.books.orEmpty().filter { it.dm || it.group }
            LazyColumn(Modifier.fillMaxSize().testTag(A11y.Home.ARCHIVED_LIST)) {
                item {
                    Text(
                        stringResource(R.string.archived_help),
                        Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (v != null && v.books.isEmpty() && v.org.isEmpty() && v.rooms.isEmpty()) {
                    item { EmptyState(stringResource(R.string.archived_empty), Modifier.fillParentMaxSize()) }
                }
                if (v != null && v.org.isNotEmpty()) {
                    item { ArchivedHeading(stringResource(R.string.archived_org, v.domain.orEmpty())) }
                    items(v.org, key = { "org:" + it.id }) { room -> ArchivedRow(room, byLine(room), room.member) }
                }
                if (v != null && (v.rooms.isNotEmpty() || mine.isNotEmpty())) {
                    item { ArchivedHeading(stringResource(R.string.archived_mine)) }
                    items(v.rooms, key = { "rooms:" + it.id }) { room -> ArchivedRow(room, byLine(room), room.member) }
                    items(mine, key = { "mine:" + it.id }) { room ->
                        ArchivedRow(room, stringResource(R.string.archived_only_you, ago(room.archivedAt)), true)
                    }
                }
                if (dms.isNotEmpty()) {
                    item { ArchivedHeading(stringResource(R.string.home_conversations)) }
                    items(dms, key = { "dm:" + it.id }) { room ->
                        ArchivedRow(room, stringResource(R.string.archived_at, ago(room.archivedAt)), true, R.string.archived_open)
                    }
                }
                error?.let { item { Text(it, color = DecoColors.destructive, modifier = Modifier.padding(16.dp)) } }
            }
            if (view == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

/** Salas da empresa (home.company-rooms): rooms open to your domain you didn't join. iOS: `CompanyRoomsView`. */
@Composable
fun CompanyRoomsScreen(api: ChatApi, onBack: () -> Unit, onOpenRoom: (String) -> Unit) {
    var result by remember { mutableStateOf<CompanyRooms?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val resources = androidx.compose.ui.platform.LocalResources.current
    // "Não deu para <ação>." on screen; the raw reason only in the log (warnings pass 2).
    fun failed(e: Throwable, action: Int) {
        cx.deco.android.features.chat.Warnings.log("company", e)
        error = resources.getString(action)
    }
    LaunchedEffect(api) {
        catching { api.companyRooms() }.onSuccess { result = it }.onFailure { failed(it, R.string.home_company_failed) }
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
                        // Not your room yet, but a company room's icon loads for its domain (decocms/chat#1570).
                        RoomIcon(room.id, room.title, room.icon, null, size = AvatarSize.row)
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
                                    catching { api.join(room.id) }.onSuccess { onOpenRoom(room.id) }.onFailure { failed(it, R.string.home_join_failed) }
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
