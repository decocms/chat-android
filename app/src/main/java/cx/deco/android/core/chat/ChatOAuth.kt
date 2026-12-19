package cx.deco.android.core.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.UUID

/**
 * deco.chat's OAuth 2.1 surface, as a native app of the person. Port of
 * chat-ios `App/Core/Chat/ChatOAuth.swift` (same flow as chat-desktop `src/person.rs`).
 *
 * The server side is `@cloudflare/workers-oauth-provider` (decocms/chat `src/connect.ts`).
 * What this keeps (each one cost the iOS app a debugging round):
 * - scope `person offline_access`; a token whose scope lacks `person` is refused
 *   (it would post as an agent).
 * - dynamic registration (`POST /oauth/register`), PKCE S256, `GET /authorize`,
 *   `POST /oauth/token` (form-encoded). Refresh tokens rotate: keep the new one.
 * - redirect is loopback `http://127.0.0.1:<port>/callback`: the server refuses
 *   custom schemes. For loopback redirects the server ignores the port when it
 *   matches against the registered URI (RFC 8252 §7.3), so one registration
 *   serves every sign-in; `redirect_uri` must still be byte-identical between
 *   `/authorize` and the code exchange of one sign-in.
 * - the HTTP client carries no cookies: a cookie makes the server treat the
 *   request as the web app and enforce a CSRF origin check.
 * - revocation is `POST /oauth/token` with `token` and no `grant_type`.
 */
class ChatOAuth(
    val origin: HttpUrl,
    private val http: OkHttpClient = newHttpClient(),
    private val clientName: String = CLIENT_NAME,
) {
    /** Dynamic registration (RFC 7591); returns the client id. */
    suspend fun register(redirectUri: String): String {
        val body = buildJsonObject {
            put("client_name", clientName)
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(redirectUri))))
            put("token_endpoint_auth_method", "none")
            put("grant_types", JsonArray(listOf(JsonPrimitive("authorization_code"), JsonPrimitive("refresh_token"))))
            put("response_types", JsonArray(listOf(JsonPrimitive("code"))))
        }.toString()
        val request = Request.Builder()
            .url(origin.resolve("/oauth/register")!!)
            .post(body.toRequestBody(JSON))
            .build()
        val text = call(request, step = "client registration")
        return json.decodeFromString<Registered>(text).client_id
    }

    fun authorizationUrl(clientId: String, redirectUri: String, state: String, challenge: String): HttpUrl =
        origin.resolve("/authorize")!!.newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("scope", SCOPE)
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .build()

    suspend fun exchange(code: String, clientId: String, redirectUri: String, verifier: String, now: Long = nowSeconds()): ChatSession =
        token(
            clientId,
            now,
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to redirectUri,
            "client_id" to clientId,
            "code_verifier" to verifier,
        )

    /** Refresh tokens rotate: keep whichever one comes back, else the old one. */
    suspend fun refresh(old: ChatSession, now: Long = nowSeconds()): ChatSession {
        val next = token(
            old.clientId,
            now,
            "grant_type" to "refresh_token",
            "refresh_token" to old.refreshToken,
            "client_id" to old.clientId,
        )
        return if (next.refreshToken.isEmpty()) next.copy(refreshToken = old.refreshToken) else next
    }

    /** Revokes the grant's refresh token (RFC 7009 on the token endpoint). Best effort. */
    suspend fun revoke(session: ChatSession) {
        val token = session.refreshToken.ifEmpty { session.accessToken }
        val form = FormBody.Builder()
            .add("token", token)
            .add("token_type_hint", if (session.refreshToken.isEmpty()) "access_token" else "refresh_token")
            .add("client_id", session.clientId)
            .build()
        call(Request.Builder().url(origin.resolve("/oauth/token")!!).post(form).build(), step = "revoke")
    }

    /**
     * session.expiry: `GET /api/me` with [token], its HTTP status; null when it never answered. On the plain
     * client (no refresh on 401): [cx.deco.android.core.auth.SessionGate] asks it whether a session has ended.
     */
    suspend fun meStatus(token: String): Int? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(origin.resolve("/api/me")!!).header("Authorization", "Bearer $token").build()
        try {
            http.newCall(request).execute().use { it.code }
        } catch (_: IOException) {
            null
        }
    }

    private suspend fun token(clientId: String, now: Long, vararg fields: Pair<String, String>): ChatSession {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        val request = Request.Builder().url(origin.resolve("/oauth/token")!!).post(form).build()
        return ChatSession.fromTokenResponse(clientId, call(request, step = "token exchange"), now)
    }

    private suspend fun call(request: Request, step: String): String = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { response -> checkOk(response, step) }
    }

    @Serializable
    private data class Registered(val client_id: String)

    companion object {
        const val SCOPE = "person offline_access"
        const val CLIENT_NAME = "deco.chat Android"

        private val JSON = "application/json".toMediaType()
        internal val json = Json { ignoreUnknownKeys = true }

        /**
         * The client for every deco.chat call: no cookie jar (OkHttp's default is
         * none; stated here so nobody adds one), redirects not followed into a
         * browser login page.
         */
        fun newHttpClient(builder: OkHttpClient.Builder = OkHttpClient.Builder()): OkHttpClient =
            builder.cookieJar(CookieJar.NO_COOKIES).build()

        fun nowSeconds(): Long = System.currentTimeMillis() / 1000

        /** A fresh, unguessable `state` for one sign-in. */
        fun newState(): String = UUID.randomUUID().toString()

        /**
         * Pulls the code out of the callback's query, rejecting a mismatched
         * `state` (the CSRF defence, so a missing state fails too).
         */
        fun authorizationCode(query: Map<String, String>, expectedState: String): String {
            query["error"]?.let { throw AuthException.Server(it, query["error_description"]) }
            if (query["state"] != expectedState) throw AuthException.StateMismatch()
            return query["code"]?.takeIf { it.isNotEmpty() } ?: throw AuthException.MissingCode()
        }

        internal fun checkOk(response: Response, step: String): String {
            val text = response.body.string()
            if (response.isSuccessful) return text
            val error = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
            throw AuthException.Http(step, response.code, error, text.take(300))
        }
    }
}

