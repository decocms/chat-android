package cx.deco.android.features.chat

import cx.deco.android.designsystem.CommandEmpty
import cx.deco.android.designsystem.CommandInput
import cx.deco.android.designsystem.CommandItem
import cx.deco.android.designsystem.CommandTokens
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.AvatarSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.ui.RoomIcon
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** forward.send: the quote and the copies, pure where it can be. */
object Forwarding {
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private val date = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    /**
     * The web's forward quote (web/features/forward): where from, then each
     * message as "> **Name** · time, date", its text and its attachments.
     */
    fun quote(
        place: String,
        messages: List<Message>,
        name: (Message) -> String,
        words: Words,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val blocks = messages.map { message ->
            val at = Instant.ofEpochMilli(message.ts.toLong()).atZone(zone)
            val lines = mutableListOf("**${name(message)}** · ${time.format(at)}, ${date.format(at)}")
            lines += message.text.split("\n")
            if (message.files.isNotEmpty()) {
                val names = message.files.joinToString(", ") { it.name }
                lines += if (message.files.size == 1) words.attachment.format(names) else words.attachments.format(names)
            }
            lines.joinToString("\n") { "> $it" }
        }
        return words.forwardedFrom.format(place) + "\n" + blocks.joinToString("\n>\n") + "\n\n"
    }

    /** The localized bits of a quote. */
    data class Words(val forwardedFrom: String, val attachment: String, val attachments: String)

    /** forward.copy: the picked messages as text, oldest first. */
    fun copyText(messages: List<Message>, name: (Message) -> String): String =
        messages.joinToString("\n\n") { "${name(it)}: ${it.text}" }

    /** Copies of the attachments, uploaded to the destination room; their ids ride on the post. */
    suspend fun copies(api: ChatApi, from: String, to: String, messages: List<Message>): List<String> =
        messages.flatMap { it.files }.map { file -> api.upload(to, api.file(from, file.id), file.name, file.type).id }
}

/**
 * forward.send: pick where to, see the quote in that room's composer, send
 * (only when you press it). iOS: `ForwardSheet`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardSheet(
    fromRoom: String,
    place: String,
    messages: List<Message>,
    name: (Message) -> String,
    onSent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val container = LocalAppContainer.current
    val me by container.me.state.collectAsStateWithLifecycle()
    val rooms = remember(me.me) { me.me?.books.orEmpty().filter { !it.isOfficialChat }.sortedByDescending { it.updatedAt } }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<Book?>(null) }
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val words = Forwarding.Words(
        stringResource(R.string.chat_forwarded_from),
        stringResource(R.string.chat_forward_attachment),
        stringResource(R.string.chat_forward_attachments),
    )
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_forward_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { close() }) { Text(stringResource(R.string.chat_cancel)) }
            }
            val to = target
            if (to == null) {
                // ds.command (web ForwardPicker: CommandInput, CommandList, CommandEmpty, CommandItem size lg).
                CommandInput(query, { query = it }, stringResource(R.string.chat_forward_search), Modifier.testTag(A11y.Forward.SEARCH))
                val shown = rooms.filter { query.isBlank() || roomName(it).contains(query.trim(), ignoreCase = true) }
                if (shown.isEmpty()) CommandEmpty(stringResource(R.string.chat_forward_none))
                LazyColumn(Modifier.heightIn(max = 416.dp)) {
                    items(shown, key = { it.id }) { book ->
                        CommandItem(
                            onClick = {
                                target = book
                                text = Forwarding.quote(place, messages, name, words)
                            },
                            modifier = Modifier.testTag(A11y.Forward.room(book.id)),
                            size = CommandTokens.Size.Lg,
                        ) {
                            RoomIcon(book, size = 32.dp)
                            Text(roomName(book), Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Text(stringResource(R.string.chat_forward_to, roomName(to)), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp).testTag(A11y.Forward.TEXT),
                )
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { target = null }) { Text(stringResource(R.string.back)) }
                    Button(
                        onClick = {
                            sending = true
                            error = null
                            scope.launch {
                                try {
                                    val files = Forwarding.copies(container.api, fromRoom, to.id, messages)
                                    container.api.post(to.id, text, MAIN_THREAD, files = files)
                                    val name = roomName(to)
                                    close { onSent(name) }
                                } catch (e: Exception) {
                                    Warnings.log("forward", e)
                                    error = Warnings.text(e, R.string.fail_forward)
                                } finally {
                                    sending = false
                                }
                            }
                        },
                        enabled = !sending && text.isNotBlank(),
                        modifier = Modifier.testTag(A11y.Forward.SEND),
                    ) {
                        if (sending) CircularProgressIndicator(Modifier.padding(end = 8.dp).heightIn(max = 16.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.chat_send))
                    }
                }
            }
        }
    }
}

private fun roomName(book: Book) = book.title.ifBlank { book.peerName.orEmpty() }
