package cx.deco.android.features.apps

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.IconSize
import android.annotation.SuppressLint
import android.app.Application
import androidx.core.net.toUri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import cx.deco.android.designsystem.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedTextField
import cx.deco.android.designsystem.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import cx.deco.android.designsystem.decoDark
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.ui.EmptyState
import cx.deco.android.features.room.PaneAction
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Connection
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.params
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Apps (apps.*): "Esta sala" (room apps, `apps/<name>.html`) and the room's
 * MCP connections with their apps and tools; Conectar app, Entrar / Sair,
 * Remover conexão. An app opens in the pane (← back to the list).
 * iOS: `AppsPane` in `App/Features/Room/AppsPane.swift`.
 */
object AppsPane : RoomPane("apps", R.string.pane_apps, R.drawable.ic_room_apps) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val model = appsModel(room)
        val state by room.session.state.collectAsStateWithLifecycle()
        val ui by model.ui.collectAsStateWithLifecycle()
        val launch by AppLaunch.pending.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.fetchFiles() }
        // The socket says `conns` when the room's connections change.
        LaunchedEffect(state.connectionsVersion) { if (!isChatChannelId(room.roomId)) model.load() }
        LaunchedEffect(ui.message) { ui.message?.let { room.notify(it); model.clearMessage() } }
        // A pinned app (Fixados) asked to open.
        LaunchedEffect(launch, state.files, ui.connections) {
            val request = launch?.takeIf { it.roomId == room.roomId } ?: return@LaunchedEffect
            val source = AppsModel.source(request, state.files, ui.connections) ?: return@LaunchedEffect
            AppLaunch.consume(request)
            model.open(source)
        }

        val open = ui.open
        if (open != null) {
            BackHandler { model.open(null) }
            val dark = decoDark()
            val context = LocalContext.current
            val host = remember(open) { model.host(open, room, dark, context) }
            var reload by rememberSaveable(open.key) { mutableIntStateOf(0) }
            val shareId = (open as? AppSource.Room)?.fileId?.takeIf { id ->
                state.files.any { it.id == id && AppsModel.shareableRoomApp(it) }
            }
            AppFrame(
                host, reload, onReload = { reload++ }, onBack = { model.open(null) }, modifier = modifier,
                share = { if (shareId != null) AppShareButton(room.roomId, shareId) },
            )
            return
        }
        AppsList(room.roomId, AppsModel.roomApps(state.files), ui, model, modifier)
        if (ui.removing != null) {
            val c = ui.removing!!
            AlertDialog(
                onDismissRequest = { model.confirmRemove(null) },
                title = { Text(stringResource(R.string.apps_remove_title)) },
                text = { Text(stringResource(R.string.apps_remove_text, c.title)) },
                confirmButton = {
                    TextButton(onClick = { model.remove(c) }, modifier = Modifier.testTag(A11y.Apps.CONFIRM_REMOVE)) {
                        Text(stringResource(R.string.apps_remove), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton(onClick = { model.confirmRemove(null) }) { Text(stringResource(R.string.files_cancel)) } },
            )
        }
        ui.signin?.let { s -> SigninWeb(s, onFinish = { model.finishSignin(it) }, onCancel = { model.cancelSignin() }) }
        if (ui.connecting) ConnectDialog(model)
    }

    /** "Conectar app" (apps.connect). */
    @Composable
    override fun Actions(room: RoomPaneScope) {
        if (isChatChannelId(room.roomId)) return
        val model = appsModel(room)
        PaneAction.Icon(R.drawable.ic_files_add, stringResource(R.string.apps_connect), onClick = { model.showConnect(true) }, modifier = Modifier.testTag(A11y.Apps.CONNECT))
    }

    @Composable
    private fun appsModel(room: RoomPaneScope): AppsPaneModel {
        val app = LocalContext.current.applicationContext as Application
        return viewModel(key = "apps/${room.roomId}") { AppsPaneModel(app, room.roomId, room.session, room.api) }
    }
}

/** Pure parts of Apps (tested). */
object AppsModel {
    private val roomApp = Regex("^apps/([\\w.-]+)\\.html$", RegexOption.IGNORE_CASE)

