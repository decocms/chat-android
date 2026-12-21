package cx.deco.android.features.chat

import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.TouchSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import android.graphics.Paint
import android.net.Uri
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
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.RosterAgent
import cx.deco.android.core.ui.Avatar

/** composer.mentions: the word being typed when it starts with @ or #, and what it offers. */
object Mentions {
    private val mention = Regex("""(?:^|[\s(*~"'“|>\[])@([\p{L}\p{M}\p{N}._-]+)""")

    /** The official mention and its supported alias, local styling only. */
    fun officialSpans(draft: String): List<IntRange> = mention.findAll(draft).mapNotNull { match ->
        val tag = match.groups[1] ?: return@mapNotNull null
        val handle = tag.value.trimEnd('.', '-')
        if (handle.equals("chat", ignoreCase = true) || handle.equals("ai", ignoreCase = true)) {
            (tag.range.first - 1) until (tag.range.first + handle.length)
        } else null
    }.toList()

    fun token(draft: String): String? {
        val last = draft.substringAfterLast(' ').substringAfterLast('\n')
        return last.takeIf { it.startsWith("@") || it.startsWith("#") }
    }

    /** People of the room that `@q` names, ranked as the web's @ list ([MentionRank]): a piece of a handle finds the
     *  person, the start of a handle first. */
    fun people(state: RoomState, token: String): List<String> {
        if (!token.startsWith("@")) return emptyList()
        return MentionRank.people(
            token.drop(1),
            state.members,
            me = state.me,
            handle = { state.handles[it] ?: it.substringBefore('@') },
            name = { state.displayName(it) },
        ).take(8)
    }

    /**
     * chat.channel-bots (web composer/model.ts, decocms/chat#1378): the room's channel bots that `@q` names, each by the
     * server's tag ([RosterAgent.handle], else its folded name), ranked as people, one row per tag; labelled Bot.
     */
    fun bots(roster: List<RosterAgent>, token: String): List<Pair<String, RosterAgent>> {
        if (!token.startsWith("@")) return emptyList()
        return roster.filter { it.isChannelBot && it.removed != true && it.name.isNotBlank() }
            .mapNotNull { bot -> (bot.handle ?: MentionRank.fold(bot.name)).takeIf { it.isNotEmpty() }?.let { it to bot } }
            .distinctBy { it.first }
            .mapIndexedNotNull { index, (tag, bot) -> MentionRank.rank(token.drop(1), tag, listOf(bot.name), "")?.let { Triple(it, index, tag to bot) } }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .map { it.third }
            .take(8)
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
fun MentionSuggestions(model: ChatModel, state: RoomState, draft: String, origin: String, roomId: String, roster: List<RosterAgent> = emptyList()) {
    val token = Mentions.token(draft) ?: return
    val people = Mentions.people(state, token)
    val bots = Mentions.bots(roster, token)
    val threads = Mentions.threads(state, token)
    if (people.isEmpty() && bots.isEmpty() && threads.isEmpty()) return
    // People and threads side by side, all one chip height (32), so a "# thread" is not shorter than a face.
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        for (email in people) {
            Row(
                Modifier.height(ControlSize.chip).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { model.setDraft(Mentions.insert(draft, Mentions.handle(state, email))) }
                    .padding(start = Spacing.xs, end = Spacing.md)
                    .testTag(A11y.Interactive.mention(email)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Avatar(email, state.displayName(email), size = AvatarSize.sm, photoVersion = state.avatars[email])
                Text(state.displayName(email), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            }
        }
        // chat.channel-bots: a bot by its own @handle, labelled Bot (web composer/model.ts `label: "Bot"`).
        for ((tag, bot) in bots) {
            Row(
                Modifier.height(ControlSize.chip).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { model.setDraft(Mentions.insert(draft, "@$tag ")) }
                    .padding(horizontal = Spacing.md)
                    .testTag("composer.mention.bot.$tag"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("@$tag", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.chat_bot_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for (epic in threads) {
            Box(
                Modifier.widthIn(max = 220.dp).height(ControlSize.chip).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { model.setDraft(Mentions.insert(draft, "$origin/b/$roomId?t=${epic.id} ")) }
                    .padding(horizontal = Spacing.md)
                    .testTag(A11y.Interactive.threadMention(epic.id)),
                contentAlignment = Alignment.Center,
            ) {
                Text("# ${epic.title}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** composer.attachments + composer.poll-create: the "+" menu (Fotos, Arquivos, Nova votação). */
@Composable
fun AttachButton(onPhotos: () -> Unit, onFiles: () -> Unit, onPoll: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.chat_attach)
    Box {
        // Inside the field (room-shell.phone-layout): 32, round, a 16 icon, no fill of its own; 48 tall to the finger.
        RoundControl(onClick = { open = true }, label = label, modifier = Modifier.testTag(A11y.Chat.ATTACH)) {
            Icon(painterResource(R.drawable.ic_chat_add), null, Modifier.size(cx.deco.android.core.ui.IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
            if (onPoll != null) DropdownMenuItem(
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
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ComposerLimits.MESSAGE_FILE_LIMIT)) { onPicked(it, true) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { onPicked(it, false) }
    return remember(photos, files) {
        Pickers(
            photos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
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
            // A 32 pill (ControlSize.chip) drawn in a row 48 tall, so its × takes 40 × 48 to the finger.
            val pill = MaterialTheme.colorScheme.surfaceVariant
            Row(
                Modifier.height(TouchSize.min)
                    .drawBehind {
                        val h = ControlSize.chip.toPx()
                        drawRoundRect(pill, topLeft = Offset(0f, (size.height - h) / 2), size = Size(size.width, h), cornerRadius = CornerRadius(h / 2))
                    }
                    .padding(start = Spacing.md + Spacing.xxs).testTag(A11y.Chat.attachment(file.id)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Icon(painterResource(if (file.type.startsWith("image/")) R.drawable.ic_chat_image else R.drawable.ic_chat_file), null, Modifier.size(IconSize.sm))
                Text(file.name, Modifier.widthIn(max = 120.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RoundControl(onClick = { onRemove(file.id) }, label = remove, size = AvatarSize.sm, width = ControlSize.iconButton) {
                    Icon(painterResource(R.drawable.ic_chat_close), null, Modifier.size(IconSize.sm))
                }
            }
        }
        if (ui.uploading > 0) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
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
    DecoSheet(onDismiss = onDismiss) {
        OutlinedTextField(
            query, { query = it },
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag(A11y.Chat.EMOJI_SEARCH),
            placeholder = { Text(stringResource(R.string.chat_emoji_search)) }, singleLine = true,
        )
        LazyVerticalGrid(GridCells.Adaptive(48.dp), Modifier.fillMaxWidth().height(360.dp).padding(8.dp)) {
            items(shown, key = { it }) { emoji ->
                Box(
                    Modifier.size(48.dp).clickable { onPick(emoji); close() }.testTag(A11y.Chat.emoji(emoji)),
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
    DecoSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                TextButton(onClick = { close() }) { Text(stringResource(R.string.chat_cancel)) }
                Button(
                    onClick = { onPost(question, options.filter { it.isNotBlank() }, multi); close() },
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
