package cx.deco.android.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.features.account.ProfileScreen
import cx.deco.android.features.account.SettingsScreen
import cx.deco.android.features.auth.LoginScreen
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.HomeScreen
import cx.deco.android.features.room.RoomScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Type-safe routes. iOS: the auth switch in DecoApp.swift plus HomeView's NavigationStack. */
@Serializable data object Login
@Serializable data object Home
@Serializable data class Room(val roomId: String)
@Serializable data object Settings
@Serializable data object Profile

/**
 * The auth state picks the graph, as iOS's root switch does: signed in → Home,
 * anything else → Login. Signing out anywhere (Settings, a refused refresh)
 * lands on Login with the back stack cleared.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DecoNavHost(auth: AuthModel, api: ChatApi, onSignIn: () -> Unit) {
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

    // testTagsAsResourceId: UiAutomator and adb can address views by their A11y tag,
    // the way XCUITest and AXe use accessibilityIdentifier on iOS.
    NavHost(navController = nav, startDestination = if (signedIn) Home else Login, modifier = modifier) {
        composable<Login> { LoginScreen(state = state, onSignIn = onSignIn) }
        composable<Home> {
            HomeScreen(model = viewModel { HomeModel(api) }, onOpenSettings = { nav.navigate(Settings) })
        }
        composable<Room> { entry ->
            RoomScreen(roomId = entry.toRoute<Room>().roomId, onBack = { nav.popBackStack() })
        }
        composable<Settings> {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onOpenProfile = { nav.navigate(Profile) },
                onSignOut = { scope.launch { auth.signOut() } },
            )
        }
        composable<Profile> { ProfileScreen(onBack = { nav.popBackStack() }) }
    }
}
