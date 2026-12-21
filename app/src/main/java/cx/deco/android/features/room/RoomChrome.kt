package cx.deco.android.features.room

import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.IconSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.DecoColors

/** The four statuses a thread shows (room-sidebar.status). iOS: `StatusPill`. */
object ThreadStatus {
    val all = listOf("todo", "doing", "review", "done")

    fun label(status: String): Int = when (status) {
        "doing" -> R.string.status_doing
        "review" -> R.string.status_review
        "done" -> R.string.status_done
        "dismissed" -> R.string.status_dismissed
        else -> R.string.status_todo
    }

    fun icon(status: String): Int = when (status) {
        "doing" -> R.drawable.ic_room_half_circle
        "review" -> R.drawable.ic_room_alert_circle
        "done" -> R.drawable.ic_room_check_circle
        else -> R.drawable.ic_room_circle
    }

    @Composable
    fun color(status: String): Color = when (status) {
        "doing" -> DecoColors.link
        "review" -> DecoColors.warning
        "done" -> DecoColors.success
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
fun StatusPill(status: String, modifier: Modifier = Modifier) {
    val color = ThreadStatus.color(status)
    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(painterResource(ThreadStatus.icon(status)), contentDescription = null, tint = color, modifier = Modifier.size(IconSize.sm))
        Text(stringResource(ThreadStatus.label(status)), color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** room-shell.skeleton: the room's shape while it loads. iOS: `RoomSkeleton`. */
@Composable
fun RoomSkeleton(modifier: Modifier = Modifier) {
    val muted = cx.deco.android.designsystem.skeletonColor()
    val label = stringResource(R.string.room_loading)
    Column(
        modifier.fillMaxWidth().padding(16.dp).testTag(A11y.Room.SKELETON).semantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        listOf(220, 160, 260, 120, 200, 240).forEachIndexed { i, width ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(muted))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Bar(90.dp, 11.dp, muted)
                    Bar(width.dp, 13.dp, muted)
                    if (i % 2 == 0) Bar(140.dp, 13.dp, muted)
                }
            }
        }
    }
}

/** The threads list's shape while the room loads (the sidebar on a tablet). */
@Composable
fun ThreadsSkeleton(modifier: Modifier = Modifier) {
    val muted = cx.deco.android.designsystem.skeletonColor()
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Bar(140.dp, 16.dp, muted)
        Bar(220.dp, 28.dp, muted)
        listOf(180, 140, 200, 120).forEach { Bar(it.dp, 14.dp, muted) }
    }
}

@Composable
private fun Bar(width: Dp, height: Dp, color: Color) {
    Box(Modifier.width(width).height(height).clip(RoundedCornerShape(cx.deco.android.designsystem.Atoms.SKELETON_RADIUS)).background(color))
}

/**
 * room-shell.access-lost: removed from the room, or never had access. The
 * second offers "Verificar acesso novamente"; both go back to your rooms.
 */
@Composable
fun AccessLost(removed: Boolean, onRetry: () -> Unit, onHome: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp).testTag(A11y.Room.LOST),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_room_lock), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(if (removed) R.string.room_lost_removed else R.string.room_lost_no_access),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        if (!removed) {
            Button(onClick = onRetry, modifier = Modifier.testTag(A11y.Room.LOST_RETRY)) { Text(stringResource(R.string.room_lost_retry)) }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedButton(onClick = onHome, modifier = Modifier.testTag(A11y.Room.LOST_HOME)) { Text(stringResource(R.string.room_lost_home)) }
    }
}
