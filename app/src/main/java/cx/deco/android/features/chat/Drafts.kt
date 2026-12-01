package cx.deco.android.features.chat

import cx.deco.android.core.LocalCache
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomState
import java.util.concurrent.Executors
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * composer.drafts: one draft per thread that outlives the room screen and the
 * process (web draftStore.ts: leaving, reloading or closing the app brings it
 * back). Only the text is kept; at most [MAX_STORED] drafts, the oldest go
 * first. The app [install]s a store in its files dir and [clear]s it on sign-out;
 * without one (tests) drafts live in memory.
 */
object Drafts {
    const val MAX_STORED = 64
    private const val FILE = "drafts.json"

    @Serializable
    data class Stored(val text: String, val at: Long = 0)

    private val serializer = MapSerializer(String.serializer(), MapSerializer(String.serializer(), Stored.serializer()))
    private val lock = Any()
    private var store: LocalCache? = null
    private var rooms: MutableMap<String, Map<String, Stored>>? = null
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "drafts").apply { isDaemon = true } }

    /** Where writes run: one background thread, in order (tests run them in place). */
    internal var write: (Runnable) -> Unit = { executor.execute(it) }
    internal var now: () -> Long = System::currentTimeMillis

    fun install(store: LocalCache) = synchronized(lock) {
        this.store = store
        rooms = null
    }

    private fun loaded(): MutableMap<String, Map<String, Stored>> = rooms ?: run {
        val bytes = store?.read(FILE)
        val read = bytes?.let { runCatching { ChatJson.decodeFromString(serializer, it.decodeToString()) }.getOrNull() }
        (read?.toMutableMap() ?: mutableMapOf()).also { rooms = it }
    }

    /** A room's drafts, thread → text. */
    fun of(room: String): Map<String, String> = synchronized(lock) { loaded()[room].orEmpty().mapValues { it.value.text } }

    /** Saves a room's drafts as they are now; an unchanged draft keeps its age. */
    fun save(room: String, drafts: Map<String, String>) {
        val snapshot = synchronized(lock) {
            val all = loaded()
            val before = all[room].orEmpty()
            val kept = drafts.filterValues { it.isNotBlank() }.mapValues { (thread, text) ->
                before[thread]?.takeIf { it.text == text } ?: Stored(text, now())
            }
            if (kept == before) return
            if (kept.isEmpty()) all.remove(room) else all[room] = kept
            prune(all)
            all.toMap()
        }
        persist(snapshot)
    }

    /** Forgets every draft (sign-out). */
    fun clear() {
        synchronized(lock) { rooms = mutableMapOf() }
        val target = store ?: return
        write { target.clear() }
    }

    private fun prune(all: MutableMap<String, Map<String, Stored>>) {
        val count = all.values.sumOf { it.size }
        if (count <= MAX_STORED) return
        val oldest = all.flatMap { (room, drafts) -> drafts.map { (thread, d) -> Triple(room, thread, d.at) } }
            .sortedBy { it.third }
            .take(count - MAX_STORED)
        for ((room, thread) in oldest.map { it.first to it.second }) {
            val left = all[room].orEmpty() - thread
            if (left.isEmpty()) all.remove(room) else all[room] = left
        }
    }

    private fun persist(snapshot: Map<String, Map<String, Stored>>) {
        val target = store ?: return
        val bytes = ChatJson.encodeToString(serializer, snapshot).encodeToByteArray()
        write { target.write(FILE, bytes) }
    }

    /**
     * Drafts whose thread is gone from the room (deleted, or a thread you lost): shown as
     * "Rascunhos de conversas removidas" to review instead of being lost (web OrphanDrafts).
     * Main and the call chat always exist; nothing is orphaned before the room's state arrives.
     */
    fun orphans(drafts: Map<String, String>, state: RoomState): List<Pair<String, String>> {
        if (!state.loaded) return emptyList()
        val ids = state.epics.mapTo(HashSet()) { it.id }
        return drafts.filter { (thread, text) -> text.isNotBlank() && thread != MAIN_THREAD && thread != CALL_THREAD && thread !in ids }
            .toList()
            .sortedBy { it.first }
    }

    private const val CALL_THREAD = "call"
}
