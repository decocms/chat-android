package cx.deco.android.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.features.chat.LocalChatNavigator
import java.time.Instant
import java.time.ZoneId

/**
 * chat's summary of the day in the smart Inbox (web `SmartBrief.svelte`, decocms/chat #1355), drawn from its card's
 * state in place of the plain card: the greeting with the counts, "Precisa de você" (a tap opens the thread),
 * "Parecem concluídas" one by one (a tap opens, ✓ concludes, x keeps it open, each with 5 s of "Desfazer" in
 * the row's place; "Concluir todas (N)"), the stuck threads ("Lembrar" asks
 * first) and "Triar agora", which opens the triage as a focus mode over the Inbox ([TriageFocus], inbox.triage-focus).
 * Back from it, the summary shows what it did and one muted line at the end, and "Triagem: … · Desfazer" for 8 s.
 */
@Composable
fun InboxBriefView(message: Message, brief: InboxBrief, roomId: String) {
    val container = LocalAppContainer.current
    val navigator = LocalChatNavigator.current
    val model = remember(roomId, message.id) {
        InboxBriefs.model(roomId, message.id, brief) { ApiBriefPort(container.api, container.realtime, container.me) }
    }
    LaunchedEffect(model, brief) { model.update(brief) }
    val state by model.state.collectAsStateWithLifecycle()
    // Leaving the summary, or the app going to the background, sends what waits at once (web onDestroy → flush).
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(model, lifecycle) {
        val stop = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) model.leave() }
        lifecycle.addObserver(stop)
        onDispose {
            lifecycle.removeObserver(stop)
            model.leave()
        }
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
        if (state.end) {
            End(model, state)
        } else {
            Groups(model, state, icon, open)
        }
        // "Triar agora": the focus mode over the Inbox (inbox.triage-focus).
        if (state.triage != null) TriageFocus(model, state, icon, open)
        // "Triagem: 1 concluída, 1 adiada · Desfazer": the room's snackbar, 8 s (web and desktop: the DS snackbar).
        state.exit?.let { ExitNotice(it, model) }
        state.pending?.takeUnless { it.inline }?.let { p ->
            Row(Modifier.testTag(A11y.Brief.UNDO), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.size(IconSize.xs), tint = DecoColors.success)
                Text(
                    when (p.label) {
                        InboxBriefModel.Label.DoneMany -> pluralStringResource(R.plurals.brief_did_batch_title, p.n, p.n)
                        InboxBriefModel.Label.DoneOne -> stringResource(R.string.brief_undo_done_one)
                        InboxBriefModel.Label.Snoozed -> stringResource(R.string.brief_undo_snoozed)
                        InboxBriefModel.Label.Kept -> stringResource(R.string.brief_done_kept)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = model::undo) {
                    Icon(painterResource(R.drawable.ic_room_undo), null, Modifier.size(IconSize.xs))
                    Spacer(Modifier.width(Spacing.xs))
                    Text(stringResource(R.string.brief_undo))
                }
            }
        }
        if (state.failed) {
            Text(stringResource(R.string.brief_failed), Modifier.testTag(A11y.Brief.ERROR), style = MaterialTheme.typography.bodyMedium, color = DecoColors.destructive)
        }
    }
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
    val triaging = state.end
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

/** A group's box: the card of a message (web `rounded-surface border bg-card`). */
@Composable
private fun BriefBox(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth()
            .clip(Radius.cardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape),
        content = content,
    )
}

private const val SHOWN = 5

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

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
/** Why a row looks done, in a few words (web SmartBrief proofText). */
@Composable
internal fun proofText(d: InboxBrief.Done): String = when (Brief.proof(d)) {
    Brief.Proof.Said -> "“${d.quote.orEmpty()}”"
    Brief.Proof.Tasks -> stringResource(R.string.brief_proof_tasks)
    Brief.Proof.Delivered -> stringResource(R.string.brief_proof_delivered_one)
}

