package cx.deco.android.features.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import cx.deco.android.designsystem.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Broadcast
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.Spacing
import kotlinx.coroutines.launch

/** The app speaks English (values-en) when the device does; Portuguese otherwise, as its strings. */
@Composable
private fun english(): Boolean = LocalConfiguration.current.locales[0].language == "en"

/** "prazo sex., 19/12 · marque quando terminar" (web BroadcastCard's small line). */
@Composable
fun broadcastStateLine(card: Broadcast.Card): String {
    val state = when (card.state) {
        Broadcast.State.Acked -> stringResource(R.string.broadcast_state_acked)
        Broadcast.State.Done -> stringResource(R.string.broadcast_state_done)
        Broadcast.State.ConfirmRead -> stringResource(R.string.broadcast_state_confirm)
        Broadcast.State.MarkWhenDone -> stringResource(R.string.broadcast_state_mark)
        Broadcast.State.Pending -> stringResource(R.string.broadcast_state_pending)
    }
    val due = card.due?.let { stringResource(R.string.broadcast_due, Broadcast.dueLabel(it, english())) }
    return listOfNotNull(due, state).joinToString(" · ")
}

/** The thread card's line under the DM's line (web ThreadCards): "Comunicado · prazo … · pendente". */
@Composable
fun broadcastThreadLine(card: Broadcast.Card): String =
    stringResource(R.string.broadcast_label) + " · " + broadcastStateLine(card)

/** A `c` wait as one line (web broadcastWaitLabel): "Comunicado de Ana · prazo sex., 19/12"; null for other waits. */
@Composable
fun broadcastWaitLabel(wait: Me.Wait): String? {
    val parsed = Broadcast.wait(wait) ?: return null
    val author = wait.author.orEmpty()
    val from = wait.authorName?.takeIf { it.isNotEmpty() } ?: author.substringBefore('@').ifEmpty { author }
    val head = stringResource(R.string.broadcast_from, from)
    return parsed.due?.let { head + " · " + stringResource(R.string.broadcast_due, Broadcast.dueLabel(it, english())) } ?: head
}

/** What a broadcast's button says (web doneLabel), as the Inbox's verb too. */
@Composable
fun broadcastDoneLabel(mode: Broadcast.Mode, inbox: Boolean = false): String = when (mode) {
    Broadcast.Mode.Ack -> stringResource(if (inbox) R.string.broadcast_mark_ack else R.string.broadcast_ack)
    Broadcast.Mode.Done -> stringResource(R.string.broadcast_mark_done)
}

/**
 * A broadcast's thread, on top (web BroadcastCard.svelte): "Para você · prazo sex., 19/12 · marque quando terminar"
 * and, for its recipient, "Marcar como feito" (or "Ciente"), which marks the thread done. Done, it says "Feito" /
 * "Ciente". It reads the thread's `broadcast`, not the c wait, so it still says what it was once done.
 */
@Composable
fun BroadcastCard(state: RoomState, epic: Epic, onDone: suspend () -> Boolean) {
    val card = Broadcast.card(epic, state.me) ?: return
    // Pressed: the button waits for the room's answer and its event (the thread turns done); a refusal brings it back.
    var sent by remember(epic.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screen, vertical = Spacing.sm)
            .background(MaterialTheme.colorScheme.surface, Radius.cardShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape)
            .padding(Spacing.lg)
            .testTag(A11y.Chat.BROADCAST_CARD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Avatar(card.sender, state.displayName(card.sender), size = 32.dp, photoVersion = state.avatars[card.sender])
        Column(Modifier.weight(1f)) {
            val head = when {
                card.mine -> stringResource(R.string.broadcast_for_you)
                card.recipient != null -> stringResource(R.string.broadcast_for, state.displayName(card.recipient))
                else -> stringResource(R.string.broadcast_label)
            }
            Text(head, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
            Text(broadcastStateLine(card), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            card.done -> Text(
                "✓ " + stringResource(if (card.mode == Broadcast.Mode.Ack) R.string.broadcast_ack else R.string.broadcast_done),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(A11y.Chat.BROADCAST_DONE_MARK),
            )
            card.mine -> Button(
                onClick = {
                    sent = true
                    scope.launch { if (!onDone()) sent = false }
                },
                enabled = !sent,
                modifier = Modifier.testTag(A11y.Chat.BROADCAST_DONE),
            ) { Text(broadcastDoneLabel(card.mode)) }
        }
    }
}

/** The end of a done broadcast thread names who did it (web broadcastDoneLine): "✓ Ana fez isso" / "está ciente". */
@Composable
fun BroadcastDoneLine(state: RoomState, epic: Epic) {
    val who = Broadcast.doneBy(epic) ?: return
    val card = Broadcast.card(epic, state.me) ?: return
    val name = state.displayName(who)
    Text(
        "✓ " + stringResource(if (card.mode == Broadcast.Mode.Ack) R.string.broadcast_got else R.string.broadcast_did, name),
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screen, vertical = Spacing.lg)
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape)
            .padding(Spacing.lg)
            .testTag(A11y.Chat.BROADCAST_END),
        fontWeight = FontWeight.SemiBold,
    )
}
