package cx.deco.android.features.agents

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.glyph
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.DecoButton
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoFonts
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.IconButton
import cx.deco.android.designsystem.decoDark
import cx.deco.android.features.room.RoomPaneScope

private enum class AddWay { Bring, Prompt }

/**
 * agents.add-dialog: "Adicionar agent" (Gimenes, deco.chat thread 0d4fa0f9; web AgentAddWizard.svelte, decocms/chat#1780),
 * a bottom sheet with two ways and one text button at its foot that goes from one to the other.
 * - Bring, when one of your computers can open an agent: every computer with each agent it can run. One tap adds it with
 *   the next free name and closes the sheet; it shows in "Seus agents" as it opens. The computers that are off are one
 *   muted line (folded when there are more).
 * - Prompt, when none can: the short prompt for this room, a film of what to do with it ([AgentTutorial]) and the share
 *   sheet. When an agent of yours arrives, the sheet closes on it.
 */
@Composable
internal fun AddAgentWizard(agents: AgentsRoom, room: RoomPaneScope, model: AgentsModel, onDismiss: () -> Unit, gallery: AddAgentGalleryState? = null) {
    val live by model.state.collectAsStateWithLifecycle()
    val ui = gallery?.ui ?: live
    val roomState by room.session.state.collectAsStateWithLifecycle()
    val cards = Agents.wizardCards(agents.machines)
    val origin = room.api.origin.toString()
    val prompt = Agents.connectPrompt(origin, room.roomId)
    val context = LocalContext.current
    var way by rememberSaveable {
        mutableStateOf(if (gallery?.prompt ?: cards.none { it.state == Agents.CardState.Ready }) AddWay.Prompt else AddWay.Bring)
    }
    var showOff by rememberSaveable { mutableStateOf(gallery?.showOff == true) }
    var sent by rememberSaveable { mutableStateOf(gallery?.sent == true) }
    val known = rememberSaveable { ArrayList(Agents.mineIds(agents)) }
    // Once per opening, not per rotation: an add that ended meanwhile still closes the sheet.
    var opened by rememberSaveable { mutableStateOf(false) }

    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        LaunchedEffect(Unit) {
            if (!opened) model.clearAdd()
            opened = true
        }
        LaunchedEffect(ui.added, opened) { if (opened && model.state.value.added != null) close { model.clearAdd() } }
        val arrived = way == AddWay.Prompt && Agents.mineIds(agents).any { it !in known }
        LaunchedEffect(arrived) { if (arrived) close() }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(bottom = Spacing.lg).testTag(A11y.Agents.WIZARD),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Heading(
                stringResource(R.string.agents_add),
                stringResource(if (way == AddWay.Bring) R.string.agents_add_pick else R.string.agents_add_prompt),
                onClose = { close() },
            )
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                when (way) {
                    AddWay.Bring -> Computers(cards, ui, showOff, onToggleOff = { showOff = !showOff }, download = "${origin.trimEnd('/')}/download") { machine, kind ->
                        model.addOnComputer(machine, kind, Agents.takenNames(agents, roomState.me))
                    }
                    AddWay.Prompt -> {
                        AgentTutorial(prompt)
                        PromptBox(prompt) {
                            share(context, prompt)
                            sent = true
                        }
                    }
                }
            }
            Foot(way, enabled = ui.adding == null, waiting = way == AddWay.Prompt && sent) {
                model.clearAdd()
                way = if (way == AddWay.Bring) AddWay.Prompt else AddWay.Bring
            }
        }
    }
}

/** A picture for GalleryActivity, without a server: the model's [ui] and what the sheet would remember. */
internal data class AddAgentGalleryState(
    val ui: AgentsModel.State = AgentsModel.State(),
    val prompt: Boolean = false,
    val showOff: Boolean = false,
    val sent: Boolean = false,
)

