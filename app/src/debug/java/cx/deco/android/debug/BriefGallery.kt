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
import cx.deco.android.features.home.LocalBriefUndoHold
import kotlinx.coroutines.awaitCancellation
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.ChatRoom
import cx.deco.android.features.home.LocalTriageRooms
import cx.deco.android.features.home.TriageReply
import cx.deco.android.features.home.TriageRooms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * chat's summary of the day in the smart Inbox with made-up rows (the v5 mock's), no server
 * (`--es brief summary|remind|sheet|sweep|triage|stamp|dismissed|saving|failed|end|endline|partial|shortcut`). Its actions
 * go nowhere ([Nowhere]). `sheet`: a long press on a row that came back ("voltou: …"); `sweep`: "Dispensar N paradas…"
 * open; `triage`: the focus mode on its first item, with a made-up peek and thread (inbox.triage-focus); `stamp`: back on
 * an item already concluded (another action reopens it); `dismissed`: back on an item dismissed with D (only Concluir
 * left); `saving`: Concluir on its way (the server does not answer: no stamp, the actions wait); `failed`: Concluir
 * refused ("Não deu para salvar"); `end`: "Tudo em dia" after a whole triage; `endline`: the same once seen (one line);
 * `partial`: stopped midway (the summary with "Continuar triagem" and "Feito hoje: N · N esperando"). decocms/chat#1763:
 * `queue`: the triage's top after two actions ("Feito hoje: 2 · N esperando"); `answered`: a thread that got a new ask
 * after Concluir is back next, "voltou: nova resposta"; `undo`: "Desfazer" after Concluir on a row of the summary;
 * `triageundo`: the same over the triage; `undofail`: "Não deu para desfazer." with "Tentar de novo"; `dismissedlist`:
 * "Dispensadas hoje" open; `restored`: a row brought back, "voltou: você trouxe de volta". `replyat`: Responder open, the room's composer with its @
 * list; `replysending`: a reply on its way ("enviando…", the actions wait); `replyfailed`: refused ("Não enviada", Tentar
 * de novo, Apagar); `replysent`: taken (the server's copy in the thread, "respondida"; shown back on the item).
 */
@Composable
fun BriefGallery(activity: ComponentActivity, mode: String) {
    val now = remember { System.currentTimeMillis() }
    val brief = remember { sample(now, restored = mode == "restored") }
    val message = remember { Message(id = 1, author = "ai", ts = now.toDouble() - 60_000, text = "") }
    val replied = remember { mutableStateOf(false) }
    val model = remember(mode) {
        InboxBriefs.model(ROOM, message.id, brief) {
            when (mode) {
                "saving" -> Nowhere({ awaitCancellation() })
                "failed" -> Nowhere({ false })
                "undofail" -> Nowhere({ true }, undo = { false })
                else -> Nowhere({ true }, replied = { replied.value })
            }
        }
    }
    val rooms = remember(mode) { GalleryRooms(mode, replied) { model.go(0) } }
    remember(mode) {
        when (mode) {
            "remind" -> model.ask(brief.stuck.first().key)
            "sheet" -> model.hold(brief.needs[1].key)
            "sweep" -> model.openSweep()
            "triage", "replyat", "replysending", "replyfailed", "replysent" -> model.startTriage()
            "dismissed" -> {
                model.startTriage()
                model.settle(Brief.Did.Dismissed)
                model.go(0)
                model.closeUndo()
            }
            "saving", "failed" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
            }
            "stamp" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.go(0)
                model.closeUndo()
            }
            "end", "endline" -> {
                model.startTriage()
                val dids = listOf(Brief.Did.Done, Brief.Did.Snoozed, Brief.Did.Dismissed)
                repeat(model.state.value.items.size) { i ->
                    val item = model.state.value.items[model.state.value.at]
                    model.settle(if (item.row is InboxBrief.Done && i % 2 == 0) Brief.Did.Kept else dids[i % dids.size])
                }
                model.exit()
                model.closeUndo()
                if (mode == "endline") model.endShown()
            }
            "partial" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.settle(Brief.Did.Dismissed)
                model.settle(Brief.Did.Snoozed)
                model.exit()
                model.closeUndo()
            }
            "queue" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.settle(Brief.Did.Snoozed, Brief.tomorrowAt9(now))
                model.closeUndo()
            }
            "answered" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
                model.closeUndo()
                // The summary built again: the concluded thread got a new ask, so it is back, next.
                val first = brief.needs.first()
                model.update(brief.copy(needs = listOf(first.copy(refs = first.refs + "m1b", since = now - 2 * 60_000.0)) + brief.needs.drop(1)))
                model.go(model.state.value.items.indexOfFirst { it.key == first.key })
            }
            "undo", "undofail" -> {
                model.conclude(brief.needs.first())
                if (mode == "undofail") model.runUndo()
            }
            "triageundo" -> {
                model.startTriage()
                model.settle(Brief.Did.Done)
            }
            "dismissedlist" -> model.showDismissed(true)
        }
        true
    }
    CompositionLocalProvider(
        LocalAppContainer provides activity.deco,
        LocalTriageRooms provides rooms.takeIf { mode.startsWith("reply") },
        LocalBriefUndoHold provides true,
    ) {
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

/** [save]: how the server answers E, S and M (and the reopen before another action); [undo]: how it answers "Desfazer". */
private class Nowhere(
    private val save: suspend () -> Boolean,
    private val replied: () -> Boolean = { false },
    private val undo: suspend () -> Boolean = save,
) : BriefPort {
    private var concluded = false
    override suspend fun reopen(row: InboxBrief.Row) = if (concluded) undo() else save()
    override suspend fun unsnooze(row: InboxBrief.Row, nowMs: Long) = undo()
    override suspend fun unkeep(row: InboxBrief.Row) = undo()
    override val canUndismiss get() = true
    override suspend fun undismiss(row: InboxBrief.Row, via: String) = undo()
    override suspend fun done(rows: List<InboxBrief.Row>) = save().also { concluded = it }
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
            ) + listOfNotNull(if (replied()) Message(id = 8, thread = row.thread, author = me, ts = now - 1000, text = REPLY, clientId = "gallery-reply") else null),
            names = mapOf(bia to "Bia", me to "Ana"),
            me = me,
            more = true,
        )
    }
}

