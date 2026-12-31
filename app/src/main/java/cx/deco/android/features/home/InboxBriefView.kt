package cx.deco.android.features.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.Checkbox
import cx.deco.android.designsystem.DecoButton
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.TextButton
import cx.deco.android.features.chat.LocalChatNavigator
import java.time.Instant
import java.time.ZoneId

/**
 * chat's summary of the day in the smart Inbox (web `SmartBrief.svelte`, decocms/chat #1355; v5 #1674, mock v5 approved by
 * Pamela in m7690, deco.chat thread 2ab5c1c0), drawn from its card's state in place of the plain card: the greeting
 * with the counts, "Triar agora" on top (optional), then every box at once, each one short: "Precisa de você" (3 rows),
 * "Parecem concluídas" (2, "Concluir todas") and "Paradas" (2, "Lembrar" asks first), each with its own "+N mais". A row
 * is its title and "what · since" ("voltou: …" when a dismissed thread came back); a tap opens its thread and a long
 * press opens its actions in a sheet (Abrir a thread, Concluir, Adiar até amanhã 9h, Dispensar até precisar de você or
 * Não fechar, Cancelar). "Dispensar N paradas…" opens a list to review in place. Every action goes to the server at
 * once; one row's Concluir, Adiar, Dispensar or Manter aberta has 5 s of "Desfazer" ([BriefUndoBar], decocms/chat#1763).
 * "N dispensadas · ver" at the foot of Precisa de você opens "Dispensadas hoje" with "Trazer de volta". "Triar agora"
 * opens the focus mode ([TriageFocus], inbox.triage-focus), a continuous queue (inbox.triage-continuous): while it is
 * open the summary is built again each minute and soon after each action. Back from it, the button says "Continuar
 * triagem" with "Feito hoje: N · N esperando"; "Tudo em dia" with Dex (one line once seen) only when nothing waits.
 */
@Composable
fun InboxBriefView(message: Message, brief: InboxBrief, roomId: String) {
    val container = LocalAppContainer.current
    val navigator = LocalChatNavigator.current
    val model = remember(roomId, message.id) {
        InboxBriefs.model(roomId, message.id, brief, CacheBriefStore(container.cache)) { ApiBriefPort(container.api, container.realtime, container.me) }
    }
    LaunchedEffect(model, brief) { model.update(brief) }
    // "Tudo em dia" seen once is one line from the next time on (web SmartBrief endShown).
    DisposableEffect(model) { onDispose { model.endShown() } }
    val state by model.state.collectAsStateWithLifecycle()
    // The continuous triage (decocms/chat#1763): while it is open the summary is built again each minute, and
    // [Brief.SETTLED_REFRESH_MS] after each action (on open: the model). The card comes back in place, through the room.
    val triaging = state.triage != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, triaging, lifecycle) {
        if (!triaging) return@LaunchedEffect
        // Only while the app is on screen.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(Brief.REFRESH_MS)
                model.refresh()
            }
        }
    }
    LaunchedEffect(model, state.refreshAsk) {
        if (state.refreshAsk == 0) return@LaunchedEffect
        delay(Brief.SETTLED_REFRESH_MS)
        model.refresh()
    }
    val meState by container.me.state.collectAsStateWithLifecycle()
    val books = meState.me?.books.orEmpty()
    // As every open: at what you last read, under the line, else the end; never at the need's message (decocms/chat#1502,
    // web SmartBrief `open`; Gimenes, deco.chat df22340d msg 3748).
    val open: (InboxBrief.Row) -> Unit = { row ->
        navigator?.openRoom(row.book, row.thread.takeIf { it != MAIN_THREAD }, null)
    }
    val icon: @Composable (InboxBrief.Row) -> Unit = { row ->
        val book = books.firstOrNull { it.id == row.book }
        RoomIcon(roomId = row.book, title = row.room, icon = book?.icon, tint = book?.tint, size = 20.dp)
    }

    Column(Modifier.fillMaxWidth().testTag(A11y.Brief.root(message.id)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Headline(message, state)
        when (state.endKind) {
            InboxBriefModel.End.Card -> EndCard(model, state)
            InboxBriefModel.End.Line -> EndLine(state, onBack = model::back)
            null -> Summary(model, state, icon, open)
        }
        // "Triar agora": the focus mode over the Inbox (inbox.triage-focus).
        if (state.triage != null) TriageFocus(model, state, icon, open)
        state.failure?.let { f ->
            Text(
                stringResource(
                    when (f) {
                        InboxBriefModel.Failure.Done -> R.string.brief_failed_done
                        InboxBriefModel.Failure.Snooze -> R.string.brief_failed_snooze
                        InboxBriefModel.Failure.Dismiss -> R.string.brief_failed_dismiss
                        InboxBriefModel.Failure.Keep -> R.string.brief_failed_keep
                        InboxBriefModel.Failure.Save -> R.string.brief_failed
                        InboxBriefModel.Failure.BringBack -> R.string.brief_failed_bring_back
                    },
                ),
                Modifier.testTag(A11y.Brief.ERROR),
                style = MaterialTheme.typography.bodyMedium,
                color = DecoColors.destructive,
            )
        }
    }
    state.heldRow?.let { row -> RowSheet(model, row, open) }
    // "Desfazer": at the window's foot over the summary; over the triage, the triage draws it above its buttons.
    if (state.triage == null) state.undo?.let { BriefUndoPopup(it, model) }
}

