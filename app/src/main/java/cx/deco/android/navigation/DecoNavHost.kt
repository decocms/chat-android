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
import cx.deco.android.features.room.Workspace
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.features.home.homeModel
import cx.deco.android.features.notifications.NotificationLinks
import cx.deco.android.deco
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavDestination.Companion.hasRoute
import kotlinx.coroutines.flow.filterNotNull
import cx.deco.android.features.room.RoomScreen
import cx.deco.android.designsystem.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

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
    /**
     * navigation.deep-links: when this room was asked for again while open (RoomNav). The screen is
     * reused, not stacked, so a new value tells it to follow this route's thread, message and pane.
     */
    val asked: Long = 0,
)
@Serializable data object Settings
/** Salas arquivadas (home.archived). */
@Serializable data object Archived
/** Salas da empresa (home.company-rooms). */
@Serializable data object Company
/** A person's card: an email or a handle; null = you. */
@Serializable data class Profile(val who: String? = null)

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

    LaunchedEffect(signedIn) {
        val target: Any = if (signedIn) Home else Login
        val onLogin = nav.currentBackStackEntry?.destination?.route?.endsWith("Login") == true
        if (signedIn == onLogin) {
            nav.navigate(target) { popUpTo(nav.graph.findStartDestination().id) { inclusive = true } }
        }
    }

    val openRoom: (String, String?) -> Unit = { roomId, threadId -> nav.openRoom(Room(roomId, threadId)) }
    val openItem: (InboxItem) -> Unit = { item ->
        nav.openRoom(Room(item.bookId, item.thread.takeIf { it != MAIN_THREAD }, Workspace.messageOf(item.ref), workspace = true))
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
            is AppLink.Room -> nav.openRoom(Room(target.roomId, target.thread, target.message, target.pane, target.file), fromOutside = true)
            is AppLink.Home -> {
                nav.popBackStack(Home, inclusive = false)
                if (target.inbox) nav.navigate(Inbox)
            }
            AppLink.Archived -> nav.navigate(Archived) { popUpTo(Home) { inclusive = false } }
            AppLink.Settings -> nav.navigate(Settings) { popUpTo(Home) { inclusive = false } }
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
            nav.openRoom(Room(link.roomId, link.threadOrNull, link.messageId), fromOutside = true)
        }
    }
    LaunchedEffect(nav) {
        nav.currentBackStackEntryFlow.collect { entry ->
            alerts.openRoom.value = if (entry.destination.hasRoute<Room>()) entry.toRoute<Room>().roomId else null
        }
    }

    // testTagsAsResourceId: UiAutomator and adb can address views by their A11y tag,
    // the way XCUITest and AXe use accessibilityIdentifier on iOS.
    // call.persist / call.ring: the "Na call" strip above every screen and the ring's card over them.
    val openCall: (String) -> Unit = { roomId ->
        val here = runCatching { nav.currentBackStackEntry?.toRoute<Room>()?.roomId }.getOrNull()
        if (here != roomId) nav.openRoom(Room(roomId))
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
        composable<Login> { LoginScreen(state = state, onSignIn = onSignIn) }
        composable<Home> {
            HomeScreen(
                model = homeModel(container),
                onOpenSettings = { nav.navigate(Settings) },
                onOpenArchived = { nav.navigate(Archived) },
                onOpenCompany = { nav.navigate(Company) },
                onSignOut = { scope.launch { auth.signOut() } },
                onOpenRoom = openRoom,
                onOpenItem = openItem,
                userCenter = {
                    UserCenterBox(
                        model = viewModel { UserCenterModel(container.api, container.realtime, container.me) },
                        onOpen = { roomId, thread, messageId -> nav.openRoom(Room(roomId, thread, messageId)) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                },
            )
        }
        composable<Inbox> { InboxScreen(model = homeModel(container), onBack = { nav.popBackStack() }, onOpenRoom = openRoom, onOpenItem = openItem) }
        composable<Archived> { ArchivedScreen(api = container.api, onBack = { nav.popBackStack() }, onOpenRoom = { openRoom(it, null) }) }
        composable<Company> { CompanyRoomsScreen(api = container.api, onBack = { nav.popBackStack() }, onOpenRoom = { openRoom(it, null) }) }
        composable<Room> { entry ->
            val route = entry.toRoute<Room>()
            // Where the chat sends you: another room (a link, with its message), a person's card (a face).
            val chatNavigator = remember(nav) {
                object : ChatNavigator {
                    override fun openRoom(roomId: String, threadId: String?, messageId: Long?) = nav.openRoom(Room(roomId, threadId, messageId))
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
                    onBack = { nav.popBackStack() },
                    onOpenHome = { nav.popBackStack(Home, inclusive = false) },
                ) {
                    RoomScreen(
                        roomId = route.roomId,
                        threadId = route.threadId,
                        messageId = route.messageId,
                        pane = route.pane,
                        fileId = route.fileId,
                        workspace = route.workspace,
                        asked = route.asked,
                        onBack = { nav.popBackStack() },
                        onOpenProfile = { who -> nav.navigate(Profile(who)) },
                        onOpenRoom = openRoom,
                        onOpenHome = { nav.popBackStack(Home, inclusive = false) },
                    )
                }
            }
        }
        composable<Settings> {
            SettingsScreen(
                model = viewModel { SettingsModel(container.api, container.me) },
                onBack = { nav.popBackStack() },
                onOpenProfile = { nav.navigate(Profile()) },
                onSignOut = { scope.launch { auth.signOut() } },
            )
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

/**
 * navigation.deep-links: opens a room without stacking it twice (RoomNav). The room on top is
 * reused in place (launchSingleTop: same screen and ViewModels, the new route's thread and
 * message); from outside the app it opens over Home; from inside it is pushed.
 */
private fun NavController.openRoom(target: Room, fromOutside: Boolean = false) {
    val entry = currentBackStackEntry
    val top = entry?.takeIf { it.destination.hasRoute<Room>() }?.let { runCatching { it.toRoute<Room>() }.getOrNull() }
    when (RoomNav.decide(top, target.roomId, fromOutside)) {
        RoomNav.Move.Reuse -> navigate(target.copy(asked = System.currentTimeMillis())) { launchSingleTop = true }
        RoomNav.Move.PushOverHome -> navigate(target) { popUpTo(Home) { inclusive = false } }
        RoomNav.Move.Push -> navigate(target)
    }
}
