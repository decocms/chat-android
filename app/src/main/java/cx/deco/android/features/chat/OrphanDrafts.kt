package cx.deco.android.features.chat

import cx.deco.android.core.ui.Radius
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.AlertDialog
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y

/**
 * composer.drafts: "Rascunhos de conversas removidas" above the composer, one
 * "Revisar rascunho" per draft whose thread is gone; the review shows the
 * original text with Copiar and Descartar rascunho (web OrphanDrafts.svelte).
 */
@Composable
internal fun OrphanDrafts(orphans: List<Pair<String, String>>, onCopied: () -> Unit, onDiscard: (String) -> Unit) {
    if (orphans.isEmpty()) return
    val context = LocalContext.current
    var reviewing by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag(A11y.Chat.ORPHANS)) {
        Text(
            stringResource(R.string.chat_orphans, orphans.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            orphans.forEachIndexed { i, (thread, _) ->
                OutlinedButton(onClick = { reviewing = thread }, modifier = Modifier.testTag(A11y.Chat.orphan(thread))) {
                    Text(stringResource(R.string.chat_orphan_review) + if (orphans.size > 1) " ${i + 1}" else "")
                }
            }
        }
    }
    val thread = reviewing
    val text = orphans.firstOrNull { it.first == thread }?.second
    if (thread != null && text != null) {
        AlertDialog(
            onDismissRequest = { reviewing = null },
            title = { Text(stringResource(R.string.chat_orphan_review)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.chat_orphan_body), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.chat_orphan_original), style = MaterialTheme.typography.labelMedium)
                    SelectionContainer(
                        Modifier.fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(Radius.md))
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    ) { Text(text) }
                }
            },
            confirmButton = {
                Row {
                    TextButton(
                        onClick = { copy(context, text); onCopied() },
                        modifier = Modifier.testTag(A11y.Chat.ORPHAN_COPY),
                    ) { Text(stringResource(R.string.chat_orphan_copy)) }
                    TextButton(
                        onClick = { onDiscard(thread); reviewing = null },
                        modifier = Modifier.testTag(A11y.Chat.ORPHAN_DISCARD),
                    ) { Text(stringResource(R.string.chat_orphan_discard), color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onClick = { reviewing = null }) { Text(stringResource(R.string.chat_orphan_close)) } },
            modifier = Modifier.testTag(A11y.Chat.ORPHAN_DIALOG),
        )
    }
}
