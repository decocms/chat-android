package cx.deco.android.features.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.TriagePeek
import cx.deco.android.core.chat.TriageThread
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.core.ui.ChatImages
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import cx.deco.android.designsystem.IconButton
import cx.deco.android.designsystem.Motion
import cx.deco.android.designsystem.TextButton
import cx.deco.android.designsystem.rememberReducedMotion
import cx.deco.android.features.chat.DaySeparator
import cx.deco.android.features.chat.LocalChatModel
import cx.deco.android.features.chat.LocalRichEnv
import cx.deco.android.features.chat.MessageRow
import cx.deco.android.features.chat.RichContext
import cx.deco.android.features.chat.RowActions
import cx.deco.android.features.chat.Timeline
import cx.deco.android.features.chat.TimelineItem
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/**
 * "Triar agora" as a focus mode, phone layout (web `TriageFocus.svelte` max-md, decocms/chat #1618, #1643, #1648;
 * chat-ux `inbox.triage-focus`): a full-screen sheet over the Inbox, one item at a time. On top "‹ dots › k de n"
 * between Sair and "Abrir a thread"; the item: its room and what to do, the title (a tap opens the thread), "Resumo da
 * thread" (the thread doc's **Agora:** from the server, else the brief's own line) and its files and pull requests;
 * then the thread itself, its newest messages drawn by the room's own [MessageRow], read-only, opened at the newest and
 * scrolling, with a quiet "Mensagens anteriores estão na thread" on top when it has older ones. The item follows the
 * finger sideways and a swipe past 70 dp moves to the next or previous one (web swipeStyle). At the bottom Concluir,
 * Adiar (Amanhã 9h · Segunda 9h · Escolher…), Responder (suggestions while you write; sending moves on), Dispensar (until
 * someone needs you; decocms/chat#1674) and Manter (a "parece concluída"; off elsewhere). The dots are one colour (mock
 * v5). The model ([InboxBriefModel]) keeps the state; Sair (or back) leaves it.
 */
@Composable
fun TriageFocus(
    model: InboxBriefModel,
    state: InboxBriefModel.State,
    icon: @Composable (InboxBrief.Row) -> Unit,
    open: (InboxBrief.Row) -> Unit,
) {
    val items = state.items
    val at = state.at
    val item = items.getOrNull(at)
    if (item == null) {
        // The summary changed under the triage (a later open the same day) and none of its items is left.
        LaunchedEffect(Unit) { model.exit() }
        return
    }
    var replying by remember { mutableStateOf(false) }
    // A new item starts clean.
    LaunchedEffect(item.key) { replying = false }
    val openThread = { model.open()?.let(open); Unit }

    Dialog(
        onDismissRequest = { if (replying) replying = false else model.exit() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val shown = remember { MutableTransitionState(false).apply { targetState = true } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
            AnimatedVisibility(shown, enter = slideInVertically(Motion.enter()) { it } + fadeIn(Motion.enter())) {
                Column(
                    Modifier.fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(top = Spacing.xxl)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .testTag(A11y.Triage.ROOT),
                ) {
                    Box(
                        Modifier.padding(top = Spacing.md, bottom = Spacing.xs).align(Alignment.CenterHorizontally)
                            .size(width = 36.dp, height = 6.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                    )
                    Header(items, at, onExit = model::exit, onOpen = openThread, go = model::go)
                    SwipeArea(
                        key = item.key,
                        at = at,
                        count = items.size,
                        go = model::go,
                        modifier = Modifier.weight(1f),
                    ) {
                        Item(item, state.peeks[item.key], state.threads, item.key in state.threads, icon, openThread)
                    }
                    // The footer line (mock v5): you can go back to an item and pick another action.
                    Text(
                        stringResource(R.string.triage_swipe_hint),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.sm).testTag(A11y.Triage.HINT),
                    )
                    if (state.focusFailed) {
                        Text(
                            stringResource(R.string.triage_reply_failed),
                            Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.xs).testTag(A11y.Triage.ERROR),
                            style = MaterialTheme.typography.labelMedium,
                            color = DecoColors.destructive,
                        )
                    }
                    HorizontalDivider()
                    if (replying) {
                        Reply(item.row, state.sending, onSend = model::reply, onCancel = { replying = false })
                    } else {
                        Actions(item, model = model, onReply = { replying = true })
                    }
                }
            }
        }
    }
}

