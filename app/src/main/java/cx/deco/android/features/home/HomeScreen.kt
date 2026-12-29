package cx.deco.android.features.home

import cx.deco.android.features.onboarding.tourTarget
import cx.deco.android.features.welcome.WelcomeChat
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.navigation.AppLink
import cx.deco.android.navigation.RecentPlaces
import cx.deco.android.designsystem.rememberRowSlide
import cx.deco.android.designsystem.rowSlide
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import cx.deco.android.core.chat.RoomArchive
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.ErrorState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.DecoBadge
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import cx.deco.android.core.chat.BroadcastAudience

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
    data object NewThread : HomeSheet
    data class NewBroadcast(val room: BroadcastAudience.Room? = null) : HomeSheet
    data class Edit(val book: Book) : HomeSheet
}

/**
 * "Comunicado para a sala" in a room's menu (web RoomMenu): opens "Novo comunicado" with that room's chip. Given by the
 * screen that draws the sheet (the shell, the home); null = not offered.
 */
internal val LocalRoomBroadcast = staticCompositionLocalOf<((BroadcastAudience.Room) -> Unit)?> { null }

/**
 * Home: the PWA's phone chat list. "Conversas", + (new room / new message),
 * your account, a search pill and the chips Todas / Não lidas / Esperando você;
 * the rooms and DMs below, live over /ws-me. iOS: `App/Features/Home/HomeView.swift`.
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
    /** navigation.search-paste-link: a pasted link's room, opened where the link says (thread, message, pane). */
    onOpenLink: (AppLink.Room) -> Unit = { onOpenRoom(it.roomId, it.thread) },
    /** navigation.search-recent: the room on screen behind the search (its place is left out of "Recentes"). */
    currentRoom: String? = null,
) {
    val state by model.me.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val onboardingDone by model.onboardingDone.collectAsStateWithLifecycle()
    val order by model.order.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    // navigation.rail-active: opened by the rail's "Outras salas (N)", the search lists only those rooms; leaving it
    // ends that (the next search is the whole one).
    val only by model.only.collectAsStateWithLifecycle()
    DisposableEffect(model) { onDispose { model.clearOnly() } }
    val snackbar = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf<HomeSheet?>(null) }
    // navigation.search-recent (web SearchPalette): while the search is on and nothing is typed, the places you had on
    // screen last, as they were when the search opened (web search.ts `recent`).
    var searching by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val owner = state.me?.email.orEmpty()
    val recent = remember(searching, owner, currentRoom) {
        if (searching) RecentPlaces.recent(RecentPlaces.of(context).places(owner), currentRoom) else emptyList()
    }
    val openPlace: (RecentPlaces.Place) -> Unit = { onOpenRoom(it.roomId, it.thread) }

    // Back from a room: unread counts moved.
    LaunchedEffect(model) { model.reappeared() }
    val resources = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(resources.getString(it)) } }
    LaunchedEffect(model) { model.deleted.collect { onRoomDeleted(it) } }
    FolderDeletedNotice(model, snackbar)

    val me = state.me
    val ready = me != null
    // onboarding.welcome-chat (web welcomeEligible): a new person (no room yet, the first run not over on this device)
    // gets the welcome conversation. Once it opened it stays until it ends in a room (web WELCOME_FLAG_KEY), so the
    // first room it makes or joins does not end it.
    var welcoming by rememberSaveable { mutableStateOf(false) }
    if (ready && me.books.isEmpty() && !onboardingDone) welcoming = true
    if (ready && welcoming && !onboardingDone) {
        Scaffold(modifier = Modifier.testTag(A11y.Home.ROOT)) { padding ->
            WelcomeChat(model, Modifier.padding(padding)) { id -> onOpenRoom(id, null) }
        }
        return
    }

    CompositionLocalProvider(LocalRoomBroadcast provides { sheet = HomeSheet.NewBroadcast(it) }) {
        Scaffold(
            modifier = Modifier.testTag(A11y.Home.ROOT),
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Header(
                    model,
                    onBack = onBack,
                    focusSearch = focusSearch,
                    onNewRoom = { sheet = HomeSheet.NewRoom },
                    onNewMessage = { sheet = HomeSheet.NewMessage },
                    onNewBroadcast = { sheet = HomeSheet.NewBroadcast() },
                    onNewThread = { sheet = HomeSheet.NewThread },
                    onOpenGuide = { model.openGuide { id -> onOpenRoom(id, null) } },
                    onOpenSettings = onOpenSettings,
                    onOpenArchived = onOpenArchived,
                    onOpenCompany = onOpenCompany,
                    onSignOut = onSignOut,
                    onSearching = { searching = it },
                    // Search with nothing typed opens the first recent place (web: Enter opens the first row).
                    onSearch = { recent.firstOrNull()?.let(openPlace) },
                )
                if (only == null && searching && query.isEmpty() && me != null && recent.isNotEmpty()) {
                    RecentSection(recent, me, openPlace)
                }
                when {
                    me == null && state.error != null ->
                        ErrorState(stringResource(R.string.home_rooms_failed), onRetry = model::refresh, tag = A11y.Home.ERROR)
                    me == null -> LoadingState(tag = A11y.Home.LOADING)
                    only != null -> RailOthers(me, query, only.orEmpty(), onOpenRoom = { onOpenRoom(it, null) }, onAgentOn = model::agentOn)
                    filter == HomeFilter.Waiting -> InboxList(model) { item -> onOpenItem?.invoke(item) ?: onOpenRoom(item.bookId, item.thread) }
                    // No rooms yet: the plain list, which says so ("Nada espera você.") and offers the first room.
                    filter == HomeFilter.All && order == HomeOrder.Mine && query.isBlank() && homeRooms(me).isNotEmpty() ->
                        RailList(model, onOpenRoom = onOpenRoom, onEdit = { sheet = HomeSheet.Edit(it) }, userCenter = userCenter)
                    else -> RoomList(
                        model,
                        onOpenRoom = onOpenRoom,
                        onOpenLink = onOpenLink,
                        onEdit = { sheet = HomeSheet.Edit(it) },
                        userCenter = userCenter,
                        onNewRoom = { sheet = HomeSheet.NewRoom },
                    )
                }
            }
        }
    }

    when (val s = sheet) {
        null -> Unit
        HomeSheet.NewRoom -> NewRoomSheet(model, onDismiss = { sheet = null }) { id -> sheet = null; onOpenRoom(id, null) }
        HomeSheet.NewMessage -> NewMessageSheet(model, onDismiss = { sheet = null }, onNewThread = { sheet = HomeSheet.NewThread }) { id -> sheet = null; onOpenRoom(id, null) }
        HomeSheet.NewThread -> NewThreadLauncherSheet(
            NewThreadTarget.Inbox, state.me?.books.orEmpty(), onScreen = currentRoom,
            onOpenThread = { room, thread -> sheet = null; onOpenRoom(room, thread) }, onDismiss = { sheet = null },
        )
        // Sent: the broadcast's thread in your smart Inbox (web AppShell openSentBroadcast).
        is HomeSheet.NewBroadcast -> BroadcastComposerSheet(model, onDismiss = { sheet = null }, room = s.room) { id, thread ->
            sheet = null; onOpenRoom(id, thread)
        }
        is HomeSheet.Edit -> EditRoomSheet(model, s.book, onDismiss = { sheet = null })
    }
}

