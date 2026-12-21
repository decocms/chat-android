package cx.deco.android.features.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Tint
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet

/** A folder's name as drawn: its own, else "Pasta" (only folders made before names were asked for have none). */
@Composable
internal fun folderLabel(folder: Me.Folder): String = folder.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.nav_folder)

/**
 * The folder's menu (⋮ or a long press; web FolderMenu): Renomear pasta first, Cor da pasta, Marcar como lida,
 * Reordenar (when it can move), Fechar todas as pastas and, apart and in red, Excluir pasta.
 */
@Composable
internal fun FolderMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onColor: () -> Unit,
    /** "Marcar pasta como lida": null when no room of it has something to read ([roomUnread], decocms/chat #1509). */
    onRead: (() -> Unit)?,
    /** "Reordenar": null when it has nowhere to go. */
    onReorder: (() -> Unit)?,
    onCloseAll: () -> Unit,
    onDelete: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable
    fun Lead(icon: Int, tint: Color = muted) = Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(IconSize.md))
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.nav_folder_rename)) },
            leadingIcon = { Lead(R.drawable.ic_chat_edit) },
            onClick = { onDismiss(); onRename() },
            modifier = Modifier.testTag(A11y.Nav.FOLDER_RENAME),
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.nav_folder_tint)) },
            leadingIcon = { Lead(R.drawable.ic_nav_palette) },
            onClick = { onDismiss(); onColor() },
            modifier = Modifier.testTag(A11y.Nav.FOLDER_SETTINGS),
        )
        if (onRead != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.nav_folder_read)) },
                leadingIcon = { Lead(R.drawable.ic_room_check_circle) },
                onClick = { onDismiss(); onRead() },
                modifier = Modifier.testTag(A11y.Nav.FOLDER_READ),
            )
        }
        if (onReorder != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.nav_reorder)) },
                leadingIcon = { Lead(R.drawable.ic_nav_drag) },
                onClick = { onDismiss(); onReorder() },
                modifier = Modifier.testTag(A11y.Nav.REORDER),
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.nav_folders_close)) },
            leadingIcon = { Lead(R.drawable.ic_nav_folder) },
            onClick = { onDismiss(); onCloseAll() },
            modifier = Modifier.testTag(A11y.Nav.FOLDERS_CLOSE),
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.nav_folder_delete), color = DecoColors.destructive) },
            leadingIcon = { Lead(R.drawable.ic_chat_delete, DecoColors.destructive) },
            onClick = { onDismiss(); onDelete() },
            modifier = Modifier.testTag(A11y.Nav.FOLDER_DELETE),
        )
    }
}

/** "Reordenar" (a room's or a folder's): one step up or down among its neighbours. */
@Composable
internal fun ReorderMenu(
    expanded: Boolean,
    id: String,
    shape: List<Rail.Item>,
    onDismiss: () -> Unit,
    onShape: (List<Rail.Item>) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (Rail.canStep(shape, id, -1)) {
            DropdownMenuItem(text = { Text(stringResource(R.string.nav_move_up)) }, onClick = { onDismiss(); onShape(Rail.step(shape, id, -1)) },
                modifier = Modifier.testTag(A11y.Nav.MOVE_UP))
        }
        if (Rail.canStep(shape, id, 1)) {
            DropdownMenuItem(text = { Text(stringResource(R.string.nav_move_down)) }, onClick = { onDismiss(); onShape(Rail.step(shape, id, 1)) },
                modifier = Modifier.testTag(A11y.Nav.MOVE_DOWN))
        }
    }
}

/** Whether "Reordenar" has anywhere to go. */
internal fun canReorder(shape: List<Rail.Item>, id: String) = Rail.canStep(shape, id, -1) || Rail.canStep(shape, id, 1)

/**
 * A folder's name, edited in its own row (mock pastas-mobile 2): the keyboard comes up on the field, ✓ or the
 * keyboard's Done saves, ✕ or back cancels. Renaming: the name selected. A new folder: empty, the room's name as
 * the hint (saving it empty keeps that name).
 */
