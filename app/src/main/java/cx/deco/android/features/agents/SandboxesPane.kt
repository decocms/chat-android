package cx.deco.android.features.agents

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.DecoTextField
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedCard
import cx.deco.android.designsystem.RadioButton
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.SandboxCard
import cx.deco.android.core.chat.SandboxList
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.coroutines.delay

/**
 * Agents na nuvem (sandboxes.*): your machines in this room with state and
 * cost, Pausar / Ligar, Rodar setup, Ver log, Terminal, Remover; Criar sandbox
 * (max 3) and the deco Studio agent. iOS: `SandboxesPane`. The freestyle.sh
 * key and the Claude token live in Configurações (track D).
 */
object SandboxesPane : RoomPane("sandboxes", R.string.pane_sandboxes, R.drawable.ic_room_cloud) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val container = LocalAppContainer.current
        val model = viewModel(key = "sandboxes/${room.roomId}") {
            SandboxesModel(room.api, room.roomId, changes = container.me.agentsChanged)
        }
        val ui by model.state.collectAsStateWithLifecycle()
        val list = ui.list
        LaunchedEffect(model) { model.refresh() }
        // While a machine prepares, look again every 5 s (as the web).
        val polling = Sandboxes.polling(list)
        LaunchedEffect(model, polling) {
            while (polling) {
                delay(Sandboxes.POLL_MS)
                model.refresh()
            }
        }
        var terminal by remember { mutableStateOf<SandboxCard?>(null) }

        when {
            list == null && ui.loading -> LoadingState(modifier)
            list == null -> ErrorState(
                stringResource(R.string.sandboxes_read_failed),
                onRetry = { model.load() },
                modifier = modifier,
            )
            else -> SandboxList(list, ui, model, onTerminal = { terminal = it }, modifier = modifier)
        }
        ui.log?.let { log -> LogSheet(log, onDismiss = { model.showLog(null) }) }
        terminal?.let { card -> TerminalDialog(card, room.api, onDismiss = { terminal = null }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SandboxList(list: SandboxList, ui: SandboxesModel.State, model: SandboxesModel, onTerminal: (SandboxCard) -> Unit, modifier: Modifier) {
    var name by rememberSaveable { mutableStateOf("") }
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        item(key = "about") {
            Text(stringResource(R.string.sandboxes_description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!list.connected) {
            item(key = "notConnected") {
                Text(
                    stringResource(R.string.sandboxes_not_connected),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(A11y.Sandboxes.NOT_CONNECTED),
                )
            }
        }
        if (list.sandboxes.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.sandboxes_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(A11y.Sandboxes.EMPTY),
                )
            }
        }
        uniqueItems(list.sandboxes, key = { it.id }) { card ->
            SandboxCardView(card, busy = card.id in ui.busy, model = model, onTerminal = { onTerminal(card) })
        }

        // sandboxes.create
        item(key = "create") {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HorizontalDivider()
                // The name and "Criar sandbox" on one line, one height (ControlSize.field), as Pessoas' invite.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    DecoTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = stringResource(R.string.sandboxes_name),
                        enabled = Sandboxes.canCreate(list),
                        modifier = Modifier.weight(1f).testTag(A11y.Sandboxes.NAME),
                    )
                    Button(
                        onClick = { model.create(name) { name = "" } },
                        enabled = Sandboxes.canCreate(list) && SandboxesModel.CREATE !in ui.busy,
                        shape = Radius.controlShape,
                        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.xl),
                        modifier = Modifier.height(ControlSize.field).testTag(A11y.Sandboxes.CREATE),
                    ) {
                        Icon(painterResource(R.drawable.ic_files_add), contentDescription = null, modifier = Modifier.size(IconSize.sm))
                        Spacer(Modifier.width(Spacing.xs))
                        Text(stringResource(R.string.sandboxes_create))
                    }
                }
                Text(
                    stringResource(if (!list.connected) R.string.sandboxes_key_required else R.string.sandboxes_limit) + "\n" +
                        stringResource(R.string.sandboxes_cost_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // sandboxes.studio-agent
        if (list.studioOrgs.isNotEmpty()) {
            item(key = "studio") { StudioSection(list, ui, model) }
        }

        ui.error?.let { failure ->
            item(key = "error") {
                Text(failureText(failure), color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall)
            }
        }
        item(key = "end") { Spacer(Modifier.height(Spacing.xl)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SandboxCardView(card: SandboxCard, busy: Boolean, model: SandboxesModel, onTerminal: () -> Unit) {
    var removing by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth().testTag(A11y.Sandboxes.card(card.id))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(
                card.title ?: card.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sandboxes_unnamed),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (card.isStudio) {
                Text(
                    stringResource(R.string.sandboxes_studio_agent) + " · " +
                        if (card.ready) stringResource(R.string.sandboxes_studio_ready, card.name.orEmpty()) else stringResource(R.string.sandboxes_studio_preparing),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (card.ready) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(A11y.Sandboxes.state(card.id)),
                )
            } else {
                Text(
                    if (card.preparing) stringResource(R.string.sandboxes_preparing) else stateText(card.state),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (card.running && !card.preparing) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(A11y.Sandboxes.state(card.id)),
                )
                Text(
                    Sandboxes.cost(card) ?: stringResource(R.string.sandboxes_cost_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(A11y.Sandboxes.cost(card.id)),
                )
            }
            // The machine's own error is for the log (Ver log), never on the card (warnings pass 2).
            if (!card.error.isNullOrBlank()) Text(stringResource(R.string.sandboxes_machine_failed), style = MaterialTheme.typography.bodySmall, color = DecoColors.destructive)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (!card.isStudio) {
                    TextButton(onClick = { model.power(card) }, enabled = !busy, modifier = Modifier.testTag(A11y.Sandboxes.power(card.id))) {
                        Text(stringResource(if (card.running) R.string.sandboxes_pause else R.string.sandboxes_start))
                    }
                    if (!card.ready) {
                        TextButton(onClick = { model.setup(card) }, enabled = !busy, modifier = Modifier.testTag(A11y.Sandboxes.setup(card.id))) {
                            Text(stringResource(R.string.sandboxes_setup))
                        }
                    }
                    TextButton(onClick = { model.showLog(card.log.orEmpty()) }, modifier = Modifier.testTag(A11y.Sandboxes.log(card.id))) {
                        Text(stringResource(R.string.sandboxes_log))
                    }
                    TextButton(onClick = onTerminal, enabled = card.running && card.vmId.isNotEmpty(), modifier = Modifier.testTag(A11y.Sandboxes.terminal(card.id))) {
                        Text(stringResource(R.string.sandboxes_terminal))
                    }
                }
                TextButton(onClick = { removing = true }, enabled = !busy, modifier = Modifier.testTag(A11y.Sandboxes.remove(card.id))) {
                    Text(stringResource(R.string.sandboxes_remove), color = DecoColors.destructive)
                }
            }
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(if (card.isStudio) R.string.sandboxes_remove_studio_title else R.string.sandboxes_remove_title)) },
            text = { Text(stringResource(if (card.isStudio) R.string.sandboxes_remove_studio_body else R.string.sandboxes_remove_body)) },
            confirmButton = {
                TextButton(onClick = { removing = false; model.remove(card) }) {
                    Text(stringResource(R.string.sandboxes_remove), color = DecoColors.destructive)
                }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.agents_cancel)) } },
        )
    }
}

