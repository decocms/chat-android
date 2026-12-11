package cx.deco.android.features.home

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.IconSize
import cx.deco.android.features.chat.Drafts
import cx.deco.android.core.ui.AvatarSize
import android.content.ClipData
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextOverflow
import cx.deco.android.core.ui.ControlSize
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RouteSuggestion
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.DecoBadge
import kotlinx.coroutines.launch

/** The home's model for this nav entry, built from the app's container. */
@Composable
fun homeModel(container: AppContainer): HomeModel {
    val context = LocalContext.current
    return viewModel {
        HomeModel(
            container.me, container.api, SocketRoomCommands(container.realtime), PrefsOnboardingStore(context), SharedHomePrefs(context),
            forgetRoom = { id -> container.rooms.drop(id); Drafts.save(id, emptyMap()) },
        )
    }
}

/** A sheet over the home (iOS `HomeView.Sheet`). */
private sealed interface HomeSheet {
    data object NewRoom : HomeSheet
    data object NewMessage : HomeSheet
    data class Edit(val book: Book) : HomeSheet
    data class Route(val text: String, val suggestion: RouteSuggestion) : HomeSheet
}

/**
 * Home: the PWA's phone chat list. "Conversas", + (new room / new message),
 * your account, a search pill and the chips Todas / Não lidas / Esperando você;
 * the rooms and DMs below, live over /ws-me; "O que vamos resolver?" at the
 * bottom. iOS: `App/Features/Home/HomeView.swift`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    model: HomeModel,
    onOpenSettings: () -> Unit,
    onOpenArchived: () -> Unit,
    onOpenCompany: () -> Unit,
    onSignOut: () -> Unit,
    onOpenRoom: (roomId: String, threadId: String?) -> Unit,
    /** user-center.box: "Seu agent" on top of the list (track D's UserCenterBox); draws nothing when there is nothing. */
    userCenter: @Composable () -> Unit = {},
    /** inbox.workspace: the item's thread with what it is about; null = just the thread. */
    onOpenItem: ((InboxItem) -> Unit)? = null,
    /** navigation.rail: opened from the rail's search ("Conversas" over the shell): ← back to it. */
    onBack: (() -> Unit)? = null,
    /** Opened to search: the field takes the keyboard. */
    focusSearch: Boolean = false,
    /** navigation.room-delete: a room deleted from this list (the shell drops it if it was open). */
    onRoomDeleted: (roomId: String) -> Unit = {},
) {
    val state by model.me.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val onboardingDone by model.onboardingDone.collectAsStateWithLifecycle()
    val order by model.order.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf<HomeSheet?>(null) }

    // Back from a room: unread counts moved.
    LaunchedEffect(model) { model.reappeared() }
    LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(model) { model.deleted.collect { onRoomDeleted(it) } }

    val me = state.me
    val ready = me != null
    if (ready && me.books.isEmpty() && !onboardingDone) {
        Scaffold(modifier = Modifier.testTag(A11y.Home.ROOT)) { padding ->
            OnboardingView(model, Modifier.padding(padding)) { id -> onOpenRoom(id, null) }
        }
        return
    }

    Scaffold(
        modifier = Modifier.testTag(A11y.Home.ROOT),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (ready && filter != HomeFilter.Waiting) {
                AskBar(model) { text, suggestion -> sheet = HomeSheet.Route(text, suggestion) }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Header(
                model,
                onBack = onBack,
                focusSearch = focusSearch,
                onNewRoom = { sheet = HomeSheet.NewRoom },
                onNewMessage = { sheet = HomeSheet.NewMessage },
                onOpenGuide = { model.openGuide { id -> onOpenRoom(id, null) } },
                onOpenSettings = onOpenSettings,
                onOpenArchived = onOpenArchived,
                onOpenCompany = onOpenCompany,
                onSignOut = onSignOut,
            )
            when {
                me == null && state.error != null ->
                    ErrorState(stringResource(R.string.home_rooms_failed), state.error, onRetry = model::refresh, tag = A11y.Home.ERROR)
                me == null -> LoadingState(tag = A11y.Home.LOADING)
                filter == HomeFilter.Waiting -> InboxList(model) { item -> onOpenItem?.invoke(item) ?: onOpenRoom(item.bookId, item.thread) }
                filter == HomeFilter.All && order == HomeOrder.Mine && query.isBlank() ->
                    RailList(model, onOpenRoom = onOpenRoom, onEdit = { sheet = HomeSheet.Edit(it) }, userCenter = userCenter)
                else -> RoomList(model, onOpenRoom = onOpenRoom, onEdit = { sheet = HomeSheet.Edit(it) }, userCenter = userCenter)
            }
        }
    }

    when (val s = sheet) {
        null -> Unit
        HomeSheet.NewRoom -> NewRoomSheet(model, onDismiss = { sheet = null }) { id -> sheet = null; onOpenRoom(id, null) }
        HomeSheet.NewMessage -> NewMessageSheet(model, onDismiss = { sheet = null }) { id -> sheet = null; onOpenRoom(id, null) }
        is HomeSheet.Edit -> EditRoomSheet(model, s.book, onDismiss = { sheet = null })
        is HomeSheet.Route -> RouteSheet(model, s.text, s.suggestion, onDismiss = { sheet = null }) { id, thread ->
            sheet = null
            onOpenRoom(id, thread)
        }
    }
}

