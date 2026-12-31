package cx.deco.android.features.room

import cx.deco.android.features.onboarding.tourTarget
import cx.deco.android.designsystem.rowSlide
import cx.deco.android.designsystem.rememberRowSlide
import cx.deco.android.features.chat.DraftMark
import androidx.compose.ui.text.buildAnnotatedString
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.layout.height
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Pin
import cx.deco.android.features.pins.rememberOpenPin
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.Suggestion
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.core.ui.Badges
import cx.deco.android.core.ui.StateBadge
import androidx.compose.ui.res.pluralStringResource
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.features.home.ListPills
import cx.deco.android.features.home.RoomPill

/**
 * The room's threads on a wide screen (room-sidebar.*, web Sidebar + InboxList), version B (decocms/chat#1564): the top
 * bar (the room's search, always open, and + Nova thread, [RoomTopBar]), then the pills Pra você · Todas · Não lidas N ·
 * Fixados ([RoomPillRow]; done threads stay in Todas, muted; Fixados draws the room's pins in the list's place, there
 * is no pin button), then the room itself and the threads by their latest activity alone, unread or not (web
 * conversationOrder, decocms/chat#1523, PhoneThreads; a thread you just sent in goes up at once), and @vibe's
 * suggestions. No sort (the ⇅ menu is gone). The list grows a page at a time as it scrolls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadsList(
    model: RoomModel,
    state: RoomState,
    roomTitle: String,
    thread: String,
    me: Me?,
    /** The room's panes' scope: its search (the top bar's field) opens a hit's message as the search pane does. */
    pane: RoomPaneScope,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // onboarding.tour: the room's topics are the tour's "topics" stop.
    @Suppress("NAME_SHADOWING") val modifier = modifier.tourTarget("topics")
    val roomId = model.roomId
    // room-sidebar.tabs (RoomForYou.landing): the room opens on the pill you last picked, Pra você by default, also when
    // Pra você is empty (its empty state points to Todas); a pill you pick here follows you to the next room.
    var chip by rememberSaveable(roomId) { mutableStateOf(RoomForYou.landing()) }
    fun pick(pill: RoomPill) {
        RoomForYou.picked = pill
        chip = pill
    }
    val search = rememberRoomSearch(pane)
    val searchState by search.state.collectAsStateWithLifecycle()
    var pages by rememberSaveable(roomId, chip) { mutableIntStateOf(1) }
    var preview by remember { mutableStateOf<Int?>(null) }
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val origin = container.api.origin.toString()
    val book = me?.books?.firstOrNull { it.id == roomId }
    val companyIcons by LocalAppContainer.current.api.companyIcons.collectAsStateWithLifecycle()
    val roomIcon = cx.deco.android.core.chat.RoomIcons.version(roomId, book, companyIcons)
    // pins.list: the same as a tap in Fixados (features/pins).
    val openPin = rememberOpenPin(roomId, state.files, { state.displayName(it) }, model::openPane, model::notify)
    // room-sidebar.draft-row: the threads with an unsent draft here, but the open one (web Sidebar `unsent`).
    val unsent = DraftMark.unsent(roomId, thread)
    val activity by container.me.activity.collectAsStateWithLifecycle()

    if (!state.loaded) {
        ThreadsSkeleton(modifier)
        return
    }
    val sending = remember(activity, roomId) { PhoneThreads.sending(activity, roomId) }
    // Pra você follows the server (RoomForYou, web RoomScene `roomInbox`): it reads again ~2 s after this room's waits
    // change; the room's copy previews a page per page scrolled while the server's scope is incomplete.
    val scope by model.forYou.state.collectAsStateWithLifecycle()
    val waits = remember(me, roomId) { RoomForYou.waitsSignature(me, roomId) }
    LaunchedEffect(waits) { model.forYou.waitsChanged(waits) }
    val previewPages = if (chip == RoomPill.You) pages else 1
    val tab = remember(state, me, sending, scope, previewPages) {
        RoomForYou.tab(state, me, roomId, scope, RoomForYou.PAGE * previewPages, sending)
    }
    val mine = tab.rows
    val all = remember(state, me, sending) { PhoneThreads.all(state, me, roomId, sending) }
    val active = RoomPills.active(chip, pins = true)
    val forYou = active == RoomPill.You
    // The pill's filter over its rows, newest first (web list-pills arrangeList); the open thread is never left out.
    val arranged = remember(mine, all, active, thread) { RoomPills.rows(active, mine, all, thread) }
    val unreadCount = remember(all) { RoomPills.unread(all) }
    // decocms/chat#1523: the open thread keeps the place it was drawn at, read or not, until another one opens.
    val rows = model.hold.rows(thread, active.key, arranged, all)
    val shown = rows.take(PhoneThreads.PAGE * pages)
    // inbox.send-to-top (web flipList.ts in room-sidebar InboxList): a thread with news slides to the top; the other
    // tab or another room is drawn in place.
    val slide = rememberRowSlide(roomId, active)
    val searching = searchState.query.isNotBlank() || searchState.from != null
    Column(modifier.fillMaxWidth()) {
    RoomTopBar(search, searchState, state, model.session, onCreated = { onOpen(it) })
    if (!searching) RoomPillRow(active, pins = true, unread = unreadCount, onPick = ::pick)
    LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag(A11y.Room.THREADS + ".list")) {
        // The search's words put its results in the list's place (web ListTopBar `value`).
        if (searching) {
            roomSearchResults(search, searchState, state, pane::openThread)
            return@LazyColumn
        }
        // room-sidebar.header: the room's own row opens the main conversation.
        item(key = "main") {
            ThreadRow(
                title = roomTitle,
                subtitle = stringResource(R.string.room_main_conversation),
                leading = { RoomIcon(roomId, roomTitle, roomIcon, book?.tint, size = AvatarSize.sm) },
                unread = MAIN_THREAD in state.unreadThreads,
                selected = thread == MAIN_THREAD,
                badge = RoomShell.badge(me, roomId, MAIN_THREAD),
                id = MAIN_THREAD,
                onClick = { onOpen(MAIN_THREAD) },
            )
        }
        if (active == RoomPill.Pins) {
            // Fixados: the room's pinned items in the list's place (web InboxList `active === "pins"`).
            if (state.pins.isEmpty()) item(key = "noPins") { NoPins() }
            uniqueItems(state.pins, key = { "pin:${it.id}" }) { pin -> PinLine(pin, state.files, openPin) }
            return@LazyColumn
        }
        if (rows.isEmpty() && active == RoomPill.Unread) {
            item(key = "empty") { PillEmpty(ListPills.roomFilter(active)) }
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
                        TextButton(onClick = { pick(RoomPill.All) }, modifier = Modifier.testTag(A11y.Room.THREADS + ".openThreads")) { Text(label) }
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
        uniqueItems(shown, key = { it.epic.id }) { row ->
            val epic = row.epic
            EpicRow(
                modifier = rowSlide(slide),
                row = row,
                state = state,
                roomId = roomId,
                roomTitle = roomTitle,
                roomIcon = book?.icon,
                selected = thread == epic.id,
                draft = unsent[epic.id],
                onOpen = { onOpen(epic.id) },
                onStatus = { model.setStatus(epic.id, it) },
                onCopyLink = {
                    copyText(context, RoomShell.threadLink(origin, roomId, epic.id))
                    model.notify(R.string.link_copied)
                },
                // web ThreadMenu `ondismiss`: right after the link, as on the web.
                canDismiss = ThreadActions.canDismiss(state, epic),
                onDismiss = { model.dismiss(epic.id, ThreadActions.dismissSeenId(state, epic.id), row.at) },
                canKill = ThreadActions.canKill(epic, state.me),
                onKill = { model.kill(epic.id, ThreadActions.VIA_MENU) },
                onRename = if (pane.canRenameThread(epic.id)) ({ pane.renameThread(epic.id) }) else null,
                onRead = if (pane.canMarkRead) ({ read -> pane.setThreadRead(epic.id, read) }) else null,
            )
        }
        // The list's foot (web `data-inbox-more`): composed when it scrolls near, it grows the list by a page.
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
                ThreadRow(
                    title = s.title,
                    subtitle = stringResource(R.string.suggestion_badge),
                    leading = { Icon(painterResource(R.drawable.ic_room_sparkles), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.md)) },
                    id = "suggestion.$i",
                    tag = A11y.Room.suggestion(i),
                    onClick = { preview = i },
                )
            }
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


