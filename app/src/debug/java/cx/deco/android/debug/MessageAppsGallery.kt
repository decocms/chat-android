package cx.deco.android.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.LocalLiveMessageApps
import cx.deco.android.features.chat.LocalRichEnv
import cx.deco.android.features.chat.MessageApps
import cx.deco.android.features.chat.MessageRow
import cx.deco.android.features.chat.RichEnv
import cx.deco.android.features.chat.RowActions
import cx.deco.android.features.chat.richContext

/**
 * chat.message-apps: `[[app:…]]` lines in messages drawn by the real [MessageRow]. Four apps: the oldest waits on
 * "Carregar app" (only the 3 most recent load); with no room session here the live ones show the doc's
 * states for an app not found (room file missing, connection you can't reach).
 * `adb shell am start -n cx.deco.android/.debug.GalleryActivity --es messageApps on [--ez dark true]`.
 */
@Composable
internal fun MessageAppsGallery(deco: AppContainer) {
    val state = remember { messageAppsRoom() }
    val messages = state.messages(MAIN_THREAD)
    val actions = RowActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {})
    CompositionLocalProvider(
        LocalAppContainer provides deco,
        LocalRichEnv provides RichEnv(roomId = "gallery", context = richContext(state, "gallery")),
        LocalLiveMessageApps provides MessageApps.live(messages),
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
    ) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().verticalScroll(rememberScrollState())) {
            Text("Gallery · app na mensagem", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()
            for (message in messages) MessageRow(
                state = state, message = message, grouped = false, runs = 1, focused = false,
                selecting = false, selected = false, now = NOW.toLong(), actions = actions,
            )
        }
    }
}

private const val NOW = 1_764_590_400_000.0
private const val MIN = 60_000.0

private fun messageAppsRoom(): RoomState {
    val ana = "ana@deco.cx"
    val gui = "gui@deco.cx"
    fun m(id: Long, author: String, text: String) = Message(id, author = author, text = text, ts = NOW - (10 - id) * MIN)
    return RoomState(
        me = gui,
        loaded = true,
        names = mapOf(ana to "Ana", gui to "Gui"),
        files = listOf(Attachment("f1", "apps/outro.html", "text/html")),
        byId = listOf(
            m(1, ana, "Placar de ontem:\n[[app:room/placar|p]]"),
            m(2, gui, "Pedidos da loja:\n[[app:vtex/orders?store=farm|p]]\nAbre aí e vê se bate."),
            m(3, ana, "Sem app aqui, só texto."),
            m(4, ana, "[[app:room/relatorio|p]]"),
            m(5, gui, "E o funil:\n[[app:room/funil|p]]"),
        ).associateBy { it.id },
    )
}
