package cx.deco.android.features.home

import cx.deco.android.navigation.AppLink
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.AvatarSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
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
import cx.deco.android.core.ui.GroupAvatar
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.RoomColors
import cx.deco.android.designsystem.decoDark
import cx.deco.android.core.ui.BadgeSize
import cx.deco.android.core.ui.DecoBadge
import cx.deco.android.core.ui.IconSize

/**
 * A room or DM in the list (home.chat-list): face or icon, name, who wrote
 * last and what, when, and its marks — unread, waiting on you, an agent at work.
 * iOS: `RoomRow` in `App/Features/Home/HomeRows.swift`.
 */
/** dms.group: a group's first two other people (web `group.others`), with their picture's version when you know it. */
fun groupFaces(book: Book, me: Me): List<Pair<String, Double?>> =
    book.members.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() && !it.equals(me.email, ignoreCase = true) }
        .distinct().take(2).map { email -> email to me.people.firstOrNull { it.email.equals(email, ignoreCase = true) }?.avatar }

@Composable
fun RoomRow(book: Book, me: Me?, online: Set<String>, nowMs: Long, modifier: Modifier = Modifier) {
    val you = stringResource(R.string.home_you)
    val title = roomTitle(book, me, you).ifBlank { stringResource(R.string.home_untitled) }
    // Bold is the row's unread (web roomRows `unread`, decocms/chat#1517): its red number or news, never a wait alone.
    val unread = roomUnread(me, book)
    // Only agents wrote: no mark, the title's bold says it (web waits/badge.ts) and a screen reader hears it there.
    val agentNews = stringResource(R.string.nav_new_agent).takeIf { book.unread == Book.Unread.Agent }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val waits = me?.waitCount(book.id) ?: 0
    Row(
        modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            // chat's conversation (the Inbox's row since decocms/chat #1460): chat's mark, not the "ai" member's face.
            if (book.isDM && me != null && !book.isOfficialChat) {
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
            } else if (book.group && me != null) {
                // dms.group: the first two other people on a diagonal (web ConversationRow `kind: "group"`).
                GroupAvatar(groupFaces(book, me), title, size = AvatarSize.row)
            } else {
                RoomIcon(book, size = AvatarSize.row)
            }
            // inbox.wait-badges: the red number of what waits on you here, on the face (web WaitBadge).
            if (waits > 0) WaitBadge(waits, Modifier.align(Alignment.TopEnd).testTag(A11y.Home.waits(book.id)), onFace = true)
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
                    modifier = Modifier.weight(1f).semantics { agentNews?.let { stateDescription = it } },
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
                        color = if (decoDark()) DecoColors.Dark.brandGreenText else DecoColors.Light.brandGreenText,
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
fun unreadColor(): Color = RoomColors.brandPurpleText(decoDark())

/**
 * The red number of what waits on you (web WaitBadge → Count): ringed in the background colour when it sits on a
 * room's face ([onFace]: lifted to the face's corner), plain when it sits in a row.
 */
@Composable
fun WaitBadge(count: Int, modifier: Modifier = Modifier, onFace: Boolean = false) {
    val label = pluralStringResource(R.plurals.home_waits_cd, count, count)
    DecoBadge(
        count,
        DecoColors.destructive,
        if (onFace) modifier.offset(x = 6.dp, y = (-6).dp) else modifier,
        size = BadgeSize.sm,
        ring = if (onFace) MaterialTheme.colorScheme.background else null,
        description = label,
        mono = true,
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
        tint = if (decoDark()) DecoColors.Dark.brandGreenText else DecoColors.Light.brandGreenText,
        modifier = Modifier.size(IconSize.sm).testTag(A11y.Nav.call(book.id)),
    )
}

/** The end of the row (web ChatRowEnd): "@" when something asks you here, then the unread count ([badge]). */
@Composable
private fun Marks(book: Book, mentions: Boolean) {
    val color = unreadColor()
    if (mentions) {
        val label = stringResource(R.string.nav_mentions_you)
        // web: the badge's 20 circle, "@" a little larger and bold.
        DecoBadge(
            "@",
            color,
            Modifier.testTag(A11y.Nav.mention(book.id)),
            contentColor = MaterialTheme.colorScheme.background,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            description = label,
        )
    }
    book.unread.badge?.let { count ->
        val label = pluralStringResource(R.plurals.nav_unread_cd, count.toInt().coerceAtMost(999), count.toInt())
        DecoBadge(
            count,
            color,
            Modifier.testTag(A11y.Home.unread(book.id)),
            contentColor = MaterialTheme.colorScheme.background,
            description = label,
        )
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

/**
 * A search result row: web SearchPalette's `commandItemVariants({ size: "lg" })` (ds.command), inset so its text lines
 * up with the list's ([Spacing.screen]).
 */
@Composable
private fun SearchRow(onOpen: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    cx.deco.android.designsystem.CommandItem(
        onClick = onOpen,
        modifier = Modifier.padding(horizontal = Spacing.screen - cx.deco.android.designsystem.CommandTokens.LG_PADDING_X).then(modifier),
        size = cx.deco.android.designsystem.CommandTokens.Size.Lg,
    ) {
        Column(Modifier.weight(1f)) { content() }
    }
}

@Composable
fun SearchThreadRow(thread: SearchResult.Thread, onOpen: () -> Unit) {
    SearchRow(onOpen, Modifier.testTag(A11y.Home.searchThread(thread.id))) {
        Text(thread.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(thread.room, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * navigation.search-paste-link: a pasted link's row, named by what this device knows (web SearchPalette `linkRow`): the
 * room's name and "Abrir este link", or the link itself when the room is not in your list.
 */
@Composable
fun SearchLinkRow(target: AppLink.Room, me: Me?, onOpen: () -> Unit) {
    val book = me?.books?.find { it.id == target.roomId }
    val open = stringResource(R.string.home_search_open_link)
    val title = book?.let { roomTitle(it, me, stringResource(R.string.home_you)).ifBlank { stringResource(R.string.home_untitled) } } ?: open
    val detail = if (book != null) open else "/b/${target.roomId}" + target.thread?.let { "?t=$it" }.orEmpty()
    SearchRow(onOpen, Modifier.testTag(A11y.Home.SEARCH_LINK)) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SearchMessageRow(hit: SearchResult.Hit, onOpen: () -> Unit) {
    SearchRow(onOpen, Modifier.testTag(A11y.Home.searchMessage(hit.id))) {
        Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            "${hit.room} · ${hit.topic ?: stringResource(R.string.home_main_thread)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The swipe-to-read colour (iOS 0x216BF2). */
val MARK_READ = DecoColors.link

internal val SMALL = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
