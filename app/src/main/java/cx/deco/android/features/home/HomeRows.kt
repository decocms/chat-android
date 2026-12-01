package cx.deco.android.features.home

import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.AvatarSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.SearchResult
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.designsystem.DecoColors

/**
 * A room or DM in the list (home.chat-list): face or icon, name, who wrote
 * last and what, when, and its marks — unread, waiting on you, an agent at work.
 * iOS: `RoomRow` in `App/Features/Home/HomeRows.swift`.
 */
@Composable
fun RoomRow(book: Book, me: Me?, online: Set<String>, nowMs: Long, modifier: Modifier = Modifier) {
    val you = stringResource(R.string.home_you)
    val title = roomTitle(book, me, you).ifBlank { stringResource(R.string.home_untitled) }
    val unread = book.unread != Book.Unread.None
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val waits = me?.waitCount(book.id) ?: 0
    Row(
        modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            if (book.isDM && me != null) {
                val peer = book.peer(me.email) ?: me.email
                val isOnline = peer in online
                // dms.list: the face with its online / offline dot.
                Avatar(
                    peer, title,
                    Modifier.testTag(if (isOnline) A11y.Home.online(book.id) else A11y.Home.offline(book.id)),
                    size = AvatarSize.row,
                    photoVersion = book.peerAvatar ?: if (peer == me.email) me.avatar else null,
                    online = isOnline,
                )
            } else {
                RoomIcon(book, size = AvatarSize.row)
            }
            // inbox.wait-badges: the red number of what waits on you here, on the face (web WaitBadge).
            if (waits > 0) WaitBadge(waits, Modifier.align(Alignment.TopEnd).testTag(A11y.Home.waits(book.id)))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                // With news the time takes the badge's colour (web ChatRowEnd).
                Text(
                    RelativeTime.listTime(book.updatedAt),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (unread) unreadColor() else muted,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val busy = book.isBusy(nowMs)
                if (busy) {
                    // navigation.room-badges: an agent is working here.
                    val label = stringResource(R.string.home_agent_working)
                    Text(
                        "✻",
                        color = if (isSystemInDarkTheme()) DecoColors.Dark.brandGreenText else DecoColors.Light.brandGreenText,
                        modifier = Modifier.testTag(A11y.Home.busy(book.id)).semantics { contentDescription = label },
                    )
                }
                CallMark(book)
                // The second line: who is in the call, else that an agent works here, else the last message (web ChatList).
                val call = book.callNames
                Text(
                    when {
                        call.isNotEmpty() -> stringResource(R.string.nav_in_call, callLine(call, stringResource(R.string.nav_more_people)))
                        busy -> stringResource(R.string.nav_agent_working_line)
                        else -> book.preview(me?.email.orEmpty(), stringResource(R.string.home_you_lower)).orEmpty()
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag(A11y.Home.preview(book.id)),
                )
                Marks(book, mentions = me?.waits.orEmpty().any { it.bookId == book.id && it.ref.startsWith("m") })
            }
        }
    }
}

/** "Ana, Bia, Caio, Duda +2": the first four names (web `callText`). */
fun callLine(names: List<String>, more: String): String =
    names.take(4).joinToString(", ") + if (names.size > 4) " " + more.format(names.size - 4) else ""

/** The unread badge's colour: the web's `--vb-brand-purple-text` (the @mention's colour in the chat). */
@Composable
fun unreadColor(): Color = if (isSystemInDarkTheme()) Color(0xFFA595FF) else Color(0xFF6A58D6)

