package cx.deco.android.core.chat

import kotlin.random.Random

/**
 * When [MeRepository] reads `/api/me` (chat-desktop#379 `src/live.rs` me_poke_due / me_alert_due / spread, web
 * decocms/chat#1562 ME_GAP_MS). Each read is a new uncached run of the server's `meFor` on D1 (about 2k+ rows); D1
 * overloaded twice on 2026-12-21, and a busy room pokes "me" several times a second. Times are epoch ms. Pure:
 * JVM-tested.
 */
object MeReads {
    /** A "me" poke's read waits this long, so a burst of pokes is one read. */
    const val POKE_WAIT_MS = 300L

    /** And never starts sooner than this after the previous read started. */
    const val GAP_MS = 1_500L

    /**
     * After a reconnect (not the first connect), the read waits a random 0..this: a deploy closes every socket at once,
     * and the apps must not all read /api/me in the same second (web `personal-channel.ts`).
     */
    const val RECONNECT_SPREAD_MS = 10_000L

    /** A "me" poke: a read already due stays; else [wait] from now, and not before [GAP_MS] after [last] started. */
    fun pokeDue(now: Long, due: Long?, last: Long?, wait: Long = POKE_WAIT_MS): Long =
        due ?: (now + wait).let { at -> if (last == null) at else maxOf(at, last + GAP_MS) }

    /** An alert's read: now, but not before [GAP_MS] after [last] started, and never later than a read already due. */
    fun alertDue(now: Long, due: Long?, last: Long?): Long {
        val at = if (last == null) now else maxOf(now, last + GAP_MS)
        return if (due == null) at else minOf(due, at)
    }

    /** A random duration in [0, [max]): spreads what every client does at the same moment (a deploy) over [max]. */
    fun spread(max: Long, random: Random = Random.Default): Long = if (max <= 0) 0 else random.nextLong(max)
}
