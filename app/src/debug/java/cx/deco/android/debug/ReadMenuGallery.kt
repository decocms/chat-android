package cx.deco.android.debug

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.Me
import cx.deco.android.deco
import cx.deco.android.features.home.RoomMenu
import cx.deco.android.features.home.RoomRow
import cx.deco.android.features.home.ThreadInbox
import cx.deco.android.features.home.ThreadInboxRow
import cx.deco.android.features.room.ThreadCard
import cx.deco.android.features.room.ThreadCardInfo
import cx.deco.android.features.room.ThreadCardMenu

/**
 * A thread's menus and a room's menu with made-up data (`--es readmenu room|threads`), for deco.chat thread 04b8d09e
 * (Renomear thread, Marcar como lida / não lida): `room` = a read room's menu, open; `threads` = a bold and a plain
 * Threads row and thread card, their menus open on a long press (`inbox.item.*`, `room.threadCard.*`). No server.
 */
@Composable
fun ReadMenuGallery(activity: ComponentActivity, mode: String) {
    val now = 1_764_590_400_000.0
    val me = Me(email = "dex@deco.cx", name = "Dex")
    CompositionLocalProvider(LocalAppContainer provides activity.deco) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Gallery · menus ($mode)", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                HorizontalDivider()
                if (mode == "room") {
                    val read = Book("r1", "Produto", updatedAt = now - 180_000, lastHumanId = 9, readId = 9, lastByName = "Ana",
                        lastText = "Subi a nova versão do onboarding", tint = "purple", owner = "ana@deco.cx")
                    Box {
                        RoomRow(read, me, emptySet(), now.toLong())
                        RoomMenu(
                            book = read, me = me, expanded = true,
                            onDismiss = {}, onMarkRead = {}, onMarkUnread = {}, onEdit = {}, onArchive = {}, onLeave = {},
                            you = me.email,
                        )
                    }
                } else {
                    val bold = InboxThread(bookId = "r1", room = "Produto", thread = "t1", title = "Lançamento da v2", ts = now,
                        last = InboxThread.Last(id = 12, author = "ana@deco.cx", authorName = "Ana", text = "Pode revisar o texto?"))
                    val plain = InboxThread(bookId = "r1", room = "Produto", thread = "t2", title = "Onboarding novo", ts = now - 600_000,
                        last = InboxThread.Last(id = 8, author = "dex@deco.cx", authorName = "Dex", text = "Fechado."))
                    ThreadInboxRow(ThreadInbox.Row(bold, unread = true, badge = null, red = 1), me, onCopyLink = {}, onDismiss = {}, onDone = {}, onClick = {})
                    ThreadInboxRow(ThreadInbox.Row(plain, unread = false, badge = null), me, onCopyLink = {}, onDismiss = {}, onDone = {}, onClick = {})
                    HorizontalDivider()
                    for ((id, title, unread) in listOf(Triple("c1", "Lançamento da v2", true), Triple("c2", "Onboarding novo", false))) {
                        ThreadCard(
                            ThreadCardInfo(Epic(id, title = title, owner = "ana@deco.cx"), replies = 3, lastTs = now - 300_000),
                            onOpen = {},
                            modifier = Modifier.padding(horizontal = 16.dp).testTag("gallery.card.$id"),
                            menu = ThreadCardMenu(onCopyLink = {}, onDismiss = {}, onKill = null, onRename = {}, onRead = {}, unread = { unread }),
                        )
                    }
                }
            }
        }
    }
}