/** The person's session: what the token store keeps, as one blob so the tokens never drift apart. */
@Serializable
data class ChatSession(
    val clientId: String,
    val accessToken: String,
    val refreshToken: String,
    /** Seconds since 1970. */
    val expiresAt: Long,
) {
    /** A minute of slack so a request never leaves with a token that dies in flight. */
    fun isFresh(now: Long = ChatOAuth.nowSeconds()): Boolean = expiresAt > now + 60

    companion object {
        @Serializable
        private data class Wire(
            val access_token: String,
            val refresh_token: String? = null,
            val expires_in: Long? = null,
            val scope: String? = null,
        )

        /**
         * Refuses a token without scope `person`: it would act as an agent, and
         * every post would show up as the person's Claude.
         */
        fun fromTokenResponse(clientId: String, body: String, now: Long): ChatSession {
            val wire = ChatOAuth.json.decodeFromString<Wire>(body)
            if ("person" !in (wire.scope ?: "").split(' ')) throw AuthException.Server("scope", "O servidor não deu o escopo person.")
            return ChatSession(clientId, wire.access_token, wire.refresh_token ?: "", now + (wire.expires_in ?: 3600))
        }
    }
}

sealed class AuthException(message: String) : IOException(message) {
    class StateMismatch : AuthException("state mismatch")
    class MissingCode : AuthException("missing code")
    class Cancelled : AuthException("cancelled")
    class SignedOut : AuthException("signed out")
    class Server(val error: String, val description: String?) : AuthException(description ?: error)

    /** A non-2xx answer; [error] is the OAuth `error` code when the body had one. */
    class Http(val step: String, val status: Int, val error: String?, val body: String) :
        AuthException("$step failed (HTTP $status): $body") {
        /**
         * The grant or client is gone for good (RFC 6749 §5.2): only a new sign-in helps. A 408 or 429 is the server
         * busy, not a refusal: session.expiry signs out only on a refused grant, never on a transient answer.
         */
        val isPermanent: Boolean get() = status in 400..499 && status != 408 && status != 429
    }
}
