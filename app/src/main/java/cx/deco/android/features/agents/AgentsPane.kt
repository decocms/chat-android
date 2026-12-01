package cx.deco.android.features.agents

import cx.deco.android.core.ui.Spacing
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.params
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

/** Yellow of the context bars (the web's warning). */
internal val WARN = Color(0xFFC56E00)

internal fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("deco.chat", text))
}

/**
 * ✻ Agents (agents.*): your agent's state here, Ligar / Desligar, your agents
 * with their delivery switch, rename and remove, other people's agents, the
 * context and limits of each, your queue, Adicionar agent (Computador, Nuvem,
 * Sessão) and the "Conecte seu agent" card. iOS: `AgentsPane`.
 */
object AgentsPane : RoomPane("agents", R.string.pane_agents, R.drawable.ic_room_sparkles) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val container = LocalAppContainer.current
        val model = viewModel(key = "agents/${room.roomId}") {
            AgentsModel(room.api, room.roomId, me = { room.session.state.value.me }, changes = container.me.agentsChanged)
        }
        val ui by model.state.collectAsStateWithLifecycle()
        val state by room.session.state.collectAsStateWithLifecycle()
        val agents = ui.room
        val hasAgent = agents != null && Agents.hasAgent(agents, state.me)
        LaunchedEffect(model) { model.refresh() }
        // Waiting for the agent to connect: look again every 5 s (/ws-me also says when it does).
        LaunchedEffect(model, hasAgent, agents == null) {
            while (agents != null && !hasAgent) {
                delay(Sandboxes.POLL_MS)
                model.refresh()
            }
        }
        var adding by rememberSaveable { mutableStateOf(false) }

        when {
            agents == null && ui.loading -> LoadingState(modifier)
            agents == null -> ErrorState(
                stringResource(R.string.agents_read_failed),
                ui.loadError?.message,
                onRetry = { model.load() },
                modifier = modifier.testTag(A11y.Agents.ERROR),
            )
            else -> AgentsList(agents, ui, state, room, model, onAdd = { adding = true }, modifier = modifier)
        }
        if (adding && agents != null) {
            AddAgentDialog(agents, room, model, onDismiss = { adding = false })
        }
    }
}

