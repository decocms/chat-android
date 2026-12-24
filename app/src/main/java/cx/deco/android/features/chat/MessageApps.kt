package cx.deco.android.features.chat

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.features.apps.AppLaunch
import cx.deco.android.features.apps.AppsPane
import cx.deco.android.features.docs.DocAppBlock
import cx.deco.android.features.docs.DocPart
import cx.deco.android.features.docs.DocParts
import cx.deco.android.features.room.LocalRoomActions

/**
 * chat.message-apps: a `[[app:<connection>/<tool>?a=b|p|m|g]]` or `[[app:room/<name>]]` line in a message is the app,
 * drawn as the doc draws it (P/M/G heights). To keep calls down only the [LIVE] most recent of the thread load
 * live; an older one shows "Carregar app" until tapped. The list composes only what is on screen.
 */
object MessageApps {
    const val LIVE = 3

    fun key(message: Long, occurrence: Int) = "$message/$occurrence"

    /** Whether [text] folds at 420 dp: a message with an app marker never does, so a G app keeps its height. */
    fun folds(text: String): Boolean = DocParts.message(text).none { it is DocPart.App }

    /** The keys of the [LIVE] most recent app markers among [messages] (any order). */
    fun live(messages: Collection<Message>): Set<String> {
        val out = LinkedHashSet<String>()
        for (m in messages.filter { !it.deleted && "[[app:" in it.text }.sortedByDescending { it.id }) {
            val apps = DocParts.message(m.text).filterIsInstance<DocPart.App>()
            for (app in apps.asReversed()) {
                out += key(m.id, app.occurrence)
                if (out.size == LIVE) return out
            }
        }
        return out
    }
}

/** Which message apps load live; null (outside a thread's list) = all. */
val LocalLiveMessageApps = compositionLocalOf<Set<String>?> { null }

@Composable
internal fun MessageText(message: Message, state: RoomState) {
    val parts = remember(message.text) { DocParts.message(message.text) }
    if (parts.size == 1 && parts[0] is DocPart.Markdown) return MarkdownText(message.text)
    val live = LocalLiveMessageApps.current
    val actions = LocalRoomActions.current
    val room = LocalRichEnv.current.roomId
    Column(verticalArrangement = Arrangement.spacedBy(RoomLayout.parts)) {
        for (part in parts) when (part) {
            is DocPart.App -> key(part.occurrence) {
                val id = MessageApps.key(message.id, part.occurrence)
                var load by rememberSaveable(id) { mutableStateOf(false) }
                if (load || live == null || id in live) {
                    DocAppBlock(
                        part,
                        state.files,
                        onResize = null,
                        onOpenApps = {
                            if (!part.isRoomApp) AppLaunch.request(room, part.connection, part.tool, part.tool, part.args)
                            actions?.openPane(AppsPane.id)
                        },
                    )
                } else {
                    Box(
                        Modifier.fillMaxWidth().height(part.size.heightDp.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape)
                            .testTag(A11y.Chat.messageApp(id)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(part.tool, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedButton(onClick = { load = true }, modifier = Modifier.testTag(A11y.Chat.messageAppLoad(id))) {
                                Text(stringResource(R.string.chat_app_load))
                            }
                        }
                    }
                }
            }
            is DocPart.Markdown -> MarkdownText(part.text)
            else -> Unit
        }
    }
}
