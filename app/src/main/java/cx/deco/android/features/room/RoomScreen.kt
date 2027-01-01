package cx.deco.android.features.room

import cx.deco.android.features.chat.FocusPeekLine
import cx.deco.android.features.chat.DraftMark
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.RoomIconHost
import cx.deco.android.features.home.RoomTitleMenu
import cx.deco.android.features.rooms.IconHintStore
import cx.deco.android.features.rooms.RoomIconHint
import cx.deco.android.features.rooms.RoomIconIdeas
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.mutableIntStateOf
import cx.deco.android.features.call.CallHub
import cx.deco.android.features.call.CallPane
import cx.deco.android.features.docs.DocPane
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.features.home.PhoneBar
import cx.deco.android.features.home.PhoneBarItem
import cx.deco.android.features.home.PhoneTabIcons
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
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
import cx.deco.android.designsystem.Motion
import cx.deco.android.core.ui.ControlSize
import androidx.compose.foundation.layout.heightIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.sizeIn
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
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import cx.deco.android.features.chat.LocalWarnings
import cx.deco.android.features.chat.WarningHost
import cx.deco.android.features.chat.ConnectionChip
import cx.deco.android.features.chat.LocalComposerTop
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import cx.deco.android.features.chat.Warnings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import cx.deco.android.core.chat.ReadPoint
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
 * RoomPanes. The conversation itself (timeline + composer) is
 * [ChatPane] in `features/chat`, hosted here with the room's session in
 * [LocalRoomSession]; the side panes come from [RoomPanes].
 *
 * Adaptive (RoomShell.layout): a phone shows one column (a pane replaces the
 * chat, ← goes back to the room's main chat, which lists its threads); a tablet or an unfolded foldable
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
    /** The room opened by itself: on its threads list (web `?threads=1`, decocms/chat#1522; ShellNav.roomHome). */
    threads: Boolean = false,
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
    /**
     * The app's list of rooms (the shell's): with it, a long press on the room's name in the top bar opens the rail's
     * room menu (room-shell.title-menu) and a new room of yours offers its icon (room-shell.icon-hint, "Ícone da sala").
     */
    home: HomeModel? = null,
) {
    val container = LocalAppContainer.current
    val model = viewModel(key = "room/$roomId") {
        val start = threadId ?: MAIN_THREAD
        // navigation.room-cache: a room opened before draws at once from the device, and its socket resumes from it.
        val account = container.me.state.value.me?.email
        val rooms = container.rooms
        val api = container.api
        RoomModel(
            roomId, start, container.foreground,
            persist = { rooms.save(account, roomId, it) },
            readForYou = { limit, cursor -> api.inboxThreads(limit, cursor, roomId) },
            followingProjected = container.me.followingProjected,
            reads = object : RoomModel.ThreadReads {
                override fun draw(thread: String, read: Boolean, upto: Long) =
                    if (read) container.me.readNow(roomId, thread, upto) else container.me.unreadNow(roomId, thread)
                override suspend fun send(thread: String, read: Boolean) = api.setThreadRead(roomId, thread, read)
                override suspend fun settle() {
                    container.me.load()
                }
            },
        ) { scope ->
            container.roomSession(roomId, start, scope, initial = rooms.load(account, roomId) ?: RoomState(), listOver = threads).also { session ->
                // chat.unread-divider: what you had read here, before this open's socket reads the room: the one read
                // point (ReadPoint, decocms/chat#1537), so a read a moment ago counts before /api/me has it.
                // The account's saved copy has older read points than the room's (decocms/chat#1538): none from it.
                val me = container.me.state.value.takeUnless { it.fromCopy }?.me
                session.readPoint = ReadPoint.of(
                    me?.books?.firstOrNull { it.id == roomId }?.readId,
                    container.me.reads.value,
                    roomId,
                )
            }
        }.also { it.followed = asked }
    }
    val previous by model.previous.collectAsStateWithLifecycle()
    var showSwitcher by rememberSaveable { mutableStateOf(false) }
    // The foot bar's Threads (web #1481, msgs 3364, 3381): the room's threads as a panel in the chat's place, the
    // foot bar staying with Threads open. Over the main chat it is the room's page (web `?threads=1`, decocms/chat#1522):
    // where a room opened by itself lands; Chat and Threads swap it in place, ← and Back leave it as they leave the
    // page. Over a thread, ←, Back, Chat and Threads again close it. Your Inbox has no thread list: there Threads goes
    // back to the Inbox's list (home). Each ask of the room starts over from its route.
    var showThreads by rememberSaveable(asked) { mutableStateOf(threads) }
    // navigation.deep-links: a link or notification for this room while it is open reuses the screen;
    // it goes to the link's thread (the model started on the first route's, so only a later ask moves it).
    // Followed while composing, before the chat below reads the thread: in the shell the model may be older than
    // this screen, and an effect would run after ChatPane's own (which would put the old thread back).
    if (asked != model.followed) {
        model.followed = asked
        if (inShell && (threadId == null || threadId == MAIN_THREAD) && messageId == null && pane == null) {
            model.closePane()
            model.open(MAIN_THREAD, record = false, list = threads)
        } else {
            model.open(threadId ?: MAIN_THREAD, list = threads)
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
    // room-shell.title-menu and "Ícone da sala" (decocms/chat#1759).
    var titleMenu by remember(roomId) { mutableStateOf(false) }
    var iconSheet by remember(roomId) { mutableStateOf(false) }
    val iconHints = remember { IconHintStore.of(context) }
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
    // The room's socket reads the thread it opens at and each one picked here: the home's lists draw it read at once
    // (web session.ts `readNow`, decocms/chat#1504), so Back does not sort them again when /api/me comes back.
    // decocms/chat#1535: up to its newest line, also each new one while it is open, so it is plain in every list.
    val newest = remember(roomState, thread) { roomState.byId.values.filter { it.thread == thread }.maxOfOrNull { it.id } ?: 0L }
    // Under the threads list main is not read (RoomSession.covered), unless the server says you saw it.
    val covered by model.session.covered.collectAsStateWithLifecycle()
    val saw = remember(roomState) { roomState.sawAll(MAIN_THREAD) }
    val looked = !covered || saw
    LaunchedEffect(roomId, thread, newest, looked) { if (looked) container.me.readNow(roomId, thread, newest) }
    // Your Inbox's row in /api/me is a DM with chat (decocms/chat #1460, for the lists' "chat"); open, it stays your
    // Inbox's room (its panes, its threads, its bar), not a DM.
    val book = me?.books?.firstOrNull { it.id == roomId && !isSmartInboxId(it.id) }
    // A room outside your list (a company room opened by "Ver", one just joined) draws the company list's icon.
    val companyIcons by container.api.companyIcons.collectAsStateWithLifecycle()
    val roomIcon = cx.deco.android.core.chat.RoomIcons.version(roomId, book, companyIcons)
    val outside = me != null && book == null && !receiveOnly && !isSmartInboxId(roomId)
    LaunchedEffect(roomId, outside) {
        if (outside && roomId !in container.api.companyIcons.value) runCatching { container.api.companyRooms() }
    }
    val isDm = book?.isDM == true
    val roomTitle = if (receiveOnly) CHAT_NAME else state.title.ifEmpty { book?.peerName ?: book?.title.orEmpty() }
    // navigation.search-recent: the place on screen, with its names as they are now (web visits.enter → place), for
    // the search's "Recentes".
    val places = remember { cx.deco.android.navigation.RecentPlaces.of(context) }
    val threadTitle = if (thread == MAIN_THREAD) "" else state.epic(thread)?.title.orEmpty()
    LaunchedEffect(me?.email, roomId, thread, roomTitle, threadTitle) {
        me?.email?.let { places.enter(it, cx.deco.android.navigation.RecentPlaces.Place(roomId, thread, roomTitle, threadTitle)) }
    }
    // A group conversation (book.group) has a DM's bar: no Doc, no Equipe, its members' names under the title.
    val isGroup = !isDm && book?.group == true
    val conversation = isDm || isGroup
    val isSmartInbox = isSmartInboxId(roomId)
    val panes = RoomPanes.available(state, conversation, isSmartInbox = isSmartInbox, receiveOnly = receiveOnly)
    // room-shell.phone-header: "3 online · 2 agentes" / "2 agentes trabalhando" counts the room's agents listening now
    // (web: the sidebar's presence), read once as the room opens and again on /ws-me's `agents` notice for it; not on
    // presence changes (that read the room's agents on every one, 13 reads in 15 min). Reads are shared app-wide and
    // kept a few seconds (RoomAgentsReads), so opening another thread of the room does not read again.
    var agentsListening by remember(roomId) { mutableIntStateOf(0) }
    LaunchedEffect(roomId, conversation, receiveOnly) {
        if (conversation || receiveOnly) return@LaunchedEffect
        suspend fun read() = runCatching { container.api.roomAgents(roomId) }.onSuccess { list -> agentsListening = list.count { it.listening } }
        read()
        cx.deco.android.core.chat.RoomAgentsReads.notices(container.me.agentsChanged, roomId).collect { read() }
    }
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
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current

    // The warnings catalogue (features/chat/Warnings.kt) on the same snackbar: one at a time, the newest in place of
    // the one on screen, each for its own time (Material's are 4 s / 10 s / until dismissed: Indefinite, cut short here).
    // Drawn as the DS's snackbar (designsystem/Aviso.kt, RoomAvisos), not Material's.
    val warnings = remember(roomId) { WarningHost() }
    val composerTop = remember { mutableStateOf<Float?>(null) }
    var barInset by remember { mutableStateOf(0.dp) }
    DisposableEffect(Unit) {
        cx.deco.android.core.Connectivity.roomsOnScreen.value += 1
        onDispose { cx.deco.android.core.Connectivity.roomsOnScreen.value -= 1 }
    }
    LaunchedEffect(warnings) {
        warnings.shown.collectLatest { shown ->
            shown ?: return@collectLatest
            snackbar.currentSnackbarData?.dismiss()
            val show: suspend () -> SnackbarResult = {
                snackbar.showSnackbar(
                    shown.words ?: resources.getString(shown.text),
                    actionLabel = shown.retry?.let { resources.getString(R.string.chat_try_again) },
                    duration = SnackbarDuration.Indefinite,
                )
            }
            val ms = shown.warning.ms
            val result = if (ms == null) show() else withTimeoutOrNull(ms) { show() }
            if (result == SnackbarResult.ActionPerformed) shown.retry?.invoke()
            warnings.ended(shown)
        }
    }
    LaunchedEffect(notice) {
        val n = notice ?: return@LaunchedEffect
        // A failure: the warnings' snackbar (8 s, Tentar de novo), one at a time with the rest.
        n.warning?.let { warning ->
            warnings.show(warning, n.res ?: warning.text, n.retry, words = n.text)
            model.clearNotice(n)
            return@LaunchedEffect
        }
        val text = n.text ?: resources.getString(n.res ?: return@LaunchedEffect, n.arg)
        val action = n.action
        // The newest takes the place of the one on screen (a warning standing until the room is back, too).
        snackbar.currentSnackbarData?.dismiss()
        if (action == null) {
            snackbar.showSnackbar(text)
            model.clearNotice(n)
        } else {
            // "Thread deletada · Desfazer": up until the model clears it (ThreadActions.KILL_UNDO_MS), which cancels this.
            val result = snackbar.showSnackbar(text, actionLabel = resources.getString(action.label), duration = SnackbarDuration.Indefinite)
            if (result == SnackbarResult.ActionPerformed) action.run()
        }
    }
    // system.offline-reconnect in the room (ds-aviso, the connection chip): down for 2 s, "Reconectando…"; at 15 s, or
    // at once when the device is offline, "Sem conexão · Tentar de novo" (reconnects now); back after that, "Conectado"
    // for 2 s (after only "Reconectando…" the chip just goes). A room you lost access to says so itself (no chip). Only
    // on screen: the socket stops by itself while the app is in the background.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, warnings, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            combine(model.session.connected, model.session.state.map { it.lost != null }) { up, lost -> if (lost) null else up }
                .distinctUntilChanged()
                .collectLatest { up ->
                    when (up) {
                        null -> warnings.connectionGone()
                        true -> warnings.connectionBack()
                        false -> {
                            delay(Warnings.CONNECTION_AFTER_MS)
                            val online = cx.deco.android.core.Connectivity.online
                            warnings.connectionLost(offline = !online.value) { model.reconnect() }
                            withTimeoutOrNull(Warnings.OFFLINE_AFTER_MS - Warnings.CONNECTION_AFTER_MS) { online.first { !it } }
                            warnings.connectionOffline()
                        }
                    }
                }
        }
    }
    // room-shell.rename-thread: the dialog closes without saving when the thread changes or renaming is no longer allowed.
    // [renameId]: the thread being renamed, the open one (⋮) or a row's or card's (their long press, decocms/chat
    // thread 04b8d09e msg 6263).
    val renamable = !receiveOnly && ThreadActions.canRename(state, thread)
    var renameId by rememberSaveable(roomId) { mutableStateOf<String?>(null) }
    val canRenameAsked = renameId?.let { !receiveOnly && ThreadActions.canRename(state, it) } == true
    LaunchedEffect(canRenameAsked, state.loaded) { if (state.loaded && !canRenameAsked) renameId = null }
    // A Threads row of the home asked to rename this thread (RenameRequests): the dialog once the room can tell.
    RenameRequests.Take(roomId) { renameId = it }

    BoxWithConstraints(Modifier.fillMaxSize().testTag(A11y.Room.ROOT)) {
        val layout = RoomShell.layout(maxWidth.value.toInt(), paneOpen = pane != null)
        val widthDp = maxWidth.value.toInt()
        val compact by rememberUpdatedState(layout.compact)
        // Read by [actions] when the open thread is marked unread: the room's list to go back to, on a phone.
        val threadsListShown by rememberUpdatedState(!receiveOnly && !conversation && !isSmartInbox)
        val actions = remember(model) {
            object : RoomActions {
                override fun openThread(thread: String, messageId: Long?) {
                    model.openAt(thread, messageId)
                    if (compact) model.closePane()
                }
                override fun openRoom(roomId: String, thread: String?) = onOpenRoom(roomId, thread)
                override fun openProfile(who: String) = onOpenProfile(who)
                override fun openPane(id: String) = model.openPane(id)
                override fun closePane() = model.closePane()
                override fun notify(text: String) = model.notify(text)
                override fun notify(res: Int) = model.notify(res)
                override fun failed(error: Throwable?, action: Int, retry: (() -> Unit)?) = model.failed(error, action, retry)
                override fun copyThreadLink(thread: String) {
                    copyText(context, RoomShell.threadLink(container.api.origin.toString(), roomId, thread))
                    model.notify(R.string.link_copied)
                }
                override fun dismissThread(thread: String, seenId: Long) = model.dismiss(thread, seenId)
                override fun killThread(thread: String) = model.kill(thread, ThreadActions.VIA_CARD)
                override fun canRenameThread(thread: String) = !receiveOnly && ThreadActions.canRename(model.shown(), thread)
                override fun renameThread(thread: String) {
                    renameId = thread
                }
                override fun canMarkRead() = model.canMarkRead
                override fun threadUnread(thread: String) =
                    PhoneThreads.unread(model.session.state.value, container.me.state.value.me, roomId, thread)
                override fun setThreadRead(thread: String, read: Boolean) {
                    // The open thread marked unread: back to the room's list (a phone) or main, as ← does.
                    if (!read && thread == model.session.thread.value && compact) {
                        showThreads = threadsListShown
                        model.session.showList(threadsListShown)
                    }
                    model.setRead(thread, read)
                }
            }
        }
        val scope = remember(model, isDm) { RoomPaneScope(roomId, model.session, container.api, isDm, actions) }
        val threadsList = !receiveOnly && !conversation && !isSmartInbox
        val threadsPanel = showThreads && layout.compact && threadsList
        // The list's word to the room, after each ask and when the list comes or goes by any other way (Chat, a wider window).
        LaunchedEffect(model, asked, threadsPanel) { model.session.showList(threadsPanel) }
        // The list over main is the room's page, not a panel to close: ← goes back as from the main chat.
        val listPage = threadsPanel && thread == MAIN_THREAD
        val back = RoomShell.back(paneOpenAlone = layout.compact && (pane != null || (threadsPanel && !listPage)), thread = thread, previous = previous != null)
        val goBack = {
            when (back) {
                RoomShell.Back.ClosePane -> if (threadsPanel) showThreads = false else model.closePane()
                RoomShell.Back.PreviousThread -> {
                    // A thread opened from the list goes back to the list (web Back to `?threads=1`).
                    val toList = model.backToList
                    model.back()
                    showThreads = toList
                }
                // A thread with nothing before it: the room's threads list (web RoomScene back's fallback, #1522).
                RoomShell.Back.MainThread -> {
                    model.open(MAIN_THREAD, record = false, list = threadsList && layout.compact)
                    showThreads = threadsList
                }
                RoomShell.Back.LeaveRoom -> if (inShell) onOpenHome() else onBack()
            }
        }
        // navigation.rail: beside the rail the main conversation has no ← (the rail is the way out).
        val backShown = !(railBeside && back == RoomShell.Back.LeaveRoom)
        // room-shell.thread-bar (web RoomHeader `threadBar`, decocms/chat #1452; deco.chat msgs 3268, 3272, 3279, 3283, 3325,
        // 3327, 3328): on a phone, in a room's main chat or one of its threads (and in your Inbox's threads; not your
        // Inbox's main, a DM or a group), the foot bar is Doc · Threads · Chat · Apps · Arquivos, each a direct action, and
        // the top bar has ←, the title, Busca and ⋮ in sections (ThreadMenu; decocms/chat#1584, df22340d msgs 5130, 5160).
        val inThread = RoomShell.roomCrumb(conversation, thread)
        val threadBar = layout.compact && !receiveOnly && !conversation && (inThread || !isSmartInbox)
        @OptIn(ExperimentalLayoutApi::class)
        val keyboard = WindowInsets.isImeVisible
        val onCopyLink: (() -> Unit)? = state.epic(thread)?.let { epic ->
            {
                copyText(context, RoomShell.threadLink(container.api.origin.toString(), roomId, epic.id))
                model.notify(R.string.link_copied)
            }
        }
        // ⋮'s "Copiar link": the thread's link, in the main chat the room's (msg 3328); "Copiado" as its feedback (msg 3279).
        val barLink = if (inThread) state.epic(thread)?.id else MAIN_THREAD
        val onCopyBarLink: (() -> Unit)? = barLink?.let { linked ->
            {
                copyText(context, RoomShell.threadLink(container.api.origin.toString(), roomId, linked))
                model.notify(R.string.thread_link_copied)
            }
        }
        val killable = renamable && state.epic(thread)?.let { ThreadActions.canKill(it, state.me) } == true
        // "Call sem gravar" (web RoomScene `onstartcallplain`): a room whose calls are recorded, with no call on (the
        // recorder alone doesn't count). The call pane joins it with `norec=1`.
        val onCallPlain: (() -> Unit)? = if (state.call != null && state.callRecorded && state.callPeople.isEmpty()) {
            {
                CallHub.of(context).askPlain(roomId)
                model.openPane(CallPane.id)
            }
        } else null
        BackHandler(enabled = back != RoomShell.Back.LeaveRoom) { goBack() }

        CompositionLocalProvider(LocalRoomSession provides model.session, LocalRoomActions provides actions, LocalWarnings provides warnings, LocalComposerTop provides composerTop) {
            Scaffold(
                topBar = {
                    RoomBar(
                        navigation = {
                            if (backShown) BackButton(
                                waiting = if (back == RoomShell.Back.LeaveRoom) RoomShell.notices(me, roomId) else 0,
                                description = when (back) {
                                    RoomShell.Back.ClosePane -> stringResource(R.string.room_back_to_chat)
                                    RoomShell.Back.PreviousThread -> stringResource(R.string.nav_back_previous)
                                    RoomShell.Back.MainThread -> stringResource(if (threadsList) R.string.room_back_to_threads else R.string.room_back_to_main)
                                    RoomShell.Back.LeaveRoom -> RoomShell.notices(me, roomId).let { n ->
                                        // "Suas salas", and user-center.count: "· {n} avisos pra você" on ←.
                                        if (n > 0) pluralStringResource(R.plurals.nav_notices_cd, n, n) else stringResource(R.string.rail_rooms)
                                    }
                                },
                                onClick = goBack,
                            )
                        },
                        title = {
                            // room-shell.phone-sheet: a pane open on a phone puts its name on the title, the room under it.
                            val sheetPane = pane?.takeIf { layout.compact }
                            val sheetTitle = if (threadsPanel) stringResource(R.string.room_threads) else sheetPane?.let { stringResource(it.title) }
                            // room-shell.title-menu (web RoomHeader `data-phone-title` roomMenuTrigger): not in a DM, a
                            // group, your Inbox or chat, nor with a pane's name on the title.
                            val menuOn = home != null && book != null && !conversation && !receiveOnly && !isSmartInbox &&
                                !book.isChatChannel && sheetTitle == null
                            Box(Modifier.weight(1f)) {
                            RoomTitle(
                                modifier = Modifier.fillMaxWidth(),
                                onLongPress = if (menuOn) ({ titleMenu = true }) else null,
                                roomId = roomId,
                                book = book,
                                icon = roomIcon,
                                me = me?.email,
                                state = state,
                                roomTitle = roomTitle,
                                thread = thread,
                                group = isGroup,
                                crumb = sheetTitle == null && !receiveOnly && !threadBar && RoomShell.roomCrumb(conversation, thread),
                                stacked = threadBar && inThread && sheetTitle == null,
                                crumbRoom = if (isSmartInbox) CHAT_NAME else roomTitle,
                                paneTitle = sheetTitle,
                                subtitle = RoomShell.subtitle(state, thread, connected, dm = isDm || receiveOnly, agents = agentsListening),
                                // inbox.chat-room: your Inbox's main is the conversation "chat" (web RoomHeader soloMain).
                                inboxChat = isSmartInbox && thread == MAIN_THREAD,
                                wide = !layout.compact,
                                // The room's icon in a thread opens the room on its threads list, as a tap on a room
                                // does (web RoomCrumbLink, decocms/chat#1522; Gimenes, deco.chat msgs 4039, 4096): a
                                // new history entry, so ← returns to the thread.
                                onRoomThreads = if (sheetTitle == null && !receiveOnly && RoomShell.roomCrumb(conversation, thread)) {
                                    { model.open(MAIN_THREAD, list = threadsList && layout.compact); showThreads = threadsList }
                                } else null,
                            )
                            if (menuOn && home != null) {
                                RoomTitleMenu(home, roomId, expanded = titleMenu, onDismiss = { titleMenu = false }, onNotice = { model.notify(it) })
                            }
                            }
                        },
                        actions = {
                            if (threadBar) ThreadMenu(
                                panes = panes,
                                open = pane,
                                state = state,
                                thread = thread,
                                isDm = isDm,
                                // A pane from ⋮ takes the threads panel's place.
                                onPane = { showThreads = false; model.togglePane(it) },
                                onSwitchRoom = { showSwitcher = true },
                                roomLink = !inThread,
                                onCopyLink = onCopyBarLink,
                                epic = state.epic(thread)?.takeIf { inThread },
                                onStatus = { status -> state.epic(thread)?.let { model.setStatus(it.id, status) } },
                                renamable = renamable,
                                killable = killable,
                                onRename = { renameId = thread },
                                // The open thread's one read item: it is read, so "Marcar como não lida".
                                onMarkUnread = if (model.canMarkRead && !receiveOnly) ({ actions.setThreadRead(thread, false) }) else null,
                                onKill = { model.kill(thread, ThreadActions.VIA_HEADER) },
                                onCallPlain = onCallPlain,
                            ) else BarButtons(
                                panes = panes,
                                open = pane,
                                state = state,
                                thread = thread,
                                labels = layout.paneBeside,
                                isDm = isDm,
                                // A phone's ⋮ in sections, as in a room's thread (DMs, groups, your Inbox's main).
                                sections = layout.compact,
                                epic = state.epic(thread)?.takeUnless { receiveOnly },
                                onStatus = { status -> state.epic(thread)?.let { model.setStatus(it.id, status) } },
                                onPane = model::togglePane,
                                onSwitchRoom = { showSwitcher = true },
                                renamable = renamable,
                                killable = killable,
                                onCopyLink = onCopyLink,
                                onRename = { renameId = thread },
                                // The open thread's read item (a DM's or group's thread, a wide room): it is read.
                                onMarkUnread = if (model.canMarkRead && !receiveOnly && onCopyLink != null) ({ actions.setThreadRead(thread, false) }) else null,
                                onKill = { model.kill(thread, ThreadActions.VIA_HEADER) },
                                onCallPlain = onCallPlain,
                                fit = RoomShell.barIcons(
                                    widthDp,
                                    back = backShown,
                                    // An idle call is in ⋮ on a phone (BarButtons), so it takes no place here.
                                    badged = panes.filter { it.slot == PaneSlot.Bar && !(it == CallPane && it.badge(state, thread) == null) }
                                        .map { it.badge(state, thread) != null },
                                ),
                            )
                        },
                    )
                },
                // The thread's bar hides while the keyboard is open: the composer rides the keyboard (web: while the
                // composer has the focus).
                bottomBar = {
                    if (threadBar && !keyboard) ThreadBar(
                        panes = panes,
                        open = pane,
                        onPane = { showThreads = false; model.togglePane(it) },
                        onChat = { showThreads = false; model.closePane() },
                        threadsOpen = threadsPanel,
                        onThreads = {
                            when {
                                isSmartInbox -> onOpenHome()
                                threadsPanel -> showThreads = false
                                else -> { model.closePane(); showThreads = true }
                            }
                        },
                    )
                },
            ) { padding ->
                SideEffect { barInset = padding.calculateBottomPadding() }
                val lost = state.lost
                if (lost != null) {
                    AccessLost(removed = lost, onRetry = model::retryAccess, onHome = onBack, modifier = Modifier.padding(padding))
                    return@Scaffold
                }
                Row(Modifier.padding(padding).fillMaxSize()) {
                    if (!receiveOnly && layout.sidebar) {
                        Surface(Modifier.width(RoomShell.SIDEBAR_DP.dp).fillMaxHeight().testTag(A11y.Room.SIDEBAR), color = MaterialTheme.colorScheme.background) {
                            ThreadsList(model, state, roomTitle, thread, me, pane = scope, onOpen = model::open)
                        }
                        VerticalDivider()
                    }
                    if (threadsPanel) {
                        ThreadsPanel(
                            model, state, roomTitle, thread, me, pane = scope,
                            onOpen = { model.open(it, fromList = thread == MAIN_THREAD); showThreads = false },
                            onOpenHit = { t, m -> scope.openThread(t, m); showThreads = false },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    // A phone's pane covers the chat as a screen would (Motion.navigate): in from the end, back out.
                    if (!threadsPanel) AnimatedContent(
                        targetState = pane.takeIf { layout.compact },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        transitionSpec = { Motion.navigate(forward = targetState != null) },
                        contentKey = { it?.id },
                        label = "pane",
                    ) { over ->
                        Column(Modifier.fillMaxSize()) {
                            if (over != null) {
                                // The pane's own actions (upload, its menu) sit at its top: the bar is the room's.
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = Spacing.md),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) { over.Actions(scope) }
                                // room-shell.focus-peek: the doc hides the messages on a phone, the composer stays
                                // under it, and what came back since it opened shows right above the composer; a tap
                                // puts the chat back (web RoomScene `focusPeek`).
                                if (over.id == "doc" && !receiveOnly && state.loaded) {
                                    ChatPane(
                                        roomId = roomId, threadId = thread, modifier = Modifier.weight(1f).fillMaxWidth(),
                                        cover = {
                                            Column(Modifier.fillMaxSize()) {
                                                Box(Modifier.weight(1f).fillMaxWidth()) { PaneBody(over, scope) }
                                                FocusPeekLine(
                                                    roomId, thread, me?.email, onOpen = model::closePane,
                                                    Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                                                )
                                            }
                                        },
                                    )
                                } else {
                                    Box(Modifier.weight(1f).fillMaxWidth()) { PaneBody(over, scope) }
                                }
                            } else {
                                // room-shell.icon-hint: a room you made in the last 7 days with no icon, in its main
                                // conversation (web RoomScene, before the agent banners).
                                val hintAccount = me?.email
                                var hintHidden by remember(roomId, hintAccount) { mutableStateOf(hintAccount != null && iconHints.hidden(hintAccount, roomId)) }
                                if (home != null && !receiveOnly && !isSmartInbox && !conversation && state.archived == null &&
                                    book?.isChatChannel != true && thread == MAIN_THREAD &&
                                    RoomIconIdeas.showsHint(book, hintAccount, System.currentTimeMillis(), hintHidden)
                                ) {
                                    RoomIconHint(
                                        title = book?.title.orEmpty(),
                                        tint = book?.tint,
                                        onOpen = { iconSheet = true },
                                        onClose = {
                                            if (hintAccount != null) iconHints.hide(hintAccount, roomId)
                                            hintHidden = true
                                        },
                                    )
                                }
                                if (!receiveOnly && !isSmartInbox && RoomStart.showStart(state, book, me?.email, thread, startDismissed)) {
                                    StartCard(
                                        state, me?.email,
                                        onAgents = { model.openPane("agents") },
                                        onPeople = { model.openPane("people") },
                                        onClose = { startPrefs.dismissStart(roomId); startDismissed = true },
                                    )
                                }
                                // A phone has no status row (web #4065): its ⋮ has the Status section (decocms/chat#1586).
                                state.epic(thread)?.takeUnless { receiveOnly || layout.compact }?.let { epic ->
                                    StatusBar(epic, onStatus = { model.setStatus(epic.id, it) }, onTasks = { model.openPane("tasks") }, onCopyLink = onCopyLink)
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

            RoomAvisos(warnings, snackbar, composerTop.value, barInset)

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

            if (iconSheet && home != null) {
                RoomIconHost(home, roomId, onDismiss = { iconSheet = false }, onNotice = { model.notify(it) })
            }

            if (showSwitcher) {
                RoomSwitcher(
                    current = roomId,
                    onDismiss = { showSwitcher = false },
                    onHome = { showSwitcher = false; onOpenHome() },
                    onOpen = { id -> showSwitcher = false; if (id != roomId) onOpenRoom(id, null) },
                )
            }

            val renaming = renameId
            val renamed = renaming?.let { state.epic(it) }
            if (renaming != null && canRenameAsked && renamed != null) {
                val from = remember(renaming) { renamed.title }
                key(renaming) {
                    RenameThreadDialog(
                        shown = from,
                        onSave = { draft -> renameId = null; model.rename(renaming, draft, from) },
                        onDismiss = { renameId = null },
                    )
                }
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
internal fun RoomBar(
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
internal fun BackButton(waiting: Int, description: String, onClick: () -> Unit) {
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
 * The title (room-shell.phone-header, web RoomHeader `data-phone-title`): it fills the bar between ← and the
 * buttons (gap 8, padding 6/4); a tap on it does nothing (deco.chat msg 3135: no threads drawer). The room's icon 36 (corner 11; a DM, the person's
 * round face; a group, two of its people's faces), also in a thread; then line 1, 15/20 (500): in a room's thread
 * [crumb] the room's name (gray, at most 96 wide) › the thread's title, else the title (with a pane open on a phone,
 * [paneTitle]); line 2, 12/16 gray: [subtitle] (with a pane open, the room's name).
 */
@Composable
internal fun RoomTitle(
    modifier: Modifier,
    /** room-shell.title-menu: a long press on the title opens the room's menu. */
    onLongPress: (() -> Unit)? = null,
    roomId: String,
    book: Book?,
    /** The room's icon version ([cx.deco.android.core.chat.RoomIcons]). */
    icon: Double?,
    me: String?,
    state: RoomState,
    roomTitle: String,
    thread: String,
    group: Boolean,
    crumb: Boolean,
    paneTitle: String?,
    subtitle: RoomShell.Subtitle,
    stacked: Boolean = false,
    crumbRoom: String = roomTitle,
    inboxChat: Boolean = false,
    wide: Boolean = false,
    /** A room's thread: its icon opens the room on its threads list (web RoomCrumbLink, decocms/chat#1522). */
    onRoomThreads: (() -> Unit)? = null,
) {
    val epic = state.epic(thread)
    // room-sidebar.draft-row: main has an unsent draft while a thread is open (web RoomBarTitle `mainDraft`).
    val mainDraft = (crumb || stacked) && thread != MAIN_THREAD && MAIN_THREAD in DraftMark.unsent(roomId, thread)
    val title = paneTitle ?: epic?.title ?: if (inboxChat) CHAT_NAME else roomTitle
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val haptics = LocalHapticFeedback.current
    val menuLabel = stringResource(R.string.room_title_menu)
    Row(
        modifier
            .then(
                if (onLongPress == null) Modifier else Modifier
                    .pointerInput(onLongPress) {
                        detectTapGestures(onLongPress = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongPress()
                        })
                    }
                    .semantics { onLongClick(menuLabel) { onLongPress(); true } },
            )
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
            // A group conversation: two of its people's faces.
            group -> GroupFaces(state, me)
            onRoomThreads != null -> {
                val name = stringResource(R.string.room_open_threads, roomTitle)
                // A 44 dp hit area around the bar's icon (web: 36 px, a 44 px hit area).
                Box(
                    Modifier
                        .sizeIn(minWidth = 44.dp, minHeight = 44.dp)
                        .clickable(role = Role.Button, onClick = onRoomThreads)
                        .semantics { contentDescription = name }
                        .testTag(A11y.Room.ROOM_THREADS_LINK),
                    contentAlignment = Alignment.Center,
                ) {
                    RoomIcon(roomId, roomTitle, icon, book?.tint, size = AvatarSize.bar, corner = RoomLayout.barIconCorner)
                }
            }
            else -> RoomIcon(roomId, roomTitle, icon, book?.tint, size = AvatarSize.bar, corner = RoomLayout.barIconCorner)
        }
        if (stacked) {
            ThreadCrumb(crumbRoom, title, subtitle as? RoomShell.Subtitle.Thread, Modifier.weight(1f), mainDraft)
            return@Row
        }
        Column(Modifier.weight(1f, fill = false)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (crumb) {
                    Text(
                        roomTitle,
                        style = barTitle(),
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = ROOM_CRUMB_MAX).testTag(A11y.Room.CRUMB),
                    )
                    if (mainDraft) DraftMark.MainPencil(Modifier.testTag(A11y.Room.MAIN_DRAFT))
                    Icon(
                        painterResource(R.drawable.ic_files_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(CRUMB_CHEVRON),
                        tint = muted.copy(alpha = SUBTLE_ALPHA),
                    )
                }
                Text(title, style = barTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            if (paneTitle != null) {
                Text(roomTitle, style = barSubtitle(), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag(A11y.Room.PRESENCE))
            } else if (inboxChat) {
                InboxChatSubtitle(wide)
            } else {
                SubtitleText(subtitle)
            }
        }
    }
}

/**
 * inbox.chat-room: the line under "chat" in your Inbox (web RoomHeader soloMain): on a phone "(lock) Seu Inbox · resumo
 * só seu"; wide, "Seu Inbox · avisos, novidades e resumo · (lock) resumo só seu".
 */
@Composable
private fun InboxChatSubtitle(wide: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.testTag(A11y.Room.INBOX_CHAT_SUBTITLE), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (wide) {
            Text(stringResource(R.string.inbox_chat_subtitle_wide), Modifier.weight(1f, fill = false), style = barSubtitle(), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("·", style = barSubtitle(), color = muted)
        }
        Icon(painterResource(R.drawable.ic_room_lock), null, Modifier.size(12.dp), tint = muted)
        Text(
            stringResource(if (wide) R.string.inbox_chat_private else R.string.inbox_chat_subtitle),
            style = barSubtitle(), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A room's thread on a phone (web RoomHeader `data-phone-crumb`, decocms/chat #1452), full width: line 1, 12/16 medium
 * gray: the room's name ("chat" in your Inbox) › the thread's progress (regular); line 2, 15/20 (500): the thread's
 * title.
 */
@Composable
private fun ThreadCrumb(room: String, title: String, progress: RoomShell.Subtitle.Thread?, modifier: Modifier, mainDraft: Boolean = false) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.testTag(A11y.Room.THREAD_CRUMB)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(
                room,
                style = barSubtitle().copy(fontWeight = FontWeight.Medium),
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).testTag(A11y.Room.CRUMB),
            )
            if (mainDraft) DraftMark.MainPencil(Modifier.testTag(A11y.Room.MAIN_DRAFT))
            if (progress != null) {
                Icon(
                    painterResource(R.drawable.ic_files_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(CRUMB_CHEVRON_SMALL),
                    tint = muted.copy(alpha = SUBTLE_ALPHA),
                )
                Text(
                    stringResource(R.string.thread_tasks_progress, progress.done, progress.total),
                    style = barSubtitle(),
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).testTag(A11y.Room.PRESENCE),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = barTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
    }
}

private val CRUMB_CHEVRON_SMALL = 12.dp

/** The room's name before a thread's title: `max-w-24` (96), and the › 14 after it in the subtle gray. */
private val ROOM_CRUMB_MAX = 96.dp
private val CRUMB_CHEVRON = 14.dp
/** The web's `text-subtle-foreground` (#a4a3a1 over #676664's muted): the muted gray, lighter. */
private const val SUBTLE_ALPHA = 0.6f

/** A group conversation's two faces in the 36 of the room's icon, the second over the first's corner. */
@Composable
private fun GroupFaces(state: RoomState, me: String?) {
    val people = state.members.filter { it != me }.take(2)
    Box(Modifier.size(AvatarSize.bar)) {
        people.getOrNull(0)?.let { Avatar(it, state.displayName(it), Modifier.align(Alignment.TopStart), size = AvatarSize.sm, photoVersion = state.avatars[it]) }
        people.getOrNull(1)?.let {
            Avatar(
                it, state.displayName(it),
                Modifier.align(Alignment.BottomEnd).border(Dp.Hairline * 2, MaterialTheme.colorScheme.background, CircleShape),
                size = AvatarSize.sm,
                photoVersion = state.avatars[it],
            )
        }
    }
}

@Composable
private fun SubtitleText(subtitle: RoomShell.Subtitle) {
    val text = when (subtitle) {
        RoomShell.Subtitle.DmOnline -> stringResource(R.string.room_presence_dm_online)
        is RoomShell.Subtitle.Online -> listOfNotNull(
            stringResource(R.string.room_presence_online, subtitle.online),
            subtitle.agents.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.room_presence_agents, it, it) },
        ).joinToString(" · ")
        is RoomShell.Subtitle.Agents -> pluralStringResource(R.plurals.room_presence_agents_working, subtitle.count, subtitle.count)
        is RoomShell.Subtitle.Names -> subtitle.names.joinToString(", ").let { names ->
            if (subtitle.more > 0) stringResource(R.string.room_presence_names_more, names, subtitle.more) else names
        }
        is RoomShell.Subtitle.Thread -> stringResource(R.string.thread_tasks_progress, subtitle.done, subtitle.total)
        RoomShell.Subtitle.None -> return
    }
    Text(
        text,
        style = barSubtitle(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag(A11y.Room.PRESENCE),
    )
}

/** The top bar's title: 15/20, weight 500 (the web's `text-base leading-5 font-semibold`, 500 there). */
@Composable
private fun barTitle() = MaterialTheme.typography.titleSmall.copy(lineHeight = 20.sp, fontWeight = FontWeight.Medium)

/** Under it: 12/16, gray. */
@Composable
private fun barSubtitle() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal)

/**
 * room-shell.top-bar: the [PaneSlot.Bar] panes as buttons (on a phone the web's Doc, Equipe and search, 40 round, the
 * open one on the accent; icon + name when there's room) and ⋮. The open pane's button closes it.
 *
 * ⋮ as the web's phone menu (RoomHeader `data-phone-more-menu`): on a phone ([sections]) in a thread "Status" first,
 * the four states inline; in a thread "Copiar link da thread", "Renomear thread" and "Deletar thread" (red), under
 * "Thread" on a phone; then "Iniciar chamada" (under "Chamada" on a phone) ("Ligar para <nome>" in a DM) while no call is on; then
 * Arquivos, Apps and Lembretes. After them what only this app keeps in ⋮: the bar panes that did not fit, the other
 * panes (Agents, Tarefas, Fixados, Decisões) and "Trocar de sala".
 */
@Composable
private fun BarButtons(
    panes: List<RoomPane>,
    open: RoomPane?,
    state: RoomState,
    thread: String,
    labels: Boolean,
    isDm: Boolean = false,
    sections: Boolean = false,
    epic: Epic? = null,
    onStatus: (String) -> Unit = {},
    onPane: (String) -> Unit,
    onSwitchRoom: () -> Unit,
    renamable: Boolean = false,
    killable: Boolean = false,
    onCopyLink: (() -> Unit)? = null,
    onRename: () -> Unit = {},
    onKill: () -> Unit = {},
    onCallPlain: (() -> Unit)? = null,
    fit: Int = Int.MAX_VALUE,
    /** The open thread's read item, "Marcar como não lida" ([MoreItems]); null = none. */
    onMarkUnread: (() -> Unit)? = null,
) {
    // A phone starts a call from ⋮ (the web's "Iniciar chamada"); a call going on keeps its green button with its count.
    val call = panes.firstOrNull { it.id == CallPane.id }
    val callInMenu = call != null && !labels && call.badge(state, thread) == null
    // RoomShell.barIcons: on a narrow bar the panes past [fit] go into ⋮, so the title stays readable.
    val bar = panes.filter { it.slot == PaneSlot.Bar && !(callInMenu && it == call) }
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
            // room-shell.phone-layout: 40, round, a 20 icon; the open pane's on the accent (`aria-pressed:bg-accent`).
            IconButton(
                onClick = { onPane(pane.id) },
                modifier = Modifier.size(RoomLayout.barControl)
                    .then(if (active) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier)
                    .semantics { selected = active }
                    .testTag(A11y.Pane.open(pane.id)),
            ) {
                Icon(painterResource(pane.icon), contentDescription = name, tint = tint, modifier = Modifier.size(IconSize.md))
            }
        }
    }
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { menu = true },
            modifier = Modifier.size(RoomLayout.barControl)
                .then(if (menu) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier)
                .testTag(A11y.Pane.MORE),
        ) {
            Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.room_more), modifier = Modifier.size(IconSize.md))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            MoreItems(
                close = { menu = false },
                open = open,
                state = state,
                thread = thread,
                isDm = isDm,
                call = call.takeIf { callInMenu },
                webMenu = MENU_PANES.mapNotNull { id -> panes.firstOrNull { it.id == id && it.slot == PaneSlot.More } },
                rest = folded + panes.filter { it.slot == PaneSlot.More && it.id !in MENU_PANES },
                onPane = onPane,
                onSwitchRoom = onSwitchRoom,
                renamable = renamable,
                killable = killable,
                onCopyLink = onCopyLink,
                onRename = onRename,
                onKill = onKill,
                onCallPlain = onCallPlain.takeIf { callInMenu },
                onMarkUnread = onMarkUnread,
                sections = sections,
                epic = epic,
                onStatus = onStatus,
            )
        }
    }
}

/**
 * The items of ⋮ outside a room's thread on a phone (web RoomHeader `phoneMoreItems`): the open thread's own items ("Copiar
 * link da thread", "Renomear thread", "Deletar thread" in red); then [call] ("Iniciar chamada"); then [webMenu]; then
 * what only this app keeps: [rest] and "Trocar de sala".
 */
@Composable
private fun MoreItems(
    close: () -> Unit,
    open: RoomPane?,
    state: RoomState,
    thread: String,
    isDm: Boolean,
    call: RoomPane?,
    webMenu: List<RoomPane>,
    rest: List<RoomPane>,
    onPane: (String) -> Unit,
    onSwitchRoom: () -> Unit,
    renamable: Boolean,
    killable: Boolean,
    onCopyLink: (() -> Unit)?,
    onRename: () -> Unit,
    onKill: () -> Unit,
    onCallPlain: (() -> Unit)?,
    sections: Boolean = false,
    epic: Epic? = null,
    onStatus: (String) -> Unit = {},
    onMarkUnread: (() -> Unit)? = null,
) {
    @Composable
    fun PaneItem(pane: RoomPane, label: String, tint: Color? = null) {
        val current = pane == open
        DropdownMenuItem(
            text = { Text(label) },
            leadingIcon = { Icon(painterResource(pane.icon), contentDescription = null, tint = tint ?: LocalContentColor.current) },
            onClick = { close(); onPane(pane.id) },
            modifier = Modifier
                .then(if (current) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                .semantics { selected = current }
                .testTag(A11y.Pane.open(pane.id)),
        )
    }
    // On a phone, the sections of a room's thread's ⋮ (web `phoneMoreItems`, df22340d msgs 5130, 5173): "Status" on
    // top, then "Thread", then "Chamada", each with its muted name.
    if (sections && epic != null) StatusSection(epic, close, onStatus)
    var section = false
    // The open thread's own items (room-shell.rename-thread, room-sidebar.kill-thread).
    if (onCopyLink != null) {
        if (sections) MenuSectionLabel(stringResource(R.string.menu_section_thread))
        DropdownMenuItem(
            text = { Text(stringResource(R.string.thread_copy_link)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_room_link), contentDescription = null) },
            onClick = { close(); onCopyLink() },
            modifier = Modifier.testTag(A11y.Room.COPY_THREAD_LINK),
        )
        if (renamable) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.thread_rename)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_chat_edit), contentDescription = null) },
                onClick = { close(); onRename() },
                modifier = Modifier.testTag(A11y.Room.RENAME_THREAD),
            )
        }
        // The open thread's one read item: open, it is read (deco.chat thread 04b8d09e msg 6266).
        if (onMarkUnread != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.thread_mark_unread)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_mail), contentDescription = null) },
                onClick = { close(); onMarkUnread() },
                modifier = Modifier.testTag(A11y.Room.THREAD_READ_MENU),
            )
        }
        if (renamable) {
            if (killable) {
                val danger = MaterialTheme.colorScheme.error
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.thread_kill)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_chat_delete), contentDescription = null) },
                    onClick = { close(); onKill() },
                    colors = MenuDefaults.itemColors(textColor = danger, leadingIconColor = danger),
                    modifier = Modifier.testTag(A11y.Room.KILL_THREAD),
                )
            }
        }
        section = true
    }
    if (call != null) {
        if (section) HorizontalDivider()
        if (sections) MenuSectionLabel(stringResource(R.string.thread_bar_call))
        PaneItem(call, listOfNotNull(call.barLabel(state, isDm), call.badge(state, thread)).joinToString(" "), call.barTint(state))
        if (onCallPlain != null) CallPlainItem(close, onCallPlain)
        section = true
    }
    if (webMenu.isNotEmpty()) {
        if (section) HorizontalDivider()
        webMenu.forEach { PaneItem(it, stringResource(it.title)) }
        section = true
    }
    // What only this app keeps in ⋮.
    if (section) HorizontalDivider()
    rest.forEach { pane ->
        PaneItem(pane, listOfNotNull(pane.barLabel(state, isDm), pane.badge(state, thread)).joinToString(" "), pane.barTint(state))
    }
    // navigation.room-switcher: another room or DM without going through the home.
    DropdownMenuItem(
        text = { Text(stringResource(R.string.nav_switch_room)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_nav_swap), contentDescription = null) },
        onClick = { close(); onSwitchRoom() },
        modifier = Modifier.testTag(A11y.Nav.SWITCHER_OPEN),
    )
}