    private val shareablePath = Regex("apps/[\\w.-]{1,60}\\.html")

    /** Match the share route's file scope; older noncanonical app names still open normally. */
    fun shareableRoomApp(file: Attachment): Boolean = file.type == "text/html" && shareablePath.matches(file.name)

    fun roomAppName(file: Attachment): String? =
        if (file.type == "text/html") roomApp.matchEntire(file.name)?.groupValues?.get(1) else null

    /** The newest file per app name (web apps/model.ts roomApps). */
    fun roomApps(files: List<Attachment>): List<Pair<String, Attachment>> {
        val seen = mutableSetOf<String>()
        return files.sortedByDescending { it.ts }
            .mapNotNull { file -> roomAppName(file)?.takeIf(seen::add)?.let { it to file } }
    }

    /** What a pinned app (`room/<tool>` or `<connection>/<tool>`) opens, once the room's lists are here. */
    fun source(request: AppLaunch.Request, files: List<Attachment>, connections: List<Connection>): AppSource? =
        if (request.connection == "room") {
            roomApps(files).firstOrNull { it.first == request.tool }?.let { AppSource.Room(it.first, it.second.id) }
        } else {
            connections.firstOrNull { it.id == request.connection }?.let { c ->
                val app = c.apps.firstOrNull { it.tool == request.tool }
                AppSource.Connection(c.id, request.tool, app?.title ?: request.label, request.args)
            }
        }
}

/** A pinned app asked to open in Apps (Fixados → Apps). */
object AppLaunch {
    data class Request(val roomId: String, val connection: String, val tool: String, val label: String, val args: Map<String, String> = emptyMap())

    private val _pending = MutableStateFlow<Request?>(null)
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    fun request(roomId: String, connection: String, tool: String, label: String, args: Map<String, String> = emptyMap()) {
        _pending.value = Request(roomId, connection, tool, label, args)
    }

    fun consume(request: Request) {
        _pending.compareAndSet(request, null)
    }
}

class AppsPaneModel(
    private val app: Application,
    private val roomId: String,
    private val session: RoomSession,
    private val api: ChatApi,
) : ViewModel() {
    /** A connection's sign-in in progress: [url] is its server's page. */
    data class Signin(val connection: Connection, val url: String, val origin: String)

    data class Ui(
        val connections: List<Connection> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        val open: AppSource? = null,
        val connecting: Boolean = false,
        val busy: Boolean = false,
        val connectError: String? = null,
        val removing: Connection? = null,
        val signin: Signin? = null,
        val message: String? = null,
    )

    private val _ui = MutableStateFlow(Ui(loading = !isChatChannelId(roomId)))
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    fun clearMessage() = _ui.update { it.copy(message = null) }

    /** The raw reason of a failure, for the log only: the screen says "Não deu para <ação>." (warnings pass 2). */
    private fun fail(what: String, error: Throwable) = cx.deco.android.features.chat.Warnings.log(what, error)

    fun fetchFiles() = viewModelScope.launch { runCatching { session.command("files.get", params()) } }

    fun load() = viewModelScope.launch {
        runCatching { api.connections(roomId) }
            .onSuccess { list -> _ui.update { it.copy(connections = list, loading = false, error = null) } }
            .onFailure { e -> fail("apps", e); _ui.update { it.copy(loading = false, error = app.getString(R.string.apps_load_failed)) } }
    }

    fun open(source: AppSource?) = _ui.update { it.copy(open = source) }

    fun showConnect(on: Boolean) = _ui.update { it.copy(connecting = on, connectError = null) }

    fun connect(url: String, scope: String, title: String) = viewModelScope.launch {
        _ui.update { it.copy(busy = true, connectError = null) }
        runCatching { api.connect(roomId, url.trim(), scope, title) }
            .onSuccess { (connection, needsSignIn) ->
                _ui.update { it.copy(busy = false, connecting = false) }
                load()
                if (needsSignIn && connection != null) signIn(connection)
            }
            .onFailure { e -> fail("connect", e); _ui.update { it.copy(busy = false, connectError = app.getString(R.string.apps_connect_failed)) } }
    }

    fun confirmRemove(connection: Connection?) = _ui.update { it.copy(removing = connection) }

    fun remove(connection: Connection) = viewModelScope.launch {
        _ui.update { it.copy(removing = null) }
        runCatching { api.removeConnection(roomId, connection.id) }
            .onSuccess { _ui.update { u -> u.copy(connections = u.connections.filter { it.id != connection.id }) } }
            .onFailure { e -> fail("remove", e); _ui.update { it.copy(message = app.getString(R.string.apps_remove_failed)) } }
    }

    /** "Sair": only your account leaves that server. */
    fun signOut(connection: Connection) = viewModelScope.launch {
        runCatching { api.signOutConnection(roomId, connection.id) }.onFailure { e -> fail("sign out", e); _ui.update { it.copy(message = app.getString(R.string.apps_signout_failed)) } }
        load()
    }

    /** apps.signin: asks the room where to sign in (with the Bearer), then shows that page. */
    fun signIn(connection: Connection) = viewModelScope.launch {
        runCatching { api.connectionSignin(roomId, connection.id) }
            .onSuccess { url -> _ui.update { it.copy(signin = Signin(connection, url, api.origin.toString())) } }
            .onFailure { e -> fail("sign in", e); _ui.update { it.copy(message = app.getString(R.string.apps_signin_failed)) } }
    }

    /** The server came back to our callback: finish it as you, then read the list again. */
    fun finishSignin(callback: String) = viewModelScope.launch {
        _ui.update { it.copy(signin = null) }
        val ok = runCatching { api.finishConnectionSignin(callback) }.getOrDefault(false)
        if (!ok) _ui.update { it.copy(message = app.getString(R.string.apps_signin_failed)) }
        load()
    }

    fun cancelSignin() {
        _ui.update { it.copy(signin = null) }
        load()
    }

    fun host(source: AppSource, room: RoomPaneScope, dark: Boolean, context: android.content.Context): AppHost {
        val drafted = app.getString(R.string.chat_app_drafted)
        val env = RoomAppEnv(session, api, context, dark, drafted = { room.notify(drafted) })
        return AppHost(source, env, viewModelScope, RoomAppEnv.labels(app))
    }
}

