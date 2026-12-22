package cx.deco.android.features.files


import cx.deco.android.features.chat.Warnings
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import android.app.Application
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import cx.deco.android.core.chat.Pin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.AssistChip
import androidx.compose.material3.AssistChipDefaults
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import cx.deco.android.designsystem.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import cx.deco.android.R
import cx.deco.android.features.room.PaneAction
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.features.apps.AppsModel
import cx.deco.android.features.apps.AppShareButton
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.params
import cx.deco.android.core.ui.ChatImages
import cx.deco.android.core.ui.EmptyState
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

/**
 * Arquivos (files.*): tabs by kind, folders, "n versões" per name, the open
 * thread's files, Enviar arquivo, and the viewer. HTML, Markdown and text are
 * read inside the pane, which sits beside the chat on a tablet or an unfolded
 * foldable (files.side-panel). iOS: `FilesPane` in `RoomPanes.swift`.
 */
object FilesPane : RoomPane("files", R.string.pane_files, R.drawable.ic_room_files) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val model = filesModel(room)
        val state by room.session.state.collectAsStateWithLifecycle()
        val thread by room.session.thread.collectAsStateWithLifecycle()
        val ui by model.ui.collectAsStateWithLifecycle()
        val message by model.message.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.fetch() }
        // A file card in the chat asked to read this file here (files.side-panel).
        val asked by beside.collectAsStateWithLifecycle()
        LaunchedEffect(asked) {
            val (roomId, file) = asked ?: return@LaunchedEffect
            if (roomId != room.roomId) return@LaunchedEffect
            beside.compareAndSet(asked, null)
            model.read(file)
        }
        LaunchedEffect(message) { message?.let { room.notify(it); model.clearMessage() } }

        val pin: ((Attachment) -> Unit)? = if (isChatChannelId(room.roomId)) null else { file -> model.pin(file) }
        val reading = ui.reading
        if (reading != null) {
            BackHandler { model.read(null) }
            FileReader(room.roomId, reading, state.files, onBack = { model.read(null) }, onExpand = { model.view(reading) }, onPin = pin, modifier = modifier)
        } else {
            FilesList(room.roomId, state.files, state.epic(thread)?.files.orEmpty(), state.pins, ui, model, { state.displayName(it) }, modifier)
        }
        ui.viewing?.let { file ->
            FileViewer(room.roomId, file, state.files, onClose = { model.view(null) }, onPin = pin)
        }
    }

    private val beside = MutableStateFlow<Pair<String, Attachment>?>(null)

    /** Reads [file] in this pane when it opens (the chat's file card: files.side-panel); then open the pane. */
    fun openBeside(roomId: String, file: Attachment) {
        beside.value = roomId to file
    }

    /** Enviar arquivo (files.upload): the system picker, several at once. */
    @Composable
    override fun Actions(room: RoomPaneScope) {
        if (isChatChannelId(room.roomId)) return
        val model = filesModel(room)
        val ui by model.ui.collectAsStateWithLifecycle()
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> model.upload(uris) }
        PaneAction.Icon(
            R.drawable.ic_files_upload,
            stringResource(R.string.files_upload),
            onClick = { pick.launch(arrayOf("*/*")) },
            enabled = ui.uploading == 0,
            modifier = Modifier.testTag(A11y.Files.UPLOAD),
        )
    }

    @Composable
    private fun filesModel(room: RoomPaneScope): FilesPaneModel {
        val app = LocalContext.current.applicationContext as Application
        return viewModel(key = "files/${room.roomId}") { FilesPaneModel(app, room.roomId, room.session, room.api) }
    }
}

