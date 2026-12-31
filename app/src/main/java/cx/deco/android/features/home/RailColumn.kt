package cx.deco.android.features.home

import cx.deco.android.features.onboarding.tourTarget
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.TextButton
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import cx.deco.android.core.ui.uniqueItems
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.core.ui.RailLayout
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Tint
import cx.deco.android.core.ui.glyph
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.Motion
import kotlinx.coroutines.delay

/**
 * navigation.rail on the phone: the column of the web's rail (AppNavigation) and of Discord's
 * servers. The cube on top is the Inbox (what waits on you, turning while an agent works), then
 * the DMs with news, then your rooms in your order with their folders and colour runs; at the foot
 * Salas da empresa, search, + and you. Each tile carries the room's marks (navigation.room-badges):
 * the edge pill (open / news), the red number of what waits on you, the call's speaker and ✻ when
 * an agent works. A long press opens the room's menu (or the folder's).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RailColumn(
    model: HomeModel,
    selected: String?,
    onHome: () -> Unit,
    onOpenRoom: (roomId: String) -> Unit,
    /** navigation.favorites: a thread from a starred room's list. */
    onOpenThread: (roomId: String, thread: String) -> Unit = { id, _ -> onOpenRoom(id) },
    onCompany: () -> Unit,
    onSearch: () -> Unit,
    onNewRoom: () -> Unit,
    onNewMessage: () -> Unit,
    onNewBroadcast: () -> Unit = {},
    /** "Nova thread" (decocms/chat#1572): the first row of the + menu. */
    onNewThread: () -> Unit = {},
    onEdit: (Book) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenArchived: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val onGuide = { model.openGuide { id -> onOpenRoom(id) } }
    val state by model.me.collectAsStateWithLifecycle()
    val openFolders by model.openFolders.collectAsStateWithLifecycle()
    val quietOpen by model.quietOpen.collectAsStateWithLifecycle()
    val me = state.me
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // The cube's turn and each ✻ end on their own when busy_until passes: wake up then.
    LaunchedEffect(me) {
        now = System.currentTimeMillis()
        while (true) {
            val next = Rail.nextBusyEnd(me, now) ?: break
            delay((next - now).coerceAtLeast(250))
            now = System.currentTimeMillis()
        }
    }
    val entries = Rail.entries(me)
    val shape = Rail.shape(entries)
    // navigation.rail-active (web railActivity.ts, decocms/chat#1592): the rooms with no activity for you fold, behind a
    // "+N" at the end of each folder (opens them in place) and one "Outras salas (N)" at the end of the rooms outside
    // folders (opens the search with only them, each with "Ligar agent"). Order, folders and moves still work on every
    // room ([shape]); only the drawing leaves the quiet ones out.
    // The 24 h window is read against [now], which moves with each /api/me and each busy end.
    val active = { book: Book -> Rail.isActiveRoom(me, book, selected, now) }
    val (drawn, looseQuiet) = Rail.drawn(entries, active)
    val tiles = Rail.tiles(drawn)
    val dms = Rail.freshDms(me, selected)
    var menuFor by remember { mutableStateOf<String?>(null) }
    var moveFor by remember { mutableStateOf<String?>(null) }
    var folderMenu by remember { mutableStateOf<String?>(null) }
    var folderTint by remember { mutableStateOf<Me.Folder?>(null) }
    var renaming by remember { mutableStateOf<Me.Folder?>(null) }
    var reorderFor by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    @Composable
    fun Menus(book: Book) {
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
            onMove = if (book.isDM) null else ({ moveFor = book.id }),
            onReorder = if (!book.isDM && canReorder(shape, book.id)) ({ reorderFor = book.id }) else null,
            noFolders = me?.folders.isNullOrEmpty(),
            you = me?.email,
            onDelete = { confirm = Confirm.Delete(book) },
            onFavorite = { on -> model.favorite(book, on) },
        )
        if (!book.isDM) ReorderMenu(reorderFor == book.id, book.id, shape, onDismiss = { reorderFor = null }, onShape = model::saveRail)
    }

    @Composable
    fun Room(book: Book) {
        Box {
            RoomTile(
                book, me, now,
                selected = book.id == selected,
                onClick = { onOpenRoom(book.id) },
                onLongClick = { menuFor = book.id },
            )
            Menus(book)
        }
    }

    Column(
        modifier
            .width(RailLayout.width)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .testTag(A11y.Rail.ROOT),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Cube(
            waiting = tabCounts(me).threads,
            working = Rail.working(me, now),
            current = Rail.atHome(me, selected),
            onClick = onHome,
        )
        // navigation.favorites (web PinnedRooms): the starred rooms under the cube, in a folder behind a star.
        PinnedRooms(model, me, now, selected, onOpenRoom, onOpenThread) { book -> Menus(book) }
        Separator()
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            uniqueItems(dms, key = { "dm:" + it.book.id }) { dm ->
                Box {
                    DmTile(dm, me, onClick = { onOpenRoom(dm.book.id) }, onLongClick = { menuFor = dm.book.id })
                    Menus(dm.book)
                }
            }
            if (dms.isNotEmpty()) item(key = "dms-end") { Separator() }
            uniqueItems(tiles, key = { it.entry.id }) { tile ->
                when (val entry = tile.entry) {
                    is Rail.Entry.Room -> Run(tile) { Room(entry.book) }
                    is Rail.Entry.Folder -> {
                        val open = entry.id in openFolders
                        val expanded = entry.id in quietOpen
                        Box {
                            FolderTile(
                                entry, me, open, selected,
                                fold = Rail.foldQuiet(entry.rooms, active, expanded),
                                quietOpen = expanded,
                                onQuiet = { model.toggleQuiet(entry.id) },
                                onToggle = { model.toggleFolder(entry.id) },
                                onLongClick = { folderMenu = entry.id },
                            ) { book -> Room(book) }
                            FolderMenu(
                                expanded = folderMenu == entry.id,
                                onDismiss = { folderMenu = null },
                                onRename = { renaming = entry.folder },
                                onColor = { folderTint = entry.folder },
                                onRead = if (entry.rooms.any { roomUnread(me, it) }) ({ model.markFolderRead(entry.rooms) }) else null,
                                onReorder = if (canReorder(shape, entry.id)) ({ reorderFor = entry.id }) else null,
                                onCloseAll = model::closeFolders,
                                onDelete = { model.deleteFolder(entry.id) },
                            )
                            ReorderMenu(reorderFor == entry.id, entry.id, shape, onDismiss = { reorderFor = null }, onShape = model::saveRail)
                        }
                    }
                }
            }
            if (looseQuiet.isNotEmpty()) item(key = "quiet-loose") {
                RailQuiet(looseQuiet.size, open = false, others = true, tag = A11y.Rail.OTHERS) {
                    model.searchOnly(looseQuiet)
                    onSearch()
                }
            }
        }
        Separator()
        RailButton(R.drawable.ic_nav_company, stringResource(R.string.home_company), A11y.Rail.COMPANY, onCompany)
        RailButton(R.drawable.ic_search, stringResource(R.string.home_search), A11y.Rail.SEARCH, onSearch)
        Box {
            var plus by remember { mutableStateOf(false) }
            RailButton(R.drawable.ic_add, stringResource(R.string.home_new), A11y.Rail.PLUS) { plus = true }
            DropdownMenu(expanded = plus, onDismissRequest = { plus = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.listpills_new_thread)) },
                    onClick = { plus = false; onNewThread() },
                    modifier = Modifier.testTag(A11y.NewThread.ROW),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_new_room)) },
                    onClick = { plus = false; onNewRoom() },
                    modifier = Modifier.testTag(A11y.Home.NEW_ROOM),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.broadcast_new)) },
                    onClick = { plus = false; onNewBroadcast() },
                    modifier = Modifier.testTag(A11y.Home.NEW_BROADCAST),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_new_message)) },
                    onClick = { plus = false; onNewMessage() },
                    modifier = Modifier.testTag(A11y.Home.NEW_MESSAGE),
                )
            }
        }
        AccountTile(me, onOpenSettings, onOpenArchived, onGuide, onSignOut)
    }

    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    folderTint?.let { folder ->
        FolderTintDialog(folder, onDismiss = { folderTint = null }) { tint ->
            folderTint = null
            model.setFolderTint(folder.id, tint)
        }
    }
    renaming?.let { folder ->
        FolderNameDialog(folder.name.orEmpty(), hint = null, onDismiss = { renaming = null }) { typed ->
            renaming = null
            model.renameFolder(folder.id, typed)
        }
    }
    MoveToFolderHost(model, moveFor, onDismiss = { moveFor = null }, inline = false)

}

