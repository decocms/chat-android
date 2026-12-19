package cx.deco.android.features.home

import cx.deco.android.core.ui.uniqueItems
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.chat.Book
import cx.deco.android.core.ui.Spacing
import kotlinx.coroutines.launch

/**
 * navigation.rail: the main area when nothing is selected on the rail. The bar at its foot ([PhoneTabsBar], drawn by
 * the shell) picks what it shows, as the web's phone (decocms/chat #1238 "Inbox novo"): [PhoneTab.Threads], what waits
 * on you in threads across rooms ("Esperando você", with "Seu agent" on top), or [PhoneTab.Rooms] ("Salas"), every
 * room, group and DM, with a search and "Não lidas". Requests and invites come first on both.
 */
@Composable
fun ShellHome(
    model: HomeModel,
    tab: PhoneTab,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit,
    onOpenItem: (InboxItem) -> Unit,
    onEdit: (Book) -> Unit = {},
    userCenter: @Composable () -> Unit = {},
) {
    val state by model.me.collectAsStateWithLifecycle()
    val me = state.me
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.reappeared()
        model.loadInbox()
    }
    LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(it) } }
    val scope = rememberCoroutineScope()

    // Requests and invites come first wherever you land (dms.requests, auth.invite-accept).
    val waitingOnYou: LazyListScope.() -> Unit = {
        uniqueItems(me?.requests.orEmpty(), key = { "req:" + it.email }) { request ->
            RequestRow(
                request,
                onAccept = { scope.launch { model.accept(request.email)?.let { onOpenRoom(it, null) } } },
                onDecline = { model.decline(request.email) },
            )
        }
        uniqueItems(me?.invites.orEmpty(), key = { "inv:" + it.bookId }) { invite -> InviteRow(invite) { onOpenRoom(invite.bookId, null) } }
    }

    Scaffold(
        modifier = Modifier.testTag(A11y.Rail.HOME),
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.End),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                stringResource(tab.label),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg),
            )
            when {
                // Not loaded yet, or /api/me failed with nothing to show: say so (with a retry), not "nothing here".
                me == null && state.error != null ->
                    ErrorState(stringResource(R.string.home_rooms_failed), state.error, onRetry = model::refresh, tag = A11y.Home.ERROR)
                me == null -> LoadingState(tag = A11y.Home.LOADING)
                tab == PhoneTab.Rooms -> RoomList(model, onEdit, waitingOnYou, dms = false) { onOpenRoom(it, null) }
                tab == PhoneTab.Dms -> RoomList(model, onEdit, waitingOnYou, dms = true) { onOpenRoom(it, null) }
                else -> InboxList(
                    model,
                    header = {
                        item(key = "userCenter") { userCenter() }
                        waitingOnYou()
                    },
                    onOpen = onOpenItem,
                )
            }
        }
    }
}

/**
 * Salas ([dms] false): your rooms; DMs ([dms] true): your DMs and groups. Both unread first, then newest. Each
 * with the list's marks; a long press has the room menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoomList(
    model: HomeModel,
    onEdit: (Book) -> Unit,
    header: LazyListScope.() -> Unit,
    dms: Boolean,
    onOpen: (String) -> Unit,
) {
    val state by model.me.collectAsStateWithLifecycle()
    val online by model.online.collectAsStateWithLifecycle()
    val me = state.me
    val now = System.currentTimeMillis()
    var query by rememberSaveable { mutableStateOf("") }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var moveFor by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val you = stringResource(R.string.home_you)
    val rooms = if (dms) phoneDms(me) else phoneRooms(me)
    val unread = rooms.count { it.unread != Book.Unread.None }
    val shown = shownRooms(rooms, if (unreadOnly) HomeFilter.Unread else HomeFilter.All, query) { roomTitle(it, me, you) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag(A11y.Tabs.ROOMS)) {
            header()
            item(key = "tools") {
                Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.inbox_rooms_search)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.inbox_rooms_clear))
                                }
                            }
                        },
                        singleLine = true,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().testTag(A11y.Tabs.ROOMS_SEARCH),
                    )
                    if (unread > 0 || unreadOnly) {
                        Row {
                            FilterChip(
                                selected = unreadOnly,
                                onClick = { unreadOnly = !unreadOnly },
                                label = { Text(stringResource(R.string.inbox_rooms_unread) + " $unread") },
                                modifier = Modifier.testTag(A11y.Tabs.ROOMS_UNREAD),
                            )
                        }
                    }
                }
            }
            // Empty: the line sits in the list, under any requests and invites, not over them.
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(
                            when {
                                query.isNotBlank() -> R.string.inbox_rooms_no_match
                                rooms.isEmpty() && dms -> R.string.inbox_dms_empty
                                rooms.isEmpty() -> R.string.inbox_rooms_empty
                                else -> R.string.inbox_rooms_all_read
                            },
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp).testTag(A11y.Tabs.EMPTY),
                    )
                }
            }
            uniqueItems(shown, key = { "room:" + it.id }) { book ->
                Box {
                    RoomRow(
                        book, me, online, now,
                        Modifier.combinedClickable(onClick = { onOpen(book.id) }, onLongClick = { menuFor = book.id })
                            .testTag(A11y.Home.row(book.id)),
                    )
                    RoomMenu(
                        book = book,
                        expanded = menuFor == book.id,
                        onDismiss = { menuFor = null },
                        onMarkRead = { model.markRead(book) },
                        onEdit = { onEdit(book) },
                        onArchive = { confirm = Confirm.Archive(book) },
                        onLeave = { confirm = Confirm.Leave(book) },
                        onMove = if (book.isDM) null else ({ moveFor = book.id }),
                        noFolders = me?.folders.isNullOrEmpty(),
                        you = me?.email,
                        onDelete = { confirm = Confirm.Delete(book) },
                    )
                }
            }
        }
    }
    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    MoveToFolderHost(model, moveFor, onDismiss = { moveFor = null }, inline = false)
}
