package cx.deco.android.core.auth

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * session.expiry: where every 401 goes (decocms/chat#1495, web `web/features/application/signedOut.ts` `checkSession` and
 * docs/agents_deliberate_decisions.md "A 401 anywhere checks /api/me, then signs out"). The web reads /api/me
 * at most once in 30 s (SESSION_CHECK_GAP_MS) and only its 401 signs out. The native app holds OAuth tokens,
 * so here a 401 first tries ONE token refresh, then confirms with /api/me:
 *
 * - the token was already replaced by another caller → retry with that one (no second refresh);
 * - checked less than [gapMs] ago → nothing (a burst of 401s shares one check, a transient one never signs out);
 * - refresh refused (4xx: invalid_grant) or /api/me answers 401 with the new token → [end] (sign out, with
 *   "Sua sessão terminou. Entre de novo." on the sign-in screen);
 * - refresh or /api/me unreachable (network, 5xx) → nothing: offline is not signed out.
 *
 * Concurrent 401s wait on one [Mutex], so they share one refresh. Pure (no Android, no HTTP): JVM-tested.
 */
class SessionGate(
    /** The access token in use now; null = signed out. */
    private val current: () -> String?,
    /** One refresh of the session. */
    private val refresh: suspend () -> Refresh,
    /** `GET /api/me` with [token]: its HTTP status, null when it never answered. */
    private val confirm: suspend (token: String) -> Int?,
    /** The app's sign-out, for an ended session. */
    private val end: suspend () -> Unit,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val gapMs: Long = GAP_MS,
) {
    sealed interface Refresh {
        data class Done(val token: String) : Refresh
        /** The server refused the refresh token (4xx): the session is over. */
        data object Refused : Refresh
        /** No answer (network, 5xx): try again later. */
        data object Unreachable : Refresh
    }

    private val lock = Mutex()
    private var lastCheck: Long? = null

    /**
     * The server answered 401 to a call made with [rejected] (null = not known, e.g. a socket closed 4401).
     * Returns a token to retry the call with, or null (don't retry: signed out, or checked a moment ago).
     */
    suspend fun unauthorized(rejected: String?): String? = lock.withLock {
        val token = current() ?: return null
        if (rejected != null && token != rejected) return token
        val now = nowMs()
        lastCheck?.let { if (now - it < gapMs) return null }
        lastCheck = now
        when (val r = refresh()) {
            is Refresh.Done -> if (confirm(r.token) == 401) { end(); null } else r.token
            Refresh.Refused -> { end(); null }
            Refresh.Unreachable -> null
        }
    }

    companion object {
        /** web `SESSION_CHECK_GAP_MS`. */
        const val GAP_MS = 30_000L
    }
}