@Composable
private fun Headline(message: Message, state: InboxBriefModel.State) {
    val hour = Instant.ofEpochMilli(message.ts.toLong()).atZone(ZoneId.systemDefault()).hour
    val hello = stringResource(if (hour < 12) R.string.brief_morning else if (hour < 18) R.string.brief_afternoon else R.string.brief_evening)
    val total = state.groups.total
    val parts = buildList {
        if (total.needs > 0) add(true to pluralStringResource(R.plurals.brief_needs, total.needs, total.needs))
        if (total.done > 0) add(false to pluralStringResource(R.plurals.brief_done, total.done, total.done))
        if (total.stuck > 0) add(false to pluralStringResource(R.plurals.brief_stuck, total.stuck, total.stuck))
    }
    val and = stringResource(R.string.brief_and)
    val none = stringResource(R.string.brief_none)
    val triaging = state.endKind != null
    val text = buildAnnotatedString {
        append(hello)
        state.brief.name?.let { append(", $it") }
        append(". ")
        if (parts.isEmpty()) append(none)
        parts.forEachIndexed { i, (strong, part) ->
            if (i > 0) append(if (i == parts.lastIndex) " $and " else ", ")
            if (strong && !triaging) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
        }
        if (parts.isNotEmpty()) append(".")
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = if (triaging) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )
}

/** A box: the card of a message (web `rounded-surface border bg-card`). */
@Composable
private fun BriefBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth()
            .clip(Radius.cardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape),
        content = content,
    )
}

/** A box's head: its icon, its name and its count (web HEAD); [trailing]: "Concluir todas". */
@Composable
private fun BoxHead(iconRes: Int, title: String, trailing: (@Composable () -> Unit)? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(start = Spacing.lg, end = Spacing.md, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(painterResource(iconRes), null, Modifier.size(IconSize.xs), tint = muted)
        // The name wraps rather than leave the box (Pamela: important text makes the box taller).
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = muted)
        trailing?.invoke()
    }
    HorizontalDivider()
}

