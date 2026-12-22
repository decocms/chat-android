package cx.deco.android.features.agents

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.FilledTonalButton
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.SheetScope
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.coroutines.delay

private enum class WizardStep { Pick, Name, Other }

/**
 * agents.add-wizard: "Adicionar agent" in two steps, as a bottom sheet (the web's phone drawer).
 * 1. One card per computer of yours with the agents installed on it; a tap on one picks the agent
 *    and the computer. Offline and agent-less computers are disabled, at the end. "Outras formas
 *    de conectar" opens the other ways (another computer, a session, the cloud) in the same sheet.
 * 2. The name, filled with your next free one; Adicionar adds it on in this room
 *    (`POST /api/books/:id/room-agents`). Web: AgentAddWizard.svelte; iOS: `AddAgentSheet`.
 */
@Composable
internal fun AddAgentWizard(agents: AgentsRoom, room: RoomPaneScope, model: AgentsModel, onDismiss: () -> Unit) {
    val ui by model.state.collectAsStateWithLifecycle()
    val roomState by room.session.state.collectAsStateWithLifecycle()
    val cards = Agents.wizardCards(agents.machines)
    var step by rememberSaveable { mutableStateOf(WizardStep.Pick) }
    var machine by rememberSaveable { mutableStateOf<String?>(null) }
    var kind by rememberSaveable { mutableStateOf("claude") }
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    LaunchedEffect(Unit) { model.clearError() }

    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl).padding(bottom = Spacing.xl).testTag(A11y.Agents.WIZARD),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        ) {
            Top(step, onBack = { model.clearError(); step = WizardStep.Pick }, onClose = { close() })
            when (step) {
                WizardStep.Pick -> PickStep(
                    cards,
                    onPick = { m, k ->
                        val free = Agents.freeName(k, Agents.takenNames(agents, roomState.me))
                        machine = m
                        kind = k
                        name = TextFieldValue(free, selection = TextRange(0, free.length))
                        model.clearError()
                        step = WizardStep.Name
                    },
                    onOther = { step = WizardStep.Other },
                    onCancel = { close() },
                )
                WizardStep.Name -> {
                    val card = cards.firstOrNull { it.machine.id == machine }
                    NameStep(
                        card = card,
                        kind = kind,
                        name = name,
                        onName = { name = it.copy(text = it.text.lowercase().replace(' ', '-')) },
                        busy = AgentsModel.ADD in ui.busy,
                        error = ui.error?.let { Agents.addError(it.status) },
                        onBack = { model.clearError(); step = WizardStep.Pick },
                        onAdd = {
                            val m = machine
                            if (m != null && name.text.isNotBlank()) model.addOnComputer(m, kind, name.text) { close() }
                        },
                    )
                }
                WizardStep.Other -> OtherStep(agents, room, model)
            }
        }
    }
}

/** ‹ (not on step 1), the two-step bar with "Passo n de 2" (not on the other ways), ×. */
@Composable
private fun Top(step: WizardStep, onBack: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = ControlSize.iconButton), verticalAlignment = Alignment.CenterVertically) {
        if (step != WizardStep.Pick) {
            IconButton(onClick = onBack, modifier = Modifier.size(ControlSize.iconButton).testTag(A11y.Agents.WIZARD_BACK)) {
                Icon(
                    painterResource(R.drawable.ic_files_chevron_left),
                    contentDescription = stringResource(R.string.agents_wiz_back),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (step != WizardStep.Other) {
            val n = if (step == WizardStep.Pick) 1 else 2
            Row(
                Modifier.testTag(A11y.Agents.WIZARD_STEP),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                for (i in 1..2) {
                    Box(
                        Modifier.width(22.dp).height(4.dp).clip(CircleShape).background(
                            if (i <= n) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                        ),
                    )
                }
                Text(
                    stringResource(R.string.agents_wiz_step, n),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = Spacing.xs),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onClose, modifier = Modifier.testTag(A11y.Agents.WIZARD_CLOSE)) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.agents_wiz_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Heading(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A muted note inside a card. */
@Composable
private fun Note(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.control), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(horizontal = Spacing.md + Spacing.xxs, vertical = Spacing.md)) { content() }
    }
}

@Composable
private fun PickStep(
    cards: List<Agents.WizardCard>,
    onPick: (machine: String, kind: String) -> Unit,
    onOther: () -> Unit,
    onCancel: () -> Unit,
) {
    Heading(stringResource(R.string.agents_add), stringResource(R.string.agents_wiz_pick_desc))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md + Spacing.xxs)) {
        if (cards.isEmpty()) {
            Note {
                Text(stringResource(R.string.agents_wiz_no_machine), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        cards.forEach { card -> MachineCard(card, onPick) }
    }
    // "+ Outras formas de conectar ›", the dashed card.
    val dash = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.surface))
            .drawBehind {
                drawRoundRect(
                    color = dash,
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                    cornerRadius = CornerRadius(Radius.surface.toPx()),
                )
            }
            .clickable(onClick = onOther)
            .padding(horizontal = Spacing.lg + Spacing.xxs, vertical = Spacing.lg)
            .testTag(A11y.Agents.MORE),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.sm))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.agents_wiz_other), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.agents_wiz_other_sub),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(painterResource(R.drawable.ic_files_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.sm))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.agents_cancel)) }
    }
}

