package cx.deco.android.features.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.OutlinedTextField
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.features.chat.ChatField
import kotlinx.coroutines.launch

/**
 * "Nova thread" (decocms/chat#1572, web app-navigation/NewThreadLauncher.svelte on a phone): a bottom drawer with the
 * room's own field ([ChatField]). From the Inbox ([NewThreadTarget.Inbox]: its + menus, the + of a new message) the room
 * is a picker at the header's end, "em [sala ⌄]": the room on screen or the one you opened last, then search, Recentes
 * and Outras salas, "atual" on the room it opened on. From a room's + ([NewThreadTarget.Room]) the room is fixed: "Nova
 * thread em X", no picker. Send makes the thread with the text as its first message ([NewThreadLauncher.startThread]) and
 * opens it. Dismissing keeps the draft (one per room, and the Inbox's with its room). With a keyboard, Ctrl+↑ / Ctrl+↓
 * step through the rooms and Ctrl+1…9 pick a recent one (web `launcherKey`).
 */
@Composable
fun NewThreadLauncherSheet(
    target: NewThreadTarget,
    /** Your rooms (`/api/me` books): the picker's list. */
    books: List<Book>,
    /** The room on screen, if any: the picker starts on it. */
    onScreen: String?,
    /** From the Inbox: runs a command in [room] without opening it (HomeModel.roomCommand). */
    runIn: (room: String) -> RunRoomCommand,
    /** From the Inbox: opens the new thread. */
    onOpenThread: (room: String, thread: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val rooms = remember(books) { NewThreadLauncher.threadRooms(books) }
    val groups = remember(rooms) { NewThreadLauncher.pickerGroups(rooms) }
    val order = remember(groups) { (groups.recent + groups.others).map { it.id } }
    val key = NewThreadLauncher.draftKey(target)
    val fixed = target as? NewThreadTarget.Room
    // Opening: the draft of this launcher (dismissing kept it), else an empty one on the room on screen.
    val kept = remember(key) { NewThreadLauncher.readDraft(key) }
    val initial = remember(key) { fixed?.room ?: NewThreadLauncher.defaultRoom(rooms, onScreen) }
    var text by remember(key) { mutableStateOf(kept?.text.orEmpty()) }
    var room by remember(key) {
        mutableStateOf(fixed?.room ?: kept?.room?.takeIf { id -> rooms.any { it.id == id } } ?: initial)
    }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val fallback = stringResource(R.string.chat_new_thread)
    val picked = rooms.firstOrNull { it.id == room }
    val roomTitle = fixed?.title ?: picked?.title.orEmpty()

    DecoSheet(
        onDismiss = {
            NewThreadLauncher.keepDraft(key, NewThreadLauncher.Draft(text, room))
            onDismiss()
        },
        skipPartiallyExpanded = true,
    ) {
        fun create() {
            val body = text.trim()
            val where = room
            if (busy || body.isEmpty() || where == null) return
            busy = true
            failed = false
            scope.launch {
                val thread = if (fixed != null) NewThreadLauncher.startThread(fixed.run, body, fallback)
                else NewThreadLauncher.startThread(runIn(where), body, fallback, via = "inbox")
                busy = false
                if (thread == null) {
                    failed = true
                    return@launch
                }
                NewThreadLauncher.dropDraft(key)
                text = ""
                close { if (fixed != null) fixed.onOpen(thread) else onOpenThread(where, thread) }
            }
        }

        fun pick(id: String) {
            room = id
            picking = false
        }

        Column(
            Modifier.fillMaxWidth().imePadding().padding(start = Spacing.sm, end = Spacing.sm, bottom = Spacing.md)
                .testTag(A11y.NewThread.ROOT)
                .onPreviewKeyEvent { event ->
                    // web launcherKey, Ctrl off a Mac: ⌘↑ / ⌘↓ step through the rooms, ⌘1…⌘9 pick a recent one.
                    if (fixed != null || event.type != KeyEventType.KeyDown || !event.isCtrlPressed ||
                        event.isAltPressed || event.isShiftPressed || event.isMetaPressed
                    ) return@onPreviewKeyEvent false
                    val next = when (event.key) {
                        Key.DirectionUp -> NewThreadLauncher.cycleRoom(order, room, -1)
                        Key.DirectionDown -> NewThreadLauncher.cycleRoom(order, room, 1)
                        else -> DIGITS.indexOf(event.key).takeIf { it >= 0 }?.let { groups.recent.getOrNull(it)?.id }
                    } ?: return@onPreviewKeyEvent false
                    pick(next)
                    true
                },
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = Spacing.sm).padding(bottom = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (fixed != null) {
                    Text(stringResource(R.string.new_thread_in), fontWeight = FontWeight.Medium)
                    RoomIcon(fixed.room, fixed.title, picked?.icon, picked?.tint, size = 20.dp)
                    Text(
                        fixed.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).testTag(A11y.NewThread.FIXED),
                    )
                } else {
                    Text(stringResource(R.string.listpills_new_thread), fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.new_thread_em), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    RoomChip(picked, roomTitle, picking) { picking = !picking }
                }
            }
            if (picking && fixed == null) {
                RoomPicker(groups, current = room, initial = initial, onPick = ::pick)
            } else {
                ChatField(
                    value = text,
                    onValueChange = { text = it; failed = false },
                    placeholder = stringResource(R.string.listpills_new_thread_field),
                    focus = focus,
                    canSend = !busy && text.isNotBlank() && room != null,
                    sending = busy,
                    onSend = ::create,
                    enabled = !busy,
                    fieldTag = A11y.ListPills.NEW_THREAD_FIELD,
                    sendTag = A11y.ListPills.NEW_THREAD_SEND,
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
            if (failed) {
                Text(
                    stringResource(R.string.listpills_new_thread_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                )
            }
        }
    }
}

private val DIGITS = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

/** web NewThreadLauncher `picker`'s trigger: the room's mark, its name and ⌄, a pill at the header's end. */
@Composable
private fun RoomChip(room: Book?, title: String, open: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.new_thread_change_room)
    Surface(
        shape = RoundedCornerShape(50),
        border = BorderStroke(if (open) 2.dp else 1.dp, if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.widthIn(max = 224.dp).clickable(onClick = onClick).semantics { contentDescription = label }
            .testTag(A11y.NewThread.ROOM),
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 6.dp, end = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (room != null) RoomIcon(room, size = 20.dp)
            Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(painterResource(R.drawable.ic_room_chevron_down), null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** web NewThreadLauncher `picker`: search, Recentes (the nine opened last) and Outras salas (by name), "atual", ✓. */
@Composable
private fun RoomPicker(groups: NewThreadLauncher.Groups, current: String?, initial: String?, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val recent = groups.recent.filter { NewThreadLauncher.matches(it, query) }
    val others = groups.others.filter { NewThreadLauncher.matches(it, query) }
    Column(Modifier.fillMaxWidth().testTag(A11y.NewThread.PICKER)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.new_thread_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.sm),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            if (recent.isEmpty() && others.isEmpty()) item {
                Text(
                    stringResource(R.string.new_thread_no_room),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Spacing.md),
                )
            }
            listOf(R.string.new_thread_recent to recent, R.string.new_thread_others to others).forEach { (heading, list) ->
                if (list.isNotEmpty()) {
                    item(key = "h$heading") {
                        Text(
                            stringResource(heading),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = Spacing.md, top = Spacing.md, bottom = Spacing.xs),
                        )
                    }
                    items(list, key = { "$heading/${it.id}" }) { one ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(one.id) }
                                .padding(horizontal = Spacing.md).testTag(A11y.NewThread.OPTION + one.id),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            RoomIcon(one, size = 24.dp)
                            Text(one.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (one.id == initial) {
                                Text(stringResource(R.string.new_thread_current), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (one.id == current) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(IconSize.sm))
                        }
                    }
                }
            }
        }
    }
}