/** Puts [text] on the clipboard (a thread's link, here and in the room bar's ⋮). */
internal fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("deco.chat", text))
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = Spacing.xl, top = Spacing.xl, bottom = Spacing.xs),
    )
}

/**
 * room-sidebar.thread-row: the room and the opener (OpenerFace, 45% when done), the title (bold when unread, muted when done),
 * "d/n tarefas" with its bar or the last line, the red badge; a long press opens the thread menu
 * (room-sidebar.thread-menu).
 */
@Composable
internal fun EpicRow(
    modifier: Modifier,
    row: PhoneThreads.Row,
    state: RoomState,
    roomId: String,
    roomTitle: String,
    roomIcon: Double?,
    selected: Boolean,
    draft: String?,
    onOpen: () -> Unit,
    onStatus: (String) -> Unit,
    onCopyLink: () -> Unit,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    canKill: Boolean,
    onKill: () -> Unit,
    /** "Renomear thread" (ThreadActions.canRename); null = not offered. */
    onRename: (() -> Unit)? = null,
    /** The one read item: "Marcar como lida" when [PhoneThreads.Row.unread], else "Marcar como não lida"; null = none. */
    onRead: ((read: Boolean) -> Unit)? = null,
) {
    val epic = row.epic
    var menu by remember { mutableStateOf(false) }
    val subtitle = if (epic.tasks.isNotEmpty()) {
        stringResource(R.string.thread_tasks_progress, epic.tasksDone, epic.tasks.size)
    } else {
        state.messages(epic.id).lastOrNull { !it.deleted && it.text.isNotBlank() }?.let { m ->
            "${state.displayName(m.author).substringBefore(' ')}: ${cx.deco.android.core.chat.stripMarkdownForPreview(m.text)}"
        }
    }
    Box(modifier) {
        ThreadRow(
            title = epic.title,
            subtitle = subtitle,
            leading = { OpenerFace(epic, state, roomId, roomTitle, roomIcon, selected, AvatarSize.sm) },
            unread = row.unread,
            selected = selected,
            draft = draft,
            badge = row.badge,
            muted = epic.isDone,
            progress = if (epic.tasks.isEmpty()) null else epic.tasksDone.toFloat() / epic.tasks.size,
            id = epic.id,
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
            ThreadMenuExtras(epic.id, row.unread, close = { menu = false }, onRename = onRename, onRead = onRead)
            if (canDismiss) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.threads_inbox_dismiss)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_room_bell_off), contentDescription = null) },
                    onClick = { menu = false; onDismiss() },
                    modifier = Modifier.testTag(A11y.Room.dismissThread(epic.id)),
                )
            }
            // room-sidebar.kill-thread: last, after a divider, in red; only for who may (ThreadActions.canKill).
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadRow(
    title: String,
    subtitle: String?,
    leading: @Composable () -> Unit,
    id: String,
    onClick: () -> Unit,
    unread: Boolean = false,
    selected: Boolean = false,
    /** An unsent draft here: a pencil and "Rascunho: …" take the last line's place (web InboxRow `draft`). */
    draft: String? = null,
    badge: StateBadge.Mark? = null,
    progress: Float? = null,
    /** A done thread: its title in gray (web InboxRow). */
    muted: Boolean = false,
    tag: String = A11y.Room.thread(id),
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.md)
            .clip(Radius.controlShape)
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(Spacing.md)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (draft != null) {
                val label = stringResource(R.string.chat_draft)
                Text(
                    buildAnnotatedString { with(DraftMark) { appendDraft(label, draft, DecoColors.warning) } },
                    inlineContent = DraftMark.inline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(A11y.Room.threadDraft(id)),
                )
            } else if (subtitle != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    if (progress != null) {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(44.dp), color = DecoColors.success, drawStopIndicator = {})
                    }
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (badge != null) ThreadBadge(badge, id)
    }
}

