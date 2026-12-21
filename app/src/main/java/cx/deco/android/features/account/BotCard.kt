package cx.deco.android.features.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.RoomBot
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.designsystem.DecoSheet
import java.text.DateFormat
import java.util.Date

/**
 * profile.bot-card (web profile/CardPopover.svelte + AgentCard.svelte `bot`): a tap on a channel bot's face opens its
 * card: its picture, @name with the BOT tag ("Bot instalado nesta sala"), "Criado por <quem>" and "Criado em <data>"
 * from the room's bots list (web botInfo.ts botInfoOf), and "Gerenciar" where a person's card has "Mandar mensagem":
 * the room's Pessoas, its Bots section with this bot's row in view ([onManage]; any member may manage a bot).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotCardSheet(roomId: String, botId: String, fallbackName: String, onDismiss: () -> Unit, onManage: (() -> Unit)? = null) {
    val api = LocalAppContainer.current.api
    val origin = LocalChatOrigin.current
    val bot by produceState<RoomBot?>(null, roomId, botId) {
        value = runCatching { api.roomBots(roomId).firstOrNull { it.id == botId } }.getOrNull()
    }
    val picture = origin?.newBuilder()?.addPathSegments("api/books")?.addPathSegment(roomId)?.addPathSegment("bot-avatar")
        ?.addPathSegment(botId)?.build()?.toString()
    DecoSheet(onDismiss = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                Modifier.widthIn(max = 320.dp).fillMaxWidth().testTag("profile.botCard"),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                        Text("⚡", fontSize = 32.sp)
                        if (picture != null) AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp))
                    }
                    Text("@" + (bot?.name?.takeIf { it.isNotBlank() } ?: fallbackName), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.profile_bot_tag),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("profile.botCard.tag"),
                    )
                    bot?.let { b ->
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            b.createdByName?.takeIf { it.isNotBlank() }?.let {
                                Text(stringResource(R.string.profile_bot_created_by, it), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("profile.botCard.by"))
                            }
                            if (b.createdAt > 0) {
                                Text(
                                    stringResource(R.string.profile_bot_created_at, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(b.createdAt.toLong()))),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("profile.botCard.at"),
                                )
                            }
                        }
                    }
                }
            }
            if (onManage != null) {
                androidx.compose.material3.Button(
                    onClick = onManage,
                    modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().padding(top = 8.dp).testTag("profile.botCard.manage"),
                ) { Text(stringResource(R.string.profile_bot_manage)) }
            }
        }
    }
}
