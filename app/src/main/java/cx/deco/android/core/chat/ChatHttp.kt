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
 * A 401 refreshes once and retries; a second 401 signs out.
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
            // Already retried once with a fresh token: the server does not want this session.
            if (response.priorResponse != null) {
                runBlocking { auth.signOut(revoke = false) }
                return null
            }
            val next = runBlocking { auth.tokenAfterRejection(rejected) } ?: return null
            return response.request.newBuilder().header("Authorization", "Bearer $next").build()
        }
    }
}
