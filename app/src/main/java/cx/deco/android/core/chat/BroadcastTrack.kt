package cx.deco.android.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * The sender's side of a broadcast (decocms/chat shared/broadcast.ts BroadcastTrack, web/features/broadcasts/model.ts):
 * its tracking card in the sender's smart Inbox (how many did it, are pending, read it and replied, the first pending
 * people) and "Ver todos" (one row per person, filters, "Dispensar"). The server changes the card in place when a
 * person's state changes; `rev` grows on each change. Pure: the UI picks the words.
 */
@Serializable
data class BroadcastTrack(
    val v: Int = 0,
    val id: String = "",
    val title: String = "",
    val mode: String = "done",
    val due: String? = null,
    val total: Int = 0,
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("sent_at") val sentAt: Double? = null,
    @SerialName("closed_at") val closedAt: Double? = null,
    @SerialName("nudged_at") val nudgedAt: Double? = null,
    val counts: Counts = Counts(),
    /** Up to 3 pending people, by name. */
    val pending: List<Person> = emptyList(),
    val rev: Int = 0,
) {
    @Serializable
    data class Counts(
        val queued: Int = 0,
        val failed: Int = 0,
        val pending: Int = 0,
        val done: Int = 0,
        val read: Int = 0,
        val replied: Int = 0,
        val dismissed: Int = 0,
    ) {
        /** The people still counted: delivered or on the way, not dismissed and not failed (trackActive). */
        val active: Int get() = done + pending + queued

        /** Pending has the people on the way too (queued). */
        val waiting: Int get() = pending + queued

        /** The card's progress: done of the people still counted, 0..1 (trackProgress / 100). */
        val progress: Float get() = done.toFloat() / maxOf(1, active)
    }

    @Serializable
    data class Person(val email: String, val name: String? = null, val avatar: Double? = null) {
        val label: String get() = name?.trim()?.takeIf { it.isNotEmpty() } ?: email.substringBefore('@')
    }

    val ack: Boolean get() = mode == "ack"
    val closed: Boolean get() = closedAt != null

    /** "Faltam: Ana, Bia +2" names; null when nobody is pending by name. */
    fun waitingNames(): String? {
        if (pending.isEmpty()) return null
        val more = counts.pending - pending.size
        return pending.joinToString(", ") { it.label } + if (more > 0) " +$more" else ""
    }

    companion object {
        const val KEY = "broadcast_track"
        const val NUDGE_MS = 24L * 60 * 60 * 1000

        /** The tracking card of a message's card (its state), or null: not one (trackOf). */
        fun of(card: String?): BroadcastTrack? {
            if (card == null || "\"$KEY\"" !in card) return null
            return runCatching {
                val state = (ChatJson.parseToJsonElement(card) as? JsonObject)?.get("state") as? JsonObject ?: return null
                val raw = state[KEY] as? JsonObject ?: return null
                if ("counts" !in raw || "pending" !in raw || "total" !in raw) return null
                ChatJson.decodeFromJsonElement(serializer(), raw).takeIf { it.v == 1 && it.id.isNotEmpty() }
            }.getOrNull()
        }

        /** When "Lembrar pendentes" is allowed again, or null when it is allowed now (nudgeNextAt). */
        fun nudgeNextAt(nudgedAt: Double?, now: Long): Long? =
            nudgedAt?.toLong()?.takeIf { it > 0 && now - it < NUDGE_MS }?.let { it + NUDGE_MS }

        /** A time as the card and the panel show it (web whenLabel): "14:02" today, "ter. 15:10" this week, "12/12 15:10" before. */
        fun whenLabel(ts: Long, english: Boolean, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
            val locale = if (english) Locale.US else Locale.forLanguageTag("pt-BR")
            val at = Instant.ofEpochMilli(ts).atZone(zone)
            val today = Instant.ofEpochMilli(now).atZone(zone)
            val time = at.format(DateTimeFormatter.ofPattern(if (english) "hh:mm a" else "HH:mm", locale))
            if (at.toLocalDate() == today.toLocalDate()) return time
            val day = if (now - ts < 6 * 86_400_000L) {
                at.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).lowercase(locale).let { if (english) it.replaceFirstChar(Char::titlecase) else it }
            } else {
                at.format(DateTimeFormatter.ofPattern(if (english) "MM/dd" else "dd/MM", locale))
            }
            return "$day $time"
        }
    }
}

/** One person of a broadcast as the sender sees them (`GET /api/broadcasts/:id` recipients, shared/schemas.ts). */
@Serializable
data class BroadcastRecipient(
    val email: String,
    val name: String? = null,
    val avatar: Double? = null,
    /** queued, cancelled, failed, pending, done, dismissed. */
    val status: String = "pending",
    val error: String? = null,
    @SerialName("book_id") val bookId: String? = null,
    val thread: String? = null,
    @SerialName("read_at") val readAt: Double? = null,
    @SerialName("replied_at") val repliedAt: Double? = null,
    @SerialName("last_reply") val lastReply: String? = null,
    @SerialName("done_at") val doneAt: Double? = null,
    @SerialName("nudged_at") val nudgedAt: Double? = null,
) {
    /** "Ver todos"'s filters; Out (dismissed, not delivered, cancelled) shows only when any (TrackFilter). */
    enum class Filter { Pending, Done, Replied, Out }

    fun inFilter(filter: Filter): Boolean = when (filter) {
        Filter.Pending -> status == "pending" || status == "queued"
        Filter.Done -> status == "done"
        Filter.Replied -> repliedAt != null
        Filter.Out -> status == "dismissed" || status == "failed" || status == "cancelled"
    }

    /** Back in the count after "Trazer de volta" (web dismiss undo): done, else pending when delivered, else queued. */
    fun undismissed(): BroadcastRecipient = copy(status = if (doneAt != null) "done" else if (bookId != null) "pending" else "queued")

    companion object {
        fun counts(rows: List<BroadcastRecipient>): Map<Filter, Int> = Filter.entries.associateWith { f -> rows.count { it.inFilter(f) } }

        /** The filter "Ver todos" opens on: Pendentes while anyone is pending, else Feitos, else Com resposta. */
        fun firstFilter(counts: Map<Filter, Int>): Filter =
            if ((counts[Filter.Pending] ?: 0) > 0) Filter.Pending else if ((counts[Filter.Done] ?: 0) > 0) Filter.Done else Filter.Replied

        /** How many people "Lembrar pendentes" reaches: the panel's rows when open, else the card's count (nudgeCount). */
        fun nudgeCount(counts: BroadcastTrack.Counts, rows: List<BroadcastRecipient>?): Int =
            rows?.count { it.status == "pending" } ?: counts.pending
    }
}

/** `GET /api/broadcasts/:id`: the broadcast and every recipient (only what "Ver todos" reads). */
@Serializable
data class BroadcastDetail(val broadcast: Summary, val recipients: List<BroadcastRecipient> = emptyList()) {
    @Serializable
    data class Summary(val id: String, @SerialName("closed_at") val closedAt: Double? = null)
}

/** "Lembrar pendentes": how many got it and when it works again, or too soon with when it does. */
sealed interface BroadcastNudge {
    data class Sent(val nudged: Int, val nextAt: Long?) : BroadcastNudge
    data class TooSoon(val nextAt: Long?) : BroadcastNudge
}
