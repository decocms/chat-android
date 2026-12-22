package cx.deco.android.features.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomAgentsReads
import cx.deco.android.core.chat.RosterAgent
import cx.deco.android.core.ui.ChatImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import okhttp3.HttpUrl

/**
 * agents.picture (web lib/components/avatar.ts agentPictureOf, shared/avatar.ts agentAvatarUrl): an agent's own picture
 * by its `a_…` id, `/api/books/<room>/agent-avatar/<id>?v=<version>`, the version from the room's roster
 * ([RosterAgent.avatar]). No version: no picture, the agent's tile with ✻ as before.
 */
object AgentPictures {
    /** agentId → its picture's URL, for the agents of [roster] that have one. */
    fun of(origin: HttpUrl, roomId: String, roster: List<RosterAgent>): Map<String, String> =
        roster.mapNotNull { agent ->
            val id = agent.agentId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val version = agent.avatar?.takeIf { it > 0 } ?: return@mapNotNull null
            id to ChatImages.agent(origin, roomId, id, version)
        }.toMap()
}

/** The open room's agent pictures (ChatPane provides them); empty outside a room. */
val LocalAgentPictures = staticCompositionLocalOf<Map<String, String>> { emptyMap() }

/**
 * The room's agent pictures, from its one agents read (the roster), read again on the /ws-me `agents` notice for this
 * room (a changed or removed picture), as the web's roster.
 */
@Composable
fun rememberAgentPictures(api: ChatApi, roomId: String, changes: Flow<String>): Map<String, String> {
    var pictures by remember(roomId) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(api, roomId) {
        suspend fun read() {
            try {
                pictures = AgentPictures.of(api.origin, roomId, api.roomRoster(roomId))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
        read()
        RoomAgentsReads.notices(changes, roomId).collect { read() }
    }
    return pictures
}
