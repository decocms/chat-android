package cx.deco.android.features.home

import cx.deco.android.core.ui.uniqueItems
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import cx.deco.android.core.ui.IconSize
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
 * the shell) picks what it shows, as the web's phone (decocms/chat #1238 "Inbox novo"): [PhoneTab.Threads], the threads
 * that are for you across rooms ([ThreadInboxList], web ThreadInbox), or [PhoneTab.Rooms] ("Salas") and [PhoneTab.Dms],
 * with "Não lidas".
 *
 * Only search on top (web HomePanel, decocms/chat #1484, Gimenes df22340d msg 3388): no title (the bar names the list;
 * the tab's name stays the pane's title for TalkBack) and no buttons. The field stays at the top while the list
 * scrolls: on Salas it filters the list in place, on Threads it opens the search ("Conversas"). Under it the notices
 * ([HomeNotices]): invites, message requests and company rooms as one-line cards. + is the floating round button at
 * the bottom end ([HomeFab], the rail's + menu), and you are the bar's last item ("Você", [PhoneTabsBar]).
 * The loading state draws the same top and + (web #1490: no stale header while your account loads).
 */
@Composable
fun ShellHome(
    model: HomeModel,
    tab: PhoneTab,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit,
    /** A Threads row: its thread, at the message that asks you when there is one (web `inboxTarget`). */
    onOpenThread: (roomId: String, threadId: String, messageId: Long?) -> Unit = { room, thread, _ -> onOpenRoom(room, thread) },
    onEdit: (Book) -> Unit = {},
    onSearch: () -> Unit = {},
    onCompany: () -> Unit = {},
    onNewRoom: () -> Unit = {},
    onNewMessage: () -> Unit = {},
    onNewBroadcast: () -> Unit = {},
    userCenter: @Composable () -> Unit = {},
    /** A wide screen: no bar at the foot; the sidebar's tabs on top instead ([WideTabs], web SmartSidebar). */
    wide: Boolean = false,
    onPick: (PhoneTab) -> Unit = {},
) {
    val state by model.me.collectAsStateWithLifecycle()
    val company by model.company.collectAsStateWithLifecycle()
    val me = state.me
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.reappeared()
        model.loadInbox()
    }
    LaunchedEffect(model) { model.loadCompany() }
    LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(it) } }
    val dismissChanged = stringResource(R.string.threads_inbox_dismiss_changed)
    val dismissFailed = stringResource(R.string.threads_inbox_dismiss_failed)
    LaunchedEffect(model) {
        model.dismissFailures.collect {
            snackbar.showSnackbar(if (it == HomeModel.DismissFailure.Changed) dismissChanged else dismissFailed)
        }
    }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }

    // Invites, requests and company rooms come first wherever you land (dms.requests, auth.invite-accept), as cards.
    val notices: LazyListScope.() -> Unit = {
        item(key = "notices") {
            HomeNotices(
                me = me,
                company = company,
                onInvite = { id, yes -> scope.launch { if (model.answerInvite(id, yes)) onOpenRoom(id, null) } },
                onAccept = { email -> scope.launch { model.accept(email)?.let { onOpenRoom(it, null) } } },
                onDecline = model::decline,
                onJoinCompany = { id -> scope.launch { if (model.joinCompany(id)) onOpenRoom(id, null) } },
                onCompanyList = onCompany,
            )
        }
    }
    val title = stringResource(if (wide && tab == PhoneTab.Threads) R.string.inbox_tab_for_you else tab.label)

    Scaffold(
        modifier = Modifier.testTag(A11y.Rail.HOME).semantics { paneTitle = title },
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.End),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { HomeFab(onNewRoom, onNewMessage, onNewBroadcast) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (wide) WideTabs(tab, onPick)
            TopSearch(tab, query, { query = it }, onSearch)
            when {
                // Not loaded yet, or /api/me failed with nothing to show: say so (with a retry), not "nothing here".
                me == null && state.error != null ->
                    ErrorState(stringResource(R.string.home_rooms_failed), state.error, onRetry = model::refresh, tag = A11y.Home.ERROR)
                me == null -> LoadingState(tag = A11y.Home.LOADING)
                tab == PhoneTab.Rooms -> RoomList(model, query, onEdit, notices, dms = false) { onOpenRoom(it, null) }
                tab == PhoneTab.Dms -> RoomList(model, query, onEdit, notices, dms = true) { onOpenRoom(it, null) }
                else -> ThreadInboxList(
                    model,
                    header = {
                        item(key = "userCenter") { userCenter() }
                        notices()
                    },
                    bottom = HomeFabLayout.clearance,
                    onOpen = onOpenThread,
                )
            }
        }
    }
}