@Composable
internal fun FolderNameField(
    initial: String,
    hint: String?,
    onDone: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    BackHandler(onBack = onCancel)
    val colors = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).height(ControlSize.field)
                .border(2.dp, colors.primary, Radius.controlShape)
                .padding(horizontal = Spacing.lg),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.text.isEmpty() && hint != null) {
                Text(hint, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = { value = it.copy(text = it.text.replace('\n', ' ').take(Rail.NAME_MAX)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(value.text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(A11y.Nav.FOLDER_NAME),
            )
        }
        Spacer(Modifier.width(Spacing.md))
        RoundAction(
            R.drawable.ic_close, stringResource(R.string.nav_cancel), filled = false,
            modifier = Modifier.testTag(A11y.Nav.FOLDER_NAME_CANCEL), onClick = onCancel,
        )
        Spacer(Modifier.width(Spacing.sm))
        RoundAction(
            R.drawable.ic_check, stringResource(R.string.nav_save), filled = true,
            modifier = Modifier.testTag(A11y.Nav.FOLDER_SAVE), onClick = { onDone(value.text) },
        )
    }
}

@Composable
private fun RoundAction(icon: Int, label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.size(ControlSize.iconButton).clip(CircleShape)
            .then(if (filled) Modifier.background(colors.onBackground) else Modifier.border(1.dp, colors.outline, CircleShape))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon), contentDescription = null,
            tint = if (filled) colors.background else colors.onSurfaceVariant,
            modifier = Modifier.size(IconSize.md),
        )
    }
}

/** The line under the name field: how to save and cancel. */
@Composable
internal fun FolderNameHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.nav_folder_name_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** "Cor da pasta": one tap picks it (web FolderSettings, colour half). */
@Composable
internal fun FolderTintDialog(folder: Me.Folder, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nav_folder_tint)) },
        text = { TintPicker(folder.tint, onPick = onPick, modifier = Modifier.testTag(A11y.Nav.FOLDER_TINTS)) },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.nav_cancel)) } },
    )
}

/**
 * The name in a dialog, where a row has no room for a field (the narrow rail's tiles): "Renomear pasta" with the
 * name, a new folder empty with the room's name as the hint.
 */
@Composable
internal fun FolderNameDialog(initial: String, hint: String?, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nav_folder_rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.copy(text = it.text.replace('\n', ' ').take(Rail.NAME_MAX)) },
                singleLine = true,
                placeholder = hint?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(name.text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(A11y.Nav.FOLDER_NAME),
            )
        },
        confirmButton = {
            TextButton(onClick = { onDone(name.text) }, modifier = Modifier.testTag(A11y.Nav.FOLDER_SAVE)) { Text(stringResource(R.string.nav_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(A11y.Nav.FOLDER_NAME_CANCEL)) { Text(stringResource(R.string.nav_cancel)) }
        },
    )
}

/**
 * The room menu's "Mover para pasta" (mock pastas-mobile 3): your folders by name and colour with how many rooms,
 * the current one with ✓ and no action, then "Nova pasta…" and, when it is in one, "Remover da pasta".
 */
