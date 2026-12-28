package cx.deco.android.features.home

import cx.deco.android.features.onboarding.tourTarget
import cx.deco.android.designsystem.rowSlide
import cx.deco.android.designsystem.rememberRowSlide
import cx.deco.android.core.ui.uniqueItems
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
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
import cx.deco.android.designsystem.FilterChip
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.snap
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalDensity
import cx.deco.android.designsystem.Motion
import cx.deco.android.designsystem.rememberReducedMotion
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.navigation.AppLink
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.CHAT_NAME
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.core.ui.Spacing
import kotlinx.coroutines.launch
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import cx.deco.android.navigation.RecentPlaces
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.clearAndSetSemantics
import cx.deco.android.core.chat.MAIN_THREAD

/**
 * navigation.rail: the main area when nothing is selected on the rail. The bar at its foot ([PhoneTabsBar], drawn by
 * the shell) picks what it shows, as the web's phone (decocms/chat #1238 "Inbox novo"): [PhoneTab.Threads], the threads
 * that are for you across rooms ([ThreadInboxList], web ThreadInbox), or [PhoneTab.Rooms] ("Salas") and [PhoneTab.Dms],
 * with "Não lidas".
 *
 * Only search on top (web HomePanel, decocms/chat #1484, Gimenes df22340d msg 3388): no title (the bar names the list;
 * the tab's name stays the pane's title for TalkBack) and no buttons. The field stays at the top while the list
 * scrolls: on every tab it searches in place (web HomeSearch, decocms/chat#1530): with words in it, the results take
 * the list's place ([RoomList]), and the list stays drawn under them, so Back, × or clearing it shows the list as it
 * was, at the same scroll. Back from a result's room finds the results again. Under it the notices
 * ([HomeNotices]): invites, message requests and company rooms as one-line cards. + is the floating round button at
 * the bottom end ([HomeFab], the rail's + menu), and you are the bar's last item ("Você", [PhoneTabsBar]).
 * The loading state draws the same top and + (web #1490: no stale header while your account loads). On Threads it
 * stays until the list's first page is in (web HomePanel `threadsLoading`, decocms/chat#1520): one loading state, then
 * the home and the list at once.
 */
