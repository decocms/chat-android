package cx.deco.android.core.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID

/**
 * deco.chat's REST side, as the person (Bearer with scope `person`, added by
 * [ChatHttp]). iOS: `App/Core/Chat/ChatAPI.swift`; routes and shapes from
 * decocms/chat `src/api.ts` and `shared/schemas.ts`.
 */
class ChatApi(val origin: HttpUrl, private val http: OkHttpClient) {

    // Account

    suspend fun me(): Me = decode(get(url("api/me")))

    /** /api/me and its raw bytes, for the home's disk cache (home.instant-draw). */
    suspend fun meWithBytes(): Pair<Me, ByteArray> {
        val bytes = get(url("api/me"))
        return decode<Me>(bytes) to bytes
    }

    /** "Como você entra": each sign-in method, when it was last used and how often. */
    suspend fun logins(): List<Login> = decode<LoginsResult>(get(url("api/me/logins"))).logins

    suspend fun setName(name: String) {
        send("POST", url("api/me"), json { put("name", name) })
    }

    /** A JPEG of at most 1 MB (the server's limit); returns the new photo version. */
    suspend fun setAvatar(jpeg: ByteArray): Double =
        decode<AvatarResult>(send("POST", url("api/me/avatar"), jpeg.toRequestBody(JPEG))).avatar

    suspend fun setReadReceipts(on: Boolean): Boolean =
        decode<OnResult>(send("POST", url("api/me/read-receipts"), json { put("on", on) })).on

    suspend fun setHandle(handle: String): String =
        decode<HandleResult>(send("POST", url("api/me/handle"), json { put("handle", handle) })).handle

    suspend fun setProfilePublic(on: Boolean): ProfileSettings =
        decode(send("POST", url("api/me/profile"), json { put("public", on) }))

    /** A profile by handle, or by email for someone you share a room with. */
    suspend fun profile(who: String): Profile = decode(get(url("auth/profile", who)))

    /** A photo's bytes; the version busts the cache. */
    suspend fun avatar(email: String, version: Double): ByteArray =
        get(url("api/avatar", email).newBuilder().addQueryParameter("v", version.toLong().toString()).build())

    // Rooms by link

    /** Where you stand with a room from its link (`/auth/room/:id`). */
    suspend fun access(roomId: String): RoomAccess = decode(get(url("auth/room", roomId)))

    suspend fun requestAccess(roomId: String) {
        send("POST", url("api/books", roomId, "request"), json {})
    }

    suspend fun answerInvite(roomId: String, yes: Boolean) {
        send("POST", url("api/books", roomId, "invite"), json { put("yes", yes) })
    }

    // Home, inbox, rooms

    suspend fun inbox(): Inbox = decode(get(url("api/inbox")))

    /** `ref`: m<msg>, t<task>, a / b<msg>, e<epic>, r<msg>, d<msg> (a mention). */
    suspend fun resolveWait(bookId: String, ref: String) {
        send("POST", url("api/waits/resolve"), json { put("book_id", bookId); put("ref", ref) })
    }

    suspend fun markRead(bookId: String) {
        send("POST", url("api/books", bookId, "read"), json {})
    }

    suspend fun setArchived(bookId: String, archived: Boolean) {
        send("POST", url("api/books", bookId, "archive"), json { put("archived", archived) })
    }

    suspend fun leave(bookId: String) {
        send("POST", url("api/books", bookId, "leave"), json {})
    }

    suspend fun archived(): List<ArchivedRoom> = decode<ArchivedResult>(get(url("api/archived"))).books

    suspend fun companyRooms(): CompanyRooms = decode(get(url("api/org/rooms")))

    /** A company room lets you in at once; otherwise this is an access request. */
    suspend fun join(bookId: String): Boolean =
        decode<JoinResult>(send("POST", url("api/books", bookId, "request"), json {})).member == true

    /** A post over HTTP (inbox replies, the ask router's with [routed]), as the web's. */
    suspend fun post(bookId: String, text: String, thread: String, clientId: String = UUID.randomUUID().toString(), routed: Boolean = false) {
        val result = decode<PostResult>(
            send("POST", url("api/books", bookId, "post"), json {
                put("text", text); put("thread", thread); put("client_id", clientId)
                if (routed) put("routed", true)
            }),
        )
        if (!result.ok) throw ApiException(400, result.error ?: "recusado")
    }

    /** "O que é e com quem?": titles the room, posts the text, invites who it names. */
    suspend fun startRoom(text: String): StartedRoom = decode(send("POST", url("api/books/start"), json { put("text", text) }))

    /** "O que vamos resolver?": where this text should go. */
    suspend fun route(text: String): RouteSuggestion = decode(send("POST", url("api/route"), json { put("text", text) }))

    /** "Recusar" a message request. */
    suspend fun dismissRequest(email: String) {
        call(Request.Builder().url(url("api/friends", email)).delete().build())
    }

    /** A room's colour on your list (yours only); null clears it. */
    suspend fun setTint(bookId: String, tint: String?) {
        send("POST", url("api/books", bookId, "tint"), json { put("tint", tint) })
    }

    /** A PNG of at most 256 KB; returns the new icon version. */
    suspend fun setIcon(bookId: String, png: ByteArray): Double? =
        decode<IconResult>(send("POST", url("api/books", bookId, "icon"), png.toRequestBody(PNG))).icon

    /** Whether one of your Claudes is connected (onboarding waits for one). */
    suspend fun agentsConnected(): Boolean = grants().isNotEmpty()

    suspend fun search(query: String): SearchResult =
        decode(get(url("api/search").newBuilder().addQueryParameter("q", query).build()))

