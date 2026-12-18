package cx.deco.android.features.room

import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.core.ui.DecoDot
import cx.deco.android.features.home.unreadColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.Motion
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.clearAndSetSemantics
import cx.deco.android.designsystem.DecoColors
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.CHAT_NAME
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.features.chat.ChatPane
import cx.deco.android.features.files.FileViewer
import cx.deco.android.features.files.FilesModel
import cx.deco.android.features.files.FilesPane
import cx.deco.android.features.home.RoomSwitcher

/**
 * A room. iOS: `App/Features/Room/` — RoomView (top bar, status bar),
 * ThreadsSheet, RoomPanes. The conversation itself (timeline + composer) is
 * [ChatPane] in `features/chat`, hosted here with the room's session in
 * [LocalRoomSession]; the side panes come from [RoomPanes].
 *
 * Adaptive (RoomShell.layout): a phone shows one column (a pane replaces the
 * chat, ← goes back, threads in a drawer); a tablet or an unfolded foldable
 * puts the pane beside the chat and, when wide enough, keeps the threads
 * sidebar open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomScreen(
    roomId: String,
    threadId: String?,
    messageId: Long?,
    onBack: () -> Unit,
    onOpenProfile: (who: String) -> Unit,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit = { _, _ -> },
    /** navigation.room-switcher's Início. */
    onOpenHome: () -> Unit = onBack,
    /** navigation.deep-links: a pane to open with the room (`#doc`, `#f…`, `#app:…`). */
    pane: String? = null,
    /** navigation.deep-links: a file to show (`#f<id>`). */
    fileId: String? = null,
    /** inbox.workspace: opened from an Inbox item: what it is about opens beside the thread. */
    workspace: Boolean = false,
    /** navigation.deep-links: a new value = the room was asked for again while open (RoomNav reuses this screen). */
    asked: Long = 0,
    /**
     * navigation.rail: the room sits in the app's shell. An ask with no thread, message or pane (a rail tap) shows
     * the main conversation with nothing over it.
     */
    inShell: Boolean = false,
    /**
     * navigation.rail: the rail is beside the main conversation, which then has no ← (the rail's cube goes home). On a
     * phone the room fills the screen instead: its ← carries the count of what waits on you and goes to [onOpenHome],
     * the Inbox with the rail.
     */
    railBeside: Boolean = inShell,
    /** navigation.rail: the thread on screen and whether a pane is open, so the shell knows when the rail steps aside. */
    onFocus: ((thread: String, paneOpen: Boolean) -> Unit)? = null,
) {
    val container = LocalAppContainer.current
    val model = viewModel(key = "room/$roomId") {
        val start = threadId ?: MAIN_THREAD
        // navigation.room-cache: a room opened before draws at once from the device, and its socket resumes from it.
        val account = container.me.state.value.me?.email
        val rooms = container.rooms
        RoomModel(roomId, start, container.foreground, persist = { rooms.save(account, roomId, it) }) { scope ->
            container.roomSession(roomId, start, scope, initial = rooms.load(account, roomId) ?: RoomState())
        }.also { it.followed = asked }
    }
    val previous by model.previous.collectAsStateWithLifecycle()
    var showSwitcher by rememberSaveable { mutableStateOf(false) }
    // navigation.deep-links: a link or notification for this room while it is open reuses the screen;
    // it goes to the link's thread (the model started on the first route's, so only a later ask moves it).
    // Followed while composing, before the chat below reads the thread: in the shell the model may be older than
    // this screen, and an effect would run after ChatPane's own (which would put the old thread back).
    if (asked != model.followed) {
        model.followed = asked
        if (inShell && threadId == null && messageId == null && pane == null) {
            model.closePane()
            model.open(MAIN_THREAD, record = false)
        } else {
            model.open(threadId ?: MAIN_THREAD)
        }
    }
    val receiveOnly = isChatChannelId(roomId)
    LaunchedEffect(model, pane, asked) { if (pane != null) model.openPane(pane) }
    var linkedFile by rememberSaveable(fileId, asked) { mutableStateOf(fileId) }
    var workspaceDone by rememberSaveable(asked) { mutableStateOf(!workspace) }
    // onboarding.welcome / onboarding.room-start: marks kept on this device.
    val context = LocalContext.current
    val startPrefs = remember { RoomStartPrefs(context) }
    var startDismissed by remember(roomId) { mutableStateOf(startPrefs.startDismissed(roomId)) }
    // chat.scroll-anchor: the route's #m<id> scrolls the chat there.
    LaunchedEffect(model, messageId, asked) { if (messageId != null) model.session.focus.value = messageId }
    // call.persist: the "Na call" strip or Atender asked for this room's stage.
    cx.deco.android.features.call.StageRequests(roomId) { model.openPane(it) }
    val roomState by model.session.state.collectAsStateWithLifecycle()
    // room-sidebar.kill-thread / room-shell.rename-thread: deletes and renames in flight drawn over the room's copy.
    val drawn by model.drawn.collectAsStateWithLifecycle()
    val state = remember(roomState, drawn) { drawn.over(roomState) }
    val thread by model.session.thread.collectAsStateWithLifecycle()
    val connected by model.session.connected.collectAsStateWithLifecycle()
    val paneId by model.pane.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val meState by container.me.state.collectAsStateWithLifecycle()
    val me = meState.me
    val book = me?.books?.firstOrNull { it.id == roomId }
    val isDm = book?.isDM == true
    val roomTitle = if (receiveOnly) CHAT_NAME else state.title.ifEmpty { book?.peerName ?: book?.title.orEmpty() }
    val isSmartInbox = isSmartInboxId(roomId)
    val panes = RoomPanes.available(state, isDm, isSmartInbox = isSmartInbox, receiveOnly = receiveOnly)
    // inbox.workspace: once the room (not just its copy on the device) has the thread, open what the item is about.
    LaunchedEffect(workspaceDone, state.loaded, state.cached, thread) {
        if (receiveOnly || workspaceDone || !state.loaded || state.cached || thread != (threadId ?: MAIN_THREAD)) return@LaunchedEffect
        workspaceDone = true
        val doc = state.docs[if (thread == MAIN_THREAD) "" else thread]
        when (val artifact = Workspace.primary(state.messages(thread), state.files, messageId, doc)) {
            null -> Unit
            Workspace.Artifact.Doc -> model.openPane("doc")
            is Workspace.Artifact.File -> if (FilesModel.readsBeside(artifact.file)) {
                FilesPane.openBeside(roomId, artifact.file)
                model.openPane(FilesPane.id)
            } else {
                linkedFile = artifact.file.id
            }
        }
    }
    val pane = RoomPanes.byId(paneId)?.takeIf { it in panes }
    LaunchedEffect(thread, pane != null) { onFocus?.invoke(thread, pane != null) }
    var showThreads by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current

    LaunchedEffect(notice) {
        val n = notice ?: return@LaunchedEffect
        val text = n.text ?: resources.getString(n.res ?: return@LaunchedEffect, n.arg)
        val action = n.action
        if (action == null) {
            snackbar.showSnackbar(text)
            model.clearNotice(n)
        } else {
            // "Thread deletada · Desfazer": up until the model clears it (ThreadActions.KILL_UNDO_MS), which cancels this.
            val result = snackbar.showSnackbar(text, actionLabel = resources.getString(action.label), duration = SnackbarDuration.Indefinite)
            if (result == SnackbarResult.ActionPerformed) action.run()
        }
    }
    // room-shell.rename-thread: the dialog closes without saving when the thread changes or renaming is no longer allowed.
    var renaming by rememberSaveable(thread) { mutableStateOf(false) }
    val renamable = !receiveOnly && ThreadActions.canRename(state, thread)
    LaunchedEffect(renamable) { if (!renamable) renaming = false }

    BoxWithConstraints(Modifier.fillMaxSize().testTag(A11y.Room.ROOT)) {
        val layout = RoomShell.layout(maxWidth.value.toInt(), paneOpen = pane != null)
        val widthDp = maxWidth.value.toInt()
        val compact by rememberUpdatedState(layout.compact)
        val actions = remember(model) {
            object : RoomActions {
                override fun openThread(thread: String, messageId: Long?) {
                    model.open(thread)
                    if (compact) model.closePane()
                }
                override fun openRoom(roomId: String, thread: String?) = onOpenRoom(roomId, thread)
                override fun openProfile(who: String) = onOpenProfile(who)
                override fun openPane(id: String) = model.openPane(id)
                override fun closePane() = model.closePane()
                override fun notify(text: String) = model.notify(text)
            }
        }
        val scope = remember(model, isDm) { RoomPaneScope(roomId, model.session, container.api, isDm, actions) }
        val back = RoomShell.back(paneOpenAlone = layout.compact && pane != null, thread = thread, previous = previous != null)
        val goBack = {
            when (back) {
                RoomShell.Back.ClosePane -> model.closePane()
                RoomShell.Back.PreviousThread -> model.back().let {}
                RoomShell.Back.MainThread -> model.open(MAIN_THREAD, record = false)
                RoomShell.Back.LeaveRoom -> if (inShell) onOpenHome() else onBack()
            }
        }
        // navigation.rail: beside the rail the main conversation has no ← (the rail is the way out).
        val backShown = !(railBeside && back == RoomShell.Back.LeaveRoom)
        BackHandler(enabled = back != RoomShell.Back.LeaveRoom) { goBack() }

        CompositionLocalProvider(LocalRoomSession provides model.session, LocalRoomActions provides actions) {
            Scaffold(
                topBar = {
                    RoomBar(
                        navigation = {
                            if (backShown) BackButton(
                                waiting = if (back == RoomShell.Back.LeaveRoom) RoomShell.notices(me, roomId) else 0,
                                description = when (back) {
                                    RoomShell.Back.ClosePane -> stringResource(R.string.room_back_to_chat)
                                    RoomShell.Back.PreviousThread -> stringResource(R.string.nav_back_previous)
                                    RoomShell.Back.MainThread -> stringResource(R.string.room_back_to_main)
                                    RoomShell.Back.LeaveRoom -> RoomShell.notices(me, roomId).let { n ->
                                        // user-center.count: "{n} avisos pra você" on ←.
                                        if (n > 0) pluralStringResource(R.plurals.nav_notices_cd, n, n) else stringResource(R.string.back)
                                    }
                                },
                                onClick = goBack,
                            )
                        },
                        title = {
                            if (layout.compact && pane != null) {
                                PaneTitle(stringResource(pane.title), roomTitle, Modifier.weight(1f))
                            } else {
                                RoomTitle(
                                    modifier = Modifier.weight(1f),
                                    roomId = roomId,
                                    book = book,
                                    me = me?.email,
                                    state = state,
                                    roomTitle = roomTitle,
                                    thread = thread,
                                    subtitle = RoomShell.subtitle(state, thread, connected, isDm || receiveOnly),
                                    drawer = !receiveOnly && !layout.sidebar,
                                    onClick = { showThreads = true },
                                )
                            }
                        },
                        actions = {
                            if (layout.compact && pane != null) {
                                pane.Actions(scope)
                            } else {
                                BarButtons(
                                    panes = panes,
                                    open = pane,
                                    state = state,
                                    thread = thread,
                                    labels = layout.paneBeside,
                                    isDm = isDm,
                                    threadsItem = !receiveOnly && !layout.sidebar,
                                    unreadElsewhere = (state.unreadThreads - thread).isNotEmpty(),
                                    onPane = model::togglePane,
                                    onThreads = { showThreads = true },
                                    onSwitchRoom = { showSwitcher = true },
                                    renamable = renamable,
                                    killable = renamable && state.epic(thread)?.let { ThreadActions.canKill(it, state.me) } == true,
                                    onRename = { renaming = true },
                                    onKill = { model.kill(thread, ThreadActions.VIA_HEADER) },
                                    fit = RoomShell.barIcons(
                                        widthDp,
                                        back = backShown,
                                        badged = panes.filter { it.slot == PaneSlot.Bar }.map { it.badge(state, thread) != null },
                                    ),
                                )
                            }
                        },
                    )
                },
                // The threads sheet covers the room: while it is open, the notice shows in it instead.
                snackbarHost = { if (!(showThreads && !layout.sidebar)) SnackbarHost(snackbar, Modifier.testTag(A11y.Room.NOTICE)) },
            ) { padding ->
                val lost = state.lost
                if (lost != null) {
                    AccessLost(removed = lost, onRetry = model::retryAccess, onHome = onBack, modifier = Modifier.padding(padding))
                    return@Scaffold
                }
                Row(Modifier.padding(padding).fillMaxSize()) {
                    if (!receiveOnly && layout.sidebar) {
                        Surface(Modifier.width(RoomShell.SIDEBAR_DP.dp).fillMaxHeight().testTag(A11y.Room.SIDEBAR), color = MaterialTheme.colorScheme.background) {
                            ThreadsList(model, state, roomTitle, thread, me, onOpen = model::open, sidebar = true)
                        }
                        VerticalDivider()
                    }
                    // A phone's pane covers the chat as a screen would (Motion.navigate): in from the end, back out.
                    AnimatedContent(
                        targetState = pane.takeIf { layout.compact },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        transitionSpec = { Motion.navigate(forward = targetState != null) },
                        contentKey = { it?.id },
                        label = "pane",
                    ) { over ->
                        Column(Modifier.fillMaxSize()) {
                            if (over != null) {
                                PaneBody(over, scope)
                            } else {
                                if (!receiveOnly && !isSmartInbox && RoomStart.showStart(state, book, me?.email, thread, startDismissed)) {
                                    StartCard(
                                        state, me?.email,
                                        onAgents = { model.openPane("agents") },
                                        onPeople = { model.openPane("people") },
                                        onClose = { startPrefs.dismissStart(roomId); startDismissed = true },
                                    )
                                }
                                state.epic(thread)?.takeUnless { receiveOnly }?.let { epic ->
                                    StatusBar(epic, onStatus = { model.setStatus(epic.id, it) }, onTasks = { model.openPane("tasks") })
                                    HorizontalDivider()
                                }
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    if (!state.loaded) {
                                        RoomSkeleton()
                                    } else {
                                        ChatPane(roomId = roomId, threadId = thread, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                    // Wider: the pane opens beside the chat, which gives it room (Motion.sideIn), and folds back.
                    var lastBeside by remember { mutableStateOf<RoomPane?>(null) }
                    if (!layout.compact && pane != null) lastBeside = pane
                    AnimatedVisibility(visible = !layout.compact && pane != null, enter = Motion.sideIn, exit = Motion.sideOut, label = "paneBeside") {
                        val beside = lastBeside ?: return@AnimatedVisibility
                        Row(Modifier.fillMaxHeight()) {
                            VerticalDivider()
                            Column(Modifier.width(RoomShell.PANE_DP.dp).fillMaxHeight()) {
                                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(beside.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    beside.Actions(scope)
                                    IconButton(onClick = model::closePane, modifier = Modifier.size(RoomLayout.barControl).testTag(A11y.Pane.CLOSE)) {
                                        Icon(painterResource(R.drawable.ic_room_close), contentDescription = stringResource(R.string.room_close_pane), modifier = Modifier.size(IconSize.md))
                                    }
                                }
                                HorizontalDivider()
                                PaneBody(beside, scope)
                            }
                        }
                    }
                }
            }

            val account = me?.email
            var welcome by remember(account) { mutableStateOf(false) }
            LaunchedEffect(account, state.loaded, book?.owner) {
                // Shown once per account on this device: marked the moment it opens, as the web does.
                if (account != null && state.loaded && RoomStart.showWelcome(book, account, startPrefs.welcomed(account))) {
                    startPrefs.setWelcomed(account)
                    welcome = true
                }
            }
            if (welcome && book != null) {
                val inviter = state.displayName(book.owner.orEmpty())
                WelcomeDialog(inviter, RoomStart.welcomeRoom(roomTitle, inviter), container.api.origin.toString(), roomId, onClose = { welcome = false })
            }

            linkedFile?.let { id ->
                if (state.loaded) {
                    val file = state.files.firstOrNull { it.id == id } ?: Attachment(id)
                    FileViewer(roomId, file, state.files, onClose = { linkedFile = null })
                }
            }

            if (showSwitcher) {
                RoomSwitcher(
                    current = roomId,
                    onDismiss = { showSwitcher = false },
                    onHome = { showSwitcher = false; onOpenHome() },
                    onOpen = { id -> showSwitcher = false; if (id != roomId) onOpenRoom(id, null) },
                )
            }

            if (showThreads && !receiveOnly && !layout.sidebar) {
                DecoSheet(onDismiss = { showThreads = false }) {
                    Box {
                        ThreadsList(model, state, roomTitle, thread, me, onOpen = {
                            model.open(it)
                            close()
                        }, sidebar = false)
                        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).testTag(A11y.Room.NOTICE))
                    }
                }
            }

            val renamed = state.epic(thread)
            if (renaming && renamable && renamed != null) {
                val from = remember(thread) { renamed.title }
                RenameThreadDialog(
                    shown = from,
                    onSave = { draft -> renaming = false; model.rename(thread, draft, from) },
                    onDismiss = { renaming = false },
                )
            }
        }
    }
}

@Composable
private fun PaneBody(pane: RoomPane, scope: RoomPaneScope) {
    Box(Modifier.fillMaxSize().testTag(A11y.Pane.view(pane.id))) {
        pane.Content(scope, Modifier.fillMaxSize())
    }
}

/**
 * The room's top bar as the web's RoomHeader on a phone (room-shell.phone-layout): 16 at the sides, 12 below (and
 * at least 12 above, under the status bar), a hairline under it; ←, the title, then the round 40 buttons.
 */
@Composable
private fun RoomBar(
    navigation: @Composable () -> Unit,
    title: @Composable RowScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val inset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(top = maxOf(inset, Spacing.lg)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            navigation()
            title()
            actions()
        }
        HorizontalDivider(thickness = Dp.Hairline, color = MaterialTheme.colorScheme.outline)
    }
}

/** ← (40, round, arrow 20) with the count of what waits on you in your other rooms (room-shell.phone-header). */
@Composable
private fun BackButton(waiting: Int, description: String, onClick: () -> Unit) {
    // The count sits on the button's corner, outside its round clip (a BadgedBox inside an IconButton is cut off).
    Box {
        IconButton(onClick = onClick, modifier = Modifier.size(RoomLayout.barControl).testTag(A11y.Room.BACK)) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = description, modifier = Modifier.size(IconSize.md))
        }
        if (waiting > 0) {
            DecoBadge(
                waiting,
                DecoColors.destructive,
                Modifier.align(Alignment.TopEnd).offset(x = Spacing.xs, y = -Spacing.xs).clearAndSetSemantics {},
                size = BadgeSize.xs,
                ring = MaterialTheme.colorScheme.background,
            )
        }
    }
}

