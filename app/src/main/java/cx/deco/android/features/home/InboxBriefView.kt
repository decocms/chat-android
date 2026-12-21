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
 * first) and "Triar agora": one row at a time in this message (what needs you, what looks done, what is stuck), with
 * Concluir / Adiar / Responder / Próxima (on a "parece concluída": Concluir / Manter aberta / Abrir / Próxima), a
 * one-line receipt for each, and one muted line at the end. The keys of the web are buttons here.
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
        if (state.triage != null) {
            Triage(model, state, icon) { open(it) }
        } else {
            Groups(model, state, icon, open)
        }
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
    val triaging = state.triage != null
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
private fun verb(verb: String) = stringResource(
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
private fun proofText(d: InboxBrief.Done): String = when (Brief.proof(d)) {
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

@Composable
private fun Triage(
    model: InboxBriefModel,
    state: InboxBriefModel.State,
    icon: @Composable (InboxBrief.Row) -> Unit,
    open: (InboxBrief.Row) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (state.receipts.isNotEmpty()) {
        Column(Modifier.testTag(A11y.Brief.RECEIPTS), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            for (r in state.receipts) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Icon(
                        painterResource(
                            when (r.did) {
                                Brief.Did.Snoozed -> R.drawable.ic_brief_clock
                                Brief.Did.Replied -> R.drawable.ic_chat_reply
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
                            Brief.Did.Snoozed -> stringResource(R.string.brief_did_snoozed)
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
    val current = state.current
    if (current != null) {
        val (row, index) = current
        val of = state.triage?.keys?.size ?: 0
        BriefBox(Modifier.testTag(A11y.Brief.card(row.key))) {
            Row(
                Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                icon(row)
                Text(
                    "${row.room} · " + when (row) {
                        is InboxBrief.Need -> verb(row.verb)
                        is InboxBrief.Done -> stringResource(R.string.brief_looks_done)
                        is InboxBrief.Stuck -> stringResource(R.string.brief_stuck_since, RelativeTime.relative(row.since))
                    },
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                LinearProgressIndicator(
                    progress = { (index + 1f) / maxOf(1, of) },
                    modifier = Modifier.width(56.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    drawStopIndicator = {},
                )
                Text(stringResource(R.string.brief_of, index + 1, of), Modifier.testTag(A11y.Brief.PROGRESS), style = MaterialTheme.typography.labelSmall, color = muted)
            }
            Column(Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(row.title, style = MaterialTheme.typography.titleMedium)
                when (row) {
                    is InboxBrief.Need -> row.line?.let { line ->
                        Text(listOfNotNull(row.who, line).joinToString(": "), style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                    is InboxBrief.Stuck -> StuckLine(row)
                    // Why it looks done, as a green pill (web data-brief-proof).
                    is InboxBrief.Done -> Row(
                        Modifier.clip(RoundedCornerShape(6.dp)).background(DecoColors.success.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.size(12.dp), tint = DecoColors.success)
                        Text(proofText(row), style = MaterialTheme.typography.labelSmall, color = DecoColors.success, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            HorizontalDivider()
            // Four verbs as buttons (the web's E / S / R / J), two by two so each is a thumb's width.
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)).padding(Spacing.md)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Button(
                        onClick = { model.act(InboxBriefModel.Act.Conclude) },
                        modifier = Modifier.weight(1f).testTag(A11y.Brief.ACT_CONCLUDE),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface),
                    ) { Text(stringResource(R.string.brief_act_conclude)) }
                    // A "parece concluída": Manter aberta and Abrir in place of Adiar and Responder (web SmartBrief).
                    if (row is InboxBrief.Done) {
                        OutlinedButton(onClick = { model.act(InboxBriefModel.Act.Keep) }, Modifier.weight(1f).testTag(A11y.Brief.ACT_KEEP)) {
                            Text(stringResource(R.string.brief_act_keep), maxLines = 1)
                        }
                    } else {
                        OutlinedButton(onClick = { model.act(InboxBriefModel.Act.Snooze) }, Modifier.weight(1f).testTag(A11y.Brief.ACT_SNOOZE)) {
                            Text(stringResource(R.string.brief_act_snooze))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    if (row is InboxBrief.Done) {
                        OutlinedButton(
                            onClick = { model.act(InboxBriefModel.Act.Open)?.let(open) },
                            modifier = Modifier.weight(1f).testTag(A11y.Brief.ACT_OPEN),
                        ) { Text(stringResource(R.string.brief_act_open)) }
                    } else {
                        OutlinedButton(
                            onClick = { model.act(InboxBriefModel.Act.Reply)?.let(open) },
                            modifier = Modifier.weight(1f).testTag(A11y.Brief.ACT_REPLY),
                        ) { Text(stringResource(R.string.brief_act_reply)) }
                    }
                    OutlinedButton(onClick = { model.act(InboxBriefModel.Act.Next) }, Modifier.weight(1f).testTag(A11y.Brief.ACT_NEXT)) {
                        Text(stringResource(R.string.brief_act_next))
                    }
                }
                TextButton(onClick = model::stopTriage, modifier = Modifier.align(Alignment.End).testTag(A11y.Brief.ACT_STOP)) {
                    Text(stringResource(R.string.brief_act_stop), color = muted)
                }
            }
        }
    } else {
        // The end: one quiet line in the chat's flow, as a receipt (Pamela: no big card).
        EndLine(state, onBack = model::stopTriage)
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
    Row(Modifier.testTag(A11y.Brief.END), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.padding(top = 3.dp).size(IconSize.xs), tint = DecoColors.success)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)) { append(title) }
                    append(" · $line")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )
            Text(
                stringResource(R.string.brief_back),
                Modifier.clickable(onClick = onBack).testTag(A11y.Brief.BACK),
                style = MaterialTheme.typography.bodyMedium.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                color = muted,
            )
        }
    }
}
