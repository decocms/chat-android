package cx.deco.android.features.room

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SentVia
import cx.deco.android.core.chat.params
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.IconButton
import cx.deco.android.designsystem.OutlinedTextField
import cx.deco.android.features.home.ListFilter
import cx.deco.android.features.home.ListPills
import cx.deco.android.features.home.ListRowFacts
import cx.deco.android.features.home.Pill
import cx.deco.android.features.home.RoomPill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * A room's threads under the top bar, version B (web room-sidebar InboxList + list-pills, decocms/chat#1564): the pills'
 * facts, filter and numbers over [PhoneThreads] rows, pure so they can be tested.
 */
object RoomPills {
    /**
     * web InboxList `facts`: unread when bold, waiting on you when something there asks you (not done, not dismissed),
     * open when not done.
     */
    fun facts(row: PhoneThreads.Row, waiting: Set<String> = emptySet(), dismissed: Set<String> = emptySet()): ListRowFacts {
        val done = row.epic.isDone
        return ListRowFacts(
            at = row.at,
            unread = row.unread,
            waitsOnYou = !done && row.epic.id !in dismissed && row.epic.id in waiting,
            open = !done,
        )
    }

    /**
     * The rows a pill draws (web InboxList): Pra você's rows ([mine]) or every thread ([all]) through the pill's filter
     * (Não lidas: every thread that is unread), newest first; [open] (the thread on screen) is never left out. Fixados
     * draws the pins, not rows.
     */
    fun rows(pill: RoomPill, mine: List<PhoneThreads.Row>, all: List<PhoneThreads.Row>, open: String): List<PhoneThreads.Row> =
        when (pill) {
            RoomPill.Pins -> emptyList()
            else -> ListPills.arrange(if (pill == RoomPill.You) mine else all, ListPills.roomFilter(pill), { facts(it) }) { it.epic.id == open }
        }

    /** The number on Não lidas (web `listCounts(whole.rows)`): the room's threads that are unread. */
    fun unread(all: List<PhoneThreads.Row>): Int = ListPills.counts(all) { facts(it) }.unread

    /** The pill a room shows: the picked one when the room has it (a phone has no Fixados), else Todas (web `active`). */
    fun active(picked: RoomPill, pins: Boolean): RoomPill =
        if (picked in ListPills.roomPills(pins)) picked else RoomPill.All
}

/** The row of a room's pills (web InboxList `pillRow`): Pra você, Todas, Não lidas N and, wide, Fixados. */
@Composable
internal fun RoomPillRow(active: RoomPill, pins: Boolean, unread: Int, onPick: (RoomPill) -> Unit) {
    val labels = mapOf(
        RoomPill.You to stringResource(R.string.threads_panel_for_you),
        RoomPill.All to stringResource(R.string.threads_panel_all),
        RoomPill.Unread to stringResource(R.string.listpills_unread),
        RoomPill.Pins to stringResource(R.string.listpills_pins),
    )
    cx.deco.android.features.home.ListPills(
        ListPills.roomPills(pins).map { Pill(it, it.key, labels.getValue(it), if (it == RoomPill.Unread) unread else 0) },
        active,
        onPick,
        Modifier.padding(bottom = Spacing.sm),
    )
}

/**
 * A room's top bar (web ListTopBar in room-sidebar InboxList): the room's search, always open and the bar's whole width
 * ([RoomSearchField], with its person filter; words in it put the results in the list's place), then + when you are a
 * member: Nova thread in this room ([NewThreadSheet], web RoomNewThread).
 */
@Composable
internal fun RoomTopBar(
    search: RoomSearchModel,
    searchState: RoomSearchModel.State,
    state: RoomState,
    session: RoomSession,
    onCreated: (String) -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoomSearchField(
            search, searchState, state,
            placeholder = stringResource(R.string.listpills_search),
            modifier = Modifier.weight(1f).padding(start = Spacing.screen, end = Spacing.xs, top = Spacing.md, bottom = Spacing.sm),
            tag = A11y.ListPills.SEARCH,
        )
        val member = state.me != null && state.me in state.members
        if (member) {
            IconButton(onClick = { creating = true }, modifier = Modifier.padding(end = Spacing.sm).testTag(A11y.ListPills.NEW)) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.listpills_new_thread), modifier = Modifier.size(IconSize.md))
            }
        }
    }
    if (creating) NewThreadSheet(session, onDismiss = { creating = false }, onCreated = onCreated)
}

/** web RoomNewThread: the room's own commands, `epic` (its title is the start of the text) then `msg` in that thread. */
object RoomNewThread {
    fun title(text: String, fallback: String): String = stripMarkdownForPreview(text).take(60).ifEmpty { fallback }

    /** Makes the thread with [text] as its first message; its id, or null when a command failed. */
    suspend fun create(session: RoomSession, text: String, fallbackTitle: String): String? {
        // One id per try: a retry of the same create (a lost answer) does not make a second thread.
        val id = "%08x".format(kotlin.random.Random.nextLong(0, 0xFFFFFFFFL))
        return try {
            session.command("epic", params {
                put("title", title(text, fallbackTitle))
                put("id", id)
            })
            session.command("msg", params {
                put("thread", id)
                put("text", text)
                put("files", JsonArray(emptyList()))
                put("client_id", UUID.randomUUID().toString())
                put("sent_via", SentVia.ANDROID)
            })
            id
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    }
}

/**
 * Nova thread in this room (web RoomNewThread, msg 4765): the focus in its first message; the keyboard's send (or
 * "Criar thread") makes it and opens it; a failure says so and keeps the text.
 */
@Composable
private fun NewThreadSheet(session: RoomSession, onDismiss: () -> Unit, onCreated: (String) -> Unit) {
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val fallback = stringResource(R.string.chat_new_thread)
    DecoSheet(onDismiss = onDismiss) {
        fun create() {
            val text = draft.trim()
            if (busy || text.isEmpty()) return
            busy = true
            failed = false
            scope.launch {
                val id = RoomNewThread.create(session, text, fallback)
                busy = false
                if (id == null) failed = true else close { onCreated(id) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.listpills_new_thread), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(stringResource(R.string.listpills_new_thread_field)) },
                enabled = !busy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { create() }),
                modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).focusRequester(focus).testTag(A11y.ListPills.NEW_THREAD_FIELD),
            )
            if (failed) Text(stringResource(R.string.listpills_new_thread_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = { create() },
                enabled = !busy && draft.isNotBlank(),
                modifier = Modifier.align(Alignment.End).testTag(A11y.ListPills.NEW_THREAD_SEND),
            ) { Text(stringResource(R.string.listpills_new_thread_send)) }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

/** Fixados in the list's place has nothing (wide). */
@Composable
internal fun NoPins() {
    Text(
        stringResource(R.string.listpills_no_pins),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg).testTag(A11y.ListPills.EMPTY),
    )
}

/** A pill with nothing under it (web InboxList's empty line for Não lidas). */
@Composable
internal fun PillEmpty(filter: ListFilter) {
    Text(
        stringResource(if (filter == ListFilter.Unread) R.string.listpills_empty_unread else R.string.threads_panel_empty_all),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg).testTag(A11y.ListPills.EMPTY),
    )
}
