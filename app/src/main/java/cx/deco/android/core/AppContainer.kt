package cx.deco.android.core

import androidx.compose.runtime.staticCompositionLocalOf
import coil3.ImageLoader
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.HiddenHere
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.RoomCache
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
    /**
     * True while a screen of the app is visible and the device is online:
     * sockets live only then (offline they stop, and reconnect at once when
     * the network is back).
     */
    val foreground: StateFlow<Boolean>

    /**
     * A room's socket and state, not yet connected: call `start(foreground)` and
     * `stop()` from the owner (a ViewModel's scope). [initial] = a cached state
     * to draw at once.
     */
    /** navigation.room-cache: the rooms opened on this device, over [cache] (so a sign-out clears them). */
    val rooms: RoomCache get() = RoomCache(cache)

    /** [peek]: a room seen from the Home, not looked at ([ChatRealtime.peek]): it reads nothing and sends no room.here. */
    fun roomSession(roomId: String, thread: String, scope: CoroutineScope, initial: RoomState = RoomState(), peek: Boolean = false, listOver: Boolean = false): RoomSession =
        if (peek) {
            RoomSession(roomId, realtime.peek(roomId, thread), scope, thread, initial)
        } else {
            RoomSession(
                roomId, realtime.room(roomId), scope, thread, initial,
                hiddenHere = HiddenHere(AppForeground.mode, post = { room, t, here, visible -> api.roomHere(room, t, here, visible) }),
                listOver = listOver,
            )
        }
}

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer: wrap the UI in CompositionLocalProvider") }

/**
 * The open room's session, provided by the room screen (`features/room`) to
 * everything it hosts: `features/chat/ChatPane` and the side panes read it
 * instead of opening a second socket. null outside a room (previews, tests).
 */
val LocalRoomSession = staticCompositionLocalOf<RoomSession?> { null }
