package cx.deco.android.features.chat

import cx.deco.android.core.ui.IconSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.stripMarkdownForPreview
import cx.deco.android.designsystem.DecoColors

/** The words for a [ChatNotice]. */
@Composable
fun noticeText(notice: ChatNotice): String = when (notice) {
    ChatNotice.TooLong -> stringResource(R.string.chat_too_long, ChatModel.MAX_CHARS)
    ChatNotice.Offline -> stringResource(R.string.chat_offline)
    ChatNotice.Copied -> stringResource(R.string.chat_copied)
    ChatNotice.TooManyFiles -> stringResource(R.string.chat_too_many_files)
    is ChatNotice.TooBig -> stringResource(R.string.chat_too_big, notice.name, notice.mb)
    is ChatNotice.Forwarded -> stringResource(R.string.chat_forwarded, notice.room)
    is ChatNotice.CantOpen -> stringResource(R.string.chat_cant_open, notice.name)
    ChatNotice.NoDictation -> stringResource(R.string.chat_no_dictation)
    ChatNotice.MicBlocked -> stringResource(R.string.chat_mic_blocked)
    ChatNotice.DictationStopped -> stringResource(R.string.chat_dictation_stopped)
    is ChatNotice.Failed -> notice.reason
}

/** Slots the later parts of the composer fill (suggestions, attachments, extra buttons). */
class ComposerSlots(
    val above: @Composable () -> Unit = {},
    val leading: @Composable () -> Unit = {},
    val trailing: @Composable () -> Unit = {},
)

/**
 * The composer (composer.send, composer.limits, chat.reply, chat.edit,
 * chat.thinking, chat.thread-end). iOS: `RoomView.composerBody`.
 */
@Composable
fun Composer(
    model: ChatModel,
    ui: ChatUi,
    state: RoomState,
    thread: String,
    workers: List<String>,
    focus: FocusRequester,
    slots: ComposerSlots = ComposerSlots(),
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.labelMedium
    val epic: Epic? = state.epic(thread)
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (workers.isNotEmpty()) {
                // chat.thinking: who is on it right now.
                Row(Modifier.testTag(A11y.Interactive.WORKERS), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp)
                    Text(
                        if (workers.size == 1) stringResource(R.string.chat_working_one, workers[0]) else stringResource(R.string.chat_working_many, workers.joinToString(", ")),
                        style = small, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            slots.above()
            if (ui.madeThread != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.chat_thread_made), style = small, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { model.undoThread() }, modifier = Modifier.testTag(A11y.Chat.UNDO_THREAD)) { Text(stringResource(R.string.chat_undo)) }
                }
            }
            if (epic != null && epic.isDone) {
                // chat.thread-end: writing here reopens it.
                Text("✓ " + stringResource(R.string.chat_thread_end), Modifier.testTag(A11y.Chat.THREAD_END), style = small, color = muted)
            }
            ui.editing?.let { id ->
                Bar(
                    accent = RichColors.link,
                    title = stringResource(R.string.chat_editing),
                    text = stripMarkdownForPreview(state.message(id)?.text.orEmpty()),
                    close = stringResource(R.string.chat_cancel_edit),
                    tag = A11y.Chat.EDIT_BAR,
                ) { model.cancelEditing() }
            }
            ui.replyingTo?.let { id ->
                val original = state.message(id)
                Bar(
                    accent = DecoColors.brandGreen,
                    title = stringResource(R.string.chat_replying_to, original?.let { authorName(state, it) } ?: ""),
                    text = stripMarkdownForPreview(original?.text.orEmpty()),
                    close = stringResource(R.string.chat_cancel_reply),
                    tag = A11y.Chat.REPLY_BAR,
                ) { model.reply(null) }
            }
            if (ui.unconfirmed != null) {
                // system.unconfirmed: it may or may not have landed; the person checks.
                Row(Modifier.testTag(A11y.Chat.UNCONFIRMED), verticalAlignment = Alignment.CenterVertically) {
                    Text("⚠ " + stringResource(R.string.chat_unconfirmed), style = small, color = Color(0xFFC56E00), modifier = Modifier.weight(1f))
                    TextButton(onClick = { model.dismissUnconfirmed() }, modifier = Modifier.testTag(A11y.Chat.CHECKED)) { Text(stringResource(R.string.chat_checked)) }
                    TextButton(onClick = { model.resend() }, modifier = Modifier.testTag(A11y.Chat.RESEND)) { Text(stringResource(R.string.chat_resend)) }
                }
            }
            ui.sendError?.let {
                Text(noticeText(it), Modifier.testTag(A11y.Chat.SEND_ERROR), style = small, color = MaterialTheme.colorScheme.error)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                slots.leading()
                Row(
                    Modifier.weight(1f)
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
                        .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val draft = ui.draft(thread)
                    Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        if (draft.isEmpty()) {
                            Text(
                                epic?.let { stringResource(R.string.chat_write_in, it.title) } ?: stringResource(R.string.chat_placeholder),
                                style = MaterialTheme.typography.bodyLarge, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { model.setDraft(it, thread) },
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(A11y.Room.COMPOSER),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                            maxLines = 6,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                    }
                    slots.trailing()
                }
                val can = model.canSend
                val editing = ui.editing != null
                val label = stringResource(if (editing) R.string.chat_save_edit else R.string.chat_send)
                IconButton(
                    onClick = { model.send() },
                    enabled = can,
                    modifier = Modifier.size(40.dp)
                        .background(if (can) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        .semantics { contentDescription = label }
                        .testTag(A11y.Room.SEND),
                ) {
                    if (ui.sending) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            painterResource(if (editing) R.drawable.ic_chat_check else R.drawable.ic_chat_send), null,
                            tint = if (can) MaterialTheme.colorScheme.onPrimary else muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Bar(accent: Color, title: String, text: String, close: String, tag: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag(tag), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onClose, modifier = Modifier.size(32.dp).semantics { contentDescription = close }) {
            Icon(painterResource(R.drawable.ic_chat_close), null, Modifier.size(IconSize.md), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
