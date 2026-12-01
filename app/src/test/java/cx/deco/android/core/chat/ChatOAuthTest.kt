package cx.deco.android.core.chat

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ChatOAuthTest {
    private lateinit var server: MockWebServer
    private lateinit var oauth: ChatOAuth

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        oauth = ChatOAuth(server.url("/"))
    }

    @After fun tearDown() = server.close()

    private fun json(code: Int, body: String) =
        MockResponse.Builder().code(code).setHeader("content-type", "application/json").body(body).build()

    private fun form(body: String): Map<String, String> =
        "http://x/?$body".toHttpUrl().let { url -> url.queryParameterNames.associateWith { url.queryParameter(it)!! } }

    @Test fun registerSendsAPublicNativeClient() = runTest {
        server.enqueue(json(201, """{"client_id":"abc","client_name":"deco.chat Android"}"""))
        assertEquals("abc", oauth.register("http://127.0.0.1:5555/callback"))

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/oauth/register", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("http://127.0.0.1:5555/callback", body["redirect_uris"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("none", body["token_endpoint_auth_method"]!!.jsonPrimitive.content)
        assertEquals(listOf("authorization_code", "refresh_token"), body["grant_types"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertNull(request.headers["Cookie"])
    }

    @Test fun authorizationUrlCarriesPkceScopeAndState() {
        val url = oauth.authorizationUrl("cid", "http://127.0.0.1:1/callback", "st", "chal")
        assertEquals("/authorize", url.encodedPath)
        assertEquals("code", url.queryParameter("response_type"))
        assertEquals("cid", url.queryParameter("client_id"))
        assertEquals("http://127.0.0.1:1/callback", url.queryParameter("redirect_uri"))
        assertEquals("person offline_access", url.queryParameter("scope"))
        assertEquals("st", url.queryParameter("state"))
        assertEquals("chal", url.queryParameter("code_challenge"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
    }

    @Test fun exchangeIsFormEncodedWithVerifierAndSameRedirect() = runTest {
        server.enqueue(json(200, """{"access_token":"at","refresh_token":"rt","expires_in":3600,"scope":"person offline_access","token_type":"bearer"}"""))
        val session = oauth.exchange("code1", "cid", "http://127.0.0.1:9/callback", "ver", now = 1000)

        assertEquals(ChatSession("cid", "at", "rt", 4600), session)
        val request = server.takeRequest()
        assertEquals("/oauth/token", request.url.encodedPath)
        assertTrue(request.headers["Content-Type"]!!.startsWith("application/x-www-form-urlencoded"))
        assertEquals(
            mapOf(
                "grant_type" to "authorization_code", "code" to "code1", "redirect_uri" to "http://127.0.0.1:9/callback",
                "client_id" to "cid", "code_verifier" to "ver",
            ),
            form(request.body!!.utf8()),
        )
    }

    @Test fun refusesATokenWithoutPersonScope() = runTest {
        server.enqueue(json(200, """{"access_token":"at","refresh_token":"rt","expires_in":3600,"scope":"rooms offline_access"}"""))
        try {
            oauth.exchange("c", "cid", "r", "v")
            fail("a rooms token must be refused")
        } catch (e: AuthException.Server) {
            assertEquals("scope", e.error)
        }
    }

    @Test fun refreshKeepsTheRotatedToken() = runTest {
        server.enqueue(json(200, """{"access_token":"at2","refresh_token":"rt2","expires_in":60,"scope":"person offline_access"}"""))
        val next = oauth.refresh(ChatSession("cid", "at1", "rt1", 0), now = 10)
        assertEquals(ChatSession("cid", "at2", "rt2", 70), next)
        assertEquals(mapOf("grant_type" to "refresh_token", "refresh_token" to "rt1", "client_id" to "cid"), form(server.takeRequest().body!!.utf8()))
    }

    @Test fun refreshWithoutANewRefreshTokenKeepsTheOld() = runTest {
        server.enqueue(json(200, """{"access_token":"at2","expires_in":60,"scope":"person"}"""))
        assertEquals("rt1", oauth.refresh(ChatSession("cid", "at1", "rt1", 0), now = 0).refreshToken)
    }

    @Test fun oauthErrorsCarryTheirCode() = runTest {
        server.enqueue(json(400, """{"error":"invalid_grant","error_description":"Invalid refresh token"}"""))
        try {
            oauth.refresh(ChatSession("cid", "a", "r", 0))
            fail()
        } catch (e: AuthException.Http) {
            assertEquals(400, e.status)
            assertEquals("invalid_grant", e.error)
            assertTrue(e.isPermanent)
        }
    }

    @Test fun revokePostsTheRefreshTokenWithoutGrantType() = runTest {
        server.enqueue(MockResponse.Builder().code(200).build())
        oauth.revoke(ChatSession("cid", "at", "rt", 0))
        val sent = form(server.takeRequest().body!!.utf8())
        assertEquals(mapOf("token" to "rt", "token_type_hint" to "refresh_token", "client_id" to "cid"), sent)
        assertFalse("grant_type" in sent)
    }

    @Test fun stateMustMatch() {
        assertEquals("c", ChatOAuth.authorizationCode(mapOf("code" to "c", "state" to "s"), "s"))
        assertThrows<AuthException.StateMismatch> { ChatOAuth.authorizationCode(mapOf("code" to "c", "state" to "other"), "s") }
        assertThrows<AuthException.StateMismatch> { ChatOAuth.authorizationCode(mapOf("code" to "c"), "s") }
        assertThrows<AuthException.MissingCode> { ChatOAuth.authorizationCode(mapOf("state" to "s"), "s") }
        val denied = assertThrows<AuthException.Server> { ChatOAuth.authorizationCode(mapOf("error" to "access_denied", "state" to "s"), "s") }
        assertEquals("access_denied", denied.error)
    }

    @Test fun freshnessKeepsAMinuteOfSlack() {
        assertTrue(ChatSession("c", "a", "r", expiresAt = 1061).isFresh(now = 1000))
        assertFalse(ChatSession("c", "a", "r", expiresAt = 1060).isFresh(now = 1000))
    }
}

inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
    try {
        block()
    } catch (e: Throwable) {
        if (e is T) return e
        throw AssertionError("expected ${T::class.simpleName}, got $e", e)
    }
    throw AssertionError("expected ${T::class.simpleName}, nothing thrown")
}