@Composable
private fun Header(
    model: HomeModel,
    onBack: (() -> Unit)?,
    focusSearch: Boolean,
    onNewRoom: () -> Unit,
    onNewMessage: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenArchived: () -> Unit,
    onOpenCompany: () -> Unit,
    onSignOut: () -> Unit,
) {
    val state by model.me.collectAsStateWithLifecycle()
    val openingGuide by model.openingGuide.collectAsStateWithLifecycle()
    val inbox by model.inbox.collectAsStateWithLifecycle()
    val resolving by model.resolving.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val me = state.me
    val waiting = inboxItems(me, inbox, setOfNotNull(resolving?.id)).size
    val unread = homeRooms(me).count { it.unread != Book.Unread.None }
    var plusMenu by remember { mutableStateOf(false) }
    var accountMenu by remember { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = Spacing.screen).padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.testTag(A11y.Room.BACK)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                }
            }
            Text(
                stringResource(R.string.home_conversations),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                // With ← on a 320 dp phone it would wrap and clip in the 56 row: one line, ellipsized.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // navigation.guide: the guide is a room of your own the server keeps up to date (the web's 📖 by the +).
            // 📖, + and your face: one size (ControlSize.iconButton, 40), each in a 48 touch area.
            RoundButton(stringResource(R.string.home_guide), enabled = !openingGuide, onClick = onOpenGuide, modifier = Modifier.testTag(A11y.Home.GUIDE)) {
                if (openingGuide) CircularProgressIndicator(Modifier.size(IconSize.sm), strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.ic_nav_guide), contentDescription = null, modifier = Modifier.size(IconSize.md))
            }
            Box {
                RoundButton(stringResource(R.string.home_new), onClick = { plusMenu = true }, modifier = Modifier.testTag(A11y.Home.PLUS)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(IconSize.md))
                }
                DropdownMenu(expanded = plusMenu, onDismissRequest = { plusMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_new_room)) },
                        onClick = { plusMenu = false; onNewRoom() },
                        modifier = Modifier.testTag(A11y.Home.NEW_ROOM),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_new_message)) },
                        onClick = { plusMenu = false; onNewMessage() },
                        modifier = Modifier.testTag(A11y.Home.NEW_MESSAGE),
                    )
                }
            }
            Box(Modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
                val accountLabel = stringResource(R.string.home_account)
                Box(
                    Modifier.clip(CircleShape).clickable { accountMenu = true }
                        .testTag(A11y.Home.ACCOUNT).semantics { contentDescription = accountLabel },
                ) {
                    Avatar(me?.email.orEmpty(), me?.name ?: me?.email ?: "?", size = ControlSize.iconButton, photoVersion = me?.avatar)
                }
                if (waiting > 0) {
                    // user-center.count: what waits on you, on your face.
                    DecoBadge(
                        waiting,
                        DecoColors.destructive,
                        Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).testTag(A11y.Home.CENTER_COUNT),
                        size = BadgeSize.xs,
                        ring = MaterialTheme.colorScheme.background,
                    )
                }
                DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                    me?.email?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 8.dp))
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.settings_title)) }, onClick = { accountMenu = false; onOpenSettings() },
                        modifier = Modifier.testTag(A11y.Home.SETTINGS))
                    DropdownMenuItem(text = { Text(stringResource(R.string.home_archived)) }, onClick = { accountMenu = false; onOpenArchived() },
                        modifier = Modifier.testTag(A11y.Home.ARCHIVED))
                    DropdownMenuItem(text = { Text(stringResource(R.string.home_company)) }, onClick = { accountMenu = false; onOpenCompany() },
                        modifier = Modifier.testTag(A11y.Home.COMPANY))
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_sign_out_device), color = DecoColors.destructive) },
                        onClick = { accountMenu = false; onSignOut() },
                        modifier = Modifier.testTag(A11y.Home.SIGN_OUT),
                    )
                }
            }
        }

        SearchPill(query, model::setQuery, focusSearch)
        Spacer(Modifier.height(10.dp))

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(R.string.home_chip_all), null, filter == HomeFilter.All, HomeFilter.All, model::setFilter)
            if (unread > 0 || filter == HomeFilter.Unread) {
                Chip(stringResource(R.string.home_chip_unread), unread, filter == HomeFilter.Unread, HomeFilter.Unread, model::setFilter)
            }
            if (waiting > 0 || filter == HomeFilter.Waiting) {
                Chip(stringResource(R.string.home_chip_waiting), waiting, filter == HomeFilter.Waiting, HomeFilter.Waiting, model::setFilter)
            }
            if (filter == HomeFilter.All) OrderChip(model)
        }
    }
}

