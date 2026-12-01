package cx.deco.android.features.home

import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Tint
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.launch

/** "Minha ordem" ⇄ "Recentes": the list in your rail's order with its folders, or newest first. */
@Composable
internal fun OrderChip(model: HomeModel) {
    val order by model.order.collectAsStateWithLifecycle()
    val mine = order == HomeOrder.Mine
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.height(32.dp).clip(CircleShape)
            .border(1.dp, scheme.outline, CircleShape)
            .clickable { model.setOrder(if (mine) HomeOrder.Recent else HomeOrder.Mine) }
            .padding(horizontal = 12.dp)
            .testTag(A11y.Nav.ORDER),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(R.drawable.ic_nav_drag), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(IconSize.sm))
        Text(
            stringResource(if (mine) R.string.nav_order_mine else R.string.nav_order_recent),
            color = scheme.onSurfaceVariant,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** One line of the rail as drawn: a folder's header, or a room (alone or inside an open folder). */
private sealed interface RailRow {
    val key: String

    data class Folder(val entry: Rail.Entry.Folder, val open: Boolean) : RailRow {
        override val key get() = "f:" + entry.id
    }

    data class Room(val book: Book, val folder: String?) : RailRow {
        override val key get() = "r:" + book.id
    }
}

/**
 * navigation.reorder + navigation.folders on the phone: your rooms in the
 * rail's order, folders that open and close (a closed one sums its rooms'
 * marks), ≡ to drag a room or folder among its neighbours, the room menu's
 * "Mover…" (up, down, a folder, a new folder, out of the folder) and the
 * folder's own menu. Your DMs follow, newest first. Web: `AppNavigation`
 * (the desktop rail), `RailFolder`, `FolderMenu`, `FolderSettings`.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RailList(model: HomeModel, onOpenRoom: (String, String?) -> Unit, onEdit: (Book) -> Unit, userCenter: @Composable () -> Unit) {
    val state by model.me.collectAsStateWithLifecycle()
    val online by model.online.collectAsStateWithLifecycle()
    val openFolders by model.openFolders.collectAsStateWithLifecycle()
    val me = state.me
    val entries = Rail.entries(me)
    val shape = Rail.shape(entries)
    val rows = entries.flatMap { entry ->
        when (entry) {
            is Rail.Entry.Room -> listOf(RailRow.Room(entry.book, null))
            is Rail.Entry.Folder -> {
                val open = entry.id in openFolders
                listOf(RailRow.Folder(entry, open)) + if (open) entry.rooms.map { RailRow.Room(it, entry.id) } else emptyList()
            }
        }
    }
    val dms = homeRooms(me).filter { it.isDM }
    val now = System.currentTimeMillis()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var moveFor by remember { mutableStateOf<String?>(null) }
    var folderMenu by remember { mutableStateOf<String?>(null) }
    var folderSettings by remember { mutableStateOf<Me.Folder?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }

    /** Where the dragged item lands among its siblings: how many of them are now above its middle. */
    fun drop(id: String, key: String) {
        val info = list.layoutInfo.visibleItemsInfo
        val me0 = info.firstOrNull { it.key == key } ?: return
        val middle = me0.offset + me0.size / 2f + offset
        val siblings = Rail.siblings(shape, id).filter { it != id }
        val inFolder = Rail.folderOf(shape, id) != null
        val above = siblings.count { sid ->
            val k = if (inFolder || shape.firstOrNull { it.id == sid }?.folder == null) "r:$sid" else "f:$sid"
            val item = info.firstOrNull { it.key == k } ?: return@count Rail.siblings(shape, id).indexOf(sid) < Rail.siblings(shape, id).indexOf(id)
            item.offset + item.size / 2f < middle
        }
        model.saveRail(Rail.place(shape, id, above))
    }

    fun Modifier.dragHandle(id: String, key: String) = pointerInput(id, shape) {
        detectDragGestures(
            onDragStart = { dragging = id; offset = 0f },
            onDrag = { change, amount -> change.consume(); offset += amount.y },
            onDragEnd = { drop(id, key); dragging = null; offset = 0f },
            onDragCancel = { dragging = null; offset = 0f },
        )
    }

    LazyColumn(Modifier.fillMaxSize().testTag(A11y.Nav.RAIL), state = list) {
        item(key = "userCenter") { userCenter() }
        items(me?.requests.orEmpty(), key = { "req:" + it.email }) { request ->
            RequestRow(
                request,
                onAccept = { scope.launch { model.accept(request.email)?.let { onOpenRoom(it, null) } } },
                onDecline = { model.decline(request.email) },
            )
        }
        items(me?.invites.orEmpty(), key = { "inv:" + it.bookId }) { invite -> InviteRow(invite) { onOpenRoom(invite.bookId, null) } }
        items(rows, key = { it.key }) { row ->
            val id = when (row) {
                is RailRow.Folder -> row.entry.id
                is RailRow.Room -> row.book.id
            }
            val lifted = dragging == id
            val drag = Modifier.dragHandle(id, row.key)
            Box(
                Modifier
                    .zIndex(if (lifted) 1f else 0f)
                    .graphicsLayer { translationY = if (lifted) offset else 0f; shadowElevation = if (lifted) 8f else 0f }
                    .background(MaterialTheme.colorScheme.background)
                    .then(if (lifted) Modifier else Modifier.animateItem()),
            ) {
                when (row) {
                    is RailRow.Folder -> {
                        FolderRow(
                            row.entry, row.open, me,
                            handle = drag,
                            modifier = Modifier.combinedClickable(onClick = { model.toggleFolder(id) }, onLongClick = { folderMenu = id })
                                .testTag(A11y.Nav.folder(id)),
                        )
                        FolderMenu(
                            expanded = folderMenu == id,
                            canUp = Rail.canStep(shape, id, -1),
                            canDown = Rail.canStep(shape, id, 1),
                            onDismiss = { folderMenu = null },
                            onRead = { model.markFolderRead(row.entry.rooms) },
                            onSettings = { folderSettings = row.entry.folder },
                            onStep = { model.saveRail(Rail.step(shape, id, it)) },
                            onCloseAll = model::closeFolders,
                        )
                    }
                    is RailRow.Room -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).padding(start = if (row.folder != null) 20.dp else 0.dp)) {
                                RoomRow(
                                    row.book, me, online, now,
                                    Modifier.combinedClickable(onClick = { onOpenRoom(id, null) }, onLongClick = { menuFor = id })
                                        .testTag(A11y.Home.row(id)),
                                )
                            }
                            DragHandle(id, drag)
                        }
                        RoomMenu(
                            book = row.book,
                            expanded = menuFor == id,
                            onDismiss = { menuFor = null },
                            onMarkRead = { model.markRead(row.book) },
                            onEdit = { onEdit(row.book) },
                            onArchive = { confirm = Confirm.Archive(row.book) },
                            onLeave = { confirm = Confirm.Leave(row.book) },
                            onMove = { moveFor = id },
                        )
                        MoveMenu(
                            expanded = moveFor == id,
                            room = id,
                            shape = shape,
                            folders = entries.filterIsInstance<Rail.Entry.Folder>(),
                            onDismiss = { moveFor = null },
                            onShape = model::saveRail,
                            onNewFolder = { model.newFolder(id) },
                        )
                    }
                }
            }
        }
        if (dms.isNotEmpty()) {
            item(key = "h:dms") { SectionHeader(stringResource(R.string.nav_dms)) }
            items(dms, key = { "dm:" + it.id }) { book ->
                Box {
                    RoomRow(
                        book, me, online, now,
                        Modifier.combinedClickable(onClick = { onOpenRoom(book.id, null) }, onLongClick = { menuFor = book.id })
                            .testTag(A11y.Home.row(book.id)),
                    )
                    RoomMenu(
                        book = book,
                        expanded = menuFor == book.id,
                        onDismiss = { menuFor = null },
                        onMarkRead = { model.markRead(book) },
                        onEdit = { onEdit(book) },
                        onArchive = { confirm = Confirm.Archive(book) },
                        onLeave = { confirm = Confirm.Leave(book) },
                    )
                }
            }
        }
        items(me?.sent.orEmpty(), key = { "sent:" + it.email }) { SentRow(it) }
    }

    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    folderSettings?.let { folder ->
        FolderSettingsDialog(folder, onDismiss = { folderSettings = null }) { name, tint ->
            folderSettings = null
            model.saveFolder(folder.id, name, tint)
        }
    }
}