@Composable
private fun Groups(
    model: InboxBriefModel,
    state: InboxBriefModel.State,
    icon: @Composable (InboxBrief.Row) -> Unit,
    open: (InboxBrief.Row) -> Unit,
) {
    val groups = state.groups
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var allNeeds by rememberSaveable { mutableStateOf(false) }
    val now = System.currentTimeMillis()

    if (groups.needs.isNotEmpty()) {
        BriefBox {
            Row(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_room_alert_circle), null, Modifier.size(IconSize.xs), tint = muted)
                Spacer(Modifier.width(Spacing.sm))
                Text(stringResource(R.string.brief_needs_title), style = MaterialTheme.typography.labelMedium, color = muted)
            }
            for (n in if (allNeeds) groups.needs else groups.needs.take(SHOWN)) {
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { open(n) }.padding(horizontal = Spacing.lg, vertical = Spacing.md)
                        .testTag(A11y.Brief.need(n.key)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    icon(n)
                    Text(n.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${verb(n.verb)} · ${RelativeTime.relative(n.since, now)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (Brief.late(n, now)) DecoColors.destructive else muted,
                    )
                }
            }
            if (groups.needs.size > SHOWN) {
                HorizontalDivider()
                Text(
                    if (allNeeds) stringResource(R.string.brief_less) else stringResource(R.string.brief_more, groups.needs.size - SHOWN),
                    Modifier.fillMaxWidth().clickable { allNeeds = !allNeeds }.padding(horizontal = Spacing.lg, vertical = Spacing.md).testTag(A11y.Brief.NEEDS_MORE),
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                )
            }
        }
    }

    // inbox.done-one-by-one (web SmartBrief, decocms/chat #1379): one row per thread; a tap opens it, ✓ concludes it
    // and x keeps it open (always shown, as on the web's phone); the row handled here turns into its receipt with
    // "Desfazer" for 5 s. "Concluir todas (N)" stays as a secondary button.
    val doneList = state.doneList
    if (doneList.isNotEmpty()) {
        val doneCount = groups.total.done + doneList.count { it.did != null }
        BriefBox(Modifier.testTag(A11y.Brief.DONE_LIST)) {
            Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                Badge(R.drawable.ic_chat_check, DecoColors.success)
                Column(Modifier.weight(1f)) {
                    Text(pluralStringResource(R.plurals.brief_done, doneCount, doneCount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.brief_done_hint), style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (groups.done.isNotEmpty()) {
                OutlinedButton(onClick = model::concludeAll, Modifier.padding(start = Spacing.lg, bottom = Spacing.lg).testTag(A11y.Brief.CONCLUDE)) {
                    Text(stringResource(R.string.brief_conclude_all, groups.done.size))
                }
            }
            for (item in doneList) {
                val d = item.row
                HorizontalDivider()
                if (item.did != null) {
                    val kept = item.did == Brief.Did.Kept
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).background(DecoColors.success.copy(alpha = 0.05f))
                            .padding(start = Spacing.lg, end = Spacing.sm).testTag(A11y.Brief.doneReceipt(d.key)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Icon(
                            painterResource(if (kept) R.drawable.ic_chat_close else R.drawable.ic_chat_check), null, Modifier.size(IconSize.xs),
                            tint = if (kept) muted else DecoColors.success,
                        )
                        Text(d.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(if (kept) R.string.brief_done_kept else R.string.brief_undo_done_one),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = model::undo) {
                            Icon(painterResource(R.drawable.ic_room_undo), null, Modifier.size(IconSize.xs))
                            Spacer(Modifier.width(Spacing.xs))
                            Text(stringResource(R.string.brief_undo))
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth().testTag(A11y.Brief.done(d.key)), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).heightIn(min = 48.dp).clickable { open(d) }.padding(start = Spacing.lg, top = Spacing.sm, bottom = Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            icon(d)
                            Column(Modifier.weight(1f)) {
                                Text(d.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${proofText(d)} · ${d.room}", style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { model.conclude(d, inline = true) }, Modifier.testTag(A11y.Brief.doneConclude(d.key))) {
                            Icon(painterResource(R.drawable.ic_chat_check), stringResource(R.string.brief_act_conclude), Modifier.size(IconSize.sm), tint = DecoColors.success)
                        }
                        IconButton(onClick = { model.keep(d, inline = true) }, Modifier.testTag(A11y.Brief.doneKeep(d.key))) {
                            Icon(painterResource(R.drawable.ic_chat_close), stringResource(R.string.brief_keep), Modifier.size(IconSize.sm), tint = muted)
                        }
                    }
                }
            }
        }
    }

    for (s in groups.stuck) {
        BriefBox(Modifier.testTag(A11y.Brief.stuck(s.key))) {
            Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                Badge(R.drawable.ic_brief_clock, DecoColors.warning)
                Column(Modifier.weight(1f).clickable { open(s) }) {
                    Text(
                        "${s.title} · ${stringResource(R.string.brief_stuck_since, RelativeTime.relative(s.since, now))}",
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    StuckLine(s)
                }
            }
            val who = s.who
            if (who != null && state.asking != s.key) {
                OutlinedButton(
                    onClick = { model.ask(s.key) },
                    modifier = Modifier.padding(start = Spacing.lg, bottom = Spacing.lg).testTag(A11y.Brief.remind(s.key)),
                ) { Text(stringResource(R.string.brief_remind, who.name)) }
            }
            if (who != null && state.asking == s.key) {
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
        }
    }

    val queue = state.queue
    if (queue.isNotEmpty()) {
        FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(Spacing.lg), itemVerticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = model::startTriage,
                modifier = Modifier.testTag(A11y.Brief.TRIAGE),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface),
            ) {
                Icon(painterResource(R.drawable.ic_brief_list), null, Modifier.size(IconSize.xs))
                Spacer(Modifier.width(Spacing.sm))
                Text(stringResource(R.string.brief_triage))
            }
            Text(
                pluralStringResource(R.plurals.brief_triage_items, queue.size, queue.size, Brief.triageMinutes(queue.size)),
                style = MaterialTheme.typography.labelSmall, color = muted,
            )
        }
    }
}

