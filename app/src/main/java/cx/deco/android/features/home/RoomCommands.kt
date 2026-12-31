package cx.deco.android.features.home

import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.SocketException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/**
 * One command on a room the app doesn't have open (an inbox task, a rename):
 * connect, wait for the room's first frame, send, close. iOS: `RoomSocket.once`. The socket is a peek
 * ([ChatRealtime.peek]): a command from a list does not read the room or move "seen" on main (decocms/chat#1627).
 */
fun interface RoomCommands {
    suspend fun send(roomId: String, method: String, params: JsonObject)
}

class SocketRoomCommands(private val realtime: ChatRealtime, private val readyMs: Long = 8_000) : RoomCommands {
    override suspend fun send(roomId: String, method: String, params: JsonObject) = coroutineScope {
        val socket = realtime.peek(roomId)
        val ready = CompletableDeferred<Unit>()
        socket.onEvent = { event ->
            when (event) {
                is RoomEvent.State -> ready.complete(Unit)
                is RoomEvent.AccessLost -> ready.completeExceptionally(SocketException.Refused("sem acesso"))
                else -> Unit
            }
        }
        socket.start(this)
        try {
            // The room's first frame, or give up.
            withTimeoutOrNull(readyMs) { ready.await() } ?: throw SocketException.Offline()
            socket.send(method, params)
        } finally {
            socket.stop()
        }
    }
}
