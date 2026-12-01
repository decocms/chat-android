package cx.deco.android.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cx.deco.android.features.account.ProfileScreen
import cx.deco.android.features.account.SettingsScreen
import cx.deco.android.features.auth.LoginScreen
import cx.deco.android.features.home.HomeScreen
import cx.deco.android.features.room.RoomScreen
import kotlinx.serialization.Serializable

/** Type-safe routes. iOS: the auth switch in DecoApp.swift plus HomeView's NavigationStack. */
@Serializable data object Login
@Serializable data object Home
@Serializable data class Room(val roomId: String)
@Serializable data object Settings
@Serializable data object Profile

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DecoNavHost() {
    val nav = rememberNavController()
    // testTagsAsResourceId: UiAutomator and adb can address views by their A11y tag,
    // the way XCUITest and AXe use accessibilityIdentifier on iOS.
    NavHost(
        navController = nav,
        startDestination = Login,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        composable<Login> {
            LoginScreen(onSignedIn = {
                nav.navigate(Home) { popUpTo(Login) { inclusive = true } }
            })
        }
        composable<Home> {
            HomeScreen(
                onOpenRoom = { nav.navigate(Room(it)) },
                onOpenSettings = { nav.navigate(Settings) },
            )
        }
        composable<Room> { entry ->
            RoomScreen(roomId = entry.toRoute<Room>().roomId, onBack = { nav.popBackStack() })
        }
        composable<Settings> {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onOpenProfile = { nav.navigate(Profile) },
            )
        }
        composable<Profile> { ProfileScreen(onBack = { nav.popBackStack() }) }
    }
}