@Composable
private fun stateText(state: String?): String = when (Sandboxes.stateLabel(state)) {
    Sandboxes.StateLabel.Running -> stringResource(R.string.sandboxes_running)
    Sandboxes.StateLabel.Paused -> stringResource(R.string.sandboxes_paused)
    Sandboxes.StateLabel.Stopped -> stringResource(R.string.sandboxes_stopped)
    Sandboxes.StateLabel.Starting -> stringResource(R.string.sandboxes_starting)
    Sandboxes.StateLabel.Pausing -> stringResource(R.string.sandboxes_pausing)
    Sandboxes.StateLabel.Deleted -> stringResource(R.string.sandboxes_deleted)
    Sandboxes.StateLabel.Creating -> stringResource(R.string.sandboxes_creating)
    Sandboxes.StateLabel.Error -> stringResource(R.string.sandboxes_error)
    Sandboxes.StateLabel.Unknown -> stringResource(R.string.sandboxes_unknown)
    Sandboxes.StateLabel.Other -> state.orEmpty()
}

/** deco Studio: an organization, then its agent or a project's; "Criar agent do Studio". */
@Composable
private fun StudioSection(list: SandboxList, ui: SandboxesModel.State, model: SandboxesModel) {
    var org by rememberSaveable { mutableStateOf<String?>(null) }
    var project by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(org) { org?.let(model::loadProjects) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        HorizontalDivider()
        Text(stringResource(R.string.sandboxes_studio), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.sandboxes_studio_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { picking = true }, modifier = Modifier.testTag(A11y.Sandboxes.STUDIO_ORG)) {
                Text(
                    list.studioOrgs.firstOrNull { it.slug == org }?.let { it.name.ifBlank { it.slug } }
                        ?: stringResource(R.string.sandboxes_studio_org_pick),
                )
            }
            DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                list.studioOrgs.forEach { o ->
                    DropdownMenuItem(text = { Text(o.name.ifBlank { o.slug }) }, onClick = { org = o.slug; project = null; picking = false })
                }
            }
        }
        val chosen = org
        if (chosen != null) {
            val projects = ui.projects[chosen]
            Text(stringResource(R.string.sandboxes_studio_project), style = MaterialTheme.typography.labelLarge)
            ChoiceRow(stringResource(R.string.sandboxes_studio_org_agent), project == null, Modifier.testTag(A11y.Sandboxes.project("org"))) { project = null }
            when {
                chosen in ui.projectsFailed -> Text(stringResource(R.string.sandboxes_studio_failed), style = MaterialTheme.typography.bodySmall, color = DecoColors.destructive)
                projects == null -> Text(stringResource(R.string.sandboxes_studio_loading), style = MaterialTheme.typography.bodySmall)
                else -> projects.forEach { p ->
                    ChoiceRow(p.title.ifBlank { p.id }, project == p.id, Modifier.testTag(A11y.Sandboxes.project(p.id))) { project = p.id }
                }
            }
            Button(
                onClick = { model.createStudio(chosen, project) },
                enabled = SandboxesModel.STUDIO !in ui.busy,
                modifier = Modifier.testTag(A11y.Sandboxes.STUDIO_CREATE),
            ) { Text(stringResource(R.string.sandboxes_studio_create)) }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = Spacing.md))
    }
}

/** "Ver log": the machine's log, monospace and selectable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogSheet(log: String, onDismiss: () -> Unit) {
    DecoSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(bottom = Spacing.xxxl).testTag(A11y.Sandboxes.LOG_VIEW)) {
            Text(stringResource(R.string.sandboxes_log_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Spacing.md))
            SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    log.ifBlank { stringResource(R.string.sandboxes_logs_empty) },
                    fontFamily = cx.deco.android.designsystem.DecoFonts.mono,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
