package cx.deco.android.features.chat

import cx.deco.android.features.onboarding.tourTarget
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.layout.layout
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.TouchSize
import cx.deco.android.core.ui.ControlSize
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.ripple
import cx.deco.android.designsystem.RoomColors
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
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
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.stripMarkdownForPreview

/** The words for a [ChatNotice]. */
@Composable
fun noticeText(notice: ChatNotice): String = when (notice) {
    ChatNotice.TooLong -> stringResource(R.string.chat_too_long, ChatModel.MAX_CHARS)
    ChatNotice.Copied -> stringResource(R.string.chat_copied)
    ChatNotice.TooManyFiles -> stringResource(R.string.chat_too_many_files)
    is ChatNotice.TooBig -> stringResource(R.string.chat_too_big, notice.name)
    is ChatNotice.FileEmpty -> stringResource(R.string.chat_file_empty, notice.name)
    ChatNotice.AttachmentsPending -> stringResource(R.string.chat_attachments_pending)
    ChatNotice.ReplyMissing -> stringResource(R.string.chat_reply_missing)
    is ChatNotice.Forwarded -> stringResource(R.string.chat_forwarded, notice.room)
    is ChatNotice.CantOpen -> stringResource(R.string.chat_cant_open, notice.name)
    ChatNotice.NoDictation -> stringResource(R.string.chat_no_dictation)
    ChatNotice.MicBlocked -> stringResource(R.string.chat_mic_blocked)
    ChatNotice.DictationStopped -> stringResource(R.string.chat_dictation_stopped)
    is ChatNotice.Said -> notice.text
    is ChatNotice.Warn -> stringResource(notice.warning.text)
    is ChatNotice.Refused -> stringResource(
        when (notice.why) {
            MessageRefusal.DeleteNotYours -> R.string.chat_refused_delete
            MessageRefusal.EditNotYours -> R.string.chat_refused_edit
            MessageRefusal.ThreadNotYours -> R.string.chat_refused_thread
            MessageRefusal.Gone -> R.string.chat_refused_gone
        },
    )
}

/** Slots the later parts of the composer fill (suggestions, attachments, extra buttons). */
class ComposerSlots(
    val above: @Composable () -> Unit = {},
    /** Inside the field, at its start: "+". */
    val leading: @Composable () -> Unit = {},
    /** Inside the field, before the last button: emoji. */
    val trailing: @Composable () -> Unit = {},
    /** The mic: the last button while there is nothing to send (send takes its place once there is). */
    val dictate: (@Composable () -> Unit)? = null,
)

/**
 * The composer (composer.send, composer.limits, chat.reply, chat.edit, chat.thread-end), shaped as the web's on a
 * phone (room-shell.phone-layout, `composer/shape.ts`): a strip of 12 at the sides, 4 above and 12 below on the
 * page's colour, holding one field with corner 24 on `muted`, no border (a 1 outline inside while focused). Its row
 * is at least 56 (6 at the sides, 12 above and below): "+", the text (17/24, grows to 160), emoji, and the mic, which
 * becomes send (black, white arrow) once there is something to send. Replying or editing is a strip on the
 * field's top. iOS: `RoomView.composerBody`. Who is working is a card at the chat's end (ChatPane).
 */
