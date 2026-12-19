package cx.deco.android.features.chat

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
import android.widget.Toast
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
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
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Attachment
import cx.deco.android.features.files.FileViewer
import cx.deco.android.features.files.FilesModel
import cx.deco.android.features.files.FilesPane
import cx.deco.android.features.files.RoomUploads
import cx.deco.android.features.room.LocalRoomActions
import androidx.compose.ui.platform.LocalResources
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.account.PersonCardSheet
import cx.deco.android.core.LocalRoomSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.net.URI
import java.time.ZoneId
import androidx.activity.compose.BackHandler
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
fun ChatPane(roomId: String, threadId: String, modifier: Modifier = Modifier) {
    val receiveOnly = isChatChannelId(roomId)
    val session = LocalRoomSession.current ?: return
    val container = LocalAppContainer.current
    // inbox.agent-off-composer: in your Inbox the composer follows your agents there (web SmartComposer), read by the
    // same model as the agents' pane (switching one there changes the composer here) and again as who is here changes.
    val smartInbox = isSmartInboxId(roomId)
    val inboxAgents = if (smartInbox) viewModel(key = "inboxAgents/$roomId") { InboxAgentsModel(container.api, roomId) } else null
    val inboxAgentsState = inboxAgents?.state?.collectAsStateWithLifecycle()?.value
    val model: ChatModel = viewModel(key = "chat:$roomId") { ChatModel(SessionRoom(session, container.api), onSent = container.me::sent) }
    LaunchedEffect(threadId) { model.open(threadId) }

    val state by model.state.collectAsStateWithLifecycle()
    val thread by model.thread.collectAsStateWithLifecycle()
    LaunchedEffect(inboxAgents, state.online) { inboxAgents?.load() }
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
    var emojiFor by remember { mutableStateOf<Message?>(null) }
    var showEmoji by remember { mutableStateOf(false) }
    var showPoll by remember { mutableStateOf(false) }
    var forwarding by remember { mutableStateOf<List<Message>?>(null) }
    val pickers = rememberPickers { uris, photos ->
        scope.launch {
            uris.forEachIndexed { i, uri ->
                // composer.attachments: the room's types and sizes (features/files RoomUploads), so a .md isn't sent as octet-stream.
                try {
                    val picked = RoomUploads.read(context, uri)
                    model.attach(picked.bytes, picked.name, picked.type)
                } catch (e: RoomUploads.Rejected.Size) {
                    model.notify(ChatNotice.TooBig(e.name))
                } catch (e: RoomUploads.Rejected.Type) {
                    model.notify(ChatNotice.Failed(resources.getString(R.string.files_type_refused, e.name)))
                } catch (e: java.io.IOException) {
                    model.notify(ChatNotice.Failed(e.message ?: (if (photos) "foto-${i + 1}" else "arquivo-${i + 1}")))
                }
            }
        }
    }
    // composer.dictation: live into the draft of the thread it started in; a thread switch ends it.
    val dictation = rememberDictationController(
        draft = { model.ui.value.draft(thread) },
        write = { model.setDraft(it, thread) },
        stopped = { model.notify(if (it == DictationStop.Blocked) ChatNotice.MicBlocked else ChatNotice.DictationStopped) },
        unavailable = { model.notify(ChatNotice.NoDictation) },
    )
    LaunchedEffect(thread) { dictation.stop() }
    BackHandler(enabled = dictation.listening) { dictation.stop() }

    val origin = container.api.origin
    val hosts = remember(origin) { setOf("chat.decocms.com", URI(BuildConfig.CHAT_ORIGIN).host ?: "chat.decocms.com") }
    // chat.optimistic-send for reactions: your taps on their way over the room's copy (PendingReactions).
    val roomMessages = remember(state, thread, ui.pendingReactions) {
        PendingReactions.apply(state.messages(thread), ui.pendingReactions, state.me)
    }
    // chat.optimistic-send: your unsent messages at the end, dimmed, until the room's copy takes their place.
    val messages = remember(roomMessages, ui.outbox, thread, state.me) { Outbox.withOutbox(roomMessages, ui.outbox, thread, state.me) }
    val items = remember(messages, state.me) { Timeline.build(messages, state.me, zone).asReversed() }
    val of = stringResource(R.string.chat_agent_of)
    val workers = remember(state, thread, now) { Footers.workers(state, thread, now) { a, p -> of.format(a, p) } }
    val working = remember(state, thread, now) { Footers.working(state, thread, now) }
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

    fun scrollTo(id: Long) {
        val index = indexOf(id)
        if (index < 0) return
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

    val onLink: (String) -> Unit = { url ->
        val link = ChatLink.parse(url, hosts)
        when {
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

    val account by container.me.state.collectAsStateWithLifecycle()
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
    // A new line keeps the end in sight when you were there, and always for your own (chat.scroll-anchor).
    val newest = messages.lastOrNull()
    LaunchedEffect(newest?.id) {
        if (newest == null) return@LaunchedEffect
        if (listState.firstVisibleItemIndex <= 2 || newest.author == state.me) listState.animateScrollToItem(0)
    }
    LaunchedEffect(thread) { if (items.isNotEmpty()) listState.scrollToItem(0) }
    // A link to a message scrolls to it and lights it up.
    LaunchedEffect(focusTarget, state.loaded, items.size) {
        val id = focusTarget ?: return@LaunchedEffect
        if (!state.loaded || indexOf(id) < 0) return@LaunchedEffect
        session.focus.value = null
        scrollTo(id)
    }
    ui.notice?.let { notice ->
        val text = noticeText(notice)
        LaunchedEffect(notice) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            model.dismissNotice()
        }
    }

    val rowActions = remember(model, navigator, receiveOnly, roomActions) {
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
        )
    }
    // An unsent row has no room id yet: nothing to reply to, react to, pick or open a menu on (web: no actions).
    val pendingActions = remember(rowActions) {
        RowActions(
            onReply = null,
            onQuote = rowActions.onQuote,
            onPerson = rowActions.onPerson,
            onThread = {},
            onFile = rowActions.onFile,
            onLongPress = {},
            onReact = { _, _ -> },
            onToggleSelected = {},
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalRichEnv provides rich, LocalChatModel provides model) {
        Column(
            modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                // composer.keyboard-inset: the host's Scaffold already pads the nav bar.
                .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
                // composer.dictation: Esc stops it, as on the web.
                .onPreviewKeyEvent { e ->
                    if (dictation.listening && e.key == Key.Escape && e.type == KeyEventType.KeyDown) {
                        dictation.stop()
                        true
                    } else {
                        false
                    }
                },
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (!state.loaded) {
                    Skeleton()
                } else {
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
                            item(key = "working") { WorkingCard(working, workers) }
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
                            Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                            when (item) {
                                is TimelineItem.Day -> DaySeparator(item.ts, now, hung)
                                is TimelineItem.Line -> {
                                    val id = item.message.id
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
                                            footer = footers[id],
                                            above = hung,
                                            revealRequest = if (revealTarget == id) revealRequest else 0,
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
            } else if (smartComposer == InboxChat.Composer.Off) {
                AgentOffBar(onTurnOn = { roomActions?.openPane(InboxAgentsPane.id) })
            } else {
                val origin = container.api.origin.toString().trimEnd('/')
                val emojiLabel = stringResource(R.string.chat_emoji)
                val dictateLabel = stringResource(R.string.chat_dictate)
                Composer(
                    model, ui, state, thread, composerFocus,
                    listening = dictation.listening,
                    placeholder = (smartComposer as? InboxChat.Composer.On)?.let { stringResource(R.string.inbox_agent_talk, it.name) },
                    slots = ComposerSlots(
                        above = {
                            if (dictation.listening) Listening(onDiscard = dictation::discard)
                            OrphanDrafts(
                                remember(ui.drafts, state.epics, state.loaded) { Drafts.orphans(ui.drafts, state) },
                                onCopied = { model.notify(ChatNotice.Copied) },
                                onDiscard = { model.discardDraft(it) },
                            )
                            MentionSuggestions(model, state, ui.draft(thread), origin, roomId)
                            // composer.mark-done is gone, as on the web (ComposerAsk.svelte has no done mode, decocms/chat#954):
                            // a thread is closed from its menu / status ("Marcar como feita").
                            AttachmentCards(ui) { model.detach(it) }
                            QuoteChips(ui.quotes[thread].orEmpty()) { model.removeQuote(it) }
                        },
                        leading = { AttachButton(onPhotos = pickers.photos, onFiles = pickers.files, onPoll = { showPoll = true }) },
                        trailing = {
                            RoundControl(
                                onClick = { emojiFor = null; showEmoji = true },
                                label = emojiLabel,
                                modifier = Modifier.testTag(A11y.Chat.EMOJI),
                            ) { Icon(painterResource(R.drawable.ic_chat_emoji), null, Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        },
                        dictate = {
                            val stopLabel = stringResource(R.string.chat_dictate_stop)
                            RoundControl(
                                onClick = dictation::toggle,
                                label = if (dictation.listening) stopLabel else dictateLabel,
                                modifier = Modifier.testTag(A11y.Chat.DICTATE),
                                background = if (dictation.listening) MaterialTheme.colorScheme.error else Color.Transparent,
                            ) {
                                if (dictation.listening) {
                                    Icon(painterResource(R.drawable.ic_chat_stop), null, Modifier.size(IconSize.sm), tint = Color.White)
                                } else {
                                    Icon(painterResource(R.drawable.ic_chat_mic), null, Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                    ),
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
    person?.let { who ->
        PersonCardSheet(who, onOpenProfile = { person = null; navigator?.openProfile(it) }, onDismiss = { person = null })
    }
    if (showEmoji) {
        EmojiPicker(
            onPick = { emoji -> emojiFor?.let { model.react(it.id, emoji) } ?: model.append(emoji) },
            onDismiss = { showEmoji = false; emojiFor = null },
        )
    }
    if (showPoll) PollCreateSheet(onPost = { q, options, multi -> model.createPoll(q, options, multi) }, onDismiss = { showPoll = false })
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
    )
}

/** composer.app-reference: what an app cited, as chips above the field; × = "Remover trecho". */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun QuoteChips(quotes: List<AppQuote>, onRemove: (Int) -> Unit) {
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
private fun Listening(onDiscard: () -> Unit) {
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
    val muted = MaterialTheme.colorScheme.surfaceVariant
    // The messages' shape (room-shell.phone-layout), so nothing moves when the room arrives.
    Column(
        Modifier.fillMaxSize().padding(horizontal = RoomLayout.messageInset, vertical = RoomLayout.groupTop)
            .semantics { contentDescription = description }.testTag(A11y.Chat.SKELETON),
        verticalArrangement = Arrangement.spacedBy(RoomLayout.groupTop),
    ) {
        val stacked = stackedMessages()
        listOf(220, 160, 260, 120, 200, 240).forEachIndexed { i, width ->
            val name = @Composable { Box(Modifier.width(90.dp).height(11.dp).background(muted, RoundedCornerShape(Radius.xs))) }
            val text = @Composable {
                Box(Modifier.width(width.dp).height(13.dp).background(muted, RoundedCornerShape(Radius.xs)))
                if (i % 2 == 0) Box(Modifier.width(140.dp).height(13.dp).background(muted, RoundedCornerShape(Radius.xs)))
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
private fun OutgoingRow(item: Outbox.Item, onRetry: (String) -> Unit, onDiscard: (String) -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.testTag(A11y.Chat.OUTGOING)) {
        Box(Modifier.alpha(0.5f)) { content() }
        if (item.failed) {
            Row(
                Modifier.fillMaxWidth().padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide).testTag(A11y.Chat.NOT_SENT),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    "⚠ " + stringResource(R.string.chat_not_sent),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { onRetry(item.clientId) }, modifier = Modifier.testTag(A11y.Chat.RESEND)) {
                    Text(stringResource(R.string.chat_try_again), style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = { onDiscard(item.clientId) }, modifier = Modifier.testTag(A11y.Chat.DISCARD_UNSENT)) {
                    Text(stringResource(R.string.chat_delete), style = MaterialTheme.typography.labelSmall)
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
