package cx.deco.android.features.home

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.AvatarSize
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import cx.deco.android.core.ui.ControlSize
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.RouteSuggestion
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Tint
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** A sheet's title row: Cancelar, the title, and the confirming action. */
@Composable
private fun SheetBar(title: String, onCancel: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.home_cancel)) }
        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterEnd) { action?.invoke() }
    }
}

/** The model's last failure while this sheet is open (the home's snackbar sits under it). */
@Composable
private fun sheetError(model: HomeModel): String? {
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model) { model.errors.collect { error = it } }
    return error
}

@Composable
private fun ErrorLine(error: String?) {
    error?.let { Text(it, color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Spacing.screen)) }
}

/**
 * "O que é e com quem?" (home.new-room): one sentence makes the room, titles
 * it, invites who it names, and opens it. iOS: `NewRoomSheet`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewRoomSheet(model: HomeModel, onDismiss: () -> Unit, opened: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val error = sheetError(model)
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.imePadding().padding(bottom = 16.dp)) {
            SheetBar(stringResource(R.string.home_new_room), { close() }) {
                TextButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            model.startRoom(text)?.let { id -> close { opened(id) } }
                            busy = false
                        }
                    },
                    enabled = text.isNotBlank() && !busy,
                    modifier = Modifier.testTag(A11y.Home.NEW_ROOM_CREATE),
                ) { Text(stringResource(R.string.home_create), fontWeight = FontWeight.SemiBold) }
            }
            Text(
                stringResource(R.string.home_new_room_question),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 8.dp),
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.home_new_room_hint)) },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).testTag(A11y.Home.NEW_ROOM_TEXT),
            )
            Text(
                stringResource(R.string.home_new_room_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            ErrorLine(error)
        }
    }
}

/**
 * "Nova mensagem" (dms.new-message): someone from your rooms, or any email.
 * The DM opens at once, or the message goes as a request. iOS: `NewMessageSheet`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMessageSheet(model: HomeModel, onDismiss: () -> Unit, opened: (String) -> Unit) {
    val state by model.me.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var sentTo by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val error = sheetError(model)
    val people = matchingPeople(state.me?.people.orEmpty().filter { it.email != state.me?.email }, query)
    val email = typedEmail(query)?.takeIf { e -> people.none { it.email == e } }
    val write: (String) -> Unit = { to ->
        scope.launch {
            when (val result = model.write(to, text)) {
                is HomeModel.Written.Open -> opened(result.roomId)
                HomeModel.Written.Requested -> sentTo = to
                null -> Unit
            }
        }
    }
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.imePadding()) {
            SheetBar(stringResource(R.string.home_new_message), { close() })
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.home_new_message_search)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).testTag(A11y.Home.NEW_MESSAGE_SEARCH),
            )
            ErrorLine(error)
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                sentTo?.let { to ->
                    item(key = "sent") {
                        Text(
                            stringResource(R.string.home_request_sent, to),
                            modifier = Modifier.padding(16.dp).testTag(A11y.Home.REQUEST_SENT),
                        )
                    }
                }
                if (email != null) {
                    item(key = "write") {
                        SectionHeader(stringResource(R.string.home_write_to_header))
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            placeholder = { Text(stringResource(R.string.home_first_message)) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen),
                        )
                        TextButton(onClick = { write(email) }, modifier = Modifier.padding(horizontal = 8.dp).testTag(A11y.Home.WRITE_TO)) {
                            Text(stringResource(R.string.home_write_to, email))
                        }
                    }
                }
                item(key = "people") { SectionHeader(stringResource(R.string.home_people_from_rooms)) }
                uniqueItems(people, key = { it.email }) { person ->
                    Row(
                        Modifier.fillMaxWidth().clickable { write(person.email) }.padding(horizontal = Spacing.screen, vertical = 8.dp)
                            .testTag(A11y.Home.person(person.email)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(person.email, person.name ?: person.email, size = AvatarSize.list, photoVersion = person.avatar)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(person.name ?: person.email)
                            Text(person.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item(key = "end") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/** The ask router's answer: the suggested room/thread, alternatives, or a new room. iOS: `RouteSheet`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteSheet(model: HomeModel, text: String, suggestion: RouteSuggestion, onDismiss: () -> Unit, sent: (String, String?) -> Unit) {
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val error = sheetError(model)
    val picks = listOfNotNull(suggestion.pick) + suggestion.alternatives.filter { it != suggestion.pick }
    fun run(block: suspend () -> Unit) {
        if (busy) return
        scope.launch { busy = true; block(); busy = false }
    }
    DecoSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            SheetBar(stringResource(R.string.home_route_title), { close() })
            SectionHeader(stringResource(R.string.home_route_your_message))
            Text(text, modifier = Modifier.padding(horizontal = Spacing.screen))
            SectionHeader(stringResource(R.string.home_route_send_to))
            picks.forEach { pick ->
                Column(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = !busy) { run { if (model.sendRouted(pick, text)) close { sent(pick.bookId, pick.epicId) } } }
                        .padding(horizontal = Spacing.screen, vertical = 8.dp)
                        .testTag(A11y.Home.routePick(pick.bookId)),
                ) {
                    Text(pick.bookTitle, fontWeight = if (pick == suggestion.pick) FontWeight.SemiBold else FontWeight.Normal)
                    Text(
                        pick.epicTitle ?: stringResource(R.string.home_route_main),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                "+ " + stringResource(R.string.home_route_new, suggestion.newRoomTitle),
                modifier = Modifier.fillMaxWidth()
                    .clickable(enabled = !busy) { run { model.startRoom(text)?.let { sent(it, null) } } }
                    .padding(horizontal = Spacing.screen, vertical = 12.dp)
                    .testTag(A11y.Home.ROUTE_NEW),
            )
            ErrorLine(error)
            suggestion.reason?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Spacing.screen))
            }
        }
    }
}

/** "Editar sala…" (navigation.edit-room): name, icon and one of seven colours. iOS: `EditRoomSheet`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRoomSheet(model: HomeModel, book: Book, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(book.title) }
    var tint by rememberSaveable { mutableStateOf(book.tint) }
    var png by remember { mutableStateOf<ByteArray?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var pickError by remember { mutableStateOf<String?>(null) }
    val saveError = sheetError(model)
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val iconFailed = stringResource(R.string.home_icon_failed)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val bytes = squarePng(context, uri, side = 256, maxBytes = 250_000)
            if (bytes == null) {
                pickError = iconFailed
            } else {
                png = bytes
                preview = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                pickError = null
            }
        }
    }
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.imePadding().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetBar(stringResource(R.string.home_edit_title), { close() }) {
                TextButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            if (model.saveRoom(book, title, tint, png)) close()
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.testTag(A11y.Home.EDIT_SAVE),
                ) { Text(stringResource(R.string.home_save), fontWeight = FontWeight.SemiBold) }
            }
            Row(Modifier.padding(horizontal = Spacing.screen), verticalAlignment = Alignment.CenterVertically) {
                val shown = preview
                if (shown != null) {
                    androidx.compose.foundation.Image(
                        shown.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(56.dp).clip(Radius.cardShape),
                    )
                } else {
                    RoomIcon(book.copy(tint = tint), size = AvatarSize.header)
                }
                Spacer(Modifier.width(14.dp))
                Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Text(stringResource(R.string.home_change_icon))
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.home_room_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).testTag(A11y.Home.EDIT_TITLE),
            )
            Text(stringResource(R.string.home_color), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = Spacing.screen))
            TintPicker(tint, { tint = it }, Modifier.fillMaxWidth().padding(horizontal = Spacing.screen))
            ErrorLine(pickError ?: saveError)
        }
    }
}

private val Tint.label: Int
    get() = when (this) {
        Tint.BLUE -> R.string.home_tint_blue
        Tint.GREEN -> R.string.home_tint_green
        Tint.YELLOW -> R.string.home_tint_yellow
        Tint.ORANGE -> R.string.home_tint_orange
        Tint.PINK -> R.string.home_tint_pink
        Tint.PURPLE -> R.string.home_tint_purple
    }

/**
 * The one colour picker (Editar sala and Configurações da pasta): "no colour" and the six tints, a ring on the chosen
 * one. It wraps in a narrow dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TintPicker(selected: String?, onPick: (String?) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Swatch(null, selected == null, stringResource(R.string.home_no_color)) { onPick(null) }
        Tint.entries.forEach { t -> Swatch(t.color, selected == t.id, stringResource(t.label)) { onPick(t.id) } }
    }
}

@Composable
private fun Swatch(color: Color?, selected: Boolean, label: String, onClick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        // The whole 40 circle takes the tap (and shows the ripple), not only the colour inside the ring.
        Modifier.minimumInteractiveComponentSize().size(ControlSize.iconButton).clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .border(if (selected) 2.5.dp else 0.dp, if (selected) ring else Color.Transparent, CircleShape)
            .padding(Spacing.xs).clip(CircleShape)
            .background(color ?: MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (color == null) Text("⊘", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


/** A centred square PNG under [maxBytes] (room icons: the server takes 256 KB). Null = unreadable. */
private suspend fun squarePng(context: Context, uri: Uri, side: Int, maxBytes: Int): ByteArray? = withContext(Dispatchers.IO) {
    val source = runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull() ?: return@withContext null
    val length = minOf(source.width, source.height)
    val square = Bitmap.createBitmap(source, (source.width - length) / 2, (source.height - length) / 2, length, length)
    var edge = side
    while (edge >= 64) {
        val scaled = square.scale(edge, edge)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        if (out.size() <= maxBytes) return@withContext out.toByteArray()
        edge = (edge / 1.4).toInt()
    }
    null
}
