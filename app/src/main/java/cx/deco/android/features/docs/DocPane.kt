package cx.deco.android.features.docs

import cx.deco.android.features.onboarding.tourTarget
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import cx.deco.android.core.ui.ControlSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.features.room.PaneAction
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.DocVersion
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.EmptyState
import cx.deco.android.core.ui.LoadingState
import cx.deco.android.features.room.PaneSlot
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope

/**
 * The room's or the open thread's doc (documents.*): rendered, editable,
 * with its versions, full screen, mermaid diagrams, room apps, cards and the
 * thread's live task list. iOS: `DocPane`, `DocContent`, `DocVersionsSheet`.
 */
object DocPane : RoomPane("doc", R.string.pane_doc, R.drawable.ic_room_doc, PaneSlot.Bar) {
    /** dms.conversation: a DM has no doc (web RoomHeader: no Doc nor Pessoas in a DM). */
    override fun available(state: RoomState, isDm: Boolean) = !isDm

    /** documents.task-progress: "Doc 2/4" in a thread with tasks. */
    override fun badge(state: RoomState, thread: String): String? =
        state.epic(thread)?.takeIf { it.tasks.isNotEmpty() }?.let { "${it.tasksDone}/${it.tasks.size}" }

    internal val docRequests = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, Boolean>?>(null)

    /**
     * Opens on [roomId]'s own doc ([roomDoc]) or on the thread's (a `#doc` / `#doc:<thread>` link, RoomLinks): taken
     * by the pane when it draws, so the caller opens the pane after (`RoomActions.openPane(DocPane.id)`).
     */
    fun show(roomId: String, roomDoc: Boolean) {
        docRequests.value = roomId to roomDoc
    }

    @Composable
    private fun model(room: RoomPaneScope): DocsModel = viewModel(key = "docs/${room.roomId}") { DocsModel(room.session, room.api, room.roomId) }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        // onboarding.tour: the room's doc is the tour's "doc" stop.
        @Suppress("NAME_SHADOWING") val modifier = modifier.tourTarget("doc")
        val model = model(room)
        val state by room.session.state.collectAsStateWithLifecycle()
        val thread by room.session.thread.collectAsStateWithLifecycle()
        val connected by room.session.connected.collectAsStateWithLifecycle()
        val ui by model.ui.collectAsStateWithLifecycle()
        // A `#doc` / `#doc:<thread>` link in the chat asked for the room's doc or the thread's (RoomLinks, thread 84ea1892).
        val asked by docRequests.collectAsStateWithLifecycle()
        LaunchedEffect(asked) {
            val (roomId, roomDoc) = asked ?: return@LaunchedEffect
            if (roomId != room.roomId) return@LaunchedEffect
            docRequests.compareAndSet(asked, null)
            model.chooseRoomDoc(roomDoc)
        }
        val key = DocRules.docKey(thread, ui.roomDoc)
        // Read on open, and again after a reconnect (the room's `doc` events say when it goes stale).
        LaunchedEffect(key, connected) {
            model.showing(key)
            if (connected) {
                model.fetch(key) {}
                // The header's "Ao vivo" / "vN" pill shows once the doc has versions (web: the picker asks on open).
                model.fetchVersions(key) {}
            }
        }

        if (ui.editing && ui.live) {
            // documents.edit: the shared editor; others editing now show with their cursors.
            Column(modifier) {
                Text(
                    stringResource(
                        when {
                            ui.liveStatus == LiveStatus.Connected && ui.synced -> R.string.doc_live_on
                            ui.liveStatus == LiveStatus.Disconnected -> R.string.doc_live_off
                            else -> R.string.doc_live_connecting
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs).testTag(A11y.Doc.LIVE_STATUS),
                )
                LiveDocEditor(
                    roomId = room.roomId,
                    key = key,
                    me = state.me.orEmpty(),
                    name = state.displayName(state.me.orEmpty()),
                    label = stringResource(R.string.doc_editor_hint),
                    onText = model::liveText,
                    onStatus = model::liveStatus,
                    onSynced = model::liveSynced,
                    onDenied = model::liveDenied,
                    modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.lg),
                )
            }
            return
        }
        if (ui.editing) {
            OutlinedTextField(
                value = ui.draft,
                onValueChange = model::setDraft,
                placeholder = { Text(stringResource(R.string.doc_editor_hint)) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = cx.deco.android.designsystem.DecoFonts.mono),
                modifier = modifier.padding(Spacing.md).testTag(A11y.Doc.EDITOR),
            )
            return
        }

