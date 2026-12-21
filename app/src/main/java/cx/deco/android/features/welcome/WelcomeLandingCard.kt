package cx.deco.android.features.welcome

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.chat.Message
import cx.deco.android.core.ui.AgentFace
import cx.deco.android.core.ui.ChatMark
import kotlinx.coroutines.delay

/**
 * The welcome's end in the room it turned into (decocms/chat web/features/welcome/WelcomeLanding.svelte, over the
 * composer): how your agent's call went (it answers in the room itself), or @chat's welcome when you skipped it, then
 * a card to bring in who works on this with you. Only for the visit that landed in [roomId].
 */
@Composable
fun WelcomeLandingCard(
    roomId: String,
    link: String,
    name: String,
    messages: List<Message>,
    onInvite: () -> Unit,
    onConnect: () -> Unit,
    writeDoc: suspend (String) -> Boolean,
) {
    val landing by WelcomeLanding.current.collectAsStateWithLifecycle()
    val l = landing?.takeIf { it.room == roomId && !it.closed } ?: return
    val lang = stringResource(R.string.agents_stage_lang)
    fun say(key: String, vars: Map<String, Any> = emptyMap()) = WelcomeCopy.text(lang, key, vars)
    val context = LocalContext.current
    val agent = l.agent
    val answered = agent != null && agent.sentAt > 0 && messages.any { it.isAgent && it.ts >= agent.sentAt - 30_000 }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(agent?.sentAt) { while (agent != null && !answered) { delay(1_000); now = System.currentTimeMillis() } }
    val reading = agent != null && agent.sentAt > 0 && now - agent.sentAt > WelcomeLanding.READING_AFTER_MS
    // Skipped, in a room you made: a short start for its doc, once.
    LaunchedEffect(l.room) {
        if (agent != null || !l.made || l.doc) return@LaunchedEffect
        if (writeDoc(say("docTemplate", mapOf("room" to l.title, "idea" to l.idea, "name" to name)))) WelcomeLanding.update(l.room) { it.copy(doc = true) }
    }
    var copied by remember { mutableStateOf("idle") }
    val card = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)).padding(12.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).testTag("welcome.landing"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (agent != null) {
            if (!answered) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("welcome.landing.${agent.status}")) {
                    AgentFace("", agent.name, agent.kind, size = 20.dp)
                    when (agent.status) {
                        "away" -> {
                            Text(say("landAway", mapOf("agent" to agent.name)), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = onConnect) { Text(say("landTurnOn")) }
                        }
                        "failed" -> Text(say("landFailed", mapOf("agent" to agent.name)), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        else -> {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp)
                            Text(say(if (reading) "landReading" else "landCalled", mapOf("agent" to agent.name)), Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            Column(card.testTag("welcome.landing.chat"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChatMark(28.dp)
                    Text(say(if (l.doc) "landSkippedDoc" else "landSkipped", mapOf("room" to l.title)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedButton(onClick = onConnect) { Text(say("landConnect")) }
            }
        }
        Column(card.testTag("welcome.invite"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_room_people), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(say("inviteTitle"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { WelcomeLanding.update(l.room) { it.copy(closed = true) } }) {
                    Icon(painterResource(R.drawable.ic_room_close), say("close"), Modifier.size(14.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    copied = runCatching {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", link))
                        "done"
                    }.getOrDefault("failed")
                }, modifier = Modifier.testTag("welcome.invite.copy")) {
                    Icon(painterResource(if (copied == "done") R.drawable.ic_check else R.drawable.ic_room_link), null, Modifier.size(14.dp))
                    Text(say(if (copied == "done") "inviteCopied" else "inviteCopy"), Modifier.padding(start = 6.dp))
                }
                OutlinedButton(onClick = onInvite, modifier = Modifier.testTag("welcome.invite.email")) { Text(say("inviteEmail")) }
            }
            if (copied == "failed") SelectionContainer { Text(link, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
