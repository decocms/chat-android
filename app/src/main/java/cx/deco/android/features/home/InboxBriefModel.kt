package cx.deco.android.features.home

import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.SentVia
import cx.deco.android.core.chat.params
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.put
import java.util.UUID

/** What the summary does outside its room, through the routes the web uses (web room-scope `briefPort`). */
interface BriefPort {
    /** "Concluir": each thread is marked done and its waits are cleared. False: a part failed. */
    suspend fun done(rows: List<InboxBrief.Row>): Boolean

    /** "Adiar": hidden from the summary until then. */
    suspend fun snooze(row: InboxBrief.Row, untilMs: Long): Boolean

    /** "Lembrar": your short line in the thread, after your confirm. */
    suspend fun remind(row: InboxBrief.Row, text: String): Boolean

    /** "Não fechar" / "Manter aberta": not offered as done again until the thread has a newer line. */
    suspend fun keep(row: InboxBrief.Row): Boolean
}

class ApiBriefPort(private val api: ChatApi, private val realtime: ChatRealtime, private val me: MeRepository?) : BriefPort {
    override suspend fun done(rows: List<InboxBrief.Row>): Boolean = attempt {
        val threads = coroutineScope {
            rows.filter { it.thread != MAIN_THREAD }.map { row ->
                async {
                    try {
                        api.threadDone(row.book, row.thread)
                        true
                    } catch (e: ApiException) {
                        // Done already (elsewhere, or by someone else): nothing left to do there.
                        e.status == 404
                    }
                }
            }.awaitAll()
        }
        val refs = rows.flatMap { row ->
            (row as? InboxBrief.Need)?.refs.orEmpty().map { Triple(row.book, it, row.thread.takeIf { t -> t != MAIN_THREAD }) }
        }
        val cleared = refs.isEmpty() || runCatching { api.resolveWaits(refs) }.isSuccess
        if (threads.isNotEmpty() || refs.isNotEmpty()) runCatching { me?.load() }
        cleared && threads.all { it }
    }

    override suspend fun snooze(row: InboxBrief.Row, untilMs: Long): Boolean = attempt {
        api.snoozeBrief(row.book, row.thread, untilMs)
        true
    }

    override suspend fun keep(row: InboxBrief.Row): Boolean = attempt {
        api.keepBrief(row.book, row.thread)
        true
    }

    override suspend fun remind(row: InboxBrief.Row, text: String): Boolean = attempt {
        realtime.once(row.book, row.thread, "msg", params {
            put("thread", row.thread)
            put("text", text)
            put("files", JsonArray(emptyList()))
            put("client_id", UUID.randomUUID().toString())
            put("sent_via", SentVia.ANDROID)
        })
        true
    }

