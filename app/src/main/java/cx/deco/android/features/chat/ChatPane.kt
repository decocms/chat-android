package cx.deco.android.features.chat

import cx.deco.android.features.docs.TaskDoing
import cx.deco.android.core.chat.AppLinkNames
import cx.deco.android.core.chat.LinkResolution
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.core.chat.InboxChat
import cx.deco.android.features.home.InboxAgentsModel
import cx.deco.android.features.home.InboxAgentsPane
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.stackedMessages
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.SideEffect
import cx.deco.android.core.ui.Radius
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.ui.platform.LocalDensity
import cx.deco.android.core.AppForeground
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.BuildConfig
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Broadcast
import cx.deco.android.core.chat.ComposerAsks
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Attachment
import cx.deco.android.features.files.FileViewer
import cx.deco.android.features.files.FilesModel
import cx.deco.android.features.files.FilesPane
import cx.deco.android.features.room.LocalRoomActions
import androidx.compose.ui.platform.LocalResources
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.account.PersonCardSheet
import cx.deco.android.core.LocalRoomSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import cx.deco.android.core.chat.WaitDone
import cx.deco.android.core.chat.ReviewAsk
import cx.deco.android.core.chat.SentVia
import java.net.URI
import java.time.ZoneId
import androidx.activity.compose.BackHandler
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.TextButton
import androidx.compose.ui.draw.clip
import cx.deco.android.designsystem.DecoColors

/**
 * The conversation inside a room: the message list (timeline) and the
 * composer. iOS: `RoomView.timeline` + `composer`, `MessageRow`, `MarkdownText`,
 * `ComposerExtras`, `Interactive`.
 *
 * The room's session comes from [LocalRoomSession] (the room screen owns it;
 * no second socket). The session's thread is the truth: [threadId] changing opens that
 * thread; a thread opened from inside the chat (a card, a new thread) moves
 * the session too, and the shell follows `session.thread`.
 */
