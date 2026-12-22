package cx.deco.android.features.docs

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import cx.deco.android.core.ui.IconSize
import androidx.compose.foundation.lazy.LazyColumn
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.features.room.PaneAction
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Reminder
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.EmptyState
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope

/**
 * Lembretes (reminders.*): name, whose, when it runs, "próximo …" and the
 * error in red; the Ligado switch, Editar, Apagar lembrete (confirmed) and
 * Novo lembrete (a `reminders/<name>.md` file). iOS: `RemindersPane`.
 */
object RemindersPane : RoomPane("reminders", R.string.pane_reminders, R.drawable.ic_room_alarm) {
    @Composable
    private fun model(room: RoomPaneScope): DocsModel = viewModel(key = "docs/${room.roomId}") { DocsModel(room.session, room.api, room.roomId) }

    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val model = model(room)
        val state by room.session.state.collectAsStateWithLifecycle()
        val draft by model.reminder.collectAsStateWithLifecycle()
        var deleting by remember { mutableStateOf<Reminder?>(null) }
        val send: (List<Command>) -> Unit = { model.send(it, room::notify) }

        // "Novo lembrete" is the header's + (Actions), as Fixados and Apps: once, not again under the empty state.
        if (state.reminders.isEmpty()) {
            EmptyState(stringResource(R.string.reminders_empty), modifier)
        } else {
            LazyColumn(modifier) {
                uniqueItems(state.reminders, key = { it.id }) { r ->
                    ReminderRow(
                        r,
                        state,
                        onToggle = { on -> send(listOf(DocCommands.enableReminder(r, on))) },
                        onEdit = { model.editReminder(r) },
                        onDelete = { deleting = r },
                    )
                }
            }
        }

        draft?.let { d ->
            val saved = stringResource(R.string.reminder_saved)
            ReminderEditor(
                d,
                onChange = { name, text -> model.setReminder(name, text) },
                onSave = { model.saveReminder { room.notify(saved) } },
                onDismiss = model::closeReminder,
            )
        }
        deleting?.let { r ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text(stringResource(R.string.reminder_delete_confirm)) },
                text = { Text(r.name ?: r.text, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                confirmButton = {
                    TextButton(
                        onClick = { send(listOf(DocCommands.deleteReminder(r))); deleting = null },
                        modifier = Modifier.testTag(A11y.Pane.CONFIRM_DELETE_REMINDER),
                    ) { Text(stringResource(R.string.decision_delete_yes), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.reminder_cancel)) } },
            )
        }
    }

    @Composable
    override fun Actions(room: RoomPaneScope) {
        val model = model(room)
        PaneAction.Icon(R.drawable.ic_files_add, stringResource(R.string.reminder_new), onClick = model::newReminder, modifier = Modifier.testTag(A11y.Pane.NEW_REMINDER))
    }
}

@Composable
internal fun ReminderRow(r: Reminder, state: RoomState, onToggle: (Boolean) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var expanded by rememberSaveable(r.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val onLabel = stringResource(R.string.reminder_on)
    Row(
        Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(start = Spacing.xl, top = Spacing.md, bottom = Spacing.md).testTag(A11y.Pane.reminder(r.id)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(r.name ?: r.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val from = stringResource(R.string.reminder_from, state.displayName(r.owner))
            Text(listOfNotNull(from, r.every).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
            r.nextAt?.takeIf { r.enabled && r.error == null }?.let {
                Text(stringResource(R.string.reminder_next, RelativeTime.relative(it)), style = MaterialTheme.typography.bodySmall, color = muted)
            }
            if (r.error != null) {
                // The alert mark, as the web (RemindersPanel.svelte); the server's reason stays in the log (its raw words,
                // often English, never on screen: warnings pass 2).
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), modifier = Modifier.testTag(A11y.Pane.reminderError(r.id))) {
                    Icon(
                        painterResource(R.drawable.ic_room_alert_circle),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 1.dp).size(IconSize.sm),
                    )
                    Text(stringResource(R.string.reminder_save_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (expanded && r.name != null) Text(r.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Spacing.xs))
        }
        Switch(
            checked = r.enabled,
            onCheckedChange = onToggle,
            // A reminder with an error cannot be switched on or off until it is fixed (web: `disabled={!!reminder.error}`).
            enabled = DocRules.canToggle(r),
            modifier = Modifier.semantics { contentDescription = onLabel }.testTag(A11y.Pane.reminderOn(r.id)),
        )
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.testTag(A11y.Pane.reminderMenu(r.id))) {
                Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.reminder_options))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.reminder_edit)) }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.reminder_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onDelete() },
                )
            }
        }
    }
}

/** reminders.edit: Nome (fixed when editing) and the text that says when and what. */
@Composable
private fun ReminderEditor(d: DocsModel.ReminderDraft, onChange: (String, String) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (d.fixed) R.string.reminder_edit_title else R.string.reminder_new)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                OutlinedTextField(
                    value = d.name,
                    onValueChange = { onChange(it, d.text) },
                    label = { Text(stringResource(R.string.reminder_name)) },
                    singleLine = true,
                    enabled = !d.fixed,
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Pane.REMINDER_NAME),
                )
                OutlinedTextField(
                    value = d.text,
                    onValueChange = { onChange(d.name, it) },
                    label = { Text(stringResource(R.string.reminder_text)) },
                    placeholder = { Text(stringResource(R.string.reminder_text_hint)) },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Pane.REMINDER_TEXT),
                )
                Text(stringResource(R.string.reminder_footer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                d.error?.let { Text(stringResource(if (it.isEmpty()) R.string.reminder_need else R.string.reminder_save_failed), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !d.saving, modifier = Modifier.testTag(A11y.Pane.SAVE_REMINDER)) { Text(stringResource(R.string.reminder_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.reminder_cancel)) } },
    )
}
