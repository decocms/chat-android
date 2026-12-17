package cx.deco.android.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.DocVersion
import cx.deco.android.core.chat.DocVersionText
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Pin
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.docs.DocMarkdownText
import cx.deco.android.features.docs.OldVersion
import cx.deco.android.features.docs.VersionPill
import cx.deco.android.features.docs.VersionsList
import cx.deco.android.features.files.FileRow
import cx.deco.android.features.files.FilesModel

private const val NOW = 1_765_900_000_000.0
private const val HOUR = 3_600_000.0

private val names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana", "gui@deco.cx" to "Gui")

/** A room's doc with three saved versions; [opened] = the one shown above the doc. */
private fun docRoom(opened: Boolean) = RoomState(
    me = "dex@deco.cx",
    names = names,
    docs = mapOf("" to "# Onboarding\n\nO que entrega e pra quem.\n\n- Login\n- Salas"),
    docVersions = mapOf(
        "" to listOf(
            DocVersion(41, listOf("ana@deco.cx", "agent"), NOW - 1 * HOUR, msgId = 12),
            DocVersion(17, listOf("yjs"), NOW - 26 * HOUR, msgId = 8),
            DocVersion(9, listOf("gui@deco.cx", "tasks"), NOW - 50 * HOUR, msgId = 3),
        ),
    ),
    docVersion = if (opened) DocVersionText(17, "", "# Onboarding\n\nO que entrega.\n\n- Login", listOf("yjs"), NOW - 26 * HOUR, msgId = 8) else null,
    byId = mapOf(7L to Message(id = 7, author = "ana@deco.cx", ts = NOW - 27 * HOUR, text = "Atualizei o doc")),
)

/**
 * Debug builds only, the parity sweep's screens with made-up rows (`--es parity versions|old|restore|files|filesmenu`).
 */
@Composable
fun ParityGallery(mode: String) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            when (mode) {
                "versions", "old", "restore" -> DocVersions(mode)
                "files", "filesmenu" -> Files(menu = mode == "filesmenu")
            }
        }
    }
}

@Composable
private fun Header(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing()
    }
    HorizontalDivider()
}

@Composable
private fun DocVersions(mode: String) {
    val state = remember(mode) { docRoom(opened = mode != "versions") }
    val versions = state.docVersions[""].orEmpty()
    val opened = if (mode == "versions") null else 17L
    Header("Doc") { VersionPill(versions, opened, onClick = {}) }
    if (mode == "versions") {
        VersionsList(versions, state, opened, onCurrent = {}, onOpen = {})
        return
    }
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        OldVersion(17, "", state, onRestore = {}, onChat = { _, _ -> }, onClose = {}, confirmFirst = mode == "restore") { DocMarkdownText(it) }
        DocMarkdownText(state.docs[""].orEmpty())
    }
}

@Composable
private fun Files(menu: Boolean) {
    val files = listOf(
        Attachment("f1", "briefing.pdf", "application/pdf", 182_000.0, "ana@deco.cx", NOW - 2 * HOUR),
        Attachment("f2", "notas.md", "text/markdown", 4_200.0, "gui@deco.cx", NOW - 5 * HOUR),
        Attachment("f3", "relatorio.csv", "text/csv", 12_000.0, "dex@deco.cx", NOW - 30 * HOUR),
    )
    val pins = listOf(Pin("p1", kind = "file", ref = "f2"))
    Header("Arquivos")
    for (file in files) {
        FileRow(
            "gallery", FilesModel.Row(file, listOf(file)), { names[it] ?: it },
            pinned = FilesModel.pinOf(pins, file.id) != null, onOpen = {}, onPin = {}, menuFirst = menu && file.id == "f2",
        )
    }
}
