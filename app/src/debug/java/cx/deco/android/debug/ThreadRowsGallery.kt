package cx.deco.android.debug

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.core.ui.StateBadge
import cx.deco.android.deco
import cx.deco.android.features.home.ThreadInbox
import cx.deco.android.features.home.ThreadInboxRow
import cx.deco.android.features.room.EpicPanelRow
import cx.deco.android.features.room.EpicRow
import cx.deco.android.features.room.PhoneThreads
import cx.deco.android.features.room.RoomShell
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * A thread row's 50/50 icon (navigation.sidebar-box) in each of its states with made-up data (`--es threadRows
 * inbox|room|sidebar`): the Inbox, a room's list on a phone and the wide sidebar's; unread, open, done, long names, an
 * agent's thread, nobody known, a DM and a message in main. A picture (a room's or a person's) is a plain colour. No
 * server.
 */
@Composable
fun ThreadRowsGallery(mode: String) {
    val context = LocalContext.current
    CompositionLocalProvider(LocalAppContainer provides context.deco, LocalChatOrigin provides "https://example.invalid/".toHttpUrl()) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
                when (mode) {
                    "inbox" -> InboxRows()
                    "sidebar" -> Column(Modifier.width(RoomShell.SIDEBAR_DP.dp)) { RoomRows(wide = true) }
                    else -> RoomRows(wide = false)
                }
            }
        }
    }
}

/** Every picture is a plain colour, a room's blue and a person's orange: called before [ThreadRowsGallery] draws. */
@OptIn(DelicateCoilApi::class)
fun plainPictures(context: Context) = SingletonImageLoader.setUnsafe(
    ImageLoader.Builder(context).components {
        add(Interceptor { chain ->
            val room = "/icon" in chain.request.data.toString()
            SuccessResult(ColorImage(if (room) 0xFF2B8AD9.toInt() else 0xFFE07B3A.toInt(), 200, 200), chain.request, DataSource.MEMORY)
        })
    }.build(),
)

private const val NOW = 1_764_590_400_000.0
private const val LONG = "Um título de thread comprido demais para caber numa linha só do telefone"

@Composable
private fun InboxRows() {
    val me = Me(
        email = "dex@deco.cx", name = "Dex",
        books = listOf(
            Book("r1", "Lançamento da loja nova com um nome comprido", updatedAt = NOW, icon = 1.0),
            Book("r2", "Ação Comercial", updatedAt = NOW),
            Book("d1", "x", updatedAt = NOW, dm = true),
        ),
        people = listOf(Me.Person("ana@deco.cx", "Ana", avatar = 1.0)),
    )
    fun row(room: String, name: String, thread: String, title: String, creator: String?, agent: Boolean = false, last: String = "gui@deco.cx", unread: Boolean = false, minutes: Int = 5) =
        ThreadInbox.Row(
            InboxThread(
                bookId = room, room = name, thread = thread, title = title, creator = creator,
                creatorAgent = if (agent) InboxThread.Agent("claude") else null, ts = NOW - minutes * 60_000,
                last = InboxThread.Last(id = 9, author = last, authorName = "Gui", text = "Pode revisar o fluxo de convite?"),
            ),
            unread = unread, badge = if (unread) StateBadge.Mark.Count(2) else null,
        )
    listOf(
        row("r1", "Lançamento da loja nova", "t1", "Sala com ícone, pessoa com foto", "ana@deco.cx", unread = true),
        row("r2", "Ação Comercial", "t2", "Sem ícone e sem foto", "gui@deco.cx"),
        row("r1", "Lançamento da loja nova", "t3", LONG, "gui@deco.cx", unread = true),
        row("r2", "Ação Comercial", "t4", "Aberta por um agent da Ana", "ana@deco.cx", agent = true),
        row("r2", "Ação Comercial", "t5", "Quem abriu não é conhecido", null),
        row("r2", "Ação Comercial", MAIN_THREAD, "Mensagem no main", "ana@deco.cx"),
        row("d1", "", "t7", "Uma DM", "ana@deco.cx"),
    ).forEach { ThreadInboxRow(it, me, onCopyLink = {}, onDismiss = {}, onDone = {}, onClick = {}) }
}

@Composable
private fun RoomRows(wide: Boolean) {
    val state = remember {
        val messages = listOf(
            Message(id = 1, thread = "e1", author = "gui@deco.cx", ts = NOW, text = "Pode revisar?"),
            Message(id = 2, thread = "e4", author = "ana@deco.cx", ts = NOW, text = "Revisei: falta um teste.", kind = "agent", agentName = "claude", via = "claude-code"),
        )
        RoomState(
            me = "dex@deco.cx", loaded = true, byId = messages.associateBy { it.id },
            names = mapOf("ana@deco.cx" to "Ana", "gui@deco.cx" to "Gui"), avatars = mapOf("ana@deco.cx" to 1.0),
        )
    }
    val rows = listOf(
        Epic("e1", title = "Não lida, pessoa com foto", owner = "ana@deco.cx") to "Ação Comercial",
        Epic("e2", title = "Aberta agora (selecionada)", owner = "gui@deco.cx", tasks = listOf(Epic.Task("a", done = true), Epic.Task("b"))) to "Ação Comercial",
        Epic("e3", title = LONG, owner = "gui@deco.cx") to "Ação Comercial",
        Epic("e4", title = "Aberta por um agent da Ana") to "Ação Comercial",
        Epic("e5", title = "Feita", owner = "ana@deco.cx", status = "done", done = true) to "Ação Comercial",
        Epic("e6", title = "Quem abriu não é conhecido") to "Ação Comercial",
    )
    rows.forEachIndexed { i, (epic, title) ->
        val row = PhoneThreads.Row(epic, unread = i == 0, at = NOW - i * 3_600_000, badge = if (i == 0) StateBadge.Mark.Count(2) else null)
        // The first half with the room's icon, the rest with its marble.
        val icon = if (i < 3) 1.0 else null
        if (wide) {
            EpicRow(Modifier, row, state, "r1", title, icon, selected = i == 1, draft = null, onOpen = {}, onStatus = {}, onCopyLink = {},
                canDismiss = false, onDismiss = {}, canKill = false, onKill = {})
        } else {
            EpicPanelRow(row, state, "r1", title, icon, selected = i == 1, onOpen = {}, onStatus = {}, onCopyLink = {},
                canDismiss = false, onDismiss = {}, canKill = false, onKill = {})
        }
    }
}