@Composable
private fun AppsList(roomId: String, roomApps: List<Pair<String, Attachment>>, ui: AppsPaneModel.Ui, model: AppsPaneModel, modifier: Modifier) {
    // No room app and no connection: the shared empty state in the middle of the pane (as Fixados, Decisões).
    if (!ui.loading && ui.error == null && roomApps.isEmpty() && ui.connections.isEmpty()) {
        EmptyState(stringResource(R.string.apps_empty_hint), modifier, title = stringResource(R.string.apps_room_empty), tag = A11y.Apps.EMPTY)
        return
    }
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = Spacing.xxxl)) {
        if (ui.loading) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        item(key = "room") { Section(stringResource(R.string.apps_this_room)) }
        if (roomApps.isEmpty()) {
            item(key = "room-empty") { Muted(stringResource(R.string.apps_room_empty)) }
        }
        uniqueItems(roomApps, key = { "room:${it.first}" }) { (name, file) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLine(name, null, A11y.Apps.room(name), Modifier.weight(1f)) { model.open(AppSource.Room(name, file.id)) }
                if (AppsModel.shareableRoomApp(file)) AppShareButton(roomId, file.id)
            }
        }
        ui.error?.let { item(key = "error") { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(Spacing.xl)) } }
        uniqueItems(ui.connections, key = { "c:${it.id}" }) { c -> ConnectionCard(c, model) }
    }
}

