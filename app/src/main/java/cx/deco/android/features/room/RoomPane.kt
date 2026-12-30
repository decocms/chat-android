package cx.deco.android.features.room

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.designsystem.Placeholder
import cx.deco.android.features.docs.DecisionsPane
import cx.deco.android.features.docs.DocPane
import cx.deco.android.features.docs.RemindersPane
import cx.deco.android.features.docs.TasksPane
import cx.deco.android.features.apps.AppsPane
import cx.deco.android.features.files.FilesPane
import cx.deco.android.features.pins.PinsPane

/**
 * Where a pane's button sits in the room's top bar (room-shell.top-bar).
 * iOS: Doc and Pessoas are in sight, the rest under ⋮.
 */
enum class PaneSlot {
    /** Its own button in the bar, always in sight (Doc, Pessoas, the search). */
    Bar,

    /** An item of ⋮ "Mais". */
    More,
}

/**
 * One of the room's panes (room-shell.panes): Doc, Pessoas, Arquivos… Only one
 * is open at a time. On a phone it replaces the chat under the top bar and ←
 * goes back (room-shell.phone-sheet); on a tablet or an unfolded foldable it
 * sits beside the chat. iOS: `RoomPane` + `RoomPaneView` in `RoomPanes.swift`.
 *
 * A pane is an `object` in its own feature package, listed once in
 * [RoomPanes.all]; the room screen draws the button, the header, the back
 * handling and the layout. Not a sealed class on purpose: panes live in other
 * packages (features/docs, features/files…), which Kotlin's sealed types
 * don't allow. Adding one:
 *
 * ```kotlin
 * // features/files/FilesPane.kt
 * object FilesPane : RoomPane("files", R.string.pane_files, R.drawable.ic_room_files) {
 *     @Composable override fun Content(room: RoomPaneScope, modifier: Modifier) {
 *         val state by room.session.state.collectAsStateWithLifecycle()
 *         LazyColumn(modifier) { items(state.files) { … } }
 *     }
 * }
 * // features/room/RoomPanes.kt: replace the Soon("files", …) line with FilesPane.
 * ```
 *
 * The content is wrapped in `Modifier.testTag(A11y.Pane.view(id))` and its
 * button tagged `A11y.Pane.open(id)` for you.
 *
 * @property id stable key: test tags, saved state, `openPane(id)`.
 * @property slot [PaneSlot.Bar] for a button in sight, [PaneSlot.More] for ⋮.
 */
abstract class RoomPane(
    val id: String,
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val slot: PaneSlot = PaneSlot.More,
) {
    /** Whether the room offers this pane now (Pessoas isn't in a DM). */
    open fun available(state: RoomState, isDm: Boolean): Boolean = true

    /** A short label beside the bar button, like Doc's "2/4" in a thread with tasks; null = icon only. */
    open fun badge(state: RoomState, thread: String): String? = null

    /** The bar button's name (its content description, or its label when there is room); default: [title]. */
    @Composable
    open fun barLabel(state: RoomState, isDm: Boolean): String = androidx.compose.ui.res.stringResource(title)

    /** The bar button's color when the pane has something on (a call going on: green); null = the usual. */
    open fun barTint(state: RoomState): androidx.compose.ui.graphics.Color? = null

    /** The pane itself. [room] has the session (state + commands), the API and navigation. */
    @Composable
    abstract fun Content(room: RoomPaneScope, modifier: Modifier)

    /** Extra buttons in the pane's header (a ⋮ of its own, "Editar"…). */
    @Composable
    open fun Actions(room: RoomPaneScope) = Unit

    override fun toString() = "RoomPane($id)"
}

/**
 * What a pane gets from the room it's in. Read live data from
 * `session.state` / `session.thread`; send commands with `session.command(…)`
 * (their effect comes back as events) or REST with [api].
 */
@Stable
class RoomPaneScope(
    val roomId: String,
    val session: RoomSession,
    val api: ChatApi,
    /** A DM: no Pessoas, no invites, "Buscar na conversa". */
    val isDm: Boolean,
    private val actions: RoomActions,
) {
    /** Opens a thread (and scrolls to [messageId]); on a phone the pane closes so the chat shows. */
    fun openThread(thread: String, messageId: Long? = null) = actions.openThread(thread, messageId)

    /** Leaves for another room (a DM from Pessoas). */
    fun openRoom(roomId: String, thread: String? = null) = actions.openRoom(roomId, thread)

    fun openProfile(who: String) = actions.openProfile(who)

    /** Switches to another pane by [RoomPane.id] (Doc → Tarefas). */
    fun openPane(id: String) = actions.openPane(id)

    fun close() = actions.closePane()

    /** The room's short toast ("Convite copiado", a refused command). */
    fun notify(text: String) = actions.notify(text)

    /** The same, from a string resource. */
    fun notify(@androidx.annotation.StringRes res: Int) = actions.notify(res)

    /**
     * [action] failed with no place on screen to say so: the room's snackbar, "Não deu para <ação>." (or a known
     * refusal's sentence, [cx.deco.android.features.chat.Warnings.text]) with [retry] as "Tentar de novo".
     */
    fun failed(error: Throwable?, @androidx.annotation.StringRes action: Int, retry: (() -> Unit)? = null) = actions.failed(error, action, retry)

    /** A thread menu's "Renomear thread" and read item ([RoomActions]). */
    fun canRenameThread(thread: String) = actions.canRenameThread(thread)
    fun renameThread(thread: String) = actions.renameThread(thread)
    val canMarkRead: Boolean get() = actions.canMarkRead()
    fun setThreadRead(thread: String, read: Boolean) = actions.setThreadRead(thread, read)
}

