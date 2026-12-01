package cx.deco.android.features.chat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Avatar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** composer.mentions: the word being typed when it starts with @ or #, and what it offers. */
object Mentions {
    fun token(draft: String): String? {
        val last = draft.substringAfterLast(' ').substringAfterLast('\n')
        return last.takeIf { it.startsWith("@") || it.startsWith("#") }
    }

    /** People of the room matching `@q` by name or handle. */
    fun people(state: RoomState, token: String): List<String> {
        if (!token.startsWith("@")) return emptyList()
        val q = token.drop(1).lowercase()
        return state.members.filter { email ->
            q.isEmpty() || state.displayName(email).lowercase().contains(q) || (state.handles[email] ?: email).lowercase().contains(q)
        }.take(8)
    }

    /** Threads of the room matching `#q`. */
    fun threads(state: RoomState, token: String): List<Epic> {
        if (!token.startsWith("#")) return emptyList()
        val q = token.drop(1).lowercase()
        return state.epics.filter { !it.archived && (q.isEmpty() || it.title.lowercase().contains(q)) }.take(8)
    }

    fun handle(state: RoomState, email: String) = "@${state.handles[email] ?: email.substringBefore('@')} "

    /** The draft with the token replaced by [text]. */
    fun insert(draft: String, text: String): String {
        val token = token(draft) ?: return draft + text
        return draft.dropLast(token.length) + text
    }
}

/** composer.mentions: typing @ lists the room's people; # lists its threads (a link that reads as a chip). */
@Composable
fun MentionSuggestions(model: ChatModel, state: RoomState, draft: String, origin: String, roomId: String) {
    val token = Mentions.token(draft) ?: return
    val people = Mentions.people(state, token)
    val threads = Mentions.threads(state, token)
    if (people.isEmpty() && threads.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (email in people) {
            Row(
                Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                    .clickable { model.setDraft(Mentions.insert(draft, Mentions.handle(state, email))) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag(A11y.Interactive.mention(email)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Avatar(email, state.displayName(email), size = 22.dp, photoVersion = state.avatars[email])
                Text(state.displayName(email), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            }
        }
        for (epic in threads) {
            Text(
                "# ${epic.title}",
                Modifier.widthIn(max = 220.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                    .clickable { model.setDraft(Mentions.insert(draft, "$origin/b/$roomId?t=${epic.id} ")) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag(A11y.Interactive.threadMention(epic.id)),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A file picked on the phone, read for upload. */
data class Picked(val bytes: ByteArray, val name: String, val type: String)

suspend fun read(context: Context, uri: Uri, fallback: String): Picked? = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: fallback
        val type = resolver.getType(uri) ?: "application/octet-stream"
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        Picked(bytes, name, type)
    }.getOrNull()
}

/** composer.attachments + composer.poll-create: the "+" menu (Fotos, Arquivos, Nova votação). */
@Composable
fun AttachButton(onPhotos: () -> Unit, onFiles: () -> Unit, onPoll: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.chat_attach)
    Box {
        IconButton(
            onClick = { open = true },
            modifier = Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                .semantics { contentDescription = label }.testTag(A11y.Chat.ATTACH),
        ) { Icon(painterResource(R.drawable.ic_chat_add), null) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_attach_photos)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_chat_image), null) },
                onClick = { open = false; onPhotos() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_attach_files)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_chat_folder), null) },
                onClick = { open = false; onFiles() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_poll_new)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_chat_poll), null) },
                onClick = { open = false; onPoll() },
                modifier = Modifier.testTag(A11y.Interactive.POLL_CREATE),
            )
        }
    }
}

/** Pickers for photos (no permission: the system photo picker) and any file. */
class Pickers(val photos: () -> Unit, val files: () -> Unit)

@Composable
fun rememberPickers(onPicked: (List<Uri>, Boolean) -> Unit): Pickers {
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ChatModel.MAX_FILES)) { onPicked(it, true) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { onPicked(it, false) }
    return remember(photos, files) {
        Pickers(
            photos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            files = { files.launch(arrayOf("*/*")) },
        )
    }
}

/** composer.attachments: removable cards before sending. */
@Composable
fun AttachmentCards(ui: ChatUi, onRemove: (String) -> Unit) {
    if (ui.attachments.isEmpty() && ui.uploading == 0) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (file in ui.attachments) {
            val remove = stringResource(R.string.chat_remove_file, file.name)
            Row(
                Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(start = 10.dp, end = 2.dp).testTag(A11y.Chat.attachment(file.id)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(painterResource(if (file.type.startsWith("image/")) R.drawable.ic_chat_image else R.drawable.ic_chat_file), null, Modifier.size(16.dp))
                Text(file.name, Modifier.widthIn(max = 120.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemove(file.id) }, modifier = Modifier.size(28.dp).semantics { contentDescription = remove }) {
                    Icon(painterResource(R.drawable.ic_chat_close), null, Modifier.size(14.dp))
                }
            }
        }
        if (ui.uploading > 0) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}

/** composer.dictation: the phone's speech recognizer writes into the draft. */
@Composable
fun rememberDictation(onText: (String) -> Unit, onUnavailable: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onText)
    }
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            onUnavailable()
        }
    }
}