/** The rail's divider (web AppNavigation, mock "rail-ajuste" A, decocms/chat#1575): 36 wide, 8 above and below, `border`. */
@Composable
private fun Separator() {
    HorizontalDivider(
        Modifier.padding(vertical = Spacing.md).width(36.dp),
        color = MaterialTheme.colorScheme.outline,
    )
}

/** The edge mark (web RailPill): a bar beside the open tile, a dot for news (strong = a person wrote). */
@Composable
private fun Pill(pill: Rail.Pill, modifier: Modifier = Modifier) {
    val height by animateDpAsState(
        when (pill) {
            Rail.Pill.Selected -> RailLayout.pillSelected
            Rail.Pill.Human, Rail.Pill.Agent -> RailLayout.pillDot
            Rail.Pill.Idle -> 0.dp
        },
        Motion.fast(),
        label = "pill",
    )
    if (height == 0.dp) return
    val color = if (pill == Rail.Pill.Agent) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Box(
        modifier
            .width(RailLayout.pillWidth)
            .height(height)
            .clip(RoundedCornerShape(topEnd = RailLayout.pillWidth, bottomEnd = RailLayout.pillWidth))
            .background(color),
    )
}

/** A tile's row: the pill on the rail's left edge, the tile in the middle, [RailLayout.gap] around. */
@Composable
private fun TileRow(pill: Rail.Pill, tag: String? = null, content: @Composable () -> Unit) {
    Box(
        Modifier.width(RailLayout.width).padding(vertical = RailLayout.gap / 2).then(if (tag != null) Modifier.testTag(tag) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Pill(pill, Modifier.align(Alignment.CenterStart))
        content()
    }
}

/** A colour run (web `tiles`): rooms of one tint side by side stand on a backdrop of it. */
@Composable
private fun Run(tile: Rail.Tile, content: @Composable () -> Unit) {
    val tint = Tint.color(tile.tint)
    if (tint == null) {
        content()
        return
    }
    val r = Radius.surface
    val shape = RoundedCornerShape(
        topStart = if (tile.joinsBefore) 0.dp else r,
        topEnd = if (tile.joinsBefore) 0.dp else r,
        bottomStart = if (tile.joinsAfter) 0.dp else r,
        bottomEnd = if (tile.joinsAfter) 0.dp else r,
    )
    Box(Modifier.width(RailLayout.width)) {
        Box(
            Modifier.matchParentSize()
                .padding(horizontal = (RailLayout.width - RailLayout.tile) / 2 - RailLayout.runPadding)
                .clip(shape)
                .background(tint.copy(alpha = 0.16f)),
        )
        content()
    }
}

/** What a room's tile says to a screen reader: its name, then each of its marks. */
@Composable
private fun describe(title: String, book: Book, waits: Int, busy: Boolean, selected: Boolean): String {
    val parts = mutableListOf(title)
    if (selected) parts += stringResource(R.string.rail_open)
    if (waits > 0) parts += pluralStringResource(R.plurals.home_waits_cd, waits, waits)
    when (val u = book.unread) {
        is Book.Unread.Human -> parts += pluralStringResource(R.plurals.nav_unread_cd, u.count.toInt(), u.count.toInt())
        Book.Unread.Agent -> parts += stringResource(R.string.rail_new_agent)
        Book.Unread.None -> Unit
    }
    if (busy) parts += stringResource(R.string.home_agent_working)
    if (book.inCall != null) parts += stringResource(R.string.nav_call_on)
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoomTile(book: Book, me: Me?, now: Long, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val title = roomTitle(book, me, stringResource(R.string.home_you)).ifBlank { stringResource(R.string.home_untitled) }
    val waits = me?.waitCount(book.id) ?: 0
    val busy = book.isBusy(now)
    val label = describe(title, book, waits, busy, selected)
    TileRow(Rail.pill(book, selected), tag = A11y.Rail.pill(book.id).takeIf { Rail.pill(book, selected) != Rail.Pill.Idle }) {
        Box(
            Modifier
                .size(RailLayout.tile)
                .clip(RoundedCornerShape(if (selected) RailLayout.tile / 3 else RailLayout.tile / 4))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .semantics {
                    contentDescription = label
                    role = Role.Button
                    this.selected = selected
                }
                .testTag(A11y.Rail.room(book.id))
                .tourTarget("rooms"),
        ) {
            RoomIcon(book, size = RailLayout.tile, modifier = Modifier.clip(RoundedCornerShape(if (selected) RailLayout.tile / 3 else RailLayout.tile / 4)))
        }
        TileMarks(waits = waits, call = book.inCall != null, busy = busy)
    }
}

/** The tile's corners (web railBadges): the red number bottom right (WaitBadge lifts a face badge; the rail drops it back), the call's speaker top right, ✻ bottom left. */
@Composable
private fun TileMarks(waits: Int, call: Boolean, busy: Boolean) {
    Box(Modifier.size(RailLayout.tile)) {
        if (waits > 0) WaitBadge(waits, Modifier.align(Alignment.BottomEnd).offset(y = Spacing.lg), onFace = true)
        if (call) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(IconSize.md).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_nav_call),
                    contentDescription = null,
                    tint = if (isSystemInDarkTheme()) DecoColors.Dark.brandGreenText else DecoColors.Light.brandGreenText,
                    modifier = Modifier.size(IconSize.xs),
                )
            }
        }
        if (busy) BusyBadge(Modifier.align(Alignment.BottomStart))
    }
}