@Composable
fun ChatPane(
    roomId: String,
    threadId: String,
    modifier: Modifier = Modifier,
    /**
     * room-shell.focus-peek (web RoomScene `focusPeek`): a pane that hides the messages on a phone (the doc) and leaves
     * the composer under it; its own foot sits right above the composer.
     */
    cover: (@Composable () -> Unit)? = null,
) {
    val receiveOnly = isChatChannelId(roomId)
    val session = LocalRoomSession.current ?: return
    val container = LocalAppContainer.current
    // inbox.agent-off-composer: in your Inbox the composer follows your agents there (web SmartComposer), read by the
    // same model as the agents' pane (switching one there changes the composer here), again on /ws-me's `agents` notice.
    val smartInbox = isSmartInboxId(roomId)
    val inboxAgents = if (smartInbox) viewModel(key = "inboxAgents/$roomId") { InboxAgentsModel(container.api, roomId, container.me.agentsChanged) } else null
    val inboxAgentsState = inboxAgents?.state?.collectAsStateWithLifecycle()?.value
    val model: ChatModel = viewModel(key = "chat:$roomId") { ChatModel(SessionRoom(session, container.api), onSent = container.me::sent) }
    LaunchedEffect(threadId) { model.open(threadId) }

    val state by model.state.collectAsStateWithLifecycle()
    val thread by model.thread.collectAsStateWithLifecycle()
    LaunchedEffect(inboxAgents) { inboxAgents?.load() }
    // Unknown (not read yet, or unreadable): the composer as it is.
    val smartComposer = if (smartInbox) InboxChat.composer(inboxAgentsState?.data) else InboxChat.Composer.Unknown
    val ui by model.ui.collectAsStateWithLifecycle()
    val loadingOlder by session.loadingOlder.collectAsStateWithLifecycle()
    val focusTarget by session.focus.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val navigator = LocalChatNavigator.current
    val roomActions = LocalRoomActions.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val composerFocus = remember { FocusRequester() }
    val zone = remember { ZoneId.systemDefault() }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }

    var actionsFor by remember { mutableStateOf<Message?>(null) }
    var deleting by remember { mutableStateOf<Message?>(null) }
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    var lit by remember { mutableStateOf<Long?>(null) }
    var person by remember { mutableStateOf<String?>(null) }
    // profile.agent-card: the agent whose card is open (its message: owner, @name, kind).
    var agentCard by remember { mutableStateOf<Message?>(null) }
    var emojiFor by remember { mutableStateOf<Message?>(null) }
    var showEmoji by remember { mutableStateOf(false) }
    var forwarding by remember { mutableStateOf<List<Message>?>(null) }
    val origin = container.api.origin
    val hosts = remember(origin) { setOf("chat.decocms.com", URI(BuildConfig.CHAT_ORIGIN).host ?: "chat.decocms.com") }
    // chat.optimistic-send for reactions: your taps on their way over the room's copy (PendingReactions).
    val roomMessages = remember(state, thread, ui.pendingReactions) {
        PendingReactions.apply(state.messages(thread), ui.pendingReactions, state.me)
    }
    // chat.optimistic-send: your unsent messages at the end, dimmed, until the room's copy takes their place.
    val messages = remember(roomMessages, ui.outbox, thread, state.me) { Outbox.withOutbox(roomMessages, ui.outbox, thread, state.me) }
    // chat.system-lines: a thread's origin keeps its system line apart (web standaloneLines, askLines).
    val started = remember(state.epics) { state.epics.mapNotNullTo(HashSet()) { it.fromMsg } }
    // composer.agent-ask (web asks.ts composerAsks, Composer.svelte): your Claude's questions that wait on you here take
    // the composer's place (oldest first) and leave the thread body while they wait (heldByComposer); one whose answer
    // or close the room took, or whose typed answer is on its way, leaves at once. `now` moves every 30 s: one older
    // than ASK_LIFE_MS leaves by itself. Where the composer does not show (a receive-only channel, an Inbox whose agent
    // is off) its notice keeps the place and there is no card, as on the web (RoomScene.svelte, SmartComposer.svelte),
    // but the waiting question still leaves the body (ComposerAsks.threadBody).
    val askHere = !receiveOnly && smartComposer != InboxChat.Composer.Off
    val composerAsks = remember(state.byId, state.members, state.me, thread, now, ui.askSent, ui.outbox, askHere) {
        if (!askHere) emptyList()
        else ComposerAsks.composerAsks(state.me, state.members, state.byId.values, thread, now.toDouble())
            .filter { ask -> ask.id !in ui.askSent && ui.outbox.none { it.replyTo == ask.id } }
    }
    val bodyMessages = remember(messages, state.byId, state.members, state.me, now) {
        ComposerAsks.threadBody(state.me, state.members, state.byId.values, messages, now.toDouble())
    }
    val items = remember(bodyMessages, state.me, started, now / 60_000) {
        Timeline.build(bodyMessages, state.me, zone, started, now.toDouble()).asReversed()
    }
    val of = stringResource(R.string.chat_agent_of)
    val workers = remember(state, thread, now) { Footers.workers(state, thread, now) { a, p -> of.format(a, p) } }
    val working = remember(state, thread, now) { Footers.working(state, thread, now) }
    // The task the agent is on (thread 99c40a62): the working card names it and its place. Main: the room's own tasks.
    val doingNow = remember(state.epics, state.roomTasks, thread) {
        TaskDoing.current(state.epic(thread)?.tasks ?: if (thread == MAIN_THREAD) state.roomTasks else emptyList())
    }
    // chat.messages motion (web #754): only a message that arrives while the room is on screen grows in; nothing
    // animates when the room opens or older pages load. [arrivedAfter]: the newest id when this thread drew.
    var arrivedAfter by remember(thread) { mutableStateOf<Long?>(null) }
    LaunchedEffect(thread, state.loaded) { if (state.loaded && arrivedAfter == null) arrivedAfter = roomMessages.lastOrNull()?.id ?: 0L }
    val arrived = remember(thread) { HashSet<Long>() }
    // The client ids drawn as unsent rows: the room's copy takes their place without growing in again.
    val sentHere = remember(thread) { HashSet<String>() }
    val reduced = cx.deco.android.designsystem.rememberReducedMotion()
    val footers = remember(state, thread, now) { Footers.of(state, thread, now) }

    var revealTarget by rememberSaveable(roomId) { mutableStateOf<Long?>(null) }
    var revealRequest by rememberSaveable(roomId) { mutableStateOf(0) }
    val currentItems by rememberUpdatedState(items)
    fun indexOf(id: Long) = currentItems.indexOfFirst { it is TimelineItem.Line && it.message.id == id }

    // chat.new-messages-pill / chat.unread-divider, as in WhatsApp (decocms/chat#1498, web chat-viewport/controller.ts;
    // the pure rules in NewMessages): the ↓ and @ buttons over the composer, and a thread that opens at its first
    // unread message under "N mensagens não lidas".
    val density = LocalDensity.current
    val slackPx = with(density) { NewMessages.BOTTOM_SLACK_DP.dp.toPx() }
    val currentRoomMessages by rememberUpdatedState(roomMessages)
    // Following the newest message (web `pinned`); [leftAt]: the newest when you left it, the ↓ counts what came after.
    var pinned by remember(thread) { mutableStateOf(true) }
    var leftAt by remember(thread) { mutableStateOf<Long?>(null) }
    var far by remember(thread) { mutableStateOf(false) }
    // The unread line's message: found once when the thread opens (from the room, not the device's copy), kept while open.
    var divider by remember(thread) { mutableStateOf<Long?>(null) }
    var opened by remember(thread) { mutableStateOf(false) }
    // The thread opened from the device's copy (offline or before the room answered): the room may open it again.
    var openedCached by remember(thread) { mutableStateOf(false) }
    // You scrolled or jumped since the thread opened: the chat does not land on the line any more (web toDivider).
    var moved by remember(thread) { mutableStateOf(false) }
    // The @ button: your mentions after this point, less the ones you saw on screen or jumped to.
    var mentionFrom by remember(thread) { mutableStateOf<Long?>(null) }
    var passed by remember(thread) { mutableStateOf(emptySet<Long>()) }
    fun pin() {
        pinned = true
        leftAt = null
        far = false
    }
    fun unpin() {
        if (pinned || leftAt == null) leftAt = currentRoomMessages.lastOrNull()?.id ?: 0L
        pinned = false
    }

    fun scrollTo(id: Long) {
        val index = indexOf(id)
        if (index < 0) return
        // A quote, a search hit, a #m link, the @ button: the chat stops following the newest and stays there.
        moved = true
        unpin()
        revealTarget = id
        val request = revealRequest + 1
        revealRequest = request
        scope.launch {
            withFrameNanos { }
            if (revealRequest != request) return@launch
            val latestIndex = indexOf(id)
            if (latestIndex < 0) return@launch
            if (reduced) listState.scrollToItem(latestIndex)
            else listState.animateScrollToItem(latestIndex)
            lit = id
            delay(2_500)
            if (lit == id) lit = null
        }
    }

    /**
     * files.side-panel: HTML, Markdown and text open in Arquivos, beside the chat
     * (over it on a phone); the rest full screen in the viewer (files.viewer).
     */
    fun openFile(file: Message.File) {
        val attachment = state.files.firstOrNull { it.id == file.id } ?: Attachment(file.id, file.name, file.type)
        if (!receiveOnly && roomActions != null && FilesModel.readsBeside(attachment)) {
            FilesPane.openBeside(roomId, attachment)
            roomActions.openPane(FilesPane.id)
        } else {
            viewing = attachment
        }
    }

    val onLink: (String) -> Unit = onLink@{ url ->
        // A place in this room (thread 84ea1892): `#doc`, `#doc:<thread>`, `#e<thread>`, `#m<id>`, bare in an agent's
        // Markdown or as a card's url. A bare hash is no URL, so it used to go to the browser and nothing opened.
        RoomLinks.target(url, roomId, hosts)?.let { target ->
            val threads = if (state.loaded) state.epics.mapTo(HashSet()) { it.id } else null
            when (val route = RoomLinks.route(target, thread, threads) { state.message(it)?.thread }) {
                RoomRoute.Gone -> roomActions?.notify(R.string.refusal_thread_gone)
                is RoomRoute.Open -> {
                    model.open(route.thread)
                    route.message?.let { session.focus.value = it }
                    if (route.doc != null && roomActions != null) {
                        cx.deco.android.features.docs.DocPane.show(roomId, roomDoc = route.doc)
                        roomActions.openPane(cx.deco.android.features.docs.DocPane.id)
                    }
                }
            }
            return@onLink
        }
        val link = ChatLink.parse(url, hosts)
        // apps.default-args: `#app:<connection>/<tool>?a=b` in this room (app_open's card) opens that app in Apps with its
        // args (web CardView appRouteTarget); `#app:<connection>` the Apps pane.
        val app = cx.deco.android.features.apps.AppArgs.route("#" + url.substringAfter('#', ""))
        when {
            app != null && (link == null || link.roomId == roomId) && roomActions != null -> {
                app.tool?.let { tool -> cx.deco.android.features.apps.AppLaunch.request(roomId, app.connection, tool, tool, app.args) }
                roomActions.openPane(cx.deco.android.features.apps.AppsPane.id)
            }
            link == null -> runCatching { uriHandler.openUri(url) }
            link.file != null && link.roomId == roomId -> {
                val name = state.files.firstOrNull { it.id == link.file }
                openFile(Message.File(link.file, name?.name.orEmpty(), name?.type.orEmpty()))
            }
            link.roomId == roomId -> {
                model.open(link.thread ?: if (link.message != null) state.message(link.message)?.thread ?: thread else MAIN_THREAD)
                link.message?.let { session.focus.value = it }
            }
            navigator != null -> navigator.openRoom(link.roomId, link.thread, link.message)
            else -> runCatching { uriHandler.openUri(url) }
        }
    }

    val latestOnLink by rememberUpdatedState(onLink)
    val stableOnLink = remember { { url: String -> latestOnLink(url) } }
    val rich = remember(state.me, state.names, state.handles, state.files, state.epics, state.title, roomId) {
        RichEnv(roomId = roomId, context = richContext(state, roomId), hosts = hosts, onLink = stableOnLink)
    }

    // rich-text.app-links: chips this room can't name ask the server as you (iOS RoomView sets AppLinkNames.api).
    androidx.compose.runtime.LaunchedEffect(container.api) {
        val api = container.api
        AppLinkNames.shared.use(api) { api.link(it) }
    }
    val account by container.me.state.collectAsStateWithLifecycle()
    val archivedRestore = remember(roomId) { ArchivedRestore(roomId) }
    // composer.wait-done (web Composer.svelte `waitHere`): with no question of your Claude here, the thread's highest
    // wait on you (b › m › t) folds to a pill over the composer; the pill opens its bar. ✓ Feito waits UNDO_MS for
    // Desfazer, and leaving the thread sends it (web onDestroy(settleUndo)).
    val done by container.me.done.collectAsStateWithLifecycle()
    val waitsHere = if (composerAsks.isEmpty() && askHere) WaitDone.of(account.me, roomId, thread) else emptyList()
    val waitHere = WaitDone.first(waitsHere)
    var waitOpen by remember(roomId, thread) { mutableStateOf(false) }
    var waitBusy by remember(roomId, thread) { mutableStateOf(false) }
    LaunchedEffect(waitHere == null) { if (waitHere == null) waitOpen = false }
    DisposableEffect(roomId, thread) { onDispose { container.me.flushDone() } }
    val waits = account.me?.takeIf { it.email == state.me }?.waits.orEmpty()
    val attention = remember(messages, state.me, thread, roomId, waits, rich.context.me, ui.sendingThread, ui.reactedNow) {
        unansweredRows(messages, state.me, thread, roomId, waits, rich.context, ui.sendingThread, ui.reactedNow)
    }

    // Older pages as the top comes near (chat.scroll-history).
    LaunchedEffect(listState, thread) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index to listState.layoutInfo.totalItemsCount }
            .distinctUntilChanged()
            .collect { (last, total) ->
                if (last != null && total > 0 && last >= total - 3 && state.hasOlder(thread) && state.loaded) model.loadOlder()
            }
    }
    // Where the reader is (web controller.ts onScroll): within 80 dp of the end follows the newest again; a drag away
    // stops following, and the ↓ counts from the newest of then. Only a drag unpins: a line that comes in while you
    // are at the end moves the list too, and must not.
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(listState, thread) {
        launch {
            listState.interactionSource.interactions.collect {
                if (it is DragInteraction.Start) {
                    dragging = true
                    moved = true
                }
            }
        }
        snapshotFlow {
            val info = listState.layoutInfo
            val shown = info.visibleItemsInfo
            val average = if (shown.isEmpty()) 0f else shown.sumOf { it.size }.toFloat() / shown.size
            val index = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            Triple(
                NewMessages.atBottom(index, offset, slackPx),
                NewMessages.far(NewMessages.distanceFromBottom(index, offset, average), info.viewportSize.height),
                listState.isScrollInProgress,
            )
        }.distinctUntilChanged().collect { (bottom, isFar, scrolling) ->
            if (bottom) {
                pin()
            } else {
                if (pinned && dragging) unpin()
                if (!pinned) far = isFar
            }
            if (!scrolling) dragging = false
        }
    }
    // A new line keeps the end in sight when you follow it, and always for your own (chat.scroll-anchor, web latest()).
    val newest = messages.lastOrNull()
    LaunchedEffect(newest?.id) {
        if (newest == null || !opened) return@LaunchedEffect
        if (pinned || newest.author == state.me) {
            pin()
            listState.animateScrollToItem(0)
        }
    }
    // The rows the list draws before the timeline's (in the LazyColumn below), to turn a timeline index into a list index.
    val lead = listOf(
        working.isNotEmpty(),
        state.epic(thread)?.prod != null,
        state.epic(thread)?.let { thread != MAIN_THREAD && Broadcast.doneBy(it) != null } == true,
        messages.isEmpty(),
    ).count { it }
    val currentLead by rememberUpdatedState(lead)
    // chat.unread-divider: a thread opens at the first message after what you had read (the room's read_id when it
    // opened, raised by what you saw in this thread since), that line ~48 dp from the top; all read, at the end. Also
    // from a notification (NotificationLinks.opening). The device's copy (offline too) lands on the line from the
    // read point kept on the device (/api/me's read_id); with none it draws at the end until the room answers.
    LaunchedEffect(thread, state.loaded, state.cached) {
        if (!state.loaded) return@LaunchedEffect
        val point = NewMessages.readPoint(session.readPoint, session.seen(thread))
        if (!NewMessages.opensNow(opened, openedCached, state.cached, point, divider, moved)) {
            if (!opened && state.cached && !moved && currentItems.isNotEmpty()) listState.scrollToItem(0)
            return@LaunchedEffect
        }
        opened = true
        openedCached = state.cached
        val list = currentRoomMessages
        mentionFrom = point ?: list.lastOrNull()?.id ?: 0L
        divider = NewMessages.firstUnread(list, point, state.me)
        if (moved) return@LaunchedEffect
        val at = divider?.let { d -> currentItems.indexOfLast { it is TimelineItem.Line && it.message.id >= d } } ?: -1
        if (at < 0) {
            if (currentItems.isNotEmpty()) listState.scrollToItem(0)
            return@LaunchedEffect
        }
        withFrameNanos { }
        if (moved) return@LaunchedEffect
        val index = at + currentLead
        // The list is reversed: the row lands at the bottom, then the chat moves down so its top (the line) is near the top.
        listState.scrollToItem(index)
        val info = listState.layoutInfo
        val size = info.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
        val top = with(density) { NewMessages.UNREAD_TOP_DP.dp.toPx() }
        listState.scrollBy(-(info.viewportSize.height - size - top))
        if (NewMessages.atBottom(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, slackPx)) pin() else unpin()
    }
    // A thread you leave: what it had is seen (its next open in this session starts after it, web controller.ts `seen`).
    DisposableEffect(session, thread) {
        val left = thread
        onDispose { session.state.value.messages(left).lastOrNull()?.id?.let { session.markSeen(left, it) } }
    }
    // What comes while the app is not seen (in the background, or paused: no room reads then, decocms/chat#1502) goes
    // under the line when you come back (web visibility(), application/seen.ts).
    var hiddenAt by remember(thread) { mutableStateOf<Long?>(null) }
    var returnedFrom by remember(thread) { mutableStateOf<Long?>(null) }
    LaunchedEffect(thread) {
        AppForeground.mode.map { it == AppForeground.Mode.Seen }.distinctUntilChanged().collect { visible ->
            if (!visible) {
                hiddenAt = currentRoomMessages.lastOrNull()?.id
            } else {
                returnedFrom = hiddenAt
                hiddenAt = null
            }
        }
    }
    LaunchedEffect(roomMessages, returnedFrom) {
        val since = returnedFrom ?: return@LaunchedEffect
        if (divider != null) {
            returnedFrom = null
            return@LaunchedEffect
        }
        NewMessages.firstUnread(roomMessages, since, state.me)?.let {
            divider = it
            returnedFrom = null
        }
    }
    // The @ button's mentions; one drawn on screen is seen (web passMentions).
    val mentionIds = remember(roomMessages, mentionFrom, passed, rich.context, state.me) {
        NewMessages.mentions(roomMessages, mentionFrom, passed) { mentionsReader(it, state.me, rich.context) }
    }
    val currentMentions by rememberUpdatedState(mentionIds)
    LaunchedEffect(listState, thread) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { (it.key as? String)?.removePrefix("m-")?.toLongOrNull() } }
            .distinctUntilChanged()
            .collect { ids ->
                val seen = ids.filter { it in currentMentions }
                if (seen.isNotEmpty()) passed = passed + seen
            }
    }
    // A link to a message scrolls to it and lights it up.
    LaunchedEffect(focusTarget, state.loaded, items.size) {
        val id = focusTarget ?: return@LaunchedEffect
        if (!state.loaded || indexOf(id) < 0) return@LaunchedEffect
        session.focus.value = null
        scrollTo(id)
    }
    // Everything the chat says goes to the room's snackbar (Warnings: one at a time, its own time and button), not a
    // system Toast (ds-aviso): a failure 8 s with Tentar de novo, a limit 4 s, "Copiado" 2.5 s.
    val warnings = LocalWarnings.current
    ui.notice?.let { notice ->
        val text = noticeText(notice)
        LaunchedEffect(notice) {
            when {
                warnings == null -> Unit
                notice is ChatNotice.Warn -> warnings.show(notice.warning, notice.text, notice.retry)
                // Android 13+ shows its own "copied" confirmation.
                notice is ChatNotice.Copied -> if (android.os.Build.VERSION.SDK_INT < 33) warnings.show(Warning.Done, words = text)
                notice is ChatNotice.Forwarded -> warnings.show(Warning.Done, words = text)
                else -> warnings.show(Warning.Notice, words = text)
            }
            model.dismissNotice()
        }
    }

    // "Pedir de novo" (Footers.resumed): your agents' switches are read only while a "parou" line of one of them shows.
    val ownStopped = remember(footers, state.me) {
        footers.values.any { f -> f.statuses.any { it.resume != null && it.ack.email == state.me } }
    }
    val switches = rememberOwnAgentSwitches(container.api, roomId, state.me, container.me.agentsChanged, ownStopped)
    val resumeActions = remember(model, switches, warnings) {
        ResumeActions(
            asking = { it in ui.resuming },
            ask = { request, text -> model.askAgain(request, text) },
            offRow = { ack -> switches.row(ack, state.me)?.takeIf { !it.on && it.switch != null } },
            turnOn = { row -> switches.turnOn(row, state.me) { e, retry -> warnings?.failed(e, R.string.agents_turn_on_failed, retry) } },
            turningOn = { it.key in switches.busy },
        )
    }

    val rowActions = remember(model, navigator, receiveOnly, roomActions, resumeActions) {
        RowActions(
            onReply = if (receiveOnly) null else ({ model.reply(it.id); runCatching { composerFocus.requestFocus() } }),
            onQuote = { scrollTo(it) },
            onPerson = { person = it },
            onThread = { model.open(it) },
            onFile = { openFile(it) },
            onLongPress = { actionsFor = it },
            onReact = { m, emoji -> model.react(m.id, emoji) },
            onToggleSelected = { model.toggleSelected(it) },
            onBroadcastDone = { model.markBroadcastDone(it) },
            threadMenu = roomActions,
            shaking = { id, emoji -> PendingReactions.Key(id, emoji) in ui.shaking },
            onAgent = { agentCard = it },
            resume = if (receiveOnly) null else resumeActions,
        )
    }
    // An unsent row has no room id yet: nothing to reply to, react to, pick or open a menu on (web: no actions).
    val pendingActions = remember(rowActions) {
        RowActions(
            onReply = null,
            onQuote = rowActions.onQuote,
            onPerson = rowActions.onPerson,
            onAgent = rowActions.onAgent,
            onThread = {},
            onFile = rowActions.onFile,
            onLongPress = {},
            onReact = { _, _ -> },
            onToggleSelected = {},
        )
    }

    // agents.picture: the room's agents' own pictures (roster), for the faces of their messages and quotes.
    val agentPictures = rememberAgentPictures(container.api, roomId, container.me.agentsChanged)
    androidx.compose.runtime.CompositionLocalProvider(LocalRichEnv provides rich, LocalChatModel provides model, LocalAgentPictures provides agentPictures) {
        Column(
            modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                // composer.keyboard-inset: the host's Scaffold already pads the nav bar.
                .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
        ) {
            // A room archived for everyone (web RoomScene `archived`): who and when on top, with Restaurar.
            state.archived?.let { ArchivedBanner(it, state.me, state.names, archivedRestore) }
            // ds-aviso: the room's snackbar and chip sit above the composer, which starts where the messages end.
            val composerTop = LocalComposerTop.current
            DisposableEffect(composerTop) { onDispose { composerTop?.value = null } }
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .then(if (composerTop != null) Modifier.onGloballyPositioned { composerTop.value = it.positionInWindow().y + it.size.height } else Modifier),
            ) {
                if (cover != null) {
                    // Over the messages, which stay as they are underneath (the list keeps its place for the way back).
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).zIndex(1f)) { cover() }
                }
                if (!state.loaded) {
                    Skeleton()
                } else {
                    // The unread line goes over the first row from its message on (web Chat.svelte `unreadAt`).
                    val unreadAt = remember(items, divider) {
                        divider?.let { d -> (items.lastOrNull { it is TimelineItem.Line && it.message.id >= d } as? TimelineItem.Line)?.message?.id }
                    }
                    val unreadCount = remember(roomMessages, divider, state.me) {
                        divider?.let { NewMessages.unreadCount(roomMessages, it, state.me) }
                    }
                    LazyColumn(
                        Modifier.fillMaxSize().testTag(A11y.Room.TIMELINE),
                        state = listState,
                        reverseLayout = true,
                        // room-shell.phone-layout: 24 under the last message, less what it hangs there (faces, its chips' touch).
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            bottom = if (working.isNotEmpty()) {
                                0.dp
                            } else {
                                val last = items.firstOrNull() as? TimelineItem.Line
                                (RoomLayout.listEnd - (last?.let { hangBelow(it.message, footers[it.message.id]) } ?: 0.dp)).coerceAtLeast(0.dp)
                            },
                        ),
                    ) {
                        if (working.isNotEmpty()) {
                            item(key = "working") { WorkingCard(working, workers, doingNow) }
                        }
                        state.epic(thread)?.prod?.let { prod ->
                            item(key = "prod") { ProductionBanner(prod, state.epic(thread)!!, messages, state.me) }
                        }
                        // A done broadcast names its recipient (web broadcastDoneLine); the list is reversed, so it is
                        // drawn above the deploy's card.
                        state.epic(thread)?.takeIf { thread != MAIN_THREAD && Broadcast.doneBy(it) != null }?.let { epic ->
                            item(key = "broadcast-end") { BroadcastDoneLine(state, epic) }
                        }
                        if (messages.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    stringResource(R.string.chat_empty),
                                    Modifier.fillMaxWidth().padding(top = 40.dp).testTag(A11y.Chat.EMPTY),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                        itemsIndexed(items, key = { _, it -> it.key }, contentType = { _, it -> it::class }) { index, item ->
                            // The list is reversed: the line drawn above this one is the next item.
                            val above = items.getOrNull(index + 1) as? TimelineItem.Line
                            val hung = above?.let { hangBelow(it.message, footers[it.message.id]) } ?: 0.dp
                            // The others slide to make room for a new one (no jump).
                            Column(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                            when (item) {
                                is TimelineItem.Day -> DaySeparator(item.ts, now, hung)
                                is TimelineItem.Line -> {
                                    val id = item.message.id
                                    if (id == unreadAt && unreadCount != null) UnreadDivider(unreadCount)
                                    val since = arrivedAfter
                                    val outgoing = if (Outbox.isOutgoing(item.message)) ui.outbox.firstOrNull { it.clientId == item.message.clientId } else null
                                    outgoing?.let { o -> SideEffect { sentHere += o.clientId } }
                                    val fresh = remember(id) {
                                        outgoing == null && since != null && id > since && id !in arrived &&
                                            item.message.clientId !in sentHere &&
                                            System.currentTimeMillis() - item.message.ts < ARRIVING_MS
                                    }
                                    if (since != null && id > since) SideEffect { arrived += id }
                                    if (outgoing != null) {
                                        OutgoingRow(outgoing, onRetry = { model.retry(it) }, onDiscard = { model.discard(it) }) {
                                            MessageRow(
                                                state = state,
                                                message = item.message,
                                                grouped = item.grouped,
                                                runs = item.runs,
                                                focused = false,
                                                selecting = false,
                                                selected = false,
                                                now = now,
                                                actions = pendingActions,
                                                above = hung,
                                            )
                                        }
                                    } else Arriving(fresh, reduced) {
                                        MessageRow(
                                            state = state,
                                            message = item.message,
                                            grouped = item.grouped,
                                            runs = item.runs,
                                            focused = lit == id,
                                            attention = attention[id],
                                            selecting = ui.selecting,
                                            selected = id in ui.selected,
                                            now = now,
                                            actions = rowActions,
                                            footer = item.system?.let { Footers.system(it, footers) } ?: footers[id],
                                            above = hung,
                                            revealRequest = if (revealTarget == id) revealRequest else 0,
                                            system = item.system,
                                        )
                                    }
                                }
                            }
                            }
                        }
                        // A broadcast's thread (web BroadcastCard): what it asks of whom, and its recipient's
                        // Feito/Ciente, above its lines.
                        state.epic(thread)?.takeIf { it.broadcast != null && thread != MAIN_THREAD }?.let { epic ->
                            item(key = "broadcast-card") { BroadcastCard(state, epic) { model.markBroadcastDone(thread) } }
                        }
                        if (state.hasOlder(thread)) {
                            item(key = "older") {
                                Box(Modifier.fillMaxWidth().padding(8.dp).testTag(A11y.Chat.OLDER), contentAlignment = Alignment.Center) {
                                    if (loadingOlder || messages.isNotEmpty()) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                    // chat.day-pill: the day of the topmost message in view while you scroll, over the list.
                    DayPillOverlay(listState, items, now, Modifier.align(Alignment.TopCenter))
                    val below = if (pinned) 0 else NewMessages.countBelow(roomMessages, leftAt, state.me)
                    JumpButtons(
                        latest = NewMessages.showsLatest(pinned, below, far),
                        count = below,
                        mentions = mentionIds.size,
                        onLatest = {
                            moved = true
                            pin()
                            // decocms/chat#1500 (web surface.ts end()): a glide to the newest message; from more than
                            // two chat heights up, at once to one height above it first. Reduced motion: at once.
                            // Pinned meanwhile, a new line re-aims the glide at the new end (the newest effect above
                            // animates too), so nothing cuts it into a snap.
                            scope.launch {
                                if (reduced) {
                                    listState.scrollToItem(0)
                                    return@launch
                                }
                                val info = listState.layoutInfo
                                val shown = info.visibleItemsInfo
                                val average = if (shown.isEmpty()) 0f else shown.sumOf { it.size }.toFloat() / shown.size
                                val distance = NewMessages.distanceFromBottom(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, average)
                                NewMessages.glideJump(distance, info.viewportSize.height)?.let { listState.scrollToItem(0, it) }
                                listState.animateScrollToItem(0)
                            }
                        },
                        onMention = {
                            // An earlier unread mention may be in a page not loaded yet (between the read point and
                            // the oldest loaded message): load older pages until that gap closes, then jump.
                            scope.launch {
                                var pages = 0
                                while (pages < 20 && NewMessages.needsOlder(
                                        session.state.value.messages(thread).firstOrNull()?.id, mentionFrom, session.state.value.hasOlder(thread),
                                    )
                                ) {
                                    val before = session.state.value.messages(thread).firstOrNull()?.id
                                    model.loadOlder()
                                    withTimeoutOrNull(8_000) { session.loadingOlder.first { !it } }
                                    if (session.state.value.messages(thread).firstOrNull()?.id == before) break
                                    pages++
                                }
                                if (pages > 0) withFrameNanos { }
                                currentMentions.firstOrNull()?.let { id ->
                                    passed = passed + id
                                    scrollTo(id)
                                }
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = Spacing.lg, bottom = Spacing.lg),
                    )
                }
            }
            if (ui.selecting) {
                SelectionBar(
                    count = ui.selected.size,
                    onCancel = { model.stopSelecting() },
                    onCopy = {
                        copy(context, Forwarding.copyText(model.selection()) { m -> state.name(m) { a, p -> of.format(a, p) } })
                        model.notify(ChatNotice.Copied)
                    },
                    onForward = { forwarding = model.selection() },
                )
            } else if (receiveOnly) {
                Text(
                    stringResource(R.string.chat_receive_only),
                    Modifier.fillMaxWidth().padding(Spacing.lg),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else if (state.archived != null) {
                ArchivedComposer(archivedRestore)
            } else if (smartComposer == InboxChat.Composer.Off) {
                AgentOffBar(onTurnOn = { roomActions?.openPane(InboxAgentsPane.id) })
            } else if (composerAsks.isNotEmpty() && !ui.typingAnswer) {
                ComposerAskCard(model, ui, composerAsks)
            } else if (waitHere != null && waitOpen) {
                ComposerWaitCard(
                    waitHere, busy = waitBusy,
                    onAction = { action ->
                        when (val effect = action.effect) {
                            WaitDone.Effect.Compose -> {
                                waitOpen = false
                                WaitDone.messageId(waitHere)?.let { id -> state.byId[id]?.takeUnless { it.deleted }?.let { model.reply(id) } }
                                runCatching { composerFocus.requestFocus() }
                            }
                            is WaitDone.Effect.Resolve -> {
                                waitOpen = false
                                container.me.doneWait(roomId, thread, waitHere.ref)
                            }
                            is WaitDone.Effect.Command -> scope.launch {
                                waitBusy = true
                                val ok = model.command(effect.method, buildJsonObject { effect.params.forEach { (k, v) -> put(k, v) } })
                                waitBusy = false
                                // A command did it (Aprovar): hidden until /api/me has it gone (web resolved "done").
                                if (ok) { waitOpen = false; container.me.hideWait(roomId, waitHere.ref).settle(true) }
                            }
                            // Pedir ajuste opens the card's own field (onPost sends it); Depois folds it to its chip.
                            is WaitDone.Effect.Adjust -> Unit
                            WaitDone.Effect.Fold -> { waitOpen = false }
                        }
                    },
                    onClose = { waitOpen = false },
                    // "Pedido de ok": Pedir ajuste and Pedir o link post in the thread, as a reply to the agent's post
                    // (its `about.msg`) so the agent gets it; Pedir ajuste then sends the task back to doing.
                    onPost = { text, then ->
                        scope.launch {
                            waitBusy = true
                            val to = ReviewAsk.of(waitHere.about).msg
                            var ok = model.command("msg", buildJsonObject {
                                put("thread", waitHere.thread ?: MAIN_THREAD)
                                put("text", text)
                                put("files", kotlinx.serialization.json.JsonArray(emptyList()))
                                if (to != null) put("reply_to", to)
                                put("client_id", java.util.UUID.randomUUID().toString())
                                put("sent_via", SentVia.ANDROID)
                            })
                            if (ok && then != null) {
                                ok = model.command(then.method, buildJsonObject { then.params.forEach { (k, v) -> put(k, v) } })
                                if (ok) { waitOpen = false; container.me.hideWait(roomId, waitHere.ref).settle(true) }
                            }
                            waitBusy = false
                        }
                    },
                    onLink = stableOnLink,
                )
            } else {
                val answering = composerAsks.firstOrNull { it.id == ui.answering }?.takeIf { ui.typingAnswer }
                BackHandler(enabled = answering != null) { model.backToAsk() }
                val origin = container.api.origin.toString().trimEnd('/')
                RoomComposer(
                    model, ui, state, thread, roomId, composerFocus,
                    placeholder = (smartComposer as? InboxChat.Composer.On)?.let { stringResource(R.string.inbox_agent_talk, it.name) },
                    above = {
                        answering?.let { ComposerAskPill(model, it, composerAsks.size) }
                            ?: waitHere?.let { ComposerWaitPill(it, reviews = waitsHere.count { w -> WaitDone.kind(w.ref) == 't' }) { waitOpen = true } }
                        if (done?.room == roomId) DoneUndoRow(onUndo = container.me::undoDone)
                        // onboarding.welcome-chat: the welcome's end in the room it turned into (web WelcomeLanding).
                        cx.deco.android.features.welcome.WelcomeLandingCard(
                            roomId = roomId,
                            link = "$origin/b/$roomId",
                            name = (container.me.state.value.me?.name ?: "").split(" ").firstOrNull().orEmpty(),
                            messages = state.messages(cx.deco.android.core.chat.MAIN_THREAD),
                            onInvite = { roomActions?.openPane(cx.deco.android.features.room.PeoplePane.id) },
                            onConnect = { roomActions?.openPane(cx.deco.android.features.agents.AgentsPane.id) },
                            writeDoc = { text -> model.command("doc", kotlinx.serialization.json.buildJsonObject { put("text", text) }) },
                        )
                        OrphanDrafts(
                            remember(ui.drafts, state.epics, state.loaded) { Drafts.orphans(ui.drafts, state) },
                            onCopied = { model.notify(ChatNotice.Copied) },
                            onDiscard = { model.discardDraft(it) },
                        )
                    },
                )
            }
        }
    }

    actionsFor?.let { message ->
        MessageActionsSheet(
            message = message,
            actions = messageActions(message, model, state, thread, context, origin.toString().trimEnd('/'), roomId,
                onEdit = { model.startEditing(message); runCatching { composerFocus.requestFocus() } },
                onDelete = { deleting = message },
                onReply = rowActions.onReply?.let { reply -> { reply(message) } },
                newThreadTitle = stringResource(R.string.chat_new_thread),
                copied = { model.notify(ChatNotice.Copied) },
                onSelect = { model.startSelecting(message.id) },
                onForward = { forwarding = listOf(message) },
            ),
            onReact = { model.react(message.id, it) },
            onMoreEmoji = { actionsFor = null; emojiFor = message; showEmoji = true },
            onDismiss = { actionsFor = null },
        )
    }
    deleting?.let { message -> DeleteDialog(onConfirm = { model.delete(message) }, onDismiss = { deleting = null }) }
    ui.history?.let { (_, versions) -> HistorySheet(versions, state) { model.closeHistory() } }
    viewing?.let { file -> FileViewer(roomId, file, state.files, onClose = { viewing = null }) }
    // profile.person-card: a tap on a face opens their card; "Ver perfil" goes to the profile.
    agentCard?.let { m ->
        val agentName = m.agentName ?: return@let
        val cardScope = rememberCoroutineScope()
        val agents by androidx.compose.runtime.produceState<cx.deco.android.core.chat.AgentsRoom?>(null, roomId, m.id) {
            value = runCatching { container.api.agentsRoom(roomId) }.getOrNull()
        }
        val live = remember(agents, state.acks, state.byId) {
            cx.deco.android.features.account.AgentLive.of(agents, state.acks, state.byId, state.me, System.currentTimeMillis(), m.author, agentName)
        }
        cx.deco.android.features.account.AgentCardSheet(
            owner = m.author,
            name = agentName,
            kind = m.agentKind ?: m.via,
            live = live,
            onOwner = { agentCard = null; person = m.author },
            onOpenTask = { msg, t -> agentCard = null; model.open(t); session.focus.value = msg },
            onToggle = live?.id?.takeIf { m.author == state.me }?.let { id ->
                { on: Boolean -> cardScope.launch { runCatching { container.api.setDelivery(roomId, on, agent = id) } } }
            },
            onDismiss = { agentCard = null },
        )
    }
    person?.let { who ->
        val bot = cx.deco.android.core.chat.RoomBot.idOf(who)
        if (bot != null) {
            cx.deco.android.features.account.BotCardSheet(
                roomId, bot, state.displayName(who), onDismiss = { person = null },
                onManage = roomActions?.let { actions ->
                    {
                        person = null
                        cx.deco.android.features.room.Bots.reveal.value = bot
                        actions.openPane(cx.deco.android.features.room.PeoplePane.id)
                    }
                },
            )
        } else {
            PersonCardSheet(who, onOpenProfile = { person = null; navigator?.openProfile(it) }, onDismiss = { person = null })
        }
    }
    if (showEmoji) {
        EmojiPicker(
            onPick = { emoji -> emojiFor?.let { model.react(it.id, emoji) } ?: model.append(emoji) },
            onDismiss = { showEmoji = false; emojiFor = null },
        )
    }
    forwarding?.let { picked ->
        val place = state.epic(thread)?.let { "${state.title} › ${it.title}" } ?: state.title
        ForwardSheet(
            fromRoom = roomId,
            place = place,
            messages = picked,
            name = { m -> state.name(m) { a, p -> of.format(a, p) } },
            onSent = { room ->
                forwarding = null
                model.stopSelecting()
                model.notify(ChatNotice.Forwarded(room))
            },
            onDismiss = { forwarding = null },
        )
    }
}

/** Who you are and the names behind ids, for chips and mentions. iOS: `RoomView.richContext`. */
fun richContext(state: RoomState, roomId: String): RichContext {
    val me = buildSet {
        state.me?.let { email ->
            add(email.substringBefore('@').lowercase())
            state.displayName(email).split(' ').firstOrNull()?.takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
            state.handles[email]?.let { add(it.lowercase()) }
        }
    }
    return RichContext(
        me = me,
        files = state.files.associate { it.id to it.name },
        threads = state.epics.associate { it.id to it.title },
        rooms = mapOf(roomId to state.title),
        links = LinkResolution.local(roomId, isDm = roomId.startsWith("dm"), state.epics, state::displayName),
    )
}

/** composer.app-reference: what an app cited, as chips above the field; × = "Remover trecho". */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun QuoteChips(quotes: List<AppQuote>, onRemove: (Int) -> Unit) {
    if (quotes.isEmpty()) return
    val remove = stringResource(R.string.chat_quote_remove)
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag(A11y.Chat.APP_QUOTES),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        quotes.forEachIndexed { i, quote ->
            androidx.compose.material3.InputChip(
                selected = false,
                onClick = {},
                label = { Text(quote.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                trailingIcon = {
                    IconButton(onClick = { onRemove(i) }, modifier = Modifier.size(cx.deco.android.core.ui.ControlSize.chip).testTag(A11y.Chat.appQuoteRemove(i))) {
                        Icon(painterResource(R.drawable.ic_chat_close), contentDescription = "$remove: ${quote.label}", modifier = Modifier.size(IconSize.sm))
                    }
                },
                modifier = Modifier.testTag(A11y.Chat.appQuote(i)),
            )
        }
    }
}

/** composer.dictation: "Ouvindo…" above the composer while the mic is on, with "Descartar ditado". */
@Composable
internal fun Listening(onDiscard: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp).testTag(A11y.Chat.LISTENING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
        Text(
            stringResource(R.string.chat_dictate_listening),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        TextButton(onClick = onDiscard, modifier = Modifier.testTag(A11y.Chat.DISCARD_DICTATION)) {
            Text(stringResource(R.string.chat_dictate_discard))
        }
    }
}

fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("deco.chat", text))
}

private fun messageActions(
    message: Message,
    model: ChatModel,
    state: RoomState,
    thread: String,
    context: Context,
    origin: String,
    roomId: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReply: (() -> Unit)?,
    newThreadTitle: String,
    copied: () -> Unit,
    onSelect: () -> Unit,
    onForward: () -> Unit,
): List<MessageAction> = buildList {
    if (onReply != null) add(MessageAction(R.drawable.ic_chat_reply, R.string.chat_action_reply, A11y.Chat.ACTION_REPLY, run = onReply))
    add(MessageAction(R.drawable.ic_chat_copy, R.string.chat_action_copy, A11y.Chat.ACTION_COPY) { copy(context, message.text); copied() })
    add(MessageAction(R.drawable.ic_chat_link, R.string.chat_action_link, A11y.Chat.ACTION_LINK) { copy(context, "$origin/b/$roomId#m${message.id}"); copied() })
    if (onReply != null && thread == MAIN_THREAD && state.epics.none { it.fromMsg == message.id } && !message.deleted) {
        add(MessageAction(R.drawable.ic_chat_thread, R.string.chat_action_thread, A11y.Chat.ACTION_THREAD) { model.createThread(message, newThreadTitle) })
    }
    add(MessageAction(R.drawable.ic_chat_select, R.string.chat_action_select, A11y.Chat.ACTION_SELECT, run = onSelect))
    if (!message.deleted) add(MessageAction(R.drawable.ic_chat_forward, R.string.chat_action_forward, A11y.Chat.ACTION_FORWARD, run = onForward))
    if (onReply != null && (message.edited || message.deleted)) {
        add(MessageAction(R.drawable.ic_chat_history, R.string.chat_action_history, A11y.Interactive.ACTION_HISTORY) { model.askHistory(message) })
    }
    if (onReply != null && model.isMine(message) && !message.deleted) {
        add(MessageAction(R.drawable.ic_chat_edit, R.string.chat_action_edit, A11y.Chat.ACTION_EDIT, run = onEdit))
    }
    if (onReply != null && model.canDelete(message)) {
        add(MessageAction(R.drawable.ic_chat_delete, R.string.chat_action_delete, A11y.Chat.ACTION_DELETE, destructive = true, run = onDelete))
    }
}

/** chat.production: the thread's deploy stage at its end. */
@Composable
private fun ProductionBanner(prod: Epic.Production, epic: Epic, messages: List<Message>, me: String?) {
    val changedSince = !epic.isDone && messages.any { it.author == me && it.ts > (prod.at ?: Double.MAX_VALUE) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(14.dp).background(MaterialTheme.colorScheme.surfaceVariant, Radius.cardShape).padding(12.dp)
            .testTag(A11y.Interactive.PRODUCTION),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            prod.stage == "verified" -> Text(stringResource(R.string.chat_prod_verified), fontWeight = FontWeight.SemiBold, color = DecoColors.success)
            changedSince -> {
                Text(stringResource(R.string.chat_prod_changed), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.chat_prod_changed_note), style = MaterialTheme.typography.labelMedium)
            }
            else -> {
                Text(stringResource(R.string.chat_prod_live), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.chat_prod_live_note), style = MaterialTheme.typography.labelMedium, color = muted)
            }
        }
        prod.note?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = muted) }
    }
}

