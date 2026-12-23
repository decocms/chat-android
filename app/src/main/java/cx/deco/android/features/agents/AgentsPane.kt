package cx.deco.android.features.agents

import cx.deco.android.designsystem.HoverCard
import cx.deco.android.features.welcome.rememberInAppPrompt
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.ControlSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.Card
import androidx.compose.material3.CardDefaults
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import cx.deco.android.designsystem.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedTextField
import cx.deco.android.designsystem.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
import cx.deco.android.core.chat.Optimistic
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.RoomAgentsReads
import cx.deco.android.core.chat.RoomAgent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.params
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.core.ui.DecoDot
import androidx.compose.runtime.produceState
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

/** Yellow of the context bars (the web's warning). */
internal val WARN: androidx.compose.ui.graphics.Color
    @androidx.compose.runtime.Composable @androidx.compose.runtime.ReadOnlyComposable get() = DecoColors.warning

internal fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("deco.chat", text))
}

/**
 * ✻ Agents (agents.*): your agent's state here, Ligar / Desligar, your agents
 * with their delivery switch, rename and remove, other people's agents, the
 * context and limits of each, your queue, Adicionar agent (the two-step wizard,
 * [AddAgentWizard]) and the "Conecte seu agent" card. iOS: `AgentsPane`.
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
        // Waiting for the agent to connect: /ws-me says when it does; in case that notice is missed, look again every
        // 30 s for at most 10 min (web room.ts `tick`), not every 5 s for as long as the pane is open.
        LaunchedEffect(model, hasAgent, agents == null) {
            if (agents == null || hasAgent) return@LaunchedEffect
            val since = System.currentTimeMillis()
            var last = since
            while (true) {
                delay(RoomAgentsReads.OPENING_EVERY_MS)
                val now = System.currentTimeMillis()
                if (!RoomAgentsReads.waitRead(since, last, now)) break
                last = now
                model.refresh()
            }
        }
        var adding by rememberSaveable { mutableStateOf(false) }

        when {
            agents == null && ui.loading -> LoadingState(modifier)
            agents == null -> ErrorState(
                stringResource(R.string.agents_read_failed),
                onRetry = { model.load() },
                modifier = modifier.testTag(A11y.Agents.ERROR),
            )
            else -> AgentsList(agents, ui, state, room, model, onAdd = { adding = true }, modifier = modifier)
        }
        if (adding && agents != null) {
            AddAgentWizard(agents, room, model, onDismiss = { adding = false })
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
    // agents.status: a stage has time limits (abrindo → reconectando), so the lines are worked out again every few
    // seconds, not only when the list is read again.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(STATUS_TICK_MS)
            value = System.currentTimeMillis()
        }
    }
    val mine = Agents.mine(agents, me, now)
    val others = Agents.others(agents, me)
    // system.unconfirmed (web agents/room.ts `dismissing`, AgentQueue.svelte): the dismissed row leaves at once; refused
    // it comes back with "Não foi possível concluir"; unanswered it stays away as "Ainda sem confirmação" until you
    // review it ("Conferi o estado atual").
    val dismissing = remember { Optimistic.Action() }
    val dismissView by dismissing.view.collectAsStateWithLifecycle()
    var dismissId by remember { mutableStateOf<Long?>(null) }
    val fullQueue = Agents.queue(state)
    LaunchedEffect(fullQueue, dismissId) {
        if (dismissId != null && fullQueue.none { it.message.id == dismissId }) dismissing.confirm()
    }
    val hidden = dismissId.takeIf { dismissView.phase == Optimistic.Action.Phase.Pending || dismissView.phase == Optimistic.Action.Phase.Unconfirmed }
    val queue = fullQueue.filter { it.message.id != hidden }
    val summary = Agents.summary(agents, state)
    val hasAgent = Agents.hasAgent(agents, me)
    val scope = rememberCoroutineScope()
    val dismissed = stringResource(R.string.agents_queue_dismissed)

    LazyColumn(modifier) {
        item(key = "state") {
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.lg)) {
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
                        modifier = Modifier.padding(top = Spacing.xs).testTag(A11y.Agents.SETUP_DONE),
                    )
                }
                // agents.toggle: your seats here.
                Row(
                    Modifier.fillMaxWidth().padding(top = Spacing.md),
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
            mineSummary(mine)
            uniqueItems(mine, key = { "mine/${it.key}" }) { row ->
                MineRow(row, busy = row.key in ui.busy, model = model)
            }
        }

        if (others.isNotEmpty()) {
            header(R.string.agents_others)
            uniqueItems(others, key = { "other/${it.id}" }) { agent -> OtherRow(agent, state) }
        }

        // agents.queue
        header(R.string.agents_queue)
        if (queue.isEmpty()) {
            item(key = "queueEmpty") {
                Text(
                    stringResource(R.string.agents_queue_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs).testTag(A11y.Agents.QUEUE_EMPTY),
                )
            }
        }
        uniqueItems(queue, key = { "queue/${it.message.id}" }) { item ->
            Column(
                Modifier.fillMaxWidth()
                    .clickable { room.openThread(item.message.thread, item.message.id) }
                    .padding(horizontal = Spacing.screen, vertical = Spacing.md)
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
                        style = MaterialTheme.typography.labelMedium,
                        color = if (item.state == Agents.QueueState.Blocked) DecoColors.destructive else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            if (dismissing.busy) return@TextButton
                            dismissId = item.message.id
                            scope.launch {
                                val id = item.message.id
                                val outcome = dismissing.run(confirmed = { Agents.queue(room.session.state.value).none { it.message.id == id } }) {
                                    room.session.command("ack.dismiss", params { put("id", id) })
                                }
                                if (outcome == Optimistic.Outcome.Ok) room.notify(dismissed)
                            }
                        },
                        enabled = !dismissing.busy || dismissView.phase == Optimistic.Action.Phase.Error,
                        // A button's text (labelLarge, 14), not a footer's 11; TextButton keeps the 48 touch area.
                        modifier = Modifier.height(ControlSize.button).testTag(A11y.Agents.dismiss(item.message.id)),
                    ) { Text(stringResource(R.string.agents_queue_dismiss), style = MaterialTheme.typography.labelLarge) }
                }
            }
        }

        if (dismissView.phase == Optimistic.Action.Phase.Error || dismissView.phase == Optimistic.Action.Phase.Unconfirmed) {
            item(key = "queueDismiss") {
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.xs).testTag(A11y.Agents.QUEUE_DISMISS_STATUS)) {
                    if (dismissView.phase == Optimistic.Action.Phase.Error) {
                        Text(stringResource(R.string.agents_queue_failed), color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(stringResource(R.string.agents_queue_unconfirmed), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = { dismissing.reset() },
                            modifier = Modifier.padding(top = Spacing.xs).testTag(A11y.Agents.QUEUE_REVIEWED),
                        ) { Text(stringResource(R.string.agents_queue_reviewed)) }
                    }
                }
            }
        }

        // chat-interactive.permission-rules: your "Aprovar sempre" rules here, after the queue (web AgentQueue.svelte).
        approveRulesSection(state.approveRules, room.session)

        item(key = "add") {
            OutlinedButton(
                onClick = onAdd,
                contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.xl),
                modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg).height(ControlSize.button).testTag(A11y.Agents.ADD),
            ) {
                Icon(painterResource(R.drawable.ic_files_add), contentDescription = null, modifier = Modifier.size(IconSize.sm))
                Spacer(Modifier.width(Spacing.xs))
                Text(stringResource(R.string.agents_add))
            }
        }

        // agents.setup
        if (!hasAgent) {
            item(key = "setup") { SetupCard(room, Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md)) }
        }

        ui.error?.let { failure ->
            item(key = "error") {
                Text(
                    failureText(failure),
                    color = DecoColors.destructive,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(Spacing.xl).testTag(A11y.Agents.ERROR),
                )
            }
        }
        item(key = "end") { Spacer(Modifier.height(Spacing.xxxl)) }
    }
}

private const val STATUS_TICK_MS = 5_000L

/**
 * agents.status: the header under "Seus agents" (decocms/chat#1616 `agentStatusSummary`): what needs you first, then
 * ouvindo, abrindo, reconectando, dormindo; with one agent (not off), that agent's own line. Grey, red only when one needs you.
 */