@Composable
private fun StuckLine(s: InboxBrief.Stuck) {
    val line = listOfNotNull(
        s.who?.let { stringResource(R.string.brief_waits, it.name) },
        s.line?.let { stringResource(R.string.brief_you, it) },
    ).joinToString(" · ")
    if (line.isNotEmpty()) {
        Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Badge(icon: Int, tint: Color) {
    Box(Modifier.size(32.dp).clip(Radius.controlShape).background(tint.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(IconSize.sm), tint = tint)
    }
}

/** Back from the triage: what it did, one line each (a reply is only counted), then the end line (web SmartBrief `end`). */
@Composable
private fun End(model: InboxBriefModel, state: InboxBriefModel.State) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shown = state.receipts.filter { it.did != Brief.Did.Replied }
    if (shown.isNotEmpty()) {
        Column(Modifier.testTag(A11y.Brief.RECEIPTS), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            for (r in shown) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Icon(
                        painterResource(
                            when (r.did) {
                                Brief.Did.Snoozed -> R.drawable.ic_brief_clock
                                Brief.Did.Kept -> R.drawable.ic_chat_close
                                else -> R.drawable.ic_chat_check
                            },
                        ),
                        null, Modifier.size(IconSize.xs),
                        tint = if (r.did == Brief.Did.Done) DecoColors.success else muted,
                    )
                    Text(
                        if (r.n != null) pluralStringResource(R.plurals.brief_did_batch_title, r.n, r.n) else r.title,
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when (r.did) {
                            Brief.Did.Done -> stringResource(if (r.n != null) R.string.brief_did_batch else R.string.brief_did_done)
                            Brief.Did.Snoozed -> snoozedText(r.until)
                            Brief.Did.Replied -> stringResource(R.string.brief_did_replied)
                            Brief.Did.Reminded -> stringResource(R.string.brief_did_reminded, r.who.orEmpty())
                            Brief.Did.Kept -> stringResource(R.string.brief_did_kept)
                        },
                        style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1,
                    )
                }
            }
        }
    }
    EndLine(state, onBack = model::back)
}