/** room-shell.skeleton: the room's shape while it loads. */
@Composable
private fun Skeleton() {
    val description = stringResource(R.string.chat_loading)
    val muted = cx.deco.android.designsystem.skeletonColor()
    // The messages' shape (room-shell.phone-layout), so nothing moves when the room arrives.
    Column(
        Modifier.fillMaxSize().padding(horizontal = RoomLayout.messageInset, vertical = RoomLayout.groupTop)
            .semantics { contentDescription = description }.testTag(A11y.Chat.SKELETON),
        verticalArrangement = Arrangement.spacedBy(RoomLayout.groupTop),
    ) {
        val stacked = stackedMessages()
        listOf(220, 160, 260, 120, 200, 240).forEachIndexed { i, width ->
            val name = @Composable { Box(Modifier.width(90.dp).height(11.dp).background(muted, RoundedCornerShape(cx.deco.android.designsystem.Atoms.SKELETON_RADIUS))) }
            val text = @Composable {
                Box(Modifier.width(width.dp).height(13.dp).background(muted, RoundedCornerShape(cx.deco.android.designsystem.Atoms.SKELETON_RADIUS)))
                if (i % 2 == 0) Box(Modifier.width(140.dp).height(13.dp).background(muted, RoundedCornerShape(cx.deco.android.designsystem.Atoms.SKELETON_RADIUS)))
            }
            if (stacked) {
                // A phone: the small face on the name line, the text under it at the inset (MessageRow's stacked row).
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RoomLayout.stackedFaceGap)) {
                        Box(Modifier.size(RoomLayout.stackedFace).background(muted, CircleShape))
                        name()
                    }
                    text()
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(RoomLayout.faceGap)) {
                    Box(Modifier.size(AvatarSize.message).background(muted, CircleShape))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        name()
                        text()
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

/** How fresh a message must be to grow in: the room's own resume burst (older messages) stays still. */
private const val ARRIVING_MS = 20_000L

/** chat.messages (web #754): a new message grows from no height, fades and scales in; the others slide. */
@Composable
private fun Arriving(fresh: Boolean, reduced: Boolean, content: @Composable () -> Unit) {
    if (!fresh) {
        content()
        return
    }
    val visible = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    LaunchedEffect(Unit) { visible.targetState = true }
    androidx.compose.animation.AnimatedVisibility(visibleState = visible, enter = cx.deco.android.designsystem.Motion.arrive(reduced)) {
        content()
    }
}

/**
 * chat.optimistic-send (web Message.svelte `outgoing`): an unsent message of yours, dimmed until the room's copy takes
 * its place (no "enviando…" text). One that did not go says "Não enviada" with Tentar de novo (the same client id) and
 * Apagar.
 */
@Composable
internal fun OutgoingRow(item: Outbox.Item, onRetry: (String) -> Unit, onDiscard: (String) -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.testTag(A11y.Chat.OUTGOING)) {
        Box(Modifier.alpha(0.5f)) { content() }
        if (item.failed) {
            Row(
                Modifier.fillMaxWidth().padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide).testTag(A11y.Chat.NOT_SENT),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                // ds-aviso: the alert icon, not a "⚠" glyph; Apagar quiet (muted), Tentar de novo the one to press.
                Icon(
                    painterResource(R.drawable.ic_room_alert_circle), null,
                    Modifier.padding(end = Spacing.xs).size(IconSize.xs), tint = cx.deco.android.designsystem.DecoColors.destructiveText,
                )
                Text(
                    stringResource(R.string.chat_not_sent),
                    style = MaterialTheme.typography.labelSmall,
                    color = cx.deco.android.designsystem.DecoColors.destructiveText,
                )
                TextButton(onClick = { onRetry(item.clientId) }, modifier = Modifier.testTag(A11y.Chat.RESEND)) {
                    Text(stringResource(R.string.chat_try_again), style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = { onDiscard(item.clientId) }, modifier = Modifier.testTag(A11y.Chat.DISCARD_UNSENT)) {
                    Text(stringResource(R.string.chat_delete), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * inbox.agent-off-composer (web SmartComposer): in your Inbox with no agent of yours on, a quiet bar in the composer's
 * place: "Ligue seu agent para conversar aqui", that the notices and the summary arrive anyway, and "Ligar", which
 * opens the Inbox's agents (the same way in as the bar's ✦).
 */
@Composable
private fun AgentOffBar(onTurnOn: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth()
            .padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide, top = RoomLayout.composerTop, bottom = RoomLayout.composerBottom)
            .clip(RoundedCornerShape(RoomLayout.fieldCorner))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(RoomLayout.fieldCorner))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(horizontal = Spacing.lg, vertical = 10.dp)
            .testTag(A11y.Chat.AGENT_OFF),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.inbox_agent_off_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.inbox_agent_off_line), style = MaterialTheme.typography.labelSmall, color = muted)
        }
        OutlinedButton(onClick = onTurnOn, Modifier.testTag(A11y.Chat.AGENT_OFF_ON)) { Text(stringResource(R.string.inbox_agent_off_on)) }
    }
}
