package cx.deco.android.features.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.core.ui.Avatar
import cx.deco.android.features.room.ThreadCard
import cx.deco.android.features.room.ThreadCardInfo
import cx.deco.android.core.ui.RelativeTime
import kotlin.math.roundToInt

/** What a message row can ask of the screen around it. */
class RowActions(
    val onReply: (Message) -> Unit,
    val onQuote: (Long) -> Unit,
    val onPerson: (String) -> Unit,
    val onThread: (String) -> Unit,
    val onFile: (Message.File) -> Unit,
    val onLongPress: (Message) -> Unit,
    val onReact: (Message, String) -> Unit,
    val onToggleSelected: (Long) -> Unit,
)

/** "claude-2 de Gui" for an agent, the person's name otherwise. */
@Composable
fun authorName(state: RoomState, message: Message): String {
    val of = stringResource(R.string.chat_agent_of)
    return state.name(message) { agent, person -> of.format(agent, person) }
}

@Composable
fun MessageRow(
    state: RoomState,
    message: Message,
    grouped: Boolean,
    runs: Int,
    focused: Boolean,
    selecting: Boolean,
    selected: Boolean,
    now: Long,
    actions: RowActions,
) {
    when {
        message.tag == "call" -> CallLine(message, state)
        Timeline.isNotice(message) -> NoticeLine(message, runs)
        else -> FullRow(state, message, grouped, focused, selecting, selected, now, actions)
    }
}