        val doc = state.docs[key]
        val roomDocLabel = key == "" && thread != MAIN_THREAD
        // Nothing to read, nothing open beside it: the shared empty state, in the middle of the pane (as Tarefas,
        // Fixados, Decisões), not a line at the top of a scroll.
        val empty = doc != null && doc.isBlank() && state.epic(key) == null && ui.unsaved == null && ui.opened == null && !roomDocLabel
        if (empty) {
            EmptyState(stringResource(R.string.doc_empty), modifier, tag = A11y.Doc.EMPTY)
        } else Column(modifier.verticalScroll(rememberScrollState()).padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            if (roomDocLabel) {
                Text(stringResource(R.string.doc_room), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ui.unsaved?.let { text -> Unsaved(text, onUse = { model.useUnsaved(key, room::notify) }, onDiscard = model::discardUnsaved) }
            ui.opened?.let { opened ->
                val restored = stringResource(R.string.doc_restored)
                OldVersion(opened, key, state, onRestore = { text ->
                    model.restore(key, text, room::notify)
                    room.notify(restored)
                }, onChat = { thread, msg -> room.openThread(thread, msg) }, onClose = model::closeVersion) { text ->
                    DocRich(state, room) { DocMarkdownText(text) }
                }
                Text(stringResource(R.string.doc_current_live), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                doc == null -> LoadingState(Modifier.fillMaxWidth().padding(top = Spacing.huge))
                doc.isBlank() && state.epic(key) == null -> EmptyState(stringResource(R.string.doc_empty), Modifier.fillMaxWidth().testTag(A11y.Doc.EMPTY))
                // documents.click-edit: a tap on the text opens the editor (the ⋮ menu's Editar).
                else -> DocBody(doc, key, state, room, model, onTapText = { model.edit(doc) })
            }
        }

        if (ui.versions) {
            DecoSheet(onDismiss = model::hideVersions) {
                VersionsList(state.docVersions[key], state, ui.opened, onCurrent = { model.closeVersion(); close() }, onOpen = { model.open(it.id, key, room::notify) })
            }
        }

        if (ui.full) {
            Dialog(onDismissRequest = { model.setFull(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                            Text(state.epic(key)?.title ?: state.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = Spacing.md))
                            TextButton(onClick = { model.setFull(false) }, modifier = Modifier.testTag(A11y.Doc.EXIT_FULL)) {
                                Text(stringResource(R.string.doc_exit_full))
                            }
                        }
                        HorizontalDivider()
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xxl)) {
                            DocBody(state.docs[key].orEmpty(), key, state, room, model)
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun Actions(room: RoomPaneScope) {
        val model = model(room)
        val ui by model.ui.collectAsStateWithLifecycle()
        val state by room.session.state.collectAsStateWithLifecycle()
        val thread by room.session.thread.collectAsStateWithLifecycle()
        val key = DocRules.docKey(thread, ui.roomDoc)
        if (ui.editing && ui.live) {
            PaneAction.Text(stringResource(R.string.doc_done), onClick = model::finishLive, strong = true, modifier = Modifier.testTag(A11y.Doc.DONE))
            return
        }
        if (ui.editing) {
            PaneAction.Text(stringResource(R.string.doc_cancel), onClick = model::cancelEdit, modifier = Modifier.testTag(A11y.Doc.CANCEL))
            PaneAction.Text(
                stringResource(R.string.doc_done),
                onClick = { model.done(key, room::notify) },
                enabled = !ui.saving,
                strong = true,
                modifier = Modifier.testTag(A11y.Doc.DONE),
            )
            return
        }
        VersionPill(state.docVersions[key].orEmpty(), ui.opened, onClick = { model.showVersions(key, room::notify) })
        // documents.copy: the whole doc as Markdown; always shown on a touch screen (web/desktop: on hover).
        val context = LocalContext.current
        val copyable = DocRules.copyable(state.docs[key])
        var copied by rememberSaveable(key) { mutableStateOf(false) }
        LaunchedEffect(copied) {
            if (copied) {
                delay(DocRules.COPIED_MS)
                copied = false
            }
        }
        PaneAction.Icon(
            if (copied) R.drawable.ic_chat_check else R.drawable.ic_chat_copy,
            stringResource(if (copied) R.string.doc_copied else R.string.doc_copy),
            onClick = { copyable?.let { cx.deco.android.features.chat.copy(context, it); copied = true } },
            enabled = copyable != null,
            modifier = Modifier.testTag(if (copied) A11y.Doc.COPIED else A11y.Doc.COPY),
        )
        var menu by remember { mutableStateOf(false) }
        Box {
            PaneAction.Icon(R.drawable.ic_room_more, stringResource(R.string.doc_menu), onClick = { menu = true }, modifier = Modifier.testTag(A11y.Doc.MENU))
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.doc_edit)) },
                    onClick = { menu = false; model.edit(state.docs[key].orEmpty()) },
                    enabled = state.docs[key] != null,
                    modifier = Modifier.testTag(A11y.Doc.EDIT),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.doc_versions)) },
                    onClick = { menu = false; model.showVersions(key, room::notify) },
                    modifier = Modifier.testTag(A11y.Doc.VERSIONS),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.doc_expand)) },
                    onClick = { menu = false; model.setFull(true) },
                    modifier = Modifier.testTag(A11y.Doc.EXPAND),
                )
                if (thread != MAIN_THREAD) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (ui.roomDoc) R.string.doc_thread else R.string.doc_room)) },
                        onClick = { menu = false; model.toggleRoomDoc() },
                        modifier = Modifier.testTag(A11y.Doc.SCOPE),
                    )
                }
            }
        }
    }
}