/** composer.emoji: a grid with "Buscar emoji…", by the emoji's Unicode name. */
object Emoji {
    private val ranges = listOf(0x1F600..0x1F64F, 0x1F44B..0x1F4FF, 0x1F90C..0x1F9FF, 0x1F300..0x1F44A, 0x1F680..0x1F6C5, 0x1FA70..0x1FAFF, 0x2600..0x27BF)

    /** Every emoji the phone can draw, with its name. */
    val all: List<Pair<String, String>> by lazy {
        val paint = Paint()
        ranges.flatMap { it }.distinct().mapNotNull { cp ->
            val name = Character.getName(cp) ?: return@mapNotNull null
            val text = String(Character.toChars(cp)) + if (cp < 0x1F000) "️" else ""
            if (!paint.hasGlyph(text)) null else text to name.lowercase()
        }
    }

    fun search(query: String, list: List<Pair<String, String>> = all): List<String> {
        val q = query.trim().lowercase()
        return list.filter { q.isEmpty() || it.second.contains(q) }.map { it.first }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmojiPicker(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query) { Emoji.search(query) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        OutlinedTextField(
            query, { query = it },
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag(A11y.Chat.EMOJI_SEARCH),
            placeholder = { Text(stringResource(R.string.chat_emoji_search)) }, singleLine = true,
        )
        LazyVerticalGrid(GridCells.Adaptive(48.dp), Modifier.fillMaxWidth().height(360.dp).padding(8.dp)) {
            items(shown, key = { it }) { emoji ->
                Box(
                    Modifier.size(48.dp).clickable { onPick(emoji); onDismiss() }.testTag(A11y.Chat.emoji(emoji)),
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, fontSize = 28.sp) }
            }
        }
    }
}

/** composer.poll-create: a question, two or more options, single or multiple. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PollCreateSheet(onPost: (String, List<String>, Boolean) -> Unit, onDismiss: () -> Unit) {
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var multi by remember { mutableStateOf(false) }
    val valid = question.isNotBlank() && options.count { it.isNotBlank() } >= 2
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.chat_poll_new), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                question, { question = it }, Modifier.fillMaxWidth().testTag(A11y.Interactive.POLL_QUESTION),
                label = { Text(stringResource(R.string.chat_poll_question)) }, singleLine = true,
            )
            options.forEachIndexed { i, option ->
                OutlinedTextField(
                    option, { options[i] = it }, Modifier.fillMaxWidth().testTag(A11y.Interactive.pollOption(i)),
                    label = { Text(stringResource(R.string.chat_poll_option, i + 1)) }, singleLine = true,
                )
            }
            if (options.size < 10) TextButton(onClick = { options += "" }) { Text(stringResource(R.string.chat_poll_add_option)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_poll_multi), Modifier.weight(1f))
                Switch(multi, { multi = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_cancel)) }
                Button(
                    onClick = { onPost(question, options.filter { it.isNotBlank() }, multi); onDismiss() },
                    enabled = valid,
                    modifier = Modifier.testTag(A11y.Interactive.POLL_POST),
                ) { Text(stringResource(R.string.chat_poll_post)) }
            }
        }
    }
}

/** forward.select / forward.copy: the bar that replaces the composer. */
@Composable
fun SelectionBar(count: Int, onCancel: () -> Unit, onCopy: () -> Unit, onForward: () -> Unit) {
    val copy = stringResource(R.string.chat_copy)
    val forward = stringResource(R.string.chat_action_forward)
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp).height(56.dp).testTag(A11y.Chat.SELECTION_BAR),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.chat_cancel)) }
        Text(stringResource(R.string.chat_selected, count), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        IconButton(onClick = onCopy, enabled = count > 0, modifier = Modifier.semantics { contentDescription = copy }.testTag(A11y.Chat.COPY_SELECTION)) {
            Icon(painterResource(R.drawable.ic_chat_copy), null)
        }
        IconButton(onClick = onForward, enabled = count > 0, modifier = Modifier.semantics { contentDescription = forward }.testTag(A11y.Chat.FORWARD_SELECTION)) {
            Icon(painterResource(R.drawable.ic_chat_forward), null)
        }
    }
}

/** composer.mark-done: every task done and the thread still open. */
@Composable
fun MarkDone(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag(A11y.Chat.MARK_DONE)) {
        Text("✓ " + stringResource(R.string.chat_mark_done), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}
