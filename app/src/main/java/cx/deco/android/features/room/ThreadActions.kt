package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState

/**
 * "Deletar thread" (room-sidebar.kill-thread) and "Renomear thread" (room-shell.rename-thread): who may, what is
 * saved, and how a change in flight is drawn. The web's rules, copied: decocms/chat `shared/threadKill.ts`
 * (`canKillThread`) and `web/features/room-sidebar/threadActions.ts` (`canRenameThread`, `renamedTitle`,
 * `THREAD_KILL_UNDO_MS`). The protocol keeps the old name: `epic.kill`, `epic.restore`, `can_kill`.
 */
object ThreadActions {
    /** How long "Thread deletada · Desfazer" stays (web THREAD_KILL_UNDO_MS). */
    const val KILL_UNDO_MS = 5_000L

    /** The longest title (web `maxlength={200}`; the server cuts at 200 after trimming, Book.renameEpic). */
    const val MAX_TITLE = 200

    /** The call's own chat (decocms/chat shared/call.ts CALL_THREAD). */
    const val CALL_THREAD = "call"

    /** Where "Deletar thread" was chosen (`epic.kill` `via`). */
    const val VIA_MENU = "menu"
    const val VIA_HEADER = "header"
    /** The thread card under a message (web ThreadCards → killThread(…, "card")). */
    const val VIA_CARD = "card"

    private fun person(email: String?): String? = email?.takeIf { it.contains('@') }?.lowercase()

    /**
     * "Não tenho interesse" is in a thread's menu (web Sidebar/ThreadCards `ondismiss`): an open thread, you are a
     * member, and you have not dismissed it already.
     */
    fun canDismiss(state: RoomState, epic: Epic): Boolean =
        !epic.isDone && state.me != null && state.me in state.members && epic.id !in state.dismissedThreads

    /**
     * What you had seen when you said "Não tenho interesse" (web InboxList `row.lastId`, ThreadCards `last?.id ?? 0`):
     * the thread's last loaded message. A newer one makes the room refuse with "thread changed".
     */
    fun dismissSeenId(state: RoomState, epic: String): Long = state.messages(epic).lastOrNull()?.id ?: 0L

    /**
     * canKillThread: with `can_kill`, your email (lowercase) is in it; without, only the thread's owner; no email of
     * yours, nobody. The server checks the same list (threadKillers).
     */
    fun canKill(epic: Epic, me: String?): Boolean {
        val email = me.orEmpty().lowercase()
        if (email.isEmpty()) return false
        val own = person(epic.owner)
        return (epic.canKill ?: listOfNotNull(own)).contains(email)
    }

    /** canRenameThread: not main, not the call's chat, you are a member, and the thread exists. */
    fun canRename(state: RoomState, thread: String): Boolean =
        thread != MAIN_THREAD &&
            thread != CALL_THREAD &&
            state.members.contains(state.me) &&
            state.epics.any { it.id == thread }

    /** renamedTitle: the title to send, or null when there is nothing to save (empty, only spaces, the one shown). */
    fun renamedTitle(draft: String, shown: String): String? {
        val title = draft.trim()
        return if (title.isEmpty() || title == shown.trim()) null else title
    }

    /**
     * The thread changes drawn at once (web RoomMutations), over the room's copy until the room answers: deleted
     * threads hidden, new titles and states shown. A refused one is dropped, so the room's copy shows again.
     * [statuses]: web room-sidebar/session.ts `patchOf` for `epic.status` (the state, and done when it is "done").
     */
    /** web room-sidebar/session.ts `shows` for `epic.status`: the room's copy has the state (or the thread is gone). */
    fun showsStatus(epic: Epic?, status: String): Boolean = epic == null || epic.status == status

    data class Drawn(
        val killed: Set<String> = emptySet(),
        val titles: Map<String, String> = emptyMap(),
        val statuses: Map<String, String> = emptyMap(),
    ) {
        fun over(state: RoomState): RoomState {
            if (killed.isEmpty() && titles.isEmpty() && statuses.isEmpty()) return state
            return state.copy(
                epics = state.epics.filter { it.id !in killed }.map { epic ->
                    var drawn = titles[epic.id]?.let { epic.copy(title = it) } ?: epic
                    statuses[epic.id]?.let { drawn = drawn.copy(status = it, done = it == "done") }
                    drawn
                },
            )
        }
    }
}
