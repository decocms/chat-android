package cx.deco.android.core.auth

import cx.deco.android.core.chat.AuthException
import cx.deco.android.core.chat.ChatOAuth
import cx.deco.android.core.chat.assertThrows
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The code exchange after the loopback callback: Android blocks a background
 * app's network, so the exchange must wait for the app to be in front and
 * retry while the network comes back, and only a real failure reaches the screen.
 */
class SignInExchangeTest {
    @get:Rule val main = MainDispatcherRule()
    private val scope = main.scope(Dispatchers.IO)

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryTokenStore

    /** Android's background firewall, as the app sees it: DNS fails while it is up. */
    @Volatile private var blocked = false
    private val blockedCalls = AtomicInteger()
    /** The block lifts on its own after this many refused calls (the firewall catching up). */
    @Volatile private var liftAfter = Int.MAX_VALUE
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        if (blocked) {
            if (blockedCalls.incrementAndGet() > liftAfter) blocked = false
            else throw UnknownHostException("Unable to resolve host: No address associated with hostname")
        }
        chain.proceed(chain.request())
    }.build()

    private class FakeGate : ExchangeGate {
        val front = CompletableDeferred<Unit>()
        val networkWaits = AtomicInteger()
        override suspend fun awaitForeground() = front.await()
        override suspend fun awaitNetwork() { networkWaits.incrementAndGet() }
    }

    /** Plays the browser: the person approves, the browser follows the redirect to the listener. */
    private inner class Browser(private val onOpen: () -> Unit = {}) : AuthModel.Browser {
        @Volatile var broughtBack = false
        override fun open(url: String) {
            onOpen()
            val authorize = url.toHttpUrl()
            val callback = authorize.queryParameter("redirect_uri")!!.toHttpUrl().newBuilder()
                .addQueryParameter("code", "the-code")
                .addQueryParameter("state", authorize.queryParameter("state")!!)
                .build()
            Thread { OkHttpClient().newCall(Request.Builder().url(callback).build()).execute().close() }.start()
        }
        override fun bringAppToFront() { broughtBack = true }
    }

    private val fast = ExchangePolicy(foregroundWait = 5.seconds, networkWait = 1.seconds, attempts = 4, firstBackoff = 10.milliseconds)

    private fun auth(gate: ExchangeGate, policy: ExchangePolicy = fast) =
        AuthModel(ChatOAuth(server.url("/"), http), store, scope, now = { 1_000L }, gate = gate, exchangePolicy = policy)

    private fun token() = MockResponse.Builder().code(200)
        .body("""{"access_token":"at","refresh_token":"rt","expires_in":3600,"scope":"person offline_access"}""").build()

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        store = InMemoryTokenStore()
        server.enqueue(MockResponse.Builder().code(201).body("""{"client_id":"cid1"}""").build())
    }

    @After fun tearDown() {
        server.close()
    }

    /** The bug: the browser is in front, the network is blocked; the exchange used to go out right away. */
    @Test fun exchangeWaitsForTheAppToBeInFront() = runBlocking {
        server.enqueue(token())
        val gate = FakeGate()
        val auth = auth(gate)
        auth.restore()
        val browser = Browser(onOpen = { blocked = true })

        val run = async(Dispatchers.IO) { auth.runSignIn(browser) }
        withTimeout(5_000) { while (!browser.broughtBack) delay(10) }
        delay(300)
        assertEquals(AuthModel.State.SigningIn, auth.state.value)
        assertEquals(0, blockedCalls.get()) // nothing sent while in the background
        assertEquals(1, server.requestCount) // only the registration

        blocked = false // in front: Android lifts the block
        gate.front.complete(Unit)
        run.await()

        assertEquals(AuthModel.State.SignedIn, auth.state.value)
        assertEquals("at", store.session!!.accessToken)
        assertEquals(2, server.requestCount)
    }

    /** In front, but the block lifts a moment later than the app comes back: retried, no error. */
    @Test fun networkErrorsAreRetriedUntilTheBlockLifts() = runBlocking {
        server.enqueue(token())
        val gate = FakeGate().apply { front.complete(Unit) }
        val auth = auth(gate)
        auth.restore()
        liftAfter = 2
        val browser = Browser(onOpen = { blocked = true })
        auth.runSignIn(browser)

        assertEquals(AuthModel.State.SignedIn, auth.state.value)
        assertEquals(3, blockedCalls.get()) // two refused, the third got through
        assertEquals(2, server.requestCount) // register + one exchange
        assertEquals(3, gate.networkWaits.get()) // waited for the network before every attempt
    }

    /** A real outage still ends in "Can't reach deco.chat", after a bounded number of tries. */
    @Test fun aLastingOutageFailsAfterTheAttempts() = runBlocking {
        val gate = FakeGate().apply { front.complete(Unit) }
        val auth = auth(gate, fast.copy(attempts = 3))
        auth.restore()

        auth.runSignIn(Browser(onOpen = { blocked = true }))

        val state = auth.state.value
        assertTrue(state is AuthModel.State.Failed && !state.pageFailed && state.error is UnknownHostException)
        assertEquals(3, blockedCalls.get())
        assertEquals(1, server.requestCount)
    }

    /** A refusal from the server is an answer, not a network failure: shown at once, never retried. */
    @Test fun aRefusedCodeIsNotRetried() = runBlocking {
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"invalid_grant"}""").build())
        server.enqueue(token())
        val auth = auth(FakeGate().apply { front.complete(Unit) })
        auth.restore()

        auth.runSignIn(Browser())

        val state = auth.state.value
        assertTrue(state is AuthModel.State.Failed && (state.error as AuthException.Http).status == 400)
        assertEquals(2, server.requestCount)
    }

    /**
     * The code is single-use: once the request may have reached the server (here a read
     * timeout), a retry could only get invalid_grant, so the first failure is final.
     */
    @Test fun aFailureAfterTheRequestWasSentIsNotRetried() = runBlocking {
        server.enqueue(token().newBuilder().headersDelay(2, TimeUnit.SECONDS).build())
        server.enqueue(token())
        val slow = http.newBuilder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        val auth = AuthModel(ChatOAuth(server.url("/"), slow), store, scope, now = { 1_000L }, gate = FakeGate().apply { front.complete(Unit) }, exchangePolicy = fast)
        auth.restore()

        auth.runSignIn(Browser())

        val state = auth.state.value
        assertTrue(state is AuthModel.State.Failed && state.error is SocketTimeoutException)
        assertEquals(2, server.requestCount) // register + the one exchange
    }

    @Test fun onlyFailuresBeforeTheRequestLeftAreRetried() {
        assertTrue(isNetworkFailure(UnknownHostException("blocked")))
        assertTrue(isNetworkFailure(java.net.ConnectException("Failed to connect")))
        assertTrue(isNetworkFailure(java.net.SocketException("socket failed: EPERM (Operation not permitted)")))
        assertFalse(isNetworkFailure(java.net.SocketException("Connection reset")))
        assertFalse(isNetworkFailure(SocketTimeoutException("timeout")))
        assertFalse(isNetworkFailure(AuthException.Http("token exchange", 400, "invalid_grant", "")))
    }

    /** The app never comes back in front (the person stays in the browser): the wait is bounded. */
    @Test fun theForegroundWaitIsBounded() = runBlocking {
        server.enqueue(token())
        val auth = auth(FakeGate(), fast.copy(foregroundWait = 200.milliseconds))
        auth.restore()

        auth.runSignIn(Browser())

        assertEquals(AuthModel.State.SignedIn, auth.state.value)
    }

    @Test fun retryWaitsForTheNetworkBeforeEachAttemptAndBacksOff() = runBlocking {
        val log = mutableListOf<String>()
        var tries = 0
        val started = System.nanoTime()
        val result = withNetworkRetry(fast.copy(firstBackoff = 50.milliseconds), awaitNetwork = { log += "net" }) {
            log += "try"
            if (++tries < 3) throw UnknownHostException("blocked")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(listOf("net", "try", "net", "try", "net", "try"), log)
        assertTrue((System.nanoTime() - started) / 1_000_000 >= 150) // 50 + 100 ms of backoff

        // Not a network failure: thrown at once.
        var calls = 0
        assertThrows<AuthException.MissingCode> {
            runBlocking { withNetworkRetry(fast, awaitNetwork = {}) { calls++; throw AuthException.MissingCode() } }
        }
        assertEquals(1, calls)
    }

    /** A network that never comes back does not hang the sign-in: each wait is bounded. */
    @Test fun theNetworkWaitIsBounded() = runBlocking {
        val result = withTimeout(5_000) {
            withNetworkRetry(fast.copy(networkWait = 50.milliseconds), awaitNetwork = { CompletableDeferred<Unit>().await() }) { "sent" }
        }
        assertEquals("sent", result)
    }
}
