package cx.deco.android.features.room

import cx.deco.android.core.chat.RoomState

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cx.deco.android.core.ui.Avatar
import cx.deco.android.designsystem.IconButton
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.CommandTokens
import cx.deco.android.designsystem.CommandItem
import cx.deco.android.designsystem.CommandInput
import cx.deco.android.designsystem.CommandGroup
import cx.deco.android.designsystem.CommandEmpty
import cx.deco.android.designsystem.Command
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomSearchResult
import cx.deco.android.core.ui.RelativeTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The room's own search: words and/or a person, paged by "Mostrar mais" (room-shell.room-search). */
class RoomSearchModel(private val api: ChatApi, private val roomId: String, private val debounceMs: Long = 350) : ViewModel() {
    data class State(
        val query: String = "",
        val from: String? = null,
        val hits: List<RoomSearchResult.Hit> = emptyList(),
        val more: Boolean = false,
        /** A search came back (so "Nada encontrado" can show). */
        val searched: Boolean = false,
        val loading: Boolean = false,
        /** The catalogue's words for a failed search (a string resource; never the raw reason). */
        val error: Int? = null,
        /**
         * The [searchTerm] of the search that came back: "Nada encontrado para “…”" says it until the
         * next answer. Empty = a person-only search.
         */
        val term: String = "",
    ) {
        /** The server needs 2+ characters or a person. */
        val searchable: Boolean get() = query.trim().length >= 2 || from != null
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null
    // The model belongs to one room. Every person change starts a fresh job.
    private var firstPageStarted: Long? = null

    fun setQuery(query: String) {
        val same = _state.value.query.trim() == query.trim()
        _state.update { it.copy(query = query) }
        // As on web, only share a sent first page. Explicit submit always retries.
        val started = firstPageStarted
        if (same && started != null && job?.isActive == true && System.nanoTime() - started < 20_000_000_000L) return
        search(reset = true, wait = true)
    }

    /** The person chip: picking the same one again clears it. */
    fun toggleFrom(email: String) {
        _state.update { it.copy(from = if (it.from == email) null else email) }
        search(reset = true)
    }

    fun more() = search(reset = false)

    fun search(reset: Boolean, wait: Boolean = false) {
        val s = _state.value
        firstPageStarted = null
        job?.cancel()
        if (!s.searchable) {
            _state.update { it.copy(hits = emptyList(), more = false, searched = false, loading = false, error = null) }
            return
        }
        job = viewModelScope.launch {
            if (wait) delay(debounceMs)
            _state.update { it.copy(loading = true, error = null) }
            val before = if (reset) null else s.hits.lastOrNull()?.id
            try {
                if (reset) firstPageStarted = System.nanoTime()
                val result = api.roomSearch(roomId, s.query.trim(), s.from, before)
                _state.update {
                    it.copy(hits = if (reset) result.messages else it.hits + result.messages, more = result.more, searched = true, loading = false, term = searchTerm(s.query))
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                cx.deco.android.features.chat.Warnings.log("search", e)
                _state.update { it.copy(loading = false, error = cx.deco.android.features.chat.Warnings.text(e, R.string.fail_search)) }
            }
        }
    }
}

/**
 * "Buscar na sala": a field, the people chips ("Filtrar por pessoa"), hits
 * with author, time and the words in bold; a tap opens the message.
 * iOS: `RoomSearchPane`.
 */
object RoomSearchPane : RoomPane("search", R.string.pane_search, R.drawable.ic_room_search, PaneSlot.Bar) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val model = rememberRoomSearch(room)
        val search by model.state.collectAsStateWithLifecycle()
        val state by room.session.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { if (search.searchable && !search.searched) model.search(reset = true) }

        LazyColumn(modifier.fillMaxWidth()) {
            item(key = "field") {
                RoomSearchField(
                    model, search, state,
                    placeholder = stringResource(if (room.isDm) R.string.search_dm_field else R.string.search_field, state.title),
                    modifier = Modifier.fillMaxWidth().padding(Spacing.xl),
                )
            }
            roomSearchResults(model, search, state, room::openThread)
        }
    }
}

/** The room's search, one per room: the search pane and the threads' top bar (version B, decocms/chat#1564) share it. */
@Composable
fun rememberRoomSearch(room: RoomPaneScope): RoomSearchModel =
    viewModel(key = "search/${room.roomId}") { RoomSearchModel(room.api, room.roomId) }

/** The room's search field (web RoomSearchField): the words, and the person filter when the room has people. */
@Composable
fun RoomSearchField(
    model: RoomSearchModel,
    search: RoomSearchModel.State,
    state: RoomState,
    placeholder: String,
    modifier: Modifier = Modifier,
    tag: String = A11y.Pane.SEARCH_FIELD,
) {
    OutlinedTextField(
        value = search.query,
        onValueChange = model::setQuery,
        placeholder = { Text(placeholder, maxLines = 1) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_room_search), contentDescription = null) },
        trailingIcon = if (state.members.size > 1) {
            { PeoplePicker(search.from, state, model::toggleFrom) }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { model.search(reset = true) }),
        modifier = modifier.testTag(tag),
    )
}