@Composable
private fun DragHandle(id: String, drag: Modifier) {
    Icon(
        painterResource(R.drawable.ic_nav_drag),
        contentDescription = stringResource(R.string.nav_drag),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 8.dp).size(40.dp).then(drag).padding(8.dp).testTag(A11y.Nav.drag(id)),
    )
}

/** A folder's header: its colour, name and how many rooms; closed, its rooms' marks summed (navigation.room-badges). */
@Composable
private fun FolderRow(entry: Rail.Entry.Folder, open: Boolean, me: Me?, handle: Modifier, modifier: Modifier) {
    val folder = entry.folder
    val tint = Tint.color(folder.tint) ?: MaterialTheme.colorScheme.onSurfaceVariant
    val signals = Rail.signals(me, entry.rooms)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier.weight(1f).padding(horizontal = Spacing.screen, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp).clip(Radius.cardShape).background(tint.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_nav_folder), contentDescription = null, tint = tint) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    folder.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.nav_folder),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (!open && signals.unread != Book.Unread.None) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(R.plurals.nav_folder_rooms, entry.rooms.size, entry.rooms.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!open) FolderMarks(signals)
            Icon(
                painterResource(R.drawable.ic_room_chevron_down),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp).size(20.dp).rotate(if (open) 180f else 0f),
            )
        }
        Icon(
            painterResource(R.drawable.ic_nav_drag),
            contentDescription = stringResource(R.string.nav_drag),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp).size(40.dp).then(handle).padding(8.dp).testTag(A11y.Nav.drag(folder.id)),
        )
    }
}