/** A quiet line at a box's foot: "+N mais" / "Mostrar menos", "Dispensar N paradas…" (web MORE). */
@Composable
private fun FootLine(text: String, tag: String, iconRes: Int? = null, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (iconRes != null) Icon(painterResource(iconRes), null, Modifier.size(IconSize.xs), tint = muted)
        Text(text, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

/**
 * One row of a box: its room, its title (up to two lines, then "…") and its line below; a tap opens the thread and, on
 * what needs you or looks done, a long press opens its actions ([onHold]). [trailing]: "Lembrar".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoxRow(
    row: InboxBrief.Row,
    tag: String,
    icon: @Composable (InboxBrief.Row) -> Unit,
    onOpen: () -> Unit,
    onHold: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
    line: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val actions = stringResource(R.string.brief_row_actions)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onHold?.let { hold -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); hold() } },
                onLongClickLabel = if (onHold != null) actions else null,
            )
            .padding(start = Spacing.lg, end = if (trailing != null) Spacing.md else Spacing.lg, top = Spacing.sm, bottom = Spacing.sm)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon(row)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(row.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            line()
        }
        trailing?.invoke()
    }
}

@Composable
internal fun verb(verb: String) = stringResource(
    when (verb) {
        "decide" -> R.string.brief_verb_decide
        "approve" -> R.string.brief_verb_approve
        "review" -> R.string.brief_verb_review
        // A broadcast: "do" to mark it done (Feito), "confirm" to mark it read (Ciente), decocms/chat#1381.
        "do" -> R.string.brief_verb_do
        "confirm" -> R.string.brief_verb_confirm
        else -> R.string.brief_verb_reply
    },
)

/** Why a row looks done, in a few words (web SmartBrief proofText). */
@Composable
internal fun proofText(d: InboxBrief.Done): String = when (Brief.proof(d)) {
    Brief.Proof.Said -> "“${d.quote.orEmpty()}”"
    Brief.Proof.Tasks -> stringResource(R.string.brief_proof_tasks)
    Brief.Proof.Delivered -> stringResource(R.string.brief_proof_delivered_one)
}

/** Why a dismissed thread came back ("seu agent pede ok"). */
@Composable
internal fun backText(back: Brief.Back): String = stringResource(
    when (back) {
        Brief.Back.Agent -> R.string.brief_back_agent
        Brief.Back.Mention -> R.string.brief_back_mention
        Brief.Back.Review -> R.string.brief_back_review
        Brief.Back.Task -> R.string.brief_back_task
        Brief.Back.Reminder -> R.string.brief_back_reminder
        Brief.Back.Broadcast -> R.string.brief_back_broadcast
        Brief.Back.Restored -> R.string.brief_back_restored
    },
)

/** "↩ voltou: seu agent pede ok": a pill in the link colour (web data-brief-back). */
@Composable
internal fun BackPill(back: Brief.Back, modifier: Modifier = Modifier) = BackPill(backText(back), modifier)

/** "↩ voltou: [reason]" ("nova resposta" in the triage, decocms/chat#1763). */
@Composable
internal fun BackPill(reason: String, modifier: Modifier = Modifier) {
    val link = MaterialTheme.colorScheme.primary
    Row(
        modifier.clip(CircleShape).background(link.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(painterResource(R.drawable.ic_brief_back), null, Modifier.size(11.dp), tint = link)
        Text(
            stringResource(R.string.brief_back_reason, reason),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = link,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Why "Dispensar N paradas…" offers a row. */
@Composable
private fun whyText(row: InboxBrief.Sweep): String = stringResource(
    when (Brief.why(row)) {
        Brief.Why.Resolved -> R.string.brief_why_resolved
        Brief.Why.Moved -> R.string.brief_why_moved
        Brief.Why.Read -> R.string.brief_why_read
    },
)

/** "4 concluídas · 3 adiadas · 1 respondida · 3 dispensadas · 1 mantida aberta". */
@Composable
private fun countLine(c: Brief.Counts): String = listOfNotNull(
    if (c.done > 0) pluralStringResource(R.plurals.brief_end_done, c.done, c.done) else null,
    if (c.snoozed > 0) pluralStringResource(R.plurals.brief_end_snoozed, c.snoozed, c.snoozed) else null,
    if (c.replied > 0) pluralStringResource(R.plurals.brief_end_replied, c.replied, c.replied) else null,
    if (c.dismissed > 0) pluralStringResource(R.plurals.brief_end_dismissed, c.dismissed, c.dismissed) else null,
    if (c.kept > 0) pluralStringResource(R.plurals.triage_end_kept, c.kept, c.kept) else null,
).joinToString(" · ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Summary(
    model: InboxBriefModel,
    state: InboxBriefModel.State,
    icon: @Composable (InboxBrief.Row) -> Unit,
    open: (InboxBrief.Row) -> Unit,
) {
    val groups = state.groups
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var moreNeeds by rememberSaveable { mutableStateOf(false) }
    var moreDone by rememberSaveable { mutableStateOf(false) }
    var moreStuck by rememberSaveable { mutableStateOf(false) }
    val now = System.currentTimeMillis()

    // "Triar agora" on top, optional (mock v5, note 1); "Continuar triagem" once something was done today (decocms/chat#1763).
    val queue = state.queue
    val doneToday = state.doneToday
    if (queue.isNotEmpty()) {
        BriefBox(Modifier.testTag(A11y.Brief.CTA)) {
            FlowRow(
                Modifier.padding(Spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                DecoButton.Base(
                    onClick = { model.startTriage() },
                    variant = DecoButton.Variant.Default,
                    modifier = Modifier.testTag(A11y.Brief.TRIAGE),
                    size = DecoButton.Size.Lg,
                ) {
                    Icon(painterResource(R.drawable.ic_brief_list), null, Modifier.size(IconSize.xs))
                    Text(stringResource(if (doneToday > 0) R.string.brief_continue_triage else R.string.brief_triage))
                }
                Text(
                    if (doneToday > 0) {
                        stringResource(R.string.brief_done_waiting, doneToday, queue.size)
                    } else {
                        pluralStringResource(R.plurals.brief_triage_items_optional, queue.size, queue.size, Brief.triageMinutes(queue.size))
                    },
                    Modifier.testTag(A11y.Brief.DONE_TODAY),
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
        }
    }

    val counts = state.counts
    if (state.receipts.isNotEmpty() && counts.any) {
        Row(Modifier.testTag(A11y.Brief.HANDLED), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.padding(top = 3.dp).size(IconSize.xs), tint = DecoColors.success)
            Text(stringResource(R.string.brief_done_here, countLine(counts)), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }

    val sweep = state.sweep
    val dismissed = state.dismissed
    if (groups.needs.isNotEmpty()) {
        BriefBox(Modifier.testTag(A11y.Brief.NEEDS)) {
            BoxHead(R.drawable.ic_room_alert_circle, stringResource(R.string.brief_needs_head, groups.total.needs))
            for (n in if (moreNeeds) groups.needs else groups.needs.take(Brief.ROWS_NEEDS)) {
                val late = Brief.late(n, now)
                BoxRow(n, A11y.Brief.need(n.key), icon, onOpen = { open(n) }, onHold = { model.hold(n.key) }) {
                    NeedLine(n, late, now)
                }
                HorizontalDivider()
            }
            if (groups.needs.size > Brief.ROWS_NEEDS) {
                FootLine(
                    if (moreNeeds) stringResource(R.string.brief_less) else stringResource(R.string.brief_more, groups.needs.size - Brief.ROWS_NEEDS),
                    A11y.Brief.NEEDS_MORE,
                ) { moreNeeds = !moreNeeds }
                if (sweep.isNotEmpty() && !state.sweeping) HorizontalDivider()
            }
            if (sweep.isNotEmpty() && !state.sweeping) {
                FootLine(
                    pluralStringResource(R.plurals.brief_sweep_open, sweep.size, sweep.size),
                    A11y.Brief.SWEEP_OPEN, R.drawable.ic_room_bell_off, model::openSweep,
                )
            }
            if (dismissed.isNotEmpty() && !state.showDismissed) {
                if (sweep.isNotEmpty() && !state.sweeping || groups.needs.size > Brief.ROWS_NEEDS) HorizontalDivider()
                DismissedOpen(dismissed.size) { model.showDismissed(true) }
            }
        }
    } else if (dismissed.isNotEmpty() && !state.showDismissed) {
        // Nothing needs you: the line stands alone, with no box.
        DismissedOpen(dismissed.size) { model.showDismissed(true) }
    }

    if (state.sweeping && sweep.isNotEmpty()) SweepBox(model, state, icon)
    if (state.showDismissed && dismissed.isNotEmpty()) DismissedBox(model, state, icon)

    if (groups.done.isNotEmpty()) {
        BriefBox(Modifier.testTag(A11y.Brief.DONE_LIST)) {
            BoxHead(R.drawable.ic_chat_check, stringResource(R.string.brief_done_head, groups.total.done)) {
                DecoButton.Base(
                    onClick = model::concludeAll,
                    variant = DecoButton.Variant.Outline,
                    modifier = Modifier.testTag(A11y.Brief.CONCLUDE),
                    size = DecoButton.Size.Sm,
                ) { Text(stringResource(R.string.brief_conclude_all_short), maxLines = 1) }
            }
            for (d in if (moreDone) groups.done else groups.done.take(Brief.ROWS_DONE)) {
                BoxRow(d, A11y.Brief.done(d.key), icon, onOpen = { open(d) }, onHold = { model.hold(d.key) }) {
                    Text(proofText(d), style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider()
            }
            if (groups.done.size > Brief.ROWS_DONE) {
                FootLine(
                    if (moreDone) stringResource(R.string.brief_less) else stringResource(R.string.brief_more, groups.done.size - Brief.ROWS_DONE),
                    A11y.Brief.DONE_MORE,
                ) { moreDone = !moreDone }
            }
        }
    }

    if (groups.stuck.isNotEmpty()) {
        BriefBox(Modifier.testTag(A11y.Brief.STUCK_LIST)) {
            BoxHead(R.drawable.ic_brief_clock, stringResource(R.string.brief_stuck_head, groups.total.stuck))
            for (s in if (moreStuck) groups.stuck else groups.stuck.take(Brief.ROWS_STUCK)) {
                val who = s.who
                BoxRow(
                    s, A11y.Brief.stuck(s.key), icon, onOpen = { open(s) }, onHold = null,
                    trailing = if (who != null && state.asking != s.key) {
                        {
                            DecoButton.Base(
                                onClick = { model.ask(s.key) },
                                variant = DecoButton.Variant.Outline,
                                modifier = Modifier.testTag(A11y.Brief.remind(s.key)),
                                size = DecoButton.Size.Sm,
                            ) { Text(stringResource(R.string.brief_remind_short), maxLines = 1) }
                        }
                    } else {
                        null
                    },
                ) {
                    Text(
                        listOfNotNull(who?.let { stringResource(R.string.brief_waits, it.name) }, RelativeTime.relative(s.since, now)).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (who != null && state.asking == s.key) RemindConfirm(model, state, s, who)
                HorizontalDivider()
            }
            if (groups.stuck.size > Brief.ROWS_STUCK) {
                FootLine(
                    if (moreStuck) stringResource(R.string.brief_less) else stringResource(R.string.brief_more, groups.stuck.size - Brief.ROWS_STUCK),
                    A11y.Brief.STUCK_MORE,
                ) { moreStuck = !moreStuck }
            }
        }
    }
}

/** "decidir · há 2 d" (red when a decision waits more than a day) and, when it came back, "voltou: …" (it wraps). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NeedLine(n: InboxBrief.Need, late: Boolean, now: Long) {
    val back = Brief.back(n)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(
            "${verb(n.verb)} · ${RelativeTime.relative(n.since, now)}",
            style = MaterialTheme.typography.labelSmall,
            color = if (late) DecoColors.destructive else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (back != null) BackPill(back, Modifier.testTag(A11y.Brief.back(n.key)))
    }
}

@Composable
private fun RemindConfirm(model: InboxBriefModel, state: InboxBriefModel.State, s: InboxBrief.Stuck, who: InboxBrief.Person) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val text = stringResource(R.string.brief_remind_text, Brief.remindTag(who))
    HorizontalDivider()
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = muted)) { append(stringResource(R.string.brief_remind_preview)) }
                append(" ")
                append(text)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.End)) {
            TextButton(onClick = { model.ask(null) }, enabled = !state.sending, modifier = Modifier.testTag(A11y.Brief.REMIND_CANCEL)) {
                Text(stringResource(R.string.brief_cancel))
            }
            Button(onClick = { model.remind(s, text) }, enabled = !state.sending, modifier = Modifier.testTag(A11y.Brief.REMIND_SEND)) {
                Text(stringResource(R.string.brief_send))
            }
        }
    }
}

/**
 * "Dispensar N paradas…" (inbox.brief-dismiss-rest): the list to review in place, every row checked, each with why it is
 * offered; uncheck what stays and confirm "Dispensar N"; Cancelar closes it with nothing changed.
 */
@Composable
private fun SweepBox(model: InboxBriefModel, state: InboxBriefModel.State, icon: @Composable (InboxBrief.Row) -> Unit) {
    val sweep = state.sweep
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BriefBox(Modifier.testTag(A11y.Brief.SWEEP)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(pluralStringResource(R.plurals.brief_sweep_title, sweep.size, sweep.size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.brief_sweep_hint), style = MaterialTheme.typography.labelSmall, color = muted)
        }
        HorizontalDivider()
        for (s in sweep) {
            val on = s.key in state.picked
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    .toggleable(value = on, role = Role.Checkbox) { model.pick(s.key, it) }
                    .padding(start = Spacing.xs, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xs)
                    .testTag(A11y.Brief.sweepRow(s.key)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Checkbox(checked = on, onCheckedChange = null)
                icon(s)
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    // Why it is offered is what you decide on: it wraps, never cut.
                    Text("${verb(s.verb)} · ${whyText(s)}", style = MaterialTheme.typography.labelSmall, color = muted)
                }
            }
            HorizontalDivider()
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = model::cancelSweep, modifier = Modifier.testTag(A11y.Brief.SWEEP_CANCEL)) {
                Text(stringResource(R.string.brief_cancel), maxLines = 1)
            }
            Button(onClick = model::confirmSweep, enabled = state.picked.isNotEmpty(), modifier = Modifier.testTag(A11y.Brief.SWEEP_CONFIRM)) {
                Text(stringResource(R.string.brief_sweep_confirm, state.picked.count { k -> sweep.any { it.key == k } }), maxLines = 1)
            }
        }
    }
}

/**
 * A long press on a row: its actions in a sheet (web SmartBrief's Drawer; mock v5 1b): the row on top, then Abrir a
 * thread, Concluir, and Adiar até amanhã 9h + Dispensar até precisar de você (what needs you) or Não fechar (what looks
 * done), and Cancelar.
 */
@Composable
private fun RowSheet(model: InboxBriefModel, row: InboxBrief.Row, open: (InboxBrief.Row) -> Unit) {
    val container = LocalAppContainer.current
    val meState by container.me.state.collectAsStateWithLifecycle()
    val book = meState.me?.books.orEmpty().firstOrNull { it.id == row.book }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    DecoSheet(onDismiss = { model.hold(null) }, modifier = Modifier.testTag(A11y.Brief.SHEET), skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth().padding(bottom = Spacing.md)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                RoomIcon(roomId = row.book, title = row.room, icon = book?.icon, tint = book?.tint, size = 24.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(row.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${row.room} · ${if (row is InboxBrief.Need) verb(row.verb) else stringResource(R.string.brief_looks_done)}",
                        style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    (row as? InboxBrief.Need)?.let(Brief::back)?.let { BackPill(it) }
                }
            }
            HorizontalDivider()
            SheetAction(R.drawable.ic_triage_external, stringResource(R.string.triage_open), A11y.Brief.SHEET_OPEN) { close(then = { open(row) }) }
            SheetAction(R.drawable.ic_chat_check, stringResource(R.string.brief_act_conclude), A11y.Brief.SHEET_CONCLUDE) { close(then = { model.conclude(row) }) }
            if (row is InboxBrief.Done) {
                SheetAction(R.drawable.ic_chat_close, stringResource(R.string.brief_keep), A11y.Brief.SHEET_KEEP) { close(then = { model.keep(row) }) }
            } else {
                SheetAction(R.drawable.ic_brief_clock, stringResource(R.string.brief_snooze_tomorrow), A11y.Brief.SHEET_SNOOZE) { close(then = { model.snooze(row) }) }
                SheetAction(R.drawable.ic_room_bell_off, stringResource(R.string.brief_dismiss_until), A11y.Brief.SHEET_DISMISS) { close(then = { model.dismiss(row) }) }
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.brief_cancel),
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { close(then = {}) }
                    .padding(vertical = Spacing.md).testTag(A11y.Brief.SHEET_CANCEL),
                style = MaterialTheme.typography.bodyLarge,
                color = muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SheetAction(iconRes: Int, label: String, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.screen, vertical = Spacing.md).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Icon(painterResource(iconRes), null, Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurface)
        // The whole action, never cut: it wraps on a narrow phone or a large font.
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * "Tudo em dia" (mock v5, note 6): Dex with no background, "X de Y triados em M min", the counts, then "O que vem
 * agora" (when what you snoozed and what you dismissed come back) and "Voltar ao resumo". No confetti. On a phone the
 * picture sits on top.
 */
@Composable
private fun EndCard(model: InboxBriefModel, state: InboxBriefModel.State) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val c = state.counts
    val counts = countLine(c)
    BriefBox(Modifier.testTag(A11y.Brief.END_CARD)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Image(
                painterResource(R.drawable.brief_dex_relax),
                contentDescription = null,
                modifier = Modifier.padding(bottom = Spacing.sm).width(116.dp),
            )
            Text(stringResource(R.string.brief_all_clear), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.brief_done_today, state.doneToday),
                Modifier.testTag(A11y.Brief.DONE_TODAY),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
            if (counts.isNotEmpty()) Text(counts, Modifier.testTag(A11y.Brief.COUNTS), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.md, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val next = listOfNotNull(
                when {
                    c.snoozed == 1 -> stringResource(R.string.brief_next_snoozed_one)
                    c.snoozed > 1 -> stringResource(R.string.brief_next_snoozed)
                    else -> null
                },
                when {
                    c.dismissed == 1 -> stringResource(R.string.brief_next_dismissed_one)
                    c.dismissed > 1 -> stringResource(R.string.brief_next_dismissed)
                    else -> null
                },
            ).joinToString(" ").ifEmpty { stringResource(R.string.brief_next_default) }
            val see = stringResource(R.string.brief_dismissed_see)
            val dismissed = state.dismissed.isNotEmpty()
            Row(Modifier.testTag(A11y.Brief.NEXT), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(R.drawable.ic_brief_sun), null, Modifier.padding(top = 2.dp).size(IconSize.sm), tint = muted)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)) { append(stringResource(R.string.brief_next_title)) }
                        append(" ")
                        append(next)
                        // "Ver as dispensadas" (decocms/chat#1763): back to the summary, with "Dispensadas hoje" open.
                        if (dismissed) {
                            append(" ")
                            withLink(LinkAnnotation.Clickable("dismissed", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) {
                                model.back()
                                model.showDismissed(true)
                            }) { append(see) }
                        }
                    },
                    Modifier.then(if (dismissed) Modifier.testTag(A11y.Brief.DISMISSED_LINK) else Modifier),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
            }
            DecoButton.Base(
                onClick = model::back,
                variant = DecoButton.Variant.Outline,
                modifier = Modifier.testTag(A11y.Brief.BACK),
                size = DecoButton.Size.Sm,
            ) { Text(stringResource(R.string.brief_back_to_summary)) }
        }
    }
}

/** "Tudo em dia", once seen: one line (✓ **Tudo em dia** · the counts · voltar ao resumo). */
@Composable
private fun EndLine(state: InboxBriefModel.State, onBack: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val counts = countLine(state.counts)
    val back = stringResource(R.string.brief_back)
    Row(Modifier.padding(top = Spacing.xs).testTag(A11y.Brief.END), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.padding(top = 4.dp).size(IconSize.xs), tint = DecoColors.success)
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)) { append(stringResource(R.string.brief_all_clear)) }
                if (counts.isNotEmpty()) append(" · $counts")
                append(" · ")
                withLink(LinkAnnotation.Clickable("back", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) { onBack() }) { append(back) }
            },
            Modifier.testTag(A11y.Brief.BACK_LINK),
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
        )
    }
}

/** "N dispensadas · ver": a quiet line (eye-off) at the foot of Precisa de você, or alone when that box is empty. */
@Composable
private fun DismissedOpen(n: Int, onClick: () -> Unit) =
    FootLine(pluralStringResource(R.plurals.brief_dismissed_open, n, n), A11y.Brief.DISMISSED_OPEN, R.drawable.ic_brief_eye_off, onClick)

/**
 * "Dispensadas hoje" (inbox.brief-dismissed, mock v9): in place, what you dismissed privately today and is still out,
 * each with its room, "dispensada há X" and "Trazer de volta" (`thread.undismiss` via list: its row then says "voltou:
 * você trouxe de volta"); the ✕ closes it.
 */
@Composable
private fun DismissedBox(model: InboxBriefModel, state: InboxBriefModel.State, icon: @Composable (InboxBrief.Row) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val now = System.currentTimeMillis()
    BriefBox(Modifier.testTag(A11y.Brief.DISMISSED)) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.sm), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = Spacing.sm), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.brief_dismissed_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.brief_dismissed_hint), style = MaterialTheme.typography.labelSmall, color = muted)
            }
            cx.deco.android.designsystem.IconButton(onClick = { model.showDismissed(false) }, Modifier.testTag(A11y.Brief.DISMISSED_CLOSE)) {
                Icon(painterResource(R.drawable.ic_chat_close), stringResource(R.string.chat_close), Modifier.size(IconSize.sm), tint = muted)
            }
        }
        HorizontalDivider()
        for (d in state.dismissed) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    .padding(start = Spacing.lg, end = Spacing.md, top = Spacing.sm, bottom = Spacing.sm)
                    .testTag(A11y.Brief.dismissedRow(d.key)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                icon(d)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(d.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.brief_dismissed_since, RelativeTime.relative(d.since, now)),
                        style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                DecoButton.Base(
                    onClick = { model.bringBack(d) },
                    variant = DecoButton.Variant.Outline,
                    modifier = Modifier.testTag(A11y.Brief.bringBack(d.key)),
                    size = DecoButton.Size.Sm,
                    enabled = d.key !in state.bringing,
                ) { Text(stringResource(R.string.brief_bring_back), maxLines = 1) }
            }
            HorizontalDivider()
        }
    }
}
