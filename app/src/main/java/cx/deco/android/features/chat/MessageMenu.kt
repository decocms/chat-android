package cx.deco.android.features.chat

import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState

/**
 * chat.message-actions: which of a message's actions show, the web's rules (web/features/chat/Message.svelte,
 * model.ts `canStartThread`, `startsThread`, `canEditMessage`). Pure, so the tests pin them.
 */
object MessageMenu {
    /** The thread this message started, if any (web `threadFrom` / `startsThread`). */
    fun threadOf(state: RoomState, message: Message): String? = state.epics.firstOrNull { it.fromMsg == message.id }?.id

    /** You own the room (the state's book owner). */
    fun isOwner(state: RoomState): Boolean = state.me != null && state.owner == state.me

    /** "Criar thread": from the main conversation, on a message that has none yet. */
    fun canCreateThread(state: RoomState, message: Message, thread: String): Boolean =
        thread == MAIN_THREAD && threadOf(state, message) == null && !message.deleted && message.tag == null && message.author != "ai"

    /** "Editar": your own text, not your agent's. */
    fun canEdit(state: RoomState, message: Message): Boolean =
        message.author == state.me && !message.isAgent && !message.deleted && message.text.isNotEmpty()

    /** "Apagar": yours (not your agent's), or any message when you own the room; never a thread's first message. */
    fun canDelete(state: RoomState, message: Message): Boolean =
        !message.deleted && threadOf(state, message) == null &&
            ((message.author == state.me && !message.isAgent) || isOwner(state))

    /** "Histórico": only the room owner sees earlier versions (the server refuses anyone else). */
    fun canSeeHistory(state: RoomState, message: Message): Boolean = isOwner(state) && (message.edited || message.deleted)
}