@Composable
fun ShellHome(
    model: HomeModel,
    tab: PhoneTab,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit,
    /** A Threads row: its thread; a task of yours in review at the agent's ask, [messageId] (web `inboxTarget`). */
    onOpenThread: (roomId: String, threadId: String, messageId: Long?) -> Unit = { room, thread, _ -> onOpenRoom(room, thread) },
    onEdit: (Book) -> Unit = {},
    onCompany: () -> Unit = {},
    onNewRoom: () -> Unit = {},
    onNewMessage: () -> Unit = {},
    onNewBroadcast: () -> Unit = {},
    /** "Nova thread" (decocms/chat#1572): the first row of the + menu. */
    onNewThread: () -> Unit = {},
    userCenter: @Composable () -> Unit = {},
    /** A wide screen: no bar at the foot; the sidebar's top bar and pills on top instead (web SmartSidebar, ListTopBar). */
    wide: Boolean = false,
    onPick: (PhoneTab) -> Unit = {},
    /** Wide: the Inbox's row pinned on top of both tabs opens your Inbox, as the rail's cube (web ChatPinned). */
    onOpenInbox: () -> Unit = {},
    /** Wide: the thread open beside the lists ("room/thread"), and how it closes (its row marked done). */
    selectedThread: String? = null,
    onCloseSelected: () -> Unit = {},
    /** navigation.search-paste-link: a pasted link's room, opened where the link says (thread, message, pane). */
    onOpenLink: (AppLink.Room) -> Unit = { onOpenRoom(it.roomId, it.thread) },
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
    val dismissChanged = stringResource(R.string.threads_inbox_dismiss_changed)
    val dismissFailed = stringResource(R.string.threads_inbox_dismiss_failed)
    LaunchedEffect(model) {
        model.dismissFailures.collect {
            snackbar.showSnackbar(if (it == HomeModel.DismissFailure.Changed) dismissChanged else dismissFailed)
        }
    }
    val resources = LocalResources.current
    LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(resources.getString(it)) } }
    LaunchedEffect(model) { model.said.collect { snackbar.showSnackbar(resources.getString(it)) } }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var searchFocused by remember { mutableStateOf(false) }
    // The search in place, always open on top (phone, and wide as web ListTopBar, decocms/chat#1564): the field's words
    // drive the same search as Conversas' ([HomeModel.setQuery]).
    val searching = query.isNotBlank()
    LaunchedEffect(query) { model.setQuery(query) }
    // Back leaves the search, not the app (web: the first letter pushes one history entry).
    BackHandler(enabled = searching) { query = "" }
    val threads by model.threads.collectAsStateWithLifecycle()
    LaunchedEffect(model, tab) { if (tab == PhoneTab.Threads) model.loadThreads() }
    val context = LocalContext.current
    val owner = me?.email.orEmpty()
    // The room on screen beside the home (a wide screen), whose place the Recentes leave out.
    val onScreen = selectedThread?.substringBefore('/')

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
    // Wide: "chat", your Inbox, pinned on top of both tabs (web ChatPinned): the DM list's row ([RoomRow]) for the Inbox's
    // room, once /api/me lists it; before that a stand-in with no number and the Inbox's line.
    val pinned: LazyListScope.() -> Unit = {
        if (wide) item(key = "pinned") {
            val online by model.online.collectAsStateWithLifecycle()
            val inboxBook = me?.books?.firstOrNull { isSmartInboxId(it.id) }
                ?: Book(id = "", title = CHAT_NAME, lastText = stringResource(R.string.inbox_pinned_line))
            RoomRow(
                inboxBook, me, online, System.currentTimeMillis(),
                Modifier.clickable(onClick = onOpenInbox).testTag(A11y.Tabs.SIDEBAR_PINNED).tourTarget("inbox"),
            )
        }
    }
    // navigation.search-paste-link: a link to a room of this app pasted in the top search is one "Link" row on top that
    // opens it (web search.ts linkTarget, SearchPalette `linkRow`), as on Conversas ([HomeScreen]); the text is not a
    // filter then.
    val link = remember(query) { AppLink.fromQuery(query, model.api.origin.toString()) }
    val linkRow: LazyListScope.() -> Unit = {
        link?.let { target ->
            item(key = "h:link") { SectionHeader(stringResource(R.string.home_search_link)) }
            item(key = "link") { SearchLinkRow(target, me) { onOpenLink(target) } }
        }
    }
    val title = stringResource(if (wide && tab == PhoneTab.Threads) R.string.inbox_tab_for_you else tab.label)
    // The pills (version B, web list-pills, decocms/chat#1564): wide, Pra você · DMs · Não lidas · Esperando você ·
    // Abertas (DMs is the tab, [PhoneTabStore]; the others filter Pra você, kept here as the web's `vb:smart-sidebar`);
    // the phone's Threads tab the same without DMs (the foot bar's DMs is that list). Every list is newest first.
    var picked by rememberSaveable { mutableStateOf(ListPillStore.load(context)) }
    val pill = if (wide && tab == PhoneTab.Dms) InboxPill.Dms else picked.takeIf { it != InboxPill.Dms } ?: InboxPill.All
    var counts by remember { mutableStateOf(ListPills.Counts()) }
    val pickPill: (InboxPill) -> Unit = { id ->
        if (id == InboxPill.Dms) onPick(PhoneTab.Dms) else {
            picked = id
            ListPillStore.save(context, id)
            if (tab != PhoneTab.Threads) onPick(PhoneTab.Threads)
        }
    }
    val pillLabels = mapOf(
        InboxPill.All to stringResource(R.string.inbox_tab_for_you),
        InboxPill.Dms to stringResource(R.string.inbox_tab_dms),
        InboxPill.Unread to stringResource(R.string.listpills_unread),
        InboxPill.Waiting to stringResource(R.string.listpills_waiting),
        InboxPill.Open to stringResource(R.string.listpills_open),
    )
    val pills = (if (wide) ListPills.INBOX else ListPills.PHONE_INBOX).map { id ->
        Pill(
            id, id.key, pillLabels.getValue(id),
            count = when (id) {
                InboxPill.Unread -> counts.unread
                InboxPill.Waiting -> counts.waiting
                else -> 0
            },
        )
    }

    Scaffold(
        modifier = Modifier.testTag(A11y.Rail.HOME).semantics { paneTitle = title },
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.End),
        snackbarHost = { SnackbarHost(snackbar) },
        // Wide: no floating +; the rail has its +, the tabs' row the + of a new message (web SmartSidebar `action`).
        floatingActionButton = { if (!wide) HomeFab(onNewRoom, onNewMessage, onNewBroadcast, onNewThread) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // The top bar (web ListTopBar, version B): the search, always open and the bar's whole width; wide, the + of a
            // new message after it (web SmartSidebar `action`). The phone keeps its floating +.
            // navigation.search-recent (web SearchPalette `recentRow`): focused and empty, the field lists the last
            // places you had on screen (the one on screen aside); a tap or the search key opens one.
            val listing = searchFocused
            val recent = remember(listing, owner, onScreen) {
                if (listing) RecentPlaces.recent(RecentPlaces.of(context).places(owner), onScreen) else emptyList()
            }
            val focus = LocalFocusManager.current
            val openPlace: (RecentPlaces.Place) -> Unit = {
                focus.clearFocus()
                onOpenRoom(it.roomId, it.thread)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TopSearch(
                    query, { query = it },
                    onFocus = { searchFocused = it },
                    // With words, the results are on screen already: the search key only hides the keyboard.
                    onSearchKey = { RecentPlaces.onSearchKey(query, recent)?.let(openPlace) ?: focus.clearFocus() },
                    modifier = Modifier.weight(1f).then(if (wide) Modifier.tourTarget("search") else Modifier),
                    end = if (wide) Spacing.xs else Spacing.screen,
                )
                if (wide) {
                    IconButton(onClick = onNewMessage, modifier = Modifier.padding(end = Spacing.sm).testTag(A11y.Tabs.SIDEBAR_NEW)) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.home_new_message), modifier = Modifier.size(IconSize.md))
                    }
                }
            }
            if (me != null && RecentPlaces.shown(listing, query, recent)) RecentSection(recent, me, openPlace)
            // Under the bar, the pills (wide: always; the phone: on Threads), hidden while searching (web `!searching`).
            if (!searching && (wide || tab == PhoneTab.Threads)) ListPills(pills, pill, pickPill, Modifier.padding(bottom = Spacing.sm))
            // Wide: the list comes in from the side of the tab you went to, fading in (web SmartSidebar `data-enter`, 200ms,
            // 0.75rem); none with reduced motion. The phone switches at once, as before.
            val reduced = rememberReducedMotion()
            val shift = with(LocalDensity.current) { 12.dp.roundToPx() }
            Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                // Hidden under the search's results: drawn (its scroll kept), out of TalkBack.
                modifier = if (searching) Modifier.clearAndSetSemantics {} else Modifier,
                transitionSpec = {
                    if (!wide || reduced) EnterTransition.None togetherWith ExitTransition.None
                    else {
                        val right = targetState.ordinal > initialState.ordinal
                        (slideInHorizontally(tween(200, easing = Motion.EaseOut)) { if (right) shift else -shift } +
                            fadeIn(tween(200, easing = Motion.EaseOut))) togetherWith fadeOut(snap())
                    }
                },
                label = "homeTab",
            ) { tab ->
            when {
                // Not loaded yet, or /api/me failed with nothing to show: say so (with a retry), not "nothing here".
                me == null && state.error != null ->
                    ErrorState(stringResource(R.string.home_rooms_failed), onRetry = model::refresh, tag = A11y.Home.ERROR)
                me == null || (tab == PhoneTab.Threads && !threads.ready) -> LoadingState(tag = A11y.Home.LOADING)
                tab == PhoneTab.Rooms -> RoomList(model, "", onEdit, { notices() }, dms = false, onOpen = onOpenRoom)
                tab == PhoneTab.Dms -> RoomList(model, "", onEdit, { pinned(); notices() }, dms = true, onOpen = onOpenRoom)
                else -> ThreadInboxList(
                    model,
                    header = {
                        pinned()
                        item(key = "userCenter") { userCenter() }
                        notices()
                    },
                    bottom = if (wide) Spacing.md else HomeFabLayout.clearance,
                    onOpen = onOpenThread,
                    selected = selectedThread,
                    onCloseSelected = onCloseSelected,
                    // Wide: Pra você is web InboxNav's one list, the threads for you with your DMs and groups among them
                    // (newest first), each DM in the DM list's own row.
                    conversations = if (wide) phoneDms(me) else emptyList(),
                    conversation = { book, modifier -> WideConversation(model, book, me, modifier) { onOpenRoom(book.id, null) } },
                    filter = ListPills.inboxFilter(pill),
                    onCounts = { counts = it },
                )
            }
            }
            if (searching && me != null) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    RoomList(model, query, onEdit, { linkRow() }, dms = false, linked = link != null, onOpen = onOpenRoom)
                }
            }
            }
        }
    }
}

