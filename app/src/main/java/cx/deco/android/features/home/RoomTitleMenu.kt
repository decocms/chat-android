package cx.deco.android.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * room-shell.title-menu (web RoomHeader `roomMenuTrigger`, decocms/chat#1759; Pamela, deco.chat msg 10221): a long press
 * on the room's name in the top bar opens the rail's room menu ([RoomMenu], the same items and the same confirms), with
 * what its items open: "Editar sala…" (and from it "Ícone da sala"), "Mover para pasta", archive, leave, delete.
 * [onNotice]: what those say, on the room's own snackbar.
 */
@Composable
fun RoomTitleMenu(model: HomeModel, roomId: String, expanded: Boolean, onDismiss: () -> Unit, onNotice: (Int) -> Unit) {
    val state by model.me.collectAsStateWithLifecycle()
    val me = state.me
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var moveFor by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    val book = me?.books?.firstOrNull { it.id == roomId }
    if (book != null) {
        RoomMenu(
            book = book,
            me = me,
            expanded = expanded,
            onDismiss = onDismiss,
            onMarkRead = { model.markRead(book) },
            onMarkUnread = { model.markUnread(book) },
            onEdit = { editing = true },
            onArchive = { confirm = Confirm.Archive(book) },
            onLeave = { confirm = Confirm.Leave(book) },
            onMove = if (book.isDM) null else ({ moveFor = book.id }),
            noFolders = me.folders.isEmpty(),
            you = me.email,
            onDelete = { confirm = Confirm.Delete(book) },
            onFavorite = { on -> model.favorite(book, on) },
        )
        if (editing) EditRoomSheet(model, book, onDismiss = { editing = false }, onNotice = onNotice)
    }
    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    MoveToFolderHost(model, moveFor, onDismiss = { moveFor = null }, inline = false)
}
