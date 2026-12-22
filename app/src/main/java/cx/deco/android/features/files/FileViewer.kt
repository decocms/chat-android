package cx.deco.android.features.files

import cx.deco.android.core.ui.IconSize
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cx.deco.android.R
import cx.deco.android.core.ui.FailureLine
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.features.apps.AppShareButton
import cx.deco.android.features.apps.AppFrame
import cx.deco.android.features.apps.AppSource
import cx.deco.android.features.apps.AppsModel
import cx.deco.android.features.apps.rememberRoomAppHost
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * files.viewer: a file full screen, with Fechar, its versions, and ⋮ Baixar /
 * Compartilhar / Abrir em outro app (/ Fixar na lateral). Images swipe to the
 * room's other images, with "2 de 5" and ‹ › (files.zoom). iOS: `FileViewer`
 * (QuickLook); web: `web/features/file-viewer/FileViewer.svelte`.
 *
 * [files] is the room's list (versions and neighbours come from it); the
 * chat's attachments (features/chat) can pass `state.files` too.
 */
@Composable
fun FileViewer(
    room: String,
    file: Attachment,
    files: List<Attachment>,
    onClose: () -> Unit,
    onPin: ((Attachment) -> Unit)? = null,
) {
    val app = if (isChatChannelId(room)) AppsModel.roomAppName(file)?.let { AppSource.Room(it, file.id) } else null
    val host = if (app == null) null else rememberRoomAppHost(app)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        if (host != null) {
            var reload by remember(file.id) { mutableIntStateOf(0) }
            Surface(Modifier.fillMaxSize().statusBarsPadding().testTag(A11y.Files.VIEWER)) {
                AppFrame(
                    host, reload, onReload = { reload++ }, onBack = onClose, modifier = Modifier.fillMaxSize(),
                    share = { if (AppsModel.shareableRoomApp(file)) AppShareButton(room, file.id) },
                )
            }
            return@Dialog
        }
        val isImage = FilesModel.view(file.type, file.name) == FilesModel.View.Image
        val images = remember(files, file) { FilesModel.images(files).let { if (isImage && file !in it) listOf(file) + it else it } }
        var current by remember(file) { mutableStateOf(file) }
        var issue by remember(file) { mutableStateOf<Int?>(null) }
        LaunchedEffect(issue) { if (issue != null) { kotlinx.coroutines.delay(8_000); issue = null } }
        Surface(Modifier.fillMaxSize().testTag(A11y.Files.VIEWER), color = if (isImage) androidx.compose.ui.graphics.Color.Black else MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                val pager = rememberPagerState(initialPage = images.indexOf(file).coerceAtLeast(0)) { if (isImage) images.size else 1 }
                val scope = rememberCoroutineScope()
                LaunchedEffect(pager, images) {
                    if (isImage) snapshotFlow { pager.currentPage }.collect { images.getOrNull(it)?.let { f -> current = f } }
                }
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onClose, modifier = Modifier.testTag(A11y.Files.VIEWER_CLOSE)) {
                            Icon(painterResource(R.drawable.ic_room_close), contentDescription = stringResource(R.string.files_close))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(FilesModel.baseName(current.name), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (isImage && images.size > 1) {
                                Text(
                                    stringResource(R.string.files_position, pager.currentPage + 1, images.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag(A11y.Files.VIEWER_POSITION),
                                )
                            }
                        }
                        if (isImage && images.size > 1) {
                            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0) {
                                Icon(painterResource(R.drawable.ic_files_chevron_left), contentDescription = stringResource(R.string.files_previous))
                            }
                            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = pager.currentPage < images.size - 1) {
                                Icon(painterResource(R.drawable.ic_files_chevron_right), contentDescription = stringResource(R.string.files_next))
                            }
                        }
                        if (!isImage) VersionPicker(FilesModel.versions(files, current.name), current) { current = it }
                        if (AppsModel.shareableRoomApp(current)) AppShareButton(room, current.id)
                        FileMenu(room, current, onPin, onIssue = { issue = it })
                    }
                }
                HorizontalDivider()
                // A ⋮ action that failed (Baixar, Compartilhar, Abrir em outro app): said here, under the bar, until
                // the next one (ds-aviso, linha inline: the viewer covers the room's snackbar).
                issue?.let { FailureLine(stringResource(it), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) }
                if (isImage) {
                    var zoomed by remember { mutableStateOf(false) }
                    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !zoomed, key = { images[it].id }) { page ->
                        FileContent(room, images[page], Modifier.fillMaxSize(), onZoomed = { if (page == pager.currentPage) zoomed = it })
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                        androidx.compose.runtime.key(current.id) { FileContent(room, current, Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
}

/** files.versions: "v2 · 12/11/26 14:05 ▾", the newest first; nothing with one version. */
@Composable
fun VersionPicker(versions: List<Attachment>, current: Attachment, onPick: (Attachment) -> Unit) {
    if (versions.size < 2) return
    var open by remember { mutableStateOf(false) }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    fun label(f: Attachment) = "v${versions.size - versions.indexOf(f)} · ${format.format(Date(f.ts.toLong()))}"
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag(A11y.Files.VERSION_PICKER)) {
            Text("v${versions.size - versions.indexOf(current).coerceAtLeast(0)}", fontWeight = FontWeight.Medium)
            Icon(painterResource(R.drawable.ic_room_chevron_down), contentDescription = stringResource(R.string.files_version), modifier = Modifier.size(IconSize.md))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            versions.forEach { v ->
                DropdownMenuItem(
                    text = { Text(label(v), fontWeight = if (v.id == current.id) FontWeight.Bold else null) },
                    onClick = { open = false; onPick(v) },
                    modifier = Modifier.testTag(A11y.Files.version(v.id)),
                )
            }
        }
    }
}

