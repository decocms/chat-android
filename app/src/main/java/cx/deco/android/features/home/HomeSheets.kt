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
import cx.deco.android.core.ui.IconSize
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
import cx.deco.android.designsystem.Button
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import cx.deco.android.designsystem.InputChip
import androidx.compose.ui.res.painterResource
import cx.deco.android.core.chat.Me
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
    val resources = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(model) { model.errors.collect { error = resources.getString(it) } }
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
fun NewMessageSheet(model: HomeModel, onDismiss: () -> Unit, onNewThread: (() -> Unit)? = null, opened: (String) -> Unit) {
    val state by model.me.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var sentTo by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val error = sheetError(model)
    // dms.group (web NewMessage `picked`): "+" on a person puts them in a chip; 2 or more (up to GROUP_MAX, you not
    // counted) open a private group. A tap on a person still opens the 1:1 DM in one step.
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var groupBusy by remember { mutableStateOf(false) }
    var groupFailed by remember { mutableStateOf(false) }
    val everyone = state.me?.people.orEmpty().filter { it.email != state.me?.email }
    val people = matchingPeople(everyone.filter { it.email !in picked }, query)
    // A message request goes to one email alone: not while you pick people for a group.
    val email = typedEmail(query)?.takeIf { e -> picked.isEmpty() && people.none { it.email == e } }
    val group: () -> Unit = {
        if (!groupBusy && picked.size >= 2) scope.launch {
            groupBusy = true
            groupFailed = false
            val id = model.group(picked)
            groupBusy = false
            if (id != null) opened(id) else groupFailed = true
        }
    }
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
                placeholder = { Text(stringResource(if (picked.isEmpty()) R.string.home_new_message_search else R.string.home_group_add_people)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).testTag(A11y.Home.NEW_MESSAGE_SEARCH),
            )
            if (picked.isNotEmpty()) {
                GroupPicked(
                    picked.map { e -> e to everyone.firstOrNull { it.email == e } },
                    busy = groupBusy,
                    onRemove = { e -> picked = picked - e },
                    onCreate = group,
                )
            }
            // "Não deu para criar o grupo." comes on [error] too (HomeModel.group): said once.
            if (groupFailed && error == null) ErrorLine(stringResource(R.string.home_group_failed))
            ErrorLine(error)
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                // web NewMessage `onthread` (decocms/chat#1572): "Nova thread" first, a thread in a room you pick.
                if (onNewThread != null && picked.isEmpty() && query.isBlank()) {
                    item(key = "thread") {
                        Row(
                            Modifier.fillMaxWidth().clickable { close { onNewThread() } }.padding(horizontal = Spacing.screen, vertical = 8.dp)
                                .testTag(A11y.NewThread.ROW),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(AvatarSize.list).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_chat_thread), null, Modifier.size(IconSize.md))
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.listpills_new_thread), modifier = Modifier.weight(1f))
                        }
                    }
                }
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
                        Column(Modifier.weight(1f)) {
                            Text(person.name ?: person.email)
                            Text(person.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // dms.group: "+" puts the person in the group (web `data-add-to-group`).
                        if (picked.size < GROUP_MAX) {
                            IconButton(
                                onClick = { picked = picked + person.email; query = ""; groupFailed = false },
                                enabled = !groupBusy,
                                modifier = Modifier.testTag("home.addToGroup.${person.email}"),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_add),
                                    stringResource(R.string.home_group_add, person.name ?: person.email),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                item(key = "end") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/** web shared/dm.ts GROUP_MAX: at most this many people in a group, you not counted. */
private const val GROUP_MAX = 20

/**
 * dms.group (web NewMessage `data-new-message-picked`): the people picked, a chip each with ×, then "Criar grupo com
 * N pessoas" (with one: disabled, and "Adicione mais uma pessoa para criar o grupo privado.").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupPicked(people: List<Pair<String, Me.Person?>>, busy: Boolean, onRemove: (String) -> Unit, onCreate: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            for ((email, person) in people) {
                val name = person?.name ?: email
                InputChip(
                    selected = false,
                    onClick = { if (!busy) onRemove(email) },
                    label = { Text(name, maxLines = 1) },
                    avatar = { Avatar(email, name, size = 20.dp, photoVersion = person?.avatar) },
                    trailingIcon = {
                        Icon(painterResource(R.drawable.ic_chat_close), stringResource(R.string.home_group_remove, name), Modifier.size(14.dp))
                    },
                    modifier = Modifier.testTag("home.picked.$email"),
                )
            }
        }
        if (people.size == 1) {
            Text(stringResource(R.string.home_group_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(onClick = onCreate, enabled = !busy && people.size >= 2, modifier = Modifier.fillMaxWidth().testTag("home.createGroup")) {
            Text(if (people.size > 1) stringResource(R.string.home_group_create, people.size) else stringResource(R.string.home_group_start))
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
