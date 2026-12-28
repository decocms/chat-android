package cx.deco.android.features.home

import cx.deco.android.features.room.RenameRequests
import cx.deco.android.features.room.ThreadMenuExtras
import cx.deco.android.designsystem.rowSlide
import cx.deco.android.designsystem.rememberRowSlide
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
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
import cx.deco.android.features.chat.broadcastDoneLabel
import cx.deco.android.features.chat.broadcastWaitLabel
import cx.deco.android.core.chat.Broadcast
import cx.deco.android.features.room.RoomShell
import cx.deco.android.features.room.copyText
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import cx.deco.android.features.room.ThreadBadge
import kotlinx.coroutines.launch

/**
 * The phone home's Threads tab (web HomePanel's ThreadInbox, decocms/chat #1481/#1493; iOS `InboxList.swift`): one row
 * per open thread that is for you across your rooms, in the room's thread row: who spoke last with the room's icon on
 * the corner (web `roomIconById`: the room's own icon, its initial only when it has none), the title and the time, then
 * "room · Name: preview" and the red number. Newest first ([ThreadInbox.lines]), through the pill ([ListPills]). Dismissed and done threads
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
    /**
     * Opens a row's thread by the one open rule (web `inboxTarget`, decocms/chat#1502): at what you last read, under
     * the line, else the end; never at the message that asks you (Gimenes, deco.chat df22340d msg 3748). A task of yours
     * in review opens at the agent's ask, lit ([messageId], [ThreadInbox.Row.openAt], decocms/chat#1660).
     */
    onOpen: (roomId: String, thread: String, messageId: Long?) -> Unit,
    /**
     * DMs and groups listed among the threads (a wide screen's Pra você, web InboxNav `conversations`), each drawn by
     * [conversation]; one list, newest first. None on a phone.
     */
    conversations: List<Book> = emptyList(),
    conversation: @Composable (Book, Modifier) -> Unit = { _, _ -> },
    /** Wide: the thread open beside the list ("room/thread", web InboxNav `selected`): no draft mark on its row. */
    selected: String? = null,
    /** "Marcar como feita" on the row open beside the list: the thread closes with it (web `navigate("/?inbox")`). */
    onCloseSelected: () -> Unit = {},
    /** The pill's filter (web InboxNav `filter`: Não lidas, Esperando você, Abertas); Pra você: every line. */
    filter: ListFilter = ListFilter.All,
    /** The numbers of Não lidas and Esperando você over every line (web `inboxCounts`), for the pills above the list. */
    onCounts: (ListPills.Counts) -> Unit = {},
) {
    val meState by model.me.collectAsStateWithLifecycle()
    val state by model.threads.collectAsStateWithLifecycle()
    val me = meState.me
    val dismissed by model.dismissed.collectAsStateWithLifecycle()
    val activity by model.activity.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    val reads by model.reads.collectAsStateWithLifecycle()
    val rows = remember(state.threads, me, dismissed, done, activity, reads) {
        ThreadInbox.rows(SentActivity.threads(state.threads, activity), me, done = done, dismissed = dismissed, reads = reads)
    }
    // No line before the first page (web ThreadInbox `loading`, decocms/chat#1516): /api/me's waits and the DMs alone
    // would draw rows that the page then moves. When the server's waits change, the page is read again at once and the
    // list keeps the order it drew until it comes (`holding`): it moves once. A read here moves its row at once.
    val holding = state.ready && meState.waitsRevision != state.revision
    val held = remember { HashMap<String, Int>() }
    // The line open beside the list keeps its place until another opens (web ThreadInbox `opened`, openPlace): a new
    // message in it would move it to the top as you read it.
    val opened = remember { arrayOfNulls<ThreadInbox.OpenPlace>(1) }
    // The pill's filter over the lines, newest first (list-pills arrangeList); the open line is never filtered out. A new
    // pill redraws at once, even while a page is on its way.
    val all = remember(rows, conversations, me) { ThreadInbox.lines(rows, conversations, me) }
    val counts = remember(all) { ListPills.counts(all, ThreadInbox::facts) }
    LaunchedEffect(counts) { onCounts(counts) }
    val drawnFilter = remember { arrayOf(filter) }
    val lines = remember(all, state.ready, holding, selected, filter) {
        val openKey = selected?.let { "thread:$it" }
        opened[0] = ThreadInbox.openPlace(opened[0], openKey, held)
        val arranged = ListPills.arrange(all, filter, ThreadInbox::facts) { it.key == openKey }
        val sorted = if (state.ready) ThreadInbox.keepOpen(arranged, opened[0]) else emptyList()
        val out = if (holding && drawnFilter[0] == filter) ThreadInbox.hold(sorted, held) else sorted
        drawnFilter[0] = filter
        held.clear()
        out.forEachIndexed { i, line -> held[line.key] = i }
        out
    }
    // room-sidebar.draft-row: the rows' threads with an unsent draft on this device (web InboxNav `drafts`).
    val draftsRevision by Drafts.changes.collectAsStateWithLifecycle()
    // The thread open beside the list has its composer in view: no mark (web InboxNav `unsent` skips `selected`).
    val drafts = remember(rows, draftsRevision, selected) {
        rows.filter { it.key != selected }.groupBy { it.item.bookId }.flatMap { (room, inRoom) ->
            val unsent = Drafts.unsent(room)
            inRoom.mapNotNull { r -> unsent[r.item.thread]?.let { r.item.key to it } }
        }.toMap()
    }
    val context = LocalContext.current
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The first page is read by the home as the tab opens ([ShellHome]), which keeps its loading state until it is in.
    LaunchedEffect(model, meState.waitsRevision) { if (holding) model.loadThreads() }
    // inbox.send-to-top (web flipList.ts in InboxList / ChatList): a row with news slides to the top, nothing fades.
    val slide = rememberRowSlide(Unit)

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
                !state.ready -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                // Nothing under the pill (web InboxNav `empty`).
                filter != ListFilter.All && lines.isEmpty() -> item(key = "pillEmpty") {
                    Text(
                        stringResource(
                            when (filter) {
                                ListFilter.Unread -> R.string.listpills_empty_unread
                                ListFilter.Waiting -> R.string.listpills_empty_waiting
                                else -> R.string.listpills_empty_open
                            },
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 40.dp).testTag(A11y.ListPills.EMPTY),
                    )
                }
                rows.isNotEmpty() -> Unit
                state.error != null -> item(key = "error") {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(R.string.threads_inbox_failed), style = MaterialTheme.typography.titleSmall)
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
                        conversation(line.book, rowSlide(slide))
                        return@items
                    }
                }
                ThreadInboxRow(
                    row,
                    me,
                    rowSlide(slide),
                    draft = drafts[row.item.key],
                    onCopyLink = {
                        copyText(context, RoomShell.threadLink(model.api.origin.toString(), row.item.bookId, row.item.thread))
                        model.say(R.string.link_copied)
                    },
                    onDismiss = { model.dismissThread(row) },
                    // "Renomear thread" needs the room's copy (who may, ThreadActions.canRename): the thread opens and its
                    // room opens the dialog (RenameRequests).
                    onRename = {
                        RenameRequests.ask(row.item.bookId, row.item.thread)
                        onOpen(row.item.bookId, row.item.thread, null)
                    },
                    onRead = { read -> model.setThreadRead(row.item.bookId, row.item.thread, read, row.item.last?.id ?: 0L) },
                    onDone = {
                        scope.launch {
                            if (model.markDone(row) && row.key == selected) onCloseSelected()
                        }
                    },
                ) { onOpen(row.item.bookId, row.item.thread, row.openAt) }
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
internal fun ThreadInboxRow(
    row: ThreadInbox.Row,
    me: Me?,
    modifier: Modifier = Modifier,
    /** An unsent draft of the thread here: a pencil and "Rascunho: …" take the last line's place (web InboxRow). */
    draft: String? = null,
    /**
     * The row's long-press menu (web ThreadInbox → ThreadMenu): "Copiar link da thread", "Não tenho interesse"
     * (`ondismiss`) and "Marcar como feita" (`onstatus`, web InboxNav `markDone`).
     */
    onCopyLink: () -> Unit,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
    /** "Renomear thread" (decocms/chat thread 04b8d09e msg 6263): opens the thread, then its dialog. */
    onRename: () -> Unit = {},
    /** The one read item: "Marcar como lida" when the row is bold ([ThreadInbox.Row.unread]), else "… não lida". */
    onRead: (read: Boolean) -> Unit = {},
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
    // inbox.priority: a row that waits on you says why in the preview's place (web InboxRow `ask`, no pill); what is
    // asked and what to do next are its tooltip, here the row's description for TalkBack.
    val ask = row.ask?.let { askView(it) }
    val tip = ask?.let { a ->
        listOfNotNull(item.title, a.reason, a.text.takeIf { it.isNotEmpty() }?.let { "“$it”" }, "${a.nextLabel}: ${a.next}")
            .joinToString("\n")
    }
    val preview = buildAnnotatedString {
        if (item.room.isNotEmpty()) {
            withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))) {
                append(item.room)
            }
        }
        val line = broadcast ?: item.last?.let { "${lastName(it, me, you, agentOf)}: ${stripMarkdownForPreview(it.text)}" }
        if (ask != null) {
            if (item.room.isNotEmpty()) append(" · ")
            withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))) {
                append(ask.reason)
            }
        } else if (broadcast == null && draft != null) {
            if (item.room.isNotEmpty()) append(" · ")
            with(DraftMark) { appendDraft(draftLabel, draft, cx.deco.android.designsystem.DecoColors.warning) }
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
                onLongClickLabel = stringResource(R.string.thread_menu_label),
            )
            .then(if (tip != null) Modifier.semantics { contentDescription = tip } else Modifier)
            .padding(horizontal = Spacing.screen, vertical = 8.dp)
            .testTag(A11y.Inbox.item(item.key)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row's menu (web ThreadMenu: a long press opens it at the row): copy the link, not interested, done.
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.thread_copy_link)) },
                onClick = {
                    menu = false
                    onCopyLink()
                },
                modifier = Modifier.testTag(A11y.Inbox.COPY_LINK),
            )
            ThreadMenuExtras(
                item.thread, row.unread, close = { menu = false }, onRename = onRename, onRead = onRead,
                renameTag = A11y.Inbox.RENAME, readTag = A11y.Inbox.READ, icons = false,
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.threads_inbox_dismiss)) },
                onClick = {
                    menu = false
                    onDismiss()
                },
                modifier = Modifier.testTag(A11y.Inbox.DISMISS),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.thread_mark_done)) },
                onClick = {
                    menu = false
                    onDone()
                },
                modifier = Modifier.testTag(A11y.Inbox.DONE),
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
                        RelativeTime.rowAgo(item.ts),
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

