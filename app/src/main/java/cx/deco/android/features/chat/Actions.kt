package cx.deco.android.features.chat

import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.TouchSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import cx.deco.android.designsystem.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.designsystem.DecoSheet
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.MessageVersion
import cx.deco.android.core.chat.RoomState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "🎉", "👀", "✅")

/** One entry of the long-press sheet. */
data class MessageAction(val icon: Int, val label: Int, val tag: String, val destructive: Boolean = false, val run: () -> Unit)

/**
 * chat.message-actions: what a long press offers — react, reply, copy text or
 * link, make a thread, select, forward, history, edit and delete (yours).
 * iOS: `MessageRow.contextMenu`; the phone web's drawer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageActionsSheet(
    message: Message,
    actions: List<MessageAction>,
    onReact: (String) -> Unit,
    onMoreEmoji: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    DecoSheet(onDismiss = onDismiss, modifier = Modifier.testTag(A11y.Chat.ACTIONS)) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Row(
                // Seven 48s and this padding fit a 360 dp phone (7 × 48 + 2 × 12 = 360).
                Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (emoji in QUICK_REACTIONS) {
                    Box(
                        Modifier.size(TouchSize.min).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                            .clickable { onReact(emoji); close() }.testTag(A11y.Chat.quickReaction(emoji)),
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 22.sp) }
                }
                if (onMoreEmoji != null) {
                    val more = stringResource(R.string.chat_more_emoji)
                    Box(
                        Modifier.size(TouchSize.min).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                            .clickable { onMoreEmoji() }.semantics { contentDescription = more },
                        contentAlignment = Alignment.Center,
                    ) { Icon(painterResource(R.drawable.ic_chat_emoji), null) }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            for (action in actions) {
                val color = if (action.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                Row(
                    Modifier.fillMaxWidth().clickable { close(action.run) }.padding(horizontal = 20.dp, vertical = 14.dp).testTag(action.tag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(painterResource(action.icon), null, tint = color)
                    Text(stringResource(action.label), color = color, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** chat.delete: "Apagar mensagem?" confirmed leaves "Mensagem apagada". */
@Composable
fun DeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_delete_title)) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }, modifier = Modifier.testTag(A11y.Chat.CONFIRM_DELETE)) {
                Text(stringResource(R.string.chat_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_cancel)) } },
    )
}

/** chat.history: a message's earlier versions (the room owner only). A [DecoSheet]: it slides away, as every sheet. */
@Composable
fun HistorySheet(versions: List<MessageVersion>, state: RoomState, onDismiss: () -> Unit) {
    val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    DecoSheet(onDismiss = onDismiss, modifier = Modifier.testTag(A11y.Interactive.HISTORY)) {
        Text(
            stringResource(R.string.chat_history_title),
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            if (versions.isEmpty()) {
                item { Text(stringResource(R.string.chat_history_empty), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(versions) { version ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(if (version.kind == "delete") R.string.chat_history_deleted else R.string.chat_history_edited),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                    )
                    Text(version.text.ifEmpty { "—" }, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${state.displayName(version.by)} · ${format.format(Instant.ofEpochMilli(version.ts.toLong()).atZone(ZoneId.systemDefault()))}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = Color.Transparent)
            }
        }
    }
}
