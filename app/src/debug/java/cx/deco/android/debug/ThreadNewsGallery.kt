package cx.deco.android.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Avatar
import cx.deco.android.features.chat.richContext
import cx.deco.android.features.room.ThreadCard
import cx.deco.android.features.room.ThreadCardInfo
import cx.deco.android.features.room.ThreadCardNews

/**
 * room-sidebar.thread-card-news (decocms/chat#1615): the web screens' room "Cartões" for Ana, the cards drawn by the
 * real [ThreadCard] with the real rule ([ThreadCardNews]) at read point 20. "Lançamento" (Ana wrote there) = 3 novas,
 * "Notas da reunião" (only Bruno) = none, "Revisão do design" (Bruno @mentions Ana) = 2 novas, "Checklist antigo"
 * (Ana's, done) = none. `--es threadNews read`: Ana read "Lançamento" (its pill is gone).
 * `adb shell am start -n cx.deco.android/.debug.GalleryActivity --es threadNews on [--ez dark true]`.
 */
@Composable
internal fun ThreadNewsGallery(mode: String) {
    val state = remember { threadNewsRoom() }
    val context = remember(state) { richContext(state, "gallery") }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Gallery · \"N novas\" no cartão da thread", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        HorizontalDivider()
        for (origin in state.messages(cx.deco.android.core.chat.MAIN_THREAD)) {
            val found = ThreadCardInfo.of(state, origin.id) ?: continue
            // `read`: Ana opened "Lançamento" to its end in this session (RoomSession.seen).
            val seen = if (mode == "read" && found.epic.id == "launch") state.messages("launch").last().id else null
            val info = found.copy(news = ThreadCardNews.of(state, found.epic, context, READ_POINT, seen))
            Text(origin.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
            val owner = info.epic.owner ?: origin.author
            ThreadCard(info, onOpen = {}, face = { Avatar(owner, state.displayName(owner), size = 32.dp) })
        }
    }
}

private const val READ_POINT = 20L
private const val NOW = 1_764_590_400_000.0
private const val MIN = 60_000.0

private fun threadNewsRoom(): RoomState {
    val ana = "ana@deco.cx"
    val bruno = "bruno@deco.cx"
    fun m(id: Long, author: String, text: String, thread: String = cx.deco.android.core.chat.MAIN_THREAD, ago: Double = 60.0 - id) =
        Message(id, thread = thread, author = author, text = text, ts = NOW - ago * MIN)
    return RoomState(
        me = ana,
        loaded = true,
        names = mapOf(ana to "Ana", bruno to "Bruno"),
        epics = listOf(
            Epic("launch", title = "Lançamento", owner = bruno, fromMsg = 1),
            Epic("notes", title = "Notas da reunião", owner = bruno, fromMsg = 2),
            Epic("review", title = "Revisão do design", owner = bruno, fromMsg = 3),
            Epic("check", title = "Checklist antigo", owner = ana, fromMsg = 4, done = true),
        ),
        byId = listOf(
            m(1, bruno, "Vamos planejar o lançamento?"),
            m(2, bruno, "Notas da reunião de hoje"),
            m(3, bruno, "Revisão do design da home"),
            m(4, ana, "Checklist antigo da loja"),
            m(10, ana, "Topo, eu cuido da página", "launch"),
            m(21, bruno, "Data marcada", "launch"),
            m(22, bruno, "Post pronto", "launch"),
            m(23, bruno, "Falta o e-mail", "launch"),
            m(24, bruno, "Pauta", "notes"),
            m(25, bruno, "@ana pode olhar a home?", "review"),
            m(26, bruno, "E o rodapé", "review"),
            m(27, bruno, "Feito", "check"),
        ).associateBy { it.id },
        counts = mapOf("launch" to 4, "notes" to 1, "review" to 2, "check" to 1),
        unreadThreads = setOf("launch", "notes", "review", "check"),
    )
}