/** ✻ on a tile's bottom-left corner: an agent is at work. Still, not spinning; the background-coloured ring keeps it apart from a green tile. */
@Composable
private fun BusyBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.offset(x = (-4).dp, y = 4.dp).size(IconSize.md).clip(CircleShape)
            .background(DecoColors.brandGreen).border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text("✻", color = DecoColors.Dark.brandGreenText, style = glyph(10.sp), fontWeight = FontWeight.Bold) }
}

/**
 * The cube (web RailCube): the Inbox, with what waits on you. The agent's 3D cube ([RailCubeMark]) turns slowly while
 * an agent works in one of your rooms; where it cannot turn (before Android 13, reduced motion) it stays still and
 * wears the rooms' ✻ instead.
 */
@Composable
private fun Cube(waiting: Int, working: Boolean, current: Boolean, onClick: () -> Unit) {
    val inbox = stringResource(R.string.rail_inbox)
    val label = listOfNotNull(
        inbox,
        pluralStringResource(R.plurals.home_waits_cd, waiting, waiting).takeIf { waiting > 0 },
        stringResource(R.string.rail_agents_working).takeIf { working },
    ).joinToString(" · ")
    val indicator = RailCube.indicator(working, canTurn = rememberCubeCanTurn())
    TileRow(if (current) Rail.Pill.Selected else Rail.Pill.Idle) {
        // The web draws the cube on a canvas a third larger than the tile (the shader leaves room around it).
        Box(Modifier.size(RailLayout.tile), contentAlignment = Alignment.Center) {
            RailCubeMark(
                turning = indicator == RailCube.Indicator.Turning,
                modifier = Modifier.requiredSize(RailLayout.tile * RailCube.CANVAS_PER_TILE)
                    .then(if (indicator == RailCube.Indicator.Turning) Modifier.testTag(A11y.Rail.WORKING) else Modifier),
            )
        }
        Box(
            Modifier
                .size(RailLayout.tile)
                .clip(RoundedCornerShape(if (current) RailLayout.tile / 3 else RailLayout.tile / 2))
                .combinedClickableCompat(onClick)
                .semantics {
                    contentDescription = label
                    role = Role.Button
                    selected = current
                }
                .testTag(A11y.Rail.INBOX)
                .tourTarget("inbox"),
        )
        if (waiting > 0 || indicator == RailCube.Indicator.Badge) {
            Box(Modifier.size(RailLayout.tile)) {
                if (waiting > 0) WaitBadge(waiting, Modifier.align(Alignment.BottomEnd).offset(y = Spacing.lg).testTag(A11y.Rail.INBOX_COUNT), onFace = true)
                if (indicator == RailCube.Indicator.Badge) BusyBadge(Modifier.align(Alignment.BottomStart).testTag(A11y.Rail.WORKING))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier = combinedClickable(onClick = onClick)

/** A DM with news (web RailDm): the person's face with the count of new messages. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DmTile(dm: Rail.FreshDm, me: Me?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val book = dm.book
    val name = roomTitle(book, me, stringResource(R.string.home_you))
    // the same words as a room's tile: its name, its red number, its news (web RailDm's label, decocms/chat#1517)
    val label = describe(name, book, dm.count, busy = false, selected = false)
    val peer = me?.let { book.peer(it.email) } ?: book.id
    // The edge says who wrote: a person (strong) or only agents (faint), as for a room.
    TileRow(Rail.pill(book, selected = false)) {
        Box(
            Modifier
                .size(RailLayout.tile)
                .clip(CircleShape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .semantics {
                    contentDescription = label
                    role = Role.Button
                }
                .testTag(A11y.Rail.dm(book.id)),
        ) { Avatar(peer, name, size = RailLayout.tile, photoVersion = book.peerAvatar) }
        if (dm.count > 0) Box(Modifier.size(RailLayout.tile)) {
            DecoBadge(
                dm.count.toLong(),
                DecoColors.destructive,
                Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 6.dp),
                size = BadgeSize.sm,
                ring = MaterialTheme.colorScheme.background,
            )
        }
    }
}

/**
 * A folder (web RailFolder): closed, its tile in its colour with its rooms' marks summed;
 * open, its rooms below it on a backdrop of its colour. A tap opens or closes it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(
    entry: Rail.Entry.Folder,
    me: Me?,
    open: Boolean,
    selected: String?,
    /** navigation.rail-active: its rooms as drawn, and how many wait behind its "+N". */
    fold: Rail.Fold,
    quietOpen: Boolean,
    onQuiet: () -> Unit,
    onToggle: () -> Unit,
    onLongClick: () -> Unit,
    room: @Composable (Book) -> Unit,
) {
    val folder = entry.folder
    val tint = Tint.color(folder.tint) ?: MaterialTheme.colorScheme.onSurfaceVariant
    val signals = Rail.signals(me, entry.rooms)
    val inside = entry.rooms.any { it.id == selected }
    val name = folder.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.nav_folder)
    val label = listOfNotNull(
        name,
        pluralStringResource(R.plurals.nav_folder_rooms, entry.rooms.size, entry.rooms.size),
        stringResource(if (open) R.string.rail_folder_open else R.string.rail_folder_closed),
        stringResource(R.string.rail_open).takeIf { !open && inside },
        pluralStringResource(R.plurals.home_waits_cd, signals.waits, signals.waits).takeIf { signals.waits > 0 && !open },
        // Closed, the folder speaks its rooms' signals too, as its pill and speaker show them.
        when (val u = signals.unread) {
            is Book.Unread.Human -> pluralStringResource(R.plurals.nav_unread_cd, u.count.toInt(), u.count.toInt())
            Book.Unread.Agent -> stringResource(R.string.rail_new_agent)
            else -> null
        }?.takeIf { !open },
        stringResource(R.string.nav_call_on).takeIf { signals.call && !open },
    ).joinToString(" · ")
    val pill = when {
        !open && inside -> Rail.Pill.Selected
        open -> Rail.Pill.Idle
        signals.unread is Book.Unread.Human -> Rail.Pill.Human
        signals.unread == Book.Unread.Agent -> Rail.Pill.Agent
        else -> Rail.Pill.Idle
    }
    Box(Modifier.width(RailLayout.width)) {
        if (open) {
            Box(
                Modifier.matchParentSize()
                    .padding(horizontal = (RailLayout.width - RailLayout.tile) / 2 - RailLayout.runPadding)
                    .clip(RoundedCornerShape(RailLayout.openFolderRadius))
                    .background(tint.copy(alpha = 0.12f)),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            TileRow(pill) {
                Box(
                    Modifier
                        .size(if (open) RailLayout.tile - Spacing.md else RailLayout.tile)
                        // closed, the folder's tile is rounded as a room's (web RailFolder rounded-[0.6875rem], #1575)
                        .clip(RoundedCornerShape(RailLayout.tile / 4))
                        .background(tint.copy(alpha = 0.2f))
                        .combinedClickable(onClick = onToggle, onLongClick = onLongClick)
                        .semantics {
                            contentDescription = label
                            role = Role.Button
                            this.selected = !open && inside
                        }
                        .testTag(A11y.Rail.folder(folder.id)),
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(R.drawable.ic_nav_folder), contentDescription = null, tint = tint) }
                if (!open) TileMarks(waits = signals.waits, call = signals.call, busy = false)
            }
            if (open) {
                fold.shown.forEach { room(it) }
                if (fold.quiet > 0) RailQuiet(fold.quiet, quietOpen, others = false, tag = A11y.Rail.quiet(folder.id), onClick = onQuiet)
            }
        }
    }
}

/**
 * navigation.rail-active (web RailQuiet.svelte): the "+N" at the end of a folder, or of the rooms outside folders
 * ([others]: "Outras salas (N)", opens the search with only them). Folded: a dashed outline with "+N"; a folder's open
 * one is a solid chip with a chevron up that folds them again.
 */
@Composable
private fun RailQuiet(count: Int, open: Boolean, others: Boolean, tag: String, onClick: () -> Unit) {
    val label = when {
        open -> stringResource(R.string.rail_quiet_hide)
        others -> stringResource(R.string.rail_others, count)
        else -> pluralStringResource(R.plurals.rail_quiet, count, count)
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(RailLayout.quietRadius)
    Box(
        Modifier.width(RailLayout.width).padding(top = 10.dp, bottom = RailLayout.gap / 2),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(RailLayout.quietWidth, RailLayout.quietHeight)
                .clip(shape)
                .then(
                    if (open) Modifier.background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    else Modifier.drawBehind {
                        val r = RailLayout.quietRadius.toPx()
                        drawRoundRect(
                            muted.copy(alpha = 0.5f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = 1.dp.toPx(),
                                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
                            ),
                        )
                    },
                )
                .combinedClickable(onClick = onClick)
                .semantics {
                    contentDescription = label
                    role = Role.Button
                }
                .testTag(tag),
            contentAlignment = Alignment.Center,
        ) {
            if (open) {
                Icon(painterResource(R.drawable.ic_room_chevron_down), contentDescription = null, tint = muted, modifier = Modifier.size(16.dp).rotate(180f))
            } else {
                Text("+$count", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = muted)
            }
        }
    }
}

/** A round button at the rail's foot: 48 to touch, the icon 24. */
@Composable
private fun RailButton(icon: Int, label: String, tag: String, onClick: () -> Unit) {
    // onboarding.tour: the rail's Buscar and + are the tour's "search" and "new".
    val stop = when (tag) { A11y.Rail.SEARCH -> "search"; A11y.Rail.PLUS -> "new"; else -> null }
    IconButton(onClick = onClick, modifier = Modifier.size(RailLayout.tile).testTag(tag).then(if (stop != null) Modifier.tourTarget(stop) else Modifier)) {
        Icon(painterResource(icon), contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.lg))
    }
}

/** You, at the foot (Discord's account corner): Configurações, Arquivadas, Guia, Ver o tour, Novidades, Sair. */
@Composable
private fun AccountTile(me: Me?, onOpenSettings: () -> Unit, onOpenArchived: () -> Unit, onGuide: () -> Unit, onSignOut: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var whatsNew by remember { mutableStateOf(false) }
    if (whatsNew) cx.deco.android.features.account.WhatsNewSheet(onDismiss = { whatsNew = false })
    val account = stringResource(R.string.home_account)
    Box(Modifier.padding(vertical = Spacing.xs)) {
        Box(
            Modifier.size(RailLayout.tile).clip(CircleShape)
                .combinedClickableCompat { menu = true }
                .semantics { contentDescription = account; role = Role.Button }
                .testTag(A11y.Rail.ACCOUNT)
                .tourTarget("guide"),
            contentAlignment = Alignment.Center,
        ) { Avatar(me?.email.orEmpty(), me?.name ?: me?.email ?: "?", size = RailLayout.tile - Spacing.md, photoVersion = me?.avatar) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            me?.email?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md))
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.settings_title)) }, onClick = { menu = false; onOpenSettings() },
                modifier = Modifier.testTag(A11y.Home.SETTINGS))
            DropdownMenuItem(text = { Text(stringResource(R.string.home_archived)) }, onClick = { menu = false; onOpenArchived() },
                modifier = Modifier.testTag(A11y.Home.ARCHIVED))
            DropdownMenuItem(text = { Text(stringResource(R.string.home_guide)) }, onClick = { menu = false; onGuide() },
                modifier = Modifier.testTag(A11y.Rail.GUIDE))
            // onboarding.tour: "Ver o tour" (web AppNavigation's guide menu).
            DropdownMenuItem(text = { Text(stringResource(R.string.tour_show)) }, onClick = { menu = false; cx.deco.android.features.onboarding.Tour.start() },
                modifier = Modifier.testTag("rail.tour"))
            // home.update-notes: "O que há de novo" (thread 1497d9bb), as on the phone's guide menu.
            DropdownMenuItem(text = { Text(stringResource(R.string.home_whats_new)) }, onClick = { menu = false; whatsNew = true },
                modifier = Modifier.testTag(A11y.Rail.WHATS_NEW))
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_sign_out_device), color = DecoColors.destructive) },
                onClick = { menu = false; onSignOut() },
                modifier = Modifier.testTag(A11y.Home.SIGN_OUT),
            )
        }
    }
}


