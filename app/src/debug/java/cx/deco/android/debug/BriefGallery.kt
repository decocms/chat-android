package cx.deco.android.debug

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.Message
import cx.deco.android.deco
import cx.deco.android.features.account.InboxShortcut
import cx.deco.android.features.home.BriefPort
import cx.deco.android.features.home.InboxBriefModel
import cx.deco.android.features.home.InboxBriefView
import cx.deco.android.features.home.InboxBriefs

/**
 * chat's summary of the day in the smart Inbox with made-up rows, no server
 * (`--es brief summary|remind|triage|end|shortcut`). Its actions go nowhere ([Nowhere]).
 */
@Composable
fun BriefGallery(activity: ComponentActivity, mode: String) {
    val now = remember { System.currentTimeMillis() }
    val brief = remember { sample(now) }
    val message = remember { Message(id = 1, author = "ai", ts = now.toDouble() - 60_000, text = "") }
    remember(mode) {
        val model = InboxBriefs.model(ROOM, message.id, brief) { Nowhere }
        when (mode) {
            "remind" -> model.ask(brief.stuck.first().key)
            "triage" -> {
                model.startTriage()
                model.act(InboxBriefModel.Act.Conclude)
                model.act(InboxBriefModel.Act.Snooze)
            }
            "end" -> {
                model.startTriage()
                model.act(InboxBriefModel.Act.Conclude)
                model.act(InboxBriefModel.Act.Snooze)
                repeat(4) { model.act(InboxBriefModel.Act.Next) }
                model.flush()
            }
        }
        true
    }
    CompositionLocalProvider(LocalAppContainer provides activity.deco) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (mode == "shortcut") {
                    Text("Threads", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    InboxShortcut(2, onOpen = {})
                    return@Column
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("chat", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("08:38", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                InboxBriefView(message, brief, ROOM)
            }
        }
    }
}

private const val ROOM = "si0123456789abcdef0123"

private object Nowhere : BriefPort {
    override suspend fun done(rows: List<InboxBrief.Row>) = true
    override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = true
    override suspend fun remind(row: InboxBrief.Row, text: String) = true
}

private fun sample(now: Long): InboxBrief {
    val min = 60_000.0
    fun need(i: Int, title: String, room: String, verb: String, ago: Double, line: String) =
        InboxBrief.Need("b$i/ep$i", "b$i", room, "ep$i", title, now - ago, verb, who = "Bia", line = line, refs = listOf("m$i"))
    return InboxBrief(
        v = 1, day = "2026-12-17", at = now.toDouble(), name = "Ana",
        needs = listOf(
            need(1, "Plano do Q1", "Produto", "decide", 6 * min, "Qual das duas propostas seguimos?"),
            need(2, "Frete grátis", "Loja", "approve", 3 * min, "Seu Claude pede permissão para publicar"),
            need(3, "Loja", "Loja", "review", 180 * min, "Revisar o texto da busca vazia"),
            need(4, "Preço do plano anual", "Produto", "reply", 12 * min, "Fechamos em 10%?"),
        ),
        done = listOf(
            InboxBrief.Done("b5/ep5", "b5", "Produto", "ep5", "Review #1308", now - 300 * min, "delivered"),
            InboxBrief.Done("b6/ep6", "b6", "Produto", "ep6", "Paridade do layout", now - 1200 * min, "said", "Os dois lados batem, pronto pra fechar"),
        ),
        stuck = listOf(
            InboxBrief.Stuck(
                "b7/ep7", "b7", "Produto", "ep7", "Webhook do PR feed", now - 3 * 1440 * min,
                who = InboxBrief.Person("bia@deco.cx", "Bia"), line = "Bia, é por sala. Consegue trocar?",
            ),
        ),
        total = InboxBrief.Total(needs = 4, done = 2, stuck = 1),
    )
}