@Composable
private fun Header(
    model: HomeModel,
    onBack: (() -> Unit)?,
    focusSearch: Boolean,
    onNewRoom: () -> Unit,
    onNewMessage: () -> Unit,
    onNewBroadcast: () -> Unit,
    onNewThread: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenArchived: () -> Unit,
    onOpenCompany: () -> Unit,
    onSignOut: () -> Unit,
    onSearching: (Boolean) -> Unit = {},
    onSearch: () -> Unit = {},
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
            // onboarding.tour: the 📖 is a menu, as the web's: "Abrir o guia" and "Ver o tour".
            var guideMenu by remember { mutableStateOf(false) }
            var whatsNew by remember { mutableStateOf(false) }
            Box {
                RoundButton(stringResource(R.string.home_guide), enabled = !openingGuide, onClick = { guideMenu = true },
                    modifier = Modifier.testTag(A11y.Home.GUIDE).tourTarget("guide")) {
                    if (openingGuide) CircularProgressIndicator(Modifier.size(IconSize.sm), strokeWidth = 2.dp)
                    else Icon(painterResource(R.drawable.ic_nav_guide), contentDescription = null, modifier = Modifier.size(IconSize.md))
                }
                DropdownMenu(expanded = guideMenu, onDismissRequest = { guideMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.tour_open_guide)) }, onClick = { guideMenu = false; onOpenGuide() },
                        modifier = Modifier.testTag("home.guide.open"))
                    DropdownMenuItem(text = { Text(stringResource(R.string.tour_show)) }, onClick = { guideMenu = false; cx.deco.android.features.onboarding.Tour.start() },
                        modifier = Modifier.testTag("home.guide.tour"))
                    // home.update-notes: on a phone only the window, no update banner (Pam, thread 1497d9bb msg 10775);
                    // below a divider, as the web's "?" menu (decocms/chat#1765).
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.home_whats_new)) }, onClick = { guideMenu = false; whatsNew = true },
                        modifier = Modifier.testTag(A11y.Home.WHATS_NEW))
                }
                if (whatsNew) cx.deco.android.features.account.WhatsNewSheet(onDismiss = { whatsNew = false })
            }
            Box {
                RoundButton(stringResource(R.string.home_new), onClick = { plusMenu = true }, modifier = Modifier.testTag(A11y.Home.PLUS).tourTarget("new")) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(IconSize.md))
                }
                DropdownMenu(expanded = plusMenu, onDismissRequest = { plusMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.listpills_new_thread)) },
                        onClick = { plusMenu = false; onNewThread() },
                        modifier = Modifier.testTag(A11y.NewThread.ROW),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_new_room)) },
                        onClick = { plusMenu = false; onNewRoom() },
                        modifier = Modifier.testTag(A11y.Home.NEW_ROOM),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.broadcast_new)) },
                        onClick = { plusMenu = false; onNewBroadcast() },
                        modifier = Modifier.testTag(A11y.Home.NEW_BROADCAST),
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

        SearchPill(query, model::setQuery, focusSearch, onFocus = onSearching, onSearch = onSearch)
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
private fun SearchPill(
    query: String,
    onChange: (String) -> Unit,
    focus: Boolean = false,
    onFocus: (Boolean) -> Unit = {},
    onSearch: () -> Unit = {},
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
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
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                    if (query.isBlank()) onSearch()
                    keyboard?.hide()
                }),
                modifier = Modifier.fillMaxWidth().focusRequester(focuser)
                    .onFocusChanged { onFocus(it.isFocused) }.testTag(A11y.Home.SEARCH).tourTarget("search"),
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
private fun RoomList(
    model: HomeModel,
    onOpenRoom: (String, String?) -> Unit,
    onEdit: (Book) -> Unit,
    userCenter: @Composable () -> Unit = {},
    onNewRoom: () -> Unit = {},
    onOpenLink: (AppLink.Room) -> Unit = { onOpenRoom(it.roomId, it.thread) },
) {
    val state by model.me.collectAsStateWithLifecycle()
    val online by model.online.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val refreshing by model.refreshing.collectAsStateWithLifecycle()
    val me = state.me
    val you = stringResource(R.string.home_you)
    val shown = shownRooms(homeRooms(me), filter, query) { roomTitle(it, me, you) }
    // inbox.send-to-top (web flipList.ts in ChatList): a room with news slides to the top; a new filter or search is
    // drawn in place.
    val slide = rememberRowSlide(filter, query)
    // navigation.search-paste-link: a pasted link to a room of this app is one row on top (web search.ts linkTarget).
    val link = remember(query) { AppLink.fromQuery(query, model.api.origin.toString()) }
    val now = System.currentTimeMillis()
    val scope = rememberCoroutineScope()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var moveFor by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag(A11y.Home.LIST)) {
            item(key = "userCenter") { userCenter() }
            link?.let { target ->
                item(key = "h:link") { SectionHeader(stringResource(R.string.home_search_link)) }
                item(key = "link") { SearchLinkRow(target, me) { onOpenLink(target) } }
            }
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
                val unread = roomUnread(me, book)
                SwipeToDismissBox(
                    state = swipe,
                    enableDismissFromStartToEnd = unread,
                    enableDismissFromEndToStart = false,
                    onDismiss = {
                        model.markRead(book)
                        scope.launch { swipe.reset() }
                    },
                    backgroundContent = { SwipeBackground(stringResource(R.string.home_mark_read_short), MARK_READ, Alignment.CenterStart) },
                    modifier = rowSlide(slide),
                ) {
                    Box(Modifier.background(MaterialTheme.colorScheme.background)) {
                        RoomRow(
                            book, me, online, now,
                            Modifier
                                .combinedClickable(onClick = { onOpenRoom(book.id, null) }, onLongClick = { menuFor = book.id })
                                .testTag(A11y.Home.row(book.id))
                                .then(if (book.isDM) Modifier else Modifier.tourTarget("rooms")),
                        )
                        RoomMenu(
                            book = book,
                            me = me,
                            expanded = menuFor == book.id,
                            onDismiss = { menuFor = null },
                            onMarkRead = { model.markRead(book) },
                            onMarkUnread = { model.markUnread(book) },
                            onEdit = { onEdit(book) },
                            onArchive = { confirm = Confirm.Archive(book) },
                            onLeave = { confirm = Confirm.Leave(book) },
                            onMove = if (book.isDM) null else ({ moveFor = book.id }),
                            noFolders = me?.folders.isNullOrEmpty(),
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
        when (homeEmpty(me, shown, query, search != null || link != null)) {
            null -> Unit
            // No rooms yet (the web's Home): nothing waits, and the first room is one tap away.
            HomeEmpty.NoRooms -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.home_nothing_waits),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(A11y.Home.EMPTY),
                )
                Button(onClick = onNewRoom, modifier = Modifier.testTag(A11y.Home.FIRST_ROOM)) {
                    Text(stringResource(R.string.home_first_room))
                }
            }
            HomeEmpty.AllRead, HomeEmpty.NoMatch -> Text(
                if (query.isBlank()) stringResource(R.string.home_all_read) else stringResource(R.string.home_no_match, query.trim()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).testTag(A11y.Home.EMPTY),
            )
        }
    }

    confirm?.let { c -> ConfirmDialog(c, model) { confirm = null } }
    MoveToFolderHost(model, moveFor, onDismiss = { moveFor = null }, inline = false)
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
    if (c is Confirm.Archive) {
        ArchiveRoomDialog(c.book, title, onConfirm = { onDone(); model.archive(c.book) }, onDismiss = onDone)
        return
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.home_confirm_leave_title)) },
        text = { Text(stringResource(R.string.home_confirm_leave_body, title)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDone()
                    model.leave(c.book)
                },
                modifier = Modifier.testTag(A11y.Home.CONFIRM_LEAVE),
            ) {
                Text(stringResource(R.string.home_leave), color = DecoColors.destructive)
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.home_cancel)) } },
    )
}