/** The red number of what waits on you, on a room's face (web WaitBadge). */
@Composable
fun WaitBadge(count: Int, modifier: Modifier = Modifier) {
    val label = pluralStringResource(R.plurals.home_waits_cd, count, count)
    Text(
        if (count > 99) "99+" else count.toString(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = Color.White,
        textAlign = TextAlign.Center,
        modifier = modifier
            .offset(x = 4.dp, y = (-4).dp)
            .clip(CircleShape)
            .background(DecoColors.destructive)
            .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
            .widthIn(min = 20.dp)
            .padding(horizontal = 5.dp, vertical = 1.dp)
            .semantics { contentDescription = label },
    )
}

/** navigation.room-badges: a call is on in the room (a green speaker; its description says who). */
@Composable
fun CallMark(book: Book) {
    val call = book.callNames
    if (book.inCall == null) return
    val label = if (call.isEmpty()) stringResource(R.string.nav_call_on) else stringResource(R.string.nav_call_cd, call.joinToString(", "))
    Icon(
        painterResource(R.drawable.ic_nav_call),
        contentDescription = label,
        tint = if (isSystemInDarkTheme()) DecoColors.Dark.brandGreenText else DecoColors.Light.brandGreenText,
        modifier = Modifier.size(16.dp).testTag(A11y.Nav.call(book.id)),
    )
}

/** The end of the row (web ChatRowEnd): "@" when something asks you here, then the unread count (a dot when only agents wrote). */
@Composable
private fun Marks(book: Book, mentions: Boolean) {
    val color = unreadColor()
    if (mentions) {
        val label = stringResource(R.string.nav_mentions_you)
        Text(
            "@",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.background,
            textAlign = TextAlign.Center,
            modifier = Modifier.size(20.dp).clip(CircleShape).background(color).testTag(A11y.Nav.mention(book.id))
                .semantics { contentDescription = label },
        )
    }
    when (val unread = book.unread) {
        Book.Unread.None -> Unit
        is Book.Unread.Human -> {
            val label = pluralStringResource(R.plurals.nav_unread_cd, unread.count.toInt().coerceAtMost(999), unread.count.toInt())
            Text(
                if (unread.count > 99) "99+" else unread.count.toString(),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.background,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(color)
                    .widthIn(min = 20.dp)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
                    .testTag(A11y.Home.unread(book.id))
                    .semantics { contentDescription = label },
            )
        }
        Book.Unread.Agent -> {
            val label = stringResource(R.string.nav_new_agent)
            Box(
                Modifier.padding(5.dp).size(10.dp).clip(CircleShape).background(color).testTag(A11y.Home.unread(book.id))
                    .semantics { contentDescription = label },
            )
        }
    }
}

/** Someone outside your rooms wrote to you (dms.requests): Aceitar / Recusar. */
@Composable
fun RequestRow(request: Me.FriendRequest, onAccept: () -> Unit, onDecline: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp).testTag(A11y.Home.request(request.email)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(request.email, request.name ?: request.email, size = AvatarSize.row, photoVersion = request.avatar)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(request.name ?: request.email, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                request.msg ?: stringResource(R.string.home_wants_to_talk),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Button(onClick = onAccept, modifier = Modifier.testTag(A11y.Home.accept(request.email)), contentPadding = SMALL) {
            Text(stringResource(R.string.home_accept))
        }
        Spacer(Modifier.width(6.dp))
        OutlinedButton(onClick = onDecline, modifier = Modifier.testTag(A11y.Home.decline(request.email)), contentPadding = SMALL) {
            Text(stringResource(R.string.home_decline))
        }
    }
}

/** A room invite waiting on you; opening it lets the room's gate answer it. */
@Composable
fun InviteRow(invite: Me.Invite, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = Spacing.screen, vertical = 8.dp).testTag(A11y.Home.invite(invite.bookId)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(Radius.cardShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Text("✉", fontSize = 20.sp) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(invite.title, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.home_invite_from, invite.inviterName ?: invite.inviter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A request you sent, still unanswered or declined. */
@Composable
fun SentRow(sent: Me.SentRequest) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp).testTag(A11y.Home.sent(sent.email)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(sent.email, sent.email, size = AvatarSize.row)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(sent.email, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (sent.declined == true) R.string.home_sent_declined else R.string.home_sent_waiting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun SearchThreadRow(thread: SearchResult.Thread, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = Spacing.screen, vertical = 8.dp).testTag(A11y.Home.searchThread(thread.id))) {
        Text(thread.title)
        Text(thread.room, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SearchMessageRow(hit: SearchResult.Hit, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = Spacing.screen, vertical = 8.dp).testTag(A11y.Home.searchMessage(hit.id))) {
        Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            "${hit.room} · ${hit.topic ?: stringResource(R.string.home_main_thread)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The swipe-to-read colour (iOS 0x216BF2). */
val MARK_READ = Color(0xFF216BF2)

internal val SMALL = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
