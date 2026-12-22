package cx.deco.android.features.pins

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.IconSize
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.features.room.PaneAction
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Optimistic
import cx.deco.android.core.chat.Pin
import cx.deco.android.core.chat.SocketException
import cx.deco.android.core.chat.params
import cx.deco.android.core.ui.EmptyState
import cx.deco.android.features.apps.AppLaunch
import cx.deco.android.features.files.FileViewer
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

/**
 * Fixados (pins.*): what the room pinned, each with its icon. A link opens in
 * the browser, a live site in a frame in the app, a file in the viewer, an
 * app in Apps. "Fixar um link" with an optional name; hold (or ⋮) for
 * Desafixar. iOS: `PinsPane` + `PinRow` + `LiveFrame` in `RoomPanes.swift`.
 */
object PinsPane : RoomPane("pins", R.string.pane_pins, R.drawable.ic_room_pin) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val state by room.session.state.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        val resources = LocalResources.current
        val open = rememberOpenPin(room.roomId, state.files, { state.displayName(it) }, room::openPane, room::notify)
        LaunchedEffect(Unit) { runCatching { room.session.command("files.get", params()) } }

        if (state.pins.isEmpty()) {
            EmptyState(stringResource(R.string.pins_empty), modifier)
        } else {
            LazyColumn(modifier, contentPadding = PaddingValues(vertical = Spacing.md)) {
                uniqueItems(state.pins, key = { it.id }) { pin ->
                    val target = PinTarget.resolve(pin, state.files)
                    PinRow(
                        pin = pin,
                        target = target,
                        name = { state.displayName(it) },
                        onOpen = { open(pin) },
                        onUnpin = { scope.launch { runCatching { room.session.command("pin.del", params { put("id", pin.id) }) }.onFailure { pinIssue(room, resources, it, R.string.fail_unpin) } } },
                    )
                }
            }
        }
    }

    /** "Fixar um link" (pins.add-remove): the link and an optional name. */
    @Composable
    override fun Actions(room: RoomPaneScope) {
        var adding by rememberSaveable { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val resources = LocalResources.current
        PaneAction.Icon(R.drawable.ic_files_add, stringResource(R.string.pins_add), onClick = { adding = true }, modifier = Modifier.testTag(A11y.Files.PIN_LINK))
        if (adding) {
            AddLinkDialog(onDismiss = { adding = false }) { url, title ->
                adding = false
                scope.launch {
                    runCatching {
                        room.session.command("pin.add", params {
                            put("kind", "link")
                            put("ref", url)
                            if (title.isNotBlank()) put("title", title.trim().take(80))
                        })
                    }.onFailure { pinIssue(room, resources, it, R.string.fail_pin) }
                }
            }
        }
    }
}

/**
 * system.unconfirmed for pins (web features/pins/session.ts + PinnedItems.svelte `issueTitle`): not sent (offline) keeps
 * what you typed, no answer (it may have landed) asks to check the pins before trying again, a refusal says "Não deu
 * para <ação>." ([action]: fixar, desafixar) or the room's known reason ([RoomPaneScope.failed]).
 */
internal fun pinIssue(room: RoomPaneScope, resources: android.content.res.Resources, error: Throwable, @androidx.annotation.StringRes action: Int) {
    cx.deco.android.features.chat.Warnings.log("pin", error)
    when {
        error is SocketException.Offline -> room.notify(resources.getString(R.string.pins_offline))
        Optimistic.classify(error) == Optimistic.Outcome.Lost -> room.notify(resources.getString(R.string.pins_unconfirmed))
        else -> room.failed(error, action)
    }
}

/**
 * pins.list: what a tap on a pin does, for Fixados and the threads sidebar. A
 * link opens in the browser, a live https site in [LiveFrame], a file in the
 * viewer, an app in Apps (through [openPane]). Hosts the frame and the viewer.
 */
