package cx.deco.android.features.chat

import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.core.ui.TouchSize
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.glyph
import cx.deco.android.designsystem.DecoColors

/**
 * chat.acks: the lines under a message while an agent is on it (blocked, doing, waiting). Agents that finished
 * or stopped are faces in [SeenFaces], "terminou"/"parou" in Visto por (web `MessageFooter.svelte`); except under your
 * own request an agent stopped on: "– X parou" with "Pedir de novo" ([ResumeLine], [Footers.resumed]).
 */
@Composable
fun AckLines(state: RoomState, message: Message, footer: Footers.Footer, now: Long, resume: ResumeActions? = null) {
    if (footer.statuses.isEmpty()) return
    val of = stringResource(R.string.chat_agent_of)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelSmall
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (status in footer.statuses) {
            val ack = status.ack
            val who = of.format(Footers.agentOf(ack.name, ack.who), state.displayName(ack.email))
            val ago = RelativeTime.relative(ack.ts, now)
            when (status.kind) {
                Footers.Kind.Blocked -> Text(
                    stringResource(R.string.chat_ack_blocked, who) + (ack.note?.let { ": $it" } ?: "") + " · $ago",
                    style = style, color = DecoColors.warning,
                )
                Footers.Kind.Doing -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp)
                    Text(stringResource(R.string.chat_ack_doing, who, ago), style = style, color = muted)
                }
                Footers.Kind.Waiting -> Text(
                    stringResource(R.string.chat_ack_waiting, status.owners.joinToString(", ") { state.displayName(it) }),
                    style = style, color = muted,
                )
                Footers.Kind.Idle -> ResumeLine(message, status, who, now, resume)
                Footers.Kind.Done -> Unit
            }
        }
    }
}

/** "Ana, Bia e Caio": the app's own list join. */
@Composable
internal fun joinNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    else -> stringResource(R.string.chat_list_and, names.dropLast(1).joinToString(", "), names.last())
}

/**
 * chat.receipts: who saw up to this message, as the web draws it. On a phone one face and "+N", wider three;
 * the ✓ (delivered, or read only by agents) or ✓✓ (a person read it) tucked into the last; a tap opens "Visto por".
 */
@Composable
fun SeenFaces(state: RoomState, message: Message, footer: Footers.Footer, now: Long) {
    val faces = remember(footer) { Footers.faces(footer) }
    if (faces.isEmpty()) return
    var open by rememberSaveable(message.id) { mutableStateOf(false) }
    val of = stringResource(R.string.chat_agent_of)
    val readers = footer.readers
    val read = footer.readCount
    val count = when {
        readers.isEmpty() -> stringResource(R.string.chat_seen_agents_looked)
        read == readers.size -> stringResource(R.string.chat_seen, read)
        else -> stringResource(R.string.chat_seen_of, read, readers.size)
    }
    val names = readers.filter { it.read }.map { r ->
        if (r.receipt.person == true) state.displayName(r.receipt.email)
        else of.format(Footers.agentOf(r.receipt.name, r.receipt.who), state.displayName(r.receipt.email))
    }
    val seenBy = if (names.isEmpty()) "" else stringResource(R.string.chat_seen_names, joinNames(names))
    val label = when {
        seenBy.isNotEmpty() && read < readers.size -> "$seenBy · $count"
        seenBy.isNotEmpty() -> seenBy
        else -> count
    }
    // The web's md breakpoint: three faces beside a wide chat, one on a phone.
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 768.dp
    val stack = if (wide) 3 else 1
    val shown = faces.take(stack)
    val more = faces.size - shown.size
    val ring = MaterialTheme.colorScheme.background
    // Drawn 20 tall; the finger gets up to 48 where there is room (the reaction bar is 48; the 24 gap the faces
    // hang in alone is 24, and Compose extends that to 48).
    Box(
        Modifier.heightIn(min = TouchSize.min)
            .clickable(role = Role.Button, interactionSource = null, indication = ripple(bounded = false, radius = TouchSize.min / 2)) { open = true }
            .semantics { contentDescription = label }
            .testTag(A11y.Chat.seen(message.id)),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.Bottom) {
            shown.forEachIndexed { i, face ->
                Box(Modifier.offset(x = (-4 * i).dp)) { SeenFace(state, face, FACE, ring) }
            }
            val pull = (-4 * shown.size).dp
            if (more > 0) {
                // "+N" in the type scale's smallest (labelSmall, 11; it was 7): a pill as tall as a face, as wide as its
                // text, ringed off the face it overlaps.
                DecoBadge(
                    "+$more",
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.offset(x = pull),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    size = FACE,
                    fontSize = MaterialTheme.typography.labelSmall.fontSize,
                    fontWeight = FontWeight.SemiBold,
                    ring = ring,
                )
            }
            if (readers.isNotEmpty()) {
                val after = if (more > 0) pull - 4.dp else pull
                Box(
                    Modifier.offset(x = after).height(12.dp).defaultMinSize(minWidth = 12.dp)
                        .border(2.dp, ring, CircleShape).padding(1.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (footer.personRead) "✓✓" else "✓", style = glyph(7.sp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = (-1).sp)
                }
            }
        }
    }
    if (open) SeenSheet(state, footer, now) { open = false }
}