/**
 * room-shell.phone-thread-bar: the room's bar at the foot of a phone (web RoomHeader `data-phone-thread-bar`, decocms/chat
 * #1584 and its follow-up), the same bar as the home's tabs ([PhoneBar]), in a room's main chat and its threads: exactly
 * five items, each a direct action, no menu (deco.chat df22340d msgs 3268, 3328, 5130, 5160): Doc · Threads · Chat · Apps
 * · Arquivos. Doc, Apps and Arquivos open their pane and become the open item (a tap again goes back to the chat).
 * Threads (the home's Threads icon) opens the room's threads ([threadsOpen] while they show; in your Inbox it goes back
 * to the Inbox's list). Chat (`message-dots-square`) is in the middle: open while the conversation shows, a tap goes back
 * to it. A pane the room does not offer shows disabled, so the bar keeps its five. The link, the call, Equipe and the
 * rest are in the top bar's ⋮ ([ThreadMenu]).
 */
@Composable
private fun ThreadBar(
    panes: List<RoomPane>,
    open: RoomPane?,
    onPane: (String) -> Unit,
    onChat: () -> Unit,
    threadsOpen: Boolean,
    onThreads: () -> Unit,
) {
    val doc = panes.firstOrNull { it.id == DocPane.id }
    val barName = stringResource(R.string.thread_bar)
    PhoneBar(Modifier.semantics { contentDescription = barName }.testTag(A11y.Room.THREAD_BAR)) {
        val docOpen = doc != null && open == doc && !threadsOpen
        PhoneBarItem(
            label = stringResource(DocPane.title),
            open = docOpen,
            onClick = { doc?.let { onPane(it.id) } },
            enabled = doc != null,
            modifier = Modifier.testTag(A11y.Room.threadBarItem("doc")),
        ) { Icon(if (docOpen) PhoneTabIcons.docFilled else PhoneTabIcons.doc, contentDescription = null) }
        PhoneBarItem(
            label = stringResource(R.string.room_threads),
            open = threadsOpen,
            onClick = onThreads,
            modifier = Modifier.testTag(A11y.Room.threadBarItem("threads")),
        ) { Icon(if (threadsOpen) PhoneTabIcons.layersFilled else PhoneTabIcons.layers, contentDescription = null) }
        val chatOpen = open == null && !threadsOpen
        PhoneBarItem(
            label = stringResource(R.string.thread_bar_chat),
            open = chatOpen,
            onClick = { if (open != null || threadsOpen) onChat() },
            modifier = Modifier.testTag(A11y.Room.threadBarItem("chat")),
        ) { Icon(if (chatOpen) PhoneTabIcons.chatFilled else PhoneTabIcons.chat, contentDescription = null) }
        // Apps and Arquivos (web FOOT_PANES), each its pane's name and icon.
        FOOT_PANES.forEach { id ->
            val pane = panes.firstOrNull { it.id == id }
            val paneOpen = pane != null && open == pane && !threadsOpen
            PhoneBarItem(
                label = stringResource(pane?.title ?: if (id == "apps") R.string.pane_apps else R.string.pane_files),
                open = paneOpen,
                onClick = { pane?.let { onPane(it.id) } },
                enabled = pane != null,
                modifier = Modifier.testTag(A11y.Room.threadBarItem(id)),
            ) {
                pane?.let { Icon(painterResource(it.icon), contentDescription = null, modifier = Modifier.size(PhoneBarIcon)) }
            }
        }
    }
}

