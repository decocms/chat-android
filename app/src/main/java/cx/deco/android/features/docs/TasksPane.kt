package cx.deco.android.features.docs

import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.EmptyState
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope

private val DoneGreen = Color(0xFF009A41)

/**
 * Tarefas (tasks.*): the open thread's tasks with owner, due and a done box;
 * Nova tarefa, a tap edits, Apagar task. iOS: `TasksPane` + `TaskEditor`.
 */
object TasksPane : RoomPane("tasks", R.string.pane_tasks, R.drawable.ic_room_tasks) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val model = viewModel(key = "docs/${room.roomId}") { DocsModel(room.session, room.api, room.roomId) }
        val state by room.session.state.collectAsStateWithLifecycle()
        val thread by room.session.thread.collectAsStateWithLifecycle()
        val epic = state.epic(thread)
        if (epic == null) {
            EmptyState(stringResource(R.string.tasks_open_thread), modifier)
            return
        }
        Column(modifier.verticalScroll(rememberScrollState()).padding(Spacing.xl)) {
            TaskList(epic, state, send = { model.send(it, room::notify) })
        }
    }
}

/**
 * tasks.list / tasks.toggle / tasks.edit: the progress, each task (box,
 * title, owner, due) and the "Nova tarefa" field. Also drawn inside the
 * thread's doc, where its "## Tarefas" checklist was.
 */
@Composable
fun TaskList(epic: Epic, state: RoomState, send: (List<Command>) -> Unit, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf<Epic.Task?>(null) }
    var newTitle by rememberSaveable(epic.id) { mutableStateOf("") }
    fun add() {
        DocCommands.addTask(epic.id, newTitle)?.let { send(listOf(it)) }
        newTitle = ""
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            stringResource(R.string.tasks_progress, epic.tasksDone, epic.tasks.size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(A11y.Tasks.PROGRESS),
        )
        if (epic.tasks.isNotEmpty()) {
            LinearProgressIndicator(
                progress = { epic.tasksDone.toFloat() / epic.tasks.size },
                color = DoneGreen,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
            )
        }
        for (task in epic.tasks) {
            TaskRow(task, state, onToggle = { send(listOf(DocCommands.toggle(task))) }, onEdit = { editing = task })
        }
        if (epic.tasks.isEmpty()) {
            Text(stringResource(R.string.tasks_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = Spacing.md))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            OutlinedTextField(
                value = newTitle,
                onValueChange = { newTitle = it },
                placeholder = { Text(stringResource(R.string.tasks_new)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f).testTag(A11y.Tasks.NEW),
            )
            OutlinedButton(onClick = ::add, enabled = newTitle.isNotBlank(), modifier = Modifier.testTag(A11y.Tasks.ADD)) {
                Text(stringResource(R.string.tasks_add))
            }
        }
    }
    // The live copy: someone may have changed (or deleted) it while the editor is open.
    val live = editing?.let { open -> epic.tasks.firstOrNull { it.id == open.id } }
    if (live != null) {
        TaskEditor(
            task = live,
            state = state,
            onSave = { title, owner, due -> send(DocCommands.editTask(live, title, owner, due)); editing = null },
            onDelete = { send(listOf(DocCommands.deleteTask(live))); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun TaskRow(task: Epic.Task, state: RoomState, onToggle: () -> Unit, onEdit: () -> Unit) {
    val doneLabel = stringResource(if (task.done) R.string.task_done else R.string.task_mark_done)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = task.done,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(checkedColor = DoneGreen),
            modifier = Modifier.semantics { contentDescription = doneLabel }.testTag(A11y.Tasks.toggle(task.id)),
        )
        Column(
            Modifier.weight(1f).clickable(onClick = onEdit).padding(vertical = Spacing.sm).testTag(A11y.Tasks.row(task.id)),
            verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
        ) {
            Text(
                task.title,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
                color = if (task.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val owner = task.owner?.let { "👤 " + state.displayName(it) } ?: stringResource(R.string.task_no_owner)
            val line = listOfNotNull(owner, task.due?.let { "📅 $it" }).joinToString("   ")
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** tasks.edit: Título, Responsável (a member or no one), Prazo; Apagar task. */
@Composable
private fun TaskEditor(
    task: Epic.Task,
    state: RoomState,
    onSave: (title: String, owner: String?, due: String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable(task.id) { mutableStateOf(task.title) }
    var owner by rememberSaveable(task.id) { mutableStateOf(task.owner) }
    var due by rememberSaveable(task.id) { mutableStateOf(task.due.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.task_sheet_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.task_field_title)) },
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Tasks.TITLE),
                )
                Column {
                    Text(stringResource(R.string.task_owner), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().testTag(A11y.Tasks.OWNER)) {
                        Text(owner?.let { state.displayName(it) } ?: stringResource(R.string.task_no_owner), modifier = Modifier.weight(1f))
                        Text("▾")
                    }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.task_no_owner)) }, onClick = { owner = null; picking = false })
                        state.members.forEach { email ->
                            DropdownMenuItem(
                                text = { Text(state.displayName(email)) },
                                onClick = { owner = email; picking = false },
                                modifier = Modifier.testTag(A11y.Tasks.owner(email)),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = due,
                    onValueChange = { due = it.take(40) },
                    label = { Text(stringResource(R.string.task_due)) },
                    placeholder = { Text(stringResource(R.string.task_due_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Tasks.DUE),
                )
                TextButton(onClick = onDelete, modifier = Modifier.testTag(A11y.Tasks.DELETE)) {
                    Text(stringResource(R.string.task_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, owner, due) }, enabled = title.isNotBlank(), modifier = Modifier.testTag(A11y.Tasks.SAVE)) {
                Text(stringResource(R.string.task_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.doc_cancel)) } },
    )
}
