package cx.deco.android.debug

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cx.deco.android.core.chat.Attachment
import cx.deco.android.features.chat.ChatRoom
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.ChatModel
import cx.deco.android.features.chat.MessageActionsSheet
import cx.deco.android.features.chat.PollCloseDialog
import cx.deco.android.features.chat.messageActions
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject

/** A room that sends nowhere, for the menu's model. */
private class MenuRoom(state: RoomState) : ChatRoom {
    override val roomId = "gallery"
    override val state = MutableStateFlow(state)
    override val thread = MutableStateFlow(MAIN_THREAD)
    override val loadingOlder = MutableStateFlow(false)
    override val events = MutableSharedFlow<RoomEvent>()
    override fun open(thread: String) = Unit
    override fun loadOlder() = Unit
    override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) = Unit
    override suspend fun command(method: String, params: JsonObject) = Unit
    override suspend fun upload(bytes: ByteArray, name: String, type: String) = Attachment("x", name, type)
}

/**
 * Debug builds only (`--es menu owner|thread|member|poll`): the long-press sheet of a message, as the room's owner on
 * someone else's edited message (Histórico, Apagar), on a message that started a thread (Abrir thread), as a member on
 * someone else's (no Apagar), and the poll's "Encerrar a votação?".
 */
@Composable
fun MenuGallery(mode: String) {
    val context = LocalContext.current
    val theirs = Message(id = 3, author = "ana@deco.cx", text = "Subi a nova versão do onboarding.", edited = true)
    val starter = Message(id = 4, author = "ana@deco.cx", text = "Vamos revisar o PR #42")
    val state = remember(mode) {
        RoomState(
            me = "dex@deco.cx",
            owner = if (mode == "member") "gui@deco.cx" else "dex@deco.cx",
            names = mapOf("ana@deco.cx" to "Ana", "dex@deco.cx" to "Dex"),
            epics = listOf(Epic(id = "e1", title = "Revisar o PR #42", fromMsg = 4)),
        )
    }
    val model = remember(mode) { ChatModel(MenuRoom(state)) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (mode == "poll") {
                PollCloseDialog(onConfirm = {}, onDismiss = {})
                return@Box
            }
            val message = if (mode == "thread") starter else theirs
            MessageActionsSheet(
                message = message,
                actions = messageActions(
                    message, model, state, MAIN_THREAD, context, "https://chat.decocms.com", "gallery",
                    onEdit = {}, onDelete = {}, onReply = {}, newThreadTitle = "Nova thread", copied = {}, onSelect = {}, onForward = {},
                ),
                onReact = {}, onMoreEmoji = {}, onDismiss = {},
            )
        }
    }
}