/** A DM or group among Pra você's threads, wide (web InboxNav's ConversationRow): the DM list's row as it is; a tap opens it. */
@Composable
private fun WideConversation(model: HomeModel, book: Book, me: cx.deco.android.core.chat.Me?, modifier: Modifier, onOpen: () -> Unit) {
    val online by model.online.collectAsStateWithLifecycle()
    RoomRow(
        book, me, online, System.currentTimeMillis(),
        modifier.clickable(onClick = onOpen).testTag(A11y.Tabs.sidebarConversation(book.id)),
    )
}

/**
 * The top of the phone home: the search field alone, full width, outside the list so it stays (web `sticky top-0`).
 * Every tab searches in place (web HomeSearch, decocms/chat#1530): no other screen opens. A room's threads panel on a
 * phone draws this same field (web HomeSearch `room`, Gimenes df22340d msg 5184): [placeholder] "Buscar na sala", its
 * words filter the room's threads and messages, × clears them.
 */
@Composable
internal fun TopSearch(
    query: String,
    onQuery: (String) -> Unit,
    onFocus: (Boolean) -> Unit = {},
    onSearchKey: () -> Unit = {},
    modifier: Modifier = Modifier.fillMaxWidth(),
    /** The field's end margin: less when the + is after it (wide). */
    end: Dp = Spacing.screen,
    /** The room's words (web HomeSearch `room.placeholder`); the home's "Buscar" when null. */
    placeholder: String? = null,
    tag: String = A11y.Tabs.ROOMS_SEARCH,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(placeholder ?: stringResource(R.string.inbox_rooms_search)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.inbox_rooms_clear))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearchKey() }),
        shape = CircleShape,
        modifier = modifier.padding(start = Spacing.screen, end = end, top = Spacing.md, bottom = Spacing.md)
            .onFocusChanged { onFocus(it.isFocused) }
            .testTag(tag),
    )
}

