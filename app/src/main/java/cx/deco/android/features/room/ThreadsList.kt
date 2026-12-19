package cx.deco.android.features.room

import cx.deco.android.features.chat.DraftMark
import androidx.compose.ui.text.buildAnnotatedString
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.ControlSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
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
import cx.deco.android.core.chat.Epic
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

/**
 * The room's threads (room-sidebar.*): the room itself on top, the tabs
 * Minhas / Abertas / Feitas, the threads with their sub-threads under them,
 * @vibe's suggestions and Fixados. A tablet shows it as the sidebar; a phone has
 * no threads drawer (msg 3135), its threads are in the room's main chat and Home.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadsList(
    model: RoomModel,
    state: RoomState,
    roomTitle: String,
    thread: String,
    me: Me?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tab by model.tab.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var reordering by rememberSaveable { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Int?>(null) }
    val context = LocalContext.current
    val origin = LocalAppContainer.current.api.origin.toString()
    val roomId = model.roomId
    val book = me?.books?.firstOrNull { it.id == roomId }
    // pins.list: the same as a tap in Fixados (features/pins).
    val openPin = rememberOpenPin(roomId, state.files, { state.displayName(it) }, model::openPane, model::notify)
    // room-sidebar.draft-row: the threads with an unsent draft here, but the open one (web Sidebar `unsent`).
    val unsent = DraftMark.unsent(roomId, thread)

    if (!state.loaded) {
        ThreadsSkeleton(modifier)
        return
    }
    // room-sidebar.reorder: in "Ordenar", a row's handle drags it among its open siblings. While
    // dragging (and until the room answers) the list draws [draft]; the drop sends epic.order once.
    val list = rememberLazyListState()
    var draft by remember { mutableStateOf<List<String>?>(null) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val epicsNow by rememberUpdatedState(state.epics)
    fun ordered(ids: List<String>): List<Epic> {
        val byId = epicsNow.associateBy { it.id }
        return ids.mapNotNull { byId[it] } + epicsNow.filter { it.id !in ids }
    }
    val shown = draft?.let { state.copy(epics = ordered(it)) } ?: state
    val drag = remember(model) {
        object : ThreadDrag {
            override fun start(id: String) {
                dragId = id
                dragOffset = 0f
                draft = draft ?: epicsNow.map { it.id }
            }

            override fun by(dy: Float) {
                val id = dragId ?: return
                dragOffset += dy
                val items = list.layoutInfo.visibleItemsInfo
                val me = items.firstOrNull { it.key == id } ?: return
                val center = me.offset + dragOffset + me.size / 2f
                val over = items.firstOrNull { it.key != id && center > it.offset && center < it.offset + it.size } ?: return
                val next = RoomShell.place(ordered(draft ?: return), id, over.key as? String ?: return) ?: return
                draft = next
                dragOffset += me.offset - over.offset
            }

            override fun end() {
                val ids = draft
                dragId = null
                dragOffset = 0f
                if (ids != null && ids != epicsNow.map { it.id }) model.reorder(ids) { draft = null } else draft = null
            }
        }
    }
    val (rows, hidden) = RoomShell.visibleThreads(shown, tab, thread, expanded)
    LazyColumn(modifier.fillMaxWidth().testTag(A11y.Room.THREADS + ".list"), state = list) {
        // room-sidebar.header: the room's own row opens the main conversation.
        item(key = "main") {
            ThreadRow(
                title = roomTitle,
                subtitle = stringResource(R.string.room_main_conversation),
                leading = { RoomIcon(roomId, roomTitle, book?.icon, book?.tint, size = AvatarSize.sm) },
                unread = MAIN_THREAD in state.unreadThreads,
                selected = thread == MAIN_THREAD,
                badge = RoomShell.badge(me, roomId, MAIN_THREAD),
                id = MAIN_THREAD,
                onClick = { onOpen(MAIN_THREAD) },
            )
        }
        item(key = "tabs") {
            // Minhas / Abertas / Concluídas and "Reordenar" beside them: one height (ControlSize.button), one outline.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f).height(ControlSize.button).testTag(A11y.Room.THREAD_TABS)) {
                    RoomShell.Tab.entries.forEachIndexed { i, t ->
                        val count = RoomShell.threads(state.epics, t, state.me).size
                        SegmentedButton(
                            selected = t == tab,
                            onClick = { model.selectTab(t); reordering = false },
                            shape = SegmentedButtonDefaults.itemShape(i, RoomShell.Tab.entries.size),
                            icon = {},
                            modifier = Modifier.height(ControlSize.button).testTag(A11y.Room.tab(t.key)),
                        ) {
                            Text("${stringResource(tabLabel(t))} $count", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                if (tab == RoomShell.Tab.Open && rows.size > 1) {
                    OutlinedButton(
                        onClick = { reordering = !reordering; expanded = expanded || !reordering },
                        modifier = Modifier.height(ControlSize.button).testTag(A11y.Room.REORDER),
                        contentPadding = PaddingValues(horizontal = Spacing.lg),
                        border = SegmentedButtonDefaults.borderStroke(SegmentedButtonDefaults.colors().inactiveBorderColor),
                    ) {
                        Text(
                            stringResource(if (reordering) R.string.threads_reorder_done else R.string.threads_reorder),
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(
                        when (tab) {
                            RoomShell.Tab.Mine -> R.string.threads_empty_mine
                            RoomShell.Tab.Open -> R.string.threads_empty_open
                            RoomShell.Tab.Done -> R.string.threads_empty_done
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg),
                )
            }
        }
        uniqueItems(rows, key = { it.first.id }) { (epic, depth) ->
            val dragging = epic.id == dragId
            EpicRow(
                modifier = if (dragging) {
                    Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset; shadowElevation = 8f }
                } else {
                    Modifier.animateItem()
                },
                drag = drag,
                epic = epic,
                depth = depth,
                state = state,
                selected = thread == epic.id,
                draft = unsent[epic.id],
                badge = RoomShell.badge(me, roomId, epic.id),
                reordering = reordering,
                onOpen = { onOpen(epic.id) },
                onStatus = { model.setStatus(epic.id, it) },
                onMove = { up ->
                    RoomShell.move(state.epics, epic.id, up)?.let { model.reorder(it) }
                },
                onCopyLink = {
                    copyText(context, RoomShell.threadLink(origin, roomId, epic.id))
                    model.notify(R.string.link_copied)
                },
                // web ThreadMenu `ondismiss`: right after the link, as on the web.
                canDismiss = ThreadActions.canDismiss(state, epic),
                onDismiss = { model.dismiss(epic.id, ThreadActions.dismissSeenId(state, epic.id)) },
                canKill = ThreadActions.canKill(epic, state.me),
                onKill = { model.kill(epic.id, ThreadActions.VIA_MENU) },
            )
        }
        if (hidden > 0 || (expanded && rows.size > 10)) {
            item(key = "more") {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(horizontal = Spacing.md).testTag(A11y.Room.MORE_THREADS)) {
                    Text(if (hidden > 0) stringResource(R.string.threads_more, hidden) else stringResource(R.string.threads_less))
                }
            }
        }
        // room-sidebar.suggestions: at the end of Abertas.
        if (tab == RoomShell.Tab.Open && state.suggestions.isNotEmpty()) {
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
        if (state.pins.isNotEmpty()) {
            item(key = "pins") { SectionTitle(stringResource(R.string.pins_title)) }
            uniqueItems(state.pins, key = { "pin:${it.id}" }) { pin -> PinLine(pin, state.files, openPin) }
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

private fun tabLabel(tab: RoomShell.Tab) = when (tab) {
    RoomShell.Tab.Mine -> R.string.tab_mine
    RoomShell.Tab.Open -> R.string.tab_open
    RoomShell.Tab.Done -> R.string.tab_done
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
 * room-sidebar.thread-row: status icon, title (bold when unread), "d/n
 * tarefas" with its bar, what waits on you; a long press opens the
 * thread menu (room-sidebar.thread-menu); in "Ordenar", ↑ ↓.
 */
