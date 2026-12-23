package cx.deco.android.features.home

import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.SentVia
import cx.deco.android.core.chat.TriagePeek
import cx.deco.android.core.chat.TriageThread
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

    /**
     * The triage's other action on an item it concluded: the thread opens again first (room command `epic.status`
     * `doing`, as the sidebar's "Reabrir thread"; web `briefPort.reopen`). The waits the done cleared do not come back.
     */
    suspend fun reopen(row: InboxBrief.Row): Boolean

    /** "Adiar": hidden from the summary until then. */
    suspend fun snooze(row: InboxBrief.Row, untilMs: Long): Boolean

    /**
     * "Dispensar até precisar de você" (decocms/chat#1673, deco.chat thread 732daf8a, A + C): a thread is dismissed for
     * you only, with no line in the room (room command `thread.dismiss` `private: true`); it comes back when something
     * needs you there. A room's main cannot be dismissed: its waits are cleared (POST /api/waits/resolve-many), and its
     * next ask brings it back. [via]: row | triage | sweep. False: a part failed.
     */
    suspend fun dismiss(rows: List<InboxBrief.Row>, via: String): Boolean

    /** "Lembrar": your short line in the thread, after your confirm. */
    suspend fun remind(row: InboxBrief.Row, text: String): Boolean

    /** "Não fechar" / "Manter aberta": not offered as done again until the thread has a newer line. */
    suspend fun keep(row: InboxBrief.Row): Boolean

    /** The triage's look at its rows: the **Agora:** summary, PRs and files (`POST /api/smart-inbox/triage`). */
    suspend fun peek(rows: List<InboxBrief.Row>): List<TriagePeek> = emptyList()

    /** The row's thread for the triage's preview (`POST /api/smart-inbox/triage/thread`); null: it did not come. */
    suspend fun thread(row: InboxBrief.Row): TriageThread? = null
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

    override suspend fun reopen(row: InboxBrief.Row): Boolean = attempt {
        realtime.once(row.book, row.thread, "epic.status", params {
            put("id", row.thread)
            put("status", "doing")
        })
        runCatching { me?.load() }
        true
    }

    override suspend fun snooze(row: InboxBrief.Row, untilMs: Long): Boolean = attempt {
        api.snoozeBrief(row.book, row.thread, untilMs)
        true
    }

    override suspend fun dismiss(rows: List<InboxBrief.Row>, via: String): Boolean = attempt {
        val plan = Brief.dismissPlan(rows)
        val threads = coroutineScope {
            plan.threads.map { row ->
                async {
                    try {
                        realtime.once(row.book, row.thread, "thread.dismiss", params {
                            put("id", row.thread)
                            put("private", true)
                            put("via", via)
                            put("client_id", UUID.randomUUID().toString())
                        })
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                }
            }.awaitAll()
        }
        val cleared = plan.waits.isEmpty() || runCatching { api.resolveWaits(plan.waits) }.isSuccess
        if (rows.isNotEmpty()) runCatching { me?.load() }
        cleared && threads.all { it }
    }

    override suspend fun keep(row: InboxBrief.Row): Boolean = attempt {
        api.keepBrief(row.book, row.thread)
        true
    }

    override suspend fun peek(rows: List<InboxBrief.Row>): List<TriagePeek> =
        runCatching { api.triagePeek(rows.map { it.book to it.thread }) }.getOrElse { if (it is CancellationException) throw it else emptyList() }

    override suspend fun thread(row: InboxBrief.Row): TriageThread? =
        runCatching { api.triageThread(row.book, row.thread) }.getOrElse { if (it is CancellationException) throw it else null }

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
 * One summary's local state (web `SmartBrief.svelte` + `brief.ts`, v5): what left it here, the receipts, the triage,
 * the "Dispensar N paradas…" review and the end. Every action goes to the server at once, with no "Desfazer" (mock v5,
 * Pamela m7690): the row leaves now and a refusal brings it back with its error. Kept per message for the app's life
 * ([InboxBriefs]), so opening a thread from the triage and coming back finds it where it was.
 */
class InboxBriefModel(
    brief: InboxBrief,
    private val port: BriefPort,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Triage(val keys: List<String>, val at: Int)

    /** One request of a triage action, in order: what is taken back first, then the action ([steps]). */
    enum class Step { Reopen, Unsnooze, Act }

    /** What did not reach the server, for its line under the summary ("Não deu para …"). */
    enum class Failure { Save, Done, Snooze, Dismiss, Keep }

    /** The last triage: its keys (for "X de Y"), when it started and how long it took (minutes, at its exit). */
    data class Last(val keys: List<String>, val started: Long, val took: Int? = null)

    /** The last triage on the summary: how many it had, how many left, and the rows still here. */
    data class Progress(val total: Int, val done: Int, val rest: List<InboxBrief.Row>)

    /**
     * One item of the triage: its row, what you did with it here (null: still open; its stamp), [failed]: the last
     * action did not reach the server ("Não deu para salvar"), and [saving]: its last action is on its way (no stamp yet,
     * its actions wait for the answer).
     */
    data class FocusItem(
        val key: String,
        val row: InboxBrief.Row,
        val did: Brief.Did?,
        val failed: Boolean = false,
        val saving: Boolean = false,
    )

    data class State(
        val brief: InboxBrief,
        val gone: List<String> = emptyList(),
        val receipts: List<Brief.Receipt> = emptyList(),
        val triage: Triage? = null,
        /** The stuck row whose "Lembrar" is asking for a confirm. */
        val asking: String? = null,
        val sending: Boolean = false,
        /** What did not reach the server, for its line under the summary. */
        val failure: Failure? = null,
        /** Back from the triage with something done: its end in the summary's place ("Tudo em dia" or "X de Y"). */
        val end: Boolean = false,
        /** The last triage, for its end. */
        val last: Last? = null,
        /** "Tudo em dia" was on screen once: from then on it is one line (mock v5, note 6). */
        val endSeen: Boolean = false,
        /** "Dispensar N paradas…" is open: its list in place, with the rows still [picked]. */
        val sweeping: Boolean = false,
        val picked: Set<String> = emptySet(),
        /** The row whose actions a long press opened in a sheet. */
        val held: String? = null,
        /** The triage's items whose last action did not reach the server, by key. */
        val saveFailed: Set<String> = emptySet(),
        /** The triage's items whose E, S or M is on its way, by key. */
        val saving: Set<String> = emptySet(),
        /** What the server sent of each row (`POST /api/smart-inbox/triage`), by key. */
        val peeks: Map<String, TriagePeek> = emptyMap(),
        /** The thread of each row (`POST /api/smart-inbox/triage/thread`), by key; null: it did not come; absent: on its way. */
        val threads: Map<String, TriageThread?> = emptyMap(),
        /** The triage's reply did not go. */
        val focusFailed: Boolean = false,
    ) {
        val groups: Brief.Groups get() = Brief.groups(brief, gone)
        val queue: List<InboxBrief.Row> get() = Brief.triageRows(brief, gone)
        val sweep: List<InboxBrief.Sweep> get() = Brief.sweepRows(brief, gone)

        /** The row a long press holds, while it is still here. */
        val heldRow: InboxBrief.Row? get() = held?.takeIf { it !in gone }?.let { Brief.row(brief, it) }

        /** The last triage: its rows, how many were settled, and the ones still here. */
        val progress: Progress
            get() {
                val keys = last?.keys.orEmpty()
                val rest = keys.mapNotNull { k -> if (k in gone) null else Brief.row(brief, k) }
                return Progress(keys.size, keys.size - rest.size, rest)
            }

        /** The end in the summary's place: none, "Tudo em dia" (big, then one line once seen) or stopped midway. */
        val endKind: End?
            get() = when {
                !end -> null
                progress.rest.isNotEmpty() -> End.Partial
                endSeen -> End.Line
                else -> End.Card
            }

        /** The triage's items in its order, each with what was done to it here (null: still open). */
        val items: List<FocusItem>
            get() = triage?.keys?.mapNotNull { key ->
                Brief.row(brief, key)?.let { row ->
                    FocusItem(key, row, if (key in gone) receipts.lastOrNull { it.key == key }?.did else null, key in saveFailed, key in saving)
                }
            }.orEmpty()

        /** The item on screen. */
        val at: Int get() = (triage?.at ?: 0).coerceIn(0, maxOf(0, items.size - 1))

        val counts: Brief.Counts get() = Brief.counts(receipts)
    }

    enum class End { Card, Line, Partial }

    private val _state = MutableStateFlow(State(brief))
    val state: StateFlow<State> = _state.asStateFlow()

    /** The server edited the message (a later open the same day): keep what was done here. */
    fun update(brief: InboxBrief) = _state.update { if (it.brief == brief) it else it.copy(brief = brief) }

    // ---- the rows' actions: at once to the server, no undo (mock v5). The row leaves now; a refusal brings it back ----

    private fun act(keys: List<String>, receipts: List<Brief.Receipt>, failure: Failure, run: suspend () -> Boolean) {
        _state.update { it.copy(gone = it.gone + keys, receipts = it.receipts + receipts, failure = null, held = null) }
        scope.launch {
            val ok = try {
                run()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!ok) {
                _state.update { s ->
                    s.copy(gone = s.gone - keys.toSet(), receipts = s.receipts.filter { r -> receipts.none { it === r } }, failure = failure)
                }
            }
        }
    }

    fun concludeAll() {
        val rows = _state.value.groups.done
        if (rows.isEmpty()) return
        act(rows.map { it.key }, listOf(Brief.Receipt("batch:${rows.size}:${now()}", "", Brief.Did.Done, n = rows.size)), Failure.Done) { port.done(rows) }
    }

    /** "Concluir" (E on a row, or its sheet). */
    fun conclude(row: InboxBrief.Row) =
        act(listOf(row.key), listOf(Brief.Receipt(row.key, row.title, Brief.Did.Done)), Failure.Done) { port.done(listOf(row)) }

    /** "Não fechar": not offered as done again until the thread has a newer line. */
    fun keep(row: InboxBrief.Row) =
        act(listOf(row.key), listOf(Brief.Receipt(row.key, row.title, Brief.Did.Kept)), Failure.Keep) { port.keep(row) }

    /** "Adiar até amanhã 9h". */
    fun snooze(row: InboxBrief.Row) {
        val until = Brief.tomorrowAt9(now())
        act(listOf(row.key), listOf(Brief.Receipt(row.key, row.title, Brief.Did.Snoozed, until = until)), Failure.Snooze) { port.snooze(row, until) }
    }

    /** "Dispensar até precisar de você": only for you, it comes back by itself (on a room's main: its waits clear). */
    fun dismiss(row: InboxBrief.Row) =
        act(listOf(row.key), listOf(Brief.Receipt(row.key, row.title, Brief.Did.Dismissed)), Failure.Dismiss) { port.dismiss(listOf(row), "row") }

    // ---- a long press on a row: its actions in a sheet ----

    fun hold(key: String?) = _state.update { it.copy(held = key) }

    // ---- "Dispensar N paradas…" (C): a list to review, every row checked; uncheck what stays ----

    fun openSweep() = _state.update { it.copy(sweeping = true, picked = it.sweep.mapTo(LinkedHashSet()) { r -> r.key }, failure = null) }

    fun pick(key: String, on: Boolean) = _state.update { it.copy(picked = if (on) it.picked + key else it.picked - key) }

    fun cancelSweep() = _state.update { it.copy(sweeping = false) }

    fun confirmSweep() {
        val s = _state.value
        val rows = s.sweep.filter { it.key in s.picked }
        _state.update { it.copy(sweeping = false) }
        if (rows.isEmpty()) return
        act(
            rows.map { it.key },
            listOf(Brief.Receipt("sweep:${rows.size}:${now()}", "", Brief.Did.Dismissed, n = rows.size)),
            Failure.Dismiss,
        ) { port.dismiss(rows, "sweep") }
    }

    // ---- "Lembrar": a confirm, then your line in the thread ----

    fun ask(key: String?) = _state.update { it.copy(asking = key, failure = null) }

    fun remindText(row: InboxBrief.Stuck, template: String): String? = row.who?.let { template.format(Brief.remindTag(it)) }

    fun remind(row: InboxBrief.Stuck, text: String) {
        val who = row.who ?: return
        if (_state.value.sending) return
        _state.update { it.copy(sending = true, failure = null) }
        scope.launch {
            val ok = try {
                port.remind(row, text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            _state.update { s ->
                if (!ok) return@update s.copy(sending = false, asking = null, failure = Failure.Save)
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

    // ---- the triage: a focus mode, one item at a time (web TriageFocus + SmartBrief, decocms/chat #1618/#1643/#1648) ----

    private var advanceJob: Job? = null
    private val asked = HashSet<String>()

    /** "Triar agora", or "Continuar (N)" after a stop ([resume]): the rows still here, in order; a continue keeps its first start. */
    fun startTriage(resume: Boolean = false) {
        val queue = _state.value.queue
        if (queue.isEmpty()) return
        val keys = queue.map { r -> r.key }
        _state.update {
            it.copy(
                triage = Triage(keys, 0), asking = null, end = false, failure = null, focusFailed = false,
                saveFailed = emptySet(), saving = emptySet(), sweeping = false, held = null,
                last = if (resume && it.last != null) it.last.copy(took = null) else Last(keys, now()),
            )
        }
        loadPeeks(queue)
        loadThreads()
    }

    /** "‹ ›", the dots and the swipe: to an item; one already handled keeps its stamp, and another action can replace it. */
    fun go(index: Int) {
        val s = _state.value
        val t = s.triage ?: return
        if (index < 0 || index >= s.items.size || index == s.at) return
        advanceJob?.cancel()
        _state.update { it.copy(triage = t.copy(at = index), focusFailed = false) }
        loadThreads()
    }

    /**
     * Concluir (E), Adiar (S, [untilMs]), Dispensar (D) or Manter aberta (M, a "parece concluída" only): sent now, as a reply (Pamela,
     * thread 2ab5c1c0: no hold and no "Desfazer" at the end). While it is on its way the item's actions wait; once the
     * server took it, the item gets its stamp and the triage goes on (when it is the one on screen). Refused: the item
     * stays as it was, with "Não deu para salvar" (chat-desktop#482). On an item already handled, another action takes
     * its place, after taking back what the routes let go of ([steps]): a concluded thread opens again, a snooze ends;
     * a dismissed one only takes Concluir ([Brief.canSettle]).
     */
    fun settle(did: Brief.Did, untilMs: Long? = null) {
        val s = _state.value
        val item = s.items.getOrNull(s.at) ?: return
        if (s.sending || item.saving || !allows(item.row, did) || !Brief.canSettle(item.did, did)) return
        val row = item.row
        val until = if (did == Brief.Did.Snoozed) untilMs ?: Brief.tomorrowAt9(now()) else untilMs
        val receipt = Brief.Receipt(row.key, row.title, did, until = until)
        val steps = steps(item.did, did, row.thread)
        val triage = s.triage
        _state.update { st -> st.copy(saving = st.saving + row.key, saveFailed = st.saveFailed - row.key, focusFailed = false) }
        scope.launch {
            var back = false
            var ok = true
            for (step in steps) {
                ok = try {
                    when (step) {
                        Step.Reopen -> port.reopen(row)
                        Step.Unsnooze -> port.snooze(row, now())
                        Step.Act -> when (did) {
                            Brief.Did.Done -> port.done(listOf(row))
                            Brief.Did.Kept -> port.keep(row)
                            Brief.Did.Dismissed -> port.dismiss(listOf(row), "triage")
                            else -> port.snooze(row, until!!)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (!ok) break
                if (step != Step.Act) back = true
            }
            _state.update { st ->
                val saving = st.saving - row.key
                if (ok) {
                    st.copy(
                        saving = saving,
                        gone = if (row.key in st.gone) st.gone else st.gone + row.key,
                        receipts = st.receipts.filterNot { it.key == row.key } + receipt,
                        // An answer after you left: the summary shows its receipt and the end.
                        end = st.end || st.triage == null,
                    )
                } else {
                    // What it had was taken back and the rest did not go: it is open again.
                    val receipts = if (back) st.receipts.filterNot { it.key == row.key } else st.receipts
                    st.copy(
                        saving = saving,
                        gone = if (back) st.gone - row.key else st.gone,
                        receipts = receipts,
                        saveFailed = st.saveFailed + row.key,
                        // Back in the summary: its own line says so.
                        failure = if (st.triage == null) st.failure ?: Failure.Save else st.failure,
                        end = st.end && receipts.isNotEmpty(),
                    )
                }
            }
            val after = _state.value
            if (ok && after.triage != null && after.triage.keys == triage?.keys && after.items.getOrNull(after.at)?.key == row.key) advance()
        }
    }

    /**
     * Responder (R) is the room's own composer on the item's thread (TriageReply, web triageReply.ts; decocms/chat#1677):
     * its send is the room's optimistic send. On its way ([replyStarted]) the item's other actions wait; the server's yes
     * ([replySent]) gives the item "respondida", reads the thread again (its copy takes the sending row's place) and, after
     * [REPLY_BEAT_MS], goes on to the next open item. A refusal stays in the thread as "Não enviada", with no stamp.
     */
    fun replyStarted(key: String) {
        val s = _state.value
        val item = s.items.firstOrNull { it.key == key } ?: return
        if (item.did != null) return
        _state.update { it.copy(sending = true, focusFailed = false, saving = it.saving + key, saveFailed = it.saveFailed - key) }
    }

    fun replySent(key: String, ok: Boolean) {
        val s = _state.value
        val item = s.items.firstOrNull { it.key == key }
        val triage = s.triage
        _state.update { st ->
            if (!ok || item == null) {
                st.copy(sending = false, saving = st.saving - key)
            } else {
                st.copy(
                    sending = false,
                    saving = st.saving - key,
                    end = st.end || st.triage == null,
                    gone = if (key in st.gone) st.gone else st.gone + key,
                    receipts = st.receipts.filterNot { it.key == key } + Brief.Receipt(key, item.row.title, Brief.Did.Replied),
                    saveFailed = st.saveFailed - key,
                )
            }
        }
        if (!ok || item == null) return
        // The thread again, with the server's copy of the reply (the same client id keeps its row: no flicker).
        reloadThread(item.row)
        scope.launch {
            delay(REPLY_BEAT_MS)
            // Moves on only from its own item: you may have swiped to another one while it was on its way.
            val after = _state.value
            if (after.triage != null && after.triage.keys == triage?.keys && after.items.getOrNull(after.at)?.key == key) advance()
        }
    }

    private fun reloadThread(row: InboxBrief.Row) {
        scope.launch {
            val got = try {
                port.thread(row)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (got != null) _state.update { it.copy(threads = it.threads + (row.key to got)) }
        }
    }

    /** On to the next item still open (wrapping around); none left: the triage ends by itself, after its stamp shows. */
    private fun advance() {
        val s = _state.value
        val t = s.triage ?: return
        val keys = s.items.map { it.key }
        val next = Brief.nextOpen(keys, s.at) { it !in s.gone }
        if (next < 0) {
            advanceJob?.cancel()
            advanceJob = scope.launch {
                delay(END_DELAY_MS)
                if (_state.value.triage === t) exit()
            }
            return
        }
        _state.update { it.copy(triage = t.copy(at = next)) }
        loadThreads()
    }

    /** "Sair" (and the back key): to the summary, which shows the receipts and the end line. Everything went already. */
    fun exit() {
        val s = _state.value
        val t = s.triage ?: return
        advanceJob?.cancel()
        val mine = s.receipts.any { it.key in t.keys } || s.saving.any { it in t.keys }
        // A send that failed in the triage: the summary says so too (the item is back in its list).
        _state.update {
            it.copy(
                triage = null, focusFailed = false, end = mine,
                failure = if (it.saveFailed.isNotEmpty()) it.failure ?: Failure.Save else it.failure,
                last = it.last?.copy(took = Brief.took(it.last.started, now())),
            )
        }
    }

    /** "Abrir a thread" (and a tap on the title or on a message): leaves the triage; returns the row to open. */
    fun open(): InboxBrief.Row? {
        val s = _state.value
        val row = s.items.getOrNull(s.at)?.row ?: return null
        exit()
        return row
    }

    /** "Voltar ao resumo": the boxes again; "Tudo em dia" is one line from now on. */
    fun back() = _state.update { it.copy(end = false, endSeen = it.endSeen || it.endKind == End.Card) }

    /** "Tudo em dia" was on screen and the summary left it: the next time it is one line (web SmartBrief `endShown`). */
    fun endShown() = _state.update { if (it.endKind == End.Card) it.copy(endSeen = true) else it }

    private fun loadPeeks(rows: List<InboxBrief.Row>) {
        val want = rows.filter { it.key !in _state.value.peeks }
        if (want.isEmpty()) return
        scope.launch {
            val got = try {
                port.peek(want.take(TriagePeek.MAX))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (got.isEmpty()) return@launch
            val byKey = got.mapNotNull { p -> want.firstOrNull { it.book == p.bookId && it.thread == p.thread }?.let { it.key to p } }
            _state.update { it.copy(peeks = it.peeks + byKey) }
        }
    }

    /** The thread of the item on screen and of the next one: one request a thread, kept for the triage. */
    private fun loadThreads() {
        val s = _state.value
        for (item in listOfNotNull(s.items.getOrNull(s.at), s.items.getOrNull(s.at + 1))) {
            if (!asked.add(item.key)) continue
            scope.launch {
                val got = try {
                    port.thread(item.row)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                _state.update { it.copy(threads = it.threads + (item.key to got)) }
            }
        }
    }

    companion object {
        /** After the server took a reply, the triage stays on its item this long, so you see it land (web REPLY_BEAT_MS). */
        const val REPLY_BEAT_MS = 900L

        /** The last item's stamp shows this long before the triage ends by itself. */
        const val END_DELAY_MS = 450L

        /**
         * The requests of E, S or M on an item that had [was]: first what the routes let you take back (a concluded
         * thread opens again; a snooze ends before E or M; S again only sends the new time), then the action. A kept item
         * or a reply has nothing to take back. The room's main thread is never done, so it does not reopen.
         */
        fun steps(was: Brief.Did?, did: Brief.Did, thread: String): List<Step> = listOfNotNull(
            when {
                was == Brief.Did.Done && thread != MAIN_THREAD -> Step.Reopen
                was == Brief.Did.Snoozed && did != Brief.Did.Snoozed -> Step.Unsnooze
                else -> null
            },
            Step.Act,
        )

        /** Manter aberta only on a "parece concluída" (web TriageFocus act: M, shown off elsewhere); the rest on every item. */
        fun allows(row: InboxBrief.Row, did: Brief.Did): Boolean = did != Brief.Did.Kept || row is InboxBrief.Done
    }
}

/** The summaries' models for the app's life, by room and message (the web keeps them per tab). */
object InboxBriefs {
    private val models = HashMap<String, InboxBriefModel>()

    /** Sends outlive the screen: leaving the Inbox does not drop a "Concluir" on its way. */
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    fun model(room: String, message: Long, brief: InboxBrief, port: () -> BriefPort): InboxBriefModel = synchronized(models) {
        models.getOrPut("$room:$message") { InboxBriefModel(brief, port(), scope) }.also { it.update(brief) }
    }

    /** Sign-out: nothing of the last account stays. */
    fun clear() = synchronized(models) { models.clear() }
}