@Composable
private fun AgentsList(
    agents: AgentsRoom,
    ui: AgentsModel.State,
    state: RoomState,
    room: RoomPaneScope,
    model: AgentsModel,
    onAdd: () -> Unit,
    modifier: Modifier,
) {
    val me = state.me
    val mine = Agents.mine(agents, me)
    val others = Agents.others(agents, me)
    val queue = Agents.queue(state)
    val summary = Agents.summary(agents, state)
    val hasAgent = Agents.hasAgent(agents, me)
    val scope = rememberCoroutineScope()
    val dismissed = stringResource(R.string.agents_queue_dismissed)

    LazyColumn(modifier) {
        item(key = "state") {
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 12.dp)) {
                Text(
                    statusText(summary),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (summary.status == Agents.Status.Blocked) DecoColors.destructive else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(A11y.Agents.STATE),
                )
                if (ui.justConnected) {
                    Text(
                        stringResource(R.string.agents_setup_done),
                        color = ONLINE,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp).testTag(A11y.Agents.SETUP_DONE),
                    )
                }
                // agents.toggle: your seats here.
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (agents.claudeOn) R.string.agents_turn_off else R.string.agents_turn_on))
                        Text(
                            stringResource(R.string.agents_local),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = agents.claudeOn,
                        onCheckedChange = { model.setClaude(it) },
                        enabled = AgentsModel.TOGGLE !in ui.busy,
                        modifier = Modifier.testTag(A11y.Agents.TOGGLE),
                    )
                }
            }
        }

        if (mine.isNotEmpty()) {
            header(R.string.agents_mine)
            items(mine, key = { "mine/${it.key}" }) { row ->
                MineRow(row, busy = row.key in ui.busy, model = model)
            }
        }

        if (others.isNotEmpty()) {
            header(R.string.agents_others)
            items(others, key = { "other/${it.id}" }) { agent -> OtherRow(agent, state) }
        }

        // agents.queue
        header(R.string.agents_queue)
        if (queue.isEmpty()) {
            item(key = "queueEmpty") {
                Text(
                    stringResource(R.string.agents_queue_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 4.dp).testTag(A11y.Agents.QUEUE_EMPTY),
                )
            }
        }
        items(queue, key = { "queue/${it.message.id}" }) { item ->
            Column(
                Modifier.fillMaxWidth()
                    .clickable { room.openThread(item.message.thread, item.message.id) }
                    .padding(horizontal = Spacing.screen, vertical = 8.dp)
                    .testTag(A11y.Agents.queued(item.message.id)),
            ) {
                Text(stripMarkdownForPreview(item.message.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(
                            when (item.state) {
                                Agents.QueueState.Blocked -> R.string.agents_queue_blocked
                                Agents.QueueState.Doing -> R.string.agents_queue_doing
                                Agents.QueueState.Queued -> R.string.agents_queue_queued
                            },
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.state == Agents.QueueState.Blocked) DecoColors.destructive else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            scope.launch {
                                runCatching { room.session.command("ack.dismiss", params { put("id", item.message.id) }) }
                                    .onSuccess { room.notify(dismissed) }
                                    .onFailure { room.notify(it.message ?: dismissed) }
                            }
                        },
                        modifier = Modifier.testTag(A11y.Agents.dismiss(item.message.id)),
                    ) { Text(stringResource(R.string.agents_queue_dismiss), style = MaterialTheme.typography.labelSmall) }
                }
            }
        }

        item(key = "add") {
            OutlinedButton(
                onClick = onAdd,
                modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 12.dp).testTag(A11y.Agents.ADD),
            ) { Text("+ " + stringResource(R.string.agents_add)) }
        }

        // agents.setup
        if (!hasAgent) {
            item(key = "setup") { SetupCard(room, Modifier.padding(horizontal = Spacing.screen, vertical = 8.dp)) }
        }

        ui.error?.let { failure ->
            item(key = "error") {
                Text(
                    failureText(failure),
                    color = DecoColors.destructive,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(16.dp).testTag(A11y.Agents.ERROR),
                )
            }
        }
        item(key = "end") { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun statusText(summary: Agents.Summary): String {
    val base = stringResource(
        when (summary.status) {
            Agents.Status.None -> R.string.agents_state_none
            Agents.Status.Off -> R.string.agents_state_off
            Agents.Status.Working -> R.string.agents_state_working
            Agents.Status.Listening -> R.string.agents_state_listening
            Agents.Status.NotListening -> R.string.agents_state_late
            Agents.Status.Blocked -> R.string.agents_state_blocked
        },
    )
    return if (summary.queued > 0) base + " · " + pluralStringResource(R.plurals.agents_queued_count, summary.queued, summary.queued) else base
}

@Composable
internal fun failureText(failure: Failure): String = when {
    failure.status == 409 -> stringResource(R.string.agents_name_taken)
    failure.message.isNotBlank() -> failure.message
    else -> stringResource(R.string.agents_failed)
}

private fun LazyListScope.header(text: Int) {
    item(key = "header/$text") {
        Column {
            HorizontalDivider()
            Text(
                stringResource(text),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
        }
    }
}

/** One of your agents: ✻ @name, kind · machine, how it is, its switch; ⋮ rename / remove for an agent (persona). */
@Composable
private fun MineRow(row: Agents.Mine, busy: Boolean, model: AgentsModel) {
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 6.dp).testTag(A11y.Agents.mine(row.key))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("✻ @${row.name}", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = rowStatus(row.status)
                Text(
                    listOfNotNull(row.detail?.takeIf { it.isNotBlank() }, status).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (row.status == Agents.RowStatus.Listening) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (row.switch != null) {
                val label = stringResource(R.string.agents_deliver, "@${row.name}")
                Switch(
                    checked = row.on,
                    onCheckedChange = { model.setDelivery(row, it) },
                    enabled = !busy,
                    modifier = Modifier.padding(start = 8.dp).testTag(A11y.Agents.delivery(row.key)).semantics { contentDescription = label },
                )
            }
            if (row.persona != null) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.testTag(A11y.Agents.menu(row.key))) {
                        Icon(
                            painterResource(R.drawable.ic_room_more),
                            contentDescription = stringResource(R.string.agents_menu, "@${row.name}"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.agents_rename)) },
                            onClick = { menu = false; renaming = true },
                            modifier = Modifier.testTag(A11y.Agents.rename(row.key)),
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.agents_remove), color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; removing = true },
                            modifier = Modifier.testTag(A11y.Agents.remove(row.key)),
                        )
                    }
                }
            }
        }
        Limits(row.context, Modifier.padding(top = 4.dp))
    }
    if (renaming && row.persona != null) {
        RenameDialog(row.name, onDismiss = { renaming = false }, onSave = { name -> model.rename(row.persona, name) { renaming = false } })
    }
    if (removing && row.persona != null) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.agents_remove_title, row.name)) },
            text = { Text(stringResource(R.string.agents_remove_body)) },
            confirmButton = {
                TextButton(onClick = { removing = false; model.remove(row.persona) }) {
                    Text(stringResource(R.string.agents_remove), color = DecoColors.destructive)
                }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.agents_cancel)) } },
        )
    }
}