/** The 24 of [PhoneBar]'s icons, for the items drawn from a drawable. */
private val PhoneBarIcon = 24.dp

/**
 * ⋮'s "Status" section on a phone (web RoomHeader `data-phone-more-section="status"`, decocms/chat#1586; df22340d msgs
 * 3651, 5173): the thread's four states (A fazer, Fazendo, Em revisão, Feito), the current one checked (web
 * `EpicStatusChoices`); a tap sets it and closes ⋮. A divider under it.
 */
@Composable
private fun StatusSection(epic: Epic, close: () -> Unit, onStatus: (String) -> Unit) {
    MenuSectionLabel(stringResource(R.string.thread_status))
    ThreadStatus.all.forEach { status ->
        val current = status == epic.displayStatus
        DropdownMenuItem(
            text = { Text(stringResource(ThreadStatus.label(status)), fontWeight = if (current) FontWeight.SemiBold else null) },
            leadingIcon = { Icon(painterResource(ThreadStatus.icon(status)), contentDescription = null, tint = ThreadStatus.color(status)) },
            trailingIcon = if (current) {
                { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
            } else null,
            onClick = { close(); if (!current) onStatus(status) },
            modifier = Modifier.heightIn(min = ControlSize.menuItem)
                .semantics { selected = current }
                .testTag(A11y.Room.statusChoice(status)),
        )
    }
    HorizontalDivider()
}

/**
 * A section's name in ⋮ (web RoomHeader `sectionLabel`, a `DropdownMenuLabel` in `text-xs text-muted-foreground`).
 */
@Composable
private fun MenuSectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
    )
}

