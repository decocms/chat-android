package cx.deco.android.features.home

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Spacing
import cx.deco.android.features.chat.ChatModel
import cx.deco.android.features.chat.ChatRoom
import cx.deco.android.features.chat.RoomComposer
import cx.deco.android.features.chat.SessionRoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject

/**
 * The triage's "Responder" (web smart-inbox/triageReply.ts, decocms/chat#1677; Pamela, thread 2ab5c1c0, m7815 and
 * m7825): the room's own composer ([RoomComposer]: the @ list, `#` rooms, files, emoji), bound to the item's room and
 * thread as "Nova thread" binds it ([NewThreadLauncherSheet]): the room's [ChatModel] over its session. The send is the
 * room's optimistic send (its outbox): the reply shows at once at the end of the triage's thread, dimmed with
 * "enviando…"; [TriageReplyRoom] tells the summary when it leaves and what the server said.
 */
class TriageReplyRoom(
    private val inner: ChatRoom,
    private val replyThread: String,
    private val started: () -> Unit,
    private val sent: (ok: Boolean) -> Unit,
) : ChatRoom by inner {
    override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) {
        if (thread != replyThread) return inner.send(text, thread, replyTo, clientId, files)
        started()
        var ok = false
        try {
            inner.send(text, thread, replyTo, clientId, files)
            ok = true
        } finally {
            sent(ok)
        }
    }

    override suspend fun command(method: String, params: JsonObject) = inner.command(method, params)
    override suspend fun upload(bytes: ByteArray, name: String, type: String): Attachment = inner.upload(bytes, name, type)
}

/** Where the triage's reply gets its room: the app's session (default) or, in the debug gallery, a stand-in. */
fun interface TriageRooms {
    /** The item's room; [close] ends what it opened. */
    fun open(row: InboxBrief.Row, scope: CoroutineScope): Pair<ChatRoom, () -> Unit>

    /** Debug gallery: the triage opens with Responder open on its first item, and [opened] drives the composer. */
    val startReplying: Boolean get() = false
    fun opened(reply: TriageReply) {}

    companion object {
        // A peek session: "Responder" shows the item's thread in the triage, which is not reading it; the reply itself
        // reads it for its author (Dex, deco.chat thread 91d2d2bb).
        fun app(container: AppContainer) = TriageRooms { row, scope ->
            val live = container.roomSession(
                row.book, row.thread, scope,
                initial = container.rooms.load(container.me.state.value.me?.email, row.book) ?: RoomState(),
                peek = true,
            ).also { it.start(container.foreground) }
            SessionRoom(live, container.api) to { live.stop() }
        }
    }
}

val LocalTriageRooms = staticCompositionLocalOf<TriageRooms?> { null }

/** One item's reply: its room's [ChatModel] (one per item, for the triage's life, so a send on its way is not cut). */
class TriageReply(val row: InboxBrief.Row, val model: ChatModel, private val scope: CoroutineScope, private val close: () -> Unit, private val before: String) {
    fun dispose() {
        // The triage's draft is not the room's: what was there before comes back (web triageDrafts).
        if (before.isBlank()) model.discardDraft(row.thread) else model.setDraft(before, row.thread)
        close()
        scope.cancel()
    }
}

/** The triage's replies, by item key: made when you first press Responder on an item, ended with the triage. */
class TriageReplies(private val rooms: TriageRooms, private val brief: InboxBriefModel, private val onSent: (String, String) -> Unit) {
    private val made = mutableMapOf<String, TriageReply>()

    fun of(key: String): TriageReply? = made[key]

    fun open(row: InboxBrief.Row): TriageReply = made.getOrPut(row.key) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val (inner, close) = rooms.open(row, scope)
        val room = TriageReplyRoom(inner, row.thread, started = { brief.replyStarted(row.key) }, sent = { ok -> brief.replySent(row.key, ok) })
        val model = ChatModel(room, scope, onSent = onSent)
        TriageReply(row, model, scope, close, model.ui.value.draft(row.thread)).also { rooms.opened(it) }
    }

    val startReplying get() = rooms.startReplying

    fun dispose() {
        made.values.forEach { it.dispose() }
        made.clear()
    }
}

@Composable
fun rememberTriageReplies(brief: InboxBriefModel): TriageReplies {
    val container = LocalAppContainer.current
    val rooms = LocalTriageRooms.current ?: remember(container) { TriageRooms.app(container) }
    val replies = remember(brief, rooms) { TriageReplies(rooms, brief, onSent = { room, thread -> runCatching { container.me.sent(room, thread) } }) }
    DisposableEffect(replies) { onDispose { replies.dispose() } }
    return replies
}

@OptIn(ExperimentalLayoutApi::class)
/** The composer under the triage's item: suggestions and "Cancelar" above the room's own composer. */
@Composable
fun TriageComposer(reply: TriageReply, onCancel: () -> Unit) {
    val model = reply.model
    val row = reply.row
    val state by model.state.collectAsStateWithLifecycle()
    val ui by model.ui.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val suggestions = suggestions(row)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    RoomComposer(
        model, ui, state, row.thread, row.book, focus,
        modifier = Modifier.testTag(A11y.Triage.REPLY_FIELD),
        placeholder = stringResource(R.string.triage_reply_hint),
        poll = false,
        above = {
            // The chips wrap (never cut at 360 dp), Cancelar after them.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                for (s in suggestions) {
                    Text(
                        s,
                        Modifier.clip(CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            .clickable { model.setDraft(s, row.thread); runCatching { focus.requestFocus() } }
                            .padding(horizontal = Spacing.lg, vertical = Spacing.sm).testTag(A11y.Triage.SUGGESTION),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.triage_cancel), color = muted) }
            }
        },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun suggestions(row: InboxBrief.Row): List<String> = when (row) {
    is InboxBrief.Need -> listOf(R.string.triage_s_go, R.string.triage_s_look, R.string.triage_s_explain).map { stringResource(it) }
    is InboxBrief.Done -> listOf(R.string.triage_s_close, R.string.triage_s_missing).map { stringResource(it) }
    is InboxBrief.Stuck -> listOfNotNull(
        row.who?.let { stringResource(R.string.brief_remind_text, Brief.remindTag(it)) },
        stringResource(R.string.triage_s_still),
    )
    is InboxBrief.Sweep, is InboxBrief.Dismissed -> listOf(R.string.triage_s_go, R.string.triage_s_look).map { stringResource(it) }
}
