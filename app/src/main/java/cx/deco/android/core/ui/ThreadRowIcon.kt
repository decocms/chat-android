package cx.deco.android.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.chat.MAIN_THREAD
import kotlin.math.roundToInt

/**
 * The rules of a thread row's icon (navigation.sidebar-box, room-sidebar.thread-row; web room-sidebar/ThreadRow.svelte
 * `data-row-icon="thread"`, decocms/chat#1784): a room's thread is 50/50 on the diagonal, the room top left and the
 * person who opened it bottom right, in the room's list and in the Inbox alike. Pure (iOS `ThreadIcon`).
 */
object ThreadIcon {
    /** Each half's side in a row's icon of [slot]: the web's phone row is 26 in 40. The rows here keep their own slot. */
    fun half(slot: Dp): Dp = (slot.value * 26 / 40).roundToInt().dp

    /** The room's corner: web `rounded-md`, 8 on 26. */
    fun corner(slot: Dp): Dp = half(slot) * (8f / 26)

    /** web `ring-2`: the opener's ring, in the row's own fill. */
    val ring = 2.dp

    /**
     * Whose face it is: the thread's owner, else its first message's author. An agent's thread shows its person (an
     * agent's `author` is the person it works for). Null: nobody known.
     */
    fun opener(owner: String?, first: String? = null): String? = listOf(owner, first).firstOrNull { !it.isNullOrEmpty() }

    /** A whole avatar only in a DM and for a message in a room's main; every other row is a room's thread. */
    fun isSplit(thread: String, dm: Boolean): Boolean = !dm && thread != MAIN_THREAD
}

/**
 * A room's thread in a list: the room (a rounded square) top left and, over it, the person who opened the thread,
 * ringed in the row's fill ([ring]). [email] null: nobody known (web Avatar.svelte `nobody`). Nothing for TalkBack:
 * the row says its thread.
 */
@Composable
fun ThreadRowIcon(
    roomId: String,
    roomTitle: String,
    roomIcon: Double?,
    email: String?,
    name: String,
    photoVersion: Double?,
    modifier: Modifier = Modifier,
    size: Dp = AvatarSize.row,
    ring: Color = MaterialTheme.colorScheme.background,
) {
    val half = ThreadIcon.half(size)
    Box(modifier.size(size)) {
        RoomIcon(roomId, roomTitle, roomIcon, tint = null, size = half, corner = ThreadIcon.corner(size))
        Box(
            Modifier.align(Alignment.BottomEnd).size(half)
                .drawBehind { drawCircle(ring, radius = this.size.minDimension / 2 + ThreadIcon.ring.toPx()) },
            contentAlignment = Alignment.Center,
        ) {
            if (email != null) {
                Avatar(email, name, size = half, photoVersion = photoVersion)
            } else {
                Box(
                    Modifier.size(half).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_face_nobody), contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(half * 0.6f),
                    )
                }
            }
        }
    }
}