/**
 * The top bar's buttons over [ThreadBar] (web RoomHeader `phoneMoreItems`, decocms/chat #1584; deco.chat df22340d msgs
 * 5130, 5160): Busca (opens the room's search) and ⋮. ⋮ in sections, each with its muted name, a divider between them:
 * "Status" in a thread, the four states inline with the current one checked (df22340d msg 5173); "Thread" ("Sala" in the
 * main chat): "Copiar link da thread" ("Copiar link da sala"), "Renomear thread" and "Deletar thread" (red) for who may; "Chamada": "Iniciar chamada" and "Call sem gravar" (a
 * room whose calls are recorded), while the room can call; then the panes not in the foot bar (Equipe, Lembretes), then
 * what only this app keeps (the other panes, "Trocar de sala"). Each row at least 44 tall (msg 3266).
 */
@Composable
private fun ThreadMenu(
    panes: List<RoomPane>,
    open: RoomPane?,
    state: RoomState,
    thread: String,
    isDm: Boolean,
    onPane: (String) -> Unit,
    onSwitchRoom: () -> Unit,
    roomLink: Boolean,
    onCopyLink: (() -> Unit)?,
    epic: Epic?,
    onStatus: (String) -> Unit,
    renamable: Boolean,
    killable: Boolean,
    onRename: () -> Unit,
    onKill: () -> Unit,
    onCallPlain: (() -> Unit)? = null,
    /** The open thread's read item (web ThreadMenu `onread`): open, it is read, so "Marcar como não lida"; null = none. */
    onMarkUnread: (() -> Unit)? = null,
) {
    val search = panes.firstOrNull { it.id == RoomSearchPane.id }
    if (search != null) {
        val active = open == search
        IconButton(
            onClick = { onPane(search.id) },
            modifier = Modifier.size(RoomLayout.barControl)
                .then(if (active) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier)
                .semantics { selected = active }
                .testTag(A11y.Pane.open(search.id)),
        ) {
            Icon(
                if (active) PhoneTabIcons.searchFilled else PhoneTabIcons.search,
                contentDescription = stringResource(R.string.thread_bar_search),
                modifier = Modifier.size(IconSize.md),
            )
        }
    }
    val call = panes.firstOrNull { it.id == CallPane.id }
    val listed = MENU_THREAD_PANES.mapNotNull { id -> panes.firstOrNull { it.id == id } }
    val rest = panes.filter {
        it.id !in THREAD_BAR_PANES && it !in listed && it != search && it != call &&
            it.id != cx.deco.android.features.home.InboxAgentsPane.id
    }
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { menu = true },
            modifier = Modifier.size(RoomLayout.barControl)
                .then(if (menu) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier)
                .testTag(A11y.Pane.MORE),
        ) {
            Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.room_more), modifier = Modifier.size(IconSize.md))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val row = Modifier.heightIn(min = ControlSize.menuItem)
            @Composable
            fun PaneItem(pane: RoomPane, label: String, tint: Color? = null) {
                val current = pane == open
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(painterResource(pane.icon), contentDescription = null, tint = tint ?: LocalContentColor.current) },
                    onClick = { menu = false; onPane(pane.id) },
                    modifier = row
                        .then(if (current) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                        .semantics { selected = current }
                        .testTag(A11y.Pane.open(pane.id)),
                )
            }
            // "Status" first, in a thread: the four states inline (web EpicStatusChoices; df22340d msg 5173).
            if (epic != null) StatusSection(epic, close = { menu = false }, onStatus = onStatus)
            // "Thread" ("Sala" in the main chat): the open thread's own items.
            MenuSectionLabel(stringResource(if (roomLink) R.string.menu_section_room else R.string.menu_section_thread))
            DropdownMenuItem(
                text = { Text(stringResource(if (roomLink) R.string.room_copy_link else R.string.thread_copy_link)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_room_link), contentDescription = null) },
                onClick = { menu = false; onCopyLink?.invoke() },
                enabled = onCopyLink != null,
                modifier = row.testTag(A11y.Room.COPY_THREAD_LINK),
            )
            if (renamable) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.thread_rename)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_chat_edit), contentDescription = null) },
                    onClick = { menu = false; onRename() },
                    modifier = row.testTag(A11y.Room.RENAME_THREAD),
                )
            }
            if (onMarkUnread != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.thread_mark_unread)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_mail), contentDescription = null) },
                    onClick = { menu = false; onMarkUnread() },
                    modifier = row.testTag(A11y.Room.THREAD_READ_MENU),
                )
            }
            if (renamable) {
                if (killable) {
                    val danger = MaterialTheme.colorScheme.error
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.thread_kill)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_chat_delete), contentDescription = null) },
                        onClick = { menu = false; onKill() },
                        colors = MenuDefaults.itemColors(textColor = danger, leadingIconColor = danger),
                        modifier = row.testTag(A11y.Room.KILL_THREAD),
                    )
                }
            }
            // "Chamada": while the room can call.
            if (call != null) {
                HorizontalDivider()
                MenuSectionLabel(stringResource(R.string.thread_bar_call))
                PaneItem(call, listOfNotNull(call.barLabel(state, isDm), call.badge(state, thread)).joinToString(" "), call.barTint(state))
                if (onCallPlain != null) CallPlainItem({ menu = false }, onCallPlain, row)
            }
            // The panes that are not in the foot bar (Equipe, Lembretes).
            if (listed.isNotEmpty()) {
                HorizontalDivider()
                listed.forEach { PaneItem(it, stringResource(it.title)) }
            }
            // What only this app keeps in ⋮.
            HorizontalDivider()
            rest.forEach { pane ->
                PaneItem(pane, listOfNotNull(pane.barLabel(state, isDm), pane.badge(state, thread)).joinToString(" "), pane.barTint(state))
            }
            // navigation.room-switcher: another room or DM without going through the home.
            DropdownMenuItem(
                text = { Text(stringResource(R.string.nav_switch_room)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_nav_swap), contentDescription = null) },
                onClick = { menu = false; onSwitchRoom() },
                modifier = row.testTag(A11y.Nav.SWITCHER_OPEN),
            )
        }
    }
}

