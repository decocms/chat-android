package cx.deco.android.features.chat

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoSheet
import java.net.URI
import java.time.ZoneId

/**
 * chat.system-lines, the row (decocms/chat `web/features/chat/SystemLine.svelte`; iOS `SystemLineRow`): a run of
 * system lines as one small centred line with a summary, the time span and the faces of the agents it woke. A tap
 * (or Enter on the focused row) opens a sheet with each line, its time, a deploy's link, for a reminder who ran it and how it ended, for an
 * answered question the answer and your Claude's face, then "Visto por". A single presence line that woke nobody
 * stays plain text.
 */
@Composable
fun SystemLineRow(state: RoomState, lines: List<Message>, footer: Footers.Footer?, now: Long, above: Dp = 0.dp) {
    val zone = remember { ZoneId.systemDefault() }
    val first = lines.first()
    val summary = remember(lines) { SystemLines.summary(lines) }
    val kinds = summary.kinds.map { it.first }.toSet()
    val faces = remember(footer) { footer?.let(Footers::faces).orEmpty() }
    val span = SystemLines.span(lines, zone)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall
    val plain = lines.size == 1 && SystemLines.Kind.Reminder !in kinds && SystemLines.Kind.Deploy !in kinds &&
        SystemLines.Kind.Ask !in kinds && faces.isEmpty()
    val outer = Modifier.fillMaxWidth()
        .padding(start = RoomLayout.messageInset, end = RoomLayout.messageInset, top = (6.dp - above).coerceAtLeast(0.dp), bottom = 6.dp)
        .testTag(A11y.Chat.message(first.id))
    if (plain) {
        Text("${first.text} $span", outer, style = style, color = muted, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        return
    }
    var open by rememberSaveable(first.id) { mutableStateOf(false) }
    val people = when (summary.people.size) {
        0 -> ""
        1 -> summary.people[0]
        2 -> stringResource(R.string.chat_system_two, summary.people[0], summary.people[1])
        3 -> stringResource(R.string.chat_system_three, summary.people[0], summary.people[1], summary.people[2])
        else -> stringResource(R.string.chat_system_more, summary.people[0], summary.people[1], summary.people.size - 2)
    }
    val labels = SystemLines.Kind.entries.associateWith { kindLabel(it) }
    val ask = askText(state, now)
    val text = buildAnnotatedString {
        if (summary.same) {
            append(lineText(first, ask))
            if (lines.size > 1) withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(" ×${lines.size}") }
        } else {
            append(people)
            summary.kinds.forEachIndexed { i, (kind, n) ->
                if (i > 0 || people.isNotEmpty()) append(" · ")
                append(labels.getValue(kind))
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(" ×$n") }
            }
        }
    }
    // A tap, a click or Enter on the focused row opens the sheet (web SystemLine.svelte `toggle`; Compose's clickable
    // takes Enter, NumPadEnter and D-pad centre on a focused node). A mouse over it, or the open sheet, lights it like
    // the web's `pointer-fine:hover:bg-accent/55` / `aria-expanded:bg-accent/55`; the sheet itself stays a tap away.
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val lit = hovered || open
    val tint = if (lit) MaterialTheme.colorScheme.onSurface else muted
    Box(outer, contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(RoundedCornerShape(6.dp))
                .background(if (lit) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                .hoverable(source)
                .clickable(interactionSource = source, indication = LocalIndication.current, role = Role.Button) { open = true }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KindIcons(kinds)
            Text(text, Modifier.weight(1f, fill = false), style = style, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(span, style = style, color = tint, maxLines = 1)
            if (faces.isNotEmpty()) {
                val ring = MaterialTheme.colorScheme.background
                Row {
                    faces.take(3).forEachIndexed { i, face -> Box(Modifier.offset(x = (-4 * i).dp)) { SeenFace(state, face, 16.dp, ring) } }
                    if (faces.size > 3) Text("+${faces.size - 3}", style = style, color = muted)
                }
            }
        }
    }
    if (open) SystemSheet(state, lines, footer, now, zone, ask) { open = false }
}

@Composable
private fun kindLabel(kind: SystemLines.Kind) = stringResource(
    when (kind) {
        SystemLines.Kind.Reminder -> R.string.chat_system_reminders
        SystemLines.Kind.Deploy -> R.string.chat_system_deploys
        SystemLines.Kind.Ask -> R.string.chat_system_asks
        SystemLines.Kind.Start -> R.string.chat_system_start
        SystemLines.Kind.Stop -> R.string.chat_system_stop
        SystemLines.Kind.Join -> R.string.chat_system_join
        SystemLines.Kind.Other -> R.string.chat_system_other
    },
)

@Composable
private fun KindIcons(kinds: Set<SystemLines.Kind>) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (SystemLines.Kind.Reminder in kinds) Icon(painterResource(R.drawable.ic_inbox_bell), null, Modifier.size(12.dp), tint = muted)
    if (SystemLines.Kind.Deploy in kinds) Text("🚀", fontSize = 10.sp)
    if (SystemLines.Kind.Ask in kinds) {
        Box(Modifier.size(12.dp).border(1.dp, muted, CircleShape), contentAlignment = Alignment.Center) {
            Text("?", fontSize = 8.sp, color = muted, fontWeight = FontWeight.Bold)
        }
    }
}

/** An answered question as its line says it (web SystemLine `askParts`): the answer, and what was asked. */
private data class AskText(val answer: String, val subject: String, val ts: Double)

