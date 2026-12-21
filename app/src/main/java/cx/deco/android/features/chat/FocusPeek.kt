package cx.deco.android.features.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.Message
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.delay

/**
 * room-shell.focus-peek (web room-shell/FocusPeek.svelte): while a pane hides the chat (the doc on a phone), one quiet
 * line shows what came back since it opened: a reply, an agent at work (✻ beside what it said last), your own message
 * as sent for 4 s, or "Não enviada" until you see it in the chat. A tap puts the chat back.
 */
object FocusPeek {
    /** Your own message shows as sent this long, then the line goes (an agent or a reply brings it back). */
    const val SENT_MS = 4_000L

    data class Line(val who: String, val text: String, val failed: Boolean = false, val working: Boolean = false, val sent: Boolean = false)

    data class Labels(val notSent: String, val you: String, val workingOne: String, val workingMany: String)

    /** What it says of a message: its text on one line, else its first file's name. */
    fun snippet(text: String, files: List<String>): String = text.replace(Regex("\\s+"), " ").trim().ifEmpty { files.firstOrNull().orEmpty() }

    /** The last message since [since] with text or files. */
    fun reply(messages: List<Message>, since: Double): Message? =
        messages.lastOrNull { it.ts > since && !it.deleted && (it.text.isNotBlank() || it.files.isNotEmpty()) }

    /** Your agents write with your email: theirs is a reply, not your message. */
    fun mine(reply: Message?, me: String?): Boolean = reply != null && reply.author == me && !reply.isAgent

    /**
     * The line (web FocusPeek `line`): a failed send first; else the reply (yours until [seenSent] is its id); else the
     * agents at work ([workers]: their names); else nothing.
     */
    fun line(
        reply: Message?,
        me: String?,
        failed: Outbox.Item?,
        seenSent: Long?,
        workers: List<String>,
        author: (Message) -> String,
        labels: Labels,
    ): Line? {
        if (failed != null) return Line(labels.notSent, snippet(failed.text, failed.files.map { it.name }), failed = true)
        val mine = mine(reply, me)
        if (reply != null && !(mine && seenSent == reply.id)) {
            return Line(
                who = if (mine) labels.you else author(reply),
                text = snippet(reply.text, reply.files.map { it.name }),
                working = !mine && workers.isNotEmpty(),
                sent = mine,
            )
        }
        if (workers.isNotEmpty()) {
            return Line(workers.joinToString(", "), if (workers.size == 1) labels.workingOne else labels.workingMany, working = true)
        }
        return null
    }
}

/** The line itself, over the foot of the pane that hides the chat of [roomId]'s [thread]. */
@Composable
fun FocusPeekLine(roomId: String, thread: String, me: String?, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val session = LocalRoomSession.current ?: return
    val container = LocalAppContainer.current
    val model: ChatModel = viewModel(key = "chat:$roomId") { ChatModel(SessionRoom(session, container.api), onSent = container.me::sent) }
    val state by model.state.collectAsStateWithLifecycle()
    val ui by model.ui.collectAsStateWithLifecycle()
    val since = remember { System.currentTimeMillis().toDouble() }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }
    val of = stringResource(R.string.chat_agent_of)
    val workers = remember(state, thread, now) { Footers.workers(state, thread, now) { a, p -> of.format(a, p) } }
    val reply = remember(state, thread, since) { FocusPeek.reply(state.messages(thread), since) }
    val failed = ui.outbox.firstOrNull { it.thread == thread && it.failed }
    var seenSent by remember { mutableStateOf<Long?>(null) }
    val mineId = reply?.takeIf { FocusPeek.mine(it, me) }?.id
    LaunchedEffect(mineId) {
        if (mineId != null) {
            delay(FocusPeek.SENT_MS)
            seenSent = mineId
        }
    }
    val labels = FocusPeek.Labels(
        notSent = stringResource(R.string.chat_peek_not_sent),
        you = stringResource(R.string.chat_peek_you),
        workingOne = stringResource(R.string.chat_peek_working_one),
        workingMany = stringResource(R.string.chat_peek_working_many),
    )
    val line = FocusPeek.line(reply, me, failed, seenSent, workers, { state.name(it) { a, p -> of.format(a, p) } }, labels) ?: return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.widthIn(max = 720.dp).shadow(4.dp, CircleShape).clip(CircleShape)
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("room.focusPeek"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (line.failed) Icon(painterResource(R.drawable.ic_room_alert_circle), null, Modifier.size(14.dp), tint = DecoColors.destructive)
        if (line.working) Spinner(MaterialTheme.colorScheme.primary, 14)
        Text(line.who, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Text(line.text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.sent) Text("✓", style = MaterialTheme.typography.labelMedium, color = muted)
    }
}
