package cx.deco.android.features.call

import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.stackedMessages
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import cx.deco.android.designsystem.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Avatar
import cx.deco.android.features.room.LocalRoomActions
import kotlinx.coroutines.delay

/** What a call's line in the chat shows (shared/call.ts parseCallLine, web CallLine.svelte). Pure, JVM-tested. */
object CallLines {
    sealed interface Line {
        /** "{name} iniciou uma call." with Entrar na call while it is on and I am not in it. */
        data class Started(val who: String, val you: Boolean, val joinable: Boolean) : Line
        /** A DM's call ringing me now, from this line's author: Atender / Recusar. */
        data class Ringing(val from: String) : Line
        /** A DM's call nobody answered: [missedByMe] = it rang me. */
        data class Missed(val other: String, val missedByMe: Boolean) : Line
        data class Lasted(val minutes: String) : Line
        data class Other(val text: String) : Line
    }

    private sealed interface Parsed {
        data object On : Parsed
        data object Missed : Parsed
        data class Ended(val minutes: Int) : Parsed
    }

    private val ON = Regex("""^📞 (started a call|iniciou uma call)\.$""")
    private val MISSED = Regex("""^📞 (Missed call|Call não atendida)\.$""")
    private val ENDED = Regex("""^📞 Call(?:,| de) (\d+) min\.$""")

    /** shared/call.ts parseCallLine: the server writes these lines in pt or en. */
    private fun parse(text: String): Parsed? {
        val t = text.trim()
        return when {
            ON.matches(t) -> Parsed.On
            MISSED.matches(t) -> Parsed.Missed
            else -> ENDED.find(t)?.let { Parsed.Ended(it.groupValues[1].toInt()) }
        }
    }

    fun line(message: Message, state: RoomState, now: Long): Line {
        val me = state.me.orEmpty()
        return when (val call = parse(message.text)) {
            Parsed.On -> {
                val people = state.callPeople
                val on = people.isNotEmpty()
                val ring = state.ring
                if (on && ring != null && ring.to == me && ring.from == message.author && ring.until > now) {
                    Line.Ringing(message.author)
                } else {
                    Line.Started(message.author, you = message.author == me, joinable = on && me !in people)
                }
            }
            Parsed.Missed -> if (message.author == me) {
                Line.Missed(state.members.firstOrNull { it != me } ?: me, missedByMe = false)
            } else {
                Line.Missed(message.author, missedByMe = true)
            }
            is Parsed.Ended -> Line.Lasted("${call.minutes} min")
            null -> Line.Other(message.text)
        }
    }
}

private val Green = Color(0xFF16A34A)
private val Red = Color(0xFFDF2225)

/**
 * chat.call-lines: a call's line in the chat. While the call is on, "Entrar na call"; while a DM's
 * call rings me, the ringing block with Recusar and Atender. Joining opens the room's call pane,
 * which joins (CallPane).
 */
@Composable
fun CallLine(message: Message, state: RoomState) {
    val context = LocalContext.current
    val actions = LocalRoomActions.current
    val roomId = LocalRoomSession.current?.roomId
    // The ring ends at its time even when no word comes.
    val now by produceState(System.currentTimeMillis(), state.ring) {
        val until = state.ring?.until?.toLong() ?: return@produceState
        val wait = until - System.currentTimeMillis()
        if (wait > 0) {
            delay(wait + 50)
            value = System.currentTimeMillis()
        }
    }
    val line = remember(message, state, now) { CallLines.line(message, state, now) }
    val first = { email: String -> state.displayName(email).substringBefore(' ') }
    val join = { actions?.openPane(CallPane.id) ?: Unit }
    // room-shell.phone-layout: the messages' face column (40 and 16 to the text; stacked on a phone, 28 and 8 to the name).
    val stacked = stackedMessages()
    val face = RoomLayout.face(stacked)
    val gap = RoomLayout.faceGap(stacked)
    if (line is CallLines.Line.Ringing) {
        // The card's 12 inside it puts the caller's face in the messages' face column (28) and the name where their
        // text starts (84; stacked, where their name starts, 64): room-shell.phone-layout.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = RoomLayout.messageInset - Spacing.lg, vertical = Spacing.md).clip(Radius.cardShape)
                .background(MaterialTheme.colorScheme.surfaceVariant).padding(Spacing.lg).testTag(A11y.Interactive.call(message.id)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            Avatar(line.from, state.displayName(line.from), size = face, photoVersion = state.avatars[line.from])
            Column(Modifier.weight(1f)) {
                Text(state.displayName(line.from), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.call_ringing_you), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledIconButton(
                onClick = { roomId?.let { CallHub.of(context).decline(it) } },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Red, contentColor = Color.White),
                modifier = Modifier.testTag(A11y.Call.RING_DECLINE),
            ) { Icon(painterResource(R.drawable.ic_call_end), contentDescription = stringResource(R.string.call_decline)) }
            FilledIconButton(
                onClick = join,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Green, contentColor = Color.White),
                modifier = Modifier.testTag(A11y.Call.RING_ANSWER),
            ) { Icon(painterResource(R.drawable.ic_call_phone), contentDescription = stringResource(R.string.call_answer)) }
        }
        return
    }
    val text = when (line) {
        is CallLines.Line.Started -> stringResource(R.string.chat_call_started, if (line.you) stringResource(R.string.call_you) else first(line.who))
        is CallLines.Line.Missed -> if (line.missedByMe) stringResource(R.string.call_line_missed_you, first(line.other)) else stringResource(R.string.call_line_not_answered, first(line.other))
        is CallLines.Line.Lasted -> stringResource(R.string.chat_call_lasted, line.minutes)
        is CallLines.Line.Other -> line.text
        is CallLines.Line.Ringing -> ""
    }
    val missed = line is CallLines.Line.Missed
    // room-shell.phone-layout: lined up with the messages: the phone (32, web `size-8`) centred in their 40 face
    // column at 28 from the edge, the sentence where their text starts (28 + 40 + 16 = 84). Stacked (a phone): the
    // phone is the 28 face and the sentence sits where a name does (28 + 28 + 8 = 64), a one-line head.
    Row(
        Modifier.fillMaxWidth().padding(horizontal = RoomLayout.messageInset, vertical = Spacing.sm).testTag(A11y.Interactive.call(message.id)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        Box(Modifier.width(face), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(minOf(RoomLayout.fieldControl, face)).clip(CircleShape).background(if (missed) MaterialTheme.colorScheme.surfaceVariant else Green),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_call_phone), null, Modifier.size(IconSize.sm), tint = if (missed) MaterialTheme.colorScheme.onSurfaceVariant else Color.White)
            }
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (line is CallLines.Line.Started && line.joinable && actions != null) {
            FilledTonalButton(onClick = join, modifier = Modifier.testTag(A11y.Call.joinLine(message.id))) {
                Text(stringResource(R.string.call_join))
            }
        }
    }
}