@Composable
private fun SearchPill(query: String, onChange: (String) -> Unit, focus: Boolean = false) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val focuser = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(focus) { if (focus) runCatching { focuser.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().height(ControlSize.field).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = Spacing.lg, end = if (query.isEmpty()) Spacing.lg else Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = muted, modifier = Modifier.size(IconSize.md))
        Spacer(Modifier.width(8.dp))
        // The hint and the text share one style (size and line), so nothing moves on the first letter.
        val style = fieldText(17.sp)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text(stringResource(R.string.home_search), color = muted, style = style, maxLines = 1)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth().focusRequester(focuser).testTag(A11y.Home.SEARCH),
            )
        }
        if (query.isNotEmpty()) {
            // A 36 round button in the 44 pill (its touch area is still 48).
            IconButton(onClick = { onChange("") }, modifier = Modifier.size(ControlSize.field - Spacing.md)) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.home_clear_search), tint = muted, modifier = Modifier.size(IconSize.md))
            }
        }
    }
}

@Composable
private fun Chip(label: String, count: Int?, on: Boolean, filter: HomeFilter, select: (HomeFilter) -> Unit) =
    HomeChip(label, onClick = { select(filter) }, modifier = Modifier.testTag(A11y.Home.chip(filter.key)), selected = on, count = count)

/**
 * The one chip of Home's bar (Todas / Não lidas / Esperando, and the order chip with its outline): [ControlSize.chip]
 * tall, 12 at the sides, 4 inside, `labelLarge`.
 */
@Composable
internal fun HomeChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    outlined: Boolean = false,
    count: Int? = null,
    @androidx.annotation.DrawableRes icon: Int? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant
    Row(
        modifier.height(ControlSize.chip).clip(CircleShape)
            .then(
                if (outlined) Modifier.border(1.dp, scheme.outline, CircleShape)
                else Modifier.background(if (selected) scheme.primary else scheme.surfaceVariant),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg)
            .semantics { if (selected) this.selected = true },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(IconSize.sm))
        Text(label, color = color, style = MaterialTheme.typography.labelLarge)
        if (count != null) Text(count.toString(), color = color, style = MaterialTheme.typography.labelLarge)
    }
}