private fun LazyListScope.mineSummary(mine: List<Agents.Mine>) {
    val lives = mine.mapNotNull { it.live }
    if (lives.isEmpty()) return
    item(key = "mineSummary") {
        val lang = stringResource(R.string.agents_stage_lang)
        // One agent that is not off: its own line, without its computer (web AgentFoot `rowSub`).
        val text = lives.singleOrNull()?.takeIf { it.status.kind != AgentStatus.Kind.Off }?.let { AgentStatus.text(lang, it.status.kind, it.agent) }
            ?: AgentStatus.summary(lang, AgentStatus.counts(lives.map { it.status }))
            ?: return@item
        val needsYou = lives.any { it.status.needsYou }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.xs).testTag(A11y.Agents.MINE_SUMMARY),
        ) {
            if (needsYou) {
                DecoDot(DecoColors.destructive)
                Spacer(Modifier.width(Spacing.sm))
            }
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (needsYou) FontWeight.Medium else null,
                color = if (needsYou) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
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

/** "Não deu para <ação>." (or a known refusal's sentence); a taken name says so. Never the server's words. */
@Composable
internal fun failureText(failure: Failure): String = when (failure.status) {
    409 -> stringResource(R.string.agents_name_taken)
    else -> stringResource(failure.action)
}

private fun LazyListScope.header(text: Int) {
    item(key = "header/$text") {
        Column {
            HorizontalDivider()
            Text(
                stringResource(text),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg, bottom = Spacing.xs),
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
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm).testTag(A11y.Agents.mine(row.key))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("✻ @${row.name}", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val live = row.live
                if (live != null) {
                    StatusLine(row, live)
                } else {
                    Text(
                        listOfNotNull(row.detail?.takeIf { it.isNotBlank() }, rowStatus(row.status)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (row.status == Agents.RowStatus.Listening) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (row.switch != null) {
                val label = stringResource(R.string.agents_deliver, "@${row.name}")
                Switch(
                    checked = row.on,
                    onCheckedChange = { model.setDelivery(row, it) },
                    enabled = !busy,
                    modifier = Modifier.padding(start = Spacing.md).testTag(A11y.Agents.delivery(row.key)).semantics { contentDescription = label },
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
        row.live?.let { StatusButton(row, it, busy, model) }
        Limits(row.context, Modifier.padding(top = Spacing.xs))
    }
    if (renaming && row.persona != null) {
        RenameDialog(row.name, onDismiss = { renaming = false }, onSave = { name -> model.rename(row, name) { renaming = false } })
    }
    if (removing && row.persona != null) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.agents_remove_title, row.name)) },
            text = { Text(stringResource(R.string.agents_remove_body)) },
            confirmButton = {
                TextButton(onClick = { removing = false; model.remove(row) }) {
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

/**
 * agents.status (decocms/chat#1616): a dot in the status's tone (a spinner while it opens or reconnects) and one short
 * line, muted while the app handles it, strong only when it needs you. After "ouvindo": its kind and its computer (a
 * phone always names it). Two lines at most, then … .
 */
@Composable
private fun StatusLine(row: Agents.Mine, live: Agents.Live) {
    val lang = stringResource(R.string.agents_stage_lang)
    val status = live.status
    val line = AgentStatus.text(lang, status.kind, live.agent, live.machine)
    val text = if (status.tone == AgentStatus.Tone.On) listOfNotNull(line, row.detail?.takeIf { it.isNotBlank() }).joinToString(" · ") else line
    val bad = status.tone == AgentStatus.Tone.Bad
    val tone = when (status.tone) {
        AgentStatus.Tone.On -> ONLINE
        AgentStatus.Tone.Wait -> WARN
        AgentStatus.Tone.Bad -> DecoColors.destructive
        AgentStatus.Tone.Off -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = Spacing.xxs).testTag(A11y.Agents.status(row.key)),
    ) {
        if (status.kind == AgentStatus.Kind.Starting || status.kind == AgentStatus.Kind.Retrying) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.xs))
        } else {
            DecoDot(tone)
        }
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bad) FontWeight.Medium else null,
            color = if (bad) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The row's one button, only when it needs you: "Tentar de novo" turns it off and on again (a new launch);
 * "Atualizar" and "Instalar" copy the command its computer needs, then say "Copiado" for a moment.
 */
@Composable
private fun StatusButton(row: Agents.Mine, live: Agents.Live, busy: Boolean, model: AgentsModel) {
    val action = live.status.action ?: return
    if (action == AgentStatus.Action.Retry && row.switch == null) return
    val context = LocalContext.current
    val lang = stringResource(R.string.agents_stage_lang)
    var copied by remember(row.key, action) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MS)
            copied = false
        }
    }
    OutlinedButton(
        onClick = {
            when (action) {
                AgentStatus.Action.Retry -> model.retry(row)
                AgentStatus.Action.Update, AgentStatus.Action.Install -> {
                    copy(context, AgentStatus.command(action, live.kind, live.platform))
                    copied = true
                }
            }
        },
        enabled = !busy,
        contentPadding = PaddingValues(horizontal = Spacing.lg),
        modifier = Modifier.padding(top = Spacing.xs).height(ControlSize.button).testTag(A11y.Agents.statusAction(row.key)),
    ) {
        Text(if (copied) stringResource(R.string.agents_copied) else AgentStatus.button(lang, action), style = MaterialTheme.typography.labelLarge)
    }
}

private const val COPIED_MS = 1_500L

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

/**
 * Someone else's agent (web room-sidebar/AgentPresenceRows.svelte): ✻ @name de Pessoa, folder, listening or when seen
 * and its context %. Its context and limits open in a [HoverCard] (ds.hover-card): a resting mouse, focus or a tap.
 */
@Composable
private fun OtherRow(agent: RoomAgent, state: RoomState) {
    val title = "✻ " + stringResource(R.string.agents_of, agent.name ?: agent.who, state.displayName(agent.email))
    val status = when {
        agent.listening -> stringResource(R.string.agents_row_listening)
        agent.seenAt != null -> stringResource(R.string.agents_row_seen, RelativeTime.relative(agent.seenAt!!))
        else -> stringResource(R.string.agents_row_offline)
    }
    val percent = agent.context?.percent
    HoverCard(
        modifier = Modifier.fillMaxWidth().testTag(A11y.Agents.other(agent.id)),
        trigger = { wire ->
            Column(Modifier.fillMaxWidth().then(wire).padding(horizontal = Spacing.screen, vertical = Spacing.sm)) {
                Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(agent.repo, status + (percent?.let { " · $it%" } ?: "")).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (agent.listening) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(listOfNotNull(agent.repo, status).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Limits(agent.context)
    }
}

/** agents.context: Contexto, Sessão de 5h and Semana, with when they reset (iOS `AgentLimits`). */
@Composable
internal fun Limits(context: RoomAgent.Context?, modifier: Modifier = Modifier) {
    val meters = Agents.meters(context)
    if (meters.isEmpty()) return
    Column(modifier.testTag(A11y.Agents.LIMITS), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        meters.forEach { meter ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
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

/** agents.setup: the in-app connect prompt (web SetupInstructions, decocms/chat#1657) on one line, Copiar, and the wait. */
@Composable
private fun SetupCard(room: RoomPaneScope, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prompt = rememberInAppPrompt(room.api.origin.toString(), room.roomId)
    var copied by remember { mutableStateOf(false) }
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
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
    // Bounded by the card's width: the long prompt never widens it (one line, ellipsis).
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surface) {
        SelectionContainer {
            // One line, as the web's PromptLine: the whole prompt is long; Copiar copies all of it.
            Text(prompt, fontFamily = cx.deco.android.designsystem.DecoFonts.mono, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(10.dp))
        }
    }
}