/** documents.edit: an edit the room did not confirm, kept to review: Usar (save it), Copiar, Descartar. */
@Composable
private fun Unsaved(text: String, onUse: () -> Unit, onDiscard: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(
        Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.error, Radius.controlShape)
            .padding(Spacing.lg)
            .testTag(A11y.Doc.UNSAVED),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(stringResource(R.string.doc_unsaved_title), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TextButton(onClick = onUse, modifier = Modifier.testTag(A11y.Doc.UNSAVED_USE)) { Text(stringResource(R.string.doc_unsaved_use)) }
            TextButton(
                onClick = { cx.deco.android.features.chat.copy(context, text) },
                modifier = Modifier.testTag(A11y.Doc.UNSAVED_COPY),
            ) { Text(stringResource(R.string.doc_unsaved_copy)) }
            TextButton(onClick = onDiscard, modifier = Modifier.testTag(A11y.Doc.UNSAVED_DISCARD)) {
                Text(stringResource(R.string.doc_unsaved_discard), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * The doc's parts drawn; in a thread, its "## Tarefas" checklist is the live task list. The text selects with a long
 * press (documents.select); with [onTapText], a tap on the Markdown text opens the editor (documents.click-edit).
 * Links, tasks, cards and apps keep their own tap: they take the press before the text's tap sees it.
 */
@Composable
private fun DocBody(text: String, key: String, state: RoomState, room: RoomPaneScope, model: DocsModel, onTapText: (() -> Unit)? = null) {
    val epic = if (key.isEmpty()) null else state.epic(key)
    val parts = remember(text, epic != null) { DocParts.parse(text, liveTasks = epic != null) }
    val send: (List<Command>) -> Unit = { model.send(it, room::notify) }
    val tap by rememberUpdatedState(onTapText)
    val tapText = if (onTapText == null) Modifier else Modifier.pointerInput(Unit) {
        // onLongPress is the selection's: a long press never also opens the editor.
        detectTapGestures(onLongPress = {}, onTap = { tap?.invoke() })
    }
    DocRich(state, room) {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().testTag(A11y.Doc.TEXT), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                // A thread whose doc lost its section still shows its tasks.
                if (epic != null && !DocParts.hasTasksSection(text)) TaskList(epic, state, send)
                for (part in parts) {
                    when (part) {
                        is DocPart.Markdown -> DocMarkdownText(part.text, tapText)
                        is DocPart.Mermaid -> MermaidBlock(part.source)
                        is DocPart.Card -> DocCard(part.json, state)
                        is DocPart.App -> DocAppBlock(
                            part,
                            state.files,
                            onResize = { size -> DocParts.resize(text, part, size)?.let { send(listOf(DocCommands.save(key, it))) } },
                            onOpenApps = { room.openPane("apps") },
                        )
                        DocPart.Tasks -> if (epic != null) TaskList(epic, state, send)
                    }
                }
            }
        }
    }
}

/**
 * documents.versions: the picker in the header (web `DocumentVersions` "picker"): "Ao vivo", or "vN" while an old one
 * is open; a tap lists them. Only once the doc has versions, as the web.
 */
@Composable
internal fun VersionPill(versions: List<DocVersion>, opened: Long?, onClick: () -> Unit) {
    if (versions.isEmpty()) return
    val number = opened?.let { DocRules.versionNumber(versions, it) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(percent = 50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.padding(end = Spacing.xs).height(ControlSize.chip).testTag(A11y.Doc.VERSION_PILL),
    ) {
        Row(Modifier.padding(horizontal = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (number != null) "v$number" else stringResource(R.string.doc_live),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(" ⌄", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Who wrote a version, named as the web does (Claude, editor ao vivo, tarefas, people's names). */
@Composable
private fun versionBy(by: List<String>, state: RoomState): String = DocRules.versionBy(
    by, state::displayName,
    agent = "Claude",
    live = stringResource(R.string.doc_by_live),
    tasks = stringResource(R.string.doc_by_tasks),
)

/**
 * documents.versions: one old version, read-only, above the current doc, with "Ver na conversa" (the doc's thread at
 * that moment), "Restaurar" (asks first: the current doc becomes a version too) and "Voltar ao atual".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OldVersion(
    id: Long,
    key: String,
    state: RoomState,
    onRestore: (String) -> Unit,
    onChat: (String, Long) -> Unit,
    onClose: () -> Unit,
    /** Debug gallery: the confirmation already open. */
    confirmFirst: Boolean = false,
    body: @Composable (String) -> Unit,
) {
    val version = DocRules.openedVersion(state.docVersion, id, key)
    var confirming by remember(id) { mutableStateOf(confirmFirst) }
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), Radius.cardShape)
            .padding(Spacing.lg).testTag(A11y.Doc.OLD_VERSION),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (version == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            return@Column
        }
        val versions = state.docVersions[key].orEmpty()
        val number = DocRules.versionNumber(versions, version.id) ?: versions.size.coerceAtLeast(1)
        Text(
            stringResource(R.string.doc_version_label, number, when_(version.ts), versionBy(version.by, state)),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            val target = DocRules.versionInChat(state.messages(key.ifEmpty { MAIN_THREAD }), key, version.msgId)
            if (target != null) {
                TextButton(onClick = { onChat(target.first, target.second) }, modifier = Modifier.testTag(A11y.Doc.IN_CHAT)) {
                    Text(stringResource(R.string.doc_in_chat))
                }
            }
            Button(onClick = { confirming = true }, modifier = Modifier.testTag(A11y.Doc.RESTORE)) { Text(stringResource(R.string.doc_restore)) }
            TextButton(onClick = onClose, modifier = Modifier.testTag(A11y.Doc.CURRENT)) { Text(stringResource(R.string.doc_back_current)) }
        }
        body(version.text)
    }
    if (confirming && version != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            text = { Text(stringResource(R.string.doc_restore_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; onRestore(version.text) }, modifier = Modifier.testTag(A11y.Doc.RESTORE_CONFIRM)) {
                    Text(stringResource(R.string.doc_restore))
                }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.doc_cancel)) } },
        )
    }
}

@Composable
internal fun VersionsList(versions: List<DocVersion>?, state: RoomState, opened: Long?, onCurrent: () -> Unit, onOpen: (DocVersion) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.xxxl)) {
        Text(stringResource(R.string.doc_versions), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md))
        Text(
            stringResource(R.string.doc_current_live),
            fontWeight = if (opened == null) FontWeight.SemiBold else null,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onCurrent).padding(horizontal = Spacing.screen, vertical = Spacing.lg)
                .testTag(A11y.Doc.LIVE),
        )
        HorizontalDivider()
        when {
            versions == null -> LoadingState(Modifier.fillMaxWidth().padding(Spacing.xxxl))
            versions.isEmpty() -> Text(stringResource(R.string.doc_versions_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Spacing.xl))
            else -> LazyColumn {
                uniqueItems(versions, key = { it.id }) { v ->
                    // "v3 · 16/12, 14:05 · Ana, Claude", the web's line.
                    Text(
                        "v${DocRules.versionNumber(versions, v.id)} · ${when_(v.ts)} · ${versionBy(v.by, state)}",
                        fontWeight = if (opened == v.id) FontWeight.SemiBold else null,
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(v) }.padding(horizontal = Spacing.screen, vertical = Spacing.lg)
                            .testTag(A11y.Doc.version(v.id)),
                    )
                }
            }
        }
    }
}

/** "15/12, 10:46", as the web's version line (`day: 2-digit, month: 2-digit, hour, minute`). */
private fun when_(ts: Double): String {
    val locale = java.util.Locale.getDefault()
    val pattern = if (locale.language == "en") "MM/dd, h:mm a" else "dd/MM, HH:mm"
    return java.time.Instant.ofEpochMilli(ts.toLong()).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern(pattern, locale))
}