/** What a row's drag handle reports while it is dragged (room-sidebar.reorder). */
private interface ThreadDrag {
    fun start(id: String)
    fun by(dy: Float)
    fun end()
}

@Composable
private fun EpicRow(
    modifier: Modifier,
    drag: ThreadDrag,
    epic: Epic,
    depth: Int,
    state: RoomState,
    selected: Boolean,
    draft: String?,
    badge: StateBadge.Mark?,
    reordering: Boolean,
    onOpen: () -> Unit,
    onStatus: (String) -> Unit,
    onMove: (up: Boolean) -> Unit,
    onCopyLink: () -> Unit,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    canKill: Boolean,
    onKill: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val status = epic.displayStatus
    val subtitle = if (epic.tasks.isNotEmpty()) {
        stringResource(R.string.thread_tasks_progress, epic.tasksDone, epic.tasks.size)
    } else {
        state.messages(epic.id).lastOrNull { !it.deleted && it.text.isNotBlank() }?.let { m ->
            "${state.displayName(m.author).substringBefore(' ')}: ${cx.deco.android.core.chat.stripMarkdownForPreview(m.text)}"
        }
    }
    val up = stringResource(R.string.thread_move_up, epic.title)
    val down = stringResource(R.string.thread_move_down, epic.title)
    Box(
        modifier.then(
            if (reordering) {
                // TalkBack can't drag: the same moves as custom actions.
                Modifier.semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(up) { onMove(true); true },
                        CustomAccessibilityAction(down) { onMove(false); true },
                    )
                }
            } else {
                Modifier
            },
        ),
    ) {
        ThreadRow(
            title = epic.title,
            subtitle = subtitle,
            leading = {
                Icon(painterResource(ThreadStatus.icon(status)), contentDescription = stringResource(ThreadStatus.label(status)), tint = ThreadStatus.color(status), modifier = Modifier.size(IconSize.md))
            },
            unread = epic.id in state.unreadThreads,
            selected = selected,
            draft = draft,
            badge = badge,
            progress = if (epic.tasks.isEmpty()) null else epic.tasksDone.toFloat() / epic.tasks.size,
            depth = depth,
            id = epic.id,
            onClick = onOpen,
            onLongClick = { menu = true },
            trailing = if (reordering) {
                {
                    Icon(
                        painterResource(R.drawable.ic_room_drag),
                        contentDescription = stringResource(R.string.thread_drag, epic.title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(36.dp)
                            .pointerInput(epic.id) {
                                detectDragGestures(
                                    onDragStart = { drag.start(epic.id) },
                                    onDragEnd = { drag.end() },
                                    onDragCancel = { drag.end() },
                                    onDrag = { change, amount -> change.consume(); drag.by(amount.y) },
                                )
                            }
                            .padding(Spacing.sm)
                            .testTag(A11y.Room.threadDrag(epic.id)),
                    )
                }
            } else {
                null
            },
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
    depth: Int = 0,
    tag: String = A11y.Room.thread(id),
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.md)
            .clip(Radius.controlShape)
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = Spacing.md + (depth * 18).dp, end = Spacing.md, top = Spacing.md, bottom = Spacing.md)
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (draft != null) {
                val label = stringResource(R.string.chat_draft)
                Text(
                    buildAnnotatedString { with(DraftMark) { appendDraft(label, draft) } },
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
        trailing?.invoke()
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
