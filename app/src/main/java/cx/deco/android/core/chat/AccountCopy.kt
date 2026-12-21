package cx.deco.android.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * The account's copy saved on the device (decocms/chat#1538, web `web/features/state/accountCache.ts`): `/api/me` as
 * the server sent it and the Threads list's threads in page order, so a cold start draws the home at once, with no
 * loading state, and the server's answers replace it. Server copies only, never what this device did a moment ago
 * (reads, sends, dismissals). One file, `account.json` in [cx.deco.android.core.LocalCache]: it goes at sign-out and on
 * a refused session (the cache is cleared), on another account's `/api/me`, on another [VERSION], and after 7 days.
 * The unread line takes no read point from it (its `read_id`s are older than the room's): [MeRepository.State.fromCopy].
 */
@Serializable
data class AccountCopy(
    val v: Int = 0,
    /** Whose copy it is: `/api/me`'s email, lowercased. */
    val account: String = "",
    @SerialName("saved_at") val savedAt: Long = 0,
    /** `/api/me` as it came. */
    val me: JsonElement? = null,
    /** The Threads list's threads in page order (at most [THREADS]); null: not read yet. */
    val inbox: List<InboxThread>? = null,
) {
    enum class Verdict { Use, Drop, None }

    companion object {
        const val FILE = "account.json"
        const val VERSION = 1
        const val THREADS = 200
        const val MAX_AGE_MS = 7L * 24 * 3600 * 1000

        /** The copy to save: [me]'s raw answer and the newest [THREADS] threads. */
        fun of(me: JsonElement, account: String, inbox: List<InboxThread>?, now: Long) =
            AccountCopy(VERSION, account.lowercase(), now, me, inbox?.take(THREADS))

        /**
         * Whether a saved copy draws (web `readAccountRow`): this version, younger than 7 days, with a `/api/me`, and
         * this account's when [account] is known (before `/api/me` the session is the account: a sign-out clears it).
         */
        fun verdict(copy: AccountCopy?, account: String?, now: Long): Verdict = when {
            copy == null -> Verdict.None
            copy.v != VERSION || copy.me == null || copy.account.isEmpty() -> Verdict.Drop
            now - copy.savedAt > MAX_AGE_MS -> Verdict.Drop
            account != null && !copy.account.equals(account, ignoreCase = true) -> Verdict.Drop
            else -> Verdict.Use
        }
    }
}