@Composable
private fun ConnectionCard(c: Connection, model: AppsPaneModel) {
    var tools by rememberSaveable(c.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(Modifier.padding(top = Spacing.md))
        Section("${c.title} · ${stringResource(if (c.scope == "room") R.string.apps_scope_room_short else R.string.apps_scope_me_short)}")
        if (!c.signedIn) {
            OutlinedButton(onClick = { model.signIn(c) }, modifier = Modifier.padding(horizontal = Spacing.screen).testTag(A11y.Apps.signin(c.id))) {
                Text(stringResource(R.string.apps_signin, c.host))
            }
        } else {
            Row(Modifier.padding(start = Spacing.xl, end = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.apps_signed_in, c.host),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { model.signOut(c) }, modifier = Modifier.testTag(A11y.Apps.signout(c.id))) { Text(stringResource(R.string.apps_signout)) }
            }
        }
        c.apps.forEach { a -> AppLine(a.title ?: a.tool, a.description, A11y.Apps.app(c.id, a.tool)) { model.open(AppSource.Connection(c.id, a.tool, a.title ?: a.tool)) } }
        TextButton(onClick = { tools = !tools }, modifier = Modifier.padding(horizontal = Spacing.md).testTag(A11y.Apps.tools(c.id))) {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.apps_tools, c.tools.size, c.tools.size))
            Icon(painterResource(R.drawable.ic_room_chevron_down), contentDescription = null, modifier = Modifier.size(IconSize.md))
        }
        if (tools) {
            c.tools.forEach { t ->
                Column(Modifier.padding(horizontal = Spacing.xxxl, vertical = Spacing.xs)) {
                    Text(t.name, fontFamily = cx.deco.android.designsystem.DecoFonts.mono, style = MaterialTheme.typography.labelMedium)
                    t.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (c.mine) {
            TextButton(onClick = { model.confirmRemove(c) }, modifier = Modifier.padding(horizontal = Spacing.md).testTag(A11y.Apps.remove(c.id))) {
                Text(stringResource(R.string.apps_remove), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun AppLine(title: String, description: String?, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Spacing.screen, vertical = 10.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(painterResource(R.drawable.ic_room_apps), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg, bottom = Spacing.xs))
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm))
}

/** apps.connect: the MCP server's URL, a name, and Quem pode usar. */
@Composable
private fun ConnectDialog(model: AppsPaneModel) {
    val ui by model.ui.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var scope by rememberSaveable { mutableStateOf("me") }
    val valid = AppHost.safeLink(url.trim())
    AlertDialog(
        onDismissRequest = { model.showConnect(false) },
        title = { Text(stringResource(R.string.apps_connect)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, singleLine = true,
                    label = { Text(stringResource(R.string.apps_server_url)) },
                    placeholder = { Text("https://servidor.com/mcp") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.testTag(A11y.Apps.URL),
                )
                OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true, label = { Text(stringResource(R.string.pins_name_label)) })
                Text(stringResource(R.string.apps_who), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = Spacing.xs))
                listOf("me" to R.string.apps_scope_me, "room" to R.string.apps_scope_room).forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = scope == value, onClick = { scope = value }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = scope == value, onClick = null)
                        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = Spacing.md))
                    }
                }
                ui.connectError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { model.connect(url, scope, title) }, enabled = valid && !ui.busy, modifier = Modifier.testTag(A11y.Apps.CONNECT_SAVE)) {
                Text(stringResource(R.string.apps_connect_save))
            }
        },
        dismissButton = { TextButton(onClick = { model.showConnect(false) }) { Text(stringResource(R.string.files_cancel)) } },
    )
}

/**
 * apps.signin: the connection's server's own sign-in, in a web view. When it
 * sends the browser back to our `/api/mcp-oauth/callback`, that address is
 * not loaded here (this web view has no deco.chat session): the app finishes
 * it with your token instead ([AppsPaneModel.finishSignin]).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SigninWeb(signin: AppsPaneModel.Signin, onFinish: (String) -> Unit, onCancel: () -> Unit) {
    val origin = signin.origin.toUri()
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCancel) {
                        Icon(painterResource(R.drawable.ic_room_close), contentDescription = stringResource(R.string.files_close))
                    }
                    Text(stringResource(R.string.apps_signin, signin.connection.host), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider()
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag(A11y.Apps.SIGNIN_WEB),
                    factory = { ctx ->
                        CookieManager.getInstance().setAcceptCookie(true)
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val url = request.url
                                    if (url.host == origin.host && url.scheme == origin.scheme && url.path == "/api/mcp-oauth/callback") {
                                        onFinish(url.toString())
                                        return true
                                    }
                                    return false
                                }
                            }
                            loadUrl(signin.url)
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}