/** A confirmation waiting on the person (navigation.leave-archive). */
internal sealed interface Confirm {
    val book: Book
    data class Archive(override val book: Book) : Confirm
    data class Leave(override val book: Book) : Confirm
    /** navigation.room-delete: "Apagar sala", the owner's, for everyone. */
    data class Delete(override val book: Book) : Confirm
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun RoomList(model: HomeModel, onOpenRoom: (String, String?) -> Unit, onEdit: (Book) -> Unit, userCenter: @Composable () -> Unit = {}) {
    val state by model.me.collectAsStateWithLifecycle()
    val online by model.online.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val refreshing by model.refreshing.collectAsStateWithLifecycle()
    val me = state.me
    val you = stringResource(R.string.home_you)
    val shown = shownRooms(homeRooms(me), filter, query) { roomTitle(it, me, you) }
    val now = System.currentTimeMillis()
    val scope = rememberCoroutineScope()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag(A11y.Home.LIST)) {
            item(key = "userCenter") { userCenter() }
            // Message requests and invites waiting on you come first (dms.requests, auth.invite-accept).
            uniqueItems(me?.requests.orEmpty(), key = { "req:" + it.email }) { request ->
                RequestRow(
                    request,
                    onAccept = { scope.launch { model.accept(request.email)?.let { onOpenRoom(it, null) } } },
                    onDecline = { model.decline(request.email) },
                )
            }
            uniqueItems(me?.invites.orEmpty(), key = { "inv:" + it.bookId }) { invite -> InviteRow(invite) { onOpenRoom(invite.bookId, null) } }
            uniqueItems(shown, key = { it.id }) { book ->
                val swipe = rememberSwipeToDismissBoxState()
                val unread = book.unread != Book.Unread.None
                SwipeToDismissBox(
                    state = swipe,
                    enableDismissFromStartToEnd = unread,
                    enableDismissFromEndToStart = false,
                    onDismiss = {
                        model.markRead(book)
                        scope.launch { swipe.reset() }
                    },
                    backgroundContent = { SwipeBackground(stringResource(R.string.home_mark_read_short), MARK_READ, Alignment.CenterStart) },
                    modifier = Modifier.animateItem(),
                ) {
                    Box(Modifier.background(MaterialTheme.colorScheme.background)) {
                        RoomRow(
                            book, me, online, now,
                            Modifier
                                .combinedClickable(onClick = { onOpenRoom(book.id, null) }, onLongClick = { menuFor = book.id })
                                .testTag(A11y.Home.row(book.id)),
                        )
                        RoomMenu(
                            book = book,
                            expanded = menuFor == book.id,
                            onDismiss = { menuFor = null },
                            onMarkRead = { model.markRead(book) },
                            onEdit = { onEdit(book) },
                            onArchive = { confirm = Confirm.Archive(book) },
                            onLeave = { confirm = Confirm.Leave(book) },
                            you = me?.email,
                            onDelete = { confirm = Confirm.Delete(book) },
                        )
                    }
                }
            }
            uniqueItems(me?.sent.orEmpty(), key = { "sent:" + it.email }) { SentRow(it) }
            search?.let { result ->
                if (result.epics.isNotEmpty()) {
                    item(key = "h:threads") { SectionHeader(stringResource(R.string.home_threads)) }
                    uniqueItems(result.epics, key = { "t:" + it.id }) { SearchThreadRow(it) { onOpenRoom(it.roomId, it.id) } }
                }
                if (result.messages.isNotEmpty()) {
                    item(key = "h:messages") { SectionHeader(stringResource(R.string.home_messages)) }
                    uniqueItems(result.messages, key = { "m:" + it.id }) { hit ->
                        SearchMessageRow(hit) { onOpenRoom(hit.roomId, hit.thread.takeIf { it != MAIN_THREAD }) }
                    }
                }
            }
        }
        if (shown.isEmpty() && search == null && me?.invites.isNullOrEmpty() && me?.requests.isNullOrEmpty()) {
            Text(
                if (query.isBlank()) stringResource(R.string.home_all_read) else stringResource(R.string.home_no_match, query.trim()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).testTag(A11y.Home.EMPTY),
            )
        }
    }

    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
}

