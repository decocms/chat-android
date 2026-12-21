package cx.deco.android.features.room

import cx.deco.android.features.onboarding.tourTarget
import cx.deco.android.designsystem.rowSlide
import cx.deco.android.designsystem.rememberRowSlide
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.ThreadBold
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.StateBadge
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.features.home.AgentTile
import cx.deco.android.features.home.ListView
import cx.deco.android.features.home.ListShow
import cx.deco.android.features.home.ListViewActiveLine
import cx.deco.android.features.home.ListViewButton
import cx.deco.android.features.home.ListViewEmpty
import cx.deco.android.features.home.ListViews
import cx.deco.android.features.home.rememberListView
import cx.deco.android.features.home.RowFacts

/**
 * The phone's threads panel (web #1481, deco.chat msgs 3364, 3381): the foot bar's Threads opens the room's threads in
 * the chat's place, under the top bar ("Threads", the room under it), and the foot bar stays with Threads open. The rows
 * are the home's thread rows, 16 dp in, on the page's background. On top, the room's main conversation, then one
 * full-width segmented control, 44 dp: Pra você | Todas. No "Não lidas" toggle (web
 * conversationOrder: the newest first, unread or not) and no Fixados on a phone; ⇅ "Ordenar e mostrar" after the tabs (ListViewButton) filters and orders it. The list loads as it scrolls: a page at a time from the
 * room's local copy, with no "Mostrar mais" click; with nothing left the list's foot is gone, so it never loops. A tap on
 * a row opens that thread (the caller closes the panel). A long press: done / reopen, the link and, for who may, delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadsPanel(
    model: RoomModel,
    state: RoomState,
    roomTitle: String,
    thread: String,
    me: Me?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // onboarding.tour: the room's topics are the tour's "topics" stop.
    @Suppress("NAME_SHADOWING") val modifier = modifier.tourTarget("topics")
    if (!state.loaded) {
        ThreadsSkeleton(modifier)
        return
    }
    val roomId = model.roomId
    val book = me?.books?.firstOrNull { it.id == roomId }
    val context = LocalContext.current
    val origin = LocalAppContainer.current.api.origin.toString()
    // room-sidebar.tabs (web InboxList `picked`, `landed`): the room opens on the chip you last picked, or on Todas when
    // Pra você has nothing, decided once per room when its read is in; a later change does not move you.
    var landed by rememberSaveable(roomId) { mutableStateOf<Boolean?>(null) }
    val chip = landed ?: RoomForYou.picked
    fun pick(mine: Boolean) {
        RoomForYou.picked = mine
        landed = mine
    }
    var pages by rememberSaveable(roomId, chip) { mutableIntStateOf(1) }
    var preview by remember { mutableStateOf<Int?>(null) }

    val activity by LocalAppContainer.current.me.activity.collectAsStateWithLifecycle()
    val sending = remember(activity, roomId) { PhoneThreads.sending(activity, roomId) }
    // Pra você follows the server (RoomForYou, web RoomScene `roomInbox`): it reads again ~2 s after this room's waits
    // change; the room's copy previews a page per page scrolled while the server's scope is incomplete.
    val scope by model.forYou.state.collectAsStateWithLifecycle()
    val waits = remember(me, roomId) { RoomForYou.waitsSignature(me, roomId) }
    LaunchedEffect(waits) { model.forYou.waitsChanged(waits) }
    val previewPages = if (chip) pages else 1
    val tab = remember(state, me, sending, scope, previewPages) {
        RoomForYou.tab(state, me, roomId, scope, RoomForYou.PAGE * previewPages, sending)
    }
    val mine = tab.rows
    val all = remember(state, me, sending) { PhoneThreads.all(state, me, roomId, sending) }
    val waitLanding = RoomForYou.landingWaits(scope, mine.size)
    LaunchedEffect(roomId, waitLanding) { if (!waitLanding && landed == null) landed = RoomForYou.landing(RoomForYou.picked, mine.size) }
    val forYou = landed ?: chip
    // ⇅ "Ordenar e mostrar" (per person, per room): the filter and the order over the tab's rows, newest first by default.
    val listView = rememberListView(ListViews.room(roomId), me?.email ?: state.me)
    val arranged = remember(mine, all, forYou, listView.view, state, me, thread) {
        PhoneThreads.arrange(if (forYou) mine else all, listView.view, state, me, roomId, thread)
    }
    // decocms/chat#1523: the open thread keeps the place it was drawn at, read or not, until another one opens.
    val rows = model.hold.rows(thread, if (forYou) "mine" else "all", arranged, all)
    val shown = rows.take(PhoneThreads.PAGE * pages)
    // inbox.send-to-top (web flipList.ts in room-sidebar InboxList): a thread with news slides to the top; the other
    // tab or another room is drawn in place.
    val slide = rememberRowSlide(roomId, forYou)

    LazyColumn(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag(A11y.Room.THREADS_PANEL)) {
        item(key = "main") {
            PanelRow(
                title = roomTitle,
                preview = stringResource(R.string.room_main_conversation),
                time = null,
                unread = MAIN_THREAD in state.unreadThreads,
                selected = thread == MAIN_THREAD,
                badge = RoomShell.badge(me, roomId, MAIN_THREAD),
                id = MAIN_THREAD,
                face = { RoomIcon(roomId, roomTitle, book?.icon, book?.tint, size = AvatarSize.row) },
                onClick = { onOpen(MAIN_THREAD) },
            )
        }
        item(key = "tabs") {
            val labels = listOf(
                stringResource(R.string.threads_panel_for_you) to mine.size,
                stringResource(R.string.threads_panel_all) to all.size,
            )
            Row(
                Modifier.fillMaxWidth().padding(end = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SingleChoiceSegmentedButtonRow(
                    Modifier.weight(1f).padding(start = Spacing.screen, end = Spacing.xs, top = Spacing.md, bottom = Spacing.md).height(44.dp)
                        .testTag(A11y.Room.THREAD_TABS),
                ) {
                    labels.forEachIndexed { i, (label, count) ->
                        val on = (i == 0) == forYou
                        SegmentedButton(
                            selected = on,
                            onClick = { pick(i == 0) },
                            shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                            icon = {},
                            modifier = Modifier.height(44.dp).testTag(A11y.Room.tab(if (i == 0) "mine" else "all")),
                        ) {
                            Text("$label $count", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                // ⇅ after the tabs: the header's last icon here (this header has no search).
                ListViewButton(listView)
            }
        }
        if (!listView.view.isDefault) item(key = "listView") { ListViewActiveLine(listView) }
        if (rows.isEmpty() && listView.view.show != ListShow.All && (if (forYou) mine else all).isNotEmpty()) {
            item(key = "empty") { ListViewEmpty(listView) }
        } else if (rows.isEmpty() && forYou && !RoomForYou.failed(scope)) {
            // web InboxList `data-inbox-empty="you"`: nothing waits on you here; "N threads abertas" goes to Todas.
            item(key = "empty") {
                val open = RoomForYou.openCount(all)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.lg).testTag(A11y.Room.THREADS + ".emptyYou"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text(
                        stringResource(R.string.threads_panel_empty_for_you),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (open > 0) {
                        val label = if (open == 1) stringResource(R.string.threads_open_one) else stringResource(R.string.threads_open_many, open)
                        TextButton(onClick = { pick(false) }, modifier = Modifier.testTag(A11y.Room.THREADS + ".openThreads")) { Text(label) }
                    }
                }
            }
        } else if (rows.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(
                        when {
                            // web InboxList: a failed read with nothing to draw says so (the button is at the foot).
                            forYou && RoomForYou.failed(scope) -> R.string.threads_for_you_failed
                            forYou -> R.string.threads_panel_empty_for_you
                            else -> R.string.threads_panel_empty_all
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg),
                )
            }
        }
        items(shown.size, key = { shown[it].epic.id }) { i ->
            val row = shown[i]
            Box(rowSlide(slide)) { EpicPanelRow(
                row = row,
                state = state,
                selected = thread == row.epic.id,
                onOpen = { onOpen(row.epic.id) },
                onStatus = { model.setStatus(row.epic.id, it) },
                onCopyLink = {
                    copyText(context, RoomShell.threadLink(origin, roomId, row.epic.id))
                    model.notify(R.string.link_copied)
                },
                // web ThreadMenu `ondismiss`: right after the link, as on the web.
                canDismiss = ThreadActions.canDismiss(state, row.epic),
                onDismiss = { model.dismiss(row.epic.id, ThreadActions.dismissSeenId(state, row.epic.id), row.at) },
                canKill = ThreadActions.canKill(row.epic, state.me),
                onKill = { model.kill(row.epic.id, ThreadActions.VIA_MENU) },
            ) }
        }
        // The list's foot (web `data-inbox-more`): composed when it scrolls near, it grows the list by a page of the
        // room's local copy. Each page is a new key, so a short list fills the screen; with no next page it is gone.
        // Pra você: then more of the room's copy (the preview grows by a page), then the server's next page (web
        // InboxList `nextPage`).
        val localNext = shown.size < rows.size || (forYou && tab.localMore)
        if (forYou && RoomForYou.failed(scope)) {
            // web InboxList: the read failed, "Tentar de novo" reads again (RoomScene `retry` → roomInbox.refresh).
            item(key = "retry") {
                Box(Modifier.fillMaxWidth().padding(vertical = Spacing.sm), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { model.forYou.refresh() }, modifier = Modifier.testTag(A11y.Room.RETRY_FOR_YOU)) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        } else if (localNext || (forYou && scope.next != null)) {
            item(key = "more") {
                LaunchedEffect(pages, forYou, scope.next, scope.phase) { if (localNext) pages++ else model.forYou.more() }
                Box(Modifier.fillMaxWidth().height(32.dp).testTag(A11y.Room.MORE_THREADS), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }
        }
        // room-sidebar.suggestions: @vibe's suggestions under the list.
        if (state.suggestions.isNotEmpty()) {
            item(key = "suggestions") { SectionTitle(stringResource(R.string.suggestions_title)) }
            itemsIndexed(state.suggestions, key = { i, s -> "s$i:${s.title}" }) { i, s ->
                PanelRow(
                    title = s.title,
                    preview = stringResource(R.string.suggestion_badge),
                    time = null,
                    id = "suggestion.$i",
                    tag = A11y.Room.suggestion(i),
                    face = {
                        Box(Modifier.size(AvatarSize.row), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_room_sparkles), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = { preview = i },
                )
            }
        }
    }

    val index = preview
    val suggestion = index?.let { state.suggestions.getOrNull(it) }
    if (index != null && suggestion != null) {
        DecoSheet(onDismiss = { preview = null }) {
            SuggestionPreview(
                suggestion,
                onAccept = { model.answer(index, suggestion, accept = true); close() },
                onDismiss = { model.answer(index, suggestion, accept = false); close() },
            )
        }
    }
}

/**
 * The room's thread lists (web InboxList, inbox.ts inboxView): the phone's panel and the wide sidebar (ThreadsList) both
 * read them. Pure, so the order and the filter can be tested.
 */
