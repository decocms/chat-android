package cx.deco.android.features.room

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.DecoDot
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.glyph
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.decoDark

/** The status dot: lime listening, amber working (web `bg-brand` / `bg-warning`), gray off. */
@Composable
private fun dotColor(state: Team.State): Color = when (state) {
    Team.State.Listening -> DecoColors.brandLime
    Team.State.Working -> DecoColors.warning
    Team.State.Off -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun statusText(mark: Team.Mark): String = stringResource(
    when {
        mark.state == Team.State.Working -> R.string.agent_working
        mark.state == Team.State.Listening -> R.string.agent_listening
        !mark.on -> R.string.agent_off
        else -> R.string.agent_offline
    },
)

private fun Team.Mark.title() = name?.let { "@$it" } ?: provider

/** An agent's tile (its client's colour, ✻) with its status dot, ringed in [ring]: 20 in the chip, 28 in the card. */
@Composable
private fun MarkTile(mark: Team.Mark, size: Dp, ring: Color) {
    val dark = decoDark()
    Box(Modifier.size(size)) {
        Box(
            Modifier.size(size).alpha(if (mark.state == Team.State.Off) 0.7f else 1f)
                .clip(RoundedCornerShape(if (size < 24.dp) Radius.sm else Radius.md))
                .background(AgentColors.tile(mark.kind, dark)),
            contentAlignment = Alignment.Center,
        ) {
            Text("✻", color = AgentColors.onTile(mark.kind, dark), fontWeight = FontWeight.Bold, style = glyph((size.value * 0.5f).sp))
        }
        DecoDot(
            dotColor(mark.state),
            Modifier.align(Alignment.BottomEnd).offset(x = BadgeSize.ring, y = BadgeSize.ring).border(BadgeSize.ring, ring, CircleShape),
            size = BadgeSize.presence,
        )
    }
}

/**
 * A person's agents on the right of their row, as one chip (Pamela, design "B", decocms/chat#1374): the lead agent's
 * mark (working, then listening, then off) with its status dot, and a muted "+N" when there are more. No chip without
 * agents. A tap opens "Agents de <Nome> · N" as a bottom sheet ([TeamAgentsSheet]).
 */
@Composable
fun TeamChip(email: String, person: String, marks: List<Team.Mark>, onClick: () -> Unit) {
    val lead = marks.firstOrNull() ?: return
    val more = marks.size - 1
    val label = listOf(
        stringResource(R.string.team_agents_of, person),
        marks.size.toString(),
        "${lead.title()} ${statusText(lead)}",
    ).joinToString(" · ")
    Row(
        Modifier
            .height(ControlSize.chip)
            .clip(RoundedCornerShape(Radius.sm))
            .then(if (more > 0) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(Radius.sm)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(start = Spacing.xs, end = if (more > 0) Spacing.sm else Spacing.xs)
            .testTag(A11y.Pane.teamChip(email)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        MarkTile(lead, 20.dp, MaterialTheme.colorScheme.background)
        if (more > 0) {
            Text("+$more", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * "Agents de <Nome> · N": the lead expanded (client · machine, status, account · plan · model, Uso with the pace tick
 * and projection, Contexto, machine · visto), the others compact with one line of 5h / Semana. Plan usage only comes
 * for your own agents ([mine]). No "Fazendo agora" (Pamela's last note on the mock).
 */
@Composable
fun TeamAgentsSheet(email: String, person: String, marks: List<Team.Mark>, mine: Boolean, onDismiss: () -> Unit) {
    DecoSheet(onDismiss = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl).padding(bottom = Spacing.xl)
                .navigationBarsPadding().testTag(A11y.Pane.teamSheet(email)),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(Modifier.padding(start = Spacing.xs, bottom = Spacing.sm), verticalAlignment = Alignment.Bottom) {
                Text(
                    stringResource(R.string.team_agents_of, person),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(" · ${marks.size}", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            marks.firstOrNull()?.let { Lead(it) }
            marks.drop(1).forEach { mark ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Compact(mark, mine)
            }
        }
    }
}

private val INSET = 38.dp

@Composable
private fun Head(mark: Team.Mark, ring: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MarkTile(mark, 28.dp, ring)
        Column(Modifier.weight(1f)) {
            Text(mark.title(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted(listOfNotNull(mark.provider, mark.machine).joinToString(" · "))
        }
        Row(
            Modifier.padding(top = Spacing.xxs).testTag(A11y.Pane.teamStatus(mark.key)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            DecoDot(dotColor(mark.state), size = 6.dp)
            Text(statusText(mark), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

@Composable
private fun seen(mark: Team.Mark): String? = mark.seenAt?.let { stringResource(R.string.agent_seen, RelativeTime.relative(it)) }

@Composable
private fun Lead(mark: Team.Mark) {
    val muted = MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(muted).padding(10.dp).testTag(A11y.Pane.teamLead(mark.key)),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Head(mark, muted)
        Column(Modifier.padding(start = INSET), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Team.planLine(mark).takeIf { it.isNotBlank() }?.let { Muted(it) }
            Team.meters(mark.usage)?.let { Usage(it, MaterialTheme.colorScheme.background) }
            mark.context?.let { pct ->
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row {
                        Muted(stringResource(R.string.team_context), Modifier.weight(1f))
                        Text("$pct%", style = MaterialTheme.typography.labelSmall)
                    }
                    Bar(pct.toDouble(), null, MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                }
            }
            listOfNotNull(mark.machine, seen(mark)).takeIf { it.isNotEmpty() }?.let { Muted(it.joinToString(" · ")) }
        }
    }
}

@Composable
private fun Compact(mark: Team.Mark, mine: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = Spacing.md).testTag(A11y.Pane.teamAgent(mark.key)), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Head(mark, MaterialTheme.colorScheme.background)
        val meters = Team.meters(mark.usage)
        if (meters != null) {
            Box(Modifier.padding(start = INSET)) { MiniUsage(meters) }
        } else {
            val fallback = listOfNotNull(stringResource(R.string.team_no_usage).takeIf { mine }, seen(mark))
            if (fallback.isNotEmpty()) Muted(fallback.joinToString(" · "), Modifier.padding(start = INSET))
        }
    }
}

@Composable
private fun meterLabel(meter: Team.Meter) =
    stringResource(if (meter.window == Team.Window.FiveHour) R.string.team_usage_5h else R.string.team_usage_week)

/** "Uso": each window's bar with the pace tick, when it resets and the projection (web AgentUsage, full). */
@Composable
internal fun Usage(meters: Team.Meters, track: Color) {
    Column(
        Modifier.alpha(if (meters.stale) 0.6f else 1f).testTag(A11y.Pane.TEAM_USAGE),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(stringResource(R.string.team_usage), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        meters.meters.forEach { m ->
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Row {
                    val resets = Team.resets(m)?.let { stringResource(R.string.team_resets, it) }
                    Muted(listOfNotNull(meterLabel(m), resets).joinToString(" · "), Modifier.weight(1f))
                    Text("${m.pct}%", style = MaterialTheme.typography.labelSmall)
                }
                Bar(m.pct.toDouble(), m.pace?.pace, track, DecoColors.brandLime)
                m.pace?.let { pace ->
                    val text = when (pace) {
                        is Team.Pace.Left -> stringResource(R.string.team_pace_left, pace.left)
                        is Team.Pace.On -> stringResource(R.string.team_pace_on)
                        is Team.Pace.Out -> stringResource(R.string.team_pace_out, Team.outWhen(m.window, pace.outMs))
                    }
                    Text(
                        text,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (pace is Team.Pace.Out) DecoColors.warning else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag(A11y.Pane.teamPace(m.window.name)),
                    )
                }
            }
        }
    }
}

/** One line: 5h and Semana side by side, no reset and no projection (web AgentUsage `mini`). */
@Composable
private fun MiniUsage(meters: Team.Meters) {
    Row(Modifier.alpha(if (meters.stale) 0.6f else 1f).testTag(A11y.Pane.TEAM_USAGE), horizontalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        meters.meters.forEach { m ->
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Muted(meterLabel(m))
                Box(Modifier.weight(1f)) { Bar(m.pct.toDouble(), m.pace?.pace, MaterialTheme.colorScheme.surfaceVariant, DecoColors.brandLime) }
                Text("${m.pct}%", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** A 4 dp bar filled to [percent], with a 2×6 tick at [pace] (how much of the window has passed). */
@Composable
private fun Bar(percent: Double, pace: Double?, track: Color, fill: Color) {
    val tick = MaterialTheme.colorScheme.onSurface
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 6.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(Radius.xs)).background(track)) {
            Box(Modifier.fillMaxWidth((percent / 100).toFloat().coerceIn(0f, 1f)).height(4.dp).background(fill))
        }
        pace?.let { p ->
            Box(Modifier.offset(x = maxWidth * (p / 100).toFloat().coerceIn(0f, 1f) - 1.dp).width(2.dp).height(6.dp).clip(RoundedCornerShape(1.dp)).background(tick))
        }
    }
}
