package cx.deco.android.features.home

import cx.deco.android.core.LocalCache
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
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
import kotlinx.serialization.Serializable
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

    /** The 5 s "Desfazer" of "Adiar": the snooze ends now (`POST /api/smart-inbox/snooze` `undo: true`, decocms/chat#1763). */
    suspend fun unsnooze(row: InboxBrief.Row, nowMs: Long): Boolean = snooze(row, nowMs)

    /** The 5 s "Desfazer" of "Manter aberta": forgotten, it can be offered as done again (`keep` `undo: true`). */
    suspend fun unkeep(row: InboxBrief.Row): Boolean = false

    /** This port can take a private dismissal back ([undismiss]); without it, no "Desfazer" of Dispensar and no "N dispensadas". */
    val canUndismiss: Boolean get() = false

    /**
     * The way back of a private "Dispensar" (room command `thread.undismiss`, decocms/chat#1763): [via] "undo" is the
     * 5 s "Desfazer", "list" is "Trazer de volta" in "Dispensadas hoje" (its row then says "voltou: você trouxe de volta").
     */
    suspend fun undismiss(row: InboxBrief.Row, via: String): Boolean = false

    /**
     * The continuous triage: the summary of the day built again now (`POST /api/smart-inbox/brief`), so a thread that
     * got a new answer joins the queue. The card changes in place, through the room.
     */
    suspend fun refresh() {}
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

    override suspend fun unsnooze(row: InboxBrief.Row, nowMs: Long): Boolean = attempt {
        api.snoozeBrief(row.book, row.thread, nowMs, undo = true)
        true
    }

    override suspend fun unkeep(row: InboxBrief.Row): Boolean = attempt {
        api.keepBrief(row.book, row.thread, undo = true)
        true
    }

    override val canUndismiss: Boolean get() = true

    override suspend fun undismiss(row: InboxBrief.Row, via: String): Boolean = attempt {
        realtime.once(row.book, row.thread, "thread.undismiss", params {
            put("id", row.thread)
            put("via", via)
        })
        runCatching { me?.load() }
        true
    }

    override suspend fun refresh() {
        try {
            api.refreshBrief()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next minute tries again; the triage goes on with the summary it has.
        }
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
 * One summary's local state (web `SmartBrief.svelte` + `brief.ts`): what left it here, the receipts, the triage, the
 * "Dispensar N paradas…" review, "Dispensadas hoje" and the end. Every action goes to the server at once: the row leaves
 * now and a refusal brings it back with its error. One row's Concluir, Adiar, Dispensar or Manter aberta has 5 s of
 * "Desfazer" ([undo], decocms/chat#1763, mock v9): the view draws the bar and its timer, this sends the way back.
 *
 * The triage is a continuous queue (Pamela, deco.chat thread 1bc9d93e: "fila contínua mesmo"): while it is open the
 * summary is built again ([refresh]: on open; the view asks each minute and [Brief.SETTLED_REFRESH_MS] after each
 * action, [State.refreshAsk]); the card changes in place and [update] merges it: a thread that came back after you acted
 * on it ([Brief.cameBack]) is open again, next, with "voltou: nova resposta", and new rows join next too.
 *
 * Kept per message for the app's life ([InboxBriefs]), so opening a thread from the triage and coming back finds it where
 * it was; what you did today (gone, receipts, …) is also kept on this device ([BriefStore]), so "Feito hoje" survives a
 * restart.
 */
class InboxBriefModel(
    brief: InboxBrief,
    private val port: BriefPort,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val store: BriefStore? = null,
    private val id: String = "",
) {
    data class Triage(val keys: List<String>, val at: Int)

    /** One request of a triage action, in order: what is taken back first, then the action ([steps]). */
    enum class Step { Reopen, Unsnooze, Act }

    /** What did not reach the server, for its line under the summary ("Não deu para …"). */
    enum class Failure { Save, Done, Snooze, Dismiss, Keep, BringBack }

    /**
     * One item of the triage: its row, what you did with it here (null: still open; its stamp), [failed]: the last
     * action did not reach the server ("Não deu para salvar"), [saving]: its last action is on its way (no stamp yet,
     * its actions wait for the answer), and [answered]: it came back with a new answer ("voltou: nova resposta").
     */
    data class FocusItem(
        val key: String,
        val row: InboxBrief.Row,
        val did: Brief.Did?,
        val failed: Boolean = false,
        val saving: Boolean = false,
        val answered: Boolean = false,
    )

    enum class UndoPhase { Ready, Sending, Failed }

    /** The bar of the last action: what was done to which row, the way back, and where it is. */
    data class Undo(
        val id: Long,
        val row: InboxBrief.Row,
        val did: Brief.Did,
        val step: Brief.UndoStep,
        val phase: UndoPhase = UndoPhase.Ready,
        /** When its time ends (ms): kept here, so a bar that left the screen (another place drew it, or none) does not start over. */
        val until: Long = 0L,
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
        /** Back from the triage with something done and nothing waiting: "Tudo em dia" in the summary's place. */
        val end: Boolean = false,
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
        /** Keys that came back after you acted on them ([Brief.cameBack]): the triage says "voltou: nova resposta". */
        val answered: Set<String> = emptySet(),
        /** Keys you brought back from "Dispensadas hoje", until the summary is built again without them. */
        val restored: Set<String> = emptySet(),
        /** The rows of the triage and of what you acted on, as the summary had them: one you settled leaves the summary
         *  when it is built again, and the triage (and "Dispensadas hoje") still shows it. */
        val rows: Map<String, InboxBrief.Row> = emptyMap(),
        /** The last action's "Desfazer" bar. */
        val undo: Undo? = null,
        /** "Dispensadas hoje" is open in place. */
        val showDismissed: Boolean = false,
        /** "Trazer de volta" on its way, by key. */
        val bringing: Set<String> = emptySet(),
        /** The port can take a dismissal back: "Desfazer" of Dispensar, "N dispensadas · ver". */
        val undismissable: Boolean = false,
        /** Bumped after each action in the triage: the view builds the summary again [Brief.SETTLED_REFRESH_MS] later; 0 once asked. */
        val refreshAsk: Int = 0,
    ) {
        val groups: Brief.Groups get() = Brief.groups(brief, gone)
        val queue: List<InboxBrief.Row> get() = Brief.triageRows(brief, gone)
        val sweep: List<InboxBrief.Sweep> get() = Brief.sweepRows(brief, gone)

        /** "Feito hoje: N". */
        val doneToday: Int get() = Brief.doneToday(receipts)

        /** "N dispensadas · ver": what you dismissed privately today, with "Trazer de volta". */
        val dismissed: List<InboxBrief.Dismissed>
            get() = if (undismissable) Brief.dismissedList(brief, receipts, gone, restored, rows, 0L) else emptyList()

        /** The row a long press holds, while it is still here. */
        val heldRow: InboxBrief.Row? get() = held?.takeIf { it !in gone }?.let { Brief.row(brief, it) }

        /** The end in the summary's place: none, or "Tudo em dia" (big, then one line once seen) when nothing waits. */
        val endKind: End?
            get() = when {
                !end || queue.isNotEmpty() -> null
                endSeen -> End.Line
                else -> End.Card
            }

        /** The triage's items in its order, each with what was done to it here (null: still open). */
        val items: List<FocusItem>
            get() = triage?.keys?.mapNotNull { key ->
                (Brief.row(brief, key) ?: rows[key])?.let { row ->
                    FocusItem(
                        key, row, if (key in gone) receipts.lastOrNull { it.key == key }?.did else null,
                        key in saveFailed, key in saving, key in answered,
                    )
                }
            }.orEmpty()

        /** The item on screen. */
        val at: Int get() = (triage?.at ?: 0).coerceIn(0, maxOf(0, items.size - 1))

        val counts: Brief.Counts get() = Brief.counts(receipts)
    }

    enum class End { Card, Line }

    private val _state = MutableStateFlow(restore(State(brief, undismissable = port.canUndismiss)))
    val state: StateFlow<State> = _state.asStateFlow()

    private fun restore(s: State): State {
        val saved = store?.load(id) ?: return s
        return s.copy(gone = saved.gone, receipts = saved.receipts, answered = saved.answered.toSet(), restored = saved.restored.toSet(), endSeen = saved.endSeen)
    }

    private var saved: BriefSaved? = null

    /** Every change goes through here: what you did today is kept on this device ([BriefStore]). */
    private fun edit(f: (State) -> State) {
        _state.update(f)
        val store = store ?: return
        val s = _state.value
        val now = BriefSaved(id, s.gone, s.receipts, s.answered.toList(), s.restored.toList(), s.endSeen)
        if (now == saved) return
        saved = now
        scope.launch(SAVES) { store.save(id, now) }
    }

    /** The server edited the message (built again, or a later open the same day): keep what was done here, and merge. */
    fun update(brief: InboxBrief) {
        if (_state.value.brief == brief) return
        edit { it.copy(brief = brief) }
        merge()
    }

    /**
     * The summary changed: what came back is open again ("voltou: nova resposta"), and in a triage what it does not have
     * yet goes next (web mergeBrief).
     */
    private fun merge() {
        val s = _state.value
        val back = Brief.returnedKeys(s.brief, s.gone, s.receipts)
        // Its thread and its peek are from before the new answer: read again when it is on screen or next.
        asked -= back.toSet()
        var grown: List<InboxBrief.Row> = emptyList()
        edit { st ->
            var n = if (back.isEmpty()) st else st.copy(gone = st.gone - back.toSet(), answered = st.answered + back)
            val t = n.triage
            if (t != null) {
                val fresh = Brief.triageRows(n.brief, n.gone).filter { it.key !in t.keys || it.key in back }
                if (fresh.isNotEmpty()) {
                    val (keys, at) = Brief.growQueue(t.keys, n.at, fresh.map { it.key })
                    grown = fresh
                    n = n.copy(triage = Triage(keys, at), rows = n.rows + fresh.associateBy { it.key })
                }
            }
            n
        }
        if (grown.isNotEmpty()) {
            loadPeeks(grown, again = back.toSet())
            loadThreads()
        }
    }

    /** The summary of the day built again now ([BriefPort.refresh]); its card comes back through the room ([update]). */
    fun refresh() {
        edit { if (it.refreshAsk == 0) it else it.copy(refreshAsk = 0) }
        scope.launch {
            try {
                port.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next one tries again.
            }
        }
    }

    // ---- the rows' actions: at once to the server. The row leaves now; a refusal brings it back. One row's action
    // has 5 s of "Desfazer" ----

    private fun act(keys: List<String>, receipts: List<Brief.Receipt>, failure: Failure, row: InboxBrief.Row? = null, run: suspend () -> Boolean) {
        // One receipt a thread: acting again on one that came back replaces its receipt ("Feito hoje" counts it once).
        val earlier = Brief.receiptsOf(_state.value.receipts, keys)
        val dismissed = receipts.any { it.did == Brief.Did.Dismissed }
        edit {
            it.copy(
                gone = it.gone + keys, receipts = Brief.without(it.receipts, keys) + receipts, failure = null, held = null,
                rows = if (row != null) it.rows + (row.key to row) else it.rows,
                // Dismissed again after "Trazer de volta": in "Dispensadas hoje" again.
                restored = if (dismissed) it.restored - keys.toSet() else it.restored,
            )
        }
        scope.launch {
            val ok = try {
                run()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!ok) {
                edit { s ->
                    s.copy(gone = s.gone - keys.toSet(), receipts = s.receipts.filter { r -> receipts.none { it === r } } + earlier, failure = failure)
                }
            } else if (row != null) {
                offerUndo(row, receipts.first().did)
            }
        }
    }

    fun concludeAll() {
        val rows = _state.value.groups.done
        if (rows.isEmpty()) return
        act(rows.map { it.key }, listOf(Brief.batchReceipt("batch", rows, Brief.Did.Done, now())), Failure.Done) {
            port.done(rows)
        }
    }

    /** "Concluir" (E on a row, or its sheet). */
    fun conclude(row: InboxBrief.Row) =
        act(listOf(row.key), listOf(Brief.receipt(row, Brief.Did.Done, now())), Failure.Done, row) { port.done(listOf(row)) }

    /** "Não fechar": not offered as done again until the thread has a newer line. */
    fun keep(row: InboxBrief.Row) =
        act(listOf(row.key), listOf(Brief.receipt(row, Brief.Did.Kept, now())), Failure.Keep, row) { port.keep(row) }

    /** "Adiar até amanhã 9h". */
    fun snooze(row: InboxBrief.Row) {
        val until = Brief.tomorrowAt9(now())
        act(listOf(row.key), listOf(Brief.receipt(row, Brief.Did.Snoozed, now(), until = until)), Failure.Snooze, row) { port.snooze(row, until) }
    }

    /** "Dispensar até precisar de você": only for you, it comes back by itself (on a room's main: its waits clear). */
    fun dismiss(row: InboxBrief.Row) =
        act(listOf(row.key), listOf(Brief.receipt(row, Brief.Did.Dismissed, now())), Failure.Dismiss, row) { port.dismiss(listOf(row), "row") }

    // ---- "Desfazer" (5 s, mock v9): the last action of one row, on the server already, sent back (Brief.undoStep) ----

    private var undoSeq = 0L

    private fun offerUndo(row: InboxBrief.Row, did: Brief.Did) {
        val step = Brief.undoStep(did, row.thread)
        if (step == null || (step == Brief.UndoStep.Undismiss && !port.canUndismiss)) {
            closeUndo()
            return
        }
        edit { it.copy(undo = Undo(++undoSeq, row, did, step, until = now() + Brief.UNDO_MS)) }
    }

    /** The ✕, or a reply (it has no "Desfazer"): the bar goes. */
    fun closeUndo() = edit { if (it.undo == null) it else it.copy(undo = null) }

    /** The view's timer ([Brief.UNDO_MS], [Brief.UNDO_FAILED_MS] once failed) ran out; a way back on its way stays. */
    fun undoExpired(id: Long) = edit { s ->
        val u = s.undo
        if (u != null && u.id == id && u.phase != UndoPhase.Sending) s.copy(undo = null) else s
    }

    /** "Desfazer" (or its "Tentar de novo"): the way back goes; done, the row is open again and, in the triage, on screen. */
    fun runUndo() {
        val u = _state.value.undo ?: return
        if (u.phase == UndoPhase.Sending) return
        edit { it.copy(undo = u.copy(phase = UndoPhase.Sending)) }
        scope.launch {
            val ok = try {
                when (u.step) {
                    Brief.UndoStep.Reopen -> port.reopen(u.row)
                    Brief.UndoStep.Unsnooze -> port.unsnooze(u.row, now())
                    Brief.UndoStep.Unkeep -> port.unkeep(u.row)
                    Brief.UndoStep.Undismiss -> port.undismiss(u.row, "undo")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!ok) {
                edit { if (it.undo?.id == u.id) it.copy(undo = u.copy(phase = UndoPhase.Failed, until = now() + Brief.UNDO_FAILED_MS)) else it }
                return@launch
            }
            val key = u.row.key
            edit { st ->
                val open = st.copy(
                    undo = if (st.undo?.id == u.id) null else st.undo,
                    gone = st.gone - key,
                    receipts = Brief.without(st.receipts, listOf(key)),
                    saveFailed = st.saveFailed - key,
                )
                val t = open.triage
                if (t == null) {
                    open.copy(end = false)
                } else {
                    val at = open.items.indexOfFirst { it.key == key }
                    if (at >= 0) open.copy(triage = t.copy(at = at)) else open
                }
            }
            if (_state.value.triage != null) {
                advanceJob?.cancel()
                loadThreads()
            }
            // The summary may have been built again without the row, or with it still among the dismissed. Not for a
            // reopened thread: the waits its Concluir cleared do not come back, so a new summary would drop the row.
            if (u.step != Brief.UndoStep.Reopen) refresh()
        }
    }

    // ---- "N dispensadas · ver": what you dismissed today; "Trazer de volta" ends the dismissal ("voltou") ----

    fun showDismissed(on: Boolean) = edit { it.copy(showDismissed = on, end = if (on) false else it.end, sweeping = if (on) false else it.sweeping) }

    fun bringBack(d: InboxBrief.Dismissed) {
        val s = _state.value
        if (!port.canUndismiss || d.key in s.bringing) return
        edit { it.copy(failure = null, bringing = it.bringing + d.key) }
        scope.launch {
            val ok = try {
                port.undismiss(d, "list")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            edit { st ->
                val b = st.copy(bringing = st.bringing - d.key)
                if (!ok) return@edit b.copy(failure = Failure.BringBack)
                var n = b.copy(restored = b.restored + d.key)
                // Back in the summary at once (its receipt goes); the summary built again draws it with "voltou".
                if (d.key in n.gone) n = n.copy(gone = n.gone - d.key, receipts = Brief.without(n.receipts, listOf(d.key)))
                if (n.dismissed.isEmpty()) n = n.copy(showDismissed = false)
                n
            }
            if (ok) refresh()
        }
    }

    // ---- a long press on a row: its actions in a sheet ----

    fun hold(key: String?) = edit { it.copy(held = key) }

    // ---- "Dispensar N paradas…" (C): a list to review, every row checked; uncheck what stays ----

    fun openSweep() = edit { it.copy(sweeping = true, showDismissed = false, picked = it.sweep.mapTo(LinkedHashSet()) { r -> r.key }, failure = null) }

    fun pick(key: String, on: Boolean) = edit { it.copy(picked = if (on) it.picked + key else it.picked - key) }

    fun cancelSweep() = edit { it.copy(sweeping = false) }

    fun confirmSweep() {
        val s = _state.value
        val rows = s.sweep.filter { it.key in s.picked }
        edit { it.copy(sweeping = false) }
        if (rows.isEmpty()) return
        act(
            rows.map { it.key },
            listOf(Brief.batchReceipt("sweep", rows, Brief.Did.Dismissed, now())),
            Failure.Dismiss,
        ) { port.dismiss(rows, "sweep") }
    }

    // ---- "Lembrar": a confirm, then your line in the thread ----

    fun ask(key: String?) = edit { it.copy(asking = key, failure = null) }

    fun remindText(row: InboxBrief.Stuck, template: String): String? = row.who?.let { template.format(Brief.remindTag(it)) }

    fun remind(row: InboxBrief.Stuck, text: String) {
        val who = row.who ?: return
        if (_state.value.sending) return
        edit { it.copy(sending = true, failure = null) }
        scope.launch {
            val ok = try {
                port.remind(row, text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            edit { s ->
                if (!ok) return@edit s.copy(sending = false, asking = null, failure = Failure.Save)
                val gone = s.copy(
                    sending = false,
                    asking = null,
                    gone = s.gone + row.key,
                    receipts = Brief.without(s.receipts, listOf(row.key)) + Brief.receipt(row, Brief.Did.Reminded, now(), who = who.name),
                    // A reminder has no "Desfazer": the one of the action before it goes.
                    undo = null,
                )
                val at = s.triage?.keys?.indexOf(row.key) ?: -1
                if (at >= 0) gone.copy(triage = s.triage!!.copy(at = at + 1)) else gone
            }
        }
    }

    // ---- the triage: a focus mode, one item at a time (web TriageFocus + SmartBrief, decocms/chat #1618/#1643/#1648),
    // a continuous queue (decocms/chat#1763) ----

    private var advanceJob: Job? = null
    private val asked = HashSet<String>()

    /** "Triar agora", or "Continuar triagem": the rows still here, in order. The queue then grows as the summary does. */
    fun startTriage() {
        val queue = _state.value.queue
        if (queue.isEmpty()) return
        val keys = queue.map { r -> r.key }
        edit {
            it.copy(
                triage = Triage(keys, 0), asking = null, end = false, failure = null, focusFailed = false,
                saveFailed = emptySet(), saving = emptySet(), sweeping = false, held = null, showDismissed = false,
                rows = it.rows + queue.associateBy { r -> r.key },
            )
        }
        loadPeeks(queue)
        loadThreads()
        refresh()
    }

    /** The swipe (and ‹ › in a test): to an item; one already handled keeps its stamp, and another action can replace it. */
    fun go(index: Int) {
        val s = _state.value
        val t = s.triage ?: return
        if (index < 0 || index >= s.items.size || index == s.at) return
        advanceJob?.cancel()
        edit { it.copy(triage = t.copy(at = index), focusFailed = false) }
        loadThreads()
    }

    /**
     * Concluir (E), Adiar (S, [untilMs]), Dispensar (D) or Manter aberta (M, a "parece concluída" only): sent now, as a
     * reply (Pamela, thread 2ab5c1c0). While it is on its way the item's actions wait; once the server took it, the item
     * gets its stamp, "Desfazer" shows for 5 s, the summary is built again soon, and the triage goes on (when it is the
     * one on screen). Refused: the item stays as it was, with "Não deu para salvar" (chat-desktop#482). On an item
     * already handled, another action takes its place, after taking back what the routes let go of ([steps]): a
     * concluded thread opens again, a snooze ends; a dismissed one only takes Concluir ([Brief.canSettle]).
     */
    fun settle(did: Brief.Did, untilMs: Long? = null) {
        val s = _state.value
        val item = s.items.getOrNull(s.at) ?: return
        if (s.sending || item.saving || !allows(item.row, did) || !Brief.canSettle(item.did, did)) return
        val row = item.row
        val until = if (did == Brief.Did.Snoozed) untilMs ?: Brief.tomorrowAt9(now()) else untilMs
        val receipt = Brief.receipt(row, did, now(), until = until)
        val steps = steps(item.did, did, row.thread)
        edit { st -> st.copy(saving = st.saving + row.key, saveFailed = st.saveFailed - row.key, focusFailed = false) }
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
            edit { st ->
                val saving = st.saving - row.key
                if (ok) {
                    val n = st.copy(
                        saving = saving,
                        gone = if (row.key in st.gone) st.gone else st.gone + row.key,
                        receipts = Brief.without(st.receipts, listOf(row.key)) + receipt,
                        refreshAsk = st.refreshAsk + 1,
                        restored = if (did == Brief.Did.Dismissed) st.restored - row.key else st.restored,
                    )
                    // An answer after you left: the summary shows its receipt, and "Tudo em dia" when nothing is left.
                    n.copy(end = n.end || (n.triage == null && n.queue.isEmpty()))
                } else {
                    // What it had was taken back and the rest did not go: it is open again.
                    val receipts = if (back) Brief.without(st.receipts, listOf(row.key)) else st.receipts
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
            if (ok) offerUndo(row, did)
            if (ok && onScreen(row.key)) advance()
        }
    }

    /**
     * Responder (R) is the room's own composer on the item's thread (TriageReply, web triageReply.ts; decocms/chat#1677):
     * its send is the room's optimistic send. On its way ([replyStarted]) the item's other actions wait; the server's yes
     * ([replySent]) gives the item "respondida", reads the thread again (its copy takes the sending row's place) and, after
     * [REPLY_BEAT_MS], goes on to the next open item. A refusal stays in the thread as "Não enviada", with no stamp. A
     * reply has no "Desfazer": it is in the thread.
     */
    fun replyStarted(key: String) {
        val s = _state.value
        val item = s.items.firstOrNull { it.key == key } ?: return
        if (item.did != null) return
        edit { it.copy(sending = true, focusFailed = false, saving = it.saving + key, saveFailed = it.saveFailed - key) }
    }

    fun replySent(key: String, ok: Boolean) {
        val s = _state.value
        val item = s.items.firstOrNull { it.key == key }
        edit { st ->
            if (!ok || item == null) {
                st.copy(sending = false, saving = st.saving - key)
            } else {
                val n = st.copy(
                    sending = false,
                    saving = st.saving - key,
                    gone = if (key in st.gone) st.gone else st.gone + key,
                    receipts = Brief.without(st.receipts, listOf(key)) + Brief.receipt(item.row, Brief.Did.Replied, now()),
                    saveFailed = st.saveFailed - key,
                    undo = null,
                    refreshAsk = st.refreshAsk + 1,
                )
                n.copy(end = n.end || (n.triage == null && n.queue.isEmpty()))
            }
        }
        if (!ok || item == null) return
        // The thread again, with the server's copy of the reply (the same client id keeps its row: no flicker).
        reloadThread(item.row)
        scope.launch {
            delay(REPLY_BEAT_MS)
            // Moves on only from its own item: you may have swiped to another one while it was on its way.
            if (onScreen(key)) advance()
        }
    }

    /** The triage is open on this item (the queue may have grown around it while its answer was on its way). */
    private fun onScreen(key: String): Boolean = _state.value.let { it.triage != null && it.items.getOrNull(it.at)?.key == key }

    private fun reloadThread(row: InboxBrief.Row) {
        scope.launch {
            val got = try {
                port.thread(row)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (got != null) edit { it.copy(threads = it.threads + (row.key to got)) }
        }
    }

    /**
     * On to the next item still open (wrapping around), after taking in what the summary built again has; none left:
     * the triage ends by itself, after its stamp shows ("Tudo em dia"). Something new meanwhile keeps it open.
     */
    private fun advance() {
        if (_state.value.triage == null) return
        merge()
        val s = _state.value
        val t = s.triage ?: return
        val keys = s.items.map { it.key }
        val next = Brief.nextOpen(keys, s.at) { it !in s.gone }
        if (next < 0) {
            advanceJob?.cancel()
            advanceJob = scope.launch {
                delay(END_DELAY_MS)
                val st = _state.value
                when {
                    st.triage == null -> Unit
                    st.items.all { it.key in st.gone } -> exit()
                    // Something came while the last stamp showed (the queue may have moved around the item on screen:
                    // one from before it goes after it): on to it. The item on screen itself open again: stay.
                    st.items.getOrNull(st.at)?.key in st.gone -> advance()
                }
            }
            return
        }
        edit { it.copy(triage = t.copy(at = next)) }
        loadThreads()
    }

    /**
     * "Sair" (and the back key): to the summary as it is. Nothing waiting: "Tudo em dia"; else the summary with
     * "Continuar triagem". Everything went already (the last action's "Desfazer" keeps its 5 s).
     */
    fun exit() {
        val s = _state.value
        val t = s.triage ?: return
        advanceJob?.cancel()
        val mine = s.receipts.any { it.key in t.keys } || s.saving.any { it in t.keys }
        // A send that failed in the triage: the summary says so too (the item is back in its list).
        edit {
            it.copy(
                triage = null, focusFailed = false, end = it.queue.isEmpty() && mine,
                failure = if (it.saveFailed.isNotEmpty()) it.failure ?: Failure.Save else it.failure,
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
    fun back() = edit { it.copy(end = false, endSeen = it.endSeen || it.endKind == End.Card) }

    /** "Tudo em dia" was on screen and the summary left it: the next time it is one line (web SmartBrief `endShown`). */
    fun endShown() = edit { if (it.endKind == End.Card) it.copy(endSeen = true) else it }

    private fun loadPeeks(rows: List<InboxBrief.Row>, again: Set<String> = emptySet()) {
        val want = rows.filter { it.key !in _state.value.peeks || it.key in again }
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
            edit { it.copy(peeks = it.peeks + byKey) }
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
                edit { it.copy(threads = it.threads + (item.key to got)) }
            }
        }
    }

    companion object {
        /** One save at a time, in order: an older state never lands over a newer one. */
        private val SAVES = Dispatchers.IO.limitedParallelism(1)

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

/**
 * What you did with the newest summary, kept on this device (web `localStorage` `vb.smartBrief`; desktop
 * `inbox-brief.json`): "Feito hoje" survives a restart, another device starts at 0. Only the newest summary's.
 */
@Serializable
data class BriefSaved(
    val id: String,
    val gone: List<String> = emptyList(),
    val receipts: List<Brief.Receipt> = emptyList(),
    val answered: List<String> = emptyList(),
    val restored: List<String> = emptyList(),
    val endSeen: Boolean = false,
)

interface BriefStore {
    /** What was kept for summary [id] (room:message), or null: none, or another summary's. */
    fun load(id: String): BriefSaved?

    fun save(id: String, saved: BriefSaved)
}

/** [BriefStore] over the app's [LocalCache] (cleared on sign-out): one file, the newest summary only. */
class CacheBriefStore(private val cache: LocalCache) : BriefStore {
    override fun load(id: String): BriefSaved? = read()?.takeIf { it.id == id }

    override fun save(id: String, saved: BriefSaved) {
        val was = read()?.id
        // An older day's summary on screen never takes the newest one's place.
        if (was != null && was != id && message(was) > message(id)) return
        cache.write(NAME, ChatJson.encodeToString(BriefSaved.serializer(), saved).encodeToByteArray())
    }

    private fun read(): BriefSaved? = runCatching {
        cache.read(NAME)?.takeIf { it.isNotEmpty() }?.let { ChatJson.decodeFromString(BriefSaved.serializer(), it.decodeToString()) }
    }.getOrNull()

    companion object {
        const val NAME = "inbox-brief.json"

        /** room:message → the message id. */
        fun message(id: String): Long = id.substringAfterLast(':').toLongOrNull() ?: 0L
    }
}

/** The summaries' models for the app's life, by room and message (the web keeps them per tab). */
object InboxBriefs {
    private val models = HashMap<String, InboxBriefModel>()

    /** Sends outlive the screen: leaving the Inbox does not drop a "Concluir" on its way. */
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    fun model(room: String, message: Long, brief: InboxBrief, store: BriefStore? = null, port: () -> BriefPort): InboxBriefModel = synchronized(models) {
        val id = "$room:$message"
        models.getOrPut(id) { InboxBriefModel(brief, port(), scope, store = store, id = id) }.also { it.update(brief) }
    }

    /** Sign-out: nothing of the last account stays. */
    fun clear() = synchronized(models) { models.clear() }
}