/**
 * A wide screen's home tabs, as the web computer's sidebar (SmartSidebar): Pra você | DMs as filter pills, each as wide
 * as its label, no summed number (the rows keep theirs). Pra você is the Threads list ([ThreadInboxList], web InboxNav);
 * DMs the phone's DM list as it is.
 */
@Composable
private fun WideTabs(tab: PhoneTab, onPick: (PhoneTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        listOf(PhoneTab.Threads to R.string.inbox_tab_for_you, PhoneTab.Dms to R.string.inbox_tab_dms).forEach { (id, label) ->
            FilterChip(
                selected = tab == id,
                onClick = { if (tab != id) onPick(id) },
                label = { Text(stringResource(label)) },
                modifier = Modifier.testTag(A11y.Tabs.sidebarTab(id.key)),
            )
        }
    }
}

/**
 * The top of the phone home: the search field alone, full width, outside the list so it stays (web `sticky top-0`).
 * Salas and DMs filter in place; Threads has no list of its own to filter, so a tap opens the search, as the web's field.
 */
@Composable
private fun TopSearch(tab: PhoneTab, query: String, onQuery: (String) -> Unit, onSearch: () -> Unit) {
    val filters = tab == PhoneTab.Rooms || tab == PhoneTab.Dms
    val press = remember { MutableInteractionSource() }
    if (!filters) {
        LaunchedEffect(press) {
            press.interactions.collect { if (it is PressInteraction.Release) onSearch() }
        }
    }
    OutlinedTextField(
        value = if (filters) query else "",
        onValueChange = onQuery,
        readOnly = !filters,
        interactionSource = press,
        placeholder = { Text(stringResource(R.string.inbox_rooms_search)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (filters && query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.inbox_rooms_clear))
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md)
            .testTag(if (filters) A11y.Tabs.ROOMS_SEARCH else A11y.Home.TOP_SEARCH),
    )
}

/**
 * + as the web's floating button (decocms/chat #1484): 56, round, at the bottom end over the bar and the navigation
 * bar (the Scaffold puts it there), with its shadow. It opens the same menu as the rail's + (Nova sala, Novo comunicado, Nova mensagem).
 */
@Composable
private fun HomeFab(onNewRoom: () -> Unit, onNewMessage: () -> Unit, onNewBroadcast: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        FloatingActionButton(
            onClick = { menu = true },
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
            modifier = Modifier.size(HomeFabLayout.size).testTag(A11y.Home.FAB),
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.home_new), modifier = Modifier.size(IconSize.lg))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_new_room)) },
                onClick = { menu = false; onNewRoom() },
                modifier = Modifier.testTag(A11y.Home.NEW_ROOM),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.broadcast_new)) },
                onClick = { menu = false; onNewBroadcast() },
                modifier = Modifier.testTag(A11y.Home.NEW_BROADCAST),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_new_message)) },
                onClick = { menu = false; onNewMessage() },
                modifier = Modifier.testTag(A11y.Home.NEW_MESSAGE),
            )
        }
    }
}

internal object HomeFabLayout {
    val size = 56.dp
    /** The list's room at its foot so the last row scrolls clear of the + (56 + its 16 margin + a gap). */
    val clearance = 88.dp
}

/**
 * Salas ([dms] false): your rooms; DMs ([dms] true): your DMs and groups. Both unread first, then newest. Each
 * with the list's marks; a long press has the room menu. [query] is the top search's text.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoomList(
    model: HomeModel,
    query: String,
    onEdit: (Book) -> Unit,
    header: LazyListScope.() -> Unit,
    dms: Boolean,
    onOpen: (String) -> Unit,
) {
    val state by model.me.collectAsStateWithLifecycle()
    val online by model.online.collectAsStateWithLifecycle()
    val me = state.me
    val now = System.currentTimeMillis()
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
            if (unread > 0 || unreadOnly) {
                item(key = "tools") {
                    Row(Modifier.padding(horizontal = Spacing.screen)) {
                        FilterChip(
                            selected = unreadOnly,
                            onClick = { unreadOnly = !unreadOnly },
                            label = { Text(stringResource(R.string.inbox_rooms_unread) + " $unread") },
                            modifier = Modifier.testTag(A11y.Tabs.ROOMS_UNREAD),
                        )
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
            item(key = "bottom") { Spacer(Modifier.height(HomeFabLayout.clearance)) }
        }
    }
    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    MoveToFolderHost(model, moveFor, onDismiss = { moveFor = null }, inline = false)
}
