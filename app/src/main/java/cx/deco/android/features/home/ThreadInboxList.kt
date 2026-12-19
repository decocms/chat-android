package cx.deco.android.features.home

import cx.deco.android.features.chat.DraftMark
import cx.deco.android.features.chat.Drafts
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.SentActivity
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.features.chat.broadcastWaitLabel
import cx.deco.android.features.room.ThreadBadge
import kotlinx.coroutines.launch

/**
 * The phone home's Threads tab (web HomePanel's ThreadInbox, decocms/chat #1481/#1493; iOS `InboxList.swift`): one row
 * per open thread that is for you across your rooms, in the room's thread row: who spoke last with the room's icon on
 * the corner (web `roomIconById`: the room's own icon, its initial only when it has none), the title and the time, then
 * "room · Name: preview" and the red number. Unread first, then newest ([ThreadInbox.order]). Dismissed and done threads
 * are not listed. The next page loads when the list's foot comes into view (web's IntersectionObserver `nearEnd`); with
 * no next page the foot is gone, so it never loops. A tap opens the thread (reading it, here and in its room).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadInboxList(
    model: HomeModel,
    /** Rows above the list: your agent's asks and the notices (invites, requests, company rooms). */
    header: LazyListScope.() -> Unit,
    /** The room at the list's foot (the floating + needs the last row clear of it). */
    bottom: Dp,
    /** [messageId]: the message that asks you (web `inboxTarget`), the room scrolls to it; null opens the thread. */
    onOpen: (roomId: String, thread: String, messageId: Long?) -> Unit,
    /**
     * DMs and groups listed among the threads (a wide screen's Pra você, web InboxNav `conversations`), each drawn by
     * [conversation]; one list, unread first, then newest. None on a phone.
     */
    conversations: List<Book> = emptyList(),
    conversation: @Composable (Book, Modifier) -> Unit = { _, _ -> },
) {
    val meState by model.me.collectAsStateWithLifecycle()
    val state by model.threads.collectAsStateWithLifecycle()
    val me = meState.me
    val dismissed by model.dismissed.collectAsStateWithLifecycle()
    val activity by model.activity.collectAsStateWithLifecycle()
    val rows = remember(state.threads, me, dismissed, activity) {
        ThreadInbox.rows(SentActivity.threads(state.threads, activity), me, dismissed = dismissed)
    }
    val lines = remember(rows, conversations) { ThreadInbox.lines(rows, conversations) }
    // room-sidebar.draft-row: the rows' threads with an unsent draft on this device (web InboxNav `drafts`).
    val draftsRevision by Drafts.changes.collectAsStateWithLifecycle()
    val drafts = remember(rows, draftsRevision) {
        rows.groupBy { it.item.bookId }.flatMap { (room, inRoom) ->
            val unsent = Drafts.unsent(room)
            inRoom.mapNotNull { r -> unsent[r.item.thread]?.let { r.item.key to it } }
        }.toMap()
    }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(model) { model.loadThreads() }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                model.refresh()
                model.loadThreads()
                refreshing = false
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize().testTag(A11y.Inbox.THREADS)) {
            header()
            when {
                rows.isNotEmpty() -> Unit
                !state.ready -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                state.error != null -> item(key = "error") {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(R.string.threads_inbox_failed), style = MaterialTheme.typography.titleSmall)
                        Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        TextButton(onClick = { scope.launch { model.loadThreads() } }) { Text(stringResource(R.string.retry)) }
                    }
                }
                conversations.isNotEmpty() -> Unit
                state.next == null -> item(key = "empty") {
                    Text(
                        stringResource(R.string.threads_inbox_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 40.dp).testTag(A11y.Inbox.EMPTY),
                    )
                }
            }
            items(lines.size, key = { lines[it].key }) { i ->
                val row = when (val line = lines[i]) {
                    is ThreadInbox.Line.Thread -> line.row
                    is ThreadInbox.Line.Conversation -> {
                        conversation(line.book, Modifier.animateItem())
                        return@items
                    }
                }
                ThreadInboxRow(
                    row,
                    me,
                    Modifier.animateItem(),
                    draft = drafts[row.item.key],
                    onDismiss = { model.dismissThread(row) },
                ) { onOpen(row.item.bookId, row.item.thread, row.target) }
            }
            // The list's foot (web `data-thread-inbox-more`): composed when it scrolls near, it asks for the next page.
            // Each page is a new key, so a short page still fills the screen; a failed page keeps the cursor.
            state.next?.let { cursor ->
                item(key = "more:$cursor") {
                    LaunchedEffect(cursor) { model.loadMoreThreads() }
                    Box(Modifier.fillMaxWidth().height(40.dp).testTag(A11y.Inbox.MORE), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(bottom)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadInboxRow(
    row: ThreadInbox.Row,
    me: Me?,
    modifier: Modifier = Modifier,
    /** An unsent draft of the thread here: a pencil and "Rascunho: …" take the last line's place (web InboxRow). */
    draft: String? = null,
    /** "Não tenho interesse" (web ThreadMenu `ondismiss`): the row's long-press menu. */
    onDismiss: () -> Unit,
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val item = row.item
    val gray = MaterialTheme.colorScheme.onSurfaceVariant
    val you = stringResource(R.string.home_you)
    val agentOf = stringResource(R.string.chat_agent_of)
    val draftLabel = stringResource(R.string.chat_draft)
    // A broadcast for you here (a `c` wait): its line says who sent it and when it is due, not the last line.
    val broadcast = me?.waits?.firstOrNull { it.bookId == item.bookId && it.thread == item.thread && it.ref.startsWith("c") }
        ?.let { broadcastWaitLabel(it) }
    val preview = buildAnnotatedString {
        if (item.room.isNotEmpty()) {
            withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))) {
                append(item.room)
            }
        }
        val line = broadcast ?: item.last?.let { "${lastName(it, me, you, agentOf)}: ${stripMarkdownForPreview(it.text)}" }
        if (broadcast == null && draft != null) {
            if (item.room.isNotEmpty()) append(" · ")
            with(DraftMark) { appendDraft(draftLabel, draft) }
        } else if (line != null) {
            if (item.room.isNotEmpty()) append(" · ")
            append(line)
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    menu = true
                },
                onLongClickLabel = stringResource(R.string.threads_inbox_dismiss),
            )
            .padding(horizontal = Spacing.screen, vertical = 8.dp)
            .testTag(A11y.Inbox.item(item.key)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row's menu (web ThreadMenu: a long press opens it at the row). Only its dismiss item here.
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.threads_inbox_dismiss)) },
                onClick = {
                    menu = false
                    onDismiss()
                },
                modifier = Modifier.testTag(A11y.Inbox.DISMISS),
            )
        }
        Box {
            Face(item, me)
            val book = me?.books?.firstOrNull { it.id == item.bookId }
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = 5.dp, y = 5.dp)
                    .background(MaterialTheme.colorScheme.background, RoundedCornerShape(7.dp)).padding(2.dp),
            ) {
                RoomIcon(item.bookId, book?.title ?: item.room, book?.icon, book?.tint, size = 20.dp, corner = 5.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (item.ts > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        RelativeTime.listTime(item.ts),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (row.unread) MaterialTheme.colorScheme.onSurface else gray,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    preview,
                    inlineContent = DraftMark.inline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = gray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                row.badge?.let { badge -> Box(Modifier.testTag(A11y.Inbox.unread(item.key))) { ThreadBadge(badge, item.key) } }
            }
        }
    }
}

