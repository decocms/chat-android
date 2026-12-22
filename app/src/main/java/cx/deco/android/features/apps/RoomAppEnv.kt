package cx.deco.android.features.apps

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import cx.deco.android.R
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.isChatChannelId
import cx.deco.android.features.chat.AppDraft
import cx.deco.android.features.chat.ComposerInbox
import java.util.Locale
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The room an app runs in, wherever it is drawn (Apps pane, a chat embed, an
 * app in the doc): its files, connections, commands and the composer. [drafted]
 * is told when an app's text went to the composer (the chat may be out of sight).
 */
class RoomAppEnv(
    private val session: RoomSession,
    private val api: ChatApi,
    private val context: Context,
    dark: Boolean,
    private val drafted: () -> Unit = {},
) : AppEnv {
    override val roomId: String get() = session.roomId
    override val state: RoomState get() = session.state.value
    override val thread: String get() = session.thread.value
    override val theme = if (dark) "dark" else "light"
    override val locale = if (Locale.getDefault().language == "en") "en-US" else "pt-BR"
    override suspend fun roomAudio(fileId: String) = api.roomAudio(roomId, fileId)
    override suspend fun roomFile(fileId: String) = api.file(roomId, fileId).decodeToString()
    override suspend fun appUI(connection: String, tool: String) = api.appUI(roomId, connection, tool)
    override suspend fun appUIAndSchema(connection: String, tool: String) = api.appUIAndSchema(roomId, connection, tool)
    override suspend fun callTool(connection: String, name: String, arguments: JsonElement) = api.callTool(roomId, connection, name, arguments)
    override suspend fun setContext(connection: String, tool: String, text: String) = api.setAppContext(roomId, connection, tool, text)
    override suspend fun connections() = api.connections(roomId)
    override suspend fun command(method: String, params: JsonObject) = session.command(method, params)
    override fun openLink(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override val canCompose: Boolean get() = !isChatChannelId(roomId)

    override fun compose(draft: AppDraft): Boolean = ComposerInbox.send(roomId, thread, draft).also { if (it) drafted() }

    companion object {
        /** The consent question's words, in the app's language. */
        fun labels(context: Context) = AppLabels(
            post = context.getString(R.string.apps_ask_post),
            openLink = context.getString(R.string.apps_ask_link),
            addTask = context.getString(R.string.apps_ask_add_task),
            moveTask = context.getString(R.string.apps_ask_move_task),
            mainRoom = context.getString(R.string.apps_main_room),
            useTool = { t, c -> context.getString(R.string.apps_ask_use_tool, t, c) },
            signInFirst = context.getString(R.string.apps_signin_first),
            failed = context.getString(R.string.apps_failed),
        )
    }
}