/**
 * + as the web's floating button (decocms/chat #1484): 56, round, at the bottom end over the bar and the navigation
 * bar (the Scaffold puts it there), with its shadow. It opens the same menu as the rail's + (Nova thread, Nova sala, Novo comunicado,
 * Nova mensagem).
 */
@Composable
private fun HomeFab(onNewRoom: () -> Unit, onNewMessage: () -> Unit, onNewBroadcast: () -> Unit, onNewThread: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        HomeFabButton(
            onClick = { menu = true },
            label = stringResource(R.string.home_new),
            modifier = Modifier.testTag(A11y.Home.FAB).tourTarget("new"),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.listpills_new_thread)) },
                onClick = { menu = false; onNewThread() },
                modifier = Modifier.testTag(A11y.NewThread.ROW),
            )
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

/**
 * The floating +'s button (web home/shape.ts `HOME_FAB_BUTTON`): round, 56, raised. A room's threads panel on a phone
 * draws the same + (web RoomNewThread `fab`, Gimenes df22340d msg 5184).
 */
@Composable
internal fun HomeFabButton(onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    FloatingActionButton(
        onClick = onClick,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
        modifier = modifier.size(HomeFabLayout.size),
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = label, modifier = Modifier.size(IconSize.lg))
    }
}

internal object HomeFabLayout {
    val size = 56.dp
    /** The list's room at its foot so the last row scrolls clear of the + (56 + its 16 margin + a gap). */
    val clearance = 88.dp
}

