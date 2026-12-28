package cx.deco.android.features.chat

import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.ChatImages
import cx.deco.android.core.ui.LocalChatOrigin
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.IconSize
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import cx.deco.android.core.ui.TouchSize
import cx.deco.android.designsystem.decoDark
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import cx.deco.android.core.ui.AgentFace
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.glyph
import cx.deco.android.core.ui.stackedMessages
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.designsystem.Motion
import cx.deco.android.designsystem.RoomColors
import cx.deco.android.designsystem.rememberReducedMotion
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
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.hideFromAccessibility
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
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.BroadcastTrack
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Tweets
import cx.deco.android.features.linkpreview.TweetCard
import cx.deco.android.core.chat.RoomBot
import cx.deco.android.core.chat.InboxChat
import cx.deco.android.core.chat.isSmartInboxId
import cx.deco.android.features.home.InboxBriefView
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SentVia
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.ChatMark
import cx.deco.android.features.room.RoomActions
import cx.deco.android.features.room.ThreadActions
import cx.deco.android.features.room.ThreadCard
import cx.deco.android.features.room.ThreadCardMenu
import cx.deco.android.features.room.ThreadCardInfo
import cx.deco.android.features.room.ThreadCardNews
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.ui.RelativeTime
import kotlin.math.roundToInt

/** What a message row can ask of the screen around it. */
class RowActions(
    val onReply: ((Message) -> Unit)?,
    val onQuote: (Long) -> Unit,
    val onPerson: (String) -> Unit,
    val onThread: (String) -> Unit,
    val onFile: (Message.File) -> Unit,
    val onLongPress: (Message) -> Unit,
    val onReact: (Message, String) -> Unit,
    val onToggleSelected: (Long) -> Unit,
    /** A broadcast's "Marcar como feito" / "Ciente" from its thread card (ChatModel.markBroadcastDone); false: refused. */
    val onBroadcastDone: (suspend (String) -> Boolean)? = null,
    /** The thread card's menu (web ThreadCards `actions.threadMenu`); null: the cards have none. */
    val threadMenu: RoomActions? = null,
    /** A chip whose toggle the room refused (system.unconfirmed): it shakes (web optimisticReactions `failed`). */
    val shaking: (Long, String) -> Boolean = { _, _ -> false },
    /** profile.agent-card: an agent's face or name opens its own card (web CardPopover `agent`); null: its person's. */
    val onAgent: ((Message) -> Unit)? = null,
    /** "Pedir de novo" / "Ligar <agent>" under your request an agent stopped on; null: the line without a button. */
    val resume: ResumeActions? = null,
)

/** A tap on an author (face or name): a channel bot's card, an agent's card, else the person's (web CardPopover). */
private fun RowActions.openAuthor(message: Message) {
    val agent = onAgent
    if (message.isAgent && !message.isBot && message.agentName != null && agent != null) agent(message) else onPerson(message.author)
}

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
    footer: Footers.Footer? = null,
    above: Dp = 0.dp,
    attention: RowAttention? = null,
    revealRequest: Int = 0,
    system: List<Message>? = null,
) {
    when {
        system != null -> SystemLineRow(state, system, footer, now, above)
        message.tag == "call" -> CallLine(message, state)
        Timeline.isNotice(message) -> NoticeLine(message, runs, above)
        else -> FullRow(state, message, grouped, focused, selecting, selected, now, actions, footer, above, attention, revealRequest)
    }
}

/** chat.call-lines: drawn by features/call (who called, Entrar na call, the ring's Atender/Recusar). */
@Composable
private fun CallLine(message: Message, state: RoomState) = cx.deco.android.features.call.CallLine(message, state)

