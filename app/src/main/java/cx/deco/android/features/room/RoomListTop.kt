package cx.deco.android.features.room

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.IconButton
import cx.deco.android.features.home.ListFilter
import cx.deco.android.features.home.HomeFabButton
import cx.deco.android.features.home.NewThreadLauncherSheet
import cx.deco.android.features.home.NewThreadTarget
import cx.deco.android.features.home.ListPills
import cx.deco.android.features.home.ListRowFacts
import cx.deco.android.features.home.Pill
import cx.deco.android.features.home.RoomPill

/**
 * A room's threads under the top bar, version B (web room-sidebar InboxList + list-pills, decocms/chat#1564): the pills'
 * facts, filter and numbers over [PhoneThreads] rows, pure so they can be tested.
 */
object RoomPills {
    /**
     * web InboxList `facts`: unread when bold, waiting on you when something there asks you (not done, not dismissed),
     * open when not done.
     */
    fun facts(row: PhoneThreads.Row, waiting: Set<String> = emptySet(), dismissed: Set<String> = emptySet()): ListRowFacts {
        val done = row.epic.isDone
        return ListRowFacts(
            at = row.at,
            unread = row.unread,
            waitsOnYou = !done && row.epic.id !in dismissed && row.epic.id in waiting,
            open = !done,
        )
    }

    /**
     * The rows a pill draws (web InboxList): Pra você's rows ([mine]) or every thread ([all]) through the pill's filter
     * (Não lidas: every thread that is unread), newest first; [open] (the thread on screen) is never left out. Fixados
     * draws the pins, not rows.
     */
    fun rows(pill: RoomPill, mine: List<PhoneThreads.Row>, all: List<PhoneThreads.Row>, open: String): List<PhoneThreads.Row> =
        when (pill) {
            RoomPill.Pins -> emptyList()
            else -> ListPills.arrange(if (pill == RoomPill.You) mine else all, ListPills.roomFilter(pill), { facts(it) }) { it.epic.id == open }
        }

    /** The number on Não lidas (web `listCounts(whole.rows)`): the room's threads that are unread. */
    fun unread(all: List<PhoneThreads.Row>): Int = ListPills.counts(all) { facts(it) }.unread

    /** The pill a room shows: the picked one when the room has it (a phone has no Fixados), else Todas (web `active`). */
    fun active(picked: RoomPill, pins: Boolean): RoomPill =
        if (picked in ListPills.roomPills(pins)) picked else RoomPill.All
}

/** The row of a room's pills (web InboxList `pillRow`): Pra você, Todas, Não lidas N and, wide, Fixados. */
@Composable
internal fun RoomPillRow(active: RoomPill, pins: Boolean, unread: Int, onPick: (RoomPill) -> Unit) {
    val labels = mapOf(
        RoomPill.You to stringResource(R.string.threads_panel_for_you),
        RoomPill.All to stringResource(R.string.threads_panel_all),
        RoomPill.Unread to stringResource(R.string.listpills_unread),
        RoomPill.Pins to stringResource(R.string.listpills_pins),
    )
    cx.deco.android.features.home.ListPills(
        ListPills.roomPills(pins).map { Pill(it, it.key, labels.getValue(it), if (it == RoomPill.Unread) unread else 0) },
        active,
        onPick,
        Modifier.padding(bottom = Spacing.sm),
    )
}

/**
 * A room's top bar (web ListTopBar in room-sidebar InboxList): the room's search, always open and the bar's whole width
 * ([RoomSearchField], with its person filter; words in it put the results in the list's place), then + when you are a
 * member: Nova thread in this room ([RoomNewThread]).
 */
@Composable
internal fun RoomTopBar(
    search: RoomSearchModel,
    searchState: RoomSearchModel.State,
    state: RoomState,
    session: RoomSession,
    onCreated: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoomSearchField(
            search, searchState, state,
            placeholder = stringResource(R.string.listpills_search),
            modifier = Modifier.weight(1f).padding(start = Spacing.screen, end = Spacing.xs, top = Spacing.md, bottom = Spacing.sm),
            tag = A11y.ListPills.SEARCH,
        )
        RoomNewThread(state, session, onCreated, Modifier.padding(end = Spacing.sm))
    }
}

/**
 * The room's + when you are a member (web RoomNewThread, decocms/chat#1572): "Nova thread" with the room fixed; the
 * room's own commands make the thread and it opens in the room. The top bar's icon, or on a phone ([fab]) the phone
 * home's floating + ([HomeFabButton], web RoomNewThread `fab`, Gimenes df22340d msg 5184).
 */
@Composable
internal fun RoomNewThread(
    state: RoomState,
    session: RoomSession,
    onCreated: (String) -> Unit,
    modifier: Modifier = Modifier,
    fab: Boolean = false,
) {
    var creating by remember { mutableStateOf(false) }
    val member = state.me != null && state.me in state.members
    if (!member) return
    val label = stringResource(R.string.listpills_new_thread)
    if (fab) {
        HomeFabButton(onClick = { creating = true }, label = label, modifier = modifier.testTag(A11y.ListPills.NEW))
    } else {
        IconButton(onClick = { creating = true }, modifier = modifier.testTag(A11y.ListPills.NEW)) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = label, modifier = Modifier.size(IconSize.md))
        }
    }
    if (creating) {
        NewThreadLauncherSheet(
            target = remember(session, state.title) { NewThreadTarget.Room(session.roomId, state.title, session, onOpen = onCreated) },
            books = emptyList(),
            onScreen = session.roomId,
            onOpenThread = { _, thread -> onCreated(thread) },
            onDismiss = { creating = false },
        )
    }
}

/** Fixados in the list's place has nothing (wide). */
@Composable
internal fun NoPins() {
    Text(
        stringResource(R.string.listpills_no_pins),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg).testTag(A11y.ListPills.EMPTY),
    )
}

/** A pill with nothing under it (web InboxList's empty line for Não lidas). */
@Composable
internal fun PillEmpty(filter: ListFilter) {
    Text(
        stringResource(if (filter == ListFilter.Unread) R.string.listpills_empty_unread else R.string.threads_panel_empty_all),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg).testTag(A11y.ListPills.EMPTY),
    )
}