/** The pane's own state: tab, folder, what's open, uploads. */
class FilesPaneModel(
    private val app: Application,
    private val roomId: String,
    private val session: RoomSession,
    private val api: ChatApi,
) : ViewModel() {
    data class Ui(
        val tab: String = "all",
        val dir: String = "",
        /** Read inside the pane (HTML, Markdown, text). */
        val reading: Attachment? = null,
        /** Full screen. */
        val viewing: Attachment? = null,
        /** Files still going up. */
        val uploading: Int = 0,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun clearMessage() { _message.value = null }

    /** The room's whole list (the snapshot may hold only the newest page). */
    fun fetch() = viewModelScope.launch { runCatching { session.command("files.get", params()) } }

    fun tab(id: String) = _ui.update { it.copy(tab = id, dir = "") }
    fun folder(dir: String) = _ui.update { it.copy(dir = dir) }
    fun up() = _ui.update { it.copy(dir = it.dir.substringBeforeLast('/', "")) }
    fun read(file: Attachment?) = _ui.update { it.copy(reading = file) }
    fun view(file: Attachment?) = _ui.update { it.copy(viewing = file) }

    /** A file row: text-like files read in the pane, the rest full screen. */
    fun open(file: Attachment) =
        if (FilesModel.readsBeside(file) && !(isChatChannelId(roomId) && AppsModel.roomAppName(file) != null)) read(file) else view(file)

    /** "Fixar na lateral" (pins.add-remove): the file in Fixados. */
    fun pin(file: Attachment) = viewModelScope.launch {
        runCatching {
            session.command("pin.add", params { put("kind", "file"); put("ref", file.id); put("title", FilesModel.baseName(file.name).take(80)) })
        }.onSuccess { _message.value = app.getString(R.string.files_pinned) }
            .onFailure { Warnings.log("pin", it); _message.value = app.getString(Warnings.text(it, R.string.fail_pin)) }
    }

    /** "Desafixar": the file leaves Fixados. */
    fun unpin(pin: Pin) = viewModelScope.launch {
        runCatching { session.command("pin.del", params { put("id", pin.id) }) }.onFailure { Warnings.log("pin", it); _message.value = app.getString(Warnings.text(it, R.string.fail_unpin)) }
    }

    fun upload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _ui.update { it.copy(uploading = it.uploading + uris.size) }
        viewModelScope.launch {
            for (uri in uris) {
                try {
                    val picked = RoomUploads.read(app, uri)
                    RoomUploads.upload(api, roomId, picked)
                } catch (e: RoomUploads.Rejected.Type) {
                    _message.value = app.getString(R.string.files_type_refused, e.name)
                } catch (e: RoomUploads.Rejected.Size) {
                    _message.value = app.getString(R.string.files_too_big, e.name, e.limit / (1024 * 1024))
                } catch (e: ApiException) {
                    Warnings.log("upload", e)
                    _message.value = app.getString(Warnings.text(e, R.string.fail_upload))
                } catch (e: java.io.IOException) {
                    // The answer never came: it may be there. Look before sending again.
                    _message.value = app.getString(R.string.files_unconfirmed)
                } finally {
                    _ui.update { it.copy(uploading = it.uploading - 1) }
                }
            }
        }
    }
}

@Composable
private fun FilesList(
    room: String,
    files: List<Attachment>,
    threadFiles: List<cx.deco.android.core.chat.ThreadFile>,
    pins: List<Pin>,
    ui: FilesPaneModel.Ui,
    model: FilesPaneModel,
    name: (String) -> String,
    modifier: Modifier,
) {
    // No file in the room yet: the shared empty state in the middle of the pane (the tabs would only say "Todos").
    if (files.isEmpty() && threadFiles.isEmpty() && ui.uploading == 0) {
        EmptyState(stringResource(R.string.files_empty), modifier)
        return
    }
    val listing = remember(files, ui.tab, ui.dir) { FilesModel.listing(files, ui.tab, ui.dir) }
    if (listing.dir.isNotEmpty()) BackHandler { model.up() }
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = Spacing.xxxl)) {
        if (ui.uploading > 0) item(key = "uploading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        item(key = "tabs") {
            LazyRow(contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                items(FilesModel.kinds.filter { it == "all" || (listing.counts[it] ?: 0) > 0 }) { kind ->
                    FilterChip(
                        selected = listing.kind == kind,
                        onClick = { model.tab(kind) },
                        label = { Text(stringResource(tabLabel(kind))) },
                        modifier = Modifier.testTag(A11y.Files.tab(kind)),
                    )
                }
            }
        }
        // files.thread-files: the open thread's files, one per name.
        if (threadFiles.isNotEmpty() && listing.dir.isEmpty()) {
            item(key = "thread") {
                Column(Modifier.testTag(A11y.Files.THREAD_FILES)) {
                    SectionTitle(stringResource(R.string.files_in_thread))
                    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        uniqueItems(threadFiles, key = { it.id }) { tf ->
                            AssistChip(
                                onClick = {
                                    model.open(files.firstOrNull { it.id == tf.id } ?: Attachment(tf.id, tf.name, tf.type))
                                },
                                label = { Text(if (tf.n > 1) "${FilesModel.baseName(tf.name)} · ${tf.n}×" else FilesModel.baseName(tf.name), maxLines = 1) },
                                leadingIcon = { Icon(painterResource(kindIcon(FilesModel.kind(tf.type, tf.name))), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                                modifier = Modifier.testTag(A11y.Files.threadFile(tf.id)),
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = Spacing.md))
                }
            }
        }
        if (listing.dir.isNotEmpty()) {
            item(key = "up") {
                TextButton(onClick = { model.up() }, modifier = Modifier.padding(horizontal = Spacing.xs).testTag(A11y.Files.UP)) {
                    Icon(painterResource(R.drawable.ic_files_chevron_left), contentDescription = null, modifier = Modifier.size(IconSize.md))
                    Text(stringResource(if (listing.dir.contains('/')) R.string.files_back else R.string.files_all_folders))
                }
                Text(listing.dir, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs))
            }
        }
        uniqueItems(listing.folders, key = { "dir:${it.first}" }) { (folder, count) ->
            Row(
                Modifier.fillMaxWidth().clickable { model.folder(if (listing.dir.isEmpty()) folder else "${listing.dir}/$folder") }
                    .padding(horizontal = Spacing.screen, vertical = Spacing.lg).testTag(A11y.Files.folder(folder)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(painterResource(R.drawable.ic_files_folder), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(folder, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.files_count, count, count), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (listing.rows.isEmpty() && listing.folders.isEmpty()) {
            item(key = "empty") { EmptyState(stringResource(R.string.files_empty), Modifier.padding(top = Spacing.huge)) }
        }
        uniqueItems(listing.rows, key = { it.file.id }) { row ->
            val pin = FilesModel.pinOf(pins, row.file.id)
            FileRow(room, row, name, pinned = pin != null, onOpen = model::open, onPin = { if (pin != null) model.unpin(pin) else model.pin(row.file) })
        }
    }
}

@Composable
internal fun FileRow(
    room: String,
    row: FilesModel.Row,
    name: (String) -> String,
    pinned: Boolean,
    onOpen: (Attachment) -> Unit,
    onPin: () -> Unit,
    /** Debug gallery: the long-press menu already open. */
    menuFirst: Boolean = false,
) {
    val file = row.file
    val origin = LocalChatOrigin.current
    // pins.add-remove from the list, as the web's pin on each tile: a long press opens "Fixar na lateral" / "Desafixar".
    var menu by remember { mutableStateOf(menuFirst) }
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = { onOpen(file) }, onLongClick = { menu = true }).padding(horizontal = Spacing.screen, vertical = 10.dp).testTag(A11y.Files.file(file.id)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        val kind = FilesModel.kind(file)
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            if (kind == "img" && origin != null) {
                AsyncImage(ChatImages.file(origin, room, file.id), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(painterResource(kindIcon(kind)), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(IconSize.lg))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(FilesModel.baseName(file.name), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                listOf(name(file.author), FilesModel.size(file.size), if (file.ts > 0) RelativeTime.listTime(file.ts) else "").filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            if (pinned) {
                Icon(
                    painterResource(R.drawable.ic_room_pin),
                    contentDescription = stringResource(R.string.files_is_pinned),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(IconSize.sm).testTag(A11y.Files.pinned(file.id)),
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (pinned) R.string.pins_unpin else R.string.files_pin)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_room_pin), contentDescription = null, modifier = Modifier.size(IconSize.md)) },
                    onClick = { menu = false; onPin() },
                    modifier = Modifier.testTag(A11y.Files.pinFile(file.id)),
                )
            }
        }
        if (row.versions.size > 1) {
            var open by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { open = true }, modifier = Modifier.testTag(A11y.Files.versions(file.name))) {
                    Text(pluralStringResource(R.plurals.files_versions, row.versions.size, row.versions.size), style = MaterialTheme.typography.labelMedium)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    val format = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
                    row.versions.forEachIndexed { i, v ->
                        DropdownMenuItem(
                            text = { Text("v${row.versions.size - i} · ${format.format(java.util.Date(v.ts.toLong()))}") },
                            onClick = { open = false; onOpen(v) },
                            modifier = Modifier.testTag(A11y.Files.version(v.id)),
                        )
                    }
                }
            }
        }
    }
}

