package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.StateBadge

/**
 * The room shell's decisions, pure so they are unit-tested: how the screen is
 * laid out at a width, what the header says, which threads each tab lists and
 * where ← goes.
 */
object RoomShell {
    const val SIDEBAR_DP = 300
    const val PANE_DP = 380
    const val MIN_CHAT_DP = 360
    /** From here the threads sidebar stays open (tablets, unfolded foldables in landscape). */
    const val SIDEBAR_FROM_DP = 840

    /**
     * How the room uses its width. Phone: one column, a pane replaces the chat.
     * Wider: the pane sits beside the chat; wider still, the threads sidebar is
     * always there, and it steps aside when an open pane would squeeze the chat.
     */
    data class Layout(val sidebar: Boolean, val paneBeside: Boolean) {
        val compact: Boolean get() = !paneBeside
    }

    fun layout(widthDp: Int, paneOpen: Boolean): Layout {
        val paneBeside = widthDp >= PANE_DP + MIN_CHAT_DP
        val roomForAll = widthDp >= SIDEBAR_DP + PANE_DP + MIN_CHAT_DP
        val sidebar = widthDp >= SIDEBAR_FROM_DP && (!paneOpen || roomForAll)
        return Layout(sidebar = sidebar, paneBeside = paneBeside)
    }

    /** The room bar's side padding, a round button and the gap between buttons (room-shell.phone-layout). */
    const val BAR_SIDE_DP = 16
    const val BAR_BUTTON_DP = 40
    const val BAR_GAP_DP = 4
    /**
     * What the title keeps at least: the 36 icon, its gap and a few letters. The web's phone bar never folds Doc,
     * Equipe and the search into ⋮ (RoomHeader, room-shell.phone-layout): at 360 all three still fit beside ←.
     */
    const val BAR_TITLE_DP = 100

    /** What a pane with a badge ("2/5", a call's count) adds to its button: the text beside the icon. */
    const val BAR_BADGE_DP = 36

    /**
     * How many of the bar's panes fit beside the title at [widthDp] (with ← when [back]), in order; the rest go into
     * ⋮. [badged] says, per pane, whether it shows a badge (a wider button). A phone (or a room beside the rail) keeps
     * the name readable instead of "De…".
     */
    fun barIcons(widthDp: Int, back: Boolean, badged: List<Boolean>): Int {
        val step = BAR_BUTTON_DP + BAR_GAP_DP
        var room = widthDp - 2 * BAR_SIDE_DP - (if (back) step else 0) - BAR_TITLE_DP - step
        var fit = 0
        for (wide in badged) {
            room -= step + if (wide) BAR_BADGE_DP else 0
            if (room < 0) break
            fit++
        }
        return fit
    }

    /**
     * The header's second line (room-shell.phone-header, web RoomHeader `phoneSubtitle`): a room's main thread is like
     * a WhatsApp group's ("3 online · 2 agentes", "2 agentes trabalhando", else the members' first names); a thread,
     * its tasks (the room's name is the crumb on the title's line); a DM, "online".
     */
    sealed interface Subtitle {
        data object Reconnecting : Subtitle
        /** A DM whose other person has the room open. */
        data object DmOnline : Subtitle
        /** Other people online, and the agents that listen (0: not said). */
        data class Online(val online: Int, val agents: Int) : Subtitle
        /** Nobody else online, only agents listening: "2 agentes trabalhando". */
        data class Agents(val count: Int) : Subtitle
        /** Nobody online: the other members' first names, at most [NAMES_SHOWN], and how many more. */
        data class Names(val names: List<String>, val more: Int) : Subtitle
        /** In a thread: "{done} de {total} tarefas". */
        data class Thread(val done: Int, val total: Int) : Subtitle
        /** No line: a DM with nobody online, a thread with no tasks, a room of one. */
        data object None : Subtitle
    }

    const val NAMES_SHOWN = 5

    /**
     * [conversation] = a DM or a group conversation (a group's main thread says its members' names, as a room's);
     * [dm] = a DM ("online"); [agents] = the room's agents listening now.
     */
    fun subtitle(state: RoomState, thread: String, connected: Boolean, dm: Boolean, agents: Int = 0): Subtitle {
        if (!connected) return Subtitle.Reconnecting
        val others = state.online.count { it != state.me }
        if (dm) return if (others > 0) Subtitle.DmOnline else Subtitle.None
        state.epic(thread)?.let { return if (it.tasks.isEmpty()) Subtitle.None else Subtitle.Thread(it.tasksDone, it.tasks.size) }
        if (thread != MAIN_THREAD) return Subtitle.None
        if (others > 0) return Subtitle.Online(others, agents)
        if (agents > 0) return Subtitle.Agents(agents)
        val names = state.members.filter { it != state.me }.map { firstName(state, it) }
        if (names.isEmpty()) return Subtitle.None
        return Subtitle.Names(names.take(NAMES_SHOWN), (names.size - NAMES_SHOWN).coerceAtLeast(0))
    }

    /** A member's first name: their name's first word, else their address before the @. */
    private fun firstName(state: RoomState, email: String): String =
        (state.names[email]?.takeIf { it.isNotBlank() } ?: email.substringBefore('@')).trim().substringBefore(' ')

