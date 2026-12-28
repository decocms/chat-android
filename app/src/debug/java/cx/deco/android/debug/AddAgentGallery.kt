package cx.deco.android.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomMachine
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.agents.AddAgentWizard
import cx.deco.android.features.agents.AgentsModel
import cx.deco.android.features.room.LocalRoomActions
import cx.deco.android.features.room.RoomActions
import cx.deco.android.features.room.RoomPaneScope

/**
 * "Adicionar agent" (`--es addAgent on`): the real sheet over a made-up room with one computer, so its look can be
 * checked without signing in; "Outras formas de conectar" (tag agents.more) shows the in-app prompt line (thread
 * 84a670d1). Nothing here talks to a server.
 */
@Composable
fun AddAgentGallery(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val session = remember { container.roomSession(ROOM, MAIN_THREAD, scope, RoomState(me = "dex@deco.cx")) }
    val actions = remember {
        object : RoomActions {
            override fun openThread(thread: String, messageId: Long?) {}
            override fun openRoom(roomId: String, thread: String?) {}
            override fun openProfile(who: String) {}
            override fun openPane(id: String) {}
            override fun closePane() {}
            override fun notify(text: String) {}
        }
    }
    val paneScope = remember { RoomPaneScope(ROOM, session, container.api, isDm = false, actions = actions) }
    val model = remember { AgentsModel(container.api, ROOM, me = { "dex@deco.cx" }) }
    val agents = AgentsRoom(
        claudeOn = true,
        machines = listOf(RoomMachine(id = "m1", name = "MacBook", kind = "herdr-app", online = true, kinds = mapOf("claude" to "2.1.334"))),
    )
    CompositionLocalProvider(LocalAppContainer provides container, LocalRoomSession provides session, LocalRoomActions provides actions) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            AddAgentWizard(agents, paneScope, model, onDismiss = {})
        }
    }
}

private const val ROOM = "a6879c369533"
