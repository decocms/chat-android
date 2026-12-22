package cx.deco.android.features.docs

import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import cx.deco.android.core.ui.Radius
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.features.chat.Spinner
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.Checkbox
import androidx.compose.material3.CheckboxDefaults
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import cx.deco.android.designsystem.DecoColors


/**
 * Tarefas (tasks.*): the open thread's tasks with owner, due and a done box;
 * a tap edits, Apagar task. Tasks are asked for in the message box: there is no
 * "Nova tarefa" field (decocms/chat#1199). iOS: `TasksPane` + `TaskEditor`.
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
        if (epic.tasks.isEmpty()) {
            EmptyState(stringResource(R.string.tasks_empty), modifier)
            return
        }
        Column(modifier.verticalScroll(rememberScrollState()).padding(Spacing.xl)) {
            TaskList(epic, state, send = { model.send(it, room::notify) })
        }
    }
}

/**
 * tasks.list / tasks.toggle / tasks.edit: the progress and each task (box,
 * title, owner, due). Also drawn inside the thread's doc, where its "## Tarefas"
 * checklist was; with no task it draws nothing, as web TaskList.svelte (tasks are
 * born from a message, decocms/chat#1199).
 */
@Composable
fun TaskList(epic: Epic, state: RoomState, send: (List<Command>) -> Unit, modifier: Modifier = Modifier) {
    if (epic.tasks.isEmpty()) return
    var editing by remember { mutableStateOf<Epic.Task?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            stringResource(R.string.tasks_progress, epic.tasksDone, epic.tasks.size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(A11y.Tasks.PROGRESS),
        )
        LinearProgressIndicator(
            progress = { epic.tasksDone.toFloat() / epic.tasks.size },
            color = DecoColors.success,
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        )
        // "há N min" moves on its own while a task is in doing (web TaskList.svelte: every 30 s).
        val anyDoing = epic.tasks.any { it.isDoing }
        val now by produceState(System.currentTimeMillis(), anyDoing) {
            value = System.currentTimeMillis()
            while (anyDoing) {
                delay(30_000)
                value = System.currentTimeMillis()
            }
        }
        for (task in epic.tasks) {
            TaskRow(task, state, now, onToggle = { send(listOf(DocCommands.toggle(task))) }, onEdit = { editing = task })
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
private fun TaskRow(task: Epic.Task, state: RoomState, now: Long, onToggle: () -> Unit, onEdit: () -> Unit) {
    val doneLabel = stringResource(if (task.done) R.string.task_done else R.string.task_mark_done)
    // "Fazendo agora" (thread 99c40a62): the agent's mark turns where the box was, on a light wash of its colour.
    val doing = task.isDoing
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val kind = AgentKind.of(task.doing?.kind)
    Row(
        Modifier.then(if (doing) Modifier.background(AgentColors.tile(kind, dark).copy(alpha = 0.10f), Radius.controlShape) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (doing) {
            // A tap still marks it done, like the box.
            Box(
                Modifier.minimumInteractiveComponentSize()
                    .toggleable(value = false, role = Role.Checkbox, onValueChange = { onToggle() })
                    .semantics { contentDescription = doneLabel }
                    .testTag(A11y.Tasks.toggle(task.id)),
                contentAlignment = Alignment.Center,
            ) { Spinner(AgentColors.name(kind, dark), size = 15) }
        } else {
            Checkbox(
                checked = task.done,
                onCheckedChange = { onToggle() },
                modifier = Modifier.semantics { contentDescription = doneLabel }.testTag(A11y.Tasks.toggle(task.id)),
            )
        }
        Column(
            Modifier.weight(1f).clickable(onClick = onEdit).padding(vertical = Spacing.sm).testTag(A11y.Tasks.row(task.id)),
            verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
        ) {
            Text(
                task.title,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
                color = if (task.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val due = task.due?.let { "📅 $it" }
            if (doing) {
                // Who is on it and since when, in place of the owner (the agent works for its human, who owns the task).
                val who = doingWho(task, state)
                val since = TaskDoing.since(task, now)?.let { sinceText(it) }
                val accent = AgentColors.name(kind, dark)
                val line = buildAnnotatedString {
                    withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium)) { append(who) }
                    if (since != null) append(" · $since")
                    if (due != null) append("   $due")
                }
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val owner = task.owner?.let { "👤 " + state.displayName(it) } ?: stringResource(R.string.task_no_owner)
                val line = listOfNotNull(owner, due).joinToString("   ")
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** "Claude de Ana fazendo agora", "Ana fazendo agora", else "Fazendo agora". */
@Composable
private fun doingWho(task: Epic.Task, state: RoomState): String {
    val name = task.doing?.name?.takeIf { it.isNotBlank() }
    val by = task.doing?.by?.takeIf { it.isNotBlank() }
    return when {
        name != null && by != null ->
            stringResource(R.string.task_doing_who, stringResource(R.string.chat_agent_of, name, state.displayName(by)))
        by != null -> stringResource(R.string.task_doing_who, state.displayName(by))
        else -> stringResource(R.string.task_doing_anon)
    }
}

@Composable
private fun sinceText(since: TaskDoing.Since): String = when (since) {
    TaskDoing.Since.Now -> stringResource(R.string.task_doing_now)
    is TaskDoing.Since.Minutes -> stringResource(R.string.task_doing_min, since.n)
    is TaskDoing.Since.Hours -> stringResource(R.string.task_doing_hours, since.n)
    is TaskDoing.Since.Days -> pluralStringResource(R.plurals.task_doing_days, since.n, since.n)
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
