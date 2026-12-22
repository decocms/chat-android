package cx.deco.android.features.room

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.DecoTextField
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.RoomOrg
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.AvatarSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Who is in the room, as the web's People panel sorts them
 * (web/features/people/model.ts): pure, so it is unit-tested.
 */
object People {
    private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

    fun normalize(email: String) = email.trim().lowercase()
    fun isEmail(email: String) = EMAIL.matches(email)

    /** Invited and not in yet: waiting for their yes, or they said no. */
    fun isInvited(state: RoomState, email: String) = email in state.pending || email in state.declined

    /** "recusou": said no, and not invited again since. */
    fun declined(state: RoomState, email: String) = email !in state.pending && email in state.declined

    data class Groups(val online: List<String>, val offline: List<String>, val invited: List<String>)

    fun groups(state: RoomState): Groups {
        // Distinct: a header counts its list and every row is a LazyColumn key.
        val members = state.members.distinct()
        val joined = members.filter { !isInvited(state, it) }
        val online = joined.filter { it == state.me || it in state.online }
        return Groups(
            online = online,
            offline = joined.filter { it !in online },
            invited = (members.filter { isInvited(state, it) } + state.invited.filter { it !in state.members }).distinct(),
        )
    }

    /** Any member removes anyone listed but the owner and themselves; a declined invite stays (people.remove). */
    fun canRemove(state: RoomState, email: String, owner: String?) =
        (email in state.members || email in state.invited) && email != owner && email != state.me && !declined(state, email)

    /** Why an address can't be invited, or null (people.invite). */
    sealed interface Refusal {
        data object Invalid : Refusal
        data object AlreadyIn : Refusal
    }

    fun refuse(state: RoomState, email: String): Refusal? = when {
        !isEmail(email) -> Refusal.Invalid
        email in state.members && email !in state.pending -> Refusal.AlreadyIn
        else -> null
    }

    /** The company domain, only for a company email (people.domain-open). */
    fun orgDomain(org: RoomOrg?): String? = org?.domain?.takeIf { it.isNotBlank() }

    /** The message the app copies for WhatsApp (web inviteMessage); [lines] are the localized parts. */
    fun inviteMessage(head: String, step1: String, step2: String, origin: String, url: String) =
        "$head\n\n$step1\n$step2\n\nRead ${origin.trimEnd('/')}/llms.txt and set up deco.chat for this project. Room: $url"
}

/** The People pane's REST side: agents, the company switch and the member actions. */
class PeopleModel(private val api: ChatApi, private val roomId: String) : ViewModel() {
    data class State(
        /** `GET /api/books/:id/agents` whole: everyone's processes, and your agents with their plan usage. */
        val agents: AgentsRoom = AgentsRoom(),
        val org: RoomOrg? = null,
        /** Emails with an action on the way (their buttons wait). */
        val busy: Set<String> = emptySet(),
        /** The catalogue's words for a failed action (a string resource; never the raw reason). */
        val error: Int? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun load() {
        viewModelScope.launch {
            runCatching { api.agentsRoom(roomId) }.onSuccess { a -> _state.update { it.copy(agents = a) } }
            runCatching { api.org(roomId) }.onSuccess { o -> _state.update { it.copy(org = o) } }
        }
    }

    fun invite(email: String, done: () -> Unit) = act(email, R.string.people_invite_failed) { api.invite(roomId, email); done() }
    fun remove(email: String) = act(email, R.string.people_remove_failed) { api.removeMember(roomId, email) }
    fun answer(email: String, ok: Boolean) = act(email, R.string.people_answer_failed) { api.answerAccess(roomId, email, ok) }
    fun setOrgOpen(open: Boolean) = act("org", R.string.people_org_failed) { api.setOrgOpen(roomId, open).let { o -> _state.update { it.copy(org = o) } } }

    /** people.dm-from-member: the DM's room id, or null when it became a message request. */
    fun openDm(email: String, opened: (String?) -> Unit) = act(email, R.string.people_dm_failed) { opened(api.connect(email)) }

    /** [block] for [key]; a failure says "Não deu para <ação>." ([action]) under the field, the reason in the log. */
    private fun act(key: String, @androidx.annotation.StringRes action: Int, block: suspend () -> Unit) {
        if (key in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + key, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                cx.deco.android.features.chat.Warnings.log("people", e)
                _state.update { it.copy(error = cx.deco.android.features.chat.Warnings.text(e, action)) }
            } finally {
                _state.update { it.copy(busy = it.busy - key) }
            }
        }
    }
}

/**
 * Pessoas (people.*): invite by email, the company switch, access requests,
 * members by Online / Offline / Convidados with their agents, and per person
 * a DM or removal. iOS: `PeoplePane`. Not in a DM.
 */