@Composable
private fun askText(state: RoomState, now: Long): (Message) -> AskText? {
    val approved = stringResource(R.string.chat_system_ask_approved)
    val denied = stringResource(R.string.chat_system_ask_denied)
    val deniedWhy = stringResource(R.string.chat_system_ask_denied_why)
    val terminal = stringResource(R.string.chat_went_terminal)
    val dismissed = stringResource(R.string.chat_system_ask_dismissed)
    val plan = stringResource(R.string.chat_system_ask_plan)
    val permission = stringResource(R.string.chat_system_ask_permission)
    val question = stringResource(R.string.chat_system_ask_question)
    val list = remember(state) { state.byId.values.sortedBy { it.id } }
    val replies = remember(list) { SystemLines.replies(list) }
    return { line ->
        SystemLines.askDone(state.me, line, replies, now.toDouble())?.let { done ->
            val view = SystemLines.askView(line)
            val answer = when (done.state) {
                SystemLines.AskDone.State.Approved -> approved
                SystemLines.AskDone.State.Denied -> if (done.label.isNotEmpty()) deniedWhy.format(done.label) else denied
                SystemLines.AskDone.State.Terminal -> terminal
                SystemLines.AskDone.State.Dismissed -> dismissed
                SystemLines.AskDone.State.Answered -> done.label
            }
            val subject = view.header.ifEmpty { if (view.kind == "plan") plan else if (view.kind == "permission") permission else question }
            AskText(answer, subject, done.ts)
        }
    }
}

/** One line's words (web SystemLine `text`): an ask's answer and subject, a deploy's title, a reminder's name and head, else the text. */
private fun lineText(line: Message, ask: (Message) -> AskText?): AnnotatedString = buildAnnotatedString {
    val bold = SpanStyle(fontWeight = FontWeight.Medium)
    val asking = if (SystemLines.parts(line).kind == SystemLines.Kind.Ask) ask(line) else null
    val deploy = SystemLines.deploy(line)
    when {
        asking != null -> { withStyle(bold) { append(asking.answer) }; append(" · ${asking.subject}") }
        deploy != null -> withStyle(bold) { append(deploy.title) }
        line.tag == "reminder" -> {
            val parts = SystemLines.reminderParts(line.text)
            parts.name?.let { withStyle(bold) { append(it) }; append(" ") }
            append(parts.head)
        }
        else -> append(line.text)
    }
}

/** The sheet (web SystemLine's popover): one flat row per line, then who saw it. */
@Composable
private fun SystemSheet(
    state: RoomState,
    lines: List<Message>,
    footer: Footers.Footer?,
    now: Long,
    zone: ZoneId,
    ask: (Message) -> AskText?,
    onDismiss: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall
    val of = stringResource(R.string.chat_agent_of)
    val uri = LocalUriHandler.current
    val ring = MaterialTheme.colorScheme.surfaceContainerLow
    val runLabels = mapOf(
        Footers.Kind.Done to stringResource(R.string.chat_system_run_done),
        Footers.Kind.Idle to stringResource(R.string.chat_system_run_idle),
        Footers.Kind.Doing to stringResource(R.string.chat_system_run_doing),
        Footers.Kind.Blocked to stringResource(R.string.chat_system_run_blocked),
        Footers.Kind.Waiting to stringResource(R.string.chat_system_run_waiting),
    )
    val names = footer?.readers.orEmpty().map { r ->
        if (r.receipt.person == true) state.displayName(r.receipt.email)
        else of.format(Footers.agentOf(r.receipt.name, r.receipt.who), state.displayName(r.receipt.email))
    }
    val seenBy = if (names.isEmpty()) "" else stringResource(R.string.chat_seen_names, joinNames(names))
    DecoSheet(onDismiss = onDismiss, modifier = Modifier.testTag(A11y.Chat.message(lines.first().id) + ".system")) {
        Column(Modifier.padding(horizontal = Spacing.screen).padding(bottom = 16.dp)) {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (line in lines) {
                    val kind = SystemLines.parts(line).kind
                    val asking = if (kind == SystemLines.Kind.Ask) ask(line) else null
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.widthIn(min = 14.dp), contentAlignment = Alignment.Center) {
                            when {
                                asking != null -> KindIcons(setOf(SystemLines.Kind.Ask))
                                kind == SystemLines.Kind.Deploy || kind == SystemLines.Kind.Reminder -> KindIcons(setOf(kind))
                            }
                        }
                        Text(lineText(line, ask), Modifier.weight(1f), style = style, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (kind == SystemLines.Kind.Deploy) SystemLines.deploy(line)?.url?.let { url ->
                            val label = SystemLines.deploy(line)?.label?.takeIf { it.isNotEmpty() } ?: runCatching { URI(url).host }.getOrNull() ?: url
                            Text(
                                label, Modifier.widthIn(max = 120.dp).clickable { runCatching { uri.openUri(url) } },
                                style = style, color = MaterialTheme.colorScheme.onSurface, textDecoration = TextDecoration.Underline,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (asking != null) SeenFace(state, Footers.Face.Agent(line.author, line.agentName ?: line.via ?: "claude", null), 16.dp, ring)
                        if (kind == SystemLines.Kind.Reminder) for (run in SystemLines.runs(state, line, now)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                SeenFace(state, Footers.Face.Agent(run.ack.email, Footers.agentOf(run.ack.name, run.ack.who), null), 16.dp, ring)
                                Text(runLabels.getValue(run.kind), style = style, color = muted)
                            }
                        }
                        Text(SystemLines.hhmm(asking?.ts ?: line.ts, zone), style = style, color = muted)
                    }
                }
            }
            if (seenBy.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(seenBy, style = style, color = muted)
            }
        }
    }
}