/**
 * Salas ([dms] false): your rooms; DMs ([dms] true): your DMs and groups. Both newest first. Each
 * with the list's marks; a long press has the room menu.
 *
 * With words in [query], the search's results in the list's place (web HomeSearchResults, decocms/chat#1530): the
 * rooms and the DMs whose name matches, each its own row of the list (same marks and menu), then the threads and the
 * messages that [HomeModel.search] found.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoomList(
    model: HomeModel,
    query: String,
    onEdit: (Book) -> Unit,
    header: LazyListScope.() -> Unit,
    dms: Boolean,
    /** A pasted link is the search's one result (its row is in [header]): no "nothing matches" line under it. */
    linked: Boolean = false,
    onOpen: (roomId: String, threadId: String?) -> Unit,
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
    val search by model.search.collectAsStateWithLifecycle()
    val results = query.isNotBlank()
    val rooms = if (dms) phoneDms(me) else phoneRooms(me)
    val unread = rooms.count { it.unread != Book.Unread.None }
    val title = { book: Book -> roomTitle(book, me, you) }
    // The list: one group with no header. The search: Salas, then DMs, each with its header when it has a row.
    val groups: List<Pair<Int?, List<Book>>> =
        if (results) listOf(PhoneTab.Rooms.label to phoneRooms(me), PhoneTab.Dms.label to phoneDms(me)).map { (label, list) -> label to shownRooms(list, HomeFilter.All, query, title) }
        else listOf(null to shownRooms(rooms, if (unreadOnly) HomeFilter.Unread else HomeFilter.All, "", title))
    val shown = groups.flatMap { it.second }
    val hits = if (results) search else null
    val found = shown.isNotEmpty() || linked || hits?.epics?.isNotEmpty() == true || hits?.messages?.isNotEmpty() == true
    // inbox.send-to-top (web flipList.ts in ChatList): a room with news slides to the top; another tab, filter or
    // search is drawn in place.
    val slide = rememberRowSlide(dms, unreadOnly, query)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag(A11y.Tabs.ROOMS)) {
            header()
            if (!results && (unread > 0 || unreadOnly)) {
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
            if (!found) {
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
            for ((label, books) in groups) {
                if (label != null && books.isNotEmpty()) item(key = "h:$label") { SectionHeader(stringResource(label)) }
                uniqueItems(books, key = { "room:" + it.id }) { book ->
                    Box(rowSlide(slide)) {
                        RoomRow(
                            book, me, online, now,
                            Modifier.combinedClickable(onClick = { onOpen(book.id, null) }, onLongClick = { menuFor = book.id })
                                .testTag(A11y.Home.row(book.id)),
                        )
                        RoomMenu(
                            book = book,
                            me = me,
                            expanded = menuFor == book.id,
                            onDismiss = { menuFor = null },
                            onMarkRead = { model.markRead(book) },
                            onMarkUnread = { model.markUnread(book) },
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
            // The search's threads and messages (the same rows as Conversas' search, [HomeScreen]).
            hits?.let { result ->
                if (result.epics.isNotEmpty()) {
                    item(key = "h:threads") { SectionHeader(stringResource(R.string.home_threads)) }
                    uniqueItems(result.epics, key = { "t:" + it.id }) { SearchThreadRow(it) { onOpen(it.roomId, it.id) } }
                }
                if (result.messages.isNotEmpty()) {
                    item(key = "h:messages") { SectionHeader(stringResource(R.string.home_messages)) }
                    uniqueItems(result.messages, key = { "m:" + it.id }) { hit ->
                        SearchMessageRow(hit) { onOpen(hit.roomId, hit.thread.takeIf { it != MAIN_THREAD }) }
                    }
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(HomeFabLayout.clearance)) }
        }
    }
    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    MoveToFolderHost(model, moveFor, onDismiss = { moveFor = null }, inline = false)
}
