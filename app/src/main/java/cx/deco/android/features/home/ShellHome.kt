package cx.deco.android.features.home

import cx.deco.android.core.ui.uniqueItems
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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

/** What the main area shows beside the rail with no room open (Dex's choice in thread a890039d). */
enum class ShellHomeTab { Inbox, Dms }

/**
 * navigation.rail: the main area when nothing is selected on the rail, as the web's and the
 * desktop's Inbox: "Esperando você" (inbox.global) and your DMs, as two tabs. Requests, invites
 * and "Seu agent" sit on top of the Inbox. [start] is the tab it opens on; [ask] (a new value)
 * moves to [start] again (a `/?inbox` link, the cube).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShellHome(
    model: HomeModel,
    start: ShellHomeTab,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit,
    onOpenItem: (InboxItem) -> Unit,
    ask: Long = 0,
    userCenter: @Composable () -> Unit = {},
) {
    val state by model.me.collectAsStateWithLifecycle()
    val me = state.me
    var tab by rememberSaveable { mutableStateOf(start) }
    LaunchedEffect(ask) { if (ask != 0L) tab = start }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.reappeared()
        model.loadInbox()
    }
    LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(it) } }
    val scope = rememberCoroutineScope()
    val resolving by model.resolving.collectAsStateWithLifecycle()
    val inbox by model.inbox.collectAsStateWithLifecycle()
    val waiting = inboxItems(me, inbox, setOfNotNull(resolving?.id)).size
    val dms = homeRooms(me).filter { it.isDM }
    val dmNews = dms.count { it.unread != Book.Unread.None }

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
                stringResource(R.string.rail_inbox),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg),
            )
            PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                Tab(
                    selected = tab == ShellHomeTab.Inbox,
                    onClick = { tab = ShellHomeTab.Inbox },
                    text = { Text(label(stringResource(R.string.shell_tab_inbox), waiting), maxLines = 1) },
                    modifier = Modifier.testTag(A11y.Rail.TAB_INBOX),
                )
                Tab(
                    selected = tab == ShellHomeTab.Dms,
                    onClick = { tab = ShellHomeTab.Dms },
                    text = { Text(label(stringResource(R.string.shell_tab_dms), dmNews), maxLines = 1) },
                    modifier = Modifier.testTag(A11y.Rail.TAB_DMS),
                )
            }
            if (me != null && tab == ShellHomeTab.Inbox) {
                var opening by remember(me.email) { mutableStateOf(false) }
                if (opening) {
                    LaunchedEffect(me.email) {
                        try {
                            model.openSmartInbox()?.let { onOpenRoom(it, null) }
                        } finally {
                            opening = false
                        }
                    }
                }
                OutlinedButton(
                    onClick = { opening = true },
                    enabled = !opening,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).testTag(A11y.Inbox.OPEN_ROOM),
                ) { Text(stringResource(R.string.shell_open_smart_inbox)) }
            }
            when {
                // Not loaded yet, or /api/me failed with nothing to show: say so (with a retry), not "nothing here".
                me == null && state.error != null ->
                    ErrorState(stringResource(R.string.home_rooms_failed), state.error, onRetry = model::refresh, tag = A11y.Home.ERROR)
                me == null -> LoadingState(tag = A11y.Home.LOADING)
                tab == ShellHomeTab.Inbox -> InboxList(
                    model,
                    header = {
                        item(key = "userCenter") { userCenter() }
                        waitingOnYou()
                    },
                    onOpen = onOpenItem,
                )
                else -> DmList(model, dms, waitingOnYou) { onOpenRoom(it, null) }
            }
        }
    }
}

private fun label(text: String, count: Int) = if (count > 0) "$text $count" else text

/** Your DMs, newest first, with the list's marks; a long press has the room menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DmList(model: HomeModel, dms: List<Book>, header: LazyListScope.() -> Unit, onOpen: (String) -> Unit) {
    val state by model.me.collectAsStateWithLifecycle()
    val online by model.online.collectAsStateWithLifecycle()
    val me = state.me
    val now = System.currentTimeMillis()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag(A11y.Rail.DMS)) {
            header()
            // Empty: the line sits in the list, under any requests and invites, not over them.
            if (dms.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.shell_dms_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
            uniqueItems(dms, key = { "dm:" + it.id }) { book ->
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
                        onEdit = {},
                        onArchive = { confirm = Confirm.Archive(book) },
                        onLeave = { confirm = Confirm.Leave(book) },
                        you = me?.email,
                        onDelete = { confirm = Confirm.Delete(book) },
                    )
                }
            }
        }
    }
    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
}