/** "Arquivar" / "Sair da sala" / "Apagar sala" ask first (navigation.leave-archive, navigation.room-delete). */
@Composable
internal fun ConfirmDialog(c: Confirm, model: HomeModel, onDone: () -> Unit) {
    val state by model.me.collectAsStateWithLifecycle()
    val title = roomTitle(c.book, state.me, stringResource(R.string.home_you))
    if (c is Confirm.Delete) {
        val deleting by model.deleting.collectAsStateWithLifecycle()
        val pending = deleting?.takeIf { it.roomId == c.book.id }
        val gone = state.me?.books?.none { it.id == c.book.id } == true
        // Done (the room left the list, here or by a refetch): the confirm closes, as the web's.
        LaunchedEffect(gone) { if (gone) onDone() }
        DisposableEffect(Unit) { onDispose { model.dismissDelete() } }
        DeleteRoomDialog(
            title = title,
            busy = pending?.busy == true,
            issue = pending?.issue,
            onConfirm = { model.delete(c.book) },
            onDismiss = { if (pending?.busy != true) onDone() },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(if (c is Confirm.Leave) R.string.home_confirm_leave_title else R.string.home_confirm_archive_title)) },
        text = { Text(stringResource(if (c is Confirm.Leave) R.string.home_confirm_leave_body else R.string.home_confirm_archive_body, title)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDone()
                    if (c is Confirm.Leave) model.leave(c.book) else model.archive(c.book)
                },
                modifier = Modifier.testTag(if (c is Confirm.Leave) A11y.Home.CONFIRM_LEAVE else A11y.Home.CONFIRM_ARCHIVE),
            ) {
                Text(
                    stringResource(if (c is Confirm.Leave) R.string.home_leave else R.string.home_archive),
                    color = if (c is Confirm.Leave) DecoColors.destructive else Color.Unspecified,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.home_cancel)) } },
    )
}

/**
 * "Apagar “title” pra todos?" (web AppNavigationDialogs' delete): Cancelar and a red Apagar sala that waits for the
 * server ([busy]); a refusal stays in the dialog as a short line ([issue]).
 */
@Composable
internal fun DeleteRoomDialog(title: String, busy: Boolean, issue: RoomDelete.Issue?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_confirm_delete_title, title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(stringResource(R.string.home_confirm_delete_body))
                if (issue != null) {
                    Text(
                        stringResource(issue.text),
                        color = DecoColors.destructive,
                        modifier = Modifier.testTag(A11y.Home.DELETE_ERROR),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy, modifier = Modifier.testTag(A11y.Home.CONFIRM_DELETE)) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(IconSize.sm), color = DecoColors.destructive, strokeWidth = 2.dp)
                    Spacer(Modifier.width(Spacing.sm))
                }
                Text(stringResource(R.string.home_delete), color = DecoColors.destructive)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.home_cancel)) } },
    )
}

