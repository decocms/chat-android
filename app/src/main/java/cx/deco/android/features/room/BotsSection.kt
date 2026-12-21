package cx.deco.android.features.room

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.AlertDialog
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import cx.deco.android.R
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.RoomBot
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

/**
 * The channel bots of one room (web hooks/BotsSection.svelte), at the foot of Pessoas: each bot with its picture, its
 * "Bot instalado nesta sala" tag and a remove button, and "Adicionar bot" (name and https URL). The token and the
 * signing secret come once, in the answer to the install, so the dialog shows them with copy buttons and they are gone
 * when it closes. A bot card's "Gerenciar" opens Pessoas here with that bot's row in view ([Bots.reveal]).
 */
object Bots {
    /** The bot whose row a card's "Gerenciar" asked to show (web RoomScene `manageBot`); Pessoas scrolls to it. */
    val reveal = MutableStateFlow<String?>(null)

    /** web botsApi.ts botUrlProblem: an https URL on port 443 (`{bot_id}` only in the path or the query). */
    fun urlProblem(raw: String): Boolean {
        val text = raw.trim()
        val authority = text.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
        if ("{bot_id}" in authority) return true
        val uri = runCatching { URI(text.replace("{bot_id}", "0123456789abcdef")) }.getOrNull() ?: return true
        return uri.scheme?.lowercase() != "https" || uri.host.isNullOrEmpty() || (uri.port != -1 && uri.port != 443)
    }

    /** A 409 handle_taken (shared/schemas.ts HandleTaken): who has the @ and a suggestion. */
    data class Taken(val by: String, val handle: String, val suggestion: String?)

    fun taken(e: Throwable): Taken? {
        val api = e as? ApiException ?: return null
        if (api.error != "handle_taken") return null
        val body = runCatching { ChatJson.parseToJsonElement(api.body.orEmpty()).jsonObject }.getOrNull() ?: return null
        return Taken(
            body["taken_by"]?.jsonPrimitive?.content.orEmpty(),
            body["handle"]?.jsonPrimitive?.content.orEmpty(),
            body["suggestion"]?.jsonPrimitive?.content,
        )
    }
}

/** Pessoas' Bots section: its header with "Adicionar bot", then one row per bot. */
internal fun LazyListScope.botsSection(
    bots: List<RoomBot>?,
    failed: Boolean,
    error: String?,
    picture: (RoomBot) -> String?,
    revealed: String?,
    onRetry: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (RoomBot) -> Unit,
) {
    item(key = "bots") {
        Row(Modifier.fillMaxWidth().padding(end = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Header(stringResource(R.string.bots_title)) }
            IconButton(onClick = onAdd, modifier = Modifier.padding(top = Spacing.md).testTag("people.bots.add")) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.bots_add), modifier = Modifier.size(18.dp))
            }
        }
    }
    error?.let { item(key = "bots-error") { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Spacing.xl)) } }
    when {
        failed -> item(key = "bots-failed") {
            Row(Modifier.padding(horizontal = Spacing.xl), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.bots_load_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
        bots == null -> Unit
        else -> bots.forEach { bot ->
            item(key = "bot:${bot.id}") {
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (revealed == bot.id) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                        .padding(horizontal = Spacing.screen, vertical = Spacing.sm)
                        .testTag("people.bot.${bot.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        Text("⚡", fontSize = 16.sp)
                        picture(bot)?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(32.dp)) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(bot.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.profile_bot_tag),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onRemove(bot) }, modifier = Modifier.testTag("people.bot.remove.${bot.id}")) {
                        Icon(painterResource(R.drawable.ic_room_close), contentDescription = stringResource(R.string.bots_remove_named, bot.name), tint = DecoColors.destructive)
                    }
                }
            }
        }
    }
}

/** "Adicionar bot": name and URL; then the token and the signing secret, once, with Copiar (web BotsSection dialog). */
@Composable
internal fun AddBotDialog(api: ChatApi, roomId: String, onAdded: (RoomBot) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var made by remember { mutableStateOf<RoomBot?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val noName = stringResource(R.string.bots_no_name)
    val badUrl = stringResource(R.string.bots_bad_url)
    val failed = stringResource(R.string.bots_add_failed)
    val reserved = stringResource(R.string.bots_handle_reserved)
    val takenText = stringResource(R.string.bots_handle_taken)
    val takenSuggest = stringResource(R.string.bots_handle_taken_suggest)
    fun install() {
        if (busy) return
        if (name.isBlank()) { formError = noName; return }
        if (Bots.urlProblem(url)) { formError = badUrl; return }
        busy = true
        formError = null
        scope.launch {
            runCatching { api.installBot(roomId, name.trim(), url.trim()) }
                .onSuccess { made = it; onAdded(it) }
                .onFailure { e ->
                    formError = Bots.taken(e)?.let { t ->
                        when {
                            t.by == "reserved" -> reserved.format(t.handle)
                            t.suggestion != null -> takenSuggest.format(t.handle, t.suggestion)
                            else -> takenText.format(t.handle)
                        }
                    } ?: failed
                }
            busy = false
        }
    }
    val done = made
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bots_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                if (done == null) {
                    Text(stringResource(R.string.bots_add_description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(name, { name = it; formError = null }, label = { Text(stringResource(R.string.bots_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("people.bots.name"))
                    OutlinedTextField(url, { url = it; formError = null }, label = { Text(stringResource(R.string.bots_url)) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("people.bots.url"))
                    Text(stringResource(R.string.bots_url_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(stringResource(R.string.bots_copy_now), style = MaterialTheme.typography.bodySmall, color = DecoColors.warning)
                    done.asked?.let { Text(stringResource(R.string.bots_asked, it, done.name), style = MaterialTheme.typography.bodySmall) }
                    fun copy(value: String) {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("deco.chat", value))
                    }
                    done.token?.let { Secret(stringResource(R.string.bots_token), it, "token") { copy(it) } }
                    done.signingSecret?.let { Secret(stringResource(R.string.bots_signing), it, "signing") { copy(it) } }
                }
                formError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            if (done == null) {
                TextButton(onClick = ::install, enabled = !busy, modifier = Modifier.testTag("people.bots.install")) { Text(stringResource(R.string.bots_add)) }
            } else {
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("people.bots.done")) { Text(stringResource(R.string.bots_done)) }
            }
        },
        dismissButton = { if (done == null) TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Secret(label: String, value: String, key: String, onCopy: () -> Unit) {
    var copied by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag("people.bots.secret.$key"))
            IconButton(onClick = { onCopy(); copied = true }) {
                Icon(
                    painterResource(if (copied) R.drawable.ic_chat_check else R.drawable.ic_chat_copy),
                    contentDescription = stringResource(if (copied) R.string.chat_code_copied else R.string.bots_copy),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