    /** The room's name before the thread's title on the bar (web `roomCrumb`): a room's thread, not a DM or a group. */
    fun roomCrumb(conversation: Boolean, thread: String): Boolean = !conversation && thread != MAIN_THREAD

    /** The sidebar's tabs (room-sidebar.tabs). */
    enum class Tab(val key: String) { Mine("mine"), Open("open"), Done("done") }

    fun threads(epics: List<Epic>, tab: Tab, me: String?): List<Epic> = when (tab) {
        Tab.Mine -> epics.filter { e -> !e.isDone && !e.archived && (e.owner == me || e.tasks.any { it.owner == me }) }
        Tab.Open -> epics.filter { !it.isDone && !it.archived }
        Tab.Done -> epics.filter { it.isDone && !it.archived }
    }

    /**
     * The list as drawn: sub-threads under their parent (room-sidebar.nested),
     * at most [limit] rows unless [expanded] ("Ver mais (n)"), and the open
     * thread always in. Returns the rows and how many were left out.
     */
    fun visibleThreads(
        state: RoomState,
        tab: Tab,
        open: String,
        expanded: Boolean,
        limit: Int = 10,
    ): Pair<List<Pair<Epic, Int>>, Int> {
        val rows = state.nested(threads(state.epics, tab, state.me))
        if (expanded || rows.size <= limit) return rows to 0
        val shown = rows.take(limit).toMutableList()
        rows.drop(limit).firstOrNull { it.first.id == open }?.let { shown += it }
        return shown to rows.size - shown.size
    }

    /** The open list's new order after moving [id] one step (room-sidebar.reorder): only among siblings. */
    fun move(epics: List<Epic>, id: String, up: Boolean): List<String>? {
        val ids = epics.map { it.id }
        val item = epics.firstOrNull { it.id == id } ?: return null
        val parent = item.parent?.takeIf { p -> p in ids }
        val siblings = epics.filter { (it.parent?.takeIf { p -> p in ids }) == parent && !it.isDone }
        val i = siblings.indexOfFirst { it.id == id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in siblings.indices) return null
        val other = siblings[j].id
        return ids.map { if (it == id) other else if (it == other) id else it }
    }

    /**
     * The order after dragging [id] onto [over]'s place (room-sidebar.reorder): it takes that
     * slot and the siblings between shift by one. Only open siblings (same parent) trade
     * places; anything else, or no move, is null.
     */
    fun place(epics: List<Epic>, id: String, over: String): List<String>? {
        if (id == over) return null
        val ids = epics.map { it.id }
        fun parentOf(e: Epic) = e.parent?.takeIf { p -> p in ids }
        val item = epics.firstOrNull { it.id == id } ?: return null
        val target = epics.firstOrNull { it.id == over } ?: return null
        if (item.isDone || target.isDone || parentOf(item) != parentOf(target)) return null
        val slots = epics.indices.filter { parentOf(epics[it]) == parentOf(item) && !epics[it].isDone }
        val siblings = slots.map { epics[it].id }.toMutableList()
        siblings.remove(id)
        siblings.add(siblings.indexOf(over).let { if (ids.indexOf(id) < ids.indexOf(over)) it + 1 else it }, id)
        val out = ids.toMutableList()
        slots.forEachIndexed { k, slot -> out[slot] = siblings[k] }
        return out
    }

    /** Where ← goes (room-shell.phone-header / phone-sheet). */
    enum class Back { ClosePane, PreviousThread, MainThread, LeaveRoom }

    /** [previous] = a thread opened before this one (navigation.history): back returns there first. */
    fun back(paneOpenAlone: Boolean, thread: String, previous: Boolean = false): Back = when {
        paneOpenAlone -> Back.ClosePane
        previous -> Back.PreviousThread
        thread != MAIN_THREAD -> Back.MainThread
        else -> Back.LeaveRoom
    }

    /** The count over ←: what waits on you in your other rooms. */
    fun waitingElsewhere(me: Me?, roomId: String): Int = me?.waits?.count { it.bookId != roomId } ?: 0

    /**
     * user-center.count on ← (web `userCenterCount`, the phone's bar): what waits
     * on you in your other rooms, each room invite and each message request.
     */
    fun notices(me: Me?, roomId: String): Int =
        waitingElsewhere(me, roomId) + (me?.invites?.count { it.bookId != roomId } ?: 0) + (me?.requests?.size ?: 0)

    /** What waits on you in one thread of this room (room-sidebar.thread-row). */
    fun waits(me: Me?, roomId: String, thread: String): Int =
        me?.waits?.count { it.bookId == roomId && (it.thread ?: MAIN_THREAD) == thread } ?: 0

    /** The thread row's red badge (decocms/chat#1401): "@" for a mention, else [waits]; by your notification level. */
    fun badge(me: Me?, roomId: String, thread: String): StateBadge.Mark? {
        val refs = me?.waits?.filter { it.bookId == roomId && (it.thread ?: MAIN_THREAD) == thread }?.map { it.ref }.orEmpty()
        return StateBadge.of(refs, refs.size, me?.notificationLevel ?: "mentions")
    }

    /** The thread's web link, as the web and iOS copy it. */
    fun threadLink(origin: String, roomId: String, thread: String): String =
        "${origin.trimEnd('/')}/b/$roomId" + if (thread == MAIN_THREAD) "" else "?t=$thread"
}
