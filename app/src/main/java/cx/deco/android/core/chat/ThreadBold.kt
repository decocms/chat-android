package cx.deco.android.core.chat

/**
 * A thread row is bold when the thread has anything new since you read it, in every list (web shared/state/select.ts
 * `threadBold`, Gimenes' decision B, decocms/chat#1535): its newest message is past your read point, for you or not,
 * or it has a red number ([red]). A thread you dismissed is plain. The one rule of the Threads tab / Pra você
 * (ThreadInbox) and a room's thread lists (PhoneThreads: the phone's panel and the wide sidebar). DMs keep their own
 * rule (decocms/chat#1517). iOS: `ThreadBold` in `App/Core/ThreadBold.swift`.
 */
object ThreadBold {
    fun bold(red: Int, lastId: Long, readId: Long, dismissed: Boolean = false): Boolean =
        !dismissed && (red > 0 || lastId > readId)
}
