package cx.deco.android.features.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.designsystem.DecoButton

/**
 * navigation.rail-active (web SearchPalette with search.ts `only`, decocms/chat#1592): the search opened by the rail's
 * "Outras salas (N)". One group named like the chip, every room of [only] whose name has [query] (rail order, no cap,
 * no recents, no server search), each with "Ligar agent" (the room header's switch, `POST /api/books/:id/claude`) or
 * "✓ Ligado" once your agent is on there. A tap on the row opens the room.
 */
@Composable
internal fun RailOthers(me: Me?, query: String, only: List<String>, onOpenRoom: (String) -> Unit, onAgentOn: (Book) -> Unit) {
    val rooms = Rail.onlyRooms(me, query, only)
    LazyColumn(Modifier.fillMaxSize().testTag(A11y.Rail.OTHERS_LIST)) {
        item(key = "h:others") { SectionHeader(stringResource(R.string.rail_others, rooms.size)) }
        uniqueItems(rooms, key = { "o:" + it.id }) { book ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpenRoom(book.id) }.padding(horizontal = Spacing.screen, vertical = 8.dp)
                    .testTag(A11y.Home.row(book.id)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoomIcon(book, size = AvatarSize.row)
                Spacer(Modifier.width(12.dp))
                Text(
                    book.title.ifBlank { stringResource(R.string.home_untitled) },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                if (book.agentOn) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Text(stringResource(R.string.rail_agent_is_on), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    DecoButton.Base(
                        onClick = { onAgentOn(book) },
                        variant = DecoButton.Variant.Outline,
                        size = DecoButton.Size.Sm,
                        modifier = Modifier.testTag(A11y.Rail.agentOn(book.id)),
                    ) { Text(stringResource(R.string.rail_agent_on)) }
                }
            }
        }
    }
}