/** ⋮'s "Call sem gravar" (web `data-phone-more-item="call-plain"`): the room's call without the recorder. */
@Composable
private fun CallPlainItem(close: () -> Unit, onCallPlain: () -> Unit, modifier: Modifier = Modifier) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.call_start_plain)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_call_cam_off), contentDescription = null) },
        onClick = { close(); onCallPlain() },
        modifier = modifier.testTag(A11y.Call.START_PLAIN),
    )
}

/** The panes the foot bar opens after Chat (web RoomHeader `FOOT_PANES` without Equipe, df22340d msg 5160). */
private val FOOT_PANES = listOf("apps", "files")

/** The panes the foot bar opens itself (Doc, Apps, Arquivos): not repeated in ⋮. */
private val THREAD_BAR_PANES = listOf("doc") + FOOT_PANES

/** ⋮'s panes section over the foot bar: the panes not in the bar, Equipe then Lembretes (web `MENU_ORDER`). */
private val MENU_THREAD_PANES = listOf("people", "reminders")

/** The web phone ⋮'s panes, in its order (panelViews.ts `phoneMenuPanes` without the bar's Doc and Equipe). */
private val MENU_PANES = listOf("files", "apps", "reminders")

/**
 * room-sidebar.status: the thread's status pill (its menu changes it), first; 🔗 the thread's link; its
 * tasks ("d/n tarefas" opens Tarefas) and "Marcar feito".
 */
