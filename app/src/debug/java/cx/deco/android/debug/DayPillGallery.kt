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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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

/**
 * chat.day-pill, `--es dayPill main|thread|dm|inbox`: the real ChatPane over a made-up chat with seven messages a day
 * over five days (today, yesterday, 3 days, 6 days and 12 days ago), whose socket never opens. Drag the list: the pill
 * at the top says the day of the topmost message. Nothing here talks to a server.
 */
@Composable
fun DayPillGallery(container: AppContainer, mode: String) {
    val scope = rememberCoroutineScope()
    val room = when (mode) {
        "dm" -> "dm0123456789abcdef0123"
        "inbox" -> "si0123456789abcdef0123"
        else -> "gallerydays"
    }
    val thread = if (mode == "thread") "e1" else MAIN_THREAD
    val title = when (mode) {
        "thread" -> "Thread · Lançamento do app"
        "dm" -> "DM · Ana"
        "inbox" -> "Inbox · chat"
        else -> "Sala · Produto"
    }
    val session = remember { container.roomSession(room, thread, scope, daysRoom(thread)) }
    CompositionLocalProvider(LocalAppContainer provides container, LocalRoomSession provides session) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
            Text(
                title, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground,
            )
            HorizontalDivider()
            ChatPane(room, thread, Modifier.fillMaxSize())
        }
    }
}

private val TEXTS = listOf(
    "Bom dia! Subi a versão nova do onboarding, dá uma olhada quando puder.",
    "Vi agora. O botão de convite ficou ótimo, mas o texto do passo 2 ainda está em inglês.",
    "Boa, corrijo hoje.",
    "Claude, revisa o PR e me diz o que falta para mergear.",
    "Revisei: falta o teste do fluxo de convite e uma tradução no passo 2. O resto está pronto.",
    "Fechado, eu escrevo o teste.",
    "Pronto, teste no PR. Podem conferir?",
)

private fun daysRoom(thread: String): RoomState {
    val now = System.currentTimeMillis()
    val people = listOf("dex@deco.cx", "ana@deco.cx", "gui@deco.cx")
    var id = 0L
    val messages = listOf(12, 6, 3, 1, 0).flatMap { days ->
        TEXTS.mapIndexed { k, text ->
            id++
            // Each day's messages between 9:00 and about 15:00 (today's end a few minutes ago).
            val ts = if (days == 0) now - (TEXTS.size - k) * 6 * 60_000.0 else now - days * 86_400_000.0 - (TEXTS.size - k) * 50 * 60_000.0
            Message(id = id, thread = thread, author = people[k % people.size], ts = ts, text = text)
        }
    }
    return RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@deco.cx",
                members = people,
                names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana", "gui@deco.cx" to "Gui"),
                messages = messages,
                epics = listOf(Epic(id = "e1", title = "Lançamento do app", owner = "dex@deco.cx")),
            ),
        ),
        thread,
    )
}