/**
 * navigation.favorites (web application/PinnedRooms.svelte): the rooms you starred, right under the cube, in the
 * order of their stars, in a folder behind a star. A tap on the star opens or closes it, and it stays so on this
 * device ([HomeModel.pinsOpen]; open when never set). A pointer resting on a tile (150 ms) opens a list beside it with
 * your threads of that room only, drawn as the Inbox draws them, and "Abrir sala"; a tap on the tile opens the room,
 * a long press its menu.
 */
@Composable
private fun PinnedRooms(
    model: HomeModel,
    me: Me?,
    now: Long,
    selected: String?,
    onOpenRoom: (String) -> Unit,
    onOpenThread: (String, String) -> Unit,
    menus: @Composable (Book) -> Unit,
) {
    val rooms = Rail.favorites(me)
    if (rooms.isEmpty()) return
    val open by model.pinsOpen.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var listFor by remember { mutableStateOf<String?>(null) }
    val label = stringResource(R.string.nav_pins)
    val here = rooms.any { it.id == selected }
    Column(
        Modifier.padding(top = Spacing.xs).width(RailLayout.tile + Spacing.sm).clip(RoundedCornerShape(RailLayout.openFolderRadius))
            .background(if (open) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .padding(vertical = if (open) Spacing.xs else 0.dp)
            .testTag("rail.pins"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        IconButton(
            onClick = { listFor = null; model.togglePins() },
            modifier = Modifier.size(RailLayout.tile).semantics { stateDescription = if (open) "open" else "closed" }.testTag("rail.pins.star"),
        ) {
            Icon(
                painterResource(if (open) R.drawable.ic_star_filled else R.drawable.ic_star),
                contentDescription = label,
                tint = if (!open && here) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(IconSize.md),
            )
        }
        if (open) rooms.forEach { book ->
            Box(Modifier.testTag("rail.pins.room.${book.id}").hoverOpens { on -> listFor = if (on) book.id else listFor.takeIf { it != book.id } }) {
                RoomTile(
                    book, me, now,
                    selected = book.id == selected,
                    onClick = { listFor = null; onOpenRoom(book.id) },
                    onLongClick = { listFor = null; menuFor = book.id },
                )
                if (menuFor == book.id) {
                    // The room's own menu (its star among it), as on its tile below.
                    menus(book)
                }
                if (listFor == book.id) {
                    PinnedThreads(model, me, book, onDismiss = { listFor = null }, onOpenRoom = { listFor = null; onOpenRoom(book.id) }) { thread ->
                        listFor = null
                        onOpenThread(book.id, thread)
                    }
                }
            }
        }
    }
}

/** The pointer resting on it for 150 ms (web PopoverTrigger openDelay/closeDelay 150): [onHover] true, leaving it false. */
private fun Modifier.hoverOpens(onHover: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    kotlinx.coroutines.coroutineScope {
        var job: kotlinx.coroutines.Job? = null
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                when (event.type) {
                    androidx.compose.ui.input.pointer.PointerEventType.Enter -> {
                        job?.cancel(); job = launch { delay(150); onHover(true) }
                    }
                    androidx.compose.ui.input.pointer.PointerEventType.Exit -> {
                        job?.cancel(); job = launch { delay(150); onHover(false) }
                    }
                    else -> Unit
                }
            }
        }
    }
}

