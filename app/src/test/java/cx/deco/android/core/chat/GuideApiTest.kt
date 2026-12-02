package cx.deco.android.core.chat

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** navigation.guide: GET /guide answers with a redirect to your guide room, read and not followed. */
class GuideApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ChatApi

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = ChatApi(server.url("/"), OkHttpClient())
    }

    @After fun tearDown() = server.close()

    private fun redirect(location: String) =
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", location).build())

    @Test fun theRedirectNamesTheRoom() = runBlocking {
        redirect("/b/f94aedb83899")
        assertEquals("f94aedb83899", api.guideRoom())
        val request = server.takeRequest()
        assertEquals("GET /guide", "${request.method} ${request.url.encodedPath}")
        // Not followed: the room page is the web's, the app opens the room itself.
        assertEquals(1, server.requestCount)
    }

    @Test fun anAbsoluteRedirectOnTheOriginWorksToo() = runBlocking {
        redirect(server.url("/b/abc123").toString())
        assertEquals("abc123", api.guideRoom())
    }

    @Test fun theSignInPageMeansTheBearerWasNotTaken() = runBlocking {
        redirect("/login?next=%2Fguide")
        val error = runCatching { api.guideRoom() }.exceptionOrNull() as ApiException
        assertEquals(401, error.status)
    }

    @Test fun noRedirectOrAnotherHostIsNoRoom() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("<html></html>").build())
        assertEquals(502, (runCatching { api.guideRoom() }.exceptionOrNull() as ApiException).status)
        redirect("https://evil.example/b/abc123")
        assertEquals(502, (runCatching { api.guideRoom() }.exceptionOrNull() as ApiException).status)
        redirect("/b/abc123/extra")
        assertTrue(runCatching { api.guideRoom() }.exceptionOrNull() is ApiException)
    }
}
