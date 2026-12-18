package cx.deco.android.debug

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.core.chat.Reminder
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.docs.ReminderRow

/** Debug builds only: Lembretes with made-up rows, one with the server's error (its switch is locked). */
@Composable
fun RemindersGallery() {
    val now = System.currentTimeMillis().toDouble()
    val state = RoomState(me = "dex@deco.cx", names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana"))
    val rows = listOf(
        Reminder("r1", name = "relatorio-diario", text = "todo dia útil às 9h, pergunte o status do app", owner = "dex@deco.cx",
            enabled = true, every = "dias úteis às 9h", nextAt = now + 16 * 3_600_000),
        Reminder("r2", name = "fechamento", text = "toda sexta, peça o fechamento", owner = "ana@deco.cx", enabled = false,
            every = "sextas às 17h"),
        Reminder("r3", name = "deploy", text = "lembrar do deploy no dia 32", owner = "dex@deco.cx", enabled = true,
            error = "Não entendi quando: \"dia 32\" não existe."),
    )
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Text("Lembretes", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HorizontalDivider()
            for (r in rows) ReminderRow(r, state, onToggle = {}, onEdit = {}, onDelete = {})
        }
    }
}