@Composable
private fun StatusBar(epic: Epic, onStatus: (String) -> Unit, onTasks: () -> Unit, onCopyLink: (() -> Unit)? = null) {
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
        // room-sidebar.thread-copy-link (decocms/chat #1464): 🔗 right after the status copies the thread's link, in the
        // room and in your Inbox (iOS `room.threadLink`).
        if (onCopyLink != null) {
            val label = stringResource(R.string.thread_copy_link)
            IconButton(onClick = onCopyLink, modifier = Modifier.size(32.dp).testTag(A11y.Room.THREAD_LINK)) {
                Icon(painterResource(R.drawable.ic_room_link), contentDescription = label, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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

/**
 * The room's avisos (ds-aviso), over the conversation at the bottom centre: the snackbar 16 above the composer (above
 * the ThreadBar when a pane covers the chat), and the connection chip 8 above it while no snackbar is on screen. One
 * at a time: a snackbar takes the chip's place and the chip comes back in its state when it goes.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.RoomAvisos(
    warnings: WarningHost,
    snackbar: SnackbarHostState,
    composerTop: Float?,
    barInset: androidx.compose.ui.unit.Dp,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    var bottom by remember { mutableStateOf<Float?>(null) }
    val lift = with(density) {
        val b = bottom
        if (composerTop != null && b != null) (b - composerTop).coerceAtLeast(0f).toDp() else barInset
    }
    val chip by warnings.chip.collectAsStateWithLifecycle()
    LaunchedEffect(chip) {
        if (chip == ConnectionChip.Connected) {
            delay(Warnings.CONNECTED_MS)
            warnings.connectedEnded()
        }
    }
    Box(
        Modifier.matchParentSize().onGloballyPositioned { bottom = it.positionInWindow().y + it.size.height },
    ) {
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter)
                .padding(start = Spacing.lg, end = Spacing.lg, bottom = lift + cx.deco.android.designsystem.Aviso.SNACKBAR_LIFT)
                .testTag(A11y.Room.NOTICE),
        ) { data ->
            cx.deco.android.designsystem.DecoSnackbar(
                text = data.visuals.message,
                action = data.visuals.actionLabel,
                onAction = data::performAction,
                onClose = data::dismiss,
            )
        }
        val reduced = cx.deco.android.designsystem.rememberReducedMotion()
        var last by remember { mutableStateOf(chip) }
        if (chip != null) last = chip
        val ms = if (reduced) cx.deco.android.designsystem.Motion.REDUCED else cx.deco.android.designsystem.Aviso.CHIP_MS
        androidx.compose.animation.AnimatedVisibility(
            visible = chip != null && snackbar.currentSnackbarData == null,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = lift + cx.deco.android.designsystem.Aviso.CHIP_LIFT),
            enter = if (reduced) {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(ms))
            } else {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(ms)) +
                    androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(ms), initialScale = 0.95f) +
                    androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(ms)) { with(density) { 8.dp.roundToPx() } }
            },
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(ms)),
        ) {
            val shown = last ?: return@AnimatedVisibility
            cx.deco.android.designsystem.StatusChip(
                cx.deco.android.designsystem.StatusChipLook(
                    text = stringResource(shown.text),
                    offline = shown != ConnectionChip.Connected,
                    pulse = shown == ConnectionChip.Reconnecting,
                ),
                modifier = Modifier.testTag(A11y.Room.CONNECTION),
                onRetry = warnings.reconnect?.takeIf { shown == ConnectionChip.Offline },
                reducedMotion = reduced,
            )
        }
    }
}