@Composable
private fun FolderMarks(signals: Rail.Signals) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (signals.call) {
            Icon(painterResource(R.drawable.ic_nav_call), contentDescription = stringResource(R.string.nav_call_on), tint = DecoColors.Light.brandGreenText, modifier = Modifier.size(IconSize.sm))
        }
        if (signals.waits > 0) WaitBadge(signals.waits)
        when (val u = signals.unread) {
            is Book.Unread.Human -> Text(
                if (u.count > 99) "99+" else u.count.toString(),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.clip(CircleShape).background(unreadColor()).padding(horizontal = 7.dp, vertical = 1.dp),
            )
            Book.Unread.Agent -> Box(Modifier.size(10.dp).clip(CircleShape).background(unreadColor()))
            Book.Unread.None -> Unit
        }
    }
}

/** The folder's menu (web FolderMenu): mark read, settings, move, close all. */
@Composable
private fun FolderMenu(
    expanded: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    onDismiss: () -> Unit,
    onRead: () -> Unit,
    onSettings: () -> Unit,
    onStep: (Int) -> Unit,
    onCloseAll: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(stringResource(R.string.nav_folder_read)) }, onClick = { onDismiss(); onRead() },
            modifier = Modifier.testTag(A11y.Nav.FOLDER_READ))
        DropdownMenuItem(text = { Text(stringResource(R.string.nav_folder_settings)) }, onClick = { onDismiss(); onSettings() },
            modifier = Modifier.testTag(A11y.Nav.FOLDER_SETTINGS))
        if (canUp) DropdownMenuItem(text = { Text(stringResource(R.string.nav_move_up)) }, onClick = { onDismiss(); onStep(-1) })
        if (canDown) DropdownMenuItem(text = { Text(stringResource(R.string.nav_move_down)) }, onClick = { onDismiss(); onStep(1) })
        HorizontalDivider()
        DropdownMenuItem(text = { Text(stringResource(R.string.nav_folders_close)) }, onClick = { onDismiss(); onCloseAll() },
            modifier = Modifier.testTag(A11y.Nav.FOLDERS_CLOSE))
    }
}