/**
 * The thread's one red badge (decocms/chat#1401, #1409; web StateBadge): "@" for a mention, else the number, in the
 * mono font with tabular digits so the "@" matches the digits.
 */
@Composable
internal fun ThreadBadge(badge: StateBadge.Mark, id: String) {
    val (text, label) = when (badge) {
        StateBadge.Mark.Mention -> "@" to stringResource(R.string.room_badge_mention)
        is StateBadge.Mark.Count -> Badges.count(badge.count.toLong()) to pluralStringResource(R.plurals.home_waits_cd, badge.count, badge.count)
    }
    DecoBadge(
        text,
        DecoColors.destructive,
        Modifier.testTag(A11y.Room.threadWaits(id)),
        size = BadgeSize.sm,
        description = label,
        mono = true,
    )
}

@Composable
private fun PinLine(pin: Pin, files: List<cx.deco.android.core.chat.Attachment>, open: (Pin) -> Unit) {
    val target = cx.deco.android.features.pins.PinTarget.resolve(pin, files)
    ThreadRow(
        title = target.label,
        subtitle = null,
        leading = {
            Icon(
                painterResource(if (pin.kind == "file") R.drawable.ic_room_files else if (pin.kind == "app") R.drawable.ic_room_apps else R.drawable.ic_room_link),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
        id = "pin.${pin.id}",
        tag = "pane.pin.${pin.id}",
        onClick = { open(pin) },
    )
}

/** "O @vibe sugere uma thread": the title, why, the tasks; ask your agent or dismiss. */
@Composable
internal fun SuggestionPreview(suggestion: Suggestion, onAccept: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(Spacing.xxxl), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Text(stringResource(R.string.suggestion_heading), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(suggestion.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        suggestion.why?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        suggestion.tasks.forEach { task ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_room_circle), contentDescription = null, modifier = Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(task)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Spacing.md), horizontalArrangement = Arrangement.SpaceBetween) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.testTag(A11y.Room.SUGGESTION_DISMISS)) { Text(stringResource(R.string.suggestion_dismiss)) }
            Button(onClick = onAccept, modifier = Modifier.testTag(A11y.Room.SUGGESTION_ACCEPT)) { Text(stringResource(R.string.suggestion_accept)) }
        }
        Spacer(Modifier.size(16.dp))
    }
}