object PhoneThreads {
    /** One page of the list (web INBOX_PAGE grows the preview a page at a time). */
    const val PAGE = 20

    data class Row(
        val epic: Epic,
        val unread: Boolean,
        val at: Double,
        val badge: StateBadge.Mark?,
    )

    private fun ms(ts: Double) = if (ts in 1.0..1e12) ts * 1000 else ts

    /**
     * inbox.send-to-top in the room (web inboxRows `sending`): this room's threads you just sent in, thread → when (ms),
     * from the home's send activity (MeRepository.sent, SentActivity): a send, or a "Tentar de novo".
     */
    fun sending(activity: Map<String, Double>, roomId: String): Map<String, Double> {
        val prefix = "$roomId/"
        return activity.entries.filter { it.key.startsWith(prefix) }.associate { it.key.removePrefix(prefix) to it.value }
    }

    private fun rows(state: RoomState, me: Me?, roomId: String, epics: List<Epic>, sending: Map<String, Double>): List<Row> {
        val latest = HashMap<String, Double>(sending)
        for (m in state.byId.values) latest[m.thread] = maxOf(latest[m.thread] ?: 0.0, ms(m.ts))
        return epics.map { epic ->
            val badge = RoomShell.badge(me, roomId, epic.id)
            Row(
                epic = epic,
                // ThreadBold, as every list: the room knows whether you saw the thread's newest line (web facts.ts readId).
                unread = ThreadBold.bold(
                    red = me?.threadCount(roomId, epic.id) ?: 0,
                    lastId = 1L,
                    readId = if (epic.id in state.unreadThreads) 0L else 1L,
                    dismissed = epic.id in state.dismissedThreads,
                ),
                at = maxOf(ms(epic.created), latest[epic.id] ?: 0.0),
                badge = badge,
            )
        }.sortedWith(conversationOrder)
    }

