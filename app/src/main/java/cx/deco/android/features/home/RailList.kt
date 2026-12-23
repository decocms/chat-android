package cx.deco.android.features.home

import cx.deco.android.designsystem.collapsibleChevron
import cx.deco.android.designsystem.rowSlide
import cx.deco.android.designsystem.rememberRowSlide
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Tint
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.decoDark
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.core.ui.ControlSize
import kotlinx.coroutines.launch

/** "Minha ordem" ⇄ "Recentes": the list in your rail's order with its folders, or newest first. */
@Composable
internal fun OrderChip(model: HomeModel) {
    val order by model.order.collectAsStateWithLifecycle()
    val mine = order == HomeOrder.Mine
    // The same chip as Todas / Não lidas, with an outline.
    HomeChip(
        stringResource(if (mine) R.string.nav_order_mine else R.string.nav_order_recent),
        onClick = { model.setOrder(if (mine) HomeOrder.Recent else HomeOrder.Mine) },
        modifier = Modifier.testTag(A11y.Nav.ORDER),
        outlined = true,
        icon = R.drawable.ic_nav_drag,
    )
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
    // inbox.send-to-top (web flipList.ts in ChatList): a DM with news slides to the top, nothing fades.
    val slide = rememberRowSlide(Unit)
    val now = System.currentTimeMillis()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var moveFor by remember { mutableStateOf<String?>(null) }
    var folderMenu by remember { mutableStateOf<String?>(null) }
    var folderTint by remember { mutableStateOf<Me.Folder?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var reorderFor by remember { mutableStateOf<String?>(null) }
    val naming by model.naming.collectAsStateWithLifecycle()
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
        uniqueItems(me?.requests.orEmpty(), key = { "req:" + it.email }) { request ->
            RequestRow(
                request,
                onAccept = { scope.launch { model.accept(request.email)?.let { onOpenRoom(it, null) } } },
                onDecline = { model.decline(request.email) },
            )
        }
        uniqueItems(me?.invites.orEmpty(), key = { "inv:" + it.bookId }) { invite -> InviteRow(invite) { onOpenRoom(invite.bookId, null) } }
        uniqueItems(rows, key = { it.key }) { row ->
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
                        val new = naming?.takeIf { it.id == id }
                        val editing = new != null || renaming == id
                        FolderRow(
                            row.entry, row.open, me,
                            handle = drag,
                            onMore = { folderMenu = id },
                            editing = if (!editing) null else ({ m ->
                                FolderNameField(
                                    initial = if (new != null) "" else row.entry.folder.name.orEmpty(),
                                    hint = new?.roomName ?: stringResource(R.string.nav_folder_name),
                                    onDone = { typed ->
                                        if (new != null) model.finishNewFolder(typed) else model.renameFolder(id, typed)
                                        renaming = null
                                    },
                                    onCancel = { if (new != null) model.cancelNewFolder() else renaming = null },
                                    modifier = m,
                                )
                            }),
                            modifier = Modifier.combinedClickable(onClick = { model.toggleFolder(id) }, onLongClick = { folderMenu = id })
                                .testTag(A11y.Nav.folder(id)),
                        )
                        FolderMenu(
                            expanded = folderMenu == id,
                            onDismiss = { folderMenu = null },
                            onRename = { model.finishNewFolder(""); renaming = id },
                            onColor = { folderTint = row.entry.folder },
                            onRead = if (row.entry.rooms.any { roomUnread(me, it) }) ({ model.markFolderRead(row.entry.rooms) }) else null,
                            onReorder = if (canReorder(shape, id)) ({ reorderFor = id }) else null,
                            onCloseAll = model::closeFolders,
                            onDelete = { model.deleteFolder(id) },
                        )
                        ReorderMenu(reorderFor == id, id, shape, onDismiss = { reorderFor = null }, onShape = model::saveRail)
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
                            me = me,
                            expanded = menuFor == id,
                            onDismiss = { menuFor = null },
                            onMarkRead = { model.markRead(row.book) },
                            onMarkUnread = { model.markUnread(row.book) },
                            onEdit = { onEdit(row.book) },
                            onArchive = { confirm = Confirm.Archive(row.book) },
                            onLeave = { confirm = Confirm.Leave(row.book) },
                            onMove = { moveFor = id },
                            onReorder = if (canReorder(shape, id)) ({ reorderFor = id }) else null,
                            noFolders = me?.folders.isNullOrEmpty(),
                            you = me?.email,
                            onDelete = { confirm = Confirm.Delete(row.book) },
                        )
                        ReorderMenu(reorderFor == id, id, shape, onDismiss = { reorderFor = null }, onShape = model::saveRail)
                    }
                }
            }
        }
        if (dms.isNotEmpty()) {
            item(key = "h:dms") { SectionHeader(stringResource(R.string.nav_dms)) }
            uniqueItems(dms, key = { "dm:" + it.id }) { book ->
                Box(rowSlide(slide)) {
                    RoomRow(
                        book, me, online, now,
                        Modifier.combinedClickable(onClick = { onOpenRoom(book.id, null) }, onLongClick = { menuFor = book.id })
                            .testTag(A11y.Home.row(book.id)),
                    )
                    RoomMenu(
                        book = book,
                        me = me,
                        expanded = menuFor == book.id,
                        onDismiss = { menuFor = null },
                        onMarkRead = { model.markRead(book) },
                        onMarkUnread = { model.markUnread(book) },
                        onEdit = { onEdit(book) },
                        onArchive = { confirm = Confirm.Archive(book) },
                        onLeave = { confirm = Confirm.Leave(book) },
                        you = me?.email,
                        onDelete = { confirm = Confirm.Delete(book) },
                    )
                }
            }
        }
        uniqueItems(me?.sent.orEmpty(), key = { "sent:" + it.email }) { SentRow(it) }
    }

    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    folderTint?.let { folder ->
        FolderTintDialog(folder, onDismiss = { folderTint = null }) { tint ->
            folderTint = null
            model.setFolderTint(folder.id, tint)
        }
    }
    MoveToFolderHost(model, moveFor, onDismiss = { moveFor = null }, inline = true)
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