    /** Raw bytes of a path on the origin (room icons, files), with the Bearer. */
    suspend fun bytes(path: String): ByteArray = get(origin.resolve(path) ?: throw ApiException(0, "bad path $path"))

    // A room's people (people.*), its company switch and its own search

    /** Invites by email (people.invite); the server mails them. Not in a DM. */
    suspend fun invite(bookId: String, email: String) {
        send("POST", url("api/books", bookId, "members"), json { put("email", email) })
    }

    /** Removes a member, or cancels an invite (people.remove, people.invites-manage). */
    suspend fun removeMember(bookId: String, email: String) {
        send("DELETE", url("api/books", bookId, "members", email), json {})
    }

    /** Lets in (true) or turns down (false) an access request (people.access-requests). */
    suspend fun answerAccess(bookId: String, email: String, ok: Boolean) {
        send("POST", url("api/books", bookId, "requests"), json { put("email", email); put("ok", ok) })
    }

    /** The company a room can open to, and whether it is open (people.domain-open). */
    suspend fun org(bookId: String): RoomOrg = decode(get(url("api/books", bookId, "org")))

    suspend fun setOrgOpen(bookId: String, open: Boolean): RoomOrg =
        decode(send("POST", url("api/books", bookId, "org"), json { put("open", open) }))

    /** The agents connected to a room, with listening/seen and context (room-sidebar.agent-presence). */
    suspend fun roomAgents(bookId: String): List<RoomAgent> = decode<RoomAgentsResult>(get(url("api/books", bookId, "agents"))).agents

    /** A DM with someone: its room id when it opens at once, null when it became a message request. */
    suspend fun connect(email: String, text: String? = null): String? =
        decode<ConnectResult>(send("POST", url("api/friends"), json { put("email", email); if (text != null) put("text", text) })).id

    /** In-room search (room-shell.room-search): words and/or a person, paged by [before]. */
    suspend fun roomSearch(bookId: String, query: String, from: String? = null, before: Long? = null): RoomSearchResult {
        val u = url("api/books", bookId, "search").newBuilder().addQueryParameter("q", query)
        if (from != null) u.addQueryParameter("from", from)
        if (before != null) u.addQueryParameter("before", before.toString())
        return decode(get(u.build()))
    }

    // Agents (Settings)

    /** Your connected Claudes, one per grant (agents.connections). */
    suspend fun grants(): List<Grant> = decode<GrantsResult>(get(url("api/agents"))).agents

    suspend fun revoke(ids: List<String>) {
        send("POST", url("api/agents/revoke"), json { putJsonArray("ids") { ids.forEach { add(JsonPrimitive(it)) } } })
    }

    // Agents na nuvem (Settings; sandboxes.credentials): sealed on the server, only "connected" comes back.

    suspend fun freestyleConnected(): Boolean = decode<ConnectedResult>(get(url("api/freestyle"))).connected

    /** null removes the key. */
    suspend fun setFreestyleKey(key: String?) {
        if (key != null) send("POST", url("api/freestyle"), json { put("key", key) }) else send("DELETE", url("api/freestyle"), json {})
    }

    /** null removes the token. */
    suspend fun setClaudeToken(token: String?) {
        if (token != null) send("POST", url("api/claude-token"), json { put("token", token) }) else send("DELETE", url("api/claude-token"), json {})
    }

    // Transport

    private fun url(path: String, vararg segments: String): HttpUrl =
        origin.newBuilder().addPathSegments(path).apply { segments.forEach { addPathSegment(it) } }.build()

    private inline fun <reified T> decode(bytes: ByteArray): T =
        ChatJson.decodeFromString(bytes.decodeToString().ifBlank { "{}" })

    private fun json(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): RequestBody =
        buildJsonObject(build).toString().toRequestBody(JSON)

    private suspend fun get(url: HttpUrl): ByteArray = call(Request.Builder().url(url).get().build())

    private suspend fun send(method: String, url: HttpUrl, body: RequestBody): ByteArray =
        call(Request.Builder().url(url).method(method, body).build())

    private suspend fun call(request: Request): ByteArray = withContext(Dispatchers.IO) {
        http.newCall(request.newBuilder().header("accept", "application/json").build()).execute().use { response ->
            val bytes = response.body.bytes()
            if (!response.isSuccessful) {
                val message = runCatching {
                    ChatJson.parseToJsonElement(bytes.decodeToString()).jsonObject["error"]?.jsonPrimitive?.content
                }.getOrNull()
                throw ApiException(response.code, message ?: "HTTP ${response.code}")
            }
            bytes
        }
    }

    @Serializable private data class LoginsResult(val logins: List<Login> = emptyList())
    @Serializable private data class AvatarResult(val avatar: Double)
    @Serializable private data class OnResult(val on: Boolean)
    @Serializable private data class HandleResult(val handle: String)
    @Serializable private data class ArchivedResult(val books: List<ArchivedRoom> = emptyList())
    @Serializable private data class JoinResult(val member: Boolean? = null)
    @Serializable private data class PostResult(val ok: Boolean = true, val error: String? = null)
    @Serializable private data class IconResult(val icon: Double? = null)
    @Serializable private data class GrantsResult(val agents: List<Grant> = emptyList())
    @Serializable private data class RoomAgentsResult(val agents: List<RoomAgent> = emptyList())
    @Serializable private data class ConnectResult(val id: String? = null)
    @Serializable private data class ConnectedResult(val connected: Boolean = false)

    private companion object {
        val JSON = "application/json".toMediaType()
        val JPEG = "image/jpeg".toMediaType()
        val PNG = "image/png".toMediaType()
    }
}

class ApiException(val status: Int, message: String) : IOException(message)

/** Parameters for a socket command, built like a JSON object. */
fun params(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject(build)

internal fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
