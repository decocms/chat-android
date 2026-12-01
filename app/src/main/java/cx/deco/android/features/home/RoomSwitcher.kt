package cx.deco.android.features.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.designsystem.DecoColors

/**
 * navigation.room-switcher: Início, every room and your DMs, each with the
 * list's marks (unread, ✻ agent at work, ✋ waits), to jump without going
 * through the home. The open room ([current]) is marked. Web:
 * `app-navigation/RoomSwitcher.svelte` (a sheet from the top on the phone).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomSwitcher(current: String?, onDismiss: () -> Unit, onHome: () -> Unit, onOpen: (roomId: String) -> Unit) {
    val container = LocalAppContainer.current
    val state by container.me.state.collectAsStateWithLifecycle()
    val online by container.me.online.collectAsStateWithLifecycle()
    val me = state.me
    val (rooms, dms) = switcherRooms(me)
    val now = System.currentTimeMillis()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().testTag(A11y.Nav.SWITCHER)) {
            item(key = "home") {
                val waits = me?.waits?.size ?: 0
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onHome).padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag(A11y.Nav.SWITCHER_HOME),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_nav_home), contentDescription = null)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(R.string.nav_home),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (current == null) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    if (waits > 0) Text("✋ $waits", color = DecoColors.destructive, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            items(rooms, key = { it.id }) { book -> Entry(book.id, current, onOpen) { RoomRow(book, me, online, now) } }
            if (dms.isNotEmpty()) {
                item(key = "dms") {
                    Text(
                        stringResource(R.string.nav_dms),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(dms, key = { it.id }) { book -> Entry(book.id, current, onOpen) { RoomRow(book, me, online, now) } }
            }
        }
    }
}

@Composable
private fun Entry(id: String, current: String?, onOpen: (String) -> Unit, row: @Composable () -> Unit) {
    val here = id == current
    Row(
        Modifier.fillMaxWidth()
            .then(if (here) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier)
            .clickable { onOpen(id) }
            .testTag(A11y.Nav.switcherRoom(id)),
        horizontalArrangement = Arrangement.Start,
    ) { row() }
}