/**
 * The open room's [RoomActions], for what the room hosts outside a pane (the
 * chat opens Arquivos for a file card). null outside a room.
 */
val LocalRoomActions = androidx.compose.runtime.staticCompositionLocalOf<RoomActions?> { null }

/** The room screen's side of [RoomPaneScope]; a test or preview passes its own. */
interface RoomActions {
    fun openThread(thread: String, messageId: Long?)
    fun openRoom(roomId: String, thread: String?)
    fun openProfile(who: String)
    fun openPane(id: String)
    fun closePane()
    fun notify(text: String)
    fun notify(@androidx.annotation.StringRes res: Int) {}
    fun failed(error: Throwable?, @androidx.annotation.StringRes action: Int, retry: (() -> Unit)? = null) {}

    // The thread card's menu in the chat (web ThreadCards → ThreadMenu `actions.threadMenu`): copy, dismiss, kill.
    fun copyThreadLink(thread: String) {}
    fun dismissThread(thread: String, seenId: Long) {}
    fun killThread(thread: String) {}

    // A thread menu's "Renomear thread" and its one read item (deco.chat thread 04b8d09e msgs 6263, 6266; web ThreadMenu
    // `onrename`, `onread`): a row's long press, a card's.
    /** "Renomear thread" is offered for [thread] ([ThreadActions.canRename]). */
    fun canRenameThread(thread: String): Boolean = false
    /** Opens the room's "Renomear thread" dialog on [thread]. */
    fun renameThread(thread: String) {}
    /** The menus have a read item. */
    fun canMarkRead(): Boolean = false
    /** [thread] has something new for you (its row's bold): the read item says "Marcar como lida", else "… não lida". */
    fun threadUnread(thread: String): Boolean = false
    fun setThreadRead(thread: String, read: Boolean) {}
}

/**
 * A pane another track hasn't delivered yet: its button and title are real,
 * the content says it's coming. Each wave-2 track swaps its line in
 * [RoomPanes.all] for the real pane.
 */
class SoonPane(id: String, @StringRes title: Int, @DrawableRes icon: Int, slot: PaneSlot = PaneSlot.More) :
    RoomPane(id, title, icon, slot) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        Placeholder(stringResource(title), modifier.testTag(A11y.Pane.view(id) + ".soon"))
    }
}

/** Every pane the room offers, in the order of the bar and ⋮. */
object RoomPanes {
    /**
     * The registry. Bar panes show as buttons in this order, More panes as ⋮
     * items in this order. Wave-2 tracks: replace your `SoonPane(...)` line
     * with your pane object; add a new line for a pane iOS doesn't have.
     */
    val all: List<RoomPane> = listOf(
        // Track K (calls): the phone, first in the bar
        cx.deco.android.features.call.CallPane,
        // Track E (docs/tasks/decisions/reminders)
        DocPane,
        // chat.doc-canvas: the doc's canvas, a tab next to Doc and Equipe
        cx.deco.android.features.docs.CanvasPane,
        // Track B
        PeoplePane,
        // Your Inbox's "Seus agents", where other rooms have Pessoas (decocms/chat #1238)
        cx.deco.android.features.home.InboxAgentsPane,
        RoomSearchPane,
        // Track G (agents/sandboxes)
        cx.deco.android.features.agents.AgentsPane,
        cx.deco.android.features.agents.SandboxesPane,
        // Track E
        TasksPane,
        // Track F (files/pins/apps)
        FilesPane,
        AppsPane,
        PinsPane,
        // Track E
        DecisionsPane,
        RemindersPane,
    )

    fun byId(id: String?): RoomPane? = all.firstOrNull { it.id == id }

    /** What the bar and ⋮ offer in this room right now. Your Inbox has "Seus agents" instead of Pessoas. */
    fun available(
        state: RoomState,
        isDm: Boolean,
        panes: List<RoomPane> = all,
        isSmartInbox: Boolean = false,
        receiveOnly: Boolean = false,
    ): List<RoomPane> = panes.filter {
        if (receiveOnly) return@filter it === RoomSearchPane || it === FilesPane || it === AppsPane
        (if (isSmartInbox) it !== PeoplePane else it !== cx.deco.android.features.home.InboxAgentsPane) && it.available(state, isDm)
    }
}
