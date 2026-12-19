package cx.deco.android.core.auth

import cx.deco.android.core.chat.AuthException
import cx.deco.android.core.chat.ChatOAuth
import cx.deco.android.core.chat.ChatSession
import cx.deco.android.core.chat.LoopbackListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The person's session: sign in, keep the token fresh, sign out.
 * iOS: `App/Core/Auth/AuthModel.swift`. No Android types here, so the JVM
 * unit tests drive it against MockWebServer.
 */
class AuthModel(
    private val oauth: ChatOAuth,
    private val store: TokenStore,
    private val scope: CoroutineScope,
    private val now: () -> Long = ChatOAuth::nowSeconds,
    /** What the code exchange waits for (Android: [AndroidExchangeGate]). */
    private val gate: ExchangeGate = ExchangeGate.Open,
    private val exchangePolicy: ExchangePolicy = ExchangePolicy(),
    /** `GET /api/me` with a token: its status, null = no answer ([SessionGate]'s confirm). */
    private val confirmSession: suspend (String) -> Int? = oauth::meStatus,
    sessionNowMs: () -> Long = System::currentTimeMillis,
) {
    sealed interface State {
        /** Before [restore] has read the store: show nothing rather than flash the login. */
        data object Restoring : State
        data object SignedOut : State
        data object SigningIn : State
        data object SignedIn : State
        /** [error] for the screen to word; [pageFailed] = the sign-in page never opened. */
        data class Failed(val error: Throwable, val pageFailed: Boolean) : State
    }

    /** What the sign-in needs from the platform: open the page, bring the app back. */
    interface Browser {
        /** Opens the sign-in page; Android also keeps the app awake from here ([SignInKeepAlive]). */
        fun open(url: String)
        fun bringAppToFront()

        /** The sign-in is over, however it ended: the app need not stay awake for it any more. */
        fun finished() {}
    }

    private val _state = MutableStateFlow<State>(State.Restoring)
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile private var session: ChatSession? = null

    /**
     * One refresh at a time: refresh tokens rotate, so two concurrent refreshes
     * would burn each other's token and sign the person out.
     */
    private val refreshLock = Mutex()

    private val _sessionEnded = MutableStateFlow(false)
    /**
     * session.expiry: the server ended this session (refresh refused, or /api/me 401): the sign-in screen says
     * "Sua sessão terminou. Entre de novo." Cleared when a sign-in starts.
     */
    val sessionEnded: StateFlow<Boolean> = _sessionEnded.asStateFlow()

    /** Every 401 (REST via [cx.deco.android.core.chat.ChatHttp], sockets via 4401) goes through here. */
    private val sessionGate = SessionGate(
        current = { session?.accessToken },
        refresh = ::refreshForGate,
        confirm = confirmSession,
        end = ::endSession,
        nowMs = sessionNowMs,
    )

    private var signInJob: Job? = null
    @Volatile private var listener: LoopbackListener? = null

    /** True while the browser is open and the loopback listener waits for it. */
    @Volatile var awaitingBrowser: Boolean = false
        private set

    val originUrl get() = oauth.origin
    val origin: String get() = oauth.origin.toString().trimEnd('/')

    /** Restores a stored session without a network round trip. */
    suspend fun restore() {
        session = store.load()
        _state.value = if (session != null) State.SignedIn else State.SignedOut
    }

    /** A token good for at least another minute, refreshed when needed. */
    suspend fun accessToken(): String {
        val current = session ?: throw AuthException.SignedOut()
        if (current.isFresh(now())) return current.accessToken
        return refreshLock.withLock {
            val latest = session ?: throw AuthException.SignedOut()
            if (latest.isFresh(now())) latest.accessToken else refresh(latest)
        }
    }

    /**
     * The server refused [rejected] (HTTP 401): [SessionGate] refreshes once (shared by concurrent callers), or signs
     * out when the session has ended. null = don't retry (no session, or checked a moment ago).
     */
    suspend fun tokenAfterRejection(rejected: String?): String? = sessionGate.unauthorized(rejected)

    private suspend fun refreshForGate(): SessionGate.Refresh = refreshLock.withLock {
        val latest = session ?: return SessionGate.Refresh.Unreachable
        try {
            val next = oauth.refresh(latest, now())
            store.save(next)
            session = next
            SessionGate.Refresh.Done(next.accessToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException.Http) {
            if (e.isPermanent) SessionGate.Refresh.Refused else SessionGate.Refresh.Unreachable
        } catch (_: Exception) {
            SessionGate.Refresh.Unreachable
        }
    }

    /** The session is over on the server: sign out here, and say why on the sign-in screen. */
    private suspend fun endSession() {
        _sessionEnded.value = true
        signOut(revoke = false)
    }

    /** Caller holds [refreshLock]. A refused refresh (4xx) signs out: the person has to log in again. */
    private suspend fun refresh(current: ChatSession): String {
        try {
            val next = oauth.refresh(current, now())
            store.save(next)
            session = next
            return next.accessToken
        } catch (e: AuthException.Http) {
            if (e.isPermanent) {
                _sessionEnded.value = true
                clearLocal()
                throw AuthException.SignedOut()
            }
            throw e
        }
    }

    /** Starts a sign-in in [scope]; progress shows in [state]. */
    fun signIn(browser: Browser) {
        if (signInJob?.isActive == true) return
        signInJob = scope.launch { runSignIn(browser) }
    }

    /** The person came back without finishing (closed the browser). */
    fun cancelSignIn() {
        listener?.cancel(AuthException.Cancelled())
    }

    internal suspend fun runSignIn(browser: Browser, newListener: () -> LoopbackListener = { LoopbackListener(RETURN_URL) }) {
        _state.value = State.SigningIn
        _sessionEnded.value = false
        var opened = false
        var completed = false
        val listener = try {
            newListener()
        } catch (e: Exception) {
            _state.value = State.Failed(e, pageFailed = true)
            return
        }
        this.listener = listener
        try {
            listener.start(scope)
            val clientId = store.clientId(origin) ?: oauth.register(listener.redirectUri).also { store.saveClientId(origin, it) }
            val pkce = Pkce.generate()
            val expectedState = ChatOAuth.newState()
            awaitingBrowser = true
            browser.open(oauth.authorizationUrl(clientId, listener.redirectUri, expectedState, pkce.challenge).toString())
            opened = true
            val query = try {
                listener.callback()
            } finally {
                awaitingBrowser = false
            }
            browser.bringAppToFront()
            val code = ChatOAuth.authorizationCode(query, expectedState)
            // The callback lands while the browser is still in front, and Android (15+) has
            // cut a background app's network by then: an exchange sent now fails with
            // "Can't reach deco.chat". Wait to be in front (bounded), then for the network,
            // and retry while it comes back (ExchangeGate).
            withTimeoutOrNull(exchangePolicy.foregroundWait) { gate.awaitForeground() }
            val issued = withNetworkRetry(exchangePolicy, gate::awaitNetwork) {
                oauth.exchange(code, clientId, listener.redirectUri, pkce.verifier, now())
            }
            store.save(issued)
            session = issued
            completed = true
            _state.value = State.SignedIn
        } catch (e: AuthException.Cancelled) {
            _state.value = State.SignedOut
        } catch (e: CancellationException) {
            _state.value = State.SignedOut
            throw e
        } catch (e: Exception) {
            _state.value = State.Failed(e, pageFailed = !opened)
        } finally {
            runCatching { browser.finished() }
            listener.close()
            this.listener = null
            // A cached client the server no longer knows shows as an error page in the
            // browser, which the app never hears about: forget it unless this sign-in worked.
            if (!completed) runCatching { store.saveClientId(origin, null) }
        }
    }

    /** Clears the session here; also revokes it on the server when [revoke] (best effort). */
    suspend fun signOut(revoke: Boolean = true) {
        val old = refreshLock.withLock {
            val old = session
            clearLocal()
            old
        }
        if (revoke && old != null) runCatching { oauth.revoke(old) }
    }

    private suspend fun clearLocal() {
        session = null
        store.clear()
        _state.value = State.SignedOut
    }

    companion object {
        /** Where the loopback page's "Voltar ao app" link goes (MainActivity's intent filter). */
        const val RETURN_SCHEME = "cx.deco.android"
        const val RETURN_HOST = "signed-in"
        const val RETURN_URL = "intent://$RETURN_HOST#Intent;scheme=$RETURN_SCHEME;package=cx.deco.android;end"
    }
}
