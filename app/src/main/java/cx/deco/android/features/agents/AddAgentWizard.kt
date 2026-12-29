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
import cx.deco.android.designsystem.Card
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.OutlinedButton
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
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.unit.sp
import cx.deco.android.features.home.roomLink
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.features.welcome.rememberInAppPrompt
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

private enum class WizardStep { Pick, List, Sheet, Cloud, Arrived }

/**
 * agents.add-wizard: "Adicionar agent" as 1B (Pamela, deco.chat thread 0d4fa0f9; web AgentAddWizard.svelte), a bottom
 * sheet. One box: the first computer that can open an agent, its agent, the next free @name and Trazer, which adds it
 * at once (`POST /api/books/:id/room-agents`; no name step, the rename stays in the agent's row). "Usar o Codex" (the
 * computer's other agent) and "Outro computador" (the computers that are on, each with Trazer; the off ones folded).
 * No computer that can: "Continuar no computador" sends this room's link (the share sheet). "Outras formas": the
 * onboarding's prompt in a two-line box, and the cloud. Trazendo, then "Tentar de novo" or "@nome está chegando".
 */
@Composable
internal fun AddAgentWizard(agents: AgentsRoom, room: RoomPaneScope, model: AgentsModel, onDismiss: () -> Unit, gallery: String? = null) {
    val ui by model.state.collectAsStateWithLifecycle()
    val roomState by room.session.state.collectAsStateWithLifecycle()
    val cards = Agents.wizardCards(agents.machines)
    var step by rememberSaveable { mutableStateOf(WizardStep.Pick) }
    var machine by rememberSaveable { mutableStateOf<String?>(null) }
    var kind by rememberSaveable { mutableStateOf("claude") }
    var name by rememberSaveable { mutableStateOf("") }
    var bringing by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf<String?>(null) }
    var swap by rememberSaveable { mutableStateOf<String?>(null) }
    var showOff by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        model.clearError()
        // debug GalleryActivity `--es addAgent <state>`: open on a state without a server
        val first = cards.firstOrNull { it.state == Agents.CardState.Ready }?.machine?.id
        when (gallery) {
            "codex" -> swap = "codex"
            "list" -> step = WizardStep.List
            "listOff" -> { step = WizardStep.List; showOff = true }
            "sheet" -> step = WizardStep.Sheet
            "cloud" -> step = WizardStep.Cloud
            "bringing" -> bringing = first
            "failed" -> failed = first
            "arrived" -> { machine = first; name = "claude"; step = WizardStep.Arrived }
        }
    }
    // a refused Trazer: its button says Tentar de novo, the reason under the box
    LaunchedEffect(ui.error) {
        if (ui.error != null && bringing != null) {
            failed = bringing
            bringing = null
        }
    }
    val busy = AgentsModel.ADD in ui.busy
    val error = ui.error?.let { Agents.addError(it.status) }
    val bring: (String, String) -> Unit = { m, k ->
        if (!busy) {
            val free = Agents.freeName(k, Agents.takenNames(agents, roomState.me))
            machine = m
            kind = k
            name = free
            failed = null
            bringing = m
            model.clearError()
            model.addOnComputer(m, k, free) {
                bringing = null
                step = WizardStep.Arrived
            }
        }
    }

    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl).padding(bottom = Spacing.xl).testTag(A11y.Agents.WIZARD),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Top(back = step in setOf(WizardStep.List, WizardStep.Sheet, WizardStep.Cloud), onBack = { model.clearError(); step = WizardStep.Pick }, onClose = { close() })
            val taken = Agents.takenNames(agents, roomState.me)
            when (step) {
                WizardStep.Pick -> PickStep(
                    cards = cards,
                    taken = taken,
                    swap = swap,
                    bringing = bringing,
                    failed = failed,
                    error = error,
                    busy = busy,
                    link = roomLink(room.api.origin.toString(), room.roomId),
                    onBring = bring,
                    onSwap = { swap = it },
                    onOther = { model.clearError(); step = WizardStep.List },
                    onSheet = { step = WizardStep.Sheet },
                    onCloud = { step = WizardStep.Cloud },
                )
                WizardStep.List -> ListStep(cards, bringing, failed, error, busy, showOff, onToggleOff = { showOff = !showOff }, onBring = bring)
                WizardStep.Sheet -> SheetStep(room)
                WizardStep.Cloud -> {
                    Heading(stringResource(R.string.agents_place_cloud), stringResource(R.string.agents_1b_cloud_desc))
                    Note {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Text(stringResource(R.string.agents_1b_cloud_1), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.agents_1b_cloud_2), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Button(onClick = { close { room.openPane(SandboxesPane.id) } }, modifier = Modifier.testTag(A11y.Agents.way("sandbox"))) {
                            Text(stringResource(R.string.agents_1b_cloud_go))
                        }
                    }
                }
                WizardStep.Arrived -> {
                    val where = cards.firstOrNull { it.machine.id == machine }?.machine?.name.orEmpty()
                    var open by rememberSaveable { mutableStateOf(false) }
                    Heading(stringResource(R.string.agents_1b_arrived, name), stringResource(R.string.agents_1b_arrived_desc, name))
                    Box1B {
                        AgentHead(kind, "@$name", Agents.kindName(kind) + " · " + stringResource(R.string.agents_1b_on, Agents.machineLabel(where, stringResource(R.string.agents_computer))), Modifier.weight(1f))
                    }
                    LinkText(stringResource(R.string.agents_1b_where_runs), A11y.Agents.WIZARD_WHERE) { open = !open }
                    if (open) {
                        Text(
                            stringResource(R.string.agents_1b_where_body, Agents.machineLabel(where, stringResource(R.string.agents_computer))),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Button(onClick = { close() }, modifier = Modifier.testTag(A11y.Agents.CREATE)) { Text(stringResource(R.string.agents_wiz_close)) }
                    }
                }
            }
        }
    }
}