object PeoplePane : RoomPane("people", R.string.pane_people, R.drawable.ic_room_people, PaneSlot.Bar) {
    override fun available(state: RoomState, isDm: Boolean) = !isDm

    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val container = LocalAppContainer.current
        val model = viewModel(key = "people/${room.roomId}") { PeopleModel(room.api, room.roomId) }
        LaunchedEffect(model) { model.load() }
        val people by model.state.collectAsStateWithLifecycle()
        val state by room.session.state.collectAsStateWithLifecycle()
        val me by container.me.state.collectAsStateWithLifecycle()
        val owner = me.me?.books?.firstOrNull { it.id == room.roomId }?.owner
        val origin = room.api.origin.toString().trimEnd('/')
        val url = "$origin/b/${room.roomId}"
        val context = LocalContext.current
        val groups = People.groups(state)

        var email by remember { mutableStateOf("") }
        var refusal by remember { mutableStateOf<String?>(null) }
        var confirm by remember { mutableStateOf<Confirm?>(null) }
        /** Whose agents' sheet is open. */
        var team by remember { mutableStateOf<String?>(null) }

        val head = stringResource(R.string.people_invite_head, state.title, url)
        val step2 = stringResource(R.string.people_invite_step2)
        val step1Format = stringResource(R.string.people_invite_step1)
        fun copyInvite(to: String) {
            val text = People.inviteMessage(head, step1Format.format(to), step2, origin, url)
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("deco.chat", text))
        }
        val sentText = stringResource(R.string.people_invite_sent)
        val copiedText = stringResource(R.string.people_invite_copied)
        val invalidText = stringResource(R.string.people_invalid_email)
        val alreadyText = stringResource(R.string.people_already_in)
        val requestedText = stringResource(R.string.people_dm_requested)
        val resentText = stringResource(R.string.people_resent)

        fun invite(raw: String) {
            val address = People.normalize(raw)
            when (People.refuse(state, address)) {
                People.Refusal.Invalid -> refusal = invalidText
                People.Refusal.AlreadyIn -> refusal = alreadyText.format(address)
                null -> {
                    refusal = null
                    model.invite(address) {
                        copyInvite(address)
                        room.notify(sentText.format(address))
                        email = ""
                    }
                }
            }
        }

        // The room's channel bots (web BotsSection), at the foot; a bot card's "Gerenciar" scrolls here (Bots.reveal).
        var botsTry by remember { mutableStateOf(0) }
        var bots by remember { mutableStateOf<List<cx.deco.android.core.chat.RoomBot>?>(null) }
        var botsFailed by remember { mutableStateOf(false) }
        var botsError by remember { mutableStateOf<String?>(null) }
        var addBot by remember { mutableStateOf(false) }
        var removeBot by remember { mutableStateOf<cx.deco.android.core.chat.RoomBot?>(null) }
        LaunchedEffect(room.roomId, botsTry) {
            botsFailed = false
            runCatching { room.api.roomBots(room.roomId) }.onSuccess { bots = it }.onFailure { botsFailed = true }
        }
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val revealed by Bots.reveal.collectAsStateWithLifecycle()
        LaunchedEffect(revealed, bots) {
            if (revealed == null || bots == null) return@LaunchedEffect
            val last = listState.layoutInfo.totalItemsCount - 1
            if (last >= 0) listState.animateScrollToItem(last)
            kotlinx.coroutines.delay(2000)
            Bots.reveal.value = null
        }
        val removeFailed = stringResource(R.string.bots_remove_failed)
        val botScope = androidx.compose.runtime.rememberCoroutineScope()
        val origin0 = room.api.origin

        LazyColumn(modifier.fillMaxWidth(), state = listState) {
            item(key = "invite") {
                Column(Modifier.padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    // The field and "Convidar" side by side: both ControlSize.field tall, both Radius.control.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        DecoTextField(
                            value = email,
                            onValueChange = { email = it; refusal = null },
                            placeholder = stringResource(R.string.people_invite_hint),
                            isError = refusal != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { invite(email) }),
                            modifier = Modifier.weight(1f).testTag(A11y.Pane.INVITE_EMAIL),
                        )
                        Button(
                            onClick = { invite(email) },
                            enabled = email.contains('@') && People.normalize(email) !in people.busy,
                            shape = Radius.controlShape,
                            modifier = Modifier.height(ControlSize.field).testTag(A11y.Pane.INVITE),
                        ) { Text(stringResource(R.string.people_invite)) }
                    }
                    refusal?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    people.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    People.orgDomain(people.org)?.let { domain ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.people_org_open, domain), modifier = Modifier.weight(1f))
                            Switch(
                                checked = people.org?.open == true,
                                onCheckedChange = model::setOrgOpen,
                                enabled = "org" !in people.busy,
                                modifier = Modifier.testTag(A11y.Pane.ORG_OPEN),
                            )
                        }
                    }
                }
            }
            val requests = state.requests.distinctBy { it.email }
            if (requests.isNotEmpty()) {
                item(key = "requests") { Header(stringResource(R.string.people_requests, requests.size)) }
                uniqueItems(requests, key = { "req:${it.email}" }) { request ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Avatar(request.email, request.name ?: request.email, size = AvatarSize.list, photoVersion = state.avatars[request.email])
                        Column(Modifier.weight(1f)) {
                            Text(request.name ?: request.email, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val ago = request.ts?.let { RelativeTime.relative(it) }
                            Text(listOfNotNull(request.email.takeIf { request.name != null }, ago).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(onClick = { model.answer(request.email, true) }, enabled = request.email !in people.busy, modifier = Modifier.testTag(A11y.Pane.allow(request.email))) {
                            Text(stringResource(R.string.people_allow))
                        }
                        IconButton(onClick = { confirm = Confirm.Decline(request.email) }, modifier = Modifier.testTag(A11y.Pane.decline(request.email))) {
                            Icon(painterResource(R.drawable.ic_room_close), contentDescription = stringResource(R.string.people_decline))
                        }
                    }
                }
            }
            item(key = "online") { Header(stringResource(R.string.people_online, groups.online.size)) }
            uniqueItems(groups.online, key = { "on:$it" }) { e -> Member(e, true, state, people.agents, owner, onAgents = { team = e }, onDm = { dm(model, room, e, requestedText) }, onRemove = { confirm = Confirm.Remove(e) }) }
            item(key = "offline") { Header(stringResource(R.string.people_offline, groups.offline.size)) }
            uniqueItems(groups.offline, key = { "off:$it" }) { e -> Member(e, false, state, people.agents, owner, onAgents = { team = e }, onDm = { dm(model, room, e, requestedText) }, onRemove = { confirm = Confirm.Remove(e) }) }
            if (groups.invited.isNotEmpty()) {
                item(key = "guests") { Header(stringResource(R.string.people_guests, groups.invited.size)) }
                uniqueItems(groups.invited, key = { "inv:$it" }) { guest ->
                    Guest(
                        guest,
                        declined = People.declined(state, guest),
                        busy = guest in people.busy,
                        canCancel = People.canRemove(state, guest, owner),
                        onCopy = { copyInvite(guest); room.notify(copiedText) },
                        onResend = { model.invite(guest) { room.notify(resentText.format(guest)) } },
                        onCancel = { confirm = Confirm.Cancel(guest) },
                    )
                }
            }
            botsSection(
                bots = bots,
                failed = botsFailed,
                error = botsError,
                picture = { bot -> bot.avatarUrl?.let { origin0.resolve(it)?.toString() } },
                revealed = revealed,
                onRetry = { botsTry++ },
                onAdd = { botsError = null; addBot = true },
                onRemove = { botsError = null; removeBot = it },
            )
        }
        if (addBot) {
            AddBotDialog(room.api, room.roomId, onAdded = { b -> bots = listOf(b) + bots.orEmpty() }, onDismiss = { addBot = false })
        }
        removeBot?.let { bot ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { removeBot = null },
                title = { Text(stringResource(R.string.bots_remove_title)) },
                text = { Text(stringResource(R.string.bots_remove_body, bot.name)) },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            removeBot = null
                            botScope.launch {
                                runCatching { room.api.removeBot(room.roomId, bot.id) }
                                    .onSuccess { bots = bots.orEmpty().filter { it.id != bot.id } }
                                    .onFailure { botsError = removeFailed }
                            }
                        },
                        modifier = Modifier.testTag("people.bots.confirmRemove"),
                    ) { Text(stringResource(R.string.bots_remove), color = cx.deco.android.designsystem.DecoColors.destructive) }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { removeBot = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }

        team?.let { who ->
            val marks = Team.marks(people.agents, state.acks, who, state.me)
            if (marks.isEmpty()) team = null
            else TeamAgentsSheet(who, state.displayName(who), marks, mine = who == state.me, onDismiss = { team = null })
        }

        confirm?.let { c ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                title = {
                    Text(
                        when (c) {
                            is Confirm.Remove -> stringResource(R.string.people_remove_confirm, state.displayName(c.email))
                            is Confirm.Cancel -> stringResource(R.string.people_cancel_invite_confirm, c.email)
                            is Confirm.Decline -> stringResource(R.string.people_decline_confirm, c.email)
                        },
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            when (c) {
                                is Confirm.Remove, is Confirm.Cancel -> model.remove(c.email)
                                is Confirm.Decline -> model.answer(c.email, false)
                            }
                            confirm = null
                        },
                        modifier = Modifier.testTag(
                            when (c) {
                                is Confirm.Remove -> A11y.Pane.CONFIRM_REMOVE
                                is Confirm.Cancel -> A11y.Pane.CONFIRM_CANCEL_INVITE
                                is Confirm.Decline -> A11y.Pane.CONFIRM_DECLINE
                            },
                        ),
                    ) {
                        Text(
                            stringResource(
                                when (c) {
                                    is Confirm.Remove -> R.string.people_remove
                                    is Confirm.Cancel -> R.string.people_cancel_invite
                                    is Confirm.Decline -> R.string.people_decline
                                },
                            ),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.room_cancel)) } },
            )
        }
    }

    private fun dm(model: PeopleModel, room: RoomPaneScope, email: String, requested: String) {
        model.openDm(email) { id -> if (id != null) room.openRoom(id) else room.notify(requested.format(email)) }
    }

    private sealed interface Confirm {
        val email: String
        data class Remove(override val email: String) : Confirm
        data class Cancel(override val email: String) : Confirm
        data class Decline(override val email: String) : Confirm
    }
}

