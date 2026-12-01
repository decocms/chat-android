package cx.deco.android.core.chat

import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.auth.InMemoryTokenStore
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ChatHttpTest {
    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryTokenStore
    private lateinit var auth: AuthModel
    private lateinit var api: ChatApi
    /** Cancelled and drained by the rule when the test ends. */
    @get:Rule val main = MainDispatcherRule()
    private val scope = main.scope(Dispatchers.IO)
    private val now = 1_000L

    @Before fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        store = InMemoryTokenStore().apply { session = ChatSession("cid", "at1", "rt1", now + 3600) }
        auth = AuthModel(ChatOAuth(server.url("/")), store, scope, now = { now })
        auth.restore()
        api = ChatApi(server.url("/"), ChatHttp.client(auth))
    }

    @After fun tearDown() {
        server.close()
    }

    private val meBody = """{"email":"dex@deco.cx","name":"Dex","avatar":3,"books":[]}"""

    @Test fun sendsTheBearerAndNoCookies() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).setHeader("Set-Cookie", "session=web; Path=/").body(meBody).build())
        server.enqueue(MockResponse.Builder().code(200).body(meBody).build())

        assertEquals(Me("dex@deco.cx", "Dex", 3.0), api.me())
        api.me()

        val first = server.takeRequest()
        assertEquals("/api/me", first.url.encodedPath)
        assertEquals("Bearer at1", first.headers["Authorization"])
        // The server set a cookie; the client must not send it back (it would look like the web app).
        assertNull(server.takeRequest().headers["Cookie"])
    }

    @Test fun unauthorizedRefreshesOnceAndRetries() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"unauthorized"}""").build())
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("""{"access_token":"at2","refresh_token":"rt2","expires_in":3600,"scope":"person offline_access"}""").build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body(meBody).build())

        assertEquals("Dex", api.me().name)

        assertEquals("Bearer at1", server.takeRequest().headers["Authorization"])
        assertEquals("/oauth/token", server.takeRequest().url.encodedPath)
        assertEquals("Bearer at2", server.takeRequest().headers["Authorization"])
        assertEquals("rt2", store.session!!.refreshToken)
    }

    @Test fun unauthorizedAfterRefreshSignsOut() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("""{"access_token":"at2","refresh_token":"rt2","expires_in":3600,"scope":"person offline_access"}""").build(),
        )
        server.enqueue(MockResponse.Builder().code(401).build())

        val error = assertThrows<ApiException> { runBlocking { api.me() } }

        assertEquals(401, error.status)
        assertEquals(3, server.requestCount)
        assertNull(store.session)
        assertEquals(AuthModel.State.SignedOut, auth.state.value)
    }
}
