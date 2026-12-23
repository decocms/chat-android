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
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.TriagePeek
import cx.deco.android.core.chat.TriageThread
import cx.deco.android.core.chat.Message
import cx.deco.android.deco
import cx.deco.android.features.home.BriefPort
import cx.deco.android.features.home.InboxBriefModel
import cx.deco.android.features.home.InboxBriefView
import cx.deco.android.features.home.InboxBriefs
import kotlinx.coroutines.awaitCancellation

/**
 * chat's summary of the day in the smart Inbox with made-up rows, no server
 * (`--es brief summary|remind|triage|stamp|saving|failed|end|shortcut`). Its actions go nowhere ([Nowhere]). `triage`:
 * the focus mode on its first item, with a made-up peek and thread (inbox.triage-focus); `stamp`: back on an item
 * already concluded (another action reopens it); `saving`: Concluir on its way (the server does not answer: no stamp,
 * the actions wait); `failed`: Concluir refused ("Não deu para salvar"); `end`: back from a triage that concluded one
 * and snoozed one.
 */
@Composable
fun BriefGallery(activity: ComponentActivity, mode: String) {
    val now = remember { System.currentTimeMillis() }
    val brief = remember { sample(now) }
    val message = remember { Message(id = 1, author = "ai", ts = now.toDouble() - 60_000, text = "") }
    remember(mode) {
        val model = InboxBriefs.model(ROOM, message.id, brief) {
            when (mode) {
                "saving" -> Nowhere { awaitCancellation() }
                "failed" -> Nowhere { false }
                else -> Nowhere { true }
            }
        }
        when (mode) {
            "remind" -> model.ask(brief.stuck.first().key)
            "triage" -> model.startTriage()
            "saving", "failed" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
            }
            "stamp" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.go(0)
            }
            "end" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.settle(Brief.Did.Snoozed)
                model.exit()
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

/** [save]: how the server answers E, S and M (and the reopen before another action). */
private class Nowhere(private val save: suspend () -> Boolean) : BriefPort {
    override suspend fun reopen(row: InboxBrief.Row) = save()
    override suspend fun done(rows: List<InboxBrief.Row>) = save()
    override suspend fun snooze(row: InboxBrief.Row, untilMs: Long) = save()
    override suspend fun remind(row: InboxBrief.Row, text: String) = true
    override suspend fun keep(row: InboxBrief.Row) = save()

    override suspend fun peek(rows: List<InboxBrief.Row>) = rows.take(1).map {
        TriagePeek(
            bookId = it.book, thread = it.thread,
            summary = "A Bia comparou as duas propostas do Q1. A B custa menos e entrega em fevereiro; " +
                "falta você decidir qual seguimos para ela abrir as tarefas.",
            lastTs = System.currentTimeMillis().toDouble(),
            prs = listOf(TriagePeek.Pr("https://github.com/decocms/chat/pull/1643", "chat", 1643)),
            files = listOf(TriagePeek.File("f1", "propostas-q1.pdf", "application/pdf")),
        )
    }

    override suspend fun thread(row: InboxBrief.Row): TriageThread {
        val now = System.currentTimeMillis().toDouble()
        val min = 60_000.0
        val bia = "bia@deco.cx"
        val me = "ana@deco.cx"
        fun m(id: Long, who: String, ago: Double, text: String, kind: String? = null, agent: String? = null) =
            Message(id = id, thread = row.thread, author = who, ts = now - ago, text = text, kind = kind, agentName = agent, via = agent?.let { "Claude Opus 5.5" })
        return TriageThread(
            messages = listOf(
                m(1, bia, 1500 * min, "Subi as duas propostas do Q1 no doc da thread."),
                m(2, me, 1490 * min, "Boa! Hoje olho com calma."),
                m(3, bia, 1488 * min, "Combinado."),
                m(4, bia, 40 * min, "Resumo rápido:\n\n- **A**: R$ 48 mil, entrega em março\n- **B**: R$ 39 mil, entrega em fevereiro"),
                m(5, bia, 38 * min, "Eu iria de **B**, mas é você quem decide.", kind = null),
                m(6, bia, 12 * min, "Comparei os riscos das duas: a B depende do time de dados livre em janeiro, que já está confirmado.", kind = "agent", agent = "claude"),
                m(7, bia, 6 * min, "Qual das duas propostas seguimos?"),
            ),
            names = mapOf(bia to "Bia", me to "Ana"),
            me = me,
            more = true,
        )
    }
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
