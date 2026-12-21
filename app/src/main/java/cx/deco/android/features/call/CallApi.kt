package cx.deco.android.features.call

import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** An SDP, as the SFU and the Worker pass it. */
@Serializable
data class CallDescription(val type: String, val sdp: String)

/** A track to publish (by the transceiver's mid) or to receive (another session's track, by name). */
@Serializable data class PushTrack(val mid: String, val name: String)
@Serializable data class PullTrack(val session: String, val name: String)

@Serializable
data class CallTracksBody(
    val session: String,
    val offer: CallDescription? = null,
    val push: List<PushTrack>? = null,
    val pull: List<PullTrack>? = null,
)

/** The SFU's answer to a tracks request. A pull comes with an offer to answer at once. */
@Serializable
data class CallSfuResult(
    val sessionDescription: CallDescription? = null,
    val requiresImmediateRenegotiation: Boolean? = null,
    val tracks: List<SfuTrack>? = null,
) {
    @Serializable
    data class SfuTrack(
        val mid: String? = null,
        val trackName: String? = null,
        val sessionId: String? = null,
        val errorCode: String? = null,
    )
}

/** What a tracks request gave: the SFU's answer, or [Limit] (409: the month's screen budget is spent). */
sealed interface TracksResult {
    data class Ok(val result: CallSfuResult) : TracksResult
    data object Limit : TracksResult
}

/**
 * The room's call routes (decocms/chat src/calls.ts, web/features/call/callApi.ts): the WebRTC
 * negotiation with the Cloudflare Realtime SFU goes through the Worker, which holds the SFU's secret.
 * [http] carries the Bearer (core/chat/ChatHttp).
 */
open class CallApi(private val origin: HttpUrl, private val http: OkHttpClient) {
    /**
     * A new SFU session for me in the room's call. [thread]: the thread open now (the server no longer uses it).
     * [record] false: a call without the recorder, "Call sem gravar" (web callApi.ts `norec`, src/book.ts callJoin).
     */
    open suspend fun join(roomId: String, thread: String, record: Boolean = true): String {
        val query = mapOf("thread" to thread, "norec" to if (record) "0" else "1")
        return ChatJson.decodeFromString<JoinResult>(post(roomId, "join", "{}", query).second).session
    }

    open suspend fun tracks(roomId: String, body: CallTracksBody): TracksResult {
        val (status, text) = post(roomId, "tracks", ChatJson.encodeToString(body), allow = setOf(409))
        if (status == 409) return TracksResult.Limit
        return TracksResult.Ok(ChatJson.decodeFromString(text.ifBlank { "{}" }))
    }

    open suspend fun answer(roomId: String, session: String, answer: CallDescription) {
        post(roomId, "answer", ChatJson.encodeToString(AnswerBody(session, answer)))
    }

    /** Stops tracks by mid; [names] are the ones I no longer publish ("screen", "cam"). */
    open suspend fun close(roomId: String, session: String, mids: List<String>, names: List<String> = emptyList()) {
        post(roomId, "close", ChatJson.encodeToString(CloseBody(session, mids, names)))
    }

    /** Hang up: this session leaves the room's call. */
    open suspend fun leave(roomId: String, session: String) {
        post(roomId, "leave", ChatJson.encodeToString(LeaveBody(session)))
    }

    /** A DM's call rings me: no. */
    open suspend fun decline(roomId: String) {
        post(roomId, "decline", "{}")
    }

    /** deco.records' songs for the hold music (call.hold-music, `GET /api/records`); empty when the site is down. */
    open suspend fun records(): List<RecordSong> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(origin.newBuilder().addPathSegments("api/records").build()).get().header("accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use emptyList()
            ChatJson.decodeFromString<RecordsResult>(response.body.string()).songs
        }
    }

    private suspend fun post(
        roomId: String,
        step: String,
        json: String,
        query: Map<String, String> = emptyMap(),
        allow: Set<Int> = emptySet(),
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val url = origin.newBuilder().addPathSegments("api/books").addPathSegment(roomId).addPathSegments("call/$step")
            .apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val request = Request.Builder().url(url).post(json.toRequestBody(JSON)).header("accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful && response.code !in allow) throw ApiException(response.code, "call $step ${response.code}")
            response.code to text
        }
    }

    @Serializable private data class JoinResult(val session: String)
    @Serializable private data class RecordsResult(val songs: List<RecordSong> = emptyList())
    @Serializable private data class AnswerBody(val session: String, val answer: CallDescription)
    @Serializable private data class CloseBody(val session: String, val mids: List<String>, val names: List<String>)
    @Serializable private data class LeaveBody(val session: String)

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