/**
 * The search's results (the person chip, the hits with author, time and the words in bold, "Mais"); a tap opens the
 * message ([onOpen]: thread, message).
 */
fun LazyListScope.roomSearchResults(
    model: RoomSearchModel,
    search: RoomSearchModel.State,
    state: RoomState,
    onOpen: (thread: String, messageId: Long?) -> Unit,
) {
    search.from?.let { email ->
        // web RoomSearchField `data-search-person`: the chosen person, with a way to take them out of the search.
        item(key = "person") {
            FilterChip(
                selected = true,
                onClick = { model.toggleFrom(email) },
                label = { Text(state.displayName(email)) },
                trailingIcon = { Icon(painterResource(R.drawable.ic_room_close), contentDescription = null) },
                modifier = Modifier.padding(horizontal = Spacing.screen).testTag(A11y.Pane.searchPerson(email)),
            )
        }
    }
    search.error?.let { error ->
        item(key = "error") { Text(stringResource(error), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(Spacing.xl)) }
    }
    if (search.searched && search.hits.isEmpty() && !search.loading) {
        item(key = "empty") {
            Text(
                if (search.term.isEmpty()) stringResource(R.string.search_empty) else stringResource(R.string.search_empty_term, search.term),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(Spacing.xl).testTag(A11y.Pane.SEARCH_EMPTY),
            )
        }
    }
    uniqueItems(search.hits, key = { "hit:${it.id}" }) { hit ->
        Column(
            Modifier.fillMaxWidth().clickable { onOpen(hit.thread, hit.id) }
                .padding(horizontal = Spacing.screen, vertical = 10.dp).testTag(A11y.Pane.searchHit(hit.id)),
            verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
        ) {
            Text(
                listOf(state.displayName(hit.author), hit.topic ?: stringResource(R.string.search_main), RelativeTime.listTime(hit.ts)).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(highlight(hit.snippet, search.query), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
    if (search.loading) {
        item(key = "loading") {
            Row(Modifier.fillMaxWidth().padding(Spacing.xl), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
            }
        }
    } else if (search.more) {
        item(key = "more") {
            TextButton(onClick = model::more, modifier = Modifier.padding(horizontal = Spacing.md).testTag(A11y.Pane.SEARCH_MORE)) {
                Text(stringResource(R.string.search_more))
            }
        }
    }
}

/**
 * What "Nada encontrado para “…”" shows: the whole trimmed text when it has a word of 2+ characters
 * (the server's rule, web `searchActive`), else "" (person only: "a", "a b").
 */
fun searchTerm(query: String): String = query.trim().takeIf { text -> text.split(Regex("\\s+")).any { it.length >= 2 } }.orEmpty()

/** The searched words in bold, case-insensitive. */
fun highlight(text: String, query: String): AnnotatedString {
    val words = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }
    if (words.isEmpty()) return AnnotatedString(text)
    val pattern = Regex(words.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    return buildAnnotatedString {
        append(text)
        pattern.findAll(text).forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold), it.range.first, it.range.last + 1) }
    }
}

/**
 * "Filtrar por pessoa" (web RoomSearchField's people popover): a [Command] with "Buscar pessoa…", the room's people
 * with their face, "· Você" and a check on the chosen one, and "Ninguém com esse nome" (ds.command).
 */
@Composable
private fun PeoplePicker(from: String?, state: RoomState, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    IconButton(onClick = { open = true }, modifier = Modifier.testTag(A11y.Pane.SEARCH_PEOPLE)) {
        Icon(
            painterResource(R.drawable.ic_room_people),
            contentDescription = stringResource(R.string.search_filter_person),
            tint = if (from != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false; query = "" }) {
        Command(Modifier.width(256.dp)) {
            CommandInput(query, { query = it }, stringResource(R.string.search_person_field), size = CommandTokens.InputSize.Sm)
            val people = state.members.filter { email ->
                query.isBlank() || listOf(state.displayName(email), email).any { it.contains(query.trim(), ignoreCase = true) }
            }
            Column(Modifier.heightIn(max = CommandTokens.LIST_MAX_HEIGHT).verticalScroll(rememberScrollState())) {
                if (people.isEmpty()) CommandEmpty(stringResource(R.string.search_person_none))
                CommandGroup(heading = null) {
                    people.forEach { email ->
                        CommandItem(onClick = { open = false; query = ""; onPick(email) }, modifier = Modifier.testTag(A11y.Pane.searchPersonOption(email))) {
                            Avatar(email, state.displayName(email), size = 24.dp, photoVersion = state.avatars[email])
                            Text(
                                state.displayName(email) + if (email == state.me) " · " + stringResource(R.string.search_person_you) else "",
                                Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                modifier = Modifier.size(CommandTokens.ICON).alpha(if (from == email) 1f else 0f),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
