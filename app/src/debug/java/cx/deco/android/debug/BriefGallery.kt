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
 * chat's summary of the day in the smart Inbox with made-up rows (the v5 mock's), no server
 * (`--es brief summary|remind|sheet|sweep|triage|stamp|dismissed|saving|failed|end|endline|partial|shortcut`). Its actions
 * go nowhere ([Nowhere]). `sheet`: a long press on a row that came back ("voltou: …"); `sweep`: "Dispensar N paradas…"
 * open; `triage`: the focus mode on its first item, with a made-up peek and thread (inbox.triage-focus); `stamp`: back on
 * an item already concluded (another action reopens it); `dismissed`: back on an item dismissed with D (only Concluir
 * left); `saving`: Concluir on its way (the server does not answer: no stamp, the actions wait); `failed`: Concluir
 * refused ("Não deu para salvar"); `end`: "Tudo em dia" after a whole triage; `endline`: the same once seen (one line);
 * `partial`: stopped midway ("X de Y · faltam N", Continuar).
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
            "sheet" -> model.hold(brief.needs[1].key)
            "sweep" -> model.openSweep()
            "triage" -> model.startTriage()
            "dismissed" -> {
                model.startTriage()
                model.settle(Brief.Did.Dismissed)
                model.go(0)
            }
            "saving", "failed" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
            }
            "stamp" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.go(0)
            }
            "end", "endline" -> {
                model.startTriage()
                val dids = listOf(Brief.Did.Done, Brief.Did.Snoozed, Brief.Did.Dismissed)
                repeat(model.state.value.items.size) { i ->
                    val item = model.state.value.items[model.state.value.at]
                    model.settle(if (item.row is InboxBrief.Done && i % 2 == 0) Brief.Did.Kept else dids[i % dids.size])
                }
                model.exit()
                if (mode == "endline") model.endShown()
            }
            "partial" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.settle(Brief.Did.Dismissed)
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
    override suspend fun dismiss(rows: List<InboxBrief.Row>, via: String) = save()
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
    val hour = 60 * min
    val day = 24 * hour
    fun need(i: Int, title: String, room: String, verb: String, ago: Double, line: String, back: String? = null) =
        InboxBrief.Need("b$i/ep$i", "b$i", room, "ep$i", title, now - ago, verb, who = "Bia", line = line, refs = listOf("m$i"), back = back)
    fun stuck(i: Int, title: String, room: String, ago: Double, who: String) = InboxBrief.Stuck(
        "b$i/ep$i", "b$i", room, "ep$i", title, now - ago,
        who = InboxBrief.Person("${who.lowercase()}@deco.cx", who), line = "Consegue olhar?",
    )
    fun sweep(n: InboxBrief.Need, why: String) = InboxBrief.Sweep(n.key, n.book, n.room, n.thread, n.title, n.since, n.verb, why, n.refs)
    val needs = listOf(
        need(1, "Plano do Q1: três frentes", "Vendas", "decide", 2 * day, "Qual das três frentes seguimos?"),
        need(2, "Frete grátis acima de R$ 199", "Loja Aurora", "approve", 5 * hour, "Seu Claude pede permissão para publicar", back = "agent"),
        need(3, "Copy do onboarding", "Produto", "reply", 5 * day, "Ficou bom assim?"),
        need(4, "Revisar o mock do Inbox", "deco.chat", "review", 1 * day, "Revisar o v5"),
        need(5, "Preço do plano anual", "Vendas", "reply", 3 * day, "Fechamos em 10%?"),
        need(6, "Release notes da 1.11", "Desktop", "approve", 6 * hour, "Posso publicar?"),
    )
    val beyond = InboxBrief.Sweep("b14/ep14", "b14", "Produto", "ep14", "Texto do e-mail de boas-vindas", now - 6 * day, "review", "resolved", listOf("m14"))
    return InboxBrief(
        v = 1, day = "2026-12-17", at = now.toDouble(), name = "Ana",
        needs = needs,
        done = listOf(
            InboxBrief.Done("b7/ep7", "b7", "Desktop", "ep7", "Deploy da 1.11.196", now - 300 * min, "delivered"),
            InboxBrief.Done("b8/ep8", "b8", "Android", "ep8", "Corrigir login no Android", now - 1200 * min, "tasks"),
            InboxBrief.Done("b9/ep9", "b9", "Infra", "ep9", "Migrar o DNS", now - 1500 * min, "said", "Pronto pra fechar"),
        ),
        stuck = listOf(
            stuck(10, "Contrato da Aurora", "Contratos", 4 * day, "Bruno"),
            stuck(11, "Orçamento do coffee", "Eventos", 3 * day, "Carla"),
            stuck(12, "Banner de Natal", "Loja Aurora", 2 * day, "Dani"),
        ),
        total = InboxBrief.Total(needs = 7, done = 3, stuck = 3),
        sweep = listOf(sweep(needs[2], "read"), sweep(needs[4], "moved"), beyond),
    )
}