    /**
     * What the ⇅ menu knows of a thread ([ListViews.arrange]): notified = a red number or an @ (as web InboxList's
     * notifiedFirst, decocms/chat#1545: a done or dismissed thread has none); waits on you = notified or a wait of yours
     * there ([RoomForYou.waiting]); you wrote last = the room's last message in it is yours; done = [Epic.isDone].
     */
    fun facts(row: Row, state: RoomState, me: Me?, roomId: String, waiting: Set<String>, lastBy: Map<String, String>): RowFacts {
        val id = row.epic.id
        val quiet = row.epic.isDone || id in state.dismissedThreads
        val notified = !quiet && ((me?.threadCount(roomId, id) ?: 0) > 0 || row.badge != null)
        return RowFacts(
            waitsOnYou = notified || (!quiet && id in waiting),
            youWroteLast = state.me != null && lastBy[id] == state.me,
            notified = notified,
            done = row.epic.isDone,
        )
    }

    /** Who wrote each thread's last message (not deleted) in the room's copy: thread → author. */
    fun lastAuthors(state: RoomState): Map<String, String> {
        val last = HashMap<String, cx.deco.android.core.chat.Message>()
        for (m in state.byId.values) {
            if (m.deleted) continue
            val had = last[m.thread]
            if (had == null || m.id > had.id) last[m.thread] = m
        }
        return last.mapValues { it.value.author }
    }