@Composable
fun Composer(
    model: ChatModel,
    ui: ChatUi,
    state: RoomState,
    thread: String,
    focus: FocusRequester,
    slots: ComposerSlots = ComposerSlots(),
    listening: Boolean = false,
    /** In place of the thread's own ("Fale com @claude…" in your Inbox, inbox.agent-off-composer). */
    placeholder: String? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.labelMedium
    val epic: Epic? = state.epic(thread)
    val longFileName = stringResource(R.string.chat_long_message_file)
    var focused by remember { mutableStateOf(false) }
    // chat.typing-indicator: leaving the chat screen with the field still focused is a typing.end too (web: on leave),
    // sent while the chat's scope still runs (ChatModel.onCleared comes after it is cancelled).
    DisposableEffect(model) { onDispose { model.typingStopped() } }
    val mentionColor = MaterialTheme.colorScheme.primary
    val mentionTint = remember(mentionColor) {
        VisualTransformation { text ->
            val annotated = buildAnnotatedString {
                append(text)
                Mentions.officialSpans(text.text).forEach { range ->
                    addStyle(SpanStyle(color = mentionColor, fontWeight = FontWeight.Medium), range.first, range.last + 1)
                }
            }
            TransformedText(annotated, OffsetMapping.Identity)
        }
    }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
            .padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide, top = RoomLayout.composerTop, bottom = RoomLayout.composerBottom),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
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
        ui.sendError?.let {
            Text(noticeText(it), Modifier.testTag(A11y.Chat.SEND_ERROR), style = small, color = MaterialTheme.colorScheme.error)
        }
        Box(Modifier.fillMaxWidth()) {
        val draft = ui.draft(thread)
        val editing = ui.editing != null
        ChatField(
            value = draft,
            onValueChange = { model.setDraft(it, thread) },
            placeholder = placeholder ?: epic?.let { stringResource(R.string.chat_write_in, it.title) } ?: stringResource(R.string.chat_placeholder),
            focus = focus,
            canSend = model.canSend,
            sending = ui.sending,
            onSend = { model.send(longFileName) },
            editing = editing,
            listening = listening,
            fieldModifier = Modifier.tourTarget("composer"),
            visualTransformation = mentionTint,
            // chat.typing-indicator: leaving the field is a typing.end (web: on blur).
            onFocusChanged = { now -> if (focused && !now) model.typingStopped(); focused = now },
            top = {
                ui.editing?.let { id ->
                    Bar(
                        title = stringResource(R.string.chat_editing),
                        text = stripMarkdownForPreview(state.message(id)?.text.orEmpty()),
                        close = stringResource(R.string.chat_cancel_edit),
                        tag = A11y.Chat.EDIT_BAR,
                    ) { model.cancelEditing() }
                }
                ui.replyingTo?.let { id ->
                    val original = state.message(id)
                    Bar(
                        title = stringResource(R.string.chat_replying_to, original?.let { authorName(state, it) } ?: ""),
                        text = stripMarkdownForPreview(original?.text.orEmpty()),
                        close = stringResource(R.string.chat_cancel_reply),
                        tag = A11y.Chat.REPLY_BAR,
                    ) { model.reply(null) }
                }
            },
            leading = slots.leading,
            trailing = slots.trailing,
            dictate = slots.dictate,
        )
            // chat.typing-indicator: "Ana está digitando…" just over the field, out of the layout (web TypingLine.svelte),
            // so the chat does not move when it shows or goes.
            model.typingLine(thread)?.let { line ->
                val text = when (line) {
                    is Typing.Line.One -> stringResource(R.string.chat_typing_one, line.name)
                    is Typing.Line.Two -> stringResource(R.string.chat_typing_two, line.a, line.b)
                    Typing.Line.Many -> stringResource(R.string.chat_typing_many)
                }
                Text(
                    text,
                    Modifier
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints.copy(minHeight = 0))
                            layout(placeable.width, 0) { placeable.place(0, -placeable.height - Spacing.xs.roundToPx()) }
                        }
                        .padding(start = Spacing.md)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xxs)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag(A11y.Room.TYPING),
                    style = small, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The composer's field (web composer/ChatField.svelte): one box with corner 24 on `muted`, no border (a 1 outline inside
 * while focused), its row at least 56: [leading] ("+"), the text (17/24, grows to 160), [trailing] (emoji), and the
 * mic ([dictate]), which becomes send (black, white arrow) once there is something to send. [top] is the strip on the
 * field's top (replying, editing). The room's [Composer] and "Nova thread" ([NewThreadLauncherSheet]) draw it.
 */
