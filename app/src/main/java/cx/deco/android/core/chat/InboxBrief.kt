package cx.deco.android.core.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * chat's summary of the day in the smart Inbox (decocms/chat `shared/inboxBrief.ts`, #1355): a message from chat
 * (author "ai") whose card keeps the brief in its state (`inbox_brief`, v 1). Three groups: what needs you, what looks
 * done (with a proof) and what is stuck (your words last for 2+ days), plus the rows "Dispensar N paradas…" offers
 * (decocms/chat#1673). The server builds it; this only reads it.
 */
@Serializable
data class InboxBrief(
    val v: Int,
    val day: String = "",
    val at: Double = 0.0,
    /** The owner's first name, for the greeting. */
    val name: String? = null,
    val needs: List<Need>,
    val done: List<Done>,
    val stuck: List<Stuck>,
    /** How many there are in all (the lists are capped by the server). */
    val total: Total? = null,
    /**
     * "Dispensar N paradas…" (decocms/chat#1673, deco.chat thread 732daf8a, C): the rows of "Precisa de você" the
     * server's conservative rule offers, also those past the card's 12, oldest first. Absent on a brief from before it.
     */
    val sweep: List<Sweep> = emptyList(),
) {
    /** A row of the brief: one conversation (a thread of a room). */
    sealed interface Row {
        val key: String
        val book: String
        val room: String
        val thread: String
        val title: String
        /** ms: the oldest ask (needs), the last line (done, stuck). */
        val since: Double
    }

    @Serializable
    data class Need(
        override val key: String,
        override val book: String,
        override val room: String = "",
        override val thread: String = MAIN_THREAD,
        override val title: String = "",
        override val since: Double = 0.0,
        /** decide | approve | review | reply. */
        val verb: String = "reply",
        val who: String? = null,
        val line: String? = null,
        /** The waits it clears when you conclude it. */
        val refs: List<String> = emptyList(),
        /** The message to open at. */
        val msg: Long? = null,
        /**
         * You dismissed it and it came back (decocms/chat#1673 `BriefNeed.back`): mention | agent | review | task |
         * reminder | broadcast, drawn as "voltou: …".
         */
        val back: String? = null,
    ) : Row

    @Serializable
    data class Done(
        override val key: String,
        override val book: String,
        override val room: String = "",
        override val thread: String = MAIN_THREAD,
        override val title: String = "",
        override val since: Double = 0.0,
        /** delivered | tasks | said. */
        val proof: String = "delivered",
        val quote: String? = null,
    ) : Row

    @Serializable
    data class Stuck(
        override val key: String,
        override val book: String,
        override val room: String = "",
        override val thread: String = MAIN_THREAD,
        override val title: String = "",
        override val since: Double = 0.0,
        /** The person you wait on. */
        val who: Person? = null,
        /** Your last line. */
        val line: String? = null,
    ) : Row

    /** A row "Dispensar N paradas…" offers, and why (read | moved | resolved). */
    @Serializable
    data class Sweep(
        override val key: String,
        override val book: String,
        override val room: String = "",
        override val thread: String = MAIN_THREAD,
        override val title: String = "",
        override val since: Double = 0.0,
        val verb: String = "reply",
        val why: String = "read",
        /** The waits it clears on a room's main; a thread is dismissed instead. */
        val refs: List<String> = emptyList(),
    ) : Row

    @Serializable
    data class Person(val email: String, val name: String = "", val handle: String? = null)

    @Serializable
    data class Total(val needs: Int = 0, val done: Int = 0, val stuck: Int = 0)

    companion object {
        const val STATE_KEY = "inbox_brief"

        /** The brief of a message's card (its state), or null: not a brief, or a version this app does not know. */
        fun of(card: String?): InboxBrief? {
            if (card == null || "\"$STATE_KEY\"" !in card) return null
            return runCatching {
                val state = (ChatJson.parseToJsonElement(card) as? JsonObject)?.get("state") as? JsonObject ?: return null
                val raw = state[STATE_KEY] as? JsonObject ?: return null
                ChatJson.decodeFromJsonElement(serializer(), raw).takeIf { it.v == 1 }
            }.getOrNull()
        }
    }
}

/**
 * What the summary does with its rows, as pure functions (web `web/features/smart-inbox/brief.ts`), so the view and
 * the tests read the same rules.
 */
object Brief {
    /** A row that left the summary: what you did, for its receipt and the end's counts. */
    data class Receipt(val key: String, val title: String, val did: Did, val n: Int? = null, val who: String? = null, val until: Long? = null)

    enum class Did { Done, Snoozed, Replied, Reminded, Kept, Dismissed }

    /** How many rows each box shows before its "+N mais" (mock v5: every box at once, each one short; web BOX_ROWS). */
    const val ROWS_NEEDS = 3
    const val ROWS_DONE = 2
    const val ROWS_STUCK = 2

    /** "Dispensar N paradas…": the rows the brief offers that are still here (web sweepRows). */
    fun sweepRows(brief: InboxBrief, gone: Collection<String>): List<InboxBrief.Sweep> {
        val out = gone.toSet()
        return brief.sweep.filter { it.key !in out }
    }

    /** The waits a row clears where it cannot be dismissed (a room's main): a need's or a sweep row's refs. */
    fun refs(row: InboxBrief.Row): List<String> = when (row) {
        is InboxBrief.Need -> row.refs
        is InboxBrief.Sweep -> row.refs
        else -> emptyList()
    }

    /**
     * What "Dispensar" sends for [rows] (web controller `dismiss`): each thread gets a private `thread.dismiss`; a room's
     * main, which cannot be dismissed, has its waits cleared instead (book, ref; no thread).
     */
    data class DismissPlan(val threads: List<InboxBrief.Row>, val waits: List<Triple<String, String, String?>>)

    fun dismissPlan(rows: List<InboxBrief.Row>): DismissPlan = DismissPlan(
        threads = rows.filter { it.thread != MAIN_THREAD },
        waits = rows.filter { it.thread == MAIN_THREAD }.flatMap { row -> refs(row).map { Triple(row.book, it, null) } },
    )

    /** Why a dismissed thread came back ("voltou: …"), as the server names it; null: a reason this app does not know. */
    enum class Back { Mention, Agent, Review, Task, Reminder, Broadcast }

    fun back(need: InboxBrief.Need): Back? = when (need.back) {
        "mention" -> Back.Mention
        "agent" -> Back.Agent
        "review" -> Back.Review
        "task" -> Back.Task
        "reminder" -> Back.Reminder
        "broadcast" -> Back.Broadcast
        else -> null
    }

    /** Why "Dispensar N paradas…" offers a row. */
    enum class Why { Read, Moved, Resolved }

    fun why(row: InboxBrief.Sweep): Why = when (row.why) {
        "resolved" -> Why.Resolved
        "moved" -> Why.Moved
        else -> Why.Read
    }

    /**
     * What the triage lets you do on an item that had [was] (web brief.ts canSettle): an open one takes anything; a
     * settled one any other action (Adiar again picks another day); a dismissed one only Concluir, since nothing takes a
     * dismissal back but its own return.
     */
    fun canSettle(was: Did?, did: Did): Boolean = when {
        was == Did.Dismissed -> did == Did.Done
        else -> was == null || did == Did.Snoozed || was != did
    }

    data class Groups(
        val needs: List<InboxBrief.Need>,
        val done: List<InboxBrief.Done>,
        val stuck: List<InboxBrief.Stuck>,
        val total: InboxBrief.Total,
    )

    /**
     * The groups minus what left here; the totals keep what the server capped away. A sweep row past the card's 12 that
     * left here leaves the count too.
     */
    fun groups(brief: InboxBrief, gone: Collection<String>): Groups {
        val out = gone.toSet()
        val needs = brief.needs.filter { it.key !in out }
        val done = brief.done.filter { it.key !in out }
        val stuck = brief.stuck.filter { it.key !in out }
        val total = brief.total ?: InboxBrief.Total(brief.needs.size, brief.done.size, brief.stuck.size)
        fun left(all: Int, shown: Int, listed: Int) = maxOf(0, all - (listed - shown))
        val inCard = brief.needs.mapTo(HashSet()) { it.key }
        val beyond = brief.sweep.count { it.key in out && it.key !in inCard }
        return Groups(
            needs, done, stuck,
            InboxBrief.Total(
                needs = maxOf(0, left(total.needs, needs.size, brief.needs.size) - beyond),
                done = left(total.done, done.size, brief.done.size),
                stuck = left(total.stuck, stuck.size, brief.stuck.size),
            ),
        )
    }

    /**
     * The triage's rows, most urgent first: what needs you, then what looks done (Concluir, Manter aberta; web
     * brief.ts triageRows, decocms/chat #1379), then what is stuck.
     */
    fun triageRows(brief: InboxBrief, gone: Collection<String>): List<InboxBrief.Row> {
        val g = groups(brief, gone)
        return g.needs + g.done + g.stuck
    }

    /** Why a row looks done, in a few words (web SmartBrief proofText): the quote, "tarefas feitas" or "entregue". */
    enum class Proof { Said, Tasks, Delivered }

    fun proof(done: InboxBrief.Done): Proof = when (done.proof) {
        "said" -> Proof.Said
        "tasks" -> Proof.Tasks
        else -> Proof.Delivered
    }

    /** About half a minute a row. */
    fun triageMinutes(n: Int): Int = maxOf(1, (n / 2.0).roundToInt())

    fun row(brief: InboxBrief, key: String): InboxBrief.Row? =
        brief.needs.firstOrNull { it.key == key } ?: brief.stuck.firstOrNull { it.key == key } ?: brief.done.firstOrNull { it.key == key }

    /** The minutes a triage took, from its start to its exit: at least one (web exitTriage `took`). */
    fun took(startedMs: Long, endedMs: Long): Int = maxOf(1, ((endedMs - startedMs) / 60_000.0).roundToInt())

    data class Counts(val done: Int, val snoozed: Int, val replied: Int, val kept: Int = 0, val dismissed: Int = 0) {
        val any: Boolean get() = done + snoozed + replied + kept + dismissed > 0
    }

    /** The end's counts: done, snoozed, replied (a reminder is a reply), kept open and dismissed. */
    fun counts(receipts: List<Receipt>): Counts {
        fun sum(vararg dids: Did) = receipts.filter { it.did in dids }.sumOf { it.n ?: 1 }
        return Counts(sum(Did.Done), sum(Did.Snoozed), sum(Did.Replied, Did.Reminded), sum(Did.Kept), sum(Did.Dismissed))
    }

    /** In the triage, the item after [at] that is still [open] (wrapping around); -1: none left (web brief.ts nextOpen). */
    fun nextOpen(keys: List<String>, at: Int, open: (String) -> Boolean): Int {
        for (step in 1..keys.size) {
            val i = (at + step) % keys.size
            if (open(keys[i])) return i
        }
        return -1
    }

    /** "Segunda 9h": the next Monday (a Monday goes to the one after), 9:00 on this phone (web brief.ts nextMondayAt9). */
    fun nextMondayAt9(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val ahead = (8 - today.dayOfWeek.value) % 7
        return today.plusDays(if (ahead == 0) 7L else ahead.toLong()).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    }

    /** "Escolher…": the day picked (the picker's UTC midnight), at 9:00 on this phone. */
    fun dayAt9(utcMidnightMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(utcMidnightMs).atZone(ZoneId.of("UTC")).toLocalDate().atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

    /** "Adiar" goes to tomorrow, 9:00 on this phone. */
    fun tomorrowAt9(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

    /** The mention that "Lembrar" writes: the person's @handle, or the first part of their e-mail. */
    fun remindTag(who: InboxBrief.Person): String = "@" + (who.handle?.takeIf { it.isNotBlank() } ?: who.email.substringBefore('@'))

    /** "Decidir" waiting more than a day reads red. */
    fun late(need: InboxBrief.Need, nowMs: Long): Boolean = need.verb == "decide" && nowMs - need.since > 86_400_000

    data class ProofCounts(val delivered: Int, val tasks: Int, val said: Int)

    fun proofs(done: List<InboxBrief.Done>) = ProofCounts(
        delivered = done.count { it.proof == "delivered" },
        tasks = done.count { it.proof == "tasks" },
        said = done.count { it.proof == "said" },
    )
}
