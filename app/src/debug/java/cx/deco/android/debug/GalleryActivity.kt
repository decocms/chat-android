package cx.deco.android.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Receipt
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.designsystem.DecoTheme
import cx.deco.android.features.chat.Footers
import cx.deco.android.features.chat.MessageRow
import cx.deco.android.features.chat.RowActions
import cx.deco.android.features.home.RoomRow

/**
 * Debug builds only: pieces of the app drawn with made-up rows, so their look can be checked on a device
 * without signing in (`adb shell am start -n cx.deco.android/.debug.GalleryActivity [--ez dark true]`).
 * Nothing here talks to a server.
 */
class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val forceDark = if (intent.hasExtra("dark")) intent.getBooleanExtra("dark", false) else null
        setContent {
            DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text("Gallery · home rows", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                    HorizontalDivider()
                    HomeRows()
                    Text("Gallery · chat.receipts", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                    HorizontalDivider()
                    Receipts()
                }
            }
        }
    }
}

private const val NOW = 1_764_590_400_000L
private const val MIN = 60_000.0

private fun sampleRoom(): RoomState {
    fun m(id: Long, author: String, text: String, ago: Double, kind: String? = null, name: String? = null, reactions: Map<String, List<String>> = emptyMap()) =
        Message(id = id, author = author, ts = NOW - ago * MIN, text = text, kind = kind, agentName = name, reactions = reactions)
    return RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@deco.cx",
                members = listOf("dex@deco.cx", "ana@deco.cx", "gui@deco.cx", "rui@deco.cx"),
                names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana", "gui@deco.cx" to "Gui", "rui@deco.cx" to "Rui"),
                messages = listOf(
                    m(1, "ana@deco.cx", "Bom dia! Subi a nova versão do onboarding.", 50.0),
                    m(2, "dex@deco.cx", "Valeu, vou olhar agora.", 40.0, reactions = mapOf("👍" to listOf("ana@deco.cx", "gui@deco.cx"))),
                    m(3, "dex@deco.cx", "Claude, revisa o PR #42 e me diz o que falta.", 39.0),
                    m(4, "dex@deco.cx", "Revisei: falta o teste do fluxo de convite.", 30.0, kind = "agent", name = "claude-2"),
                    m(5, "gui@deco.cx", "Fechado, eu escrevo o teste.", 5.0),
                ),
                acks = listOf(
                    Ack(3, "dex@deco.cx", "Claude", "done", NOW - 30 * MIN, name = "claude-2"),
                    Ack(5, "dex@deco.cx", "Claude", "doing", NOW - 2 * MIN, name = "claude-3"),
                ),
                receipts = listOf(
                    Receipt("ana@deco.cx", read = 3, delivered = 3, person = true),
                    Receipt("rui@deco.cx", read = 2, delivered = 5, person = true),
                    Receipt("gui@deco.cx", read = 5, delivered = 5, person = true),
                    Receipt("ana@deco.cx", who = "Claude", read = 5, delivered = 5, name = "claude"),
                    Receipt("dex@deco.cx", read = 5, delivered = 5, person = true),
                ),
            ),
        ),
        MAIN_THREAD,
    )
}

@Composable
private fun HomeRows() {
    val me = Me(email = "dex@deco.cx", name = "Dex")
    val books = listOf(
        Book("r1", "Produto", updatedAt = NOW - 3 * MIN, lastHumanId = 9, readId = 5, lastByName = "Ana", lastText = "Subi a nova versão do onboarding", tint = "purple"),
        Book("r2", "Infra", updatedAt = NOW - 90 * MIN, lastAgentId = 4, readId = 3, lastByName = "claude", lastText = "Deploy feito ✅", lastAgent = true),
        Book("d1", "", dm = true, peerName = "Gui", members = "dex@deco.cx,gui@deco.cx", updatedAt = NOW - 26 * 60 * MIN, lastByName = "Gui", lastText = "Fechado, eu escrevo o teste."),
    )
    for (book in books) RoomRow(book, me, setOf("gui@deco.cx"), NOW)
}

@Composable
private fun Receipts() {
    val state = sampleRoom()
    val footers = Footers.of(state, MAIN_THREAD, NOW)
    val actions = RowActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {})
    for (message in state.messages(MAIN_THREAD)) {
        MessageRow(
            state = state, message = message, grouped = false, runs = 1, focused = false,
            selecting = false, selected = false, now = NOW, actions = actions, footer = footers[message.id],
        )
    }
}
