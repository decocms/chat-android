package cx.deco.android.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cx.deco.android.core.AppContainer
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.features.account.ProfileModel
import cx.deco.android.features.account.ProfileScreen
import cx.deco.android.features.account.SettingsModel
import cx.deco.android.features.account.SettingsScreen
import cx.deco.android.features.account.UserCenterBox
import cx.deco.android.features.account.UserCenterModel
import cx.deco.android.features.auth.RoomGate
import cx.deco.android.features.auth.RoomGateModel
import cx.deco.android.features.auth.LoginScreen
import cx.deco.android.features.chat.ChatNavigator
import cx.deco.android.features.chat.LocalChatNavigator
import cx.deco.android.features.home.ArchivedScreen
import cx.deco.android.features.home.CompanyRoomsScreen
import cx.deco.android.features.home.HomeScreen
import cx.deco.android.features.home.InboxItem
import cx.deco.android.features.home.InboxScreen
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.features.home.homeModel
import cx.deco.android.features.notifications.NotificationLinks
import cx.deco.android.deco
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavDestination.Companion.hasRoute
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.combine
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cx.deco.android.core.chat.Book
import cx.deco.android.features.home.BroadcastComposerSheet
import cx.deco.android.features.home.EditRoomSheet
import cx.deco.android.features.home.NewMessageSheet
import cx.deco.android.features.home.NewThreadLauncherSheet
import cx.deco.android.features.home.NewThreadTarget
import cx.deco.android.features.home.NewRoomSheet
import cx.deco.android.features.room.RoomScreen
import cx.deco.android.designsystem.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import cx.deco.android.core.chat.BroadcastAudience
import cx.deco.android.features.home.LocalRoomBroadcast

/**
 * Type-safe routes. iOS: the auth switch in DecoApp.swift plus HomeView's
 * NavigationStack (rooms are pushed; Settings and Profile are sheets there).
 */
@Serializable data object Login
@Serializable data object Home
/** "Esperando você" (inbox.global): what waits on you across rooms. */
@Serializable data object Inbox
/** A room, opened on [threadId] (null = main), scrolled to [messageId] when set. */
@Serializable data class Room(
    val roomId: String,
    val threadId: String? = null,
    val messageId: Long? = null,
    /** A pane to open with the room (a link's `#doc`, `#f…`, `#app:…`). */
    val pane: String? = null,
    /** A file to show (a link's `#f<id>`). */
    val fileId: String? = null,
    /** inbox.workspace: opened from an Inbox item, so what it is about opens beside the thread. */
    val workspace: Boolean = false,
    /** The room's threads list (web `?threads=1`, decocms/chat#1522): where a room opened by itself lands. */
    val threads: Boolean = false,
    /**
     * navigation.deep-links: when this room was asked for again while open (ShellNav). The screen is
     * reused, not stacked, so a new value tells it to follow this route's thread, message and pane.
     */
    val asked: Long = 0,
)
@Serializable data object Settings
/** navigation.rail: the full list of conversations (search, chips, reorder), from the rail's search. */
@Serializable data class Conversations(val search: Boolean = false)
/** Salas arquivadas (home.archived). */
@Serializable data object Archived
/** Salas da empresa (home.company-rooms). */
@Serializable data object Company
/** A person's card: an email or a handle; null = you. */
@Serializable data class Profile(val who: String? = null)
/** profile.agent-card: an agent's own card (/a/<id>, web AgentPage). */
@Serializable data class AgentPage(val id: String)