/**
 * The one-line header: icon, title ▾ and who is here (room-shell.phone-header). room-shell.phone-layout: the room's
 * icon 36 (corner 11; a DM, the person's round face), also in a thread; the title 15/20 (500) with ▾ 16 over a
 * 12/16 gray line.
 */
@Composable
private fun RoomTitle(
    modifier: Modifier,
    roomId: String,
    book: Book?,
    me: String?,
    state: RoomState,
    roomTitle: String,
    thread: String,
    subtitle: RoomShell.Subtitle,
    drawer: Boolean,
    onClick: () -> Unit,
) {
    val epic = state.epic(thread)
    val title = epic?.title ?: roomTitle
    val open = stringResource(R.string.room_open_threads)
    Row(
        modifier
            .clip(Radius.controlShape)
            .then(if (drawer) Modifier.clickable(onClickLabel = open, onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
            .testTag(A11y.Room.TITLE),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        val peer = book?.takeIf { it.isDM }?.let { it.peer(me.orEmpty()) ?: me }
        when {
            // dms.conversation: a DM shows the other person's face (online dot when they are here).
            peer != null -> Avatar(
                peer, roomTitle,
                Modifier.testTag(A11y.Room.DM_FACE),
                size = AvatarSize.bar,
                photoVersion = book?.peerAvatar,
                online = (peer != me && peer in state.online).takeIf { it },
            )
            else -> RoomIcon(roomId, roomTitle, book?.icon, book?.tint, size = AvatarSize.bar, corner = RoomLayout.barIconCorner)
        }
        Column(Modifier.weight(1f, fill = false)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(title, style = barTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (drawer) {
                    Icon(painterResource(R.drawable.ic_room_chevron_down), contentDescription = null, modifier = Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SubtitleText(subtitle)
        }
    }
}

@Composable
private fun SubtitleText(subtitle: RoomShell.Subtitle) {
    val text = when (subtitle) {
        RoomShell.Subtitle.Reconnecting -> stringResource(R.string.room_reconnecting)
        RoomShell.Subtitle.DmOnline -> stringResource(R.string.room_presence_dm_online)
        RoomShell.Subtitle.Alone -> stringResource(R.string.room_presence_alone)
        is RoomShell.Subtitle.People -> stringResource(R.string.room_presence_people, subtitle.count)
        is RoomShell.Subtitle.Online -> stringResource(R.string.room_presence_online, subtitle.online, subtitle.people)
        is RoomShell.Subtitle.Thread -> if (subtitle.total > 0) {
            stringResource(R.string.room_thread_subtitle, subtitle.room, subtitle.done, subtitle.total)
        } else {
            subtitle.room
        }
        RoomShell.Subtitle.None -> return
    }
    val offline = subtitle == RoomShell.Subtitle.Reconnecting
    Text(
        text,
        style = barSubtitle(),
        color = if (offline) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag(if (offline) A11y.Room.OFFLINE else A11y.Room.PRESENCE),
    )
}

/** A phone's header while a pane is open: its name, the room below (room-shell.phone-sheet). */
@Composable
private fun PaneTitle(title: String, room: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = Spacing.sm).testTag(A11y.Room.TITLE)) {
        Text(title, style = barTitle(), maxLines = 1)
        Text(room, style = barSubtitle(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The top bar's title: 15/20, weight 500 (the web's `text-base leading-5 font-semibold`, 500 there). */
@Composable
private fun barTitle() = MaterialTheme.typography.titleSmall.copy(lineHeight = 20.sp, fontWeight = FontWeight.Medium)

/** Under it: 12/16, gray. */
@Composable
private fun barSubtitle() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal)

/**
 * room-shell.top-bar: the [PaneSlot.Bar] panes as buttons (icons on a phone,
 * icon + name when there's room) and ⋮ with Threads and the [PaneSlot.More] panes.
 * The open pane's button is marked; the same button closes it.
 */
@Composable
private fun BarButtons(
    panes: List<RoomPane>,
    open: RoomPane?,
    state: RoomState,
    thread: String,
    labels: Boolean,
    isDm: Boolean = false,
    threadsItem: Boolean,
    unreadElsewhere: Boolean,
    onPane: (String) -> Unit,
    onThreads: () -> Unit,
    onSwitchRoom: () -> Unit,
    renamable: Boolean = false,
    killable: Boolean = false,
    onRename: () -> Unit = {},
    onKill: () -> Unit = {},
    fit: Int = Int.MAX_VALUE,
) {
    // RoomShell.barIcons: on a narrow bar the panes past [fit] go into ⋮, so the title stays readable.
    val bar = panes.filter { it.slot == PaneSlot.Bar }
    val shown = if (labels) bar else bar.take(fit)
    val folded = bar - shown.toSet()
    shown.forEach { pane ->
        val active = pane == open
        val badge = pane.badge(state, thread)
        val tint = pane.barTint(state) ?: if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        val name = pane.barLabel(state, isDm)
        if (labels || badge != null) {
            TextButton(onClick = { onPane(pane.id) }, modifier = Modifier.height(RoomLayout.barControl).testTag(A11y.Pane.open(pane.id))) {
                Icon(painterResource(pane.icon), contentDescription = if (labels) null else name, tint = tint, modifier = Modifier.size(IconSize.md))
                val text = listOfNotNull(name.takeIf { labels }, badge).joinToString(" ")
                Text(" $text", color = tint, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.labelLarge)
            }
        } else {
            // room-shell.phone-layout: 40, round, a 20 icon.
            IconButton(onClick = { onPane(pane.id) }, modifier = Modifier.size(RoomLayout.barControl).testTag(A11y.Pane.open(pane.id))) {
                Icon(painterResource(pane.icon), contentDescription = name, tint = tint, modifier = Modifier.size(IconSize.md))
            }
        }
    }
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }, modifier = Modifier.size(RoomLayout.barControl).testTag(A11y.Pane.MORE)) {
            Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.room_more), modifier = Modifier.size(IconSize.md))
        }
        // Unread in another thread: Home's purple dot (unreadColor), on the corner outside the round clip.
        if (unreadElsewhere && threadsItem) DecoDot(unreadColor(), Modifier.align(Alignment.TopEnd))
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            // room-shell.rename-thread / room-sidebar.kill-thread: the open thread's own items on top, as the web's
            // phone ⋮ (RoomHeader): "Deletar thread" only with "Renomear thread", then a divider.
            if (renamable) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.thread_rename)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_chat_edit), contentDescription = null) },
                    onClick = { menu = false; onRename() },
                    modifier = Modifier.testTag(A11y.Room.RENAME_THREAD),
                )
                if (killable) {
                    val danger = MaterialTheme.colorScheme.error
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.thread_kill)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_chat_delete), contentDescription = null) },
                        onClick = { menu = false; onKill() },
                        colors = MenuDefaults.itemColors(textColor = danger, leadingIconColor = danger),
                        modifier = Modifier.testTag(A11y.Room.KILL_THREAD),
                    )
                }
                HorizontalDivider()
            }
            if (threadsItem) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.room_threads)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_room_threads), contentDescription = null) },
                    onClick = { menu = false; onThreads() },
                    modifier = Modifier.testTag(A11y.Room.THREADS),
                )
            }
            // navigation.room-switcher: another room or DM without going through the home.
            DropdownMenuItem(
                text = { Text(stringResource(R.string.nav_switch_room)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_nav_swap), contentDescription = null) },
                onClick = { menu = false; onSwitchRoom() },
                modifier = Modifier.testTag(A11y.Nav.SWITCHER_OPEN),
            )
            folded.forEach { pane ->
                val badge = pane.badge(state, thread)
                val name = pane.barLabel(state, isDm)
                DropdownMenuItem(
                    text = { Text(listOfNotNull(name, badge).joinToString(" "), fontWeight = if (pane == open) FontWeight.Bold else null) },
                    leadingIcon = { Icon(painterResource(pane.icon), contentDescription = null, tint = pane.barTint(state) ?: LocalContentColor.current) },
                    onClick = { menu = false; onPane(pane.id) },
                    modifier = Modifier.testTag(A11y.Pane.open(pane.id)),
                )
            }
            panes.filter { it.slot == PaneSlot.More }.forEach { pane ->
                DropdownMenuItem(
                    text = { Text(stringResource(pane.title), fontWeight = if (pane == open) FontWeight.Bold else null) },
                    leadingIcon = { Icon(painterResource(pane.icon), contentDescription = null) },
                    onClick = { menu = false; onPane(pane.id) },
                    modifier = Modifier.testTag(A11y.Pane.open(pane.id)),
                )
            }
        }
    }
}

/**
 * room-sidebar.status: the thread's status pill (its menu changes it), its
 * tasks ("d/n tarefas" opens Tarefas) and "Marcar feito".
 */
@Composable
private fun StatusBar(epic: Epic, onStatus: (String) -> Unit, onTasks: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            StatusPill(epic.displayStatus, Modifier.clickable { menu = true }.testTag(A11y.Room.STATUS))
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                ThreadStatus.all.forEach { status ->
                    DropdownMenuItem(
                        text = { Text(stringResource(ThreadStatus.label(status))) },
                        leadingIcon = { Icon(painterResource(ThreadStatus.icon(status)), contentDescription = null, tint = ThreadStatus.color(status)) },
                        onClick = { menu = false; onStatus(status) },
                    )
                }
            }
        }
        TextButton(onClick = onTasks) {
            Text(
                if (epic.tasks.isEmpty()) stringResource(R.string.room_tasks) else stringResource(R.string.room_tasks_count, epic.tasksDone, epic.tasks.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        if (!epic.isDone) {
            TextButton(onClick = { onStatus("done") }, modifier = Modifier.widthIn(max = 160.dp)) {
                Text(stringResource(R.string.room_mark_done), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
