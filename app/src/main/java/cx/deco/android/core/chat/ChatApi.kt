package cx.deco.android.core.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * deco.chat's REST side, as the person (Bearer with scope `person`).
 * iOS: `App/Core/Chat/ChatAPI.swift`; routes and shapes from decocms/chat
 * `src/api.ts` and `shared/schemas.ts`.
 */
class ChatApi(private val origin: HttpUrl, private val http: OkHttpClient) {
    suspend fun me(): Me = ChatOAuth.json.decodeFromString(get("/api/me").decodeToString())

    /** Your profile (handle and name); `/auth/profile/<email>`. */
    suspend fun profile(who: String): Profile =
        ChatOAuth.json.decodeFromString(get(origin.newBuilder().addPathSegments("auth/profile").addPathSegment(who).build()).decodeToString())

    /** Your photo's bytes; the version busts the cache. */
    suspend fun avatar(email: String, version: Double): ByteArray =
        get(origin.newBuilder().addPathSegments("api/avatar").addPathSegment(email).addQueryParameter("v", version.toLong().toString()).build())

    private suspend fun get(path: String): ByteArray = get(origin.resolve(path)!!)

    private suspend fun get(url: HttpUrl): ByteArray = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("accept", "application/json").build()).execute().use { response ->
            val bytes = response.body.bytes()
            if (!response.isSuccessful) {
                val message = runCatching {
                    ChatOAuth.json.parseToJsonElement(bytes.decodeToString()).jsonObject["error"]?.jsonPrimitive?.content
                }.getOrNull()
                throw ApiException(response.code, message ?: "HTTP ${response.code}")
            }
            bytes
        }
    }
}

class ApiException(val status: Int, message: String) : IOException(message)

/** `GET /api/me`, the fields the app reads so far. */
@Serializable
data class Me(
    val email: String,
    val name: String? = null,
    /** Your photo's version, for /api/avatar (null = none). */
    val avatar: Double? = null,
)

@Serializable
data class Profile(val handle: String, val name: String? = null)