/**
 * The auth state picks the graph, as iOS's root switch does: signed in → Home,
 * anything else → Login. Signing out anywhere (Settings, a refused refresh)
 * lands on Login with the back stack cleared.
 *
 * Each destination is one feature's entry composable; it gets navigation as
 * callbacks and its data from [container] (or [cx.deco.android.core.LocalAppContainer]).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DecoNavHost(
    container: AppContainer,
    onSignIn: () -> Unit,
    /** navigation.deep-links: a link the app was opened with (MainActivity); [onLinkTaken] once it is handled. */
    link: StateFlow<String?> = MutableStateFlow(null),
    onLinkTaken: () -> Unit = {},
) {
    val auth = container.auth
    val state by auth.state.collectAsStateWithLifecycle()
    val modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }
    if (state == AuthModel.State.Restoring) {
        Box(modifier.background(MaterialTheme.colorScheme.background))
        return
    }
    val signedIn = state == AuthModel.State.SignedIn
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    // navigation.rail: the phone's shell (rail + Inbox + rooms) lives as long as the activity.
    val shell = viewModel { ShellModel() }
    val appContext = LocalContext.current
    LaunchedEffect(signedIn) {
        if (!signedIn) {
            shell.reset()
            // navigation.search-recent: the recent places keep titles, so they go on sign-out (web forgetPlaces).
            RecentPlaces.forgetAll(appContext)
        }
    }
    /** Every room opens in the shell, on Home: what was over it (Settings, a profile…) goes. */
    val open: (Room, ShellNav.From) -> Unit = { target, from ->
        if (nav.currentBackStackEntry?.destination?.hasRoute<Home>() != true) nav.popBackStack(Home, inclusive = false)
        // A room opened by itself (the rail, the home's lists, search, the switcher) opens on its threads list (web
        // services.ts `roomHome`, decocms/chat#1522; Gimenes, deco.chat msg 4096). A link from outside goes where it says.
        shell.open(if (from == ShellNav.From.Outside) target else ShellNav.roomHome(target, container.me.state.value.me), from)
    }

    LaunchedEffect(signedIn) {
        val target: Any = if (signedIn) Home else Login
        val onLogin = nav.currentBackStackEntry?.destination?.route?.endsWith("Login") == true
        if (signedIn == onLogin) {
            nav.navigate(target) { popUpTo(nav.graph.findStartDestination().id) { inclusive = true } }
        }
    }

    val openRoom: (String, String?) -> Unit = { roomId, threadId -> open(Room(roomId, threadId), ShellNav.From.Inside) }
    val openItem: (InboxItem) -> Unit = { item ->
        // A wait opens its thread by the one open rule (web home/model.ts `waitTarget`, decocms/chat#1502): at what you last
        // read, under the line, else the end; never at the message that asks (Gimenes, deco.chat df22340d msg 3748).
        open(Room(item.bookId, item.thread.takeIf { it != MAIN_THREAD }, workspace = true), ShellNav.From.Inside)
    }

    /** A link to a room opens where it says (thread, message, pane, file): from outside the app or pasted in the search. */
    val openLink: (AppLink.Room) -> Unit = { target ->
        // apps.default-args: the app of a `#app:` link (app_open) opens in Apps with its args once the room is there.
        target.app?.let { cx.deco.android.features.apps.AppArgs.route("#$it") }?.let { r ->
            r.tool?.let { tool -> cx.deco.android.features.apps.AppLaunch.request(target.roomId, r.connection, tool, tool, r.args) }
        }
        open(Room(target.roomId, target.thread, target.message, target.pane, target.file), ShellNav.From.Outside)
    }

    // navigation.deep-links: a link opens its screen once you are signed in (signed out, it waits for the sign-in).
    val pending by link.collectAsStateWithLifecycle()
    LaunchedEffect(pending, signedIn) {
        val url = pending ?: return@LaunchedEffect
        val target = AppLink.parse(url, container.api.origin.toString())
        if (target == null) {
            onLinkTaken()
            return@LaunchedEffect
        }
        if (!signedIn) return@LaunchedEffect
        nav.currentBackStackEntryFlow.first { it.destination.route?.endsWith("Login") != true }
        onLinkTaken()
        when (target) {
            is AppLink.Room -> openLink(target)
            is AppLink.Home -> {
                nav.popBackStack(Home, inclusive = false)
                // With nothing selected the shell shows the home on Threads (what waits on you).
                shell.home()
            }
            AppLink.Archived -> nav.navigate(Archived) { popUpTo(Home) { inclusive = false } }
            AppLink.Settings -> nav.navigate(Settings) { popUpTo(Home) { inclusive = false } }
            // A mention's link: the person's profile (the server reads a uid as well as a handle); an agent's opens its
            // person's. An agent the server does not show stays where you are.
            is AppLink.Person -> nav.navigate(Profile(target.who))
            // profile.agent-card: /a/<id> opens the agent's own card in a page (web AgentPage).
            is AppLink.Agent -> nav.navigate(AgentPage(target.id))
        }
    }

    // navigation.room-cache: a room you left or archived is no longer kept on the device.
    val books = container.me.state.collectAsStateWithLifecycle().value.me?.books
    LaunchedEffect(books) {
        val ids = books?.map { it.id } ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { container.rooms.keep(ids) }
    }

    // features/notifications: a notification's tap opens its room once signed in; the room
    // on screen doesn't ring (the chime) and loses its notification.
    val alerts = LocalContext.current.deco.alerts
    LaunchedEffect(signedIn) {
        if (!signedIn) return@LaunchedEffect
        NotificationLinks.pending.filterNotNull().collect { link ->
            NotificationLinks.pending.value = null
            val target = NotificationLinks.opening(link)
            open(Room(target.roomId, target.threadOrNull), ShellNav.From.Outside)
        }
    }
    LaunchedEffect(nav) {
        nav.currentBackStackEntryFlow.combine(shell.shell) { entry, s -> if (entry.destination.hasRoute<Home>()) s.room?.roomId else null }
            .collect { alerts.openRoom.value = it }
    }

    // testTagsAsResourceId: UiAutomator and adb can address views by their A11y tag,
    // the way XCUITest and AXe use accessibilityIdentifier on iOS.
    // call.persist / call.ring: the "Na call" strip above every screen and the ring's card over them.
    val openCall: (String) -> Unit = { roomId ->
        val here = nav.currentBackStackEntry?.destination?.hasRoute<Home>() == true && shell.shell.value.room?.roomId == roomId
        if (!here) open(Room(roomId, MAIN_THREAD), ShellNav.From.Inside)
    }
    cx.deco.android.features.call.CallChrome(onOpenRoom = openCall, enabled = signedIn) {
    // Screens push from the end and pop back to it (designsystem Motion), instead of the library's 700 ms fade.
    NavHost(
        navController = nav,
        startDestination = if (signedIn) Home else Login,
        modifier = modifier,
        enterTransition = { Motion.push },
        exitTransition = { Motion.pushOut },
        popEnterTransition = { Motion.popIn },
        popExitTransition = { Motion.pop },
    ) {
        composable<Login> {
            val sessionEnded by auth.sessionEnded.collectAsStateWithLifecycle()
            LoginScreen(state = state, onSignIn = onSignIn, sessionEnded = sessionEnded)
        }
        composable<Home> {
            val home = homeModel(container)
            val ready = home.me.collectAsStateWithLifecycle().value.me
            val onboarded by home.onboardingDone.collectAsStateWithLifecycle()
            var sheet by remember { mutableStateOf<ShellSheet?>(null) }
            val userCenter: @Composable () -> Unit = {
                UserCenterBox(
                    model = viewModel { UserCenterModel(container.api, container.me) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            val selected by shell.shell.collectAsStateWithLifecycle()
            if (ready != null && ready.books.isEmpty() && !onboarded && selected.room == null) {
                // onboarding.*: the first room is made on the full home, before there is a rail. A link to a room (an
                // invite) still opens it in the shell, so its gate can ask to join.
                HomeScreen(
                    model = home,
                    onOpenSettings = { nav.navigate(Settings) },
                    onOpenArchived = { nav.navigate(Archived) },
                    onOpenCompany = { nav.navigate(Company) },
                    onSignOut = { scope.launch { auth.signOut() } },
                    onOpenRoom = openRoom,
                    onOpenItem = openItem,
                    userCenter = userCenter,
                    onRoomDeleted = shell::forget,
                    onOpenLink = openLink,
                )
                return@composable
            }
            CompositionLocalProvider(LocalRoomBroadcast provides { sheet = ShellSheet.NewBroadcast(it) }) {
                RailShell(
                    shellModel = shell,
                    homeModel = home,
                    room = { route, railBeside, onFocus -> ShellRoom(container, nav, route, railBeside, shell, open, onFocus) },
                    onOpenRoom = open,
                    onCompany = { nav.navigate(Company) },
                    onSearch = { nav.navigate(Conversations(search = true)) },
                    onNewRoom = { sheet = ShellSheet.NewRoom },
                    onNewMessage = { sheet = ShellSheet.NewMessage },
                    onNewBroadcast = { sheet = ShellSheet.NewBroadcast() },
                    onNewThread = { sheet = ShellSheet.NewThread },
                    onEdit = { sheet = ShellSheet.Edit(it) },
                    onOpenSettings = { nav.navigate(Settings) },
                    onOpenArchived = { nav.navigate(Archived) },
                    onSignOut = { scope.launch { auth.signOut() } },
                    userCenter = userCenter,
                )
            }
            when (val s = sheet) {
                null -> Unit
                // A new room opens on its main chat, where you write first (web session.ts, decocms/chat#1522).
                ShellSheet.NewRoom -> NewRoomSheet(home, onDismiss = { sheet = null }) { id -> sheet = null; open(Room(id, MAIN_THREAD), ShellNav.From.Rail) }
                ShellSheet.NewMessage -> NewMessageSheet(home, onDismiss = { sheet = null }, onNewThread = { sheet = ShellSheet.NewThread }) { id -> sheet = null; open(Room(id, MAIN_THREAD), ShellNav.From.Rail) }
                // web NewThreadLauncher from the Inbox: the room on screen first; the new thread opens where you are.
                ShellSheet.NewThread -> NewThreadLauncherSheet(
                    NewThreadTarget.Inbox, ready?.books.orEmpty(), onScreen = selected.room?.roomId, runIn = home::runIn,
                    onOpenThread = { room, thread -> sheet = null; open(Room(room, thread), ShellNav.From.Inside) },
                    onDismiss = { sheet = null },
                )
                // Sent: the broadcast's thread in your smart Inbox (web AppShell openSentBroadcast).
                is ShellSheet.NewBroadcast -> BroadcastComposerSheet(home, onDismiss = { sheet = null }, room = s.room) { id, thread ->
                    sheet = null; open(Room(id, thread), ShellNav.From.Rail)
                }
                is ShellSheet.Edit -> EditRoomSheet(home, s.book, onDismiss = { sheet = null })
            }
        }
        composable<Conversations> { entry ->
            val shown by shell.shell.collectAsStateWithLifecycle()
            HomeScreen(
                model = homeModel(container),
                onOpenSettings = { nav.navigate(Settings) },
                onOpenArchived = { nav.navigate(Archived) },
                onOpenCompany = { nav.navigate(Company) },
                onSignOut = { scope.launch { auth.signOut() } },
                onOpenRoom = openRoom,
                onOpenItem = openItem,
                onBack = { nav.popBackStack() },
                focusSearch = entry.toRoute<Conversations>().search,
                onRoomDeleted = shell::forget,
                onOpenLink = openLink,
                currentRoom = shown.room?.roomId,
            )
        }
        composable<Inbox> { InboxScreen(model = homeModel(container), onBack = { nav.popBackStack() }, onOpenRoom = openRoom, onOpenItem = openItem) }
        composable<Archived> { ArchivedScreen(api = container.api, onBack = { nav.popBackStack() }, onOpenRoom = { openRoom(it, null) }) }
        composable<Company> { CompanyRoomsScreen(api = container.api, onBack = { nav.popBackStack() }, onOpenRoom = { openRoom(it, null) }) }
        composable<Settings> {
            SettingsScreen(
                model = viewModel { SettingsModel(container.api, container.me) },
                onBack = { nav.popBackStack() },
                onOpenProfile = { nav.navigate(Profile()) },
                onSignOut = { scope.launch { auth.signOut() } },
            )
        }
        composable<AgentPage> { entry ->
            val id = entry.toRoute<AgentPage>().id
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                cx.deco.android.designsystem.DecoTopBar("", onBack = { nav.popBackStack() })
                cx.deco.android.features.account.AgentPageContent(id, onOwner = { handle -> nav.navigate(Profile(handle)) })
            }
        }
        composable<Profile> { entry ->
            val who = entry.toRoute<Profile>().who
            ProfileScreen(
                model = viewModel { ProfileModel(container.api, who) { container.me.state.value.me?.email ?: container.api.me().email } },
                onBack = { nav.popBackStack() },
            )
        }
    }
    }
}

/** A sheet over the shell (the rail's +, a room's "Editar"). */
private sealed interface ShellSheet {
    data object NewRoom : ShellSheet
    data object NewMessage : ShellSheet
    /** "Nova thread" from the Inbox (decocms/chat#1572): the launcher with the room picker. */
    data object NewThread : ShellSheet
    /** [room]: "Comunicado para a sala" (a room's menu). */
    data class NewBroadcast(val room: BroadcastAudience.Room? = null) : ShellSheet
    data class Edit(val book: Book) : ShellSheet
}

/**
 * A room in the shell: the chat's links leave through the shell, a room you are not in yet asks
 * first (RoomGate), and the room says where it is ([onFocus]) so the rail knows when to step aside.
 */
@Composable
private fun ShellRoom(
    container: AppContainer,
    nav: NavController,
    route: Room,
    railBeside: Boolean,
    shell: ShellModel,
    open: (Room, ShellNav.From) -> Unit,
    onFocus: (thread: String, paneOpen: Boolean) -> Unit,
) {
    val alerts = LocalContext.current.deco.alerts
    // Where the chat sends you: another room (a link, with its message), a person's card (a face).
    val chatNavigator = remember(nav) {
        object : ChatNavigator {
            // A link in the chat goes where it says: a bare room link is its main chat (web: a link is not `roomHome`'s).
            override fun openRoom(roomId: String, threadId: String?, messageId: Long?) = open(Room(roomId, threadId ?: MAIN_THREAD, messageId), ShellNav.From.Inside)
            override fun openProfile(who: String) = nav.navigate(Profile(who))
        }
    }
    CompositionLocalProvider(LocalChatNavigator provides chatNavigator) {
        // auth.access-request / invite-accept / room-missing: a room you are not in yet asks first.
        RoomGate(
            model = viewModel {
                val known = container.me.state.value.me?.books?.any { it.id == route.roomId } == true
                RoomGateModel(container.api, route.roomId, known, onChanged = { container.me.load() })
            },
            onBack = { if (!shell.back()) shell.home() },
            onOpenHome = { shell.home() },
        ) {
            RoomScreen(
                roomId = route.roomId,
                threadId = route.threadId,
                messageId = route.messageId,
                pane = route.pane,
                fileId = route.fileId,
                workspace = route.workspace,
                threads = route.threads,
                asked = route.asked,
                onBack = { if (!shell.back()) shell.home() },
                onOpenProfile = { who -> nav.navigate(Profile(who)) },
                onOpenRoom = { id, thread -> open(Room(id, thread), ShellNav.From.Inside) },
                onOpenHome = { shell.home() },
                inShell = true,
                railBeside = railBeside,
                onFocus = { thread, paneOpen ->
                    onFocus(thread, paneOpen)
                    // car.notifications: the thread on screen loses its conversation notification.
                    alerts.openThread.value = route.roomId to thread
                },
            )
        }
    }
}
