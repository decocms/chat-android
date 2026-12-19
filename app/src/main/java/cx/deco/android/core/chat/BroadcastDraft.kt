package cx.deco.android.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The sender's side of broadcasts ("Novo comunicado", decocms/chat web/features/broadcasts/BroadcastComposer.svelte
 * and model.ts): who it goes to, the server's preview and the create result. iOS: `BroadcastComposer.swift`.
 */

/** Who a broadcast goes to (shared/schemas.ts BroadcastAudience). */
data class BroadcastAudience(
    val people: List<Me.Person> = emptyList(),
    val domains: List<String> = emptyList(),
    val rooms: List<Room> = emptyList(),
    val exclude: List<String> = emptyList(),
) {
    data class Room(val id: String, val title: String)

    val isEmpty: Boolean get() = people.isEmpty() && domains.isEmpty() && rooms.isEmpty()

    fun wire(): JsonObject = buildJsonObject {
        putJsonArray("people") { people.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.email)) } }
        putJsonArray("domains") { domains.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        putJsonArray("rooms") { rooms.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.id)) } }
        putJsonArray("exclude") { exclude.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
    }
}

/** POST /api/broadcasts/preview (shared/schemas.ts BroadcastPreviewResult). */
@Serializable
data class BroadcastPreview(
    val count: Int = 0,
    val max: Int = BroadcastDraft.MAX_PEOPLE,
    val over: Boolean = false,
    val recipients: List<Person> = emptyList(),
    val excluded: List<Excluded> = emptyList(),
    @SerialName("excluded_count") val excludedCount: Map<String, Int> = emptyMap(),
) {
    @Serializable
    data class Person(val email: String, val name: String? = null, val avatar: Double? = null, val via: List<String> = emptyList())

    @Serializable
    data class Excluded(val email: String, val name: String? = null, val reason: String = "")
}

/** POST /api/broadcasts (shared/schemas.ts BroadcastCreateResult). */
@Serializable
data class BroadcastCreated(val id: String, val total: Int = 0)

/** A broadcast's thread in the sender's smart Inbox (BroadcastSummary.tracker). */
@Serializable
data class BroadcastTracker(@SerialName("book_id") val bookId: String, val thread: String)

/**
 * The create screen's draft: it stays while the sheet is closed, until it is sent (web BroadcastComposer, drawn once for
 * the whole app, keeps it the same way). One per account, for as long as the app runs. iOS: `BroadcastSavedDraft`.
 */
data class BroadcastSavedDraft(
    val writing: Boolean = false,
    val audience: BroadcastAudience = BroadcastAudience(),
    val title: String = "",
    val body: String = "",
    val mode: String = "done",
    val due: String? = null,
    /** One id per draft: a retry of the same send gets the first broadcast. */
    val clientId: String = java.util.UUID.randomUUID().toString(),
) {
    companion object {
        private val byAccount = java.util.concurrent.ConcurrentHashMap<String, BroadcastSavedDraft>()
        fun load(account: String): BroadcastSavedDraft = byAccount[account] ?: BroadcastSavedDraft()
        fun save(account: String, draft: BroadcastSavedDraft?) {
            if (draft == null) byAccount.remove(account) else byAccount[account] = draft
        }
    }
}

/** The web's rules for the create screen (shared/broadcast.ts, web/features/broadcasts/model.ts). */
object BroadcastDraft {
    const val MAX_PEOPLE = 200
    const val DAY_MAX = 10
    const val TITLE_MAX = 200
    const val BODY_MAX = 4000
    const val UNDO_MS = 5000L
    val EXCLUDED_REASONS = listOf("self", "bot", "removed", "no_account", "out_of_reach")

    /** The rooms you can name: not a DM, a smart Inbox or a chat channel (web audienceRooms). */
    fun rooms(me: Me?): List<BroadcastAudience.Room> =
        me?.books.orEmpty().filter { !it.dm && !it.isOfficialChat }
            .map { BroadcastAudience.Room(it.id, it.title.trim().ifEmpty { it.id }) }

    /** Every word of [query] is in [text], accents and case ignored (web matches). */
    fun matches(text: String, query: String, fold: (String) -> String): Boolean {
        val hay = fold(text)
        return fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }.all { hay.contains(it) }
    }

    /** The people the app knows first, then the server's, each once, without the picked ones and you (web mergePeople). */
    fun merge(local: List<Me.Person>, server: List<Me.Person>, picked: List<String>, me: String, max: Int = 8): List<Me.Person> {
        val seen = (picked + me).map { it.lowercase() }.toMutableSet()
        return (local + server).filter { seen.add(it.email.lowercase()) }.take(max)
    }

    /** A date picker's day (UTC midnight, as Material's DatePicker gives it) as a due day, YYYY-MM-DD. */
    fun day(utcMillis: Long): String = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate().toString()

    /** Today in this device's zone, as the picker's UTC midnight: the first day it allows (web today). */
    fun todayUtcMillis(today: LocalDate = LocalDate.now()): Long = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}