/** "×" Sair, then ‹ dots "k de n" ›, then "Abrir a thread" (web: the sheet's header). */
@Composable
private fun Header(items: List<InboxBriefModel.FocusItem>, at: Int, onExit: () -> Unit, onOpen: () -> Unit, go: (Int) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onExit, Modifier.testTag(A11y.Triage.EXIT)) {
            Icon(painterResource(R.drawable.ic_chat_close), stringResource(R.string.triage_exit), Modifier.size(IconSize.md), tint = muted)
        }
        Row(
            Modifier.weight(1f).testTag(A11y.Triage.PROGRESS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            IconButton(onClick = { go(at - 1) }, Modifier.size(32.dp).testTag(A11y.Triage.PREV), enabled = at > 0) {
                Icon(painterResource(R.drawable.ic_files_chevron_left), stringResource(R.string.triage_prev), Modifier.size(IconSize.sm), tint = muted)
            }
            // One colour (mock v5): done and current filled, the current one wider; they shrink to fit a long triage
            // (web phone: 10 px each, the current 20).
            Row(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                items.forEachIndexed { i, it ->
                    Box(
                        Modifier.weight(if (i == at) 2f else 1f, fill = false).width(if (i == at) 20.dp else 10.dp).height(12.dp)
                            .clickable { go(i) }.testTag(A11y.Triage.dot(i)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(
                                if (i == at || it.did != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.width(Spacing.md))
            Text(
                stringResource(R.string.brief_of, at + 1, items.size),
                Modifier.testTag(A11y.Triage.POSITION),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                maxLines = 1,
            )
            IconButton(onClick = { go(at + 1) }, Modifier.size(32.dp).testTag(A11y.Triage.NEXT), enabled = at < items.size - 1) {
                Icon(painterResource(R.drawable.ic_files_chevron_right), stringResource(R.string.triage_next), Modifier.size(IconSize.sm), tint = muted)
            }
        }
        IconButton(onClick = onOpen, Modifier.testTag(A11y.Triage.OPEN)) {
            Icon(painterResource(R.drawable.ic_triage_external), stringResource(R.string.triage_open), Modifier.size(18.dp), tint = muted)
        }
    }
}

/** Swipe on a phone (web TriageFocus `down/move/up` + swipeStyle): past this the item moves. */
private const val SWIPE_DP = 70

/** Until the finger has moved this far, the gesture is neither a swipe nor a scroll (web: 8 px). */
private const val LOCK_DP = 8

/**
 * The item follows the finger sideways (translate, a slight turn, fading to half; web swipeStyle `--swipe-x/-r/-o`);
 * let go past [SWIPE_DP] it moves on (left: the next, right: the previous), else it springs back. A vertical move is
 * left to the thread's own scroll.
 */
@Composable
private fun SwipeArea(key: String, at: Int, count: Int, go: (Int) -> Unit, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    val density = LocalDensity.current
    val reduced = rememberReducedMotion()
    val currentAt by rememberUpdatedState(at)
    val currentCount by rememberUpdatedState(count)
    val currentGo by rememberUpdatedState(go)
    Box(
        modifier.fillMaxWidth().pointerInput(Unit) {
            val swipe = SWIPE_DP.dp.toPx()
            val lockAt = LOCK_DP.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var lock: Boolean? = null
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val total: Offset = change.position - down.position
                    if (lock == null) {
                        // A child that scrolled (the thread) owns this gesture.
                        if (change.isConsumed) lock = false
                        else if (abs(total.x) > lockAt || abs(total.y) > lockAt) lock = abs(total.x) > abs(total.y)
                    }
                    if (lock == false) break
                    if (lock == true) {
                        change.consume()
                        scope.launch { dx.snapTo(total.x) }
                    }
                }
                if (lock == true) {
                    val d = dx.value
                    val target = currentAt + if (d < 0) 1 else -1
                    if (abs(d) > swipe && target in 0 until currentCount) {
                        currentGo(target)
                        scope.launch { dx.snapTo(0f) }
                    } else {
                        scope.launch { if (reduced) dx.snapTo(0f) else dx.animateTo(0f, tween(200, easing = Motion.EaseOut)) }
                    }
                }
            }
        },
    ) {
        key(key) {
            // A new item fades in (web animate-in fade-in-0).
            val enter = remember { Animatable(if (reduced) 1f else 0f) }
            LaunchedEffect(Unit) { enter.animateTo(1f, tween(Motion.FAST, easing = Motion.EaseOut)) }
            Column(
                Modifier.fillMaxSize().testTag(A11y.Triage.item(key)).graphicsLayer {
                    val offset = dx.value
                    val offsetDp = offset / density.density
                    translationX = offset
                    rotationZ = if (reduced) 0f else offsetDp / 60f
                    alpha = enter.value * (1f - min(0.5f, abs(offsetDp) / 500f))
                },
                content = content,
            )
        }
    }
}

private val LabelStyle @Composable get() = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.22.sp)

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), modifier, style = LabelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The item: its head (at most about half the height, scrolling when longer) and its thread below. */
@Composable
private fun ColumnScope.Item(
    item: InboxBriefModel.FocusItem,
    peek: TriagePeek?,
    threads: Map<String, TriageThread?>,
    came: Boolean,
    icon: @Composable (InboxBrief.Row) -> Unit,
    onOpen: () -> Unit,
) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val maxHead = maxHeight * 0.45f
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = maxHead).verticalScroll(rememberScrollState())
                    .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.sm, bottom = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                Head(item, peek, icon, onOpen)
            }
            Label(stringResource(R.string.triage_thread), Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.xs))
            ThreadPanel(item.row, threads[item.key], came, onOpen, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun Head(item: InboxBriefModel.FocusItem, peek: TriagePeek?, icon: @Composable (InboxBrief.Row) -> Unit, onOpen: () -> Unit) {
    val row = item.row
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        icon(row)
        Text(
            "${row.room} · ${place(row)}",
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
            color = muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.did?.let { Stamp(it) }
    }
    // A dismissed thread that came back says why (web data-triage-back).
    (row as? InboxBrief.Need)?.takeIf { item.did == null }?.let(Brief::back)?.let { BackPill(it, Modifier.testTag(A11y.Triage.BACK)) }
    if (item.failed) {
        Text(
            stringResource(R.string.triage_save_failed),
            Modifier.testTag(A11y.Triage.SAVE_FAILED),
            style = MaterialTheme.typography.labelMedium,
            color = DecoColors.destructive,
        )
    }
    Text(
        row.title,
        Modifier.clickable(onClick = onOpen).testTag(A11y.Triage.TITLE),
        style = MaterialTheme.typography.titleLarge,
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Label(stringResource(R.string.triage_summary))
        Text(
            peek?.summary?.let(::stripMarkdownForPreview)?.takeIf { it.isNotBlank() } ?: summary(row),
            Modifier.testTag(A11y.Triage.SUMMARY),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (peek != null && (peek.prs.isNotEmpty() || peek.files.isNotEmpty())) Files(row, peek, onOpen)
}

/** What to do there: the verb, "parece concluída", or how long it has been stuck. */
@Composable
private fun place(row: InboxBrief.Row): String = when (row) {
    is InboxBrief.Need -> verb(row.verb)
    is InboxBrief.Done -> stringResource(R.string.brief_looks_done)
    is InboxBrief.Stuck -> stringResource(R.string.brief_stuck_since, RelativeTime.relative(row.since))
    // A "Dispensar N paradas…" row is never a triage item; its verb, to be whole.
    is InboxBrief.Sweep -> verb(row.verb)
}

/** "Resumo da thread" without a doc summary: the brief's own line (web TriageFocus `summary`). */
@Composable
private fun summary(row: InboxBrief.Row): String = when (row) {
    is InboxBrief.Need -> row.line?.let { line -> listOfNotNull(row.who, line).joinToString(": ") } ?: row.title
    is InboxBrief.Done -> proofText(row)
    is InboxBrief.Stuck -> listOfNotNull(
        row.who?.let { stringResource(R.string.brief_waits, it.name) },
        row.line?.let { stringResource(R.string.brief_you, it) },
    ).joinToString(" · ").ifEmpty { row.title }
    is InboxBrief.Sweep -> row.title
}

/** What was done to an item here, beside its room (web data-triage-stamp). */
@Composable
private fun Stamp(did: Brief.Did) {
    val (iconRes, text) = when (did) {
        Brief.Did.Done -> R.drawable.ic_chat_check to R.string.triage_stamp_done
        Brief.Did.Snoozed -> R.drawable.ic_brief_clock to R.string.triage_stamp_snoozed
        Brief.Did.Kept -> R.drawable.ic_chat_close to R.string.triage_stamp_kept
        Brief.Did.Dismissed -> R.drawable.ic_room_bell_off to R.string.triage_stamp_dismissed
        else -> R.drawable.ic_chat_reply to R.string.triage_stamp_replied
    }
    Row(
        Modifier.clip(RoundedCornerShape(Radius.sm)).background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xxs).testTag(A11y.Triage.stamp(did.name.lowercase())),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(painterResource(iconRes), null, Modifier.size(IconSize.xs), tint = if (did == Brief.Did.Done) DecoColors.success else MaterialTheme.colorScheme.onSurface)
        Text(stringResource(text), style = MaterialTheme.typography.labelMedium, maxLines = 2)
    }
}

/** "Arquivos": the thread's images, the pull requests it names and its other files, side by side (web data-triage-files). */
@Composable
private fun Files(row: InboxBrief.Row, peek: TriagePeek, onOpen: () -> Unit) {
    val origin = LocalChatOrigin.current
    val uri = LocalUriHandler.current
    val card = Modifier.width(240.dp).clip(Radius.cardShape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Label(stringResource(R.string.triage_files))
        LazyRow(Modifier.testTag(A11y.Triage.FILES), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(peek.files.filter { it.image }, key = { "i-${it.id}" }) { f ->
                Column(card.clickable(onClick = onOpen)) {
                    if (origin != null) {
                        AsyncImage(
                            ChatImages.file(origin, row.book, f.id), f.name,
                            Modifier.fillMaxWidth().height(128.dp).background(MaterialTheme.colorScheme.surfaceVariant),
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                        )
                    }
                    Text(f.name, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(peek.prs, key = { "p-${it.url}" }) { pr ->
                Column(card.clickable { runCatching { uri.openUri(pr.url) } }.padding(horizontal = 14.dp, vertical = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Icon(painterResource(R.drawable.ic_triage_branch), null, Modifier.size(IconSize.xs), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${pr.repo}#${pr.n}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(stringResource(R.string.triage_pr), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(peek.files.filterNot { it.image }, key = { "f-${it.id}" }) { f ->
                Row(
                    card.clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = Spacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Icon(painterResource(R.drawable.ic_chat_file), null, Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(f.name, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * The thread: its newest messages drawn by the room's own rows ([Timeline] + [MessageRow]: face, name, time,
 * markdown, the whole text, files and cards), read-only: what would act in the room opens the thread instead. The list
 * starts at the bottom (the newest) and stays there while images load. Without it: the brief's last line, or a hint.
 */
@Composable
private fun ThreadPanel(row: InboxBrief.Row, got: TriageThread?, came: Boolean, onOpen: () -> Unit, modifier: Modifier) {
    when {
        got != null && got.messages.isNotEmpty() -> RealThread(row, got, onOpen, modifier)
        came -> Column(modifier.padding(horizontal = Spacing.xl).testTag(A11y.Triage.THREAD)) {
            val line = lastLine(row)
            if (line != null) {
                Text(line.first, style = MaterialTheme.typography.labelLarge)
                Text(line.second, style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(stringResource(R.string.triage_no_messages), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        else -> Box(modifier)
    }
}

/** The thread's last line the brief knows: who wrote it and what (web TriageFocus `last`). */
@Composable
private fun lastLine(row: InboxBrief.Row): Pair<String, String>? = when (row) {
    is InboxBrief.Need -> row.line?.let { (row.who ?: row.room) to it }
    is InboxBrief.Done -> row.quote?.let { row.room to it }
    is InboxBrief.Stuck -> row.line?.let { stringResource(R.string.triage_you) to it }
    is InboxBrief.Sweep -> null
}

@Composable
private fun RealThread(row: InboxBrief.Row, got: TriageThread, onOpen: () -> Unit, modifier: Modifier) {
    // The thread's room as its rows read it: you, its people's names, these messages (quotes).
    val state = remember(got, row.book) {
        RoomState(title = row.room, me = got.me, names = got.names, loaded = true, byId = got.messages.associateBy { it.id })
    }
    val items = remember(got) { Timeline.build(got.messages, got.me).asReversed() }
    val now = remember(got) { System.currentTimeMillis() }
    val still = remember(onOpen) {
        RowActions(
            onReply = null,
            onQuote = { onOpen() },
            onPerson = {},
            onThread = { onOpen() },
            onFile = { onOpen() },
            onLongPress = {},
            onReact = { _, _ -> },
            onToggleSelected = {},
        )
    }
    val rich = LocalRichEnv.current
    val env = remember(row.book, got.me, rich.hosts) {
        rich.copy(roomId = row.book, context = RichContext(me = setOf(got.me)), onLink = { onOpen() })
    }
    CompositionLocalProvider(LocalRichEnv provides env, LocalChatModel provides null, LocalRoomSession provides null) {
        LazyColumn(modifier.testTag(A11y.Triage.THREAD), reverseLayout = true) {
            item(key = "end") { Spacer(Modifier.height(Spacing.md)) }
            itemsIndexed(items, key = { _, it -> it.key }, contentType = { _, it -> it::class }) { _, it ->
                when (it) {
                    is TimelineItem.Day -> DaySeparator(it.ts, now)
                    is TimelineItem.Line -> MessageRow(
                        state = state,
                        message = it.message,
                        grouped = it.grouped,
                        runs = it.runs,
                        focused = false,
                        selecting = false,
                        selected = false,
                        now = now,
                        actions = still,
                        system = it.system,
                    )
                }
            }
            if (got.more) {
                // The top of what came: a quiet line, no divider nor button ("Abrir a thread" is in the header).
                item(key = "older") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = Spacing.md, bottom = Spacing.xs).testTag(A11y.Triage.OLDER),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_info_circle), null, Modifier.size(IconSize.xs), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(Spacing.sm))
                        Text(stringResource(R.string.triage_older), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/**
 * The bottom bar: the web's keys as buttons, five side by side (mock v5): Concluir, Adiar, Responder, Dispensar (D, only
 * for you, until someone needs you) and Manter (M, always there; off, with why, unless the item looks done). Back on a
 * handled item another action takes the place of the one done ([Brief.canSettle]: a dismissed one only takes Concluir);
 * nothing while its last action is on its way; Responder only on an open item.
 */
@Composable
private fun Actions(item: InboxBriefModel.FocusItem, model: InboxBriefModel, onReply: () -> Unit) {
    val did = item.did
    val free = !item.saving
    fun can(d: Brief.Did) = free && Brief.canSettle(did, d)
    val keepHint = stringResource(if (item.row is InboxBrief.Done) R.string.triage_keep else R.string.triage_keep_off)
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.sm, vertical = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ActionButton(R.drawable.ic_chat_check, R.string.triage_conclude, A11y.Triage.CONCLUDE, can(Brief.Did.Done)) { model.settle(Brief.Did.Done) }
        SnoozeButton(can(Brief.Did.Snoozed)) { model.settle(Brief.Did.Snoozed, it) }
        ActionButton(R.drawable.ic_chat_reply, R.string.triage_reply, A11y.Triage.REPLY, free && did == null, onClick = onReply)
        ActionButton(R.drawable.ic_room_bell_off, R.string.triage_dismiss, A11y.Triage.DISMISS, can(Brief.Did.Dismissed)) { model.settle(Brief.Did.Dismissed) }
        ActionButton(
            R.drawable.ic_chat_close, R.string.triage_keep_short, A11y.Triage.KEEP,
            item.row is InboxBrief.Done && can(Brief.Did.Kept), description = keepHint,
        ) { model.settle(Brief.Did.Kept) }
    }
}

@Composable
private fun RowScope.ActionButton(iconRes: Int, label: Int, tag: String, enabled: Boolean, description: String? = null, onClick: () -> Unit) =
    ActionButtonBody(iconRes, label, tag, enabled, Modifier.weight(1f), description, onClick)

@Composable
private fun ActionButtonBody(iconRes: Int, label: Int, tag: String, enabled: Boolean, modifier: Modifier, description: String? = null, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    Column(
        modifier.heightIn(min = 52.dp).clip(Radius.controlShape).clickable(enabled = enabled, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(vertical = Spacing.xs).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xxs, Alignment.CenterVertically),
    ) {
        Icon(painterResource(iconRes), null, Modifier.size(IconSize.md), tint = color)
        // A long word in a large font wraps inside its own button rather than spill into the next one.
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = color, textAlign = TextAlign.Center)
    }
}

/** Adiar: Amanhã 9h, Segunda 9h, Escolher… (a day, at 9h). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowScope.SnoozeButton(enabled: Boolean, snooze: (Long) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    Box(Modifier.weight(1f)) {
        ActionButtonBody(R.drawable.ic_brief_clock, R.string.triage_snooze, A11y.Triage.SNOOZE, enabled, Modifier.fillMaxWidth()) { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val now = System.currentTimeMillis()
            listOf(
                Triple(R.string.triage_snooze_tomorrow, R.drawable.ic_brief_clock) { snooze(Brief.tomorrowAt9(now)) },
                Triple(R.string.triage_snooze_monday, R.drawable.ic_brief_clock) { snooze(Brief.nextMondayAt9(now)) },
                Triple(R.string.triage_snooze_pick, R.drawable.ic_triage_calendar) { picking = true },
            ).forEachIndexed { i, (label, iconRes, run) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = { menu = false; run() },
                    modifier = Modifier.testTag(A11y.Triage.snoozeOption(i + 1)),
                    leadingIcon = { Icon(painterResource(iconRes), null, Modifier.size(IconSize.sm)) },
                )
            }
        }
    }
    if (picking) {
        val today = remember { java.time.LocalDate.now().atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }
        val state = rememberDatePickerState(
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis > today
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { snooze(Brief.dayAt9(it)) }
                    picking = false
                }) { Text(stringResource(R.string.triage_pick_ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.triage_cancel)) } },
        ) { DatePicker(state = state) }
    }
}

/** Responder: 2–3 short suggestions while you write; Enviar sends in the thread and moves on. */
@Composable
private fun Reply(row: InboxBrief.Row, sending: Boolean, onSend: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember(row.key) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val suggestions = when (row) {
        is InboxBrief.Need -> listOf(R.string.triage_s_go, R.string.triage_s_look, R.string.triage_s_explain).map { stringResource(it) }
        is InboxBrief.Done -> listOf(R.string.triage_s_close, R.string.triage_s_missing).map { stringResource(it) }
        is InboxBrief.Stuck -> listOfNotNull(
            row.who?.let { stringResource(R.string.brief_remind_text, Brief.remindTag(it)) },
            stringResource(R.string.triage_s_still),
        )
        is InboxBrief.Sweep -> listOf(R.string.triage_s_go, R.string.triage_s_look).map { stringResource(it) }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            for (s in suggestions) {
                Text(
                    s,
                    Modifier.clip(CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable { text = s; runCatching { focus.requestFocus() } }
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm).testTag(A11y.Triage.SUGGESTION),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Radius.cardShape).background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(start = 14.dp, end = Spacing.md, top = Spacing.md, bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f).heightIn(max = 120.dp).focusRequester(focus).testTag(A11y.Triage.REPLY_FIELD),
                enabled = !sending,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                decorationBox = { inner ->
                    Box {
                        if (text.isEmpty()) Text(stringResource(R.string.triage_reply_hint), style = MaterialTheme.typography.bodyLarge, color = muted)
                        inner()
                    }
                },
            )
            val ready = text.isNotBlank() && !sending
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(if (ready) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
                    .clickable(enabled = ready) { onSend(text) }.testTag(A11y.Triage.SEND),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_chat_send), stringResource(R.string.triage_send), Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.surface)
            }
        }
        TextButton(onClick = onCancel, Modifier.align(Alignment.End)) { Text(stringResource(R.string.triage_cancel), color = muted) }
    }
}