@Composable
internal fun MoveToFolderSheet(
    book: Book,
    title: String,
    shape: List<Rail.Item>,
    folders: List<Rail.Entry.Folder>,
    onDismiss: () -> Unit,
    onShape: (List<Rail.Item>) -> Unit,
    onNewFolder: () -> Unit,
) {
    val current = Rail.folderOf(shape, book.id)
    val currentName = folders.firstOrNull { it.id == current }?.let { folderLabel(it.folder) }
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true, modifier = Modifier.testTag(A11y.Nav.MOVE_SHEET)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = Spacing.md)) {
            Row(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                RoomIcon(book, size = 36.dp)
                Spacer(Modifier.width(Spacing.lg))
                Column {
                    Text(stringResource(R.string.nav_move_to_folder), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (currentName != null) stringResource(R.string.nav_move_now_in, title, currentName)
                        else stringResource(R.string.nav_move_now_loose, title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (folders.isEmpty()) NoFolders(title)
            folders.forEach { f ->
                val here = f.id == current
                SheetRow(
                    tile = { FolderTile(f.folder.tint, 32.dp) },
                    title = folderLabel(f.folder),
                    sub = if (here) stringResource(R.string.nav_folder_current) else pluralStringResource(R.plurals.nav_folder_rooms, f.rooms.size, f.rooms.size),
                    checked = here,
                    onClick = if (here) null else ({ close { onShape(Rail.moveToFolder(shape, book.id, f.id)) } }),
                    modifier = Modifier.testTag(A11y.Nav.toFolder(f.id)),
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm))
            SheetRow(
                tile = { ActionTile(R.drawable.ic_nav_folder_add) },
                title = stringResource(R.string.nav_new_folder),
                onClick = { close { onNewFolder() } },
                modifier = Modifier.testTag(A11y.Nav.NEW_FOLDER),
            )
            if (current != null) {
                SheetRow(
                    tile = { ActionTile(R.drawable.ic_nav_folder_out) },
                    title = stringResource(R.string.nav_take_out),
                    onClick = { close { onShape(Rail.takeOut(shape, book.id)) } },
                    modifier = Modifier.testTag(A11y.Nav.TAKE_OUT),
                )
            }
            Box(
                Modifier.padding(horizontal = Spacing.xl).padding(top = Spacing.md).fillMaxWidth().height(ControlSize.field)
                    .clip(Radius.cardShape).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button) { close() }
                    .testTag(A11y.Nav.MOVE_CANCEL),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.nav_cancel), style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

/** No folder yet (mock pastas-descoberta-mobile 4c): what a folder is, and that this room goes in the first one. */
@Composable
private fun NoFolders(title: String) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.xxxl, vertical = Spacing.lg).testTag(A11y.Nav.NO_FOLDERS),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).clip(Radius.cardShape).background(colors.surfaceVariant).border(1.dp, colors.outline, Radius.cardShape),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_nav_folder), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(IconSize.lg)) }
        Spacer(Modifier.height(Spacing.lg))
        Text(stringResource(R.string.nav_no_folders), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            stringResource(R.string.nav_no_folders_body, title),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/**
 * "Mover para pasta" from any list (the room menu always offers it): the sheet for [room], and, when "Nova pasta…"
 * is picked where the folder's own row is not on screen ([inline] false), its name in a dialog.
 */
@Composable
internal fun MoveToFolderHost(model: HomeModel, room: String?, onDismiss: () -> Unit, inline: Boolean) {
    val state by model.me.collectAsStateWithLifecycle()
    val naming by model.naming.collectAsStateWithLifecycle()
    var mine by remember { mutableStateOf<String?>(null) }
    val me = state.me
    val entries = Rail.entries(me)
    val book = room?.let { id -> me?.books?.firstOrNull { it.id == id } }
    if (book != null) {
        MoveToFolderSheet(
            book = book,
            title = roomTitle(book, me, stringResource(R.string.home_you)).ifBlank { stringResource(R.string.home_untitled) },
            shape = Rail.shape(entries),
            folders = entries.filterIsInstance<Rail.Entry.Folder>(),
            onDismiss = onDismiss,
            onShape = model::saveRail,
            onNewFolder = { mine = model.newFolder(book.id) },
        )
    }
    val made = naming
    if (!inline && made != null && made.id == mine) {
        FolderNameDialog("", hint = made.roomName, onDismiss = { mine = null; model.cancelNewFolder() }) { typed ->
            mine = null
            model.finishNewFolder(typed)
        }
    }
}

/** A folder's face: its colour at 18% behind the folder glyph. */
@Composable
internal fun FolderTile(tint: String?, size: androidx.compose.ui.unit.Dp) {
    val color = Tint.color(tint) ?: MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_nav_folder), contentDescription = null, tint = color, modifier = Modifier.size(size * 0.56f)) }
}

@Composable
private fun ActionTile(icon: Int) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceVariant).border(1.dp, colors.outline, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(18.dp)) }
}

@Composable
private fun SheetRow(
    tile: @Composable () -> Unit,
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    sub: String? = null,
    checked: Boolean = false,
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg + 2.dp),
    ) {
        tile()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (checked) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * "<Nome> excluída · Desfazer" on [snackbar] after each "Excluir pasta"; Desfazer brings the folder back
 * ([HomeModel.undoDeleteFolder]).
 */
@Composable
fun FolderDeletedNotice(model: HomeModel, snackbar: androidx.compose.material3.SnackbarHostState) {
    val unnamed = stringResource(R.string.nav_folder)
    val deleted = stringResource(R.string.nav_folder_deleted)
    val undo = stringResource(R.string.nav_undo)
    LaunchedEffect(model) {
        model.folderDeleted.collect { gone ->
            val name = gone.folder.name?.takeIf { it.isNotBlank() } ?: unnamed
            val result = snackbar.showSnackbar(
                deleted.replace("%1\$s", name),
                actionLabel = undo,
                withDismissAction = false,
                duration = androidx.compose.material3.SnackbarDuration.Long,
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) model.undoDeleteFolder(gone)
        }
    }
}