@Composable
fun rememberOpenPin(
    roomId: String,
    files: List<Attachment>,
    name: (String) -> String,
    openPane: (String) -> Unit,
    notify: (String) -> Unit,
): (Pin) -> Unit {
    var live by remember { mutableStateOf<PinTarget.Live?>(null) }
    var file by remember { mutableStateOf<Attachment?>(null) }
    val context = LocalContext.current
    val unavailable = stringResource(R.string.pins_unavailable)
    live?.let { LiveFrame(it, name = name, onClose = { live = null }) }
    file?.let { f -> FileViewer(roomId, f, files, onClose = { file = null }) }
    return { pin ->
        when (val target = PinTarget.resolve(pin, files)) {
            is PinTarget.Link -> openOutside(context, target.href)
            is PinTarget.Live -> if (target.href.startsWith("https://")) live = target else openOutside(context, target.href)
            is PinTarget.File -> file = target.file ?: Attachment(target.id, target.label)
            is PinTarget.App -> {
                AppLaunch.request(roomId, target.connection, target.tool, target.label, target.args)
                openPane("apps")
            }
            is PinTarget.Unavailable -> notify(unavailable)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinRow(pin: Pin, target: PinTarget, name: (String) -> String, onOpen: () -> Unit, onUnpin: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu = true }, onClick = onOpen)
            .padding(start = Spacing.xl, end = Spacing.xs, top = Spacing.sm, bottom = Spacing.sm).testTag(A11y.Files.pin(pin.id)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(painterResource(icon(target)), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.lg))
        Column(Modifier.weight(1f)) {
            Text(target.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val detail = when (target) {
                is PinTarget.Link -> target.detail
                is PinTarget.Live -> stringResource(R.string.pins_live, target.host)
                is PinTarget.File -> target.file?.name ?: stringResource(R.string.pins_file)
                is PinTarget.App -> stringResource(R.string.pins_app)
                is PinTarget.Unavailable -> stringResource(R.string.pins_unavailable)
            }
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.testTag(A11y.Files.unpin(pin.id))) {
                Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.files_more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val href = (target as? PinTarget.Link)?.href ?: (target as? PinTarget.Live)?.href
                if (href != null) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.pins_open_browser)) }, onClick = { menu = false; openOutside(context, href) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.pins_copy_link)) }, onClick = { menu = false; copy(context, href) })
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pins_unpin), color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onUnpin() },
                )
            }
        }
    }
}

private fun icon(target: PinTarget) = when (target) {
    is PinTarget.Link -> if (target.github) R.drawable.ic_files_code else R.drawable.ic_room_link
    is PinTarget.Live -> R.drawable.ic_files_live
    is PinTarget.File -> R.drawable.ic_room_files
    is PinTarget.App -> R.drawable.ic_room_apps
    is PinTarget.Unavailable -> R.drawable.ic_room_alert_circle
}

@Composable
private fun AddLinkDialog(onDismiss: () -> Unit, onPin: (url: String, title: String) -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    val valid = PinTarget.normalize(url) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pins_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.pins_link_label)) },
                    placeholder = { Text("https://…") },
                    singleLine = true,
                    isError = url.isNotBlank() && !valid,
                    supportingText = if (url.isNotBlank() && !valid) { { Text(stringResource(R.string.pins_http_only)) } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.testTag(A11y.Files.PIN_URL),
                )
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(stringResource(R.string.pins_name_label)) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onPin(url.trim(), title) }, enabled = valid, modifier = Modifier.testTag(A11y.Files.PIN_SAVE)) {
                Text(stringResource(R.string.pins_pin))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.files_cancel)) } },
    )
}

/**
 * pins.live-frame: a live site (an agent's tunnel to someone's dev server)
 * full screen in the app, isolated in its own web view: "Site externo · host",
 * who pinned it, Recarregar, Abrir no navegador, Fechar.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LiveFrame(target: PinTarget.Live, name: (String) -> String, onClose: () -> Unit) {
    val context = LocalContext.current
    var view by remember { mutableStateOf<WebView?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().testTag(A11y.Files.LIVE)) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Spacing.xs, vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose, modifier = Modifier.testTag(A11y.Files.LIVE_CLOSE)) {
                        Icon(painterResource(R.drawable.ic_room_close), contentDescription = stringResource(R.string.files_close))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(target.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val by = target.author.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.pins_live_by, name(it)) }
                        Text(
                            listOfNotNull(stringResource(R.string.pins_external, target.host), by).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { view?.reload() }, modifier = Modifier.testTag(A11y.Files.LIVE_RELOAD)) {
                        Icon(painterResource(R.drawable.ic_files_reload), contentDescription = stringResource(R.string.files_reload))
                    }
                    IconButton(onClick = { openOutside(context, target.href) }) {
                        Icon(painterResource(R.drawable.ic_files_open), contentDescription = stringResource(R.string.pins_open_browser))
                    }
                }
                HorizontalDivider()
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = WebViewClient()
                            loadUrl(target.href)
                            view = this
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}

internal fun openOutside(context: Context, href: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, href.toUri())) }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("link", text))
}