/**
 * A thread menu's "Renomear thread" and its one read item, never disabled (deco.chat thread 04b8d09e msgs 6263, 6266;
 * web ThreadMenu `onrename`, `onread`): "Marcar como lida" when the thread has something new for you ([unread], its
 * row's bold), else "Marcar como não lida". A row's long press (ThreadsList, ThreadsPanel) and a card's (ThreadCard).
 */
@Composable
internal fun ThreadMenuExtras(
    epic: String,
    unread: Boolean,
    close: () -> Unit,
    onRename: (() -> Unit)?,
    onRead: ((read: Boolean) -> Unit)?,
    renameTag: String = A11y.Room.threadRename(epic),
    readTag: String = A11y.Room.threadRead(epic),
    /** The menu's other items have icons (the home's Threads row's have none). */
    icons: Boolean = true,
) {
    if (onRename != null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.thread_rename)) },
            leadingIcon = if (icons) ({ Icon(painterResource(R.drawable.ic_chat_edit), contentDescription = null) }) else null,
            onClick = { close(); onRename() },
            modifier = Modifier.testTag(renameTag),
        )
    }
    if (onRead != null) {
        DropdownMenuItem(
            text = { Text(stringResource(if (unread) R.string.thread_mark_read else R.string.thread_mark_unread)) },
            leadingIcon = if (icons) ({
                Icon(painterResource(if (unread) R.drawable.ic_room_check_circle else R.drawable.ic_mail), contentDescription = null)
            }) else null,
            onClick = { close(); onRead(unread) },
            modifier = Modifier.testTag(readTag),
        )
    }
}
