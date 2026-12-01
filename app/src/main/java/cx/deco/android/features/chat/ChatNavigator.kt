package cx.deco.android.features.chat

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Where the chat sends you outside the room on screen: another room (a link,
 * a forward) or a person's card. The nav host provides it; without one, room
 * links open on the web and faces do nothing.
 */
interface ChatNavigator {
    fun openRoom(roomId: String, threadId: String?, messageId: Long?)
    fun openProfile(who: String)
}

val LocalChatNavigator = staticCompositionLocalOf<ChatNavigator?> { null }
