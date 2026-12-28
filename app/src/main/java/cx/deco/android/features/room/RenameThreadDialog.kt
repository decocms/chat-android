package cx.deco.android.features.room

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import cx.deco.android.R
import cx.deco.android.core.A11y

/**
 * room-shell.rename-thread on a phone (web RoomHeader's rename dialog): "Renomear thread", one field ("Nome da
 * thread") filled with [shown], all selected and focused, at most [ThreadActions.MAX_TITLE] characters; "Salvar" only
 * when there is something to save ([ThreadActions.renamedTitle]). The keyboard's send saves; with nothing to save it
 * closes, as the web's form does.
 */
@Composable
fun RenameThreadDialog(shown: String, onSave: (draft: String) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(shown, TextRange(0, shown.length)))
    }
    val focus = remember { FocusRequester() }
    val canSave = ThreadActions.renamedTitle(draft.text, shown) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.thread_rename)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { next ->
                    val max = ThreadActions.MAX_TITLE
                    draft = if (next.text.length <= max) {
                        next
                    } else {
                        TextFieldValue(next.text.take(max), TextRange(minOf(next.selection.start, max), minOf(next.selection.end, max)))
                    }
                },
                label = { Text(stringResource(R.string.thread_rename_field)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSave) onSave(draft.text) else onDismiss() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(A11y.Room.RENAME_FIELD),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft.text) }, enabled = canSave, modifier = Modifier.testTag(A11y.Room.RENAME_SAVE)) {
                Text(stringResource(R.string.thread_rename_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(A11y.Room.RENAME_CANCEL)) {
                Text(stringResource(R.string.thread_rename_cancel))
            }
        },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/**
 * "Renomear thread" from a list without the room's copy (the home's Threads rows, deco.chat thread 04b8d09e msg 6263):
 * the row opens the thread and asks here; the room screen ([Take]) opens the dialog once its copy says you may rename
 * it ([ThreadActions.canRename]; when it may not, the ask is dropped).
 */
object RenameRequests {
    private val asked = MutableStateFlow<Pair<String, String>?>(null)

    /** Rename [thread] of [room] when that room is on screen. */
    fun ask(room: String, thread: String) {
        asked.value = room to thread
    }

    /** The room screen's side: an ask for [roomId] is taken once, and [open] gets its thread. */
    @Composable
    fun Take(roomId: String, open: (String) -> Unit) {
        val request by asked.collectAsState()
        LaunchedEffect(request, roomId) {
            val (room, thread) = request ?: return@LaunchedEffect
            if (room == roomId) {
                asked.value = null
                open(thread)
            }
        }
    }
}
