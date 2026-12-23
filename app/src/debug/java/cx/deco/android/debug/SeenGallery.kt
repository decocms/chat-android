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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.Footers
import cx.deco.android.features.chat.MessageRow
import cx.deco.android.features.chat.RowActions

/**
 * chat.receipts per thread (deco.chat thread 91d2d2bb, decocms/chat#1627), `--es seen on`: Dex's message in thread
 * "Login" with the faces under it, as the room's state would come from the server, in three cases. The state is the
 * socket's JSON (`seen` beside `receipts`), so an app that does not read `seen` draws the same rows from `p:<email>`.
 * Nothing here talks to a server.
 */
@Composable
fun SeenGallery() {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Text("Gallery · chat.receipts por thread", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            Case("1. Lido só por agents", AGENT)
            Case("2. Lido por uma pessoa nesta thread", AGENT + "," + ANA_HERE, seen = ANA_SEEN)
            // Rui is in the room on "Deploy": his one point for the room (p:rui) passed this message; his seen is there.
            Case("3. Pessoa na sala, em outra thread", AGENT + "," + RUI_ELSEWHERE, seen = RUI_SEEN)
        }
    }
}

@Composable
private fun Case(title: String, receipts: String, seen: String = "") {
    Text(title, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
    HorizontalDivider()
    val state = state(receipts, seen)
    val footers = Footers.of(state, THREAD, NOW)
    val actions = RowActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {})
    for (message in state.messages(THREAD)) {
        MessageRow(
            state = state, message = message, grouped = false, runs = 1, focused = false,
            selecting = false, selected = false, now = NOW, actions = actions, footer = footers[message.id],
        )
    }
}

private fun state(receipts: String, seen: String): RoomState {
    val frame = """
        {"jsonrpc":"2.0","method":"state","params":{
          "me":"dex@deco.cx",
          "members":["dex@deco.cx","ana@deco.cx","rui@deco.cx"],
          "names":{"dex@deco.cx":"Dex","ana@deco.cx":"Ana","rui@deco.cx":"Rui"},
          "epics":[{"id":"$THREAD","title":"Login"},{"id":"t2","title":"Deploy"}],
          "messages":[
            {"id":10,"thread":"$THREAD","author":"ana@deco.cx","text":"O login com Google voltou a falhar no Safari.","ts":${NOW - 9 * MIN}},
            {"id":11,"thread":"$THREAD","author":"dex@deco.cx","text":"Subi o fix do login, alguém confere?","ts":${NOW - 6 * MIN}},
            {"id":12,"thread":"t2","author":"rui@deco.cx","text":"Deploy de hoje às 18h.","ts":${NOW - 2 * MIN}}
          ],
          "receipts":[$receipts]${if (seen.isEmpty()) ",\"seen\":[]" else ",\"seen\":[$seen]"}
        }}
    """.trimIndent()
    val event = RoomEvent.parse(frame) ?: error("gallery frame")
    return RoomState().apply(event, THREAD)
}

private const val THREAD = "t1"
private const val NOW = 1_764_590_400_000L
private const val MIN = 60_000L

/** Ana's Claude read the room up to Rui's message (its read_room): an agent's row. */
private const val AGENT = """{"email":"ana@deco.cx","who":"Claude","name":"claude","read":12,"delivered":12}"""

/** Ana looked at "Login" up to Dex's message: her point for the room (p:ana) and her seen there. */
private const val ANA_HERE = """{"email":"ana@deco.cx","who":"","read":11,"delivered":11,"person":true}"""
private const val ANA_SEEN = """{"email":"ana@deco.cx","thread":"t1","read":11}"""

/** Rui looked only at "Deploy": his point for the room (p:rui) is message 12, his seen is in t2. */
private const val RUI_ELSEWHERE = """{"email":"rui@deco.cx","who":"","read":12,"delivered":12,"person":true}"""
private const val RUI_SEEN = """{"email":"rui@deco.cx","thread":"t2","read":12}"""