/** files.side-panel: a text-like file read in the pane, with ← back, its versions and ⋮. */
@Composable
private fun FileReader(
    room: String,
    file: Attachment,
    files: List<Attachment>,
    onBack: () -> Unit,
    onExpand: () -> Unit,
    onPin: ((Attachment) -> Unit)?,
    modifier: Modifier,
) {
    var current by remember(file) { mutableStateOf(file) }
    Column(modifier.testTag(A11y.Files.TEXT)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag(A11y.Files.UP)) {
                Icon(painterResource(R.drawable.ic_files_chevron_left), contentDescription = stringResource(R.string.files_back))
            }
            Text(FilesModel.baseName(current.name), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            VersionPicker(FilesModel.versions(files, current.name), current) { current = it }
            if (AppsModel.shareableRoomApp(current)) AppShareButton(room, current.id)
            FileMenu(room, current, onPin, onExpand = onExpand)
        }
        HorizontalDivider()
        androidx.compose.runtime.key(current.id) { FileContent(room, current, Modifier.weight(1f).fillMaxWidth()) }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.xs, bottom = Spacing.sm),
    )
}

private fun tabLabel(kind: String) = when (kind) {
    "img" -> R.string.files_tab_img
    "md" -> R.string.files_tab_md
    "txt" -> R.string.files_tab_txt
    "html" -> R.string.files_tab_html
    "pdf" -> R.string.files_tab_pdf
    "audio" -> R.string.files_tab_audio
    "other" -> R.string.files_tab_other
    else -> R.string.files_tab_all
}

internal fun kindIcon(kind: String) = when (kind) {
    "img" -> R.drawable.ic_files_image
    "pdf" -> R.drawable.ic_files_pdf
    "audio" -> R.drawable.ic_files_audio
    "html" -> R.drawable.ic_files_code
    else -> R.drawable.ic_files_doc
}