/** A computer: laptop with its online dot, its name, online / visto há…, then its agents or why it can't be used. */
@Composable
private fun MachineCard(card: Agents.WizardCard, onPick: (machine: String, kind: String) -> Unit) {
    val off = card.state != Agents.CardState.Ready
    val m = card.machine
    val shape = RoundedCornerShape(Radius.surface)
    val outline = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (off) Modifier.border(1.dp, outline, shape) else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh))
            .padding(Spacing.sm)
            .semantics { if (off) disabled() }
            .testTag(A11y.Agents.wizardMachine(m.id)),
        verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.md, top = Spacing.xs, bottom = Spacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md + Spacing.xxs),
        ) {
            Box {
                Box(
                    // A computer's tile: as big as the ways' tiles in "Outras formas" (AvatarSize.list), not 28.
                    Modifier.size(AvatarSize.list).alpha(if (off) 0.55f else 1f).clip(RoundedCornerShape(Radius.control)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(R.drawable.ic_agents_laptop), contentDescription = null, modifier = Modifier.size(IconSize.md)) }
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(BadgeSize.ring, BadgeSize.ring).size(BadgeSize.dot).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(BadgeSize.ring).clip(CircleShape)
                        .background(if (m.online) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant),
                )
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(
                    Agents.machineLabel(m.name, stringResource(R.string.agents_computer)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alpha(if (off) 0.55f else 1f),
                )
                val seen = when {
                    m.online -> stringResource(R.string.agents_wiz_online)
                    m.seenAt != null -> stringResource(R.string.agents_row_seen, RelativeTime.relative(m.seenAt!!))
                    else -> null
                }
                if (seen != null) Text(seen, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (card.state == Agents.CardState.Offline) {
                Text(
                    stringResource(R.string.agents_computer_offline),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = Spacing.md, vertical = Spacing.xxs),
                )
            }
        }
        when (card.state) {
            Agents.CardState.Offline -> {
                val had = card.agents.filter { it.version != null }
                val list = if (had.isNotEmpty() && !card.oldApp) {
                    had.joinToString(" · ") { Agents.kindName(it.kind) + if (it.version.isNullOrEmpty()) "" else " v${it.version}" } + ". "
                } else {
                    ""
                }
                Note(Modifier.padding(horizontal = Spacing.md).padding(bottom = Spacing.xs)) {
                    Text(list + stringResource(R.string.agents_wiz_offline_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Agents.CardState.Empty -> Note(Modifier.padding(horizontal = Spacing.md).padding(bottom = Spacing.xs)) {
                Text(stringResource(R.string.agents_wiz_empty), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.agents_wiz_empty_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Agents.CardState.Ready -> {
                card.agents.forEach { agent -> AgentChoice(m.id, agent, onPick) }
                if (card.oldApp) {
                    Text(
                        stringResource(R.string.agents_wiz_old_app),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Spacing.md).padding(bottom = Spacing.xs),
                    )
                }
            }
        }
    }
}

/** ✻ Claude Code · v2.1.334 ›, or dimmed with "não instalado". */
@Composable
private fun AgentChoice(machine: String, agent: Agents.WizardAgent, onPick: (machine: String, kind: String) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = ControlSize.button).clip(RoundedCornerShape(Radius.md))
            .clickable(enabled = agent.ok) { onPick(machine, agent.kind) }
            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
            .testTag(A11y.Agents.pick(machine, agent.kind)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md + Spacing.xxs),
    ) {
        Icon(
            painterResource(R.drawable.ic_room_sparkles),
            contentDescription = null,
            tint = if (agent.ok) MaterialTheme.colorScheme.onSurface else muted.copy(alpha = 0.55f),
            modifier = Modifier.size(IconSize.sm),
        )
        Text(
            Agents.kindName(agent.kind),
            style = MaterialTheme.typography.bodyMedium,
            color = if (agent.ok) MaterialTheme.colorScheme.onSurface else muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val version = when {
            agent.version == null -> stringResource(R.string.agents_wiz_missing)
            agent.version.isNotEmpty() -> "v${agent.version}"
            else -> ""
        }
        if (version.isNotEmpty()) Text(version, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1)
        Icon(
            painterResource(R.drawable.ic_files_chevron_right),
            contentDescription = null,
            tint = muted,
            modifier = Modifier.size(IconSize.sm).alpha(if (agent.ok) 1f else 0f),
        )
    }
}

@Composable
private fun NameStep(
    card: Agents.WizardCard?,
    kind: String,
    name: TextFieldValue,
    onName: (TextFieldValue) -> Unit,
    busy: Boolean,
    error: Agents.AddError?,
    onBack: () -> Unit,
    onAdd: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    // Step 2 starts in the name, the suggestion selected to type over it.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Heading(stringResource(R.string.agents_wiz_name_title), stringResource(R.string.agents_wiz_name_desc))
    // What was picked: ✻ Claude Code v2.1 · 💻 MacBook.
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.control), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier.padding(horizontal = Spacing.md + Spacing.xxs, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            val version = card?.agents?.firstOrNull { it.kind == kind }?.version.orEmpty()
            Icon(painterResource(R.drawable.ic_room_sparkles), contentDescription = null, modifier = Modifier.size(IconSize.sm))
            Text(Agents.kindName(kind), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (version.isNotEmpty()) Text("v$version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text("·", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(painterResource(R.drawable.ic_agents_laptop), contentDescription = null, modifier = Modifier.size(IconSize.sm))
            Text(
                Agents.machineLabel(card?.machine?.name.orEmpty(), stringResource(R.string.agents_computer)),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    OutlinedTextField(
        value = name,
        onValueChange = onName,
        label = { Text(stringResource(R.string.agents_wiz_name)) },
        prefix = { Text("@", color = MaterialTheme.colorScheme.onSurfaceVariant) },
        singleLine = true,
        isError = error != null,
        supportingText = { Text(stringResource(R.string.agents_name_bad)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (!busy && name.text.isNotBlank()) onAdd() }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(A11y.Agents.NAME),
    )
    if (error != null) {
        Text(
            stringResource(
                when (error) {
                    Agents.AddError.Taken -> R.string.agents_name_taken
                    Agents.AddError.BadName -> R.string.agents_name_bad
                    Agents.AddError.Failed -> R.string.agents_add_failed
                },
            ),
            color = DecoColors.destructive,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag(A11y.Agents.ERROR),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.agents_wiz_back)) }
        Button(onClick = onAdd, enabled = !busy && name.text.isNotBlank(), modifier = Modifier.testTag(A11y.Agents.CREATE)) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(IconSize.sm), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(Spacing.md))
            }
            Text(stringResource(R.string.agents_wiz_add))
        }
    }
}

/** Outras formas de conectar: another computer (the app's setup), a session already open (the prompt), the cloud. */
@Composable
private fun SheetScope.OtherStep(agents: AgentsRoom, room: RoomPaneScope, model: AgentsModel) {
    val origin = room.api.origin.toString().trimEnd('/')
    val install = "curl -fsSL $origin/setup.sh | sh"
    val prompt = Agents.prompt(origin, room.roomId)
    val ui by model.state.collectAsStateWithLifecycle()
    Heading(stringResource(R.string.agents_wiz_other), stringResource(R.string.agents_wiz_other_desc))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md + Spacing.xxs)) {
        Way("computer", R.drawable.ic_agents_laptop, stringResource(R.string.agents_computer), stringResource(R.string.agents_wiz_computer_sub), stringResource(R.string.agents_wiz_computer_body)) {
            if (agents.claudeOn) {
                Command(install, stringResource(R.string.agents_wiz_copy_setup))
            } else {
                FilledTonalButton(onClick = { model.setClaude(true) }, enabled = AgentsModel.TOGGLE !in ui.busy) {
                    Text(stringResource(R.string.agents_wiz_turn_on))
                }
            }
        }
        Way("once", R.drawable.ic_chat_copy, stringResource(R.string.agents_place_session), stringResource(R.string.agents_wiz_session_sub), stringResource(R.string.agents_wiz_session_body)) {
            Command(prompt, stringResource(R.string.agents_wiz_copy_prompt))
        }
        Way("sandbox", R.drawable.ic_room_cloud, stringResource(R.string.agents_place_cloud), stringResource(R.string.agents_wiz_cloud_sub), stringResource(R.string.agents_wiz_cloud_body)) {
            FilledTonalButton(onClick = { close { room.openPane(SandboxesPane.id) } }) { Text(stringResource(R.string.agents_wiz_set_up)) }
        }
    }
}

@Composable
private fun Way(key: String, icon: Int, title: String, hint: String, body: String, action: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().testTag(A11y.Agents.way(key)),
        shape = RoundedCornerShape(Radius.surface),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(Spacing.lg + Spacing.xxs), horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Box(
                Modifier.size(AvatarSize.list).clip(RoundedCornerShape(Radius.control)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(IconSize.md)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                action()
            }
        }
    }
}

/** A line to copy, with its button ("Copiado" for a moment). */
@Composable
private fun Command(value: String, action: String) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    val copiedLabel = stringResource(R.string.agents_copied)
    Row(
        Modifier.fillMaxWidth().padding(top = Spacing.sm).clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = Spacing.md + Spacing.xxs, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(value, fontFamily = cx.deco.android.designsystem.DecoFonts.mono, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        FilledTonalButton(
            onClick = { copy(context, value); copied = true },
            modifier = Modifier.semantics { contentDescription = if (copied) copiedLabel else action },
        ) { Text(if (copied) copiedLabel else action, maxLines = 1) }
    }
}