    /** The room's rows as [view] shows them ([ListViews.arrange]); [open] (the thread on screen) is never left out. */
    fun arrange(rows: List<Row>, view: ListView, state: RoomState, me: Me?, roomId: String, open: String): List<Row> {
        if (view.isDefault) return rows
        val waiting = RoomForYou.waiting(me, roomId)
        val lastBy = lastAuthors(state)
        return ListViews.arrange(rows, view, ListViews.room(roomId), { facts(it, state, me, roomId, waiting, lastBy) }) { it.epic.id == open }
    }

    /** web conversationOrder: the latest activity first, unread or not (the home's rule, HomeLogic.kt; decocms/chat#1523). ⇅ may order them otherwise ([arrange]). */
    val conversationOrder = cx.deco.android.features.home.conversationOrder<Row> { it.at }

    /**
     * The room's own copy of Pra você: the open threads that are yours (you own one of its tasks or it), wait on you,
     * or you wrote in, but the ones you dismissed. Since the tab follows the server (RoomForYou.tab), this is only its
     * preview while the server's scope is incomplete, before its first read or when it fails.
     */
    fun forYou(state: RoomState, me: Me?, roomId: String, sending: Map<String, Double> = emptyMap()): List<Row> {
        val email = state.me
        val wrote = state.byId.values.asSequence().filter { !it.deleted && email != null && it.author == email }.map { it.thread }.toSet()
        val waiting = RoomForYou.waiting(me, roomId)
        val epics = state.epics.filter { e ->
            !e.isDone && !e.archived && e.id !in state.dismissedThreads &&
                (e.owner == email || e.tasks.any { it.owner == email } || e.id in wrote || e.id in waiting)
        }
        return rows(state, me, roomId, epics, sending)
    }

    /** Todas: every thread of the room; a done one stays, muted. */
    fun all(state: RoomState, me: Me?, roomId: String, sending: Map<String, Double> = emptyMap()): List<Row> =
        rows(state, me, roomId, state.epics.filter { !it.archived }, sending)

    /** The open thread's row and the place it was drawn at when it opened (web room-sidebar/inbox.ts `HeldRow`). */
    data class Held(val id: String, val index: Int)

    /**
     * web `heldPlace` (decocms/chat#1523; Gui, thread 000df478: a clicked thread never leaves the list): the place the
     * open thread had in the list as last drawn ([drawn]) when it opened, kept while it stays open. Main: none.
     */
    fun heldPlace(held: Held?, open: String, drawn: List<Row>): Held? {
        if (open.isEmpty() || open == MAIN_THREAD) return null
        if (held?.id == open) return held
        val index = drawn.indexOfFirst { it.epic.id == open }
        return if (index < 0) null else Held(open, index)
    }

    /**
     * web `heldRow`: the tab's [rows] with the open one at its held place, also when Pra você would leave it out now
     * (reading it, it no longer waits on you). [all] is every row of the room.
     */
    fun heldRow(rows: List<Row>, all: List<Row>, held: Held?): List<Row> {
        val row = held?.let { h -> all.firstOrNull { it.epic.id == h.id } } ?: return rows
        val out = rows.filter { it.epic.id != row.epic.id }.toMutableList()
        out.add(minOf(held.index, out.size), row)
        return out
    }

    /**
     * The room's lists (the phone's panel, the wide sidebar) as drawn: the open thread keeps its place until another
     * thread or main opens (web InboxList `held`, `drawn`). [tab] is the chip; a place is taken from the same chip only.
     */
    class Hold {
        private var held: Held? = null
        private var drawn: Pair<String, List<Row>>? = null

        fun rows(open: String, tab: String, rows: List<Row>, all: List<Row>): List<Row> {
            held = heldPlace(held, open, drawn?.takeIf { it.first == tab }?.second.orEmpty())
            return heldRow(rows, all, held).also { drawn = tab to it }
        }
    }
}

