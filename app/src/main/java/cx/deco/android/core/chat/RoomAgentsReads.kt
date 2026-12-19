package cx.deco.android.core.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/**
 * `GET /api/books/:id/agents`, app-wide: one read per room shared by everyone who asks while it is on the way, and its
 * answer served to all who ask in the next [freshMs] (the phone header's "N agentes", the Inbox composer, the ✻ pane,
 * Pessoas). [invalidate] drops it: the /ws-me `agents` notice for the room or "*" ([MeRepository]) and your own agent
 * actions ([ChatApi]). A read that started before an invalidation answers its own callers but is not kept or shared.
 *
 * Web reads once per room open (decocms/chat web/features/agents/room.ts `sync` → `refresh`, reads in flight shared via
 * `readPromise`), again on the `agents` notice (web/features/application/personal-channel.ts `onAgents`, 600 ms) and
 * after your own actions (`agentCall`); never on presence, recomposition or a thread switch. The app read it again on
 * every presence change (13 reads of one room in 15 min, 2026-12-19).
 */
class RoomAgentsReads(
    private val fetch: suspend (String) -> ByteArray,
    private val now: () -> Long = System::currentTimeMillis,
    private val freshMs: Long = FRESH_MS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
) {
    private class Copy(val generation: Long, val at: Long, val bytes: ByteArray)
    private class Read(val generation: Long, val job: Deferred<Result<ByteArray>>)

    private val lock = Any()
    private var all = 0L
    private val generations = HashMap<String, Long>()
    private val copies = HashMap<String, Copy>()
    private val reads = HashMap<String, Read>()

    private fun generation(room: String) = all + (generations[room] ?: 0L)

    /** The room's agents: a copy younger than [freshMs], the read on the way, or a new read. */
    suspend fun read(room: String): ByteArray {
        val read = synchronized(lock) {
            val generation = generation(room)
            copies[room]?.let { if (it.generation == generation && now() - it.at < freshMs) return it.bytes }
            reads[room]?.takeIf { it.generation == generation && !it.job.isCompleted } ?: Read(
                generation,
                scope.async(start = CoroutineStart.LAZY) {
                    val result = runCatching { fetch(room) }
                    synchronized(lock) {
                        if (reads[room]?.generation == generation) reads.remove(room)
                        result.getOrNull()?.let { if (generation(room) == generation) copies[room] = Copy(generation, now(), it) }
                    }
                    result
                },
            ).also { reads[room] = it }
        }
        read.job.start()
        return read.job.await().getOrThrow()
    }

    /** What the room's agents were is no longer so: [room] "*" = every room. */
    fun invalidate(room: String) = synchronized(lock) {
        if (room == "*") {
            all++
            copies.clear()
        } else {
            generations[room] = (generations[room] ?: 0L) + 1
            copies.remove(room)
        }
    }

    companion object {
        /** How long one answer serves every reader of the room. */
        const val FRESH_MS = 5_000L

        /** The `agents` notice is debounced (web personal-channel.ts `onAgents`). */
        const val NOTICE_DEBOUNCE_MS = 600L

        /** Waiting for an agent you switched on: read again every 30 s for at most 10 min (web room.ts `tick`). */
        const val OPENING_EVERY_MS = 30_000L
        const val OPENING_FOR_MS = 600_000L

        /** The /ws-me `agents` notices that concern [room] (its id or "*"), debounced. */
        @OptIn(FlowPreview::class)
        fun notices(changes: Flow<String>, room: String, debounceMs: Long = NOTICE_DEBOUNCE_MS): Flow<Unit> =
            changes.filter { it == room || it == "*" }.debounce(debounceMs).map { }

        /** Whether the ✻ pane, waiting since [since] for your agent, reads again at [now] (last read at [last]). */
        fun waitRead(since: Long, last: Long, now: Long) = now - since < OPENING_FOR_MS && now - last >= OPENING_EVERY_MS
    }
}
