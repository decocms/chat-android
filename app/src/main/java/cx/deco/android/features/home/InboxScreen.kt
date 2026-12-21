package cx.deco.android.features.home

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.IconSize
import androidx.compose.ui.unit.sp
import cx.deco.android.core.ui.Spacing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import cx.deco.android.designsystem.FilterChip
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.designsystem.Motion
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.core.chat.Broadcast
import cx.deco.android.features.chat.broadcastDoneLabel
import cx.deco.android.features.chat.broadcastWaitLabel
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoTopBar
import kotlinx.coroutines.launch

/**
 * "Esperando você" on a screen of its own (the `Inbox` route); on the home it
 * is the third chip. iOS: `App/Features/Home/InboxList.swift`.
 */
@Composable
fun InboxScreen(
    model: HomeModel,
    onBack: () -> Unit,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit,
    /** inbox.workspace: the item's thread with what it is about; null = just the thread. */
    onOpenItem: ((InboxItem) -> Unit)? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.loadInbox()
        model.errors.collect { snackbar.showSnackbar(it) }
    }
    Scaffold(
        topBar = { DecoTopBar(stringResource(R.string.inbox_title), onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        InboxList(model, Modifier.padding(padding)) { item -> onOpenItem?.invoke(item) ?: onOpenRoom(item.bookId, item.thread) }
    }
}

/**
 * What waits on you across rooms (inbox.global): asks, reviews, mentions, with
 * Tudo / Pedidos / Revisões / Menções. Each item answers inline, resolves with
 * a 5 s undo, and a task in review is approved or sent back from here.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InboxList(
    model: HomeModel,
    modifier: Modifier = Modifier,
    /** Rows above the filter (the rail's Inbox: requests, invites, "Seu agent"). */
    header: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {},
    /** The room at the list's foot (the phone home's floating + needs the last row clear of it). */
    bottom: androidx.compose.ui.unit.Dp = 80.dp,
    onOpen: (InboxItem) -> Unit,
) {
    val me by model.me.collectAsStateWithLifecycle()
    val inbox by model.inbox.collectAsStateWithLifecycle()
    val resolving by model.resolving.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(InboxKind.All) }
    var replying by rememberSaveable { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val items = inboxItems(me.me, inbox, setOfNotNull(resolving?.id)).ofKind(kind)

    Box(modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    model.loadInbox()
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize().testTag(A11y.Inbox.LIST)) {
                header()
                item(key = "filter") {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp).testTag(A11y.Inbox.FILTER),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        InboxKind.entries.forEach { k ->
                            FilterChip(
                                selected = kind == k,
                                onClick = { kind = k },
                                label = { Text(stringResource(k.label)) },
                            )
                        }
                    }
                }
                if (items.isEmpty()) {
                    // Caught up (the web's Inbox at zero).
                    item(key = "empty") {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 32.dp, start = 24.dp, end = 24.dp).testTag(A11y.Inbox.EMPTY),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(stringResource(R.string.inbox_empty), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.inbox_empty_help),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
                uniqueItems(items, key = { it.id }) { item ->
                    val swipe = rememberSwipeToDismissBoxState()
                    SwipeToDismissBox(
                        state = swipe,
                        enableDismissFromStartToEnd = false,
                        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) model.resolve(item) },
                        backgroundContent = { SwipeBackground(stringResource(R.string.inbox_resolve), ONLINE, Alignment.CenterEnd) },
                        modifier = Modifier.animateItem(),
                    ) {
                        InboxRow(
                            item = item,
                            replying = replying == item.id,
                            onOpen = { onOpen(item) },
                            onReply = { replying = if (replying == item.id) null else item.id },
                            onResolve = { model.resolve(item) },
                            onReview = { status -> (item as? InboxItem.Task)?.let { model.review(it.task, status) } },
                            onSend = { text ->
                                scope.launch { if (model.reply(item, text, alsoResolve = true)) replying = null }
                            },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
                item(key = "bottom") { Spacer(Modifier.height(bottom)) }
            }
        }
        AnimatedVisibility(
            visible = resolving != null,
            enter = slideInVertically(Motion.enter()) { it } + fadeIn(Motion.fast()),
            exit = slideOutVertically(Motion.exit()) { it } + fadeOut(Motion.fast()),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                Modifier
                    .padding(16.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.inbox_resolved), color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.weight(1f))
                TextButton(onClick = model::undoResolve, modifier = Modifier.testTag(A11y.Inbox.UNDO)) {
                    Text(stringResource(R.string.inbox_undo), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private val InboxKind.label: Int
    get() = when (this) {
        InboxKind.All -> R.string.inbox_filter_all
        InboxKind.Ask -> R.string.inbox_filter_ask
        InboxKind.Review -> R.string.inbox_filter_review
        InboxKind.Mention -> R.string.inbox_filter_mention
    }

@Composable
private fun InboxRow(
    item: InboxItem,
    replying: Boolean,
    onOpen: () -> Unit,
    onReply: () -> Unit,
    onResolve: () -> Unit,
    onReview: (String) -> Unit,
    onSend: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = Spacing.screen, vertical = 10.dp).testTag(A11y.Inbox.item(item.id))) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen), verticalAlignment = Alignment.Top) {
            Text(
                when (item.kind) {
                    InboxItem.Kind.Ask -> "✋"
                    InboxItem.Kind.Review -> "✓"
                    InboxItem.Kind.Mention -> "@"
                },
                color = DecoColors.destructive,
                // The mark sits on the room's line (labelMedium, 16 line): same line, so it does not hang 4 dp low.
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp),
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(IconSize.lg),
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.room, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    item.requestPriority?.let { priority ->
                        val high = priority == RequestPriority.High
                        val tint = if (high) DecoColors.destructive else DecoColors.warning
                        Text(
                            stringResource(if (high) R.string.inbox_priority_high else R.string.inbox_priority_medium),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.background(tint.copy(alpha = 0.18f), CircleShape).padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                item.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                // A broadcast's text is mode|due: its line says who sent it and when it is due (web waitText).
                val label = (item as? InboxItem.Wait)?.let { broadcastWaitLabel(it.wait) }
                Text(label ?: stripMarkdownForPreview(item.text), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.padding(start = 24.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item is InboxItem.Task) {
                // inbox.task-review
                Button(
                    onClick = { onReview("done") },
                    colors = ButtonDefaults.buttonColors(containerColor = ONLINE, contentColor = Color.White),
                    contentPadding = SMALL,
                    modifier = Modifier.testTag(A11y.Inbox.approve(item.id)),
                ) { Text(stringResource(R.string.inbox_approve)) }
                OutlinedButton(onClick = { onReview("todo") }, contentPadding = SMALL, modifier = Modifier.testTag(A11y.Inbox.reject(item.id))) {
                    Text(stringResource(R.string.inbox_reject))
                }
            } else {
                OutlinedButton(onClick = onReply, contentPadding = SMALL, modifier = Modifier.testTag(A11y.Inbox.reply(item.id))) {
                    Text(stringResource(R.string.inbox_reply))
                }
            }
            OutlinedButton(onClick = onResolve, contentPadding = SMALL, modifier = Modifier.testTag(A11y.Inbox.resolve(item.id))) {
                // A broadcast: ✓ marks it done on the server (POST /api/waits/resolve, decocms/chat#1380).
                val broadcast = (item as? InboxItem.Wait)?.let { Broadcast.wait(it.wait) }
                Text(broadcast?.let { broadcastDoneLabel(it.mode, inbox = true) } ?: stringResource(R.string.inbox_resolve))
            }
        }
        if (replying) ReplyField(item.room, onSend)
    }
}

/** inbox.reply-inline: answer in the item's thread, and resolve with it. */
@Composable
private fun ReplyField(room: String, onSend: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(Modifier.padding(start = 24.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.inbox_reply_in, room)) },
            maxLines = 4,
            shape = RoundedCornerShape(20.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.weight(1f).testTag(A11y.Inbox.REPLY_FIELD),
        )
        Spacer(Modifier.width(6.dp))
        IconButton(
            onClick = { onSend(text) },
            enabled = text.isNotBlank(),
            modifier = Modifier.testTag(A11y.Inbox.SEND),
        ) {
            Icon(painterResource(R.drawable.ic_arrow_upward), contentDescription = stringResource(R.string.inbox_send_resolve))
        }
    }
}

/** What shows under a row while it is swiped. */
@Composable
fun SwipeBackground(label: String, color: Color, alignment: Alignment) {
    Box(Modifier.fillMaxSize().background(color).padding(horizontal = 20.dp), contentAlignment = alignment) {
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}