@Composable
private fun rowStatus(status: Agents.RowStatus): String = when (status) {
    Agents.RowStatus.Listening -> stringResource(R.string.agents_row_listening)
    Agents.RowStatus.Opening -> stringResource(R.string.agents_row_opening)
    Agents.RowStatus.Off -> stringResource(R.string.agents_row_off)
    Agents.RowStatus.Offline -> stringResource(R.string.agents_row_offline)
    Agents.RowStatus.Muted -> stringResource(R.string.agents_row_muted)
    is Agents.RowStatus.Seen -> stringResource(R.string.agents_row_seen, RelativeTime.relative(status.at))
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    val valid = name.isNotBlank() && Agents.validName(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.agents_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.lowercase().replace(' ', '-') },
                singleLine = true,
                isError = !valid,
                supportingText = { Text(stringResource(if (valid) R.string.agents_name_help else R.string.agents_name_bad)) },
                modifier = Modifier.testTag(A11y.Agents.NAME),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = valid && name != current) { Text(stringResource(R.string.agents_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.agents_cancel)) } },
    )
}

/** Someone else's agent: ✻ @name de Pessoa · folder, listening or when seen, and its context and limits. */
@Composable
private fun OtherRow(agent: RoomAgent, state: RoomState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 6.dp).testTag(A11y.Agents.other(agent.id))) {
        Text(
            "✻ " + stringResource(R.string.agents_of, agent.name ?: agent.who, state.displayName(agent.email)),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val status = when {
            agent.listening -> stringResource(R.string.agents_row_listening)
            agent.seenAt != null -> stringResource(R.string.agents_row_seen, RelativeTime.relative(agent.seenAt!!))
            else -> stringResource(R.string.agents_row_offline)
        }
        Text(
            listOfNotNull(agent.repo, status).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = if (agent.listening) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Limits(agent.context, Modifier.padding(top = 4.dp))
    }
}

/** agents.context: Contexto, Sessão de 5h and Semana, with when they reset (iOS `AgentLimits`). */
@Composable
internal fun Limits(context: RoomAgent.Context?, modifier: Modifier = Modifier) {
    val meters = Agents.meters(context)
    if (meters.isEmpty()) return
    Column(modifier.testTag(A11y.Agents.LIMITS), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        meters.forEach { meter ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        when (meter.kind) {
                            Agents.MeterKind.Context -> R.string.agents_ctx_context
                            Agents.MeterKind.FiveHour -> R.string.agents_ctx_five_hour
                            Agents.MeterKind.Week -> R.string.agents_ctx_week
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(84.dp),
                )
                LinearProgressIndicator(
                    progress = { (meter.percent / 100).toFloat().coerceIn(0f, 1f) },
                    color = when (Agents.tone(meter.percent)) {
                        Agents.Tone.Bad -> DecoColors.destructive
                        Agents.Tone.Warn -> WARN
                        Agents.Tone.Ok -> ONLINE
                    },
                    modifier = Modifier.weight(1f),
                )
                val percent = meter.percent.toInt()
                Text(
                    meter.resetAt?.let { stringResource(R.string.agents_ctx_reset, percent, RelativeTime.relative(it * 1000)) }
                        ?: stringResource(R.string.agents_ctx_percent, percent),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** agents.setup: the line to paste into Claude Code, Copiar, and the wait. */
@Composable
private fun SetupCard(room: RoomPaneScope, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prompt = Agents.prompt(room.api.origin.toString(), room.roomId)
    var copied by remember { mutableStateOf(false) }
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.agents_setup_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.agents_setup_body), style = MaterialTheme.typography.bodySmall)
            PromptBox(prompt)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { copy(context, prompt); copied = true }, modifier = Modifier.testTag(A11y.Agents.COPY_SETUP)) {
                    Text(stringResource(if (copied) R.string.agents_copied else R.string.agents_copy))
                }
                Text(
                    stringResource(R.string.agents_waiting),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PromptBox(prompt: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surface) {
        SelectionContainer {
            Text(prompt, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
        }
    }
}

/**
 * agents.where + agents.personas: Computador (a named agent on a computer
 * running the deco.chat app), Nuvem (a sandbox) or Sessão (paste the setup
 * into an agent already open). iOS: `AddAgentSheet`.
 */
@Composable
private fun AddAgentDialog(agents: AgentsRoom, room: RoomPaneScope, model: AgentsModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val ui by model.state.collectAsStateWithLifecycle()
    val computers = Agents.computers(agents)
    var place by rememberSaveable { mutableStateOf("computer") }
    var machine by rememberSaveable { mutableStateOf(computers.firstOrNull { it.online }?.id ?: computers.firstOrNull()?.id) }
    var kind by rememberSaveable { mutableStateOf("claude") }
    var name by rememberSaveable { mutableStateOf("") }
    val kinds = Agents.kinds(computers.firstOrNull { it.id == machine })
    if (kind !in kinds) kind = kinds.first()
    val prompt = Agents.prompt(room.api.origin.toString(), room.roomId)
    val busy = AgentsModel.ADD in ui.busy
    val validName = Agents.validName(name)
    LaunchedEffect(Unit) { model.clearError() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.agents_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val places = listOf(
                    "computer" to R.string.agents_place_computer,
                    "cloud" to R.string.agents_place_cloud,
                    "session" to R.string.agents_place_session,
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().testTag(A11y.Agents.PLACE)) {
                    places.forEachIndexed { i, (key, label) ->
                        SegmentedButton(
                            selected = place == key,
                            onClick = { place = key },
                            shape = SegmentedButtonDefaults.itemShape(i, places.size),
                            modifier = Modifier.testTag(A11y.Agents.place(key)),
                        ) { Text(stringResource(label), maxLines = 1) }
                    }
                }
                when (place) {
                    "computer" -> if (computers.isEmpty()) {
                        Text(stringResource(R.string.agents_no_computer), style = MaterialTheme.typography.bodySmall)
                        PromptBox(prompt)
                    } else {
                        Text(stringResource(R.string.agents_computer), style = MaterialTheme.typography.labelLarge)
                        Column(Modifier.testTag(A11y.Agents.MACHINE)) {
                            computers.forEach { m ->
                                Row(
                                    Modifier.fillMaxWidth().selectable(selected = machine == m.id, onClick = { machine = m.id }, role = Role.RadioButton),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = machine == m.id, onClick = null)
                                    Text(
                                        m.name.ifBlank { stringResource(R.string.agents_computer) } +
                                            if (m.online) "" else " · " + stringResource(R.string.agents_computer_offline),
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                        }
                        if (kinds.size > 1) {
                            Text(stringResource(R.string.agents_kind), style = MaterialTheme.typography.labelLarge)
                            Row(Modifier.testTag(A11y.Agents.KIND), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                kinds.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(Agents.kindName(k)) }) }
                            }
                        }
                        NameField(name, validName, R.string.agents_name_hint) { name = it }
                        Text(stringResource(R.string.agents_computer_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    "cloud" -> {
                        NameField(name, validName, R.string.agents_cloud_name) { name = it }
                        Text(stringResource(R.string.agents_cloud_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        PromptBox(prompt)
                        Text(stringResource(R.string.agents_session_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ui.error?.let { Text(failureText(it), color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            when {
                place == "session" || (place == "computer" && computers.isEmpty()) ->
                    TextButton(onClick = { copy(context, prompt); onDismiss() }, modifier = Modifier.testTag(A11y.Agents.CREATE)) {
                        Text(stringResource(R.string.agents_copy))
                    }
                else -> TextButton(
                    onClick = {
                        if (place == "computer") {
                            machine?.let { m -> model.addOnComputer(m, kind, name) { onDismiss() } }
                        } else {
                            model.addInCloud(name) { onDismiss(); room.openPane(SandboxesPane.id) }
                        }
                    },
                    enabled = !busy && validName && (place == "cloud" || machine != null),
                    modifier = Modifier.testTag(A11y.Agents.CREATE),
                ) { Text(stringResource(R.string.agents_create)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.agents_cancel)) } },
    )
}

@Composable
private fun NameField(value: String, valid: Boolean, hint: Int, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.lowercase().replace(' ', '-')) },
        label = { Text(stringResource(hint)) },
        singleLine = true,
        isError = !valid,
        supportingText = if (valid) null else ({ Text(stringResource(R.string.agents_name_bad)) }),
        modifier = Modifier.fillMaxWidth().testTag(A11y.Agents.NAME),
    )
}