/**
 * "Arquivar" asks first (web AppNavigationDialogs' archive): a room is archived for everyone (shared/roomArchive.ts),
 * so the dialog lists what that changes and the button says "Arquivar sala"; a DM or a group only for you.
 */
@Composable
internal fun ArchiveRoomDialog(book: Book, title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val forAll = RoomArchive.scopeOf(book) == "room"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (book.dm) stringResource(R.string.home_confirm_archive_dm_title, title)
                else stringResource(R.string.home_confirm_archive_title, title),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    stringResource(
                        when {
                            book.dm -> R.string.home_confirm_archive_dm_body
                            forAll -> R.string.home_archive_room_help
                            else -> R.string.home_confirm_archive_body
                        },
                    ),
                )
                if (forAll) {
                    listOf(
                        R.string.home_archive_room_out,
                        R.string.home_archive_room_agents,
                        R.string.home_archive_room_stays,
                        R.string.home_archive_room_restore,
                    ).forEach { line ->
                        Text(
                            "• " + stringResource(line),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(A11y.Home.CONFIRM_ARCHIVE)) {
                Text(
                    stringResource(if (forAll) R.string.home_archive_room_action else R.string.home_archive),
                    color = DecoColors.destructive,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_cancel)) } },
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
    /**
     * One read item, never hidden (deco.chat thread 04b8d09e msg 6266): "Marcar como lida" when the room has something
     * to read ([roomUnread], decocms/chat #1509), else "Marcar como não lida" ([onMarkUnread]: its main unread again).
     */
    me: Me?,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onMarkRead: () -> Unit,
    /** "Marcar como não lida" on a read room (web RoomMenu `markUnread`); null = not offered. */
    onMarkUnread: (() -> Unit)?,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onLeave: () -> Unit,
    /** navigation.folders: "Mover para pasta" (every room but a DM, in any list); null = not offered. */
    onMove: (() -> Unit)? = null,
    /** navigation.reorder: "Reordenar" (Minha ordem, when it can move); null = not offered. */
    onReorder: (() -> Unit)? = null,
    /** "Mover para pasta" says "Você ainda não tem pastas" under it. */
    noFolders: Boolean = false,
    /** Your email: "Apagar sala" shows only to the room's owner ([RoomDelete.offered]). */
    you: String? = null,
    onDelete: () -> Unit = {},
    /** navigation.favorites: "Favoritar sala" / "Tirar dos favoritos" (the rail's menu, web RoomMenu); null = not offered. */
    onFavorite: ((Boolean) -> Unit)? = null,
) {
    val clipboard = LocalClipboard.current
    val origin = LocalAppContainer.current.api.origin.toString()
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.home_link_copied)
    val context = LocalContext.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (roomUnread(me, book)) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_mark_read)) },
                onClick = { onDismiss(); onMarkRead() },
                modifier = Modifier.testTag(A11y.Home.MARK_READ),
            )
        } else if (onMarkUnread != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.thread_mark_unread)) },
                onClick = { onDismiss(); onMarkUnread() },
                modifier = Modifier.testTag(A11y.Home.MARK_UNREAD),
            )
        }
        if (onFavorite != null && !book.isDM) {
            val on = book.isFavorite
            DropdownMenuItem(
                text = { Text(stringResource(if (on) R.string.nav_unfavorite else R.string.nav_favorite)) },
                leadingIcon = { Icon(painterResource(if (on) R.drawable.ic_star_filled else R.drawable.ic_star), null) },
                onClick = { onDismiss(); onFavorite(!on) },
                modifier = Modifier.testTag("home.favorite." + if (on) "off" else "on"),
            )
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
        if (!book.isDM && !book.isChatChannel) {
            DropdownMenuItem(text = { Text(stringResource(R.string.home_edit_room)) }, onClick = { onDismiss(); onEdit() },
                modifier = Modifier.testTag(A11y.Home.EDIT))
        }
        if (onMove != null && !book.isDM) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text(stringResource(R.string.nav_move))
                        if (noFolders) {
                            Text(stringResource(R.string.nav_no_folders), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                onClick = { onDismiss(); onMove() },
                modifier = Modifier.testTag(A11y.Nav.MOVE),
            )
        }
        if (onReorder != null && !book.isDM) {
            DropdownMenuItem(text = { Text(stringResource(R.string.nav_reorder)) }, onClick = { onDismiss(); onReorder() },
                modifier = Modifier.testTag(A11y.Nav.REORDER))
        }
        // web RoomMenu: "Novo comunicado" with this room's members, in any room that is not a DM, a smart Inbox or a
        // chat channel.
        val broadcast = LocalRoomBroadcast.current
        if (broadcast != null && !book.isDM && !book.isOfficialChat) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.broadcast_to_room)) },
                onClick = { onDismiss(); broadcast(BroadcastAudience.Room(book.id, book.title.trim().ifEmpty { book.id })) },
                modifier = Modifier.testTag(A11y.Home.ROOM_BROADCAST),
            )
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.home_archive)) }, onClick = { onDismiss(); onArchive() },
            modifier = Modifier.testTag(A11y.Home.ARCHIVE))
        if (!book.isDM && !book.isChatChannel) {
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

/** A field's text and its hint: the body style at [size] with the line set to match, so both sit the same. */
@Composable
private fun fieldText(size: androidx.compose.ui.unit.TextUnit): TextStyle =
    MaterialTheme.typography.bodyLarge.copy(fontSize = size, lineHeight = size * 1.3f)

/**
 * A round button, 40 on the surface tone by default (web `size-10` in the home bar), in a 48 touch area.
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

/**
 * navigation.search-recent: "Recentes" over the list while the search is on and empty (web SearchPalette `recentRow`);
 * also under the shell's top search ([ShellHome]).
 * Title: the DM's person ("Você" for your own), else the room's name now, else the one saved. Detail: "sala principal"
 * for main (nothing for a DM), else the thread's saved title, else "Thread".
 */
@Composable
internal fun RecentSection(places: List<RecentPlaces.Place>, me: cx.deco.android.core.chat.Me, onOpen: (RecentPlaces.Place) -> Unit) {
    val you = stringResource(R.string.home_you)
    val main = stringResource(R.string.home_search_main)
    val thread = stringResource(R.string.home_search_thread)
    Column(Modifier.fillMaxWidth().testTag(A11y.Home.SEARCH_RECENT)) {
        SectionHeader(stringResource(R.string.home_search_recent))
        places.forEach { place ->
            val book = me.books.firstOrNull { it.id == place.roomId }
            val dm = book?.isDM == true
            val title = book?.let { roomTitle(it, me, you) }?.takeIf { it.isNotBlank() } ?: place.room.ifBlank { "deco.chat" }
            val detail = when {
                place.thread == MAIN_THREAD -> if (dm) "" else main
                else -> place.title.ifBlank { thread }
            }
            Column(
                Modifier.fillMaxWidth().clickable { onOpen(place) }.padding(horizontal = Spacing.screen, vertical = 8.dp)
                    .testTag(A11y.Home.searchRecent(place.roomId, place.thread)),
            ) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail.isNotEmpty()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
