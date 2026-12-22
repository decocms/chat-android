package cx.deco.android.features.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Broadcast
import cx.deco.android.core.chat.BroadcastDetail
import cx.deco.android.core.chat.BroadcastNudge
import cx.deco.android.core.chat.BroadcastRecipient
import cx.deco.android.core.chat.BroadcastRecipient.Filter
import cx.deco.android.core.chat.BroadcastTrack
import cx.deco.android.core.ui.Avatar
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.features.account.isPortuguese
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A broadcast's tracking card, in the sender's smart Inbox (web broadcasts/BroadcastTracker.svelte): how many did it,
 * are pending, read it and replied, the due day, the first pending people, and the actions in sight: "Ver todos"
 * ([BroadcastPanel]), "Lembrar pendentes" (once in 24 h) and "Encerrar" (after a confirm). The server changes the card
 * in place, so it and an open "Ver todos" follow without a reload.
 */
@Composable
fun BroadcastTrackerCard(track: BroadcastTrack, messageId: Long) {
    val api = LocalAppContainer.current.api
    val navigator = LocalChatNavigator.current
    val scope = rememberCoroutineScope()
    val english = !isPortuguese()
    val c = track.counts
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var nudgeBusy by remember(track.id) { mutableStateOf(false) }
    var nudgeAt by remember(track.id) { mutableStateOf<Long?>(null) }
    var nudged by remember(track.id) { mutableStateOf<Int?>(null) }
    var error by remember(track.id) { mutableStateOf("") }
    var closing by remember { mutableStateOf(false) }
    var closeBusy by remember { mutableStateOf(false) }
    var closeError by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf(false) }
    val nextAt = maxOf(nudgeAt ?: 0L, BroadcastTrack.nudgeNextAt(track.nudgedAt, now) ?: 0L).takeIf { it > 0 }
    LaunchedEffect(nextAt) {
        val at = nextAt ?: return@LaunchedEffect
        delay((at - System.currentTimeMillis()).coerceIn(1_000, 60_000))
        now = System.currentTimeMillis()
    }
    val resources = androidx.compose.ui.platform.LocalResources.current
    // "Não deu para <ação>." on screen, never the server's words: those go to the log (warnings pass 2).
    val failure = { e: Throwable, action: Int -> Warnings.log("broadcast", e); resources.getString(action) }
    val nudge: (Int) -> Unit = nudge@{ pending ->
        if (nudgeBusy || track.closed || nextAt != null || pending == 0) return@nudge
        nudgeBusy = true
        error = ""
        scope.launch {
            runCatching { api.broadcastNudge(track.id) }
                .onSuccess { out ->
                    when (out) {
                        is BroadcastNudge.TooSoon -> nudgeAt = out.nextAt
                        is BroadcastNudge.Sent -> { nudged = out.nudged; nudgeAt = out.nextAt }
                    }
                    now = System.currentTimeMillis()
                }
                .onFailure { error = failure(it, R.string.bt_nudge_failed) }
            nudgeBusy = false
        }
    }
    val actions: @Composable (Boolean, Int) -> Unit = { inPanel, pending ->
        TrackerActions(track, inPanel, pending, nudgeBusy, nextAt, nudged != null, english, onNudge = { nudge(pending) }, onClose = { closing = true })
    }

    Column(
        Modifier.widthIn(max = 640.dp).fillMaxWidth().clip16().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface).testTag("broadcast.track.${track.id}"),
    ) {
        Text(
            headLine(track, track.counts.active, english),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
        )
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LinearProgressIndicator(progress = { c.progress }, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
            Row(Modifier.testTag("broadcast.counts")) {
                Text(doneLabel(c.done, track.ack), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(" · " + waitingLabel(c.waiting), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(
            listOfNotNull(
                stringResource(R.string.bt_read, c.read),
                stringResource(R.string.bt_replied, c.replied),
                if (c.queued > 0) stringResource(R.string.bt_queued, c.queued) else null,
                if (c.failed > 0) stringResource(R.string.bt_failed, c.failed) else null,
                if (c.dismissed > 0) stringResource(R.string.bt_dismissed, c.dismissed) else null,
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp),
        )
        track.waitingNames()?.let { names ->
            Text(
                stringResource(R.string.bt_waiting) + ": " + names,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp).testTag("broadcast.waiting"),
            )
        }
        FlowRow(
            Modifier.padding(top = 12.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = { panel = true }, modifier = Modifier.testTag("broadcast.all")) {
                Text(stringResource(R.string.bt_all), fontWeight = FontWeight.SemiBold)
            }
            actions(false, BroadcastRecipient.nudgeCount(c, null))
        }
        if (error.isNotEmpty()) Text(error, color = DecoColors.destructive, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
    }

    if (panel) {
        BroadcastPanel(track, english, onOpen = { book, thread -> panel = false; navigator?.openRoom(book, thread, null) }, onDismiss = { panel = false }, footer = actions)
    }
    if (closing) {
        AlertDialog(
            onDismissRequest = { if (!closeBusy) closing = false },
            title = { Text(stringResource(R.string.bt_close_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.bt_close_body))
                    if (closeError.isNotEmpty()) Text(closeError, color = DecoColors.destructive, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = !closeBusy, onClick = {
                    closeBusy = true
                    closeError = ""
                    scope.launch {
                        runCatching { api.broadcastClose(track.id) }
                            .onSuccess { closing = false }
                            .onFailure { closeError = failure(it, R.string.bt_close_failed) }
                        closeBusy = false
                    }
                }, modifier = Modifier.testTag("broadcast.close.confirm")) { Text(stringResource(R.string.bt_close), color = DecoColors.destructive) }
            },
            dismissButton = { TextButton(onClick = { closing = false }) { Text(stringResource(R.string.bt_cancel)) } },
        )
    }
}

private fun Modifier.clip16() = this.then(Modifier.clip(RoundedCornerShape(16.dp)))

@Composable
private fun headLine(track: BroadcastTrack, people: Int, english: Boolean): String = listOfNotNull(
    if (people == 1) stringResource(R.string.bt_people_one) else stringResource(R.string.bt_people_many, people),
    track.due?.let { stringResource(R.string.bt_due, Broadcast.dueLabel(it, english)) },
    stringResource(R.string.bt_sent, BroadcastTrack.whenLabel(track.createdAt.toLong(), english)),
).joinToString(" · ")

@Composable
private fun doneLabel(n: Int, ack: Boolean): String = when {
    ack && n == 1 -> stringResource(R.string.bt_acked_one)
    ack -> stringResource(R.string.bt_acked_many, n)
    n == 1 -> stringResource(R.string.bt_done_one)
    else -> stringResource(R.string.bt_done_many, n)
}

@Composable
private fun waitingLabel(n: Int): String =
    if (n == 1) stringResource(R.string.bt_pending_one) else stringResource(R.string.bt_pending_many, n)

/** "Lembrar pendentes" and "Encerrar" (or "Encerrado …"), on the card and in "Ver todos". */
@Composable
private fun TrackerActions(
    track: BroadcastTrack,
    inPanel: Boolean,
    pending: Int,
    busy: Boolean,
    nextAt: Long?,
    nudged: Boolean,
    english: Boolean,
    onNudge: () -> Unit,
    onClose: () -> Unit,
) {
    if (track.closed) {
        Text(
            stringResource(R.string.bt_closed, BroadcastTrack.whenLabel(track.closedAt!!.toLong(), english)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp).testTag("broadcast.closed"),
        )
        return
    }
    val label = if (pending == 1) stringResource(R.string.bt_nudge_one) else stringResource(R.string.bt_nudge_many, pending)
    val enabled = !busy && nextAt == null && pending > 0
    if (inPanel) Button(onClick = onNudge, enabled = enabled, modifier = Modifier.testTag("broadcast.nudge")) { Text(label) }
    else TextButton(onClick = onNudge, enabled = enabled, modifier = Modifier.testTag("broadcast.nudge")) { Text(label) }
    TextButton(onClick = onClose, modifier = Modifier.testTag("broadcast.close")) { Text(stringResource(R.string.bt_close)) }
    if (nextAt != null) {
        val whenText = BroadcastTrack.whenLabel(nextAt, english)
        Text(
            if (nudged) stringResource(R.string.bt_nudge_sent, whenText) else stringResource(R.string.bt_nudge_again, whenText),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).testTag("broadcast.nudgeNext"),
        )
    }
}

/**
 * "Ver todos" (web BroadcastPanel.svelte): one row per person with their face, name, state and time, and their last
 * reply. Filters Pendentes, Feitos (Cientes), Com resposta, and "Fora da conta" when anyone is out. A row opens the
 * person's thread in your DM with them. "Dispensar" takes one person out of the count, with "Desfazer". It reads again
 * each time the card changes (its rev).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BroadcastPanel(
    track: BroadcastTrack,
    english: Boolean,
    onOpen: (String, String) -> Unit,
    onDismiss: () -> Unit,
    footer: @Composable (Boolean, Int) -> Unit,
) {
    val api = LocalAppContainer.current.api
    val scope = rememberCoroutineScope()
    val failedLoad = stringResource(R.string.bt_load_failed)
    val failedDismiss = stringResource(R.string.bt_dismiss_failed)
    val failedUndo = stringResource(R.string.home_undo_failed)
    var detail by remember(track.id) { mutableStateOf<BroadcastDetail?>(null) }
    var loadError by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf<Filter?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<Pair<String, String>?>(null) }
    var rowError by remember { mutableStateOf("") }
    LaunchedEffect(track.id, track.rev) {
        val first = !opened
        opened = true
        runCatching { api.broadcastDetail(track.id, panel = first) }
            .onSuccess { detail = it; loadError = "" }
            .onFailure { e -> Warnings.log("broadcast", e); if (detail == null) loadError = failedLoad }
    }
    val rows = detail?.takeIf { it.broadcast.id == track.id }?.recipients.orEmpty()
    val counts = BroadcastRecipient.counts(rows)
    val shown = filter ?: BroadcastRecipient.firstFilter(counts)
    val list = rows.filter { it.inFilter(shown) }
    val closed = detail?.broadcast?.closedAt != null
    val dismiss: (String, String, Boolean) -> Unit = dismiss@{ email, name, back ->
        if (busy != null) return@dismiss
        busy = email
        rowError = ""
        scope.launch {
            runCatching { api.broadcastDismiss(track.id, email, back) }
                .onSuccess {
                    detail = detail?.let { d ->
                        d.copy(recipients = d.recipients.map { r -> if (r.email != email) r else if (back) r.undismissed() else r.copy(status = "dismissed") })
                    }
                    undo = if (back) null else email to name
                }
                .onFailure { e -> Warnings.log("broadcast", e); rowError = if (back) failedUndo else failedDismiss }
            busy = null
        }
    }
    DecoSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).testTag("broadcast.panel.${track.id}"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.bt_title, track.title), style = MaterialTheme.typography.titleMedium)
            Text(headLine(track, track.total, english), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Filter.entries.forEach { f ->
                    if (f != Filter.Out || (counts[f] ?: 0) > 0) {
                        FilterChip(
                            selected = shown == f,
                            onClick = { filter = f },
                            label = { Text("${filterLabel(f, track.ack)} ${counts[f] ?: 0}") },
                            modifier = Modifier.testTag("broadcast.filter.${f.name.lowercase()}"),
                        )
                    }
                }
            }
            when {
                detail == null && loadError.isEmpty() -> Row(Modifier.padding(vertical = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.bt_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                detail == null -> Text(loadError, color = DecoColors.destructive, modifier = Modifier.padding(vertical = 24.dp))
                list.isEmpty() -> Text(
                    stringResource(
                        when (shown) {
                            Filter.Pending -> R.string.bt_empty_pending
                            Filter.Done -> R.string.bt_empty_done
                            Filter.Replied -> R.string.bt_empty_replied
                            Filter.Out -> R.string.bt_empty_out
                        },
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp).testTag("broadcast.empty"),
                )
                else -> LazyColumn(Modifier.heightIn(max = 384.dp).fillMaxWidth()) {
                    items(list, key = { it.email }) { person ->
                        val name = person.name?.takeIf { it.isNotBlank() } ?: person.email
                        Row(Modifier.fillMaxWidth().testTag("broadcast.person.${person.email}"), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.weight(1f).clickable(enabled = person.bookId != null && person.thread != null) { onOpen(person.bookId!!, person.thread!!) }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Avatar(person.email, name, size = 28.dp, photoVersion = person.avatar)
                                Column(Modifier.weight(1f)) {
                                    Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(recipientState(person, track.ack, english), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    person.lastReply?.let {
                                        Text("↳ “$it”", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("broadcast.reply"))
                                    }
                                }
                            }
                            if (!closed && (person.status == "pending" || person.status == "queued")) {
                                val label = stringResource(R.string.bt_dismiss, name)
                                TextButton(
                                    onClick = { dismiss(person.email, name, false) },
                                    enabled = busy != person.email,
                                    modifier = Modifier.testTag("broadcast.dismiss.${person.email}").semantics { contentDescription = label },
                                ) {
                                    Text(stringResource(R.string.bt_dismiss_short))
                                }
                            } else if (!closed && person.status == "dismissed") {
                                TextButton(onClick = { dismiss(person.email, name, true) }, enabled = busy != person.email, modifier = Modifier.testTag("broadcast.undismiss.${person.email}")) {
                                    Text(stringResource(R.string.bt_bring_back))
                                }
                            }
                        }
                    }
                }
            }
            undo?.let { (email, name) ->
                Row(
                    Modifier.fillMaxWidth().clip16().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 2.dp).testTag("broadcast.dismissed.$email"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.bt_left, name), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { dismiss(email, name, true) }, modifier = Modifier.testTag("broadcast.dismiss.undo")) { Text(stringResource(R.string.bt_undo)) }
                }
            }
            if (rowError.isNotEmpty()) Text(rowError, color = DecoColors.destructive, style = MaterialTheme.typography.labelMedium)
            FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                footer(true, BroadcastRecipient.nudgeCount(track.counts, if (detail?.broadcast?.id == track.id) rows else null))
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}

@Composable
private fun filterLabel(f: Filter, ack: Boolean): String = stringResource(
    when (f) {
        Filter.Pending -> R.string.bt_f_pending
        Filter.Done -> if (ack) R.string.bt_f_acked else R.string.bt_f_done
        Filter.Replied -> R.string.bt_f_replied
        Filter.Out -> R.string.bt_f_out
    },
)

/** One person's state as the row says it (web recipientState). */
@Composable
private fun recipientState(row: BroadcastRecipient, ack: Boolean, english: Boolean): String {
    val at = { ts: Double -> BroadcastTrack.whenLabel(ts.toLong(), english) }
    return when (row.status) {
        "done" -> row.doneAt?.let { stringResource(if (ack) R.string.bt_s_acked_at else R.string.bt_s_done_at, at(it)) }
            ?: stringResource(if (ack) R.string.bt_s_acked else R.string.bt_s_done)
        "pending" -> stringResource(R.string.bt_s_pending) + " · " +
            (row.readAt?.let { stringResource(R.string.bt_s_read_at, at(it)) } ?: stringResource(R.string.bt_s_unread))
        "queued" -> stringResource(R.string.bt_s_queued)
        "dismissed" -> stringResource(R.string.bt_s_dismissed)
        "cancelled" -> stringResource(R.string.bt_s_cancelled)
        else -> stringResource(if (row.error == "out_of_reach") R.string.bt_s_out_of_reach else R.string.bt_s_failed)
    }
}