    private suspend fun attempt(block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}

/**
 * One summary's local state (web `SmartBrief.svelte` + `brief.ts`): what left it here, the receipts, the triage, and
 * the action waiting its 5 s of "Desfazer" before it goes to the server. Kept per message for the app's life
 * ([InboxBriefs]), so opening a thread from the triage and coming back finds it where it was.
 */
class InboxBriefModel(
    brief: InboxBrief,
    private val port: BriefPort,
    private val scope: CoroutineScope,
    private val windowMs: Long = 5_000,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Triage(val keys: List<String>, val at: Int)

    /**
     * What "Desfazer" undoes: the label is [label] with [n] (Concluir N), one row done, snoozed or kept open. [inline]:
     * a "parece concluída" row handled in its list, whose receipt takes the row's place (not the line under the summary).
     */
    data class Pending(
        val label: Label,
        val n: Int,
        val keys: List<String>,
        val receipts: List<Brief.Receipt>,
        val inline: Boolean = false,
        internal val run: suspend () -> Boolean,
    )

    enum class Label { DoneMany, DoneOne, Snoozed, Kept }

    data class State(
        val brief: InboxBrief,
        val gone: List<String> = emptyList(),
        val receipts: List<Brief.Receipt> = emptyList(),
        val triage: Triage? = null,
        val pending: Pending? = null,
        /** The stuck row whose "Lembrar" is asking for a confirm. */
        val asking: String? = null,
        val sending: Boolean = false,
        val failed: Boolean = false,
    ) {
        val groups: Brief.Groups get() = Brief.groups(brief, gone)
        val queue: List<InboxBrief.Row> get() = Brief.triageRows(brief, gone)

        /** "Parecem concluídas": its rows, and the receipt of the one just handled in it. */
        val doneList: List<Brief.DoneItem>
            get() = Brief.doneList(
                brief, gone,
                pending?.takeIf { it.inline && it.keys.size == 1 }?.let { p -> p.keys[0] to (p.receipts.firstOrNull()?.did ?: Brief.Did.Done) },
            )

        /** The triage's row on screen and its index, or null (not triaging, or at its end). */
        val current: Pair<InboxBrief.Row, Int>?
            get() {
                val t = triage ?: return null
                for (i in t.at until t.keys.size) {
                    val key = t.keys[i]
                    if (key in gone) continue
                    Brief.row(brief, key)?.let { return it to i }
                }
                return null
            }

        val ended: Boolean get() = triage != null && current == null
        val counts: Brief.Counts get() = Brief.counts(receipts)
    }

    private val _state = MutableStateFlow(State(brief))
    val state: StateFlow<State> = _state.asStateFlow()
    private var timer: Job? = null

    /** The server edited the message (a later open the same day): keep what was done here. */
    fun update(brief: InboxBrief) = _state.update { if (it.brief == brief) it else it.copy(brief = brief) }

    // ---- what removes rows: 5 s of "Desfazer", then the server ----

    private fun later(label: Label, n: Int, keys: List<String>, receipts: List<Brief.Receipt>, inline: Boolean = false, run: suspend () -> Boolean) {
        flush()
        val p = Pending(label, n, keys, receipts, inline, run)
        _state.update { it.copy(gone = it.gone + keys, receipts = it.receipts + receipts, pending = p, failed = false) }
        timer = scope.launch {
            delay(windowMs)
            commit(p)
        }
    }

    private suspend fun commit(p: Pending) {
        _state.update { if (it.pending === p) it.copy(pending = null) else it }
        val ok = try {
            p.run()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!ok) _state.update { s -> s.copy(gone = s.gone - p.keys.toSet(), receipts = s.receipts.filter { r -> p.receipts.none { it === r } }, failed = true) }
    }

    /** A newer action sends the waiting one now. */
    fun flush() {
        val p = _state.value.pending ?: return
        timer?.cancel()
        timer = null
        _state.update { it.copy(pending = null) }
        scope.launch { commit(p) }
    }

    fun undo() {
        val p = _state.value.pending ?: return
        timer?.cancel()
        timer = null
        _state.update { s ->
            val triage = s.triage?.let { t ->
                // In the triage, the row comes back as the current one.
                val at = if (p.keys.size == 1) t.keys.indexOf(p.keys[0]) else -1
                if (at >= 0) t.copy(at = at) else t
            }
            s.copy(
                pending = null,
                gone = s.gone - p.keys.toSet(),
                receipts = s.receipts.filter { r -> p.receipts.none { it === r } },
                triage = triage,
            )
        }
    }

    fun concludeAll() {
        val rows = _state.value.groups.done
        if (rows.isEmpty()) return
        later(
            Label.DoneMany, rows.size, rows.map { it.key },
            listOf(Brief.Receipt("batch:${rows.size}:${now()}", "", Brief.Did.Done, n = rows.size)),
        ) { port.done(rows) }
    }

    /** [inline]: from its row in "Parecem concluídas" (✓), its receipt in the row's place. */
    fun conclude(row: InboxBrief.Row, inline: Boolean = false) =
        later(Label.DoneOne, 1, listOf(row.key), listOf(Brief.Receipt(row.key, row.title, Brief.Did.Done)), inline) { port.done(listOf(row)) }

    /** "Não fechar" (x on its row, [inline]) or "Manter aberta" (triage): 5 s of "Desfazer", then the server. */
    fun keep(row: InboxBrief.Row, inline: Boolean = false) =
        later(Label.Kept, 1, listOf(row.key), listOf(Brief.Receipt(row.key, row.title, Brief.Did.Kept)), inline) { port.keep(row) }

    fun snooze(row: InboxBrief.Row) {
        val until = Brief.tomorrowAt9(now())
        later(Label.Snoozed, 1, listOf(row.key), listOf(Brief.Receipt(row.key, row.title, Brief.Did.Snoozed))) { port.snooze(row, until) }
    }

    // ---- "Lembrar": a confirm, then your line in the thread ----

    fun ask(key: String?) = _state.update { it.copy(asking = key, failed = false) }

    fun remindText(row: InboxBrief.Stuck, template: String): String? = row.who?.let { template.format(Brief.remindTag(it)) }

    fun remind(row: InboxBrief.Stuck, text: String) {
        val who = row.who ?: return
        if (_state.value.sending) return
        _state.update { it.copy(sending = true, failed = false) }
        scope.launch {
            val ok = try {
                port.remind(row, text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            _state.update { s ->
                if (!ok) return@update s.copy(sending = false, asking = null, failed = true)
                val gone = s.copy(
                    sending = false,
                    asking = null,
                    gone = s.gone + row.key,
                    receipts = s.receipts + Brief.Receipt(row.key, row.title, Brief.Did.Reminded, who = who.name),
                )
                val at = s.triage?.keys?.indexOf(row.key) ?: -1
                if (at >= 0) gone.copy(triage = s.triage!!.copy(at = at + 1)) else gone
            }
        }
    }

    // ---- the triage: one row at a time ----

    fun startTriage() {
        val queue = _state.value.queue
        if (queue.isEmpty()) return
        flush()
        _state.update { it.copy(triage = Triage(queue.map { r -> r.key }, 0), asking = null) }
    }

    fun stopTriage() = _state.update { it.copy(triage = null) }

    /** On to the row after the current one. */
    fun next() {
        val index = _state.value.current?.second ?: return
        _state.update { s -> s.copy(triage = s.triage?.copy(at = index + 1)) }
    }

    enum class Act { Conclude, Snooze, Reply, Keep, Open, Next }

    companion object {
        /** A "parece concluída" takes no Adiar nor Responder; the other rows no Manter aberta (web SmartBrief act). */
        fun allows(row: InboxBrief.Row, act: Act): Boolean =
            if (row is InboxBrief.Done) act != Act.Snooze && act != Act.Reply else act != Act.Keep
    }

    /**
     * A triage button (web SmartBrief act). On a "parece concluída" row: Concluir, Manter aberta, Abrir (no Adiar nor
     * Responder); on the others no Manter aberta. Reply and Open return the row to open (its thread); Open stays on it.
     */
    fun act(act: Act): InboxBrief.Row? {
        val (row, index) = _state.value.current ?: return null
        if (!allows(row, act)) return null
        when (act) {
            Act.Conclude -> conclude(row)
            Act.Snooze -> snooze(row)
            Act.Keep -> keep(row)
            Act.Reply -> _state.update {
                it.copy(gone = it.gone + row.key, receipts = it.receipts + Brief.Receipt(row.key, row.title, Brief.Did.Replied))
            }
            Act.Open -> return row
            Act.Next -> Unit
        }
        _state.update { s -> s.copy(triage = s.triage?.copy(at = index + 1)) }
        return row.takeIf { act == Act.Reply }
    }
}

/** The summaries' models for the app's life, by room and message (the web keeps them per tab). */
object InboxBriefs {
    private val models = HashMap<String, InboxBriefModel>()

    /** Sends outlive the screen: leaving the Inbox does not drop a "Concluir" waiting its 5 s. */
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    fun model(room: String, message: Long, brief: InboxBrief, port: () -> BriefPort): InboxBriefModel = synchronized(models) {
        models.getOrPut("$room:$message") { InboxBriefModel(brief, port(), scope) }.also { it.update(brief) }
    }

    /** Sign-out: nothing of the last account stays. */
    fun clear() = synchronized(models) { models.clear() }
}