/** chat.call-lines */
@Composable
private fun CallLine(message: Message, state: RoomState) {
    val name = state.displayName(message.author)
    val text = when (val call = Timeline.call(message.text)) {
        Timeline.Call.Started -> stringResource(R.string.chat_call_started, name)
        Timeline.Call.Missed -> stringResource(R.string.chat_call_missed, name)
        is Timeline.Call.Lasted -> stringResource(R.string.chat_call_lasted, call.minutes)
        is Timeline.Call.Other -> call.text
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag(A11y.Interactive.call(message.id)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_chat_phone), null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Reminders, @vibe notes, issues: one discreet line (chat.notices). */
@Composable
private fun NoticeLine(message: Message, runs: Int) {
    val text = stripMarkdownForPreview(message.text)
    Text(
        if (runs > 1) stringResource(R.string.chat_notice_runs, text, runs) else text,
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp).testTag(A11y.Chat.message(message.id)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullRow(
    state: RoomState,
    message: Message,
    grouped: Boolean,
    focused: Boolean,
    selecting: Boolean,
    selected: Boolean,
    now: Long,
    actions: RowActions,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val threshold = with(density) { 60.dp.toPx() }
    val max = with(density) { 90.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(drag, label = "swipe")
    val highlight = if (focused) Color(0xFFFFE89A).copy(alpha = 0.35f) else Color.Transparent
    Box(
        Modifier.fillMaxWidth().background(highlight).testTag(A11y.Chat.message(message.id))
            .then(
                if (selecting) {
                    Modifier.clickable { actions.onToggleSelected(message.id) }
                } else {
                    Modifier
                        // Swipe right to reply (chat.swipe-reply); vertical drags still scroll.
                        .pointerInput(message.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (drag >= threshold) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        actions.onReply(message)
                                    }
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f },
                            ) { _, amount -> drag = (drag + amount).coerceIn(0f, max) }
                        }
                        .combinedClickable(onClick = {}, onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            actions.onLongPress(message)
                        })
                },
            ),
    ) {
        if (shown > 0) {
            Icon(
                painterResource(R.drawable.ic_chat_reply), null,
                Modifier.align(Alignment.CenterStart).padding(start = 8.dp).alpha((shown / threshold).coerceIn(0f, 1f)),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier.offset { IntOffset(shown.roundToInt(), 0) }
                .padding(start = if (selecting) 34.dp else 14.dp, end = 14.dp, top = if (grouped) 2.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (grouped) {
                Spacer(Modifier.width(32.dp))
            } else {
                // A tap on a face opens the person's card (profile.person-card).
                Box(
                    Modifier.size(32.dp).clip(CircleShape).clickable { actions.onPerson(message.author) }.testTag(A11y.Chat.avatar(message.id))
                        .semantics { contentDescription = state.displayName(message.author) },
                ) {
                    Avatar(message.author, state.displayName(message.author), photoVersion = state.avatars[message.author], isAgent = message.isAgent)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!grouped) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            authorName(state, message),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (message.isAgent) agentNameColor() else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(RelativeTime.clock(message.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                message.replyTo?.let { Quote(state, message, it, actions) }
                Body(state, message, actions)
                if (message.reactions.isNotEmpty()) Reactions(state, message, actions)
                MessageFooter(state, message, now)
                // room-sidebar.thread-cards: the thread this message started.
                ThreadCardInfo.of(state, message.id)?.let { info ->
                    ThreadCard(info, onOpen = { actions.onThread(info.epic.id) }, onFile = { actions.onFile(Message.File(it.id, it.name, it.type)) })
                }
            }
        }
        if (selecting) {
            Icon(
                painterResource(if (selected) R.drawable.ic_chat_select else R.drawable.ic_chat_circle), null,
                Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = if (grouped) 4.dp else 14.dp).size(22.dp),
                tint = if (selected) RichColors.link else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun agentNameColor(): Color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) DecoColors.Dark.brandGreenText else DecoColors.Light.brandGreenText

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun Body(state: RoomState, message: Message, actions: RowActions) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        message.deleted -> Text(stringResource(R.string.chat_deleted), fontStyle = FontStyle.Italic, color = muted)
        message.id in state.typing && message.text.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // An agent's placeholder until its text arrives (chat.thinking).
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
            Text(thinking(state.typing[message.id]), style = MaterialTheme.typography.bodyMedium, color = muted)
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            InteractiveTop(message, state)
            if (message.text.isNotEmpty()) {
                val bubble = if (message.isAgent) {
                    // Agents get a bubble of their own (chat.agent-style).
                    Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(10.dp)
                } else {
                    Modifier
                }
                MarkdownText(message.text, bubble)
            }
            InteractiveBottom(message, state)
            for (file in message.files) {
                if (file.embed == true) EmbedView(file, LocalRichEnv.current.roomId) else FileChip(file, actions)
            }
            if (message.edited) Text(stringResource(R.string.chat_edited), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

/** The note of an agent still thinking: its own words, else by mode. */
@Composable
fun thinking(note: String?): String = when (note) {
    null, "", "think" -> stringResource(R.string.chat_thinking)
    "route" -> stringResource(R.string.chat_thinking_route)
    "fast" -> stringResource(R.string.chat_thinking_fast)
    "smart" -> stringResource(R.string.chat_thinking_smart)
    else -> note
}

/** The message it answers; a tap scrolls there (chat.reply). */
@Composable
private fun Quote(state: RoomState, message: Message, id: Long, actions: RowActions) {
    val original = state.message(id)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.height(IntrinsicSize.Min).clickable { actions.onQuote(id) }.testTag(A11y.Chat.quote(message.id)),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
        Column {
            Text(
                original?.let { authorName(state, it) } ?: stringResource(R.string.chat_quote_message),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = muted,
            )
            Text(
                original?.let { stripMarkdownForPreview(it.text) } ?: stringResource(R.string.chat_quote_earlier),
                style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Emoji chips with counts; yours highlighted; a tap toggles, a long press says who (chat.reactions). */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Reactions(state: RoomState, message: Message, actions: RowActions) {
    var who by remember { mutableStateOf<String?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (emoji in message.reactions.keys.sorted()) {
            val people = message.reactions[emoji].orEmpty()
            val mine = state.me != null && state.me in people
            val label = stringResource(if (mine) R.string.chat_reaction_mine else R.string.chat_reaction, emoji, people.size)
            Text(
                "$emoji ${people.size}",
                Modifier
                    .background(if (mine) MaterialTheme.colorScheme.highlight() else MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                    .border(1.dp, if (mine) RichColors.link else Color.Transparent, CircleShape)
                    .combinedClickable(onClick = { actions.onReact(message, emoji) }, onLongClick = { who = if (who == emoji) null else emoji })
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .semantics { contentDescription = label }
                    .testTag(A11y.Chat.reaction(message.id, emoji)),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
    who?.let { emoji ->
        val names = message.reactions[emoji].orEmpty().map { state.displayName(it.removeSuffix("#agent")) }
        Text("$emoji ${names.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun androidx.compose.material3.ColorScheme.highlight(): Color =
    if (background.luminance() < 0.5f) DecoColors.Dark.highlight else DecoColors.Light.highlight

/** chat.acks + chat.receipts: who is on it, who finished, who read it. */
@Composable
fun MessageFooter(state: RoomState, message: Message, now: Long) {
    val of = stringResource(R.string.chat_agent_of)
    val lines = Footers.lines(state, message, now) { agent, person -> of.format(agent, person) }
    val seen = Footers.seen(state, message)
    if (lines.isEmpty() && seen == null) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelSmall
    Column(Modifier.testTag(A11y.Interactive.footer(message.id)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (line in lines) {
            when (line) {
                is Footers.Line.Blocked -> Text(
                    stringResource(R.string.chat_ack_blocked, line.who) + (line.note?.let { ": $it" } ?: ""), style = style, color = muted,
                )
                is Footers.Line.Doing -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp)
                    Text(stringResource(R.string.chat_ack_doing, line.who, RelativeTime.relative(line.since, now)), style = style, color = muted)
                }
                is Footers.Line.Stopped -> Text(stringResource(R.string.chat_ack_stopped, line.agent), style = style, color = muted)
                is Footers.Line.Done -> Text(stringResource(R.string.chat_ack_done, line.who), style = style, color = muted)
            }
        }
        if (seen != null) {
            val (readers, others) = seen
            val names = readers.joinToString(", ")
            val text = if (readers.size < others) stringResource(R.string.chat_seen_of, readers.size, others) else stringResource(R.string.chat_seen, readers.size)
            val description = stringResource(R.string.chat_seen_by, names)
            Text(text, style = style, color = muted, modifier = Modifier.semantics { contentDescription = description })
        }
    }
}

/** A day between messages: "Hoje", "Ontem", else the date (chat.messages). */
@Composable
fun DaySeparator(ts: Double, now: Long) {
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Text(
            RelativeTime.day(ts, now),
            Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
        )
    }
}
