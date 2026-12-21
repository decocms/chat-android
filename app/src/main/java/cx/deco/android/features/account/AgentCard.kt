package cx.deco.android.features.account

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Profile
import cx.deco.android.core.ui.AgentFace
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.features.room.Team
import cx.deco.android.features.room.Usage

private val HoloForeground = Color(0xFFF2F2F2)
private val HoloMuted = Color(0xB3F2F2F2)
private val HoloLine = Color(0x1FFFFFFF)

/**
 * profile.agent-card (decocms/chat web/features/profile/AgentCard.svelte): an agent's own card in the person card's
 * shell. Its face, @full name, its account (email · plan) and model and machine chips, how it is here (on/off,
 * working, its current task, plan usage, context, last seen: what the room already knows, [live]) and its person, whose
 * card [onOwner] opens. No "send a message": you talk to an agent in a room.
 */
@Composable
fun AgentCard(
    owner: String,
    name: String,
    kind: String?,
    live: AgentLive?,
    modifier: Modifier = Modifier,
    /** `@<handle>-<agent>` when the server said it (/a/:id); else made from its person's handle. */
    full: String? = null,
    large: Boolean = false,
    onOwner: ((handle: String) -> Unit)? = null,
    onOpenTask: ((msg: Long, thread: String) -> Unit)? = null,
    onToggle: ((Boolean) -> Unit)? = null,
) {
    val api = LocalAppContainer.current.api
    val person by produceState<Profile?>(null, owner) { value = runCatching { api.profile(owner) }.getOrNull() }
    val handle = person?.handle ?: AgentLive.ownerHandle(owner, null)
    val fullName = full ?: AgentLive.fullName(name, handle)
    val via = live?.kind ?: kind ?: name
    val percent = live?.context?.let { c -> if (c.tokens != null && c.window != null) AgentLive.contextPercent(c.tokens, c.window) else null }
    val account = AgentLive.account(live?.usage)
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier.widthIn(max = if (large) 384.dp else 320.dp).fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(HoloFrom, HoloMid, HoloTo)))
            .border(1.dp, HoloLine, shape)
            .padding(if (large) 24.dp else 16.dp)
            .testTag("profile.agentCard"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AgentFace(owner, fullName, via, size = if (large) 80.dp else 64.dp)
        Text(
            "@$fullName",
            style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = HoloForeground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp).testTag("profile.agentCard.full"),
        )
        account?.let { a ->
            Text(
                listOfNotNull(a.email, a.plan).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = HoloMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics {
                    contentDescription = listOfNotNull(a.email, a.plan, a.org).joinToString(" · ")
                }.testTag("profile.agentCard.account"),
            )
        }
        if (live?.model != null || live?.machine != null) {
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                live.model?.let { Chip(AgentLive.prettyModel(it), "profile.agentCard.model") }
                live.machine?.let { Chip(it, "profile.agentCard.machine") }
            }
        }
        if (live != null) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HoloLine).padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("profile.agentCard.state"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (live.listening) DecoColors.brandLime else HoloMuted))
                    val onOff = stringResource(if (live.on == false) R.string.agent_card_off else R.string.agent_card_on)
                    val doing = stringResource(
                        when {
                            live.working -> R.string.agent_card_working
                            live.listening -> R.string.agent_card_listening
                            else -> R.string.agent_card_idle
                        },
                    )
                    Text("$onOff · $doing", style = MaterialTheme.typography.labelMedium, color = HoloForeground, modifier = Modifier.weight(1f))
                    if (onToggle != null && live.on != null) {
                        val toggle = stringResource(R.string.agent_card_toggle)
                        Switch(live.on, onCheckedChange = onToggle, modifier = Modifier.semantics { contentDescription = toggle }.testTag("profile.agentCard.switch"))
                    }
                }
                live.task?.let { task ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HoloLine)
                            .then(if (onOpenTask != null) Modifier.clickable { onOpenTask(task.msgId, task.thread) } else Modifier)
                            .padding(horizontal = 8.dp, vertical = 6.dp).testTag("profile.agentCard.task"),
                    ) {
                        Text(stringResource(R.string.agent_card_doing), style = MaterialTheme.typography.labelSmall, color = HoloMuted)
                        Text(task.note ?: "#${task.msgId}", style = MaterialTheme.typography.labelMedium, color = HoloForeground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Team.meters(live.usage)?.let { meters ->
                    // web AgentUsage tone="holo": the card is always dark.
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HoloLine).padding(8.dp).testTag("profile.agentCard.usage")) {
                        cx.deco.android.designsystem.DecoTheme(dark = true) { Usage(meters, HoloLine) }
                    }
                }
                percent?.let { p ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HoloLine).padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("profile.agentCard.context"),
                    ) {
                        Row {
                            Text(stringResource(R.string.agent_card_context), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = HoloForeground, modifier = Modifier.weight(1f))
                            Text("$p%", style = MaterialTheme.typography.labelSmall, color = HoloMuted)
                        }
                        LinearProgressIndicator(
                            progress = { p / 100f },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp),
                            color = HoloForeground,
                            trackColor = HoloLine,
                            drawStopIndicator = {},
                        )
                    }
                }
                live.seenAt?.let {
                    Text(stringResource(R.string.agent_card_seen, RelativeTime.relative(it)), style = MaterialTheme.typography.labelSmall, color = HoloMuted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.clip(RoundedCornerShape(12.dp))
                .then(if (onOwner != null) Modifier.clickable { onOwner(handle) } else Modifier)
                .padding(4.dp).testTag("profile.agentCard.owner"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Avatar(owner, person?.name ?: handle, size = 20.dp)
            Text(stringResource(R.string.agent_card_by, handle), style = MaterialTheme.typography.labelMedium, color = HoloMuted, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Chip(text: String, tag: String) {
    Text(
        text,
        fontSize = 10.sp,
        lineHeight = 16.sp,
        color = HoloForeground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(CircleShape).background(HoloLine).padding(horizontal = 6.dp).testTag(tag),
    )
}

/** A tap on an agent's face or name in a room: its card in a sheet, with what the room knows of it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentCardSheet(
    owner: String,
    name: String,
    kind: String?,
    live: AgentLive?,
    onOwner: (String) -> Unit,
    onOpenTask: ((Long, String) -> Unit)?,
    onToggle: ((Boolean) -> Unit)?,
    onDismiss: () -> Unit,
) {
    DecoSheet(onDismiss = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.Center) {
            AgentCard(owner, name, kind, live, onOwner = onOwner, onOpenTask = onOpenTask, onToggle = onToggle)
        }
    }
}

/** /a/<id> (a mention's link): the agent's own card, large; its person's face opens their profile (web AgentPage). */
@Composable
fun AgentPageContent(id: String, onOwner: (String) -> Unit, modifier: Modifier = Modifier) {
    val api = LocalAppContainer.current.api
    val agent by produceState<Result<cx.deco.android.core.chat.AgentRef>?>(null, id) { value = runCatching { api.agent(id) } }
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp), contentAlignment = Alignment.TopCenter) {
        val loaded = agent
        when {
            loaded == null -> CircularProgressIndicator(Modifier.size(24.dp))
            loaded.isFailure -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.testTag("profile.agentMissing")) {
                Text(stringResource(R.string.agent_card_missing), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.agent_card_missing_body), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            else -> loaded.getOrThrow().let { a ->
                AgentCard(a.owner, a.name, a.kind, live = null, full = a.full, large = true, onOwner = onOwner)
            }
        }
    }
}