/** ‹ on the other ways and the list, ×. */
@Composable
private fun Top(back: Boolean, onBack: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = ControlSize.iconButton), verticalAlignment = Alignment.CenterVertically) {
        if (back) {
            IconButton(onClick = onBack, modifier = Modifier.size(ControlSize.iconButton).testTag(A11y.Agents.WIZARD_BACK)) {
                Icon(
                    painterResource(R.drawable.ic_files_chevron_left),
                    contentDescription = stringResource(R.string.agents_wiz_back),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

/** A muted note. */
@Composable
private fun Note(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.control), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(horizontal = Spacing.md + Spacing.xxs, vertical = Spacing.md)) { content() }
    }
}

/** The box of 1B (web `data-agent-wizard-hero`, `CARD`: the card with `shadow-edge`): the DS card, its content in a row. */
@Composable
private fun Box1B(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val row: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) { content() }
    }
    if (onClick != null) Card(onClick = onClick, modifier = modifier.fillMaxWidth()) { row() } else Card(modifier.fillMaxWidth()) { row() }
}

/** A tile (32) with its icon, the title over its one line. */
@Composable
private fun Head(icon: Int, title: String, line: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Box(
            Modifier.size(AvatarSize.list).clip(RoundedCornerShape(Radius.control)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(IconSize.md)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The agent's head: its logo tile, @name over its line (web AgentLogo, desktop `agents::logo`). */
@Composable
private fun AgentHead(kind: String, title: String, line: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        AgentLogo(kind)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** An agent's logo (32): its client's mark on its colour, as the desktop and the web draw it (✻ Claude, ◎ Codex). */
@Composable
private fun AgentLogo(kind: String) {
    val k = cx.deco.android.designsystem.AgentKind.of(kind)
    val dark = cx.deco.android.designsystem.decoDark()
    Box(
        Modifier.size(AvatarSize.list).clip(RoundedCornerShape(Radius.md)).background(cx.deco.android.designsystem.AgentColors.tile(k, dark)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (k == cx.deco.android.designsystem.AgentKind.CODEX) "◎" else "✻",
            color = cx.deco.android.designsystem.AgentColors.onTile(k, dark),
            fontWeight = FontWeight.Bold,
            // ◎ draws small in the fallback font: a size up, as wide as ✻.
            style = cx.deco.android.core.ui.glyph(if (k == cx.deco.android.designsystem.AgentKind.CODEX) 22.sp else 16.sp),
        )
    }
}

/** An underlined small link (web AgentAddWizard `LINK`). */
@Composable
private fun LinkText(text: String, tag: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clip(RoundedCornerShape(Radius.md)).clickable(onClick = onClick).padding(vertical = Spacing.xs).testTag(tag),
    )
}

/** A wait: a small spinner and its line. */
@Composable
private fun Waiting(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        CircularProgressIndicator(Modifier.size(IconSize.xs), strokeWidth = 1.5.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ErrorLine(error: Agents.AddError?) {
    Text(
        stringResource(
            when (error ?: Agents.AddError.Failed) {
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

@Composable
private fun PickStep(
    cards: List<Agents.WizardCard>,
    taken: Set<String>,
    swap: String?,
    bringing: String?,
    failed: String?,
    error: Agents.AddError?,
    busy: Boolean,
    link: String,
    onBring: (String, String) -> Unit,
    onSwap: (String) -> Unit,
    onOther: () -> Unit,
    onSheet: () -> Unit,
    onCloud: () -> Unit,
) {
    val context = LocalContext.current
    Heading(stringResource(R.string.agents_1b_bring_title), stringResource(R.string.agents_wiz_other_desc))
    val hero = cards.firstOrNull { it.state == Agents.CardState.Ready }
    if (hero != null) {
        val kinds = hero.agents.filter { it.ok }.map { it.kind }
        val k = swap?.takeIf { it in kinds } ?: kinds.first()
        val where = Agents.machineLabel(hero.machine.name, stringResource(R.string.agents_computer))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box1B(Modifier.testTag(A11y.Agents.WIZARD_HERO)) {
                AgentHead(k, "@" + Agents.freeName(k, taken), stringResource(R.string.agents_1b_line, Agents.kindName(k), stringResource(R.string.agents_1b_on, where)), Modifier.weight(1f))
                BringButton(hero.machine.id, k, bringing, failed, busy, onBring)
            }
            if (failed == hero.machine.id) {
                ErrorLine(error)
            } else if (bringing == hero.machine.id) {
                Text(stringResource(R.string.agents_1b_bringing_line, where), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                kinds.firstOrNull { it != k }?.let { other ->
                    LinkText(stringResource(R.string.agents_1b_use, Agents.kindName(other)), A11y.Agents.WIZARD_SWAP) { onSwap(other) }
                }
                if (cards.size > 1) LinkText(stringResource(R.string.agents_1b_other_computer), A11y.Agents.WIZARD_OTHER, onOther)
            }
        }
    } else {
        // a phone with no computer that can open an agent: send yourself the room's link
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box1B(Modifier.testTag(A11y.Agents.WIZARD_HERO)) {
                Head(R.drawable.ic_agents_laptop, stringResource(R.string.agents_1b_phone_box), stringResource(R.string.agents_1b_phone_sub), Modifier.weight(1f))
                Button(onClick = { share(context, link) }, modifier = Modifier.testTag(A11y.Agents.WIZARD_SEND)) { Text(stringResource(R.string.agents_1b_send)) }
            }
            if (cards.any { it.state == Agents.CardState.Offline }) Waiting(stringResource(R.string.agents_1b_phone_wait))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(stringResource(R.string.agents_1b_other_ways), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PathCard(R.drawable.ic_chat_copy, stringResource(R.string.agents_1b_path_prompt), stringResource(R.string.agents_1b_path_prompt_sub), A11y.Agents.way("computer"), onSheet)
        PathCard(R.drawable.ic_room_cloud, stringResource(R.string.agents_place_cloud), stringResource(R.string.agents_1b_path_cloud_sub), A11y.Agents.MORE, onCloud)
    }
}

/** Trazer · Trazendo · Tentar de novo, in the box and in each row of the list. */
@Composable
private fun BringButton(machine: String, kind: String, bringing: String?, failed: String?, busy: Boolean, onBring: (String, String) -> Unit, small: Boolean = false) {
    val label = when (machine) {
        bringing -> R.string.agents_1b_bringing
        failed -> R.string.agents_1b_retry
        else -> R.string.agents_1b_bring
    }
    val enabled = bringing == null && !busy
    val tag = A11y.Agents.pick(machine, kind)
    if (small) {
        OutlinedButton(onClick = { onBring(machine, kind) }, enabled = enabled, modifier = Modifier.testTag(tag)) { Text(stringResource(label), maxLines = 1) }
    } else {
        Button(onClick = { onBring(machine, kind) }, enabled = enabled, modifier = Modifier.testTag(tag)) {
            if (bringing == machine) {
                CircularProgressIndicator(Modifier.size(IconSize.xs), strokeWidth = 1.5.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(Spacing.sm))
            }
            Text(stringResource(label), maxLines = 1)
        }
    }
}

/** One of "Outras formas": its head and ›; a tap opens it. */
@Composable
private fun PathCard(icon: Int, title: String, line: String, tag: String, onClick: () -> Unit) {
    Box1B(Modifier.testTag(tag), onClick = onClick) {
        Head(icon, title, line, Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_files_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.sm))
    }
}

@Composable
private fun ListStep(
    cards: List<Agents.WizardCard>,
    bringing: String?,
    failed: String?,
    error: Agents.AddError?,
    busy: Boolean,
    showOff: Boolean,
    onToggleOff: () -> Unit,
    onBring: (String, String) -> Unit,
) {
    Heading(stringResource(R.string.agents_1b_list_title), stringResource(R.string.agents_1b_list_desc))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        cards.filter { it.state != Agents.CardState.Offline }.forEach { card ->
            MachineRow(card) {
                val k = card.agents.firstOrNull { it.ok }?.kind
                if (k != null) {
                    BringButton(card.machine.id, k, bringing, failed, busy, onBring, small = true)
                } else {
                    Text(stringResource(R.string.agents_1b_no_agent_meta), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (failed != null) ErrorLine(error)
        val off = cards.filter { it.state == Agents.CardState.Offline }
        if (off.isNotEmpty()) {
            Row(
                Modifier.clip(RoundedCornerShape(Radius.md)).clickable(onClick = onToggleOff).padding(vertical = Spacing.sm).testTag(A11y.Agents.WIZARD_OFF),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Icon(
                    painterResource(if (showOff) R.drawable.ic_room_chevron_down else R.drawable.ic_files_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(IconSize.xs),
                )
                Text(pluralStringResource(R.plurals.agents_1b_off_count, off.size, off.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (showOff) {
                off.forEach { card ->
                    MachineRow(card) {
                        val seen = card.machine.seenAt?.let { stringResource(R.string.agents_row_seen, RelativeTime.relative(it)) } ?: stringResource(R.string.agents_computer_offline)
                        Text(seen, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A computer (web `machineRow`): muted, laptop with its dot, its name, and on the right its action or why not. */
@Composable
private fun MachineRow(card: Agents.WizardCard, end: @Composable () -> Unit) {
    val m = card.machine
    val off = card.state == Agents.CardState.Offline
    Row(
        Modifier.fillMaxWidth().heightIn(min = ControlSize.button + Spacing.sm).clip(RoundedCornerShape(Radius.control))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = Spacing.md + Spacing.xxs, vertical = Spacing.xs)
            .testTag(A11y.Agents.wizardMachine(m.id)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box {
            Icon(painterResource(R.drawable.ic_agents_laptop), contentDescription = null, modifier = Modifier.size(IconSize.sm).alpha(if (off) 0.55f else 1f))
            Box(
                Modifier.align(Alignment.BottomEnd).offset(BadgeSize.ring, BadgeSize.ring).size(BadgeSize.dot).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(BadgeSize.ring).clip(CircleShape)
                    .background(if (m.online) ONLINE else MaterialTheme.colorScheme.onSurfaceVariant),
            )
        }
        Text(
            Agents.machineLabel(m.name, stringResource(R.string.agents_computer)),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).alpha(if (off) 0.55f else 1f),
        )
        end()
    }
}

/** "Em outro computador": the onboarding's prompt in a two-line box, three steps, the wait. */
@Composable
private fun SheetStep(room: RoomPaneScope) {
    val prompt = rememberInAppPrompt(room.api.origin.toString(), room.roomId)
    Heading(stringResource(R.string.agents_1b_sheet_title), stringResource(R.string.agents_1b_sheet_desc))
    PromptBox(prompt, stringResource(R.string.agents_wiz_copy_prompt))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        listOf(R.string.agents_1b_sheet_1, R.string.agents_1b_sheet_2, R.string.agents_1b_sheet_3).forEachIndexed { i, s ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text("${i + 1}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(Spacing.md))
                Text(stringResource(s), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Waiting(stringResource(R.string.agents_1b_waiting))
}

/**
 * The prompt in a box two lines high that scrolls, with Copiar prompt over its corner; a tap on the box copies too
 * (web PromptLine `box`, Pamela, thread 0d4fa0f9 msg 10589).
 */
@Composable
private fun PromptBox(value: String, action: String) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    val copiedLabel = stringResource(R.string.agents_copied)
    val doCopy = { copy(context, value); copied = true }
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = doCopy).padding(start = Spacing.md + Spacing.xxs, end = 132.dp, top = Spacing.sm, bottom = Spacing.sm),
        ) {
            Text(
                value,
                fontFamily = cx.deco.android.designsystem.DecoFonts.mono,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                modifier = Modifier.height(40.dp).verticalScroll(rememberScrollState()).testTag(A11y.Agents.PROMPT_LINE),
            )
        }
        Button(
            onClick = doCopy,
            modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xs).semantics { contentDescription = if (copied) copiedLabel else action },
        ) { Text(if (copied) copiedLabel else action, maxLines = 1) }
    }
}

/** The share sheet with this room's link. */
private fun share(context: android.content.Context, link: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link)
    context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}
