package cx.deco.android.core.auth

import cx.deco.android.core.chat.ChatOAuth
import cx.deco.android.core.chat.ChatSession
import cx.deco.android.core.chat.assertThrows
import cx.deco.android.core.chat.AuthException
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

class InMemoryTokenStore : TokenStore {
    var session: ChatSession? = null
    val clients = mutableMapOf<String, String>()
    override suspend fun load() = session
    override suspend fun save(session: ChatSession) { this.session = session }
    override suspend fun clear() { session = null }
    override suspend fun clientId(origin: String) = clients[origin]
    override suspend fun saveClientId(origin: String, clientId: String?) {
        if (clientId == null) clients.remove(origin) else clients[origin] = clientId
    }
}

class AuthModelTest {
    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryTokenStore
    private lateinit var auth: AuthModel
    /** Cancelled and drained by the rule when the test ends. */
    @get:Rule val main = MainDispatcherRule()
    private val scope = main.scope(Dispatchers.IO)
    private var clock = 1_000L

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        store = InMemoryTokenStore()
        auth = AuthModel(ChatOAuth(server.url("/")), store, scope, now = { clock })
    }

    @After fun tearDown() {
        server.close()
    }

    private fun token(access: String, refresh: String) = MockResponse.Builder().code(200)
        .body("""{"access_token":"$access","refresh_token":"$refresh","expires_in":3600,"scope":"person offline_access"}""")

    private suspend fun signedInWith(session: ChatSession) {
        store.session = session
        auth.restore()
    }

    @Test fun freshTokenNeedsNoNetwork() = runBlocking {
        signedInWith(ChatSession("cid", "at", "rt", clock + 3600))
        assertEquals("at", auth.accessToken())
        assertEquals(0, server.requestCount)
    }

    @Test fun concurrentCallersShareOneRefresh() = runBlocking {
        signedInWith(ChatSession("cid", "old", "rt1", clock + 10))
        server.enqueue(token("new", "rt2").headersDelay(300, TimeUnit.MILLISECONDS).build())
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"invalid_grant"}""").build())

        val tokens = (1..5).map { async(Dispatchers.IO) { auth.accessToken() } }.awaitAll()

        assertEquals(List(5) { "new" }, tokens)
        assertEquals(1, server.requestCount)
        assertEquals("rt2", store.session!!.refreshToken)
        assertEquals(AuthModel.State.SignedIn, auth.state.value)
    }

    @Test fun refusedRefreshSignsOut() = runBlocking {
        signedInWith(ChatSession("cid", "old", "rt1", clock))
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"invalid_grant"}""").build())
        assertThrows<AuthException.SignedOut> { runBlocking { auth.accessToken() } }
        assertNull(store.session)
        assertEquals(AuthModel.State.SignedOut, auth.state.value)
    }

    @Test fun serverTroubleDuringRefreshKeepsTheSession() = runBlocking {
        signedInWith(ChatSession("cid", "old", "rt1", clock))
        server.enqueue(MockResponse.Builder().code(503).body("busy").build())
        assertThrows<AuthException.Http> { runBlocking { auth.accessToken() } }
        assertEquals("rt1", store.session!!.refreshToken)
        assertEquals(AuthModel.State.SignedIn, auth.state.value)
    }

    @Test fun rejectionOfAnOldTokenReusesTheNewOne() = runBlocking {
        signedInWith(ChatSession("cid", "current", "rt", clock + 3600))
        assertEquals("current", auth.tokenAfterRejection("stale"))
        assertEquals(0, server.requestCount)

        server.enqueue(token("next", "rt2").build())
        assertEquals("next", auth.tokenAfterRejection("current"))
        assertEquals(1, server.requestCount)
    }

    /** Plays the browser: follows the authorize URL's redirect to the loopback listener. */
    private inner class FakeBrowser(private val state: (String) -> String = { it }) : AuthModel.Browser {
        var opened: okhttp3.HttpUrl? = null
        var broughtBack = false
        override fun open(url: String) {
            val authorize = url.toHttpUrl().also { opened = it }
            val callback = authorize.queryParameter("redirect_uri")!!.toHttpUrl().newBuilder()
                .addQueryParameter("code", "the-code")
                .addQueryParameter("state", state(authorize.queryParameter("state")!!))
                .build()
            Thread { OkHttpClient().newCall(Request.Builder().url(callback).build()).execute().close() }.start()
        }
        override fun bringAppToFront() { broughtBack = true }
        /** Server requests seen when the sign-in let the app sleep again; null = never. */
        var finishedAt: Int? = null
        var finishedCount = 0
        override fun finished() {
            finishedAt = server.requestCount
            finishedCount++
        }
    }

    @Test fun signInRegistersExchangesAndCachesTheClient() = runBlocking {
        auth.restore()
        server.enqueue(MockResponse.Builder().code(201).body("""{"client_id":"cid1"}""").build())
        server.enqueue(token("at", "rt").build())
        val browser = FakeBrowser()

        auth.runSignIn(browser)

        assertEquals(AuthModel.State.SignedIn, auth.state.value)
        assertEquals(ChatSession("cid1", "at", "rt", clock + 3600), store.session)
        assertEquals("cid1", store.clients[auth.origin])
        assertTrue(browser.broughtBack)
        // The app stays awake (SignInKeepAlive) through the callback and the code exchange,
        // then lets go once: register + exchange were both sent before.
        assertEquals(1, browser.finishedCount)
        assertEquals(2, browser.finishedAt)
        server.takeRequest() // register
        val exchange = server.takeRequest().body!!.utf8()
        val authorize = browser.opened!!
        assertTrue(exchange.contains("code=the-code"))
        // The exchange repeats the exact redirect_uri of /authorize, and proves the verifier.
        assertTrue(exchange.contains("redirect_uri=" + java.net.URLEncoder.encode(authorize.queryParameter("redirect_uri"), "UTF-8")))
        val verifier = Regex("code_verifier=([^&]+)").find(exchange)!!.groupValues[1]
        assertEquals(authorize.queryParameter("code_challenge"), Pkce.challengeFor(verifier))

        // A second sign-in reuses the client: no new registration.
        auth.signOut(revoke = false)
        server.enqueue(token("at2", "rt2").build())
        auth.runSignIn(FakeBrowser())
        assertEquals("at2", store.session!!.accessToken)
        assertEquals("/oauth/token", server.takeRequest().url.encodedPath)
        assertEquals(3, server.requestCount)
    }

    @Test fun forgedStateFailsAndForgetsTheClient() = runBlocking {
        auth.restore()
        server.enqueue(MockResponse.Builder().code(201).body("""{"client_id":"cid1"}""").build())

        val browser = FakeBrowser(state = { "forged" })
        auth.runSignIn(browser)

        assertEquals(1, browser.finishedCount) // a failed sign-in lets the app sleep too
        val state = auth.state.value
        assertTrue(state is AuthModel.State.Failed && !state.pageFailed && state.error is AuthException.StateMismatch)
        assertNull(store.session)
        assertNull(store.clients[auth.origin])
        assertEquals(1, server.requestCount) // no code exchange
    }

    @Test fun closingTheBrowserLetsTheAppSleep() = runBlocking {
        auth.restore()
        server.enqueue(MockResponse.Builder().code(201).body("""{"client_id":"cid1"}""").build())
        val browser = object : AuthModel.Browser {
            var finished = 0
            override fun open(url: String) { auth.cancelSignIn() } // the person closes the tab at once
            override fun bringAppToFront() = Unit
            override fun finished() { finished++ }
        }

        auth.runSignIn(browser)

        assertEquals(AuthModel.State.SignedOut, auth.state.value)
        assertEquals(1, browser.finished)
    }

    @Test fun signOutRevokesAndClears() = runBlocking {
        signedInWith(ChatSession("cid", "at", "rt", clock + 3600))
        server.enqueue(MockResponse.Builder().code(200).build())
        auth.signOut()
        assertNull(store.session)
        assertEquals(AuthModel.State.SignedOut, auth.state.value)
        assertTrue(server.takeRequest().body!!.utf8().contains("token=rt"))
        assertThrows<AuthException.SignedOut> { runBlocking { auth.accessToken() } }
        Unit
    }
}
