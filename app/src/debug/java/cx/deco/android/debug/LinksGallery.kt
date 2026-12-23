package cx.deco.android.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.ChatPane
import cx.deco.android.features.docs.DocPane
import cx.deco.android.features.room.LocalRoomActions
import cx.deco.android.features.room.RoomActions
import cx.deco.android.features.room.RoomPaneScope

/**
 * In-room links (deco.chat thread 84ea1892), `--es links on`: the real ChatPane and DocPane over a made-up room whose
 * socket never opens. An agent's message links `#doc:e1`, `#doc`, `#ee1` and `#m2`; a tap on "doc da thread" opens
 * the thread's doc in the Doc pane, as on the web. Nothing here talks to a server.
 */
@Composable
fun LinksGallery(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val session = remember { container.roomSession(ROOM, MAIN_THREAD, scope, linksRoom()) }
    var pane by remember { mutableStateOf<String?>(null) }
    val actions = remember {
        object : RoomActions {
            override fun openThread(thread: String, messageId: Long?) {
                session.open(thread)
                messageId?.let { session.focus.value = it }
                pane = null
            }
            override fun openRoom(roomId: String, thread: String?) {}
            override fun openProfile(who: String) {}
            override fun openPane(id: String) { pane = id }
            override fun closePane() { pane = null }
            override fun notify(text: String) {}
        }
    }
    val paneScope = remember { RoomPaneScope(ROOM, session, container.api, isDm = false, actions = actions) }
    val thread by session.thread.collectAsState()
    CompositionLocalProvider(LocalAppContainer provides container, LocalRoomSession provides session, LocalRoomActions provides actions) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
            val title = if (pane == DocPane.id) "Doc" else session.state.value.epic(thread)?.title ?: "Gallery · links na sala"
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                if (pane != null || thread != MAIN_THREAD) {
                    TextButton(onClick = { if (pane != null) pane = null else session.open(MAIN_THREAD) }) { Text("← $title") }
                } else {
                    Text(title, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                }
            }
            HorizontalDivider()
            if (pane == DocPane.id) DocPane.Content(paneScope, Modifier.fillMaxSize())
            else ChatPane(ROOM, thread, Modifier.fillMaxSize())
        }
    }
}

private const val ROOM = "gallerylinks"
private const val NOW = 1_764_590_400_000L

private fun linksRoom(): RoomState {
    fun m(id: Long, author: String, text: String, ago: Double, kind: String? = null, name: String? = null) =
        Message(id = id, author = author, ts = NOW - ago * 60_000.0, text = text, kind = kind, agentName = name)
    return RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@deco.cx",
                members = listOf("dex@deco.cx", "ana@deco.cx"),
                names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana"),
                messages = listOf(
                    m(1, "dex@deco.cx", "Claude, abre uma thread para os links internos no Android.", 12.0),
                    m(2, "ana@deco.cx", "Os links azuis não abrem no Android.", 10.0),
                    m(
                        3, "dex@deco.cx",
                        "Feito: escrevi o plano no [doc da thread](#doc:e1). O [doc da sala](#doc) tem o resumo, " +
                            "a conversa está [na thread](#ee1) e o relato é [esta mensagem](#m2).",
                        5.0, kind = "agent", name = "claude",
                    ),
                ),
                epics = listOf(Epic(id = "e1", title = "Links internos no Android", owner = "dex@deco.cx", fromMsg = 1)),
                docs = mapOf(
                    "e1" to "# Links internos no Android\n\nUm toque em `#doc`, `#doc:<thread>`, `#e<thread>` ou `#m<id>` abre o " +
                        "lugar na sala, como na web.\n\n## Tarefas\n\n- [x] Achar a causa\n- [x] Corrigir o toque\n- [ ] Testar no aparelho",
                    "" to "# Sala\n\nResumo da sala.",
                ),
            ),
        ),
        MAIN_THREAD,
    )
}
