package cx.deco.android.core.chat

/**
 * Your read point in a room: the one source of the "N mensagens não lidas" line (web shared/state/select.ts
 * `readPoint` and state/index.ts `opened` / `openedReadPoint`, decocms/chat#1537). It is /api/me's `read_id`, or a read
 * here a moment ago ([MeRepository.reads], any thread of the room: the room's read point covers them all) when that
 * one is further: /api/me can come back late, and the line must not come back over lines you already read. The room's
 * socket receipt is not a source: it moves as the socket opens, racing the room's first state, so it can already hold
 * this open's read and the line would not show.
 */
object ReadPoint {
    /**
     * The room's read point, taken once as the room opens, before that open reads anything: a read a moment ago counts,
     * this open's own read does not hide the line. [server]: the room's `read_id` in /api/me, null when the account does
     * not know the room yet (a reload): then only a read here, else null (nobody knows it: threads open at the end).
     */
    fun of(server: Long?, reads: Map<String, Long>, room: String): Long? {
        val here = reads.filterKeys { it.startsWith("$room/") }.values.maxOrNull()
        return when {
            server != null -> maxOf(server, here ?: 0L)
            else -> here?.takeIf { it > 0L }
        }
    }
}