/**
 * ⋮ of a file: Baixar, Compartilhar, Abrir em outro app, Fixar na lateral. A failure says the action ("Não deu para
 * baixar o arquivo.") through [onIssue] (the viewer, full screen, shows it under its bar), else on the room's snackbar
 * (the menu is gone); never a system Toast (ds-aviso).
 */
@Composable
fun FileMenu(
    room: String,
    file: Attachment,
    onPin: ((Attachment) -> Unit)? = null,
    onExpand: (() -> Unit)? = null,
    onIssue: ((Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val api = LocalAppContainer.current.api
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    val warnings = cx.deco.android.features.chat.LocalWarnings.current
    fun problem(text: Int, error: Throwable? = null) {
        error?.let { cx.deco.android.features.chat.Warnings.log("file", it) }
        if (onIssue != null) onIssue(text)
        else warnings?.show(if (error == null) cx.deco.android.features.chat.Warning.Notice else cx.deco.android.features.chat.Warning.Failed, text)
    }
    val shareTitle = stringResource(R.string.files_share)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(file.type.ifBlank { "application/octet-stream" })) { target ->
        if (target != null) {
            scope.launch {
                runCatching { FileCache.save(context, FileCache.local(context, api, room, file.id, file.name), target) }
                    .onFailure { problem(R.string.files_download_failed, it) }
            }
        }
    }
    fun withLocal(@androidx.annotation.StringRes failed: Int, action: (java.io.File) -> Boolean) = scope.launch {
        runCatching { FileCache.local(context, api, room, file.id, file.name) }
            .onSuccess { if (!action(it)) problem(R.string.files_no_app) }
            .onFailure { problem(failed, it) }
    }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag(A11y.Files.VIEWER_MENU)) {
            Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.files_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onExpand != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.files_expand)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_files_expand), contentDescription = null) },
                    onClick = { open = false; onExpand() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.files_download)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_files_download), contentDescription = null) },
                onClick = { open = false; save.launch(FilesModel.baseName(file.name)) },
            )
            DropdownMenuItem(
                text = { Text(shareTitle) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_files_share), contentDescription = null) },
                onClick = { open = false; withLocal(R.string.files_share_failed) { FileCache.share(context, it, file.type, shareTitle) } },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.files_open_with)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_files_open), contentDescription = null) },
                onClick = { open = false; withLocal(R.string.files_load_failed) { FileCache.view(context, it, file.type) } },
            )
            if (onPin != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.files_pin)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_room_pin), contentDescription = null) },
                    onClick = { open = false; onPin(file) },
                )
            }
        }
    }
}
