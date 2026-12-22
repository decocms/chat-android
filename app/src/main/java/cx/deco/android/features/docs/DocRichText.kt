package cx.deco.android.features.docs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.features.chat.ChatLink
import cx.deco.android.features.chat.InteractiveTop
import cx.deco.android.features.chat.LocalRichEnv
import cx.deco.android.features.chat.MarkdownText
import cx.deco.android.features.chat.RichEnv
import cx.deco.android.features.chat.richContext
import cx.deco.android.features.room.RoomPaneScope

/**
 * The doc draws its Markdown and cards with the chat's renderers
 * (features/chat MarkdownText, the card catalog): chips, mentions and room
 * links read the same as in messages. A room link opens its thread/message;
 * another room's opens that room; anything else the browser.
 */
@Composable
fun DocRich(state: RoomState, room: RoomPaneScope, content: @Composable () -> Unit) {
    val uri = LocalUriHandler.current
    val hosts = setOf(LocalChatOrigin.current?.host ?: "chat.decocms.com")
    val env = remember(state.me, state.names, state.handles, state.files, state.epics, state.title, room.roomId) {
        RichEnv(roomId = room.roomId, context = richContext(state, room.roomId), hosts = hosts, onLink = { url ->
            val link = ChatLink.parse(url, hosts)
            when {
                link == null || link.file != null -> runCatching { uri.openUri(url) }
                link.roomId == room.roomId ->
                    room.openThread(link.thread ?: link.message?.let { state.message(it)?.thread } ?: MAIN_THREAD, link.message)
                else -> room.openRoom(link.roomId, link.thread)
            }
        })
    }
    CompositionLocalProvider(LocalRichEnv provides env, content = content)
}

/**
 * A Markdown part of the doc, read mode only (the editors show the raw Markdown); checklists outside "## Tarefas" read
 * as ☐ / ☑. `doc = true`: on a narrow pane a table of 3+ columns reads as cards (MarkdownText `DocTable`).
 */
@Composable
fun DocMarkdownText(text: String, modifier: Modifier = Modifier) {
    val shown = remember(text) { DocParts.checklists(text) }
    MarkdownText(shown, modifier, doc = true)
}

/**
 * documents.cards: a ```card block, read-only — the chat's card view with no
 * chat model, so its buttons can't answer from a doc.
 */
@Composable
fun DocCard(json: String, state: RoomState, modifier: Modifier = Modifier) {
    val message = remember(json) { Message(id = 0, kind = "agent", card = json) }
    Box(modifier.fillMaxWidth().testTag(A11y.Doc.CARD)) { InteractiveTop(message, state) }
}
