package cx.deco.android.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.ChatMark
import cx.deco.android.features.welcome.ConnectCard
import cx.deco.android.features.welcome.LaterButton
import cx.deco.android.features.welcome.PromptCard
import cx.deco.android.features.welcome.WelcomeCopy
import cx.deco.android.features.welcome.WelcomeModel
import cx.deco.android.features.welcome.WelcomePrompt

/**
 * The welcome's "Qual IA você usa?" and the wait after a pick (`--es welcome connect|wait`, `--es lang pt|en`,
 * `--ei width 360`): the real cards of WelcomeChat in its line layout, over made-up progress, so "Conectar depois"
 * (deco.chat thread 84a670d1) can be checked without a new account. Nothing here talks to a server.
 */
@Composable
fun WelcomeGallery(mode: String, lang: String, width: Int) {
    var pick by remember { mutableStateOf(if (mode == "wait") "claude" else null) }
    var skipped by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf("idle") }
    fun say(key: String, vars: Map<String, Any> = emptyMap()) = WelcomeCopy.text(lang, key, vars)
    val client = pick?.let { WelcomeModel.AI_NAME[it] }.orEmpty()
    val live = WelcomeModel.NO_LIVE
    val lines = WelcomeModel.script(WelcomeModel.Progress(pick = pick, pickedAt = 1, skipped = skipped), live, say("skip"), WelcomeModel.Facts(1, null))
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
            Column(
                (if (width > 0) Modifier.width(width.dp) else Modifier.fillMaxWidth()).verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                lines.drop(2).forEachIndexed { i, item ->
                    val you = item is WelcomeModel.Line.You
                    val prev = lines.drop(2).getOrNull(i - 1)
                    val head = i == 0 || (prev is WelcomeModel.Line.You) != you
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.width(AvatarSize.message)) {
                            if (head) {
                                if (you) Avatar(EMAIL, "Ana Souza", size = AvatarSize.message) else ChatMark(AvatarSize.message)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (head) Text(if (you) "Ana Souza" else say("guide"), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium))
                            when (item) {
                                is WelcomeModel.Line.Guide -> Text(say(item.key, mapOf("client" to client)), style = MaterialTheme.typography.bodyLarge)
                                is WelcomeModel.Line.You -> Text(item.text, style = MaterialTheme.typography.bodyLarge)
                                WelcomeModel.Line.Connect -> ConnectCard(lang, pick, skipped, false, { pick = it; skipped = false }, { skipped = true })
                                WelcomeModel.Line.Prompt -> {
                                    PromptCard(lang, WelcomePrompt.of(pick ?: "claude", lang, "https://chat.decocms.com", "Ana Souza", EMAIL), copied, { copied = it },
                                        pick ?: "claude", EMAIL, client, live, false, "https://chat.decocms.com") {}
                                    if (!skipped) LaterButton(lang) { skipped = true }
                                }
                                else -> {}
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val EMAIL = "ana@empresa.com"