@Composable
private fun Heading(title: String, description: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
private fun Computers(
    cards: List<Agents.WizardCard>,
    ui: AgentsModel.State,
    showOff: Boolean,
    onToggleOff: () -> Unit,
    download: String,
    onBring: (String, String) -> Unit,
) {
    val (off, on) = cards.partition { it.state == Agents.CardState.Offline }
    on.forEach { ComputerCard(it, ui, onBring) }
    if (cards.isEmpty()) NoComputer(download)
    if (off.size > 1) {
        Row(
            Modifier.heightIn(min = TOUCH).clip(RoundedCornerShape(Radius.md)).clickable(role = Role.Button, onClick = onToggleOff)
                .semantics { if (showOff) collapse { onToggleOff(); true } else expand { onToggleOff(); true } }
                .padding(horizontal = Spacing.xs).testTag(A11y.Agents.WIZARD_OFF),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Icon(
                painterResource(if (showOff) R.drawable.ic_room_chevron_down else R.drawable.ic_files_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(IconSize.sm),
            )
            Text(
                pluralStringResource(R.plurals.agents_add_off_count, off.size, off.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (showOff || off.size == 1) off.forEach { ComputerCard(it, ui, onBring) }
}

/** The muted box a computer, or having none, is in. */
@Composable
private fun MutedBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(Radius.cardShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) { content() }
}

/** A computer: its name, and each agent it can run as a button that brings it. Off, or with no agent: one line. */
@Composable
private fun ComputerCard(card: Agents.WizardCard, ui: AgentsModel.State, onBring: (String, String) -> Unit) {
    val m = card.machine
    val off = card.state == Agents.CardState.Offline
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    MutedBox(Modifier.testTag(A11y.Agents.wizardMachine(m.id))) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            val ink = if (off) muted else MaterialTheme.colorScheme.onSurface
            Icon(painterResource(R.drawable.ic_agents_laptop), contentDescription = null, tint = ink, modifier = Modifier.size(IconSize.sm))
            Text(
                Agents.machineLabel(m.name, stringResource(R.string.agents_computer)),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (off) {
                Text(
                    m.seenAt?.let { stringResource(R.string.agents_row_seen, RelativeTime.relative(it)) } ?: stringResource(R.string.agents_computer_offline),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    maxLines = 1,
                )
            }
        }
        when (card.state) {
            Agents.CardState.Ready -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val kinds = card.agents.filter { it.ok }.map { it.kind }
                kinds.forEach { kind ->
                    BringButton(kind, spins = ui.adding == AgentsModel.Adding(m.id, kind), enabled = ui.adding == null, Modifier.weight(1f).testTag(A11y.Agents.pick(m.id, kind))) {
                        onBring(m.id, kind)
                    }
                }
                // Two columns, as the web: one agent takes half.
                if (kinds.size == 1) Spacer(Modifier.weight(1f))
            }
            Agents.CardState.Empty -> Text(stringResource(R.string.agents_add_no_ai), style = MaterialTheme.typography.bodySmall, color = muted)
            Agents.CardState.Offline -> Unit
        }
        ui.addFailed?.takeIf { it.machine == m.id }?.let { ErrorLine(it.error) }
    }
}

@Composable
private fun BringButton(kind: String, spins: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    DecoButton.Base(
        onClick = onClick,
        variant = DecoButton.Variant.Outline,
        modifier = modifier,
        enabled = enabled,
        size = DecoButton.Size.Lg,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.md),
    ) {
        AgentLogo(kind)
        Text(Agents.kindName(kind), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (spins) CircularProgressIndicator(Modifier.size(IconSize.xs), strokeWidth = 1.5.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** An agent's logo (24): its client's mark on its colour, as the desktop and the web draw it (✻ Claude, ◎ Codex). */
@Composable
private fun AgentLogo(kind: String) {
    val k = AgentKind.of(kind)
    val dark = decoDark()
    Box(
        Modifier.size(AvatarSize.sm).clip(RoundedCornerShape(Radius.sm)).background(AgentColors.tile(k, dark)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (k == AgentKind.CODEX) "◎" else "✻",
            color = AgentColors.onTile(k, dark),
            fontWeight = FontWeight.Bold,
            // ◎ draws small in the fallback font: a size up, as wide as ✻.
            style = glyph(if (k == AgentKind.CODEX) 17.sp else 12.sp),
        )
    }
}

@Composable
private fun NoComputer(download: String) {
    val uri = LocalUriHandler.current
    MutedBox {
        Column {
            Text(stringResource(R.string.agents_add_no_computer), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.agents_add_no_computer_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinkText(stringResource(R.string.agents_add_download), A11y.Agents.WIZARD_DOWNLOAD) { runCatching { uri.openUri(download) } }
        }
    }
}

@Composable
private fun ErrorLine(error: Agents.AddError) {
    Text(
        stringResource(
            when (error) {
                Agents.AddError.Taken -> R.string.agents_name_taken
                Agents.AddError.BadName -> R.string.agents_name_bad
                Agents.AddError.Failed -> R.string.agents_add_failed
            },
        ),
        color = DecoColors.destructiveText,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag(A11y.Agents.ERROR),
    )
}

/** An underlined small link (web AgentAddWizard `LINK`), with a whole touch target. */
@Composable
private fun LinkText(text: String, tag: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = TOUCH).clip(RoundedCornerShape(Radius.md)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The other way, and the wait once the prompt was sent. */
@Composable
private fun Foot(way: AddWay, enabled: Boolean, waiting: Boolean, onSwitch: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        LinkText(
            stringResource(if (way == AddWay.Bring) R.string.agents_add_use_prompt else R.string.agents_add_use_computers),
            A11y.Agents.way(if (way == AddWay.Bring) "prompt" else "bring"),
            enabled = enabled,
            onClick = onSwitch,
        )
        Spacer(Modifier.weight(1f))
        if (waiting) {
            Row(
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                CircularProgressIndicator(Modifier.size(IconSize.xs), strokeWidth = 1.5.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.agents_add_waiting), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The prompt, up to four lines and then it scrolls, and "Mandar pro meu computador" under it; a tap on the box sends too. */
@Composable
private fun PromptBox(prompt: String, onSend: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(
            prompt,
            fontFamily = DecoFonts.mono,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 22.sp),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(role = Role.Button, onClick = onSend).testTag(A11y.Agents.PROMPT_LINE)
                .heightIn(max = 104.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        )
        Button(onClick = onSend, modifier = Modifier.fillMaxWidth().testTag(A11y.Agents.WIZARD_SEND)) {
            Icon(painterResource(R.drawable.ic_files_share), contentDescription = null, modifier = Modifier.size(IconSize.xs))
            Text(stringResource(R.string.agents_add_send), maxLines = 1)
        }
    }
}

/** The share sheet with the prompt. */
private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private val TOUCH = 48.dp