/**
 * A folder's header: its colour, name and how many rooms; closed, its rooms' marks summed (navigation.room-badges);
 * ⋮ for its menu. [editing]: the name field in place of the name (Renomear pasta, a new folder), with its hint below.
 */
@Composable
private fun FolderRow(
    entry: Rail.Entry.Folder,
    open: Boolean,
    me: Me?,
    handle: Modifier,
    onMore: () -> Unit,
    editing: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier,
) {
    val folder = entry.folder
    val signals = Rail.signals(me, entry.rooms)
    if (editing != null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FolderTile(folder.tint, 48.dp)
                Spacer(Modifier.width(12.dp))
                editing(Modifier.weight(1f))
            }
            FolderNameHint(Modifier.padding(start = 60.dp, top = Spacing.sm))
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier.weight(1f).padding(start = Spacing.screen, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FolderTile(folder.tint, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    folderLabel(folder),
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
                modifier = Modifier.padding(start = 6.dp).size(20.dp).then(Modifier.collapsibleChevron(open)),
            )
        }
        Icon(
            painterResource(R.drawable.ic_room_more),
            contentDescription = stringResource(R.string.nav_folder_more),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp).size(40.dp).clip(CircleShape).clickable(onClick = onMore).padding(10.dp)
                .testTag(A11y.Nav.folderMore(folder.id)),
        )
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
            Icon(
                painterResource(R.drawable.ic_nav_call),
                contentDescription = stringResource(R.string.nav_call_on),
                tint = if (decoDark()) DecoColors.Dark.brandGreenText else DecoColors.Light.brandGreenText,
                modifier = Modifier.size(IconSize.sm),
            )
        }
        if (signals.waits > 0) WaitBadge(signals.waits)
        signals.unread.badge?.let { DecoBadge(it, unreadColor(), contentColor = MaterialTheme.colorScheme.background) }
    }
}