/** Reminders, @vibe notes, issues: one discreet line (chat.notices). */
@Composable
private fun NoticeLine(message: Message, runs: Int, above: Dp = 0.dp) {
    val text = stripMarkdownForPreview(message.text)
    Text(
        if (runs > 1) stringResource(R.string.chat_notice_runs, text, runs) else text,
        Modifier.fillMaxWidth().padding(start = RoomLayout.messageInset, end = RoomLayout.messageInset, top = (6.dp - above).coerceAtLeast(0.dp), bottom = 6.dp).testTag(A11y.Chat.message(message.id)),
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
    footer: Footers.Footer?,
    above: Dp,
    attention: RowAttention?,
    revealRequest: Int,
) {
    val fold = rememberSaveable(message.id, saver = MessageFoldState.Saver) { MessageFoldState() }
    val foldLabel = stringResource(if (fold.expanded) R.string.chat_collapse_message else R.string.chat_expand_message)
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val threshold = with(density) { 60.dp.toPx() }
    val max = with(density) { 90.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(drag, label = "swipe")
    val highlight = when {
        focused -> focusColor()
        attention == RowAttention.Wait -> DecoColors.warning.copy(alpha = 0.13f)
        attention == RowAttention.Mention -> Color(0xFF6F5FE0).copy(alpha = 0.13f)
        else -> Color.Transparent
    }
    // The chips already there when the row first drew: only a chip that comes later pops (web #760).
    val firstReactions = remember(message.id) { message.reactions.keys.toSet() }
    val reacted = message.reactions.isNotEmpty()
    val faces = footer != null && (footer.readers.isNotEmpty() || footer.passed.isNotEmpty())
    // room-shell.phone-layout: 24 above a new group, 6 above the same person's next one; less what the row above
    // already drew in that gap (its hanging seen faces, its chips' touch area: [hangBelow]).
    val top = ((if (grouped) RoomLayout.followTop else RoomLayout.groupTop) - above).coerceAtLeast(0.dp)
    val stacked = stackedMessages()
    Box(
        Modifier.fillMaxWidth().background(highlight).testTag(A11y.Chat.message(message.id))
            .then(
                if (selecting) {
                    Modifier.clickable { actions.onToggleSelected(message.id) }
                } else {
                    val reply = actions.onReply
                    val swipe = if (reply == null) Modifier else Modifier
                        // Swipe right to reply (chat.swipe-reply); vertical drags still scroll.
                        .pointerInput(message.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (drag >= threshold) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        reply(message)
                                    }
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f },
                            ) { _, amount -> drag = (drag + amount).coerceIn(0f, max) }
                        }
                    swipe.combinedClickable(onClick = { if (!message.deleted) fold.toggle() }, onLongClick = {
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
        Column(
            Modifier.offset { IntOffset(shown.roundToInt(), 0) }
                // 28 from each edge (the list's 16 + the message's 12); 32 more for the checkbox while selecting.
                .padding(start = RoomLayout.messageInset + if (selecting) SELECT_COLUMN else 0.dp, end = RoomLayout.messageInset, top = top),
        ) {
            message.replyTo?.let { QuoteLine(state, message, it, actions, stacked) }
            val parts: @Composable () -> Unit = {
                Body(
                    state, message, actions, fold, selecting, revealRequest, foldLabel,
                    highlight.compositeOver(MaterialTheme.colorScheme.background),
                )
                // room-sidebar.thread-cards: the thread this message started.
                ThreadCardInfo.of(state, message.id)?.let { found ->
                    // room-sidebar.thread-card-news: the N of the thread's unread line, on a thread you follow.
                    val info = found.copy(news = ThreadCardNews.of(state, found.epic, LocalRichEnv.current.context, LocalRoomSession.current?.readPoint, LocalRoomSession.current?.seen(found.epic.id)))
                    // A broadcast's thread has no owner: its sender's face.
                    val owner = info.epic.broadcast?.sender ?: info.epic.owner ?: message.author
                    ThreadCard(
                        info,
                        onOpen = { actions.onThread(info.epic.id) },
                        onBroadcastDone = actions.onBroadcastDone?.let { done -> { done(info.epic.id) } },
                        menu = actions.threadMenu?.let { room ->
                            val id = info.epic.id
                            // web ThreadCards: "Não tenho interesse" and "Deletar thread" only when ThreadMenu would show them.
                            ThreadCardMenu(
                                onCopyLink = { room.copyThreadLink(id) },
                                onDismiss = if (ThreadActions.canDismiss(state, info.epic)) {
                                    { room.dismissThread(id, ThreadActions.dismissSeenId(state, id)) }
                                } else null,
                                onKill = if (ThreadActions.canKill(info.epic, state.me)) {
                                    { room.killThread(id) }
                                } else null,
                                onRename = if (room.canRenameThread(id)) ({ room.renameThread(id) }) else null,
                                onRead = if (room.canMarkRead()) ({ read -> room.setThreadRead(id, read) }) else null,
                                unread = { room.threadUnread(id) },
                            )
                        },
                        onFile = { actions.onFile(Message.File(it.id, it.name, it.type)) },
                        face = { Avatar(owner, state.displayName(owner), size = THREAD_FACE, photoVersion = state.avatars[owner]) },
                    )
                }
                if (footer != null && footer.statuses.isNotEmpty()) {
                    Column(Modifier.testTag(A11y.Interactive.footer(message.id)), verticalArrangement = Arrangement.spacedBy(RoomLayout.parts)) {
                        AckLines(state, message, footer, now, actions.resume)
                    }
                }
                if (reacted) {
                    // One bar under the message (web): reactions on the left, who saw it on the right (chat.receipts).
                    // Its chips are 48 tall to the finger and 24 drawn: the bar is lifted by the 12 above the chips
                    // and keeps the 12 below, which the next row takes off its gap. Under text it hugs the text (web
                    // `mb-0`: the parts' 4 goes too); under an image, choices or a thread card it keeps 8 (`mt-2`).
                    val glue = if (mediaLast(state, message)) RoomLayout.parts - RoomLayout.underMedia else RoomLayout.parts
                    Row(
                        Modifier.fillMaxWidth()
                            .layout { measurable, constraints ->
                                val bar = measurable.measure(constraints)
                                val lift = CHIP_SLACK.roundToPx().coerceAtMost(bar.height / 2) + glue.roundToPx()
                                layout(bar.width, bar.height - lift) { bar.place(0, -lift) }
                            }
                            .heightIn(min = RoomLayout.chip).then(
                            if (footer != null && footer.statuses.isEmpty()) Modifier.testTag(A11y.Interactive.footer(message.id)) else Modifier,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) { Reactions(state, message, actions, firstReactions) }
                        if (faces) SeenFaces(state, message, footer!!, now)
                    }
                }
            }
            if (stacked) {
                // room-shell.phone-layout on a phone (thread c3eb34b6): the face (28) opens the name line and the text
                // goes under it at the inset, the whole width; the same person's next message is its text alone.
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RoomLayout.parts)) {
                    if (!grouped) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RoomLayout.stackedFaceGap)) {
                            AuthorFace(state, message, actions, RoomLayout.stackedFace)
                            AuthorLine(state, message, Modifier.weight(1f, fill = false), actions)
                        }
                    }
                    parts()
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(RoomLayout.faceGap)) {
                    if (grouped) Spacer(Modifier.width(AvatarSize.message)) else AuthorFace(state, message, actions, AvatarSize.message)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(RoomLayout.parts)) {
                        if (!grouped) AuthorLine(state, message, actions = actions)
                        parts()
                    }
                }
            }
            if (!reacted && !faces && footer?.statuses.isNullOrEmpty() && blockLast(message)) {
                // No row under a body that ends in buttons, a card or a poll: keep 8 under it (web `pb-2`), else the
                // same author's next line (0 above it) touches the buttons (deco.chat thread 0f346c0a).
                Spacer(Modifier.height(RoomLayout.underBlock))
            }
            if (faces && !reacted) {
                // Faces only: the same 24 row under the message, right-aligned (web `data-faces-only`); the next
                // message's gap comes after it, so they never touch it. Under media it keeps 8, as the chips.
                if (mediaLast(state, message)) Spacer(Modifier.height(RoomLayout.underMedia))
                Box(
                    Modifier.fillMaxWidth().height(RoomLayout.chip).then(
                        if (footer!!.statuses.isEmpty()) Modifier.testTag(A11y.Interactive.footer(message.id)) else Modifier,
                    ),
                    contentAlignment = Alignment.CenterEnd,
                ) { SeenFaces(state, message, footer, now) }
            }
        }
        if (selecting) {
            Icon(
                painterResource(if (selected) R.drawable.ic_chat_select else R.drawable.ic_chat_circle), null,
                // The 22 circle centred on the face (40, or 28 stacked); beside a run's text, on its first line.
                Modifier.align(Alignment.TopStart).padding(start = RoomLayout.messageInset, top = top + when {
                    grouped -> 2.dp
                    stacked -> 3.dp
                    else -> 10.dp
                }).size(22.dp),
                tint = if (selected) RichColors.link else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The author's face; a tap opens the person's card (profile.person-card). An agent's is its tile. */
@Composable
private fun AuthorFace(state: RoomState, message: Message, actions: RowActions, size: Dp) {
    if (message.author == "ai") {
        val name = authorName(state, message)
        ChatMark(
            size,
            Modifier.clickable(onClickLabel = stringResource(R.string.chat_official_profile)) { actions.onPerson(message.author) }
                .testTag(A11y.Chat.avatar(message.id)).semantics { contentDescription = name },
        )
        return
    }
    if (message.isBot) {
        val name = authorName(state, message)
        val room = LocalRichEnv.current.roomId
        val url = LocalChatOrigin.current?.let { ChatImages.bot(it, room, message) }
        // profile.bot-card: a channel bot's face opens its card (web CardPopover, channelBotId).
        val card = RoomBot.idOf(message.author) != null
        Box(
            Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (card) Modifier.clickable { actions.onPerson(message.author) } else Modifier)
                .testTag(A11y.Chat.avatar(message.id)).semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            Text("⚡", fontSize = (size.value * 0.5f).sp)
            if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
        return
    }
    val name = state.displayName(message.author)
    Box(
        Modifier.size(size).clickable { actions.openAuthor(message) }.testTag(A11y.Chat.avatar(message.id))
            .semantics { contentDescription = name },
    ) {
        if (message.isAgent) {
            AgentFace(
                message.author, name, message.via ?: message.agentName, photoVersion = state.avatars[message.author], size = size,
                picture = message.agentId?.let { LocalAgentPictures.current[it] },
            )
        } else {
            Avatar(message.author, name, size = size, photoVersion = state.avatars[message.author])
        }
    }
}

/** The author's name, as big as the message under it (17/24; only the weight differs, web Message.svelte), and the time. */
@Composable
private fun AuthorLine(state: RoomState, message: Message, modifier: Modifier = Modifier, actions: RowActions? = null) {
    // profile.agent-card / profile.bot-card: the name opens the same card as the face (web CardPopover on the name).
    val tappable = actions != null && message.author != "ai" && (!message.isBot || RoomBot.idOf(message.author) != null)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(RoomLayout.nameTime)) {
        Text(
            authorName(state, message),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
            color = if (message.isAgent && !message.isBot) agentNameColor(message) else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).alignByBaseline()
                .then(if (tappable) Modifier.clickable { actions!!.openAuthor(message) }.testTag("chat.author.${message.id}") else Modifier),
        )
        // "14:21 · via Decochat for Android" (SentVia): an agent's model joins it when the name line shows the
        // agent's @name instead (authorName). With it, name and time share the line.
        if (message.isBot) {
            cx.deco.android.designsystem.BotTag(stringResource(R.string.chat_bot_message), Modifier.align(Alignment.CenterVertically))
        }
        val via = if (message.isBot) null else SentVia.line(message.sentVia, message.via.takeIf { message.isAgent && message.agentName != null })
        Text(
            if (via == null) RelativeTime.clock(message.ts) else "${RelativeTime.clock(message.ts)} · $via",
            (if (via == null) Modifier else Modifier.weight(1f, fill = false)).alignByBaseline(),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        InboxChat.mark(LocalRichEnv.current.roomId, message)?.let { ChatMarkPill(it, Modifier.align(Alignment.CenterVertically)) }
    }
}

/**
 * inbox.chat-room: chat's lines in your Inbox (web Message.svelte chatMark): an official notice has "Aviso oficial"
 * (bell, lime), the summary and chat's other lines "só você vê" (lock, muted), beside the time.
 */
@Composable
private fun ChatMarkPill(mark: InboxChat.Mark, modifier: Modifier = Modifier) {
    val notice = mark == InboxChat.Mark.Notice
    // web Message.svelte: <Badge size="sm" variant="lime"> with the bell, or variant="muted" with the lock.
    cx.deco.android.designsystem.DecoTag(
        stringResource(if (notice) R.string.inbox_chat_mark_notice else R.string.inbox_chat_mark_private),
        modifier.testTag(if (notice) A11y.Chat.MARK_NOTICE else A11y.Chat.MARK_PRIVATE),
        variant = if (notice) cx.deco.android.designsystem.DecoTag.Variant.Lime else cx.deco.android.designsystem.DecoTag.Variant.Muted,
        size = cx.deco.android.designsystem.DecoTag.Size.Sm,
        icon = { Icon(painterResource(if (notice) R.drawable.ic_inbox_bell else R.drawable.ic_room_lock), null, Modifier.size(12.dp)) },
    )
}

/** The checkbox column while selecting (web `pl-11` instead of `pl-3`). */
private val SELECT_COLUMN = 32.dp

/** The thread owner's face on a thread card. */
private val THREAD_FACE = 32.dp

/** A message's highlight when a link or a reply jumps to it (iOS's yellow; on dark the web's `--vb-highlight`). */
@Composable
private fun focusColor(): Color = if (decoDark()) DecoColors.Dark.highlight else Color(0xFFFFE89A).copy(alpha = 0.35f)

/** What a reaction chip gives the finger above and below its drawn 24: (48 − 24) / 2. */
private val CHIP_SLACK = (TouchSize.min - RoomLayout.chip) / 2

/**
 * How much of the gap under [message] it already drew, for the next row to leave out: the touch area under its
 * reaction chips ([CHIP_SLACK]). Seen faces alone sit in a row of their own under it (web `data-faces-only`), not in
 * the gap.
 */
fun hangBelow(message: Message, @Suppress("UNUSED_PARAMETER") footer: Footers.Footer?): Dp = when {
    message.reactions.isNotEmpty() && message.tag != "call" && !Timeline.isNotice(message) -> CHIP_SLACK
    else -> 0.dp
}

/** Whether [message] ends in media (an image or file, choices, a thread card): the row under it keeps 8 (web `mt-2`). */
private fun mediaLast(state: RoomState, message: Message): Boolean =
    ThreadCardInfo.of(state, message.id) != null || (message.files.isNotEmpty() && !message.edited) ||
        (message.files.isEmpty() && Choices.of(message) != null && !message.edited)

/**
 * Whether [message]'s body ends in a block: an agent's choices, or a card or a poll with no text under it (web
 * Message.svelte `[data-interactive-state]:last-child`). Files, a post on X or "(editada)" under it end it instead.
 */
internal fun blockLast(message: Message): Boolean =
    !message.deleted && !message.edited && message.files.isEmpty() && Tweets.ids(message.text).isEmpty() &&
        (Choices.of(message) != null || (message.text.isEmpty() && (message.card != null || message.poll != null)))

/** An agent's name in the colour of its model (web `--vb-agent-*-text`). */
@Composable
fun agentNameColor(message: Message): Color =
    AgentColors.name(AgentKind.of(message.via ?: message.agentName), MaterialTheme.colorScheme.background.luminance() < 0.5f)

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun Body(
    state: RoomState,
    message: Message,
    actions: RowActions,
    fold: MessageFoldState,
    selecting: Boolean,
    revealRequest: Int,
    foldLabel: String,
    background: Color,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        message.deleted -> Text(stringResource(R.string.chat_deleted), fontStyle = FontStyle.Italic, color = muted)
        message.id in state.typing && message.text.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // An agent's placeholder until its text arrives (chat.thinking).
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
            Text(thinking(state.typing[message.id]), style = MaterialTheme.typography.bodyMedium, color = muted)
        }
        else -> {
            // A daily Inbox brief is a triage surface rather than a message body.
            val room = LocalRichEnv.current.roomId
            val brief = remember(message.card, room) {
                if (message.author == "ai" && isSmartInboxId(room)) InboxBrief.of(message.card) else null
            }
            // dms.broadcasts: a broadcast's tracking card in your smart Inbox (web InteractiveBody `track`); its card is
            // for the other clients.
            val track = remember(message.card, room, brief) {
                if (brief == null && message.author == "ai" && isSmartInboxId(room)) BroadcastTrack.of(message.card) else null
            }
            if (brief != null) {
                Column(verticalArrangement = Arrangement.spacedBy(RoomLayout.parts)) {
                    InboxBriefView(message, brief, room)
                }
            } else if (track != null) {
                BroadcastTrackerCard(track, message.id)
            } else MessageFold(message.id, fold, selecting, revealRequest, foldLabel, background) {
                InteractiveTop(message, state)
                if (message.text.isNotEmpty()) MarkdownText(message.text)
                InteractiveBottom(message, state)
                for (file in message.files) key(file.id) {
                    val visibility = remember { FoldAttachmentVisibility() }
                    Box(Modifier.then(visibility)) {
                        if (file.embed == true) EmbedView(file, room, interactive = visibility.placed)
                        else {
                            val semantics = if (visibility.visible) Modifier else Modifier.semantics { hideFromAccessibility() }
                            Box(semantics) { FileChip(file, actions, interactive = visibility.visible) }
                        }
                    }
                }
                // rich-text.tweet-cards: a card for each post on X it links to, at most 2 (web Message.svelte).
                if (message.text.isNotEmpty()) for (id in remember(message.text) { Tweets.ids(message.text) }) key("tweet-$id") {
                    TweetCard(id)
                }
                if (message.edited) Text(
                    stringResource(R.string.chat_edited),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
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

/**
 * The message it answers, as a 22 line above the head (web Message.svelte): its author's face (16), @name and a
 * piece of it, with a rounded line down to this message's face. A tap scrolls there (chat.reply). [stacked]: the face
 * below is the 28 on the name line, so the line comes down to its middle and the quote starts where the name does.
 */
@Composable
private fun QuoteLine(state: RoomState, message: Message, id: Long, actions: RowActions, stacked: Boolean) {
    val face = RoomLayout.face(stacked)
    val start = face + RoomLayout.faceGap(stacked)
    val original = state.message(id)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val line = muted.copy(alpha = 0.35f)
    val small = MaterialTheme.typography.labelLarge
    Row(
        Modifier.fillMaxWidth().padding(bottom = RoomLayout.parts).height(RoomLayout.quoteLine)
            .drawBehind {
                // From the middle of the line to the face below: from the face's middle (20 of 40, 14 of 28) to 8
                // before the quote (48, 28), a corner of 8 at the top left.
                val stroke = 2.dp.toPx()
                val x = (face / 2).toPx()
                val y = size.height / 2
                val corner = Spacing.md.toPx()
                val path = Path().apply {
                    moveTo(x, size.height + RoomLayout.parts.toPx())
                    lineTo(x, y + corner)
                    quadraticTo(x, y, x + corner, y)
                    lineTo((start - Spacing.md).toPx(), y)
                }
                drawPath(path, line, style = Stroke(width = stroke))
            }
            .clickable { actions.onQuote(id) }
            .padding(start = start)
            .testTag(A11y.Chat.quote(message.id)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RoomLayout.parts),
    ) {
        if (original != null) {
            // agents.picture: a quoted agent's own picture when it has one (web Message.svelte quote.kind "agent").
            val picture = original.agentId?.takeIf { original.isAgent }?.let { LocalAgentPictures.current[it] }
            Avatar(original.author, state.displayName(original.author), size = AvatarSize.xs, photoVersion = state.avatars[original.author], url = picture, isAgent = false)
            Text("@" + authorName(state, original), style = small, color = muted, maxLines = 1)
            Text(
                stripMarkdownForPreview(original.text),
                style = small.copy(fontWeight = FontWeight.Normal), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(stringResource(R.string.chat_quote_earlier), style = small.copy(fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic), color = muted, maxLines = 1)
        }
    }
}

/**
 * Emoji chips with counts; yours in purple; a tap toggles, a long press says who (chat.reactions). A chip 24 tall,
 * the emoji 15, the number 12. A new chip (not in [first], the ones there when the row drew) pops 0 → 115% → 100%,
 * and a count that changes rolls (web #760); with reduced motion only a fade.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Reactions(state: RoomState, message: Message, actions: RowActions, first: Set<String>) {
    var who by remember { mutableStateOf<String?>(null) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val reduced = rememberReducedMotion()
    // Each chip is drawn 24 and takes 48 × 48 (at least) to the finger; wrapped rows overlap their spare 12 so the
    // chips are 12 apart, not 24.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(RoomLayout.parts), verticalArrangement = Arrangement.spacedBy(-CHIP_SLACK)) {
        for (emoji in message.reactions.keys.sorted()) {
            key(emoji) {
                val people = message.reactions[emoji].orEmpty()
                val mine = state.me != null && state.me in people
                val label = stringResource(if (mine) R.string.chat_reaction_mine else R.string.chat_reaction, emoji, people.size)
                val pop = emoji !in first
                val scale = remember { Animatable(if (pop && !reduced) 0f else 1f) }
                val alpha = remember { Animatable(if (pop && reduced) 0f else 1f) }
                LaunchedEffect(Unit) {
                    if (pop && reduced) alpha.animateTo(1f, tween(Motion.REDUCED)) else if (pop) scale.animateTo(1f, Motion.popScale)
                }
                // Refused: the chip (rolled back) shakes for 600 ms (web REACTION_SHAKE_MS); reduced motion: still.
                val refused = actions.shaking(message.id, emoji)
                val shake = remember { Animatable(0f) }
                LaunchedEffect(refused) {
                    if (!refused || reduced) return@LaunchedEffect
                    repeat(3) {
                        shake.animateTo(4f, tween(50))
                        shake.animateTo(-4f, tween(50))
                    }
                    shake.animateTo(0f, tween(50))
                }
                val press = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .minimumInteractiveComponentSize()
                        .combinedClickable(
                            interactionSource = press,
                            indication = null,
                            onClick = { actions.onReact(message, emoji) },
                            onLongClick = { who = if (who == emoji) null else emoji },
                        )
                        .semantics(mergeDescendants = true) { contentDescription = label }
                        .testTag(A11y.Chat.reaction(message.id, emoji)),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier
                            .graphicsLayer {
                                scaleX = scale.value
                                scaleY = scale.value
                                translationX = shake.value * density
                                this.alpha = alpha.value
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .height(RoomLayout.chip)
                            .clip(CircleShape)
                            .background(if (mine) RoomColors.brandPurple.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, if (mine) RoomColors.brandPurple.copy(alpha = 0.6f) else Color.Transparent, CircleShape)
                            .indication(press, ripple())
                            .padding(horizontal = Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(emoji, style = glyph(15.sp))
                        AnimatedContent(
                            people.size,
                            transitionSpec = {
                                if (reduced) {
                                    fadeIn(tween(Motion.REDUCED)) togetherWith fadeOut(tween(Motion.REDUCED))
                                } else {
                                    val up = targetState > initialState
                                    (slideInVertically(Motion.fast()) { if (up) it else -it } + fadeIn(Motion.fast())) togetherWith
                                        (slideOutVertically(Motion.fast()) { if (up) -it else it } + fadeOut(Motion.fast()))
                                }
                            },
                            label = "count",
                        ) { count ->
                            Text(
                                "$count",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (mine) RoomColors.brandPurpleText(dark) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
    who?.let { emoji ->
        val names = message.reactions[emoji].orEmpty().map { state.displayName(it.removeSuffix("#agent")) }
        Text("$emoji ${names.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A day between messages: "Hoje", "Ontem", else the date, between two hairlines, 12 above and below
 * (chat.messages; web Chat.svelte `data-day-divider`). [above]: what the row above already drew of its gap ([hangBelow]).
 */
@Composable
fun DaySeparator(ts: Double, now: Long, above: Dp = 0.dp) {
    val line = MaterialTheme.colorScheme.outline
    Row(
        Modifier.fillMaxWidth().padding(
            start = RoomLayout.messageInset, end = RoomLayout.messageInset,
            top = (Spacing.lg - above).coerceAtLeast(0.dp), bottom = Spacing.lg,
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(line))
        Text(
            RelativeTime.day(ts, now),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.weight(1f).height(1.dp).background(line))
    }
}