private fun sample(now: Long, restored: Boolean = false): InboxBrief {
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
        need(1, "Plano do Q1: três frentes", "Vendas", "decide", 2 * day, "Qual das três frentes seguimos?", back = if (restored) "restored" else null),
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
        dismissed = listOf(
            InboxBrief.Dismissed("b15/ep15", "b15", "Marketing", "ep15", "Pauta da reunião de sexta", now - 40 * min),
            InboxBrief.Dismissed("b16/ep16", "b16", "Loja Aurora", "ep16", "Fotos novas da coleção de verão", now - 3 * hour),
        ),
    )
}

private const val REPLY = "Pode seguir com a B, @bia. Obrigada!"

/** The triage's reply over a made-up room (members for the @ list); [mode] says how its send ends. */
private class GalleryRooms(private val mode: String, private val replied: MutableState<Boolean>, private val back: () -> Unit) : TriageRooms {
    override val startReplying get() = true

    override fun open(row: InboxBrief.Row, scope: CoroutineScope): Pair<ChatRoom, () -> Unit> {
        val me = "ana@deco.cx"
        val people = listOf(me, "bia@deco.cx", "bruno@deco.cx", "beatriz.souza@deco.cx")
        val state = MutableStateFlow(
            RoomState(
                title = row.room, me = me, members = people, loaded = true,
                names = mapOf(me to "Ana", "bia@deco.cx" to "Bia", "bruno@deco.cx" to "Bruno Martins", "beatriz.souza@deco.cx" to "Beatriz Souza"),
            ),
        )
        val room = object : ChatRoom {
            override val roomId = row.book
            override val state = state
            override val thread = MutableStateFlow(row.thread)
            override val loadingOlder = MutableStateFlow(false)
            override val events = emptyFlow<RoomEvent>()
            override fun open(thread: String) {}
            override fun loadOlder() {}
            override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) {
                when (mode) {
                    "replysending" -> awaitCancellation()
                    "replyfailed" -> throw java.io.IOException("gallery: refused")
                    else -> {
                        replied.value = true
                        scope.launch { delay(1_500); back() }
                    }
                }
            }
            override suspend fun command(method: String, params: JsonObject) {}
            override suspend fun upload(bytes: ByteArray, name: String, type: String): Attachment = throw java.io.IOException("gallery")
        }
        return room to {}
    }

    override fun opened(reply: TriageReply) {
        val thread = reply.row.thread
        if (mode == "replyat") {
            reply.model.setDraft("@b", thread)
            return
        }
        reply.model.setDraft(REPLY, thread)
        reply.model.send()
    }
}