@Composable
internal fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = Spacing.xl, top = Spacing.xl, bottom = Spacing.sm),
    )
}

/**
 * A member: face with the presence dot, name (taps open the DM), email; on the right their agents as one chip
 * (design "B", decocms/chat#1374; a tap opens [TeamAgentsSheet]) and ⋮ for DM / remove (Pamela: "Manter o ⋮ no celular").
 */
@Composable
internal fun Member(
    email: String,
    online: Boolean,
    state: RoomState,
    agents: AgentsRoom,
    owner: String?,
    onAgents: () -> Unit,
    onDm: () -> Unit,
    onRemove: () -> Unit,
    /** The debug gallery draws the ⋮ menu open. */
    menuOpen: Boolean = false,
    now: Long = System.currentTimeMillis(),
) {
    val name = state.displayName(email)
    val self = email == state.me
    var menu by remember { mutableStateOf(menuOpen) }
    val marks = Team.marks(agents, state.acks, email, state.me, now)
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.screen, end = if (self) Spacing.screen else Spacing.xs, top = Spacing.sm, bottom = Spacing.sm)
            .testTag(A11y.Pane.person(email)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // web PeoplePanel: the face's TapTooltip says Online or Offline (ds.hover-card).
        cx.deco.android.designsystem.TapTooltip(stringResource(if (online) R.string.people_presence_online else R.string.people_presence_offline), trigger = { wire ->
            Avatar(email, name, modifier = wire, size = AvatarSize.list, photoVersion = state.avatars[email], online = online)
        })
        val open = stringResource(R.string.people_open_dm, name)
        Column(
            Modifier.weight(1f).alpha(if (online) 1f else 0.6f)
                .then(if (self) Modifier else Modifier.clickable(onClickLabel = open, onClick = onDm).testTag(A11y.Pane.dm(email))),
        ) {
            Text(if (self) "$name ${stringResource(R.string.people_you)}" else name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (name != email) {
                Text(email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.alpha(if (online) 1f else 0.6f)) { TeamChip(email, name, marks, onAgents) }
        if (!self) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag(A11y.Pane.personMenu(email))) {
                    Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.people_menu, name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(open) }, onClick = { menu = false; onDm() })
                    if (People.canRemove(state, email, owner)) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.people_remove), color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onRemove() },
                            modifier = Modifier.testTag(A11y.Pane.remove(email)),
                        )
                    }
                }
            }
        }
    }
}

/** An invite: "aguardando" (copiar, reenviar, ×) or "recusou". */
@Composable
private fun Guest(
    email: String,
    declined: Boolean,
    busy: Boolean,
    canCancel: Boolean,
    onCopy: () -> Unit,
    onResend: () -> Unit,
    onCancel: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm).testTag(A11y.Pane.guest(email)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Avatar(email, email, modifier = Modifier.alpha(0.6f), size = AvatarSize.list)
        Column(Modifier.weight(1f)) {
            Text(email, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (declined) R.string.people_declined else R.string.people_waiting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!declined) {
            Box {
                IconButton(onClick = { menu = true }, enabled = !busy, modifier = Modifier.testTag(A11y.Pane.guestMenu(email))) {
                    Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.people_menu, email), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.people_copy_invite)) }, onClick = { menu = false; onCopy() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.people_resend)) }, onClick = { menu = false; onResend() })
                    if (canCancel) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.people_cancel_invite), color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onCancel() },
                        )
                    }
                }
            }
        }
    }
}
