package cx.deco.android.features.room

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.ONLINE
import cx.deco.android.core.ui.RelativeTime

/** What a thread card says (room-sidebar.thread-cards): pure, for the timeline and tests. */
data class ThreadCardInfo(val epic: Epic, val replies: Int, val lastTs: Double?) {
    companion object {
        /** The thread made from [messageId], if any. */
        fun of(state: RoomState, messageId: Long): ThreadCardInfo? {
            val epic = state.epics.firstOrNull { it.fromMsg == messageId && !it.archived } ?: return null
            val loaded = state.messages(epic.id)
            return ThreadCardInfo(epic, state.counts[epic.id] ?: loaded.size, loaded.lastOrNull()?.ts)
        }
    }
}

/**
 * The card under a message that became a thread: its title, "d/n tarefas",
 * replies and when the last one was, "✓ concluído" when done. A tap opens it.
 * For `features/chat`'s timeline: `ThreadCardInfo.of(state, message.id)?.let
 * { ThreadCard(it, onOpen = { session.open(it.epic.id) }) }`. iOS: MessageRow's thread card.
 */
@Composable
fun ThreadCard(info: ThreadCardInfo, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val epic = info.epic
    Column(
        modifier
            .widthIn(max = 420.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(A11y.Room.threadCard(epic.id)),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(R.drawable.ic_room_threads), contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(epic.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val parts = buildList {
            if (epic.tasks.isNotEmpty()) add(stringResource(R.string.room_tasks_count, epic.tasksDone, epic.tasks.size))
            add(pluralStringResource(R.plurals.thread_card_replies, info.replies, info.replies))
            info.lastTs?.let { add(RelativeTime.relative(it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (epic.isDone) Text(stringResource(R.string.thread_card_done), style = MaterialTheme.typography.bodySmall, color = ONLINE)
        }
    }
}
