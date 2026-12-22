package cx.deco.android.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Broadcast
import cx.deco.android.core.chat.BroadcastAudience
import cx.deco.android.core.chat.BroadcastDraft
import cx.deco.android.core.chat.BroadcastSavedDraft
import cx.deco.android.core.chat.BroadcastPreview
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * "Novo comunicado" (decocms/chat web/features/broadcasts/BroadcastComposer.svelte): one message to a group, where each
 * person gets their own thread in the DM with you and marks it done. Two steps, as on the web:
 *  1. Para: your company's domains, rooms you are in and people. The server resolves the list as you pick
 *     (POST /api/broadcasts/preview): the count, each person with why they are in it (a remove button each), and who is
 *     left out and why.
 *  2. Mensagem: title, text, Feito or Ciente, an optional due day. "Enviar" waits 5 s with "Desfazer", then sends once:
 *     the draft's client_id makes a retry return the first broadcast. Sent, its thread in your smart Inbox opens.
 * iOS: `BroadcastComposerSheet`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BroadcastComposerSheet(
    model: HomeModel,
    onDismiss: () -> Unit,
    /** "Comunicado para a sala" (a room's menu): the room it was opened from, its chip already in the draft. */
    room: BroadcastAudience.Room? = null,
    opened: (roomId: String, thread: String) -> Unit,
) {
    val me = model.me.collectAsStateWithLifecycle().value.me
    val api = model.api
    val scope = rememberCoroutineScope()
    val english = LocalConfiguration.current.locales[0].language == "en"

    // The draft stays until it is sent (BroadcastSavedDraft); the room's chip joins it, once (web broadcastComposerRoom).
    val account = me?.email.orEmpty()
    val saved = remember {
        BroadcastSavedDraft.load(account).let { draft ->
            if (room == null) draft
            else draft.copy(
                writing = false,
                audience = if (draft.audience.rooms.any { it.id == room.id }) draft.audience
                else draft.audience.copy(rooms = draft.audience.rooms + room),
            )
        }
    }
    var writing by remember { mutableStateOf(saved.writing) }
    var audience by remember { mutableStateOf(saved.audience) }
    var title by remember { mutableStateOf(saved.title) }
    var body by remember { mutableStateOf(saved.body) }
    var mode by remember { mutableStateOf(saved.mode) }
    var due by remember { mutableStateOf(saved.due) }
    var picking by remember { mutableStateOf(false) }
    var clientId by remember { mutableStateOf(saved.clientId) }
    val draft = BroadcastSavedDraft(writing, audience, title, body, mode, due, clientId)
    SideEffect { BroadcastSavedDraft.save(account, draft) }

    var query by rememberSaveable { mutableStateOf("") }
    var domains by remember { mutableStateOf(emptyList<String>()) }
    var found by remember { mutableStateOf(emptyList<Me.Person>()) }
    var preview by remember { mutableStateOf<BroadcastPreview?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var previewBusy by remember { mutableStateOf(false) }

    var sendAt by remember { mutableStateOf<Long?>(null) }
    /** The 5 s wait, then the request: its own job, so the countdown's end does not cancel the send. Closing the
     *  sheet ends the composition's scope, and with it the job: "Desfazer". */
    var pending by remember { mutableStateOf<Job?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }

    val resources = androidx.compose.ui.platform.LocalResources.current
    // "Não deu para <ação>." on screen, never the server's words: those go to the log (warnings pass 2).
    val failure: (Throwable, Int) -> String = { e, action -> cx.deco.android.features.chat.Warnings.log("broadcast", e); resources.getString(action) }
    val typed = query.trim()
    val allRooms = BroadcastDraft.rooms(me)
    val count = preview?.count ?: 0
    val over = preview?.over == true
    val locked = sendAt != null || sending
    val ready = title.isNotBlank() && body.isNotBlank() && count > 0 && !over

    val people = if (typed.isEmpty()) emptyList() else BroadcastDraft.merge(
        me?.people.orEmpty().filter { BroadcastDraft.matches("${it.name.orEmpty()} ${it.email}", typed, ::fold) },
        found, audience.people.map { it.email }, me?.email.orEmpty(),
    )
    val roomHits = allRooms.filter { room ->
        audience.rooms.none { it.id == room.id } && (typed.isEmpty() || BroadcastDraft.matches(room.title, typed, ::fold))
    }.take(if (typed.isEmpty()) 3 else 4)
    val domainHits = domains.filter { it !in audience.domains && (typed.isEmpty() || BroadcastDraft.matches("@$it", typed, ::fold)) }

    fun addPerson(person: Me.Person) {
        audience = audience.copy(people = audience.people + person, exclude = audience.exclude - person.email)
        query = ""
    }
    fun addRoom(room: BroadcastAudience.Room) { audience = audience.copy(rooms = audience.rooms + room); query = "" }
    fun addDomain(domain: String) { audience = audience.copy(domains = audience.domains + domain); query = "" }

    // Your company's domains, once per opening (the server counts it as the screen being opened, and from where).
    LaunchedEffect(Unit) { domains = runCatching { api.broadcastDomains(if (room == null) null else "room") }.getOrDefault(emptyList()) }
    // The server's people search, past the 200 of /api/me: 250 ms after the last key, two characters at least.
    LaunchedEffect(typed) {
        if (typed.length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(250)
        runCatching { api.broadcastPeople(typed) }.onSuccess { found = it }
    }
    // The live list, 300 ms after the last change.
    LaunchedEffect(audience) {
        if (audience.isEmpty) { preview = null; previewError = null; previewBusy = false; return@LaunchedEffect }
        previewBusy = true
        delay(300)
        runCatching { api.broadcastPreview(audience) }
            .onSuccess { preview = it; previewError = null }
            .onFailure { preview = null; previewError = failure(it, R.string.broadcast_preview_failed) }
        previewBusy = false
    }

    suspend fun send(close: (() -> Unit) -> Unit) {
        sending = true
        try {
            val created = api.sendBroadcast(clientId, title.trim(), body.trim(), mode, due, audience)
            // Sent: a new, empty draft (web reset).
            writing = false; audience = BroadcastAudience(); title = ""; body = ""; query = ""; mode = "done"; due = null
            preview = null
            clientId = UUID.randomUUID().toString()
            BroadcastSavedDraft.save(account, null)
            // Its thread in your smart Inbox opens; nothing opens when the read fails (web openSentBroadcast).
            val tracker = runCatching { api.broadcastTracker(created.id) }.getOrNull()
            close { tracker?.let { opened(it.bookId, it.thread) } }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            sendError = failure(e, R.string.broadcast_send_failed)
        } finally {
            sending = false
        }
    }

    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true, modifier = Modifier.testTag(A11y.Home.BROADCAST)) {
        Column(Modifier.imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (writing) {
                    TextButton(onClick = { writing = false }, enabled = !locked) { Text(stringResource(R.string.broadcast_back)) }
                } else {
                    TextButton(onClick = { close() }) { Text(stringResource(R.string.home_cancel)) }
                }
                Text(
                    stringResource(R.string.broadcast_new), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Row(Modifier.width(96.dp), horizontalArrangement = Arrangement.End) {
                    if (!writing) {
                        TextButton(
                            onClick = { writing = true },
                            enabled = preview != null && count > 0 && !over && !previewBusy,
                            modifier = Modifier.testTag(A11y.Home.BROADCAST_NEXT),
                        ) { Text(stringResource(R.string.broadcast_write), fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            if (!writing) {
                LazyColumn(Modifier.heightIn(max = 600.dp)) {
                    item(key = "to") {
                        SectionHeader(stringResource(R.string.broadcast_to))
                        if (!audience.isEmpty) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = 4.dp)
                                    .testTag(A11y.Home.BROADCAST_CHIPS),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                audience.domains.forEach { d ->
                                    Chip(stringResource(R.string.broadcast_everyone_at, d), !locked) { audience = audience.copy(domains = audience.domains - d) }
                                }
                                audience.rooms.forEach { r ->
                                    Chip(stringResource(R.string.broadcast_room, r.title), !locked) { audience = audience.copy(rooms = audience.rooms - r) }
                                }
                                audience.people.forEach { p ->
                                    Chip(p.name ?: p.email, !locked) { audience = audience.copy(people = audience.people.filter { it.email != p.email }) }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.broadcast_search)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                when {
                                    people.isNotEmpty() -> addPerson(people.first())
                                    typed.isNotEmpty() && roomHits.isNotEmpty() -> addRoom(roomHits.first())
                                    typed.isNotEmpty() && domainHits.isNotEmpty() -> addDomain(domainHits.first())
                                }
                            }),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).testTag(A11y.Home.BROADCAST_SEARCH),
                        )
                    }
                    domainHits.forEach { d ->
                        item(key = "d:$d") {
                            Suggestion(stringResource(R.string.broadcast_everyone_at, d), stringResource(R.string.broadcast_your_company), "@") { addDomain(d) }
                        }
                    }
                    roomHits.forEach { r ->
                        item(key = "r:${r.id}") {
                            Suggestion(stringResource(R.string.broadcast_room, r.title), stringResource(R.string.broadcast_members), "#") { addRoom(r) }
                        }
                    }
                    people.forEach { person ->
                        item(key = "p:${person.email}") {
                            Row(
                                Modifier.fillMaxWidth().clickable { addPerson(person) }.padding(horizontal = Spacing.screen, vertical = 8.dp)
                                    .testTag(A11y.Home.broadcastAdd(person.email)),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(person.email, person.name ?: person.email, size = AvatarSize.list, photoVersion = person.avatar)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(person.name ?: person.email, maxLines = 1)
                                    Text(person.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                    if (typed.isNotEmpty() && people.isEmpty() && roomHits.isEmpty() && domainHits.isEmpty()) {
                        item(key = "none") {
                            Muted(stringResource(if (typed.length < 2) R.string.broadcast_one_more_letter else R.string.broadcast_nobody_by_name))
                        }
                    }
                    item(key = "hint") { Muted(stringResource(R.string.broadcast_hint)) }
                    item(key = "count") {
                        Row(Modifier.padding(horizontal = Spacing.screen, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when {
                                    audience.isEmpty -> stringResource(R.string.broadcast_nobody_yet)
                                    preview != null -> if (count == 1) stringResource(R.string.broadcast_one_person) else stringResource(R.string.broadcast_people, count)
                                    else -> ""
                                },
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f).testTag(A11y.Home.BROADCAST_COUNT),
                            )
                            if (previewBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        Muted(stringResource(R.string.broadcast_caps, BroadcastDraft.MAX_PEOPLE, BroadcastDraft.DAY_MAX))
                        previewError?.let { ErrorText(it) }
                        if (over) ErrorText(stringResource(R.string.broadcast_over, count, BroadcastDraft.MAX_PEOPLE))
                    }
                    preview?.let { p ->
                        p.recipients.forEach { person ->
                            item(key = "x:${person.email}") {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = Spacing.screen, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Avatar(person.email, person.name ?: person.email, size = AvatarSize.list, photoVersion = person.avatar)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(person.name ?: person.email, maxLines = 1)
                                        Text(
                                            viaLabel(person.via, allRooms + audience.rooms),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                        )
                                    }
                                    TextButton(onClick = {
                                        if (person.email !in audience.exclude) audience = audience.copy(exclude = audience.exclude + person.email)
                                    }) { Text(stringResource(R.string.broadcast_remove)) }
                                }
                            }
                        }
                        if (p.count > p.recipients.size) item(key = "more") { Muted(stringResource(R.string.broadcast_and_more, p.count - p.recipients.size)) }
                        if (p.excludedCount.values.sum() > 0) {
                            item(key = "excluded") {
                                val summary = excludedSummary(p.excludedCount)
                                Column(Modifier.testTag(A11y.Home.BROADCAST_EXCLUDED)) {
                                    Muted(summary)
                                    p.excluded.filter { it.reason != "self" }.forEach { x ->
                                        Row(Modifier.padding(start = Spacing.screen, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "${x.name ?: x.email} · ${excludedLabel(x.reason)}",
                                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, modifier = Modifier.weight(1f),
                                            )
                                            if (x.reason == "removed") {
                                                TextButton(onClick = { audience = audience.copy(exclude = audience.exclude - x.email) }) {
                                                    Text(stringResource(R.string.broadcast_undo))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "end") { Spacer(Modifier.size(24.dp)) }
                }
            } else {
                Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it.take(BroadcastDraft.TITLE_MAX) },
                        label = { Text(stringResource(R.string.broadcast_title)) },
                        placeholder = { Text(stringResource(R.string.broadcast_title_hint)) },
                        singleLine = true,
                        enabled = !locked,
                        modifier = Modifier.fillMaxWidth().testTag(A11y.Home.BROADCAST_TITLE),
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it.take(BroadcastDraft.BODY_MAX) },
                        label = { Text(stringResource(R.string.broadcast_message)) },
                        placeholder = { Text(stringResource(R.string.broadcast_message_hint)) },
                        minLines = 4,
                        maxLines = 10,
                        enabled = !locked,
                        modifier = Modifier.fillMaxWidth().testTag(A11y.Home.BROADCAST_BODY),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SingleChoiceSegmentedButtonRow(Modifier.testTag(A11y.Home.BROADCAST_MODE)) {
                            listOf("done" to R.string.broadcast_done, "ack" to R.string.broadcast_ack).forEachIndexed { i, (value, label) ->
                                SegmentedButton(
                                    selected = mode == value,
                                    onClick = { mode = value },
                                    enabled = !locked,
                                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                                ) { Text(stringResource(label)) }
                            }
                        }
                        OutlinedButton(onClick = { picking = true }, enabled = !locked, modifier = Modifier.testTag(A11y.Home.BROADCAST_DUE)) {
                            Text(due?.let { stringResource(R.string.broadcast_due, Broadcast.dueLabel(it, english)) } ?: stringResource(R.string.broadcast_due_optional), maxLines = 1)
                        }
                        if (due != null) TextButton(onClick = { due = null }, enabled = !locked) { Text("✕") }
                    }
                    Text(
                        stringResource(if (mode == "ack") R.string.broadcast_hint_ack else R.string.broadcast_hint_done) + " " +
                            stringResource(R.string.broadcast_hint_dm),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    sendError?.let { Text(it, color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall) }
                    val at = sendAt
                    if (at != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val left = maxOf(1L, (at - now + 999) / 1000)
                            Text(stringResource(R.string.broadcast_sending_in, count, left.toInt()), modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { pending?.cancel(); pending = null; sendAt = null }, modifier = Modifier.testTag(A11y.Home.BROADCAST_UNDO)) {
                                Text(stringResource(R.string.broadcast_undo))
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                // "Enviar": 5 s of "Desfazer" first; only then the request.
                                if (ready && !sending && sendAt == null) {
                                    sendError = null
                                    now = System.currentTimeMillis()
                                    val at = now + BroadcastDraft.UNDO_MS
                                    sendAt = at
                                    pending = scope.launch {
                                        while (System.currentTimeMillis() < at) { delay(250); now = System.currentTimeMillis() }
                                        sendAt = null
                                        send { then -> close(then) }
                                    }
                                }
                            },
                            enabled = ready && !sending,
                            modifier = Modifier.fillMaxWidth().testTag(A11y.Home.BROADCAST_SEND),
                        ) {
                            if (sending) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(if (count == 1) stringResource(R.string.broadcast_send_one) else stringResource(R.string.broadcast_send_n, count))
                        }
                    }
                    Spacer(Modifier.size(16.dp))
                }
            }
        }
    }

    if (picking) {
        val first = BroadcastDraft.todayUtcMillis()
        val state = rememberDatePickerState(
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= first
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { due = BroadcastDraft.day(it) }
                    picking = false
                }) { Text(stringResource(R.string.broadcast_ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.home_cancel)) } },
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun Chip(label: String, enabled: Boolean, remove: () -> Unit) {
    Row(
        Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).clickable(enabled = enabled, onClick = remove)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Text("  ✕", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun Suggestion(label: String, detail: String, mark: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Spacing.screen, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(mark, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(AvatarSize.list + 10.dp))
        Text(label, maxLines = 1, modifier = Modifier.weight(1f))
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Muted(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 4.dp),
    )
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 4.dp))
}

/** What put a person in the list (web viaLabel). */
@Composable
private fun viaLabel(via: List<String>, rooms: List<BroadcastAudience.Room>): String {
    val manual = stringResource(R.string.broadcast_via_manual)
    val aRoom = stringResource(R.string.broadcast_via_room)
    return via.mapNotNull { v ->
        when {
            v == "manual" -> manual
            v.startsWith("domain:") -> "@" + v.removePrefix("domain:")
            v.startsWith("room:") -> rooms.firstOrNull { it.id == v.removePrefix("room:") }?.title ?: aRoom
            else -> null
        }
    }.joinToString(" · ")
}

/** Why someone was left out (web excludedLabel). */
@Composable
private fun excludedLabel(reason: String): String = stringResource(
    when (reason) {
        "self" -> R.string.broadcast_excluded_self
        "bot" -> R.string.broadcast_excluded_bot
        "removed" -> R.string.broadcast_excluded_removed
        "no_account" -> R.string.broadcast_excluded_no_account
        else -> R.string.broadcast_excluded_out_of_reach
    },
)

/** "Excluídos (4): você · 2 fora do seu alcance · 1 removido por você" (web excludedSummary); "" when nobody. */
@Composable
private fun excludedSummary(counts: Map<String, Int>): String {
    val parts = BroadcastDraft.EXCLUDED_REASONS.mapNotNull { reason ->
        val n = counts[reason] ?: 0
        if (n == 0) null else if (reason == "self") excludedLabel(reason) else "$n ${excludedLabel(reason)}"
    }
    val total = counts.values.sum()
    return if (total == 0) "" else stringResource(R.string.broadcast_excluded, total) + ": " + parts.joinToString(" · ")
}
