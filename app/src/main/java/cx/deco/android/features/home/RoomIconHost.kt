package cx.deco.android.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.features.rooms.IconAgent
import cx.deco.android.features.rooms.RoomIconActions
import cx.deco.android.features.rooms.RoomIconSheet

/**
 * "Ícone da sala" for a room of your list (navigation.room-icon-picker): from "Editar sala"'s icon row and from the
 * banner of a new room. The room is read live from /api/me, so "Ligar agent" turns into "Pedir opções" and a saved icon
 * shows at once. [onNotice]: "Pedido enviado ao seu agent", on the snackbar of the screen it was opened from.
 */
@Composable
fun RoomIconHost(model: HomeModel, roomId: String, onDismiss: () -> Unit, onNotice: (Int) -> Unit = model::say) {
    val state by model.me.collectAsStateWithLifecycle()
    val book = state.me?.books?.firstOrNull { it.id == roomId } ?: return
    val en = LocalConfiguration.current.locales[0].language == "en"
    val actions = remember(model, roomId, en) {
        object : RoomIconActions {
            override suspend fun save(png: ByteArray) = model.setRoomIcon(roomId, png)
            override suspend fun remove() = model.setRoomIcon(roomId, null)
            override suspend fun ask() = model.askAgentIcon(roomId, model.me.value.me?.books?.firstOrNull { it.id == roomId }?.title.orEmpty(), en)
            override suspend fun agentOn(): Boolean {
                val room = model.me.value.me?.books?.firstOrNull { it.id == roomId } ?: return false
                return model.agentOnNow(room)
            }
        }
    }
    RoomIconSheet(
        title = book.title,
        tint = book.tint,
        roomId = roomId,
        icon = book.icon,
        agent = if (book.agentOn) IconAgent.On else IconAgent.Off,
        actions = actions,
        onDismiss = onDismiss,
        onNotice = onNotice,
    )
}