/** The room menu's "Mover…" (web RoomMenu ▸ Mover): up, down, into a folder, a new folder, out of its folder. */
@Composable
private fun MoveMenu(
    expanded: Boolean,
    room: String,
    shape: List<Rail.Item>,
    folders: List<Rail.Entry.Folder>,
    onDismiss: () -> Unit,
    onShape: (List<Rail.Item>) -> Unit,
    onNewFolder: () -> Unit,
) {
    val current = Rail.folderOf(shape, room)
    val unnamed = stringResource(R.string.nav_folder)
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (Rail.canStep(shape, room, -1)) {
            DropdownMenuItem(text = { Text(stringResource(R.string.nav_move_up)) }, onClick = { onDismiss(); onShape(Rail.step(shape, room, -1)) },
                modifier = Modifier.testTag(A11y.Nav.MOVE_UP))
        }
        if (Rail.canStep(shape, room, 1)) {
            DropdownMenuItem(text = { Text(stringResource(R.string.nav_move_down)) }, onClick = { onDismiss(); onShape(Rail.step(shape, room, 1)) },
                modifier = Modifier.testTag(A11y.Nav.MOVE_DOWN))
        }
        HorizontalDivider()
        DropdownMenuItem(text = { Text(stringResource(R.string.nav_new_folder)) }, onClick = { onDismiss(); onNewFolder() },
            modifier = Modifier.testTag(A11y.Nav.NEW_FOLDER))
        folders.filter { it.id != current }.forEach { f ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.nav_to_folder, f.folder.name?.takeIf { it.isNotBlank() } ?: unnamed)) },
                onClick = { onDismiss(); onShape(Rail.moveToFolder(shape, room, f.id)) },
                modifier = Modifier.testTag(A11y.Nav.toFolder(f.id)),
            )
        }
        if (current != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.nav_take_out)) }, onClick = { onDismiss(); onShape(Rail.takeOut(shape, room)) },
                modifier = Modifier.testTag(A11y.Nav.TAKE_OUT))
        }
    }
}

/** "Configurações da pasta": its name and colour (web FolderSettings). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderSettingsDialog(folder: Me.Folder, onDismiss: () -> Unit, onSave: (String, String?) -> Unit) {
    var name by remember { mutableStateOf(folder.name.orEmpty()) }
    var tint by remember { mutableStateOf(folder.tint) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nav_folder_settings).trimEnd('…')) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.nav_folder_name)) },
                    placeholder = { Text(stringResource(R.string.nav_folder)) },
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Nav.FOLDER_NAME),
                )
                Text(stringResource(R.string.nav_folder_color), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val none = stringResource(R.string.nav_folder_no_color)
                    Swatch(null, tint == null, none) { tint = null }
                    Tint.entries.forEach { t -> Swatch(t, tint == t.id, t.id) { tint = t.id } }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, tint) }, modifier = Modifier.testTag(A11y.Nav.FOLDER_SAVE)) { Text(stringResource(R.string.nav_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.nav_cancel)) } },
    )
}

@Composable
private fun Swatch(tint: Tint?, on: Boolean, label: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Box(
            Modifier.size(28.dp).clip(CircleShape)
                .background(tint?.color ?: scheme.surfaceVariant)
                .border(if (on) 3.dp else 1.dp, if (on) scheme.onSurface else scheme.outline, CircleShape)
                .semantics { contentDescription = label },
        )
    }
}