/** "adiada até amanhã", or until the day picked ("adiada até seg., 28"). */
@Composable
private fun snoozedText(until: Long?): String {
    val zone = ZoneId.systemDefault()
    val day = until?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    val tomorrow = java.time.LocalDate.now(zone).plusDays(1)
    if (day == null || day == tomorrow) return stringResource(R.string.brief_did_snoozed)
    val label = day.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]))
    return stringResource(R.string.triage_did_snoozed_until, label)
}

/** "Triagem: 1 concluída, 1 adiada · Desfazer" in the room's snackbar (web SmartBrief exitTriage); Desfazer brings back what was settled. */
@Composable
private fun ExitNotice(exit: InboxBriefModel.TriageExit, model: InboxBriefModel) {
    val warnings = cx.deco.android.features.chat.LocalWarnings.current
    val c = exit.counts
    val parts = listOfNotNull(
        if (c.done > 0) pluralStringResource(R.plurals.brief_end_done, c.done, c.done) else null,
        if (c.snoozed > 0) pluralStringResource(R.plurals.brief_end_snoozed, c.snoozed, c.snoozed) else null,
        if (c.replied > 0) pluralStringResource(R.plurals.brief_end_replied, c.replied, c.replied) else null,
        if (c.kept > 0) pluralStringResource(R.plurals.triage_end_kept, c.kept, c.kept) else null,
    ).joinToString(", ")
    val text = stringResource(R.string.triage_exit_line, parts)
    androidx.compose.runtime.DisposableEffect(exit.id) {
        warnings?.undo(text, if (exit.undoable) model::undoTriage else null)
        val mine = warnings?.shown?.value
        // Sent already (its 8 s, or the screen left): no "Desfazer" with nothing to bring back.
        onDispose { mine?.let { warnings?.ended(it) } }
    }
}

@Composable
private fun EndLine(state: InboxBriefModel.State, onBack: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val c = state.counts
    val left = state.queue.size
    val parts = listOfNotNull(
        if (c.done > 0) pluralStringResource(R.plurals.brief_end_done, c.done, c.done) else null,
        if (c.snoozed > 0) pluralStringResource(R.plurals.brief_end_snoozed, c.snoozed, c.snoozed) else null,
        if (c.replied > 0) pluralStringResource(R.plurals.brief_end_replied, c.replied, c.replied) else null,
        if (left > 0) stringResource(R.string.brief_end_left, left) else null,
    ).joinToString(", ")
    val line = listOf(parts, stringResource(R.string.brief_end_next)).filter { it.isNotEmpty() }.joinToString(" · ")
    val title = stringResource(if (left > 0) R.string.brief_triage_end else R.string.brief_all_clear)
    // One line, as the web's: ✓ **Fim da triagem** · what was done, what is left · próximo resumo amanhã · voltar ao resumo.
    val back = stringResource(R.string.brief_back)
    Row(Modifier.padding(top = Spacing.xs).testTag(A11y.Brief.END), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.padding(top = 5.dp).size(IconSize.xs), tint = DecoColors.success)
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)) { append(title) }
                append(" · $line · ")
                withLink(
                    androidx.compose.ui.text.LinkAnnotation.Clickable(
                        "back",
                        androidx.compose.ui.text.TextLinkStyles(SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)),
                    ) { onBack() },
                ) { append(back) }
            },
            Modifier.testTag(A11y.Brief.BACK),
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
        )
    }
}
