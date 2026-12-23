package cx.deco.android.features.room

import cx.deco.android.core.ui.Radius
import android.content.ClipData
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.AlertDialog
import cx.deco.android.designsystem.Button
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import androidx.compose.ui.text.style.TextOverflow
import cx.deco.android.features.welcome.rememberInAppPrompt
import kotlinx.coroutines.launch

/**
 * The first steps inside a room (onboarding.welcome, onboarding.room-start),
 * pure so they are unit-tested. Web: `web/features/agents/AgentBanners.svelte`
 * and `room.ts` (the `vb.welcomed.<account>` and `vb.start.<room>` marks).
 */
object RoomStart {
    /** "Começando a sala": your own room (not a DM) with no thread yet, on main, until you close it. */
    fun showStart(state: RoomState, book: Book?, me: String?, thread: String, dismissed: Boolean): Boolean =
        state.loaded && !dismissed && me != null && book != null && !book.isDM && !book.isChatChannel &&
            book.owner.equals(me, ignoreCase = true) && state.epics.isEmpty() && thread == MAIN_THREAD

    /** The welcome: the first room someone else made that you open on this device, once per account. */
    fun showWelcome(book: Book?, me: String?, welcomed: Boolean): Boolean =
        !welcomed && me != null && book != null && !book.isDM && !book.isChatChannel && !book.owner.isNullOrBlank() && !book.owner.equals(me, ignoreCase = true)

    /** The welcome names the room only when it adds something ("Gimenes te chamou pra Gimenes" would not). */
    fun welcomeRoom(title: String, inviter: String): String? = title.trim().takeIf { it.isNotEmpty() && !it.equals(inviter.trim(), ignoreCase = true) }

    /** The other people in the room, by name (✓ Na sala: …), or empty (○ Só você aqui). */
    fun others(state: RoomState, me: String?): List<String> =
        state.members.filter { !it.equals(me, ignoreCase = true) }.map(state::displayName)

    /** Your agent has been in the room: it read it, or wrote here. */
    fun agentHere(state: RoomState, me: String?): Boolean {
        if (me == null) return false
        return state.receipts.any { it.person != true && it.email.equals(me, ignoreCase = true) } ||
            state.byId.values.any { it.isAgent && it.author.equals(me, ignoreCase = true) }
    }
}

/** This device's marks: welcome seen (per account) and the start card closed (per room). */
class RoomStartPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("room-start", Context.MODE_PRIVATE)
    fun welcomed(account: String) = prefs.getBoolean("welcomed.$account", false)
    fun setWelcomed(account: String) = prefs.edit { putBoolean("welcomed.$account", true) }
    fun startDismissed(room: String) = prefs.getBoolean("start.$room", false)
    fun dismissStart(room: String) = prefs.edit { putBoolean("start.$room", true) }
}

/** onboarding.room-start: the checklist over the chat of your new room; × closes it for good. */
@Composable
fun StartCard(state: RoomState, me: String?, onAgents: () -> Unit, onPeople: () -> Unit, onClose: () -> Unit) {
    val others = RoomStart.others(state, me)
    val here = RoomStart.agentHere(state, me)
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag(A11y.Room.START),
        shape = Radius.cardShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Text("✻", modifier = Modifier.padding(end = 10.dp, top = 2.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.start_title), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Line(true, stringResource(R.string.start_created))
                if (others.isEmpty()) {
                    Line(false, stringResource(R.string.start_alone), action = stringResource(R.string.start_invite), onAction = onPeople)
                } else {
                    Line(true, stringResource(R.string.start_members, others.joinToString(", ")))
                }
                if (here) {
                    Line(true, stringResource(R.string.start_agent_here))
                } else {
                    Line(false, stringResource(R.string.start_connect), action = stringResource(R.string.start_turn_on), onAction = onAgents)
                }
                Line(here, stringResource(R.string.start_doc_next), mark = if (here) "✻" else "○")
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp).testTag(A11y.Room.START_CLOSE)) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.nav_close))
            }
        }
    }
}

@Composable
private fun Line(done: Boolean, text: String, mark: String = if (done) "✓" else "○", action: String? = null, onAction: () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$mark $text", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f, fill = false))
        if (action != null) {
            TextButton(onClick = onAction, modifier = Modifier.padding(start = 4.dp)) { Text(action, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/**
 * onboarding.welcome: four steps the first time you open a room someone else
 * made — who called you, each brings their own agent, the context is
 * everyone's, and the line that connects your agent. Pular / × close it for good.
 */
@Composable
fun WelcomeDialog(inviter: String, room: String?, origin: String, roomId: String, onClose: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val prompt = rememberInAppPrompt(origin, roomId)
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.testTag(A11y.Room.WELCOME),
        title = {
            Text(
                stringResource(
                    when (step) {
                        0 -> R.string.welcome_title
                        1 -> R.string.welcome_own_agent
                        2 -> R.string.welcome_context
                        else -> R.string.welcome_connect
                    },
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when (step) {
                        0 -> (if (room != null) stringResource(R.string.welcome_to, inviter, room) else stringResource(R.string.welcome_here, inviter)) +
                            " " + stringResource(R.string.welcome_body)
                        1 -> stringResource(R.string.welcome_own_agent_body)
                        2 -> stringResource(R.string.welcome_context_body)
                        else -> stringResource(R.string.welcome_connect_body)
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (step == 3) {
                    val copied = stringResource(R.string.welcome_copied)
                    Text(
                        prompt,
                        fontFamily = cx.deco.android.designsystem.DecoFonts.mono,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
                    )
                    TextButton(
                        onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(copied, prompt))) } },
                        modifier = Modifier.testTag(A11y.Room.WELCOME_COPY),
                    ) { Text(stringResource(R.string.welcome_copy)) }
                }
                Text("${step + 1} / 4", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(onClick = { if (step == 3) onClose() else step++ }, modifier = Modifier.testTag(A11y.Room.WELCOME_NEXT)) {
                Text(stringResource(if (step == 3) R.string.welcome_enter else R.string.welcome_next))
            }
        },
        dismissButton = {
            TextButton(onClick = { if (step > 0) step-- else onClose() }, modifier = Modifier.testTag(A11y.Room.WELCOME_BACK)) {
                Text(stringResource(if (step > 0) R.string.welcome_back else R.string.welcome_skip))
            }
        },
    )
}
