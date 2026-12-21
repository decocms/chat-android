package cx.deco.android.features.chat

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.designsystem.DecoColors

/**
 * room-sidebar.draft-row (web InboxRow `data-inbox-draft`, RoomBarTitle `data-main-draft`): a thread with an unsent
 * draft on this device shows a pencil and "Rascunho: …" in place of its last line, the label in the warning color.
 */
object DraftMark {
    private const val PENCIL = "draft-pencil"

    /** The room's threads with a draft, but [open] (the thread on the screen), read again when a draft changes. */
    @Composable
    fun unsent(room: String, open: String?): Map<String, String> {
        val revision by Drafts.changes.collectAsStateWithLifecycle()
        return remember(revision, room, open) { Drafts.unsent(room, open) }
    }

    /** Appends the pencil (see [inline]), the bold "Rascunho:" in the warning color and the draft's line. */
    fun AnnotatedString.Builder.appendDraft(label: String, text: String, warning: androidx.compose.ui.graphics.Color = DecoColors.Light.warning) {
        appendInlineContent(PENCIL, "✎")
        withStyle(SpanStyle(color = warning, fontWeight = FontWeight.Medium)) { append("$label:") }
        append(" ")
        append(text)
    }

    /** The pencil of [appendDraft], 12 wide like the web's, for a Text's `inlineContent`. */
    val inline: Map<String, InlineTextContent> = mapOf(
        PENCIL to InlineTextContent(Placeholder(16.sp, 12.sp, PlaceholderVerticalAlign.TextCenter)) {
            Icon(
                painterResource(R.drawable.ic_chat_edit),
                contentDescription = null,
                tint = DecoColors.warning,
                modifier = Modifier.padding(end = 4.dp).size(12.dp),
            )
        },
    )

    /** The pencil after the room's name on the bar while a thread is open and main has a draft (web `mainDraft`). */
    @Composable
    fun MainPencil(modifier: Modifier = Modifier) {
        val label = stringResource(R.string.chat_draft_unsent)
        Icon(
            painterResource(R.drawable.ic_chat_edit),
            contentDescription = null,
            tint = DecoColors.warning,
            modifier = modifier.size(14.dp).semantics { contentDescription = label },
        )
    }
}