/** Who spoke last (an agent: its tile), else whoever opened the thread. */
@Composable
private fun Face(item: InboxThread, me: Me?) {
    val last = item.last
    val agent = last?.let { it.kind == "agent" } ?: (item.creatorAgent != null)
    if (agent) {
        AgentTile(last?.via ?: item.creatorAgent?.via.orEmpty(), AvatarSize.row)
    } else {
        val email = last?.author ?: item.creator.orEmpty()
        val photo = if (email == me?.email) me?.avatar else me?.people?.firstOrNull { it.email == email }?.avatar
        Avatar(email, last?.authorName ?: email.substringBefore('@'), size = AvatarSize.row, photoVersion = photo)
    }
}

/**
 * The last line's speaker (web ThreadInbox `preview`): "Você" for your own line; someone else's agent says whose it is
 * ("Claude de Ana": its "você" is Ana, not you).
 */
private fun lastName(last: InboxThread.Last, me: Me?, you: String, agentOf: String): String {
    val person = last.authorName?.takeIf { it.isNotBlank() } ?: last.author.substringBefore('@')
    return when {
        last.kind == "agent" -> {
            val agent = last.name?.takeIf { it.isNotBlank() } ?: "agent"
            if (last.author.isNotEmpty() && last.author != me?.email && last.author != "ai") agentOf.format(agent, person) else agent
        }
        last.author == me?.email -> you
        else -> person
    }
}