/** A done thread's face (web InboxRow `opacity-45`). */
internal const val DONE_FACE_ALPHA = 0.45f

/**
 * room-sidebar.thread-row: whoever opened the thread (web inbox.ts `creator`: the owner, else the first message's
 * author; an agent's tile when an agent opened it); a done thread's at 45% (web InboxRow). The phone's panel and the
 * wide sidebar draw it.
 */
@Composable
internal fun OpenerFace(epic: Epic, state: RoomState, size: androidx.compose.ui.unit.Dp) {
    val first = state.messages(epic.id).firstOrNull()
    val who = epic.owner ?: first?.author.orEmpty()
    Box(Modifier.alpha(if (epic.isDone) DONE_FACE_ALPHA else 1f)) {
        if (first?.isAgent == true) {
            AgentTile(first.via ?: first.agentKind.orEmpty(), size)
        } else {
            Avatar(who, state.displayName(who), size = size, photoVersion = state.avatars[who])
        }
    }
}

@Composable
private fun EpicPanelRow(
    row: PhoneThreads.Row,
    state: RoomState,
    selected: Boolean,
    onOpen: () -> Unit,
    onStatus: (String) -> Unit,
    onCopyLink: () -> Unit,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    canKill: Boolean,
    onKill: () -> Unit,
) {
    val epic = row.epic
    var menu by remember { mutableStateOf(false) }
    val last = state.messages(epic.id).lastOrNull { !it.deleted && it.text.isNotBlank() }
    val you = stringResource(R.string.home_you)
    val preview = when {
        last != null -> {
            val name = when {
                last.isAgent -> last.agentName ?: "agent"
                last.author == state.me -> you
                else -> state.displayName(last.author).substringBefore(' ')
            }
            "$name: ${stripMarkdownForPreview(last.text)}"
        }
        epic.tasks.isNotEmpty() -> stringResource(R.string.thread_tasks_progress, epic.tasksDone, epic.tasks.size)
        else -> ""
    }
    Box {
        PanelRow(
            title = epic.title,
            preview = preview,
            time = row.at.takeIf { it > 0 },
            unread = row.unread,
            selected = selected,
            badge = row.badge,
            muted = epic.isDone,
            id = epic.id,
            face = { OpenerFace(epic, state, AvatarSize.row) },
            onClick = onOpen,
            onLongClick = { menu = true },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.testTag(A11y.Room.threadMenu(epic.id))) {
            if (epic.isDone) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.thread_reopen)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_room_undo), contentDescription = null) },
                    onClick = { menu = false; onStatus("todo") },
                )
            } else {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.thread_mark_done)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_room_check_circle), contentDescription = null) },
                    onClick = { menu = false; onStatus("done") },
                    modifier = Modifier.testTag(A11y.Room.threadDone(epic.id)),
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.thread_copy_link)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_room_link), contentDescription = null) },
                onClick = { menu = false; onCopyLink() },
            )
            if (canDismiss) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.threads_inbox_dismiss)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_room_bell_off), contentDescription = null) },
                    onClick = { menu = false; onDismiss() },
                    modifier = Modifier.testTag(A11y.Room.dismissThread(epic.id)),
                )
            }
            if (canKill) {
                HorizontalDivider()
                val danger = MaterialTheme.colorScheme.error
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.thread_kill)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_chat_delete), contentDescription = null) },
                    onClick = { menu = false; onKill() },
                    colors = MenuDefaults.itemColors(textColor = danger, leadingIconColor = danger),
                    modifier = Modifier.testTag(A11y.Room.killThread(epic.id)),
                )
            }
        }
    }
}

/**
 * The home's thread row (web InboxRow): a 48 dp face, then the title (bold when unread) and the time on line 1, the
 * preview and the red badge on line 2; 16 dp in from the edges.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PanelRow(
    title: String,
    preview: String,
    time: Double?,
    id: String,
    face: @Composable () -> Unit,
    onClick: () -> Unit,
    unread: Boolean = false,
    selected: Boolean = false,
    badge: StateBadge.Mark? = null,
    muted: Boolean = false,
    tag: String = A11y.Room.thread(id),
    onLongClick: (() -> Unit)? = null,
) {
    val gray = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = Spacing.screen, vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        face()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (muted) gray else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (time != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        RelativeTime.rowAgo(time),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (unread) MaterialTheme.colorScheme.onSurface else gray,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = gray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (badge != null) ThreadBadge(badge, id)
            }
        }
    }
}
