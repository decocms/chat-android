package cx.deco.android.navigation

import android.content.Context
import cx.deco.android.core.Prefs
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * navigation.resume-thread (web navigation/recent.ts `visits`, application/services.ts `resumeRoom`): the thread you
 * last had on screen in each room, on this device and account, so a room opened by itself (the rail, the home's lists)
 * comes back to it instead of the main conversation. A link to a thread, a message or a pane goes where it says.
 * Kept in the device's preferences: it outlives [RoomStores] (the last few rooms) and an app restart.
 */
class ThreadVisits(private val store: Prefs.Store, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable
    private data class Visit(val last: String, val at: Long)

    /** Read each time (SharedPreferences keeps the file in memory): the shell and every room screen have their own instance. */
    private fun load(owner: String): Map<String, Visit> =
        store.string(key(owner))?.let { runCatching { json.decodeFromString<Map<String, Visit>>(it) }.getOrNull() }.orEmpty()

    /** [thread] of [roomId] is on screen. The call's old chat and a thread still being made are never where a room reopens. */
    fun enter(owner: String, roomId: String, thread: String) {
        if (owner.isEmpty() || thread.startsWith("pre:") || thread == CALL_THREAD) return
        val visits = load(owner)
        if (visits[roomId]?.last == thread) return
        val kept = (visits + (roomId to Visit(thread, now())))
            .entries.sortedByDescending { it.value.at }.take(ROOMS_KEPT).associate { it.key to it.value }
        store.putString(key(owner), json.encodeToString(kept))
    }

    /** The thread to reopen when you come back to [roomId] without a link to one; null = its main conversation. */
    fun last(owner: String, roomId: String): String? {
        if (owner.isEmpty()) return null
        return load(owner)[roomId]?.last?.takeIf { it != MAIN_THREAD && it != CALL_THREAD }
    }

    companion object {
        /** Web ROOMS_KEPT. */
        const val ROOMS_KEPT = 200
        private const val CALL_THREAD = "call"
        private const val FILE = "thread-visits"
        private val json = Json { ignoreUnknownKeys = true }
        private fun key(owner: String) = "visits.$owner"

        fun of(context: Context) = ThreadVisits(Prefs.Shared(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)))

        /**
         * [target] opened by itself (the rail, the home's lists): the thread you left there, when the route says nothing
         * of its own (no thread, message, file or pane) and the room isn't the one on screen. Marked [Room.resumed], so a
         * thread deleted meanwhile gives way to main ([gone]).
         */
        fun resume(target: Room, current: Room?, last: String?): Room {
            if (target.threadId != null || target.messageId != null || target.fileId != null || target.pane != null ||
                target.workspace || target.roomId == current?.roomId || last == null
            ) return target
            return target.copy(threadId = last, resumed = true)
        }

        /**
         * A resumed thread the room (live, not its copy) doesn't have — deleted on another device — gives way to main.
         */
        fun gone(resumed: Boolean, thread: String, state: RoomState): Boolean =
            resumed && thread != MAIN_THREAD && state.loaded && !state.cached && state.epic(thread) == null
    }
}