/** A starred room's list (web PinnedRooms PopoverContent): its title, your threads there, "Abrir sala". */
@Composable
private fun PinnedThreads(model: HomeModel, me: Me?, book: Book, onDismiss: () -> Unit, onOpenRoom: () -> Unit, onOpenThread: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableStateOf(0) }
    // Dismissed or done here leaves the list at once (decocms/chat#1524): the rows follow the model's sets.
    val dismissed by model.dismissed.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    val rows by androidx.compose.runtime.produceState<Result<List<ThreadInbox.Row>>?>(null, book.id, attempt, dismissed, done) {
        value = runCatching { model.pinnedThreads(book.id) }
    }
    val title = roomTitle(book, me, stringResource(R.string.home_you)).ifBlank { "deco.chat" }
    // Read in composition (lint LocalContextGetResourceValueCall): the label follows a configuration change.
    val pinsLabel = stringResource(R.string.nav_pins_threads, title)
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopStart,
        offset = androidx.compose.ui.unit.IntOffset(with(androidx.compose.ui.platform.LocalDensity.current) { (RailLayout.tile + Spacing.sm).roundToPx() }, 0),
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        androidx.compose.material3.Surface(
            Modifier.width(320.dp).heightIn(max = 480.dp).testTag("rail.pins.threads.${book.id}"),
            shape = RoundedCornerShape(Radius.control),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 8.dp,
        ) {
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = Spacing.md, end = Spacing.md, top = Spacing.md, bottom = Spacing.xs)
                        .semantics { contentDescription = pinsLabel },
                )
                Column(Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    val loaded = rows
                    when {
                        loaded == null -> Box(Modifier.fillMaxWidth().padding(Spacing.lg), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        loaded.isFailure -> Column(Modifier.fillMaxWidth().padding(Spacing.md), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.nav_pins_failed), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
                        }
                        loaded.getOrThrow().isEmpty() -> Text(
                            stringResource(R.string.nav_pins_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.md),
                        )
                        else -> loaded.getOrThrow().forEach { row ->
                            ThreadInboxRow(
                                row,
                                me,
                                onCopyLink = {
                                    cx.deco.android.features.room.copyText(context, cx.deco.android.features.room.RoomShell.threadLink(model.api.origin.toString(), row.item.bookId, row.item.thread))
                                    model.say(R.string.link_copied)
                                },
                                onDismiss = { model.dismissThread(row) },
                                onDone = { scope.launch { model.markDone(row) } },
                            ) { onOpenThread(row.item.thread) }
                        }
                    }
                }
                HorizontalDivider()
                TextButton(onClick = onOpenRoom, modifier = Modifier.fillMaxWidth().padding(Spacing.xs).testTag("rail.pins.openRoom")) {
                    Text(stringResource(R.string.nav_pins_open_room), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
