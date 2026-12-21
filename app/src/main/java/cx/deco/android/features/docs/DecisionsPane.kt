package cx.deco.android.features.docs

import cx.deco.android.core.ui.uniqueItems
import cx.deco.android.core.ui.Spacing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.DropdownMenu
import cx.deco.android.designsystem.DropdownMenuItem
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Decision
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.EmptyState
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope

/**
 * Decisões (decisions.*): what the room decided and approved, newest first,
 * by day; who, "via agent", the hour; a tap goes to the message; "Apagar
 * registro" after a confirmation. iOS: `DecisionsPane`; web: `DecisionsPanel.svelte`.
 */
object DecisionsPane : RoomPane("decisions", R.string.pane_decisions, R.drawable.ic_room_decisions) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val model = viewModel(key = "docs/${room.roomId}") { DocsModel(room.session, room.api, room.roomId) }
        val state by room.session.state.collectAsStateWithLifecycle()
        var deleting by remember { mutableStateOf<Decision?>(null) }
        if (state.decisions.isEmpty()) {
            EmptyState(stringResource(R.string.decisions_empty), modifier)
            return
        }
        val days = remember(state.decisions) { DocRules.byDay(state.decisions) }
        LazyColumn(modifier) {
            days.forEach { (day, rows) ->
                item(key = "day:$day") {
                    Text(
                        day,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = Spacing.xl, top = Spacing.xl, bottom = Spacing.xs),
                    )
                }
                uniqueItems(rows, key = { "d:${it.id}" }) { d ->
                    DecisionRow(d, state, onOpen = {
                        val msg = d.msg ?: return@DecisionRow
                        room.openThread(state.message(msg)?.thread ?: MAIN_THREAD, msg)
                    }, onDelete = { deleting = d })
                }
            }
        }
        deleting?.let { d ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text(stringResource(R.string.decision_delete_confirm)) },
                text = { Text(d.text) },
                confirmButton = {
                    TextButton(
                        onClick = { model.send(listOf(DocCommands.deleteDecision(d)), room::notify); deleting = null },
                        modifier = Modifier.testTag(A11y.Pane.CONFIRM_DELETE_DECISION),
                    ) { Text(stringResource(R.string.decision_delete_yes), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.doc_cancel)) } },
            )
        }
    }
}

@Composable
private fun DecisionRow(d: Decision, state: RoomState, onOpen: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val kind = when (d.kind) {
        "approval" -> stringResource(R.string.decision_kind_approval)
        "decision" -> stringResource(R.string.decision_kind_decision)
        else -> null
    }
    val who = d.email?.let { state.displayName(it) } ?: d.who
    val line = listOfNotNull(
        kind,
        who.takeIf { it.isNotEmpty() },
        d.via?.let { stringResource(R.string.decision_via, it) },
        RelativeTime.clock(d.ts),
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clickable(enabled = d.msg != null, onClick = onOpen).padding(start = Spacing.xl, top = Spacing.sm, bottom = Spacing.sm)
            .testTag(A11y.Pane.decision(d.id)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(d.text)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(painterResource(R.drawable.ic_room_more), contentDescription = stringResource(R.string.decision_delete))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (d.msg != null) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.decision_open)) }, onClick = { menu = false; onOpen() })
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.decision_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onDelete() },
                    modifier = Modifier.testTag(A11y.Pane.DELETE_DECISION),
                )
            }
        }
    }
}