@Composable
fun ChatField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focus: FocusRequester,
    canSend: Boolean,
    sending: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    editing: Boolean = false,
    listening: Boolean = false,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onFocusChanged: (Boolean) -> Unit = {},
    fieldTag: String = A11y.Room.COMPOSER,
    sendTag: String = A11y.Room.SEND,
    top: @Composable () -> Unit = {},
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
    dictate: (@Composable () -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val dark = MaterialTheme.colorScheme.background.let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue } < 0.5f
    var focused by remember { mutableStateOf(false) }
    val field = RoundedCornerShape(RoomLayout.fieldCorner)
    Column(
        modifier.fillMaxWidth().clip(field).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, if (focused) RoomColors.input(dark) else Color.Transparent, field),
    ) {
        top()
        Row(
            // The controls are 48 tall to the finger (32 drawn), so 8 of the row's 12 above and below is theirs.
            Modifier.fillMaxWidth().heightIn(min = RoomLayout.fieldRow)
                .padding(horizontal = RoomLayout.fieldRowSide, vertical = RoomLayout.fieldRowVertical - TOUCH_SLACK),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xxs),
        ) {
            leading()
            // The text: 17/24 with 6 / 4 around it, so one line is as tall as a 32 control.
            Box(Modifier.weight(1f).padding(vertical = TOUCH_SLACK).heightIn(min = RoomLayout.fieldControl).padding(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                if (value.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().then(fieldModifier).heightIn(max = RoomLayout.fieldMax - Spacing.xs * 2)
                        .focusRequester(focus).onFocusChanged {
                            if (it.isFocused != focused) onFocusChanged(it.isFocused)
                            focused = it.isFocused
                        }.testTag(fieldTag),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                    visualTransformation = visualTransformation,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            trailing()
            if (dictate != null && (listening || (!canSend && !editing && !sending))) {
                dictate()
            } else {
                val label = stringResource(if (editing) R.string.chat_save_edit else R.string.chat_send)
                RoundControl(
                    onClick = onSend,
                    label = label,
                    modifier = Modifier.testTag(sendTag),
                    enabled = canSend,
                    background = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    if (sending) {
                        CircularProgressIndicator(Modifier.size(IconSize.sm), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            painterResource(if (editing) R.drawable.ic_chat_check else R.drawable.ic_chat_send), null,
                            Modifier.size(IconSize.sm),
                            tint = if (canSend) MaterialTheme.colorScheme.onPrimary else muted,
                        )
                    }
                }
            }
        }
    }
}

/** Replying to / editing: a strip on the field's top, the name in bold (12), a line of the text, × of 24. */
@Composable
private fun Bar(title: String, text: String, close: String, tag: String, onClose: () -> Unit) {
    Row(
        // The × (24) takes 48 × 40 to the finger: 4 of the 8 above is its, and its slot reaches the field's end.
        Modifier.fillMaxWidth().padding(start = Spacing.lg + Spacing.xs, top = Spacing.xs).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundControl(onClick = onClose, label = close, size = AvatarSize.sm, width = TouchSize.min, height = ControlSize.iconButton) {
            Icon(painterResource(R.drawable.ic_chat_close), null, Modifier.size(IconSize.sm), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What a 32 control in the field gives the finger above and below: (48 − 32) / 2. */
private val TOUCH_SLACK = (TouchSize.min - RoomLayout.fieldControl) / 2

/**
 * A round control drawn [size] (32 in the composer's field: +, emoji, mic, send; 24 for a strip's ×) that a finger
 * can still hit: its touch area is [width] × [height] (48 tall by default) around the drawn circle, so the layout
 * keeps the web's sizes. Where a row has no room for 48 across (the field's controls sit 2 apart), Compose extends
 * the touch to 48, the nearest control first.
 */
@Composable
internal fun RoundControl(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = RoomLayout.fieldControl,
    width: Dp = size,
    height: Dp = TouchSize.min,
    enabled: Boolean = true,
    background: Color = Color.Transparent,
    content: @Composable () -> Unit,
) {
    Box(
        modifier.size(width, height)
            .clickable(
                interactionSource = null,
                indication = ripple(bounded = false, radius = size / 2),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(background), contentAlignment = Alignment.Center) { content() }
    }
}