/** A row's ask in words (web ThreadInbox `askView`): why (who asks what), the request, and what you do next. */
private data class AskView(val reason: String, val text: String, val next: String, val nextLabel: String)

@Composable
private fun askView(ask: ThreadInbox.Ask): AskView {
    val wait = ask.wait
    val who = wait?.takeIf { ask.person }?.let { w ->
        w.authorName?.takeIf { it.isNotBlank() } ?: w.author.orEmpty().substringBefore('@')
    }
    val (reason, next) = when (ask.kind) {
        ThreadInbox.Kind.Blocked -> stringResource(R.string.ask_blocked) to stringResource(R.string.ask_blocked_next)
        ThreadInbox.Kind.Question -> stringResource(R.string.ask_question) to stringResource(R.string.ask_question_next)
        ThreadInbox.Kind.Ask -> if (who != null) {
            stringResource(R.string.ask_person, who) to stringResource(R.string.ask_person_next, who)
        } else {
            stringResource(R.string.ask_someone) to stringResource(R.string.ask_someone_next)
        }
        ThreadInbox.Kind.Review -> stringResource(R.string.ask_review) to stringResource(R.string.ask_review_next)
        ThreadInbox.Kind.Broadcast -> (wait?.let { broadcastWaitLabel(it) } ?: stringResource(R.string.broadcast_from, who.orEmpty())) to
            broadcastDoneLabel(wait?.let { Broadcast.wait(it)?.mode } ?: Broadcast.Mode.Done, inbox = true)
        ThreadInbox.Kind.Stale -> stringResource(R.string.ask_stale) to stringResource(R.string.ask_stale_next)
        ThreadInbox.Kind.Close -> stringResource(R.string.ask_close) to stringResource(R.string.thread_mark_done)
    }
    val more = if (ask.more > 0) " · " + stringResource(R.string.ask_more, ask.more) else ""
    return AskView(reason, ask.text, next + more, stringResource(R.string.ask_next_label))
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
