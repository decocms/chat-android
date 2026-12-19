package cx.deco.android.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.core.ui.RailLayout
import cx.deco.android.designsystem.Motion
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.PhoneTab
import cx.deco.android.features.home.PhoneTabStore
import cx.deco.android.features.home.PhoneTabsBar
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.features.home.inboxItems
import cx.deco.android.features.home.RailColumn
import cx.deco.android.features.home.ShellHome
import cx.deco.android.features.home.dmsUnread
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * navigation.rail on the phone (Discord's layout; spec in thread a890039d): the rail beside the
 * main area. Nothing selected: the Inbox ([HOME]). A room on a phone fills the screen (thread
 * c3eb34b6): its ← (with what waits on you) goes back to the Inbox and the rail, and a drag from
 * the left edge shows the rail over it. From [ShellNav.COMPACT_DP] the main conversation keeps the
 * rail in sight, and a thread or a pane fills the screen as on a phone. Wide screens
 * ([ShellNav.WIDE_DP]) keep the rail beside everything.
 *
 * Each room keeps its ViewModels in [ShellModel.stores] and its saved UI state under its id, so
 * coming back to a room on the rail finds its thread, scroll and pane as they were.
 */
@Composable
fun RailShell(
    shellModel: ShellModel,
    homeModel: HomeModel,
    /** [railBeside]: the main conversation has the rail beside it (not on a phone: the room shows its own ← then). */
    room: @Composable (route: Room, railBeside: Boolean, onFocus: (thread: String, paneOpen: Boolean) -> Unit) -> Unit,
    onOpenRoom: (Room, ShellNav.From) -> Unit,
    onCompany: () -> Unit,
    onSearch: () -> Unit,
    onNewRoom: () -> Unit,
    onNewMessage: () -> Unit,
    onNewBroadcast: () -> Unit = {},
    onEdit: (Book) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenArchived: () -> Unit,
    onSignOut: () -> Unit,
    userCenter: @Composable () -> Unit,
) {
    val shell by shellModel.shell.collectAsStateWithLifecycle()
    val homeAsked by shellModel.homeAsked.collectAsStateWithLifecycle()
    val holder = rememberSaveableStateHolder()
    val current = shell.room
    // The room on screen says where it is; a report from a room that is leaving doesn't count.
    var focus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    // room-shell.thread-bar: the room on screen and its thread; in a thread of your Inbox the foot bar is the thread's.
    var focusThread by remember { mutableStateOf<Pair<String, String>?>(null) }
    val focused = focus?.takeIf { it.first == current?.roomId }?.second ?: false
    var peek by rememberSaveable { mutableStateOf(false) }
    val routes = remember { mutableMapOf<String, Room>() }
    current?.let { routes[it.roomId] = it }

    // The bar at the foot (Inbox · Threads · Salas · DMs, decocms/chat #1238, #1489, then you: Você, #1484): the home shows Threads or Salas, the last one
    // picked kept on this device. The cube or a `/?inbox` link ([ShellModel.homeAsked]) goes back to Threads.
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(PhoneTabStore.load(context)) }
    var asked by rememberSaveable { mutableLongStateOf(homeAsked) }
    LaunchedEffect(homeAsked) {
        if (homeAsked != asked) {
            asked = homeAsked
            tab = PhoneTab.Threads
        }
    }
    val inboxOpen = current != null && isSmartInboxId(current.roomId)
    val me by homeModel.me.collectAsStateWithLifecycle()
    val inbox by homeModel.inbox.collectAsStateWithLifecycle()
    val resolving by homeModel.resolving.collectAsStateWithLifecycle()
    val threadsCount = inboxItems(me.me, inbox, setOfNotNull(resolving?.id)).size
    val scope = rememberCoroutineScope()
    var openingInbox by remember { mutableStateOf(false) }
    val pickTab: (PhoneTab) -> Unit = { picked ->
        if (picked == PhoneTab.Inbox) {
            // Every open asks the server for your Inbox room (made on the first open), which also runs the day's review.
            if (!openingInbox) {
                openingInbox = true
                scope.launch {
                    try {
                        homeModel.openSmartInbox()?.let { onOpenRoom(Room(it), ShellNav.From.Rail) }
                    } finally {
                        openingInbox = false
                    }
                }
            }
        } else {
            tab = picked
            PhoneTabStore.save(context, picked)
            if (current != null) shellModel.close()
        }
    }

    // Wide (web's computer, AppShell): a conversation opened from the home's lists opens beside them (list-detail), the
    // sidebar kept; every room opened that way, so Back to an earlier one reopens it beside them too. One opened from
    // the rail or a link takes the whole width, as before.
    var besideHome by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // A room opened by itself (a link from outside, a notification, the rail) takes the whole width, even one opened
    // from the lists before.
    val alone by shellModel.alone.collectAsStateWithLifecycle()
    // Once per open: a rotation re-runs the effect, and the room may have been reopened from the lists since.
    var aloneSeen by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(alone) {
        alone?.let { (id, at) -> if (at > aloneSeen) { aloneSeen = at; besideHome = besideHome - id } }
    }
    // The sidebar's tabs beside a conversation switch the list and keep the conversation open (web SmartSidebar).
    val pickBeside: (PhoneTab) -> Unit = { picked ->
        if (picked == PhoneTab.Inbox) pickTab(picked) else {
            tab = picked
            PhoneTabStore.save(context, picked)
        }
    }

    // A room past the last few used closes: its ViewModels, its saved UI state and its route all go.
    SideEffect {
        shellModel.stores.trim(setOfNotNull(current?.roomId)).forEach { id ->
            holder.removeState(id)
            routes.remove(id)
        }
    }
    // Back on a room's main conversation: the room you came from, else the Inbox. The room's own
    // Back (a pane, a thread) is composed later, so it goes first.
    BackHandler(enabled = current != null) { shellModel.back() }
    // navigation.room-delete: the room you just deleted leaves the screen and Back's history.
    LaunchedEffect(homeModel) { homeModel.deleted.collect { shellModel.forget(it) } }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val widthDp = maxWidth.value.toInt()
        val railShown = ShellNav.railVisible(widthDp, current, focused)
        val railBeside = ShellNav.railBesideRoom(widthDp)
        // Wide (web's computer layout, AppNavigation + SmartSidebar): the rail's cube is the Inbox, its tiles the rooms and
        // its last tile you, so no bar at the foot; the home has the sidebar's tabs, Pra você | DMs, on top.
        val wide = !ShellNav.phoneBar(widthDp)
        LaunchedEffect(railShown) { if (railShown) peek = false }

        val rail: @Composable (Modifier) -> Unit = { modifier ->
            RailColumn(
                model = homeModel,
                selected = ShellNav.selected(shell),
                onHome = { peek = false; shellModel.home() },
                onOpenRoom = { id -> peek = false; besideHome = besideHome - id; onOpenRoom(Room(id), ShellNav.From.Rail) },
                onCompany = onCompany,
                onSearch = onSearch,
                onNewRoom = onNewRoom,
                onNewMessage = onNewMessage,
                onNewBroadcast = onNewBroadcast,
                onEdit = onEdit,
                onOpenSettings = onOpenSettings,
                onOpenArchived = onOpenArchived,
                onSignOut = onSignOut,
                modifier = modifier,
            )
        }

        Row(Modifier.fillMaxSize()) {
            AnimatedVisibility(visible = railShown, enter = Motion.sideIn, exit = Motion.sideOut, label = "rail") {
                rail(Modifier)
            }
            // The bar sits under the home and under your Inbox room (not under the keyboard: the composer rides it).
            @OptIn(ExperimentalLayoutApi::class)
            // On a phone a thread of your Inbox has the thread's bar (RoomScreen, as the web's AppShell `smartPhoneRoom`).
            val inboxMain = focusThread?.takeIf { it.first == current?.roomId }?.second.let { it == null || it == MAIN_THREAD } ||
                widthDp >= cx.deco.android.features.room.RoomShell.PANE_DP + cx.deco.android.features.room.RoomShell.MIN_CHAT_DP
            val barShown = !wide && (current == null || (inboxOpen && inboxMain)) && !WindowInsets.isImeVisible
            val homeBeside = ShellNav.homeBeside(widthDp, current, besideHome)
            val home: @Composable (beside: Boolean) -> Unit = { beside ->
                ShellHome(
                    model = homeModel,
                    tab = if (wide) PhoneTab.wide(tab) else tab,
                    wide = wide,
                    onPick = if (beside) pickBeside else pickTab,
                    onOpenInbox = { pickTab(PhoneTab.Inbox) },
                    // Pra você beside a conversation knows its thread (web InboxNav `selected`): no draft mark there, and
                    // "Marcar como feita" on it closes it.
                    selectedThread = if (beside) current?.let { room ->
                        val thread = focusThread?.takeIf { it.first == room.roomId }?.second ?: room.threadId ?: MAIN_THREAD
                        "${room.roomId}/$thread"
                    } else null,
                    onCloseSelected = { shellModel.close() },
                    onOpenRoom = { roomId, thread ->
                        besideHome = ShellNav.besideHome(besideHome, roomId, wide)
                        onOpenRoom(Room(roomId, thread), ShellNav.From.Inside)
                    },
                    onOpenThread = { roomId, thread, message ->
                        besideHome = ShellNav.besideHome(besideHome, roomId, wide)
                        onOpenRoom(Room(roomId, thread, message), ShellNav.From.Inside)
                    },
                    // navigation.search-paste-link: a pasted link opens where it says, as a deep link (DecoNavHost openLink).
                    onOpenLink = { target ->
                        besideHome = ShellNav.besideHome(besideHome, target.roomId, wide)
                        onOpenRoom(Room(target.roomId, target.thread, target.message, target.pane, target.file), ShellNav.From.Outside)
                    },
                    onEdit = onEdit,
                    onSearch = onSearch,
                    onCompany = onCompany,
                    onNewRoom = onNewRoom,
                    onNewMessage = onNewMessage,
                    onNewBroadcast = onNewBroadcast,
                    userCenter = userCenter,
                )
            }
            if (homeBeside) {
                Box(Modifier.width(ShellNav.HOME_BESIDE_DP.dp).fillMaxHeight().testTag(A11y.Rail.HOME_BESIDE)) { home(true) }
                VerticalDivider()
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .then(if (barShown) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)
                        .edgePull(enabled = !railShown && !peek) { peek = true },
                ) {
                    AnimatedContent(
                        targetState = current?.roomId,
                        transitionSpec = Motion.crossfade(),
                        contentKey = { it },
                        label = "shell",
                    ) { id ->
                        if (id == null) {
                            home(false)
                        } else {
                            val route = shell.room?.takeIf { it.roomId == id } ?: routes[id] ?: Room(id)
                            CompositionLocalProvider(LocalViewModelStoreOwner provides shellModel.stores.owner(id)) {
                                holder.SaveableStateProvider(id) {
                                    Box(Modifier.fillMaxSize().testTag(A11y.Rail.ROOM)) {
                                        room(route, railBeside) { thread, paneOpen ->
                                            focus = id to ShellNav.focused(thread, paneOpen)
                                            focusThread = id to thread
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (barShown) {
                    PhoneTabsBar(
                        current = if (inboxOpen) PhoneTab.Inbox else tab,
                        threads = threadsCount,
                        onPick = pickTab,
                        dms = dmsUnread(me.me),
                        me = me.me,
                        onProfile = onOpenSettings,
                    )
                }
            }
        }

        // Discord: in a channel (on a phone, any room), a drag from the left edge shows the servers over it.
        if (!railShown) {
            AnimatedVisibility(visible = peek, enter = fadeIn(Motion.fast()), exit = fadeOut(Motion.fast()), label = "scrim") {
                val close = stringResource(R.string.rail_hide)
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { peek = false }
                        .semantics { contentDescription = close }
                        .testTag(A11y.Rail.SCRIM),
                )
            }
            AnimatedVisibility(
                visible = peek,
                enter = slideInHorizontally(Motion.enter()) { -it },
                exit = slideOutHorizontally(Motion.exit()) { -it },
                label = "peek",
            ) {
                rail(Modifier.background(MaterialTheme.colorScheme.background).testTag(A11y.Rail.PEEK))
            }
            BackHandler(enabled = peek) { peek = false }
        }
        // "Excluir pasta" from the rail: "<Nome> excluída · Desfazer", over whatever is open.
        val folderNotice = remember { androidx.compose.material3.SnackbarHostState() }
        cx.deco.android.features.home.FolderDeletedNotice(homeModel, folderNotice)
        androidx.compose.material3.SnackbarHost(
            folderNotice,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 64.dp),
        )
    }
}

/**
 * A drag to the right that starts at the left edge (just past the system's own back-gesture zone)
 * shows the rail over a room that fills the screen. It only watches (the Initial pass) until the finger has clearly gone right, so
 * taps and vertical scrolls underneath are untouched; screen readers get the same as an action.
 */
private fun Modifier.edgePull(enabled: Boolean, onPull: () -> Unit): Modifier = if (!enabled) this else composed {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val gestures = WindowInsets.systemGestures.getLeft(density, direction)
    val edge = with(density) { RailLayout.edge.toPx() } + gestures
    val pull = with(density) { RailLayout.edgePull.toPx() }
    val show = stringResource(R.string.rail_show)
    this
        .semantics { customActions = listOf(CustomAccessibilityAction(show) { onPull(); true }) }
        .pointerInput(edge, pull) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.position.x > edge) return@awaitEachGesture
                var dx = 0f
                var dy = 0f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val d = change.positionChange()
                    dx += d.x
                    dy += d.y
                    if (abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) break
                    if (dx > pull && dx > abs(dy) * 2) {
                        change.consume()
                        onPull()
                        break
                    }
                }
            }
        }
        .testTag(A11y.Rail.EDGE)
}
