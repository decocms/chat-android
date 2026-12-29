package cx.deco.android.features.home

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.AvatarSize
import android.graphics.BitmapFactory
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
import kotlinx.coroutines.launch
import cx.deco.android.features.rooms.IconHintStore
import cx.deco.android.features.rooms.RoomIconActions
import cx.deco.android.features.rooms.RoomIconIdeas
import cx.deco.android.features.rooms.RoomIconSheet
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.withStyle

/** A sheet's title row: Cancelar, the title, and the confirming action (at least 96 wide, more for a longer word). */
@Composable
internal fun SheetBar(title: String, onCancel: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.home_cancel)) }
        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Box(Modifier.widthIn(min = 96.dp), contentAlignment = Alignment.CenterEnd) { action?.invoke() }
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
    // home.new-room-icon: the image picked in "Ícone da sala" (no room yet); it goes up once the room is made.
    var icon by remember { mutableStateOf<ByteArray?>(null) }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val error = sheetError(model)
    val context = LocalContext.current
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.imePadding().padding(bottom = 16.dp)) {
            SheetBar(stringResource(R.string.home_new_room), { close() }) {
                TextButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            val email = model.me.value.me?.email
                            val hints = IconHintStore.of(context)
                            model.startRoom(text, icon) { id -> if (email != null) hints.hide(email, id) }?.let { id -> close { opened(id) } }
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
            NewRoomIconRow(icon, enabled = !busy, onClick = { picking = true }, Modifier.padding(horizontal = 12.dp, vertical = Spacing.md))
            Text(
                stringResource(R.string.home_new_room_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
            )
            ErrorLine(error)
        }
    }
    if (picking) {
        RoomIconSheet(
            title = RoomIconIdeas.draftTitle(text),
            tint = null,
            roomId = null,
            icon = null,
            agent = null,
            picked = icon,
            actions = object : RoomIconActions {
                override suspend fun save(png: ByteArray): Int? {
                    icon = png
                    return null
                }
            },
            onDismiss = { picking = false },
        )
    }
}

/**
 * home.new-room-icon (web AppNavigationDialogs `data-new-room-icon`, mock 4): one low row, "Escolher ícone · opcional"
 * beside a dashed tile, or the picked image and "Trocar ícone". It opens "Ícone da sala" with no room yet.
 */
@Composable
internal fun NewRoomIconRow(icon: ByteArray?, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val picked = remember(icon) { icon?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
    Row(
        modifier.fillMaxWidth().clip(Radius.controlShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(Spacing.xs)
            .testTag(A11y.RoomIcon.NEW_ROOM),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val tile = Modifier.size(ControlSize.chip).clip(Radius.controlShape)
        if (picked != null) {
            androidx.compose.foundation.Image(picked.asImageBitmap(), null, tile, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        } else {
            Box(
                tile.dashedBorder(muted, Radius.control),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_chat_image), null, Modifier.size(IconSize.sm), tint = muted) }
        }
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(stringResource(if (picked != null) R.string.home_change_icon else R.string.room_icon_choose))
                if (picked == null) {
                    withStyle(androidx.compose.ui.text.SpanStyle(color = muted)) { append(" · " + stringResource(R.string.room_icon_optional)) }
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

/** A 1 dp dashed outline (web `border border-dashed`), drawn inside the shape's corners. */
private fun Modifier.dashedBorder(color: Color, corner: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    val stroke = 1.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx()),
        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))),
    )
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

/**
 * "Editar sala…" (navigation.edit-room): the icon row, name and one of seven colours. iOS: `EditRoomSheet`. The icon row
 * (web `iconField`, decocms/chat#1759) opens "Ícone da sala" over the sheet, which saves the icon by itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRoomSheet(model: HomeModel, book: Book, onDismiss: () -> Unit, onNotice: (Int) -> Unit = model::say) {
    var title by rememberSaveable { mutableStateOf(book.title) }
    var tint by rememberSaveable { mutableStateOf(book.tint) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val saveError = sheetError(model)
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state by model.me.collectAsStateWithLifecycle()
    // The icon as it is now: "Ícone da sala" saves it while this sheet stays open.
    val icon = state.me?.books?.firstOrNull { it.id == book.id }?.icon ?: book.icon.takeIf { state.me == null }
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.imePadding().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetBar(stringResource(R.string.home_edit_title), { close() }) {
                TextButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            if (model.saveRoom(book, title, tint, null)) close()
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.testTag(A11y.Home.EDIT_SAVE),
                ) { Text(stringResource(R.string.home_save), fontWeight = FontWeight.SemiBold) }
            }
            Row(
                Modifier.padding(horizontal = Spacing.screen),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                RoomIcon(book.copy(tint = tint, icon = icon), size = AvatarSize.row)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.room_icon_field), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        stringResource(if (icon != null) R.string.room_icon_everyone else R.string.room_icon_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                cx.deco.android.designsystem.DecoButton.Base(
                    onClick = { picking = true },
                    variant = cx.deco.android.designsystem.DecoButton.Variant.Outline,
                    size = cx.deco.android.designsystem.DecoButton.Size.Sm,
                    modifier = Modifier.testTag(A11y.RoomIcon.FIELD),
                ) {
                    Icon(painterResource(R.drawable.ic_chat_image), null, Modifier.size(IconSize.sm))
                    Text(stringResource(if (icon != null) R.string.home_change_icon else R.string.room_icon_choose), maxLines = 1)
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
            ErrorLine(saveError)
        }
    }
    if (picking) RoomIconHost(model, book.id, onDismiss = { picking = false }, onNotice = onNotice)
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
