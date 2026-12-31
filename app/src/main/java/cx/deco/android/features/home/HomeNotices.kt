package cx.deco.android.features.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Button
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import cx.deco.android.core.chat.CompanyRooms
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing

/**
 * What the phone home's notices draw (web HomePanel + Requests `cards limit company`, decocms/chat #1484, Gimenes
 * msgs 3404, 3405): [CARDS] cards at most, across your room invites, message requests and the rooms open to your
 * company, in that order. Invites and requests past the cap are [hidden] until "Ver todos (N)" ([all]); company rooms
 * get only the cards left, and the rest are behind "Salas da empresa · Ver todas (N)" ([companyRow]).
 */
data class HomeNoticesShown(
    val invites: List<Me.Invite>,
    val requests: List<Me.FriendRequest>,
    val company: List<CompanyRooms.Room>,
    /** Invites and requests not drawn: "Ver todos (N)" shows them in place. */
    val hidden: Int,
    /** More company rooms than the cards drawn: "Salas da empresa · Ver todas (N)" opens their list. */
    val companyRow: Boolean,
) {
    companion object {
        const val CARDS = 2

        fun of(invites: List<Me.Invite>, requests: List<Me.FriendRequest>, company: List<CompanyRooms.Room>, all: Boolean): HomeNoticesShown {
            val asks = invites.size + requests.size
            val firstInvites = if (all) invites else invites.take(CARDS)
            val firstRequests = if (all) requests else requests.take((CARDS - firstInvites.size).coerceAtLeast(0))
            // New first (web: sort by `new`); company rooms take only the cards the invites and requests left.
            val companyCards = company.sortedByDescending { it.new == true }.take((CARDS - asks).coerceAtLeast(0))
            return HomeNoticesShown(
                invites = firstInvites,
                requests = firstRequests,
                company = companyCards,
                hidden = asks - firstInvites.size - firstRequests.size,
                companyRow = company.size > companyCards.size,
            )
        }
    }
}

/**
 * The notices under the home's search: compact one-line cards (web Requests `cards`, decocms/chat #1485, Gimenes msg
 * 3410): the room or the face, the name and one line, a small ✕ (Recusar; none on a company room) and a compact
 * Entrar/Aceitar, 32 tall in a 48 touch area. Draws nothing when there is nothing.
 */
@Composable
fun HomeNotices(
    me: Me?,
    company: List<CompanyRooms.Room>,
    onInvite: (roomId: String, yes: Boolean) -> Unit,
    onAccept: (email: String) -> Unit,
    onDecline: (email: String) -> Unit,
    onJoinCompany: (roomId: String) -> Unit,
    onCompanyList: () -> Unit,
) {
    var all by rememberSaveable { mutableStateOf(false) }
    val invites = me?.invites.orEmpty()
    val requests = me?.requests.orEmpty()
    val shown = HomeNoticesShown.of(invites, requests, company, all)
    if (shown.invites.isEmpty() && shown.requests.isEmpty() && shown.company.isEmpty() && !shown.companyRow) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm).testTag(A11y.Home.NOTICES),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        shown.invites.forEach { invite ->
            NoticeCard(
                cover = { RoomIcon(invite.bookId, invite.title, invite.icon, null, size = AvatarSize.list) },
                title = invite.title,
                line = stringResource(R.string.home_invite_from, invite.inviterName ?: invite.inviter),
                yes = stringResource(R.string.company_join),
                onYes = { onInvite(invite.bookId, true) },
                onNo = { onInvite(invite.bookId, false) },
                tag = A11y.Home.invite(invite.bookId),
                yesTag = A11y.Home.inviteJoin(invite.bookId),
                noTag = A11y.Home.inviteDecline(invite.bookId),
            )
        }
        shown.requests.forEach { request ->
            NoticeCard(
                cover = { Avatar(request.email, request.name ?: request.email, size = AvatarSize.list, photoVersion = request.avatar) },
                title = request.name ?: request.email,
                line = request.msg ?: stringResource(R.string.home_wants_to_talk),
                yes = stringResource(R.string.home_accept),
                onYes = { onAccept(request.email) },
                onNo = { onDecline(request.email) },
                tag = A11y.Home.request(request.email),
                yesTag = A11y.Home.accept(request.email),
                noTag = A11y.Home.decline(request.email),
            )
        }
        shown.company.forEach { room ->
            NoticeCard(
                // Not your room yet, but a company room's icon loads for its domain (decocms/chat#1570).
                cover = { RoomIcon(room.id, room.title, room.icon, null, size = AvatarSize.list) },
                title = room.title,
                line = pluralStringResource(R.plurals.company_people, room.people, room.people),
                yes = stringResource(R.string.company_join),
                onYes = { onJoinCompany(room.id) },
                onNo = null,
                tag = A11y.Home.companyCard(room.id),
                yesTag = A11y.Home.join(room.id),
                noTag = null,
            )
        }
        if (shown.hidden > 0) {
            TextButton(
                onClick = { all = true },
                modifier = Modifier.fillMaxWidth().height(ControlSize.button).testTag(A11y.Home.NOTICES_ALL),
            ) { Text(stringResource(R.string.home_requests_all, invites.size + requests.size), fontWeight = FontWeight.Medium) }
        }
        if (shown.companyRow) CompanyRow(company.size, onCompanyList)
    }
}

@Composable
private fun NoticeCard(
    cover: @Composable () -> Unit,
    title: String,
    line: String,
    yes: String,
    onYes: () -> Unit,
    onNo: (() -> Unit)?,
    tag: String,
    yesTag: String,
    noTag: String?,
) {
    Surface(
        shape = Radius.cardShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    ) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(start = Spacing.lg, end = Spacing.md, top = Spacing.md, bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            cover()
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onNo != null) {
                // A small ✕ (32) in a 48 touch area: IconButton's own minimum.
                IconButton(onClick = onNo, modifier = Modifier.size(NoticeLayout.answer).minimumInteractiveComponentSize().then(noTag?.let { Modifier.testTag(it) } ?: Modifier)) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.home_decline),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(IconSize.sm),
                    )
                }
            }
            // A compact Entrar/Aceitar, 32 tall; minimumInteractiveComponentSize keeps its touch area at 48.
            Button(
                onClick = onYes,
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.minimumInteractiveComponentSize().height(NoticeLayout.answer)
                    .defaultMinSize(minWidth = 1.dp, minHeight = NoticeLayout.answer).testTag(yesTag),
            ) { Text(yes, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** "Salas da empresa · Ver todas (N)": the old company button, now a row of the notices; opens their list. */
@Composable
private fun CompanyRow(count: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.md)).clickable(onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm).testTag(A11y.Home.COMPANY_ROW),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(AvatarSize.list).clip(RoundedCornerShape(Radius.md)),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_nav_company), contentDescription = null, modifier = Modifier.size(IconSize.md)) }
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.home_company), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(
                stringResource(R.string.home_company_all, count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Icon(
            painterResource(R.drawable.ic_files_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(IconSize.sm),
        )
    }
}

private object NoticeLayout {
    /** The compact answers' height (web `h-8`, msg 3410). */
    val answer = 32.dp
}
