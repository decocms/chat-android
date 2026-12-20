package cx.deco.android.navigation

import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.features.home.isConversationRoom
import cx.deco.android.core.ui.WindowWidth

/**
 * navigation.rail on the phone (Discord's servers rail): what the Home screen's shell shows.
 * [room] = the room in the main area (null = nothing selected: the Inbox); [history] = the rooms a
 * link inside the app came from, newest last, so Back returns there before the Inbox.
 */
data class Shell(val room: Room? = null, val history: List<Room> = emptyList())

/**
 * The shell's moves, pure so they are unit-tested (the composable is [RailShell]).
 *
 * - A rail tap shows that room's main conversation, replacing what was there: on a phone full screen (the rail comes
 *   back with ← or a drag from the left edge), wider with the rail beside it.
 * - A link or notification from outside the app does the same, and its thread opens full screen
 *   over the room (the room keeps the thread; Back returns to the main conversation, with the rail).
 * - A link inside the app (the chat, a pane) opens the room and keeps the one you were in: Back
 *   on the main conversation returns to it.
 * - The same room asked for again is never stacked: the room on screen follows the new route
 *   (its thread, message and pane), as [RoomNav] did for the room screen.
 */
object ShellNav {
    enum class From { Rail, Inside, Outside }

    /** From this width the rail stays beside everything (tablets, unfolded foldables): rail + room + thread side by side. */
    const val WIDE_DP = 840

    /**
     * Below this width (phones) a room fills the screen, its main conversation too (Discord, Slack and the web on a
     * phone): the rail stays on the Inbox, and ← (with the count of what waits on you) or a drag from the left edge
     * brings it back. From here up to [WIDE_DP] the rail sits beside the main conversation and steps aside for a
     * thread or a pane.
     */
    const val COMPACT_DP = WindowWidth.COMPACT_DP

    private const val HISTORY = 20

    /** [now] marks the ask ([Room.asked]): the room on screen follows a new value. */
    fun open(shell: Shell, target: Room, from: From, now: Long): Shell {
        val asked = target.copy(asked = now)
        val current = shell.room
        return when {
            // The same room again: it follows the new ask. From the rail or outside the app, it's a fresh start (Back goes
            // to the Inbox), as with any other room opened that way.
            current != null && current.roomId == target.roomId -> if (from == From.Inside) shell.copy(room = asked) else Shell(asked)
            from == From.Inside && current != null ->
                Shell(asked, (shell.history.filter { it.roomId != target.roomId && it.roomId != current.roomId } + current).takeLast(HISTORY))
            from == From.Inside -> Shell(asked, shell.history.filter { it.roomId != target.roomId })
            else -> Shell(asked)
        }
    }

    /**
     * web services.ts `roomHome` (decocms/chat#1522; Gimenes, deco.chat msg 4096): a room opened by itself (only a room,
     * no thread, message, file, pane or Inbox item) opens on its threads list. A DM, a group, a chat channel and the
     * smart Inbox have none.
     */
    fun roomHome(target: Room, me: Me?): Room =
        if (target.threadId != null || target.messageId != null || target.fileId != null || target.pane != null ||
            target.workspace || target.threads || isSmartInboxId(target.roomId) || isConversationRoom(me, target.roomId)
        ) target else target.copy(threads = true)

    /** The cube: nothing selected, the Inbox. */
    fun home(): Shell = Shell()

    /**
     * navigation.room-delete: a room that no longer exists. On screen, the Inbox takes its place (web: home after
     * "Apagar sala"); elsewhere it only leaves Back's history, so Back never lands on it.
     */
    fun without(shell: Shell, roomId: String): Shell = when {
        shell.room?.roomId == roomId -> Shell()
        else -> shell.copy(history = shell.history.filter { it.roomId != roomId })
    }

    /**
     * Back on the main conversation (the room screen handles its own panes and threads first):
     * the room you came from, else the Inbox. Null = nothing to go back to (the app closes).
     */
    fun back(shell: Shell): Shell? = when {
        shell.room == null -> null
        shell.history.isNotEmpty() -> Shell(shell.history.last(), shell.history.dropLast(1))
        else -> Shell()
    }

    /**
     * Whether the room fills the screen: a thread is open, or a pane covers the chat. Below [WIDE_DP]
     * the rail steps aside then, for reading room (any pane, so the room's own layout never
     * flips between a pane beside the chat and over it as the rail comes and goes).
     */
    fun focused(thread: String, paneOpen: Boolean): Boolean = thread != MAIN_THREAD || paneOpen

    /** Whether a room's main conversation has the rail beside it at [widthDp]; on a phone it doesn't (its ← brings the rail). */
    fun railBesideRoom(widthDp: Int): Boolean = widthDp >= COMPACT_DP

    /** Whether the home has the phone's bar at its foot (Inbox · Threads · Salas · DMs · Você); from [WIDE_DP] it doesn't (web AppNavigation on a computer). */
    fun phoneBar(widthDp: Int): Boolean = widthDp < WIDE_DP

    /** The home's lists beside a conversation, wide (web's computer sidebar): as wide as a room's threads sidebar. */
    const val HOME_BESIDE_DP = 300

    /**
     * Whether the home's lists stay beside the room on screen (list-detail, web AppShell on a computer): from [WIDE_DP],
     * for every conversation opened from those lists ([besideHome]), so Back to an earlier one has them beside it too.
     * On a phone, and for a room opened from the rail or a link, the room takes the whole width.
     */
    fun homeBeside(widthDp: Int, room: Room?, besideHome: Collection<String>): Boolean =
        widthDp >= WIDE_DP && room != null && room.roomId in besideHome

    /** [roomId] opened from the home's lists: remembered beside them when [wide] (the newest last, at most [HISTORY]). */
    fun besideHome(rooms: List<String>, roomId: String, wide: Boolean): List<String> =
        if (wide) ((rooms - roomId) + roomId).takeLast(HISTORY) else rooms - roomId

    fun railVisible(widthDp: Int, room: Room?, focused: Boolean): Boolean =
        widthDp >= WIDE_DP || room == null || (railBesideRoom(widthDp) && !focused)

    /** The room id the rail marks as open (its pill), if any. */
    fun selected(shell: Shell): String? = shell.room?.roomId
}