/** Long press on a room (navigation.room-menu). */
@Composable
internal fun RoomMenu(
    book: Book,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onMarkRead: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onLeave: () -> Unit,
    /** navigation.reorder: "Mover…" (Minha ordem); null = not offered. */
    onMove: (() -> Unit)? = null,
    /** Your email: "Apagar sala" shows only to the room's owner ([RoomDelete.offered]). */
    you: String? = null,
    onDelete: () -> Unit = {},
) {
    val clipboard = LocalClipboard.current
    val origin = LocalAppContainer.current.api.origin.toString()
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.home_link_copied)
    val context = LocalContext.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (book.unread != Book.Unread.None) {
            DropdownMenuItem(text = { Text(stringResource(R.string.home_mark_read)) }, onClick = { onDismiss(); onMarkRead() },
                modifier = Modifier.testTag(A11y.Home.MARK_READ))
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.home_copy_link)) },
            onClick = {
                onDismiss()
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(copied, roomLink(origin, book.id)))) }
                // Android 13+ shows its own "copied" confirmation.
                if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, copied, android.widget.Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.testTag(A11y.Home.COPY_LINK),
        )
        if (!book.isDM) {
            DropdownMenuItem(text = { Text(stringResource(R.string.home_edit_room)) }, onClick = { onDismiss(); onEdit() },
                modifier = Modifier.testTag(A11y.Home.EDIT))
        }
        if (onMove != null && !book.isDM) {
            DropdownMenuItem(text = { Text(stringResource(R.string.nav_move)) }, onClick = { onDismiss(); onMove() },
                modifier = Modifier.testTag(A11y.Nav.MOVE))
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.home_archive)) }, onClick = { onDismiss(); onArchive() },
            modifier = Modifier.testTag(A11y.Home.ARCHIVE))
        if (!book.isDM) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_leave), color = DecoColors.destructive) },
                onClick = { onDismiss(); onLeave() },
                modifier = Modifier.testTag(A11y.Home.LEAVE),
            )
        }
        if (RoomDelete.offered(book, you)) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_delete), color = DecoColors.destructive) },
                onClick = { onDismiss(); onDelete() },
                modifier = Modifier.testTag(A11y.Home.DELETE),
            )
        }
    }
}

/** "O que vamos resolver?" (home.ask-router): the server suggests where it goes; you confirm. */
@Composable
private fun AskBar(model: HomeModel, confirm: (String, RouteSuggestion) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    Surface(color = scheme.background, modifier = Modifier.imePadding()) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The field is 44 (ControlSize.field) and so is the send button beside it; it grows with a longer ask.
            Box(
                Modifier.weight(1f).heightIn(min = ControlSize.field).clip(CircleShape).background(scheme.surface)
                    .border(1.dp, scheme.outline, CircleShape)
                    .padding(horizontal = Spacing.screen, vertical = Spacing.md),
                contentAlignment = Alignment.CenterStart,
            ) {
                // One style for the hint and the text, so typing doesn't change the size.
                val style = fieldText(16.sp)
                if (text.isEmpty()) Text(stringResource(R.string.home_ask_hint), color = scheme.onSurfaceVariant, style = style, maxLines = 1)
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    maxLines = 4,
                    textStyle = style.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.onSurface),
                    modifier = Modifier.fillMaxWidth().testTag(A11y.Home.ASK),
                )
            }
            // 6 + the button's 2 of touch area beyond its 44 circle: 8 between the two, as drawn.
            Spacer(Modifier.width(Spacing.sm))
            val enabled = text.isNotBlank() && !busy
            RoundButton(
                stringResource(R.string.home_ask_send),
                onClick = {
                    scope.launch {
                        busy = true
                        val value = text.trim()
                        model.route(value)?.let { confirm(value, it); text = "" }
                        busy = false
                    }
                },
                enabled = enabled,
                size = ControlSize.field,
                container = if (enabled) scheme.primary else scheme.surfaceVariant,
                modifier = Modifier.testTag(A11y.Home.ASK_SEND),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(IconSize.md), strokeWidth = 2.dp, color = scheme.onPrimary)
                } else {
                    Icon(
                        painterResource(R.drawable.ic_arrow_upward),
                        contentDescription = null,
                        tint = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(IconSize.md),
                    )
                }
            }
        }
    }
}

/** A field's text and its hint: the body style at [size] with the line set to match, so both sit the same. */
@Composable
private fun fieldText(size: androidx.compose.ui.unit.TextUnit): TextStyle =
    MaterialTheme.typography.bodyLarge.copy(fontSize = size, lineHeight = size * 1.3f)

/**
 * A round button, 40 on the surface tone by default (web `size-10` in the home bar), in a 48 touch area. The ask bar's
 * send is the field's 44 instead, beside it.
 */
@Composable
private fun RoundButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = ControlSize.iconButton,
    container: Color = MaterialTheme.colorScheme.surfaceVariant,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .clip(CircleShape)
            .background(container)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}