private val FACE = 16.dp

/** The web's `--vb-warning` ("espera você no terminal"). */

/** A person's face, or an agent's ✻ with its person in the corner (as the messages draw them). */
@Composable
internal fun SeenFace(state: RoomState, face: Footers.Face, size: Dp, ring: Color) {
    val email = face.email
    when (face) {
        is Footers.Face.Person -> Box(Modifier.size(size).border(1.5.dp, ring, CircleShape)) {
            Avatar(email, state.displayName(email), size = size, photoVersion = state.avatars[email])
        }
        is Footers.Face.Agent -> Box(Modifier.size(size)) {
            Box(Modifier.border(1.5.dp, ring, CircleShape)) { Avatar(email, face.name, size = size, isAgent = true) }
            Box(Modifier.align(Alignment.BottomStart).offset(x = (-2).dp, y = 2.dp).border(1.dp, ring, CircleShape)) {
                Avatar(email, state.displayName(email), size = size / 2, photoVersion = state.avatars[email])
            }
        }
    }
}

/** "Visto por": people, then agents, each with leu / leu em parte / recebeu, or terminou / parou (web popover). */
@Composable
private fun SeenSheet(state: RoomState, footer: Footers.Footer, now: Long, onDismiss: () -> Unit) {
    val people = footer.readers.filter { it.receipt.person == true }
    val agentReaders = footer.readers.filter { it.receipt.person != true }
    val agentCount = agentReaders.size + footer.passed.size
    val of = stringResource(R.string.chat_agent_of)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ring = MaterialTheme.colorScheme.surfaceContainerLow

    @Composable
    fun ReaderRow(email: String, agent: String?, status: String) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SeenFace(state, if (agent == null) Footers.Face.Person(email, true) else Footers.Face.Agent(email, agent, null), 24.dp, ring)
            val person = state.displayName(email)
            val name = if (agent == null) {
                buildAnnotatedString { append(person) }
            } else {
                // "claude-3 de Ana": the person's part muted, in the language's order.
                val parts = of.format("\u0000", person).split("\u0000")
                buildAnnotatedString {
                    withStyle(SpanStyle(color = muted)) { append(parts.getOrElse(0) { "" }) }
                    append(agent)
                    withStyle(SpanStyle(color = muted)) { append(parts.getOrElse(1) { "" }) }
                }
            }
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(status, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }

    @Composable
    fun Label(text: String) =
        Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, color = muted)

    DecoSheet(onDismiss = onDismiss, modifier = Modifier.testTag(A11y.Chat.SEEN_BY)) {
        Column(Modifier.padding(horizontal = Spacing.screen).padding(bottom = 16.dp)) {
            Text(stringResource(R.string.chat_seen_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (people.isNotEmpty()) {
                    if (agentCount > 0) Label(stringResource(R.string.chat_seen_people))
                    for (r in people) ReaderRow(r.receipt.email, null, stringResource(if (r.read) R.string.chat_seen_read else R.string.chat_seen_partly))
                }
                if (agentCount > 0) {
                    if (people.isNotEmpty()) Label(stringResource(R.string.chat_seen_agents))
                    for (r in agentReaders) {
                        ReaderRow(r.receipt.email, Footers.agentOf(r.receipt.name, r.receipt.who), stringResource(if (r.read) R.string.chat_seen_read else R.string.chat_seen_delivered))
                    }
                    for (p in footer.passed) {
                        val ago = RelativeTime.relative(p.ack.ts, now)
                        ReaderRow(
                            p.ack.email, Footers.agentOf(p.ack.name, p.ack.who),
                            stringResource(if (p.kind == Footers.Kind.Done) R.string.chat_seen_finished else R.string.chat_seen_stopped, ago),
                        )
                    }
                }
            }
        }
    }
}
