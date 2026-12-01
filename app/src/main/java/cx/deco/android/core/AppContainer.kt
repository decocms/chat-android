package cx.deco.android.core

import androidx.compose.runtime.staticCompositionLocalOf
import coil3.ImageLoader
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * What a feature may ask for. Built once by [cx.deco.android.DecoApplication];
 * screens read it from [LocalAppContainer] and hand pieces to their ViewModels.
 * A test or preview supplies its own.
 */
interface AppContainer {
    val auth: AuthModel
    val api: ChatApi
    val realtime: ChatRealtime
    /** /api/me, live over /ws-me (started while signed in). */
    val me: MeRepository
    val cache: LocalCache
    /** Coil over the authenticated client (also Coil's singleton, so a bare AsyncImage works). */
    val imageLoader: ImageLoader
    /** True while a screen of the app is visible: sockets live only then. */
    val foreground: StateFlow<Boolean>

    /**
     * A room's socket and state, not yet connected: call `start(foreground)` and
     * `stop()` from the owner (a ViewModel's scope). [initial] = a cached state
     * to draw at once.
     */
    fun roomSession(roomId: String, thread: String, scope: CoroutineScope, initial: RoomState = RoomState()): RoomSession =
        RoomSession(roomId, realtime.room(roomId), scope, thread, initial)
}

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer: wrap the UI in CompositionLocalProvider") }
