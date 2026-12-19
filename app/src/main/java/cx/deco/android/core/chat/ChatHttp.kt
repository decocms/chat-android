package cx.deco.android.core.chat

import cx.deco.android.core.auth.AuthModel
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * The client for the REST routes (`/api/...`), as the person. No cookies (see
 * [ChatOAuth.newHttpClient]); every request to the origin carries the Bearer.
 * A 401 goes to the session gate (session.expiry, [cx.deco.android.core.auth.SessionGate]): one shared refresh
 * and a retry; it signs out only when the refresh is refused or /api/me answers 401. A second 401 is not retried.
 *
 * OkHttp runs interceptors on its own threads, so blocking on the auth model
 * there is fine; the model's mutex keeps it to one refresh at a time.
 */
object ChatHttp {
    fun client(auth: AuthModel, base: OkHttpClient = ChatOAuth.newHttpClient()): OkHttpClient =
        base.newBuilder()
            .addInterceptor(BearerInterceptor(auth))
            .authenticator(RefreshAuthenticator(auth))
            .build()

    private fun bearer(request: Request): String? =
        request.header("Authorization")?.removePrefix("Bearer ")

    class BearerInterceptor(private val auth: AuthModel) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            if (request.header("Authorization") != null || !sameOrigin(request)) return chain.proceed(request)
            val token = runBlocking { auth.accessToken() }
            return chain.proceed(request.newBuilder().header("Authorization", "Bearer $token").build())
        }

        private fun sameOrigin(request: Request): Boolean =
            request.url.scheme == auth.originUrl.scheme && request.url.host == auth.originUrl.host && request.url.port == auth.originUrl.port
    }

    class RefreshAuthenticator(private val auth: AuthModel) : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            val rejected = bearer(response.request) ?: return null
            // A 401 from another host (an app's or MCP's own sign-in) says nothing about this session.
            val url = response.request.url
            if (url.scheme != auth.originUrl.scheme || url.host != auth.originUrl.host || url.port != auth.originUrl.port) return null
            val next = runBlocking { auth.tokenAfterRejection(rejected) } ?: return null
            // Already retried once: let this call fail (the gate has checked the session; a transient 401 is not a sign-out).
            if (response.priorResponse != null) return null
            return response.request.newBuilder().header("Authorization", "Bearer $next").build()
        }
    }
}
