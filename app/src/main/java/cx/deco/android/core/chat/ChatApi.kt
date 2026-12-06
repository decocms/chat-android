package cx.deco.android.core.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

    /** "Mostrar de onde envio minhas mensagens" ([SentVia]). */
    suspend fun setShowMessageVia(on: Boolean): Boolean =
        decode<OnResult>(send("POST", url("api/me/message-via"), json { put("on", on) })).on

    suspend fun setHandle(handle: String): String =
        decode<HandleResult>(send("POST", url("api/me/handle"), json { put("handle", handle) })).handle

    suspend fun setProfilePublic(on: Boolean): ProfileSettings =
        decode(send("POST", url("api/me/profile"), json { put("public", on) }))

    /** A profile by handle, or by email for someone you share a room with. */
    suspend fun profile(who: String): Profile = decode(get(url("auth/profile", who)))

    /** An agent (`/auth/agent/<id>`): its name and its person, for a mention link `/a/<id>`. */
    suspend fun agent(id: String): AgentRef = decode(get(url("auth/agent", id)))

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

    /**
     * navigation.reorder / folders: your whole rail in order, each item a room
     * alone (`folder` null) or a folder with its rooms (POST /api/rail).
     */
    suspend fun saveRail(items: List<Pair<String?, List<String>>>) {
        send("POST", url("api/rail"), json {
            putJsonArray("items") {
                items.forEach { (folder, rooms) ->
                    add(buildJsonObject {
                        if (folder == null) {
                            put("room", rooms.single())
                        } else {
                            put("folder", folder)
                            putJsonArray("rooms") { rooms.forEach { add(JsonPrimitive(it)) } }
                        }
                    })
                }
            }
        })
    }

    /** "Configurações da pasta": its name (empty = none) and colour (null = none). */
    suspend fun setRailFolder(id: String, name: String?, tint: String?) {
        send("POST", url("api/rail/folders", id), json { put("name", name); put("tint", tint) })
    }

    /**
     * Marks the room read. With [thread], only that thread up to message [upTo] (decocms/chat
     * after the car PR; an older server reads the whole room whatever the body says, so
     * callers send [thread] only to a server that sent structured pushes).
     */
    suspend fun markRead(bookId: String, thread: String? = null, upTo: Long? = null) {
        send("POST", url("api/books", bookId, "read"), json {
            if (thread != null) put("thread", thread)
            if (thread != null && upTo != null) put("upTo", upTo)
        })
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

    /** A post over HTTP (inbox replies, the ask router's with [routed], forwards with [files]), as the web's. */
    suspend fun post(
        bookId: String,
        text: String,
        thread: String,
        clientId: String = UUID.randomUUID().toString(),
        routed: Boolean = false,
        files: List<String> = emptyList(),
        /** Where it was written ([SentVia]): [SentVia.ANDROID_AUTO] for a voice reply from Android Auto. */
        sentVia: String = SentVia.ANDROID,
        /**
         * How it was said: "voice" from the voice mode (features/voice). The server takes any string here and
         * reads only "car" (shared/schemas.ts PostMessageBody, shared/sentVia.ts humanSentVia), so it is safe to send.
         */
        via: String? = null,
    ): Long? {
        val result = decode<PostResult>(
            send("POST", url("api/books", bookId, "post"), json {
                put("text", text)
                put("thread", thread)
                put("client_id", clientId)
                if (routed) put("routed", true)
                if (files.isNotEmpty()) putJsonArray("files") { files.forEach { add(JsonPrimitive(it)) } }
                put("sent_via", sentVia)
                if (via != null) put("via", via)
            }),
        )
        if (!result.ok) throw ApiException(400, result.error ?: "recusado")
        return result.id
    }

    /**
     * Speech to text on the server (`POST /api/books/:id/stt`, Whisper; the web's dictation refinement): [audio] is
     * the recording (a WAV here, at most 4 MB), [lang] "pt"/"en", [prompt] words to expect (room names). Nothing is
     * kept on the server. 429 = too many in a row.
     */
    suspend fun stt(bookId: String, audio: ByteArray, type: String, lang: String, prompt: String? = null): String {
        val target = url("api/books", bookId, "stt").newBuilder()
            .addQueryParameter("lang", lang)
            .apply { if (!prompt.isNullOrBlank()) addQueryParameter("prompt", prompt.take(STT_PROMPT_MAX)) }
            .build()
        return decode<SttResult>(send("POST", target, audio.toRequestBody(type.toMediaType()))).text.trim()
    }

    /**
     * The voice mode's cloud voice (decocms/chat `POST /api/books/:id/tts`): [text] (≤ 2,500 characters) as MP3
     * bytes. No answer within [firstByteMs] or the whole within [totalMs]: an [java.io.InterruptedIOException]
     * (OkHttp's timeout). A server without the route answers 404, one whose provider is off 503
     * ([ApiException.status]). Cancelling the coroutine cancels the request.
     */
    suspend fun tts(bookId: String, text: String, lang: String, firstByteMs: Long, totalMs: Long): ByteArray {
        val client = http.newBuilder()
            .readTimeout(firstByteMs, TimeUnit.MILLISECONDS)
            .callTimeout(totalMs, TimeUnit.MILLISECONDS)
            .build()
        val request = Request.Builder().url(url("api/books", bookId, "tts"))
            .post(json { put("text", text); put("lang", lang) })
            .header("accept", "audio/mpeg")
            .build()
        val call = client.newCall(request)
        try {
            return call.await().use { response ->
                val bytes = runInterruptible(Dispatchers.IO) { response.body.bytes() }
                if (!response.isSuccessful) throw ApiException(response.code, errorOf(bytes) ?: "HTTP ${response.code}")
                bytes
            }
        } catch (e: CancellationException) {
            call.cancel()
            throw e
        }
    }

    /**
     * "Sair de todos os aparelhos" (account.signout-all): ends every session of the person,
     * this one too, with this app's Bearer (decocms/chat#709). The server refuses another
     * Origin; a native request sends none. 401 = this session had already ended.
     */
    suspend fun logoutAll() {
        send("POST", url("auth/logout-all"), json {})
    }

    /**
     * This device's FCM token for native push (`POST /api/push/fcm/subscribe`). A server
     * without FCM support answers 404 ([ApiException.status]): the app keeps its local look.
     */
    /**
     * Registers this device's FCM token, with what this app can draw ([PUSH_CAPS], decocms/chat#901):
     * `conversation` = it builds a car conversation per thread (so the server may push agent replies),
     * `silent` = it honours `silent: "1"` (update the conversation without alerting). Sent on every
     * subscribe and token refresh.
     */
    suspend fun pushSubscribe(token: String) {
        send("POST", url("api/push/fcm/subscribe"), json {
            put("token", token)
            put("platform", "android")
            putJsonArray("caps") { PUSH_CAPS.forEach { add(JsonPrimitive(it)) } }
        })
    }

    /**
     * The welcome push when Notificações is turned on (`POST /api/push/test`), to this device
     * only: the server sends it through FCM to [fcmToken] and no web push.
     */
    suspend fun pushTest(fcmToken: String) {
        send("POST", url("api/push/test"), json { put("fcm_token", fcmToken) })
    }

    /** Stops push to this device (notifications turned off). */
    suspend fun pushUnsubscribe(token: String) {
        send("POST", url("api/push/fcm/unsubscribe"), json { put("token", token) })
    }

    /** "O que é e com quem?": titles the room, posts the text, invites who it names. */
    suspend fun startRoom(text: String): StartedRoom = decode(send("POST", url("api/books/start"), json { put("text", text) }))

    /**
     * The newest [limit] messages of a room's [thread] (`GET /api/books/:id/messages`, a stateless page by
     * message id): what Android Auto's conversation list reads (features/car) without opening the room's socket.
     */
    suspend fun messages(bookId: String, thread: String = MAIN_THREAD, limit: Int = 20): MessagesPage =
        decode(
            get(
                url("api/books", bookId, "messages").newBuilder()
                    .addQueryParameter("thread", thread)
                    .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
                    .build(),
            ),
        )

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

    // A room's agents (agents.*): the ✻ pane. iOS: ChatAPI "MARK: Agents".

    /** The whole `GET /api/books/:id/agents`: your switch, everyone's agents, your machines and agents. */
    suspend fun agentsRoom(bookId: String): AgentsRoom = decode(get(url("api/books", bookId, "agents")))

    /** "Ligar / Desligar agent" (agents.toggle): your seats here; returns the new state. */
    suspend fun setClaude(bookId: String, on: Boolean): Boolean =
        decode<ClaudeResult>(send("POST", url("api/books", bookId, "claude"), json { put("on", on) })).claudeOn

    /** One switch of yours here: an agent (persona), a machine (`sb_<id>` = a sandbox), a one-off session; or all. */
    suspend fun setDelivery(bookId: String, on: Boolean, persona: String? = null, machine: String? = null, agent: String? = null, all: Boolean = false) {
        send(
            "POST",
            url("api/books", bookId, "delivery"),
            json {
                put("on", on)
                if (persona != null) put("persona", persona)
                if (machine != null) put("machine", machine)
                if (agent != null) put("agent", agent)
                if (all) put("all", true)
            },
        )
    }

    /** "Adicionar agent" on a computer (agents.personas): on in [book] when given; returns its id. */
    suspend fun createPersona(machine: String, kind: String, name: String?, book: String?): String? =
        decode<PersonaResult>(
            send(
                "POST",
                url("api/personas"),
                json {
                    put("machine", machine)
                    put("kind", kind)
                    if (!name.isNullOrBlank()) put("name", name)
                    if (book != null) put("book", book)
                },
            ),
        ).id

    /**
     * agents.add-wizard: an agent of yours on [machine] (a [kind] it has), on in [bookId]
     * (`POST /api/books/:id/room-agents`, decocms/chat#717). A blank name lets the server pick
     * (kind, kind-2, …). 409 = you already have that name, 400 = a bad name or kind.
     */
    suspend fun addRoomAgent(bookId: String, machine: String, kind: String, name: String?): RoomAgentAdded =
        decode(
            send(
                "POST",
                url("api/books", bookId, "room-agents"),
                json {
                    put("machine", machine)
                    put("kind", kind)
                    if (!name.isNullOrBlank()) put("name", name)
                },
            ),
        )

    /** Renames one of your agents ([RoomAgentRow.id]); its @ changes in every room. */
    suspend fun renameRoomAgent(bookId: String, id: String, name: String) {
        send("PATCH", url("api/books", bookId, "room-agents", id), json { put("name", name) })
    }

    /** Removes one of your agents; its runner closes it. */
    suspend fun removeRoomAgent(bookId: String, id: String) {
        send("DELETE", url("api/books", bookId, "room-agents", id), json {})
    }

    suspend fun renamePersona(id: String, name: String) {
        send("PATCH", url("api/personas", id), json { put("name", name) })
    }

    suspend fun deletePersona(id: String) {
        send("DELETE", url("api/personas", id), json {})
    }

    // Agents na nuvem (sandboxes.*)

    suspend fun sandboxes(bookId: String): SandboxList = decode(get(url("api/books", bookId, "sandboxes")))

    /** A freestyle.sh machine for the room, or a deco Studio agent ([studioOrg] + [studioProject]; no project = the org's). */
    suspend fun createSandbox(bookId: String, name: String? = null, studioOrg: String? = null, studioProject: String? = null) {
        send(
            "POST",
            url("api/books", bookId, "sandboxes"),
            json {
                if (!name.isNullOrBlank()) put("name", name)
                if (studioOrg != null) {
                    put("studio", buildJsonObject { put("org", studioOrg); if (studioProject != null) put("project", studioProject) })
                }
            },
        )
    }

    /** [action]: pause or start. */
    suspend fun sandboxPower(id: String, action: String) {
        require(action == "pause" || action == "start") { "pause or start" }
        send("POST", url("api/sandboxes", id, action), json {})
    }

    /** "Rodar setup": runs the machine's setup again; the log comes back. */
    suspend fun sandboxSetup(id: String): SandboxSetup = decode(send("POST", url("api/sandboxes", id, "setup"), json {}))

    suspend fun deleteSandbox(id: String) {
        send("DELETE", url("api/sandboxes", id), json {})
    }

    /** A one-time credential for the machine's pty socket (sandboxes.terminal). */
    suspend fun sandboxTerminal(id: String): SandboxTerminal = decode(send("POST", url("api/sandboxes", id, "terminal"), json {}))

    /** The projects of a deco Studio organization (sandboxes.studio-agent). */
    suspend fun studioProjects(org: String): List<StudioProject> =
        decode<StudioProjectsResult>(get(url("api/studio/orgs", org, "projects"))).projects

    // Room files (chat.attachments, composer.attachments)

    /** Uploads a file to the room (raw body, `x-filename`); its id rides on the next `msg`. */
    suspend fun upload(bookId: String, bytes: ByteArray, name: String, type: String): Attachment {
        val request = Request.Builder().url(url("api/books", bookId, "files"))
            .header("x-filename", java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20"))
            .post(bytes.toRequestBody(type.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()))
            .build()
        return decode(call(request))
    }

    /** A room file's bytes (images, the viewer, a card's JSON). */
    suspend fun file(bookId: String, fileId: String): ByteArray = get(url("api/books", bookId, "files", fileId))

    // Room files that are more than files

    /**
     * Saves a reminder, the file `reminders/<name>.md` (same name = replace it;
     * reminders.edit). The server reads its schedule from the text: returns its
     * complaint ("say when it runs"), or null when it parsed. iOS: `uploadReminder`.
     */
    suspend fun uploadReminder(bookId: String, name: String, text: String): String? {
        val request = Request.Builder()
            .url(url("api/books", bookId, "files"))
            .post(text.toRequestBody(MARKDOWN))
            .header("x-filename", java.net.URLEncoder.encode("reminders/$name.md", "UTF-8").replace("+", "%20"))
            .build()
        val reminder = decode<UploadResult>(call(request)).reminder
        return if (reminder != null && !reminder.ok) reminder.error ?: "lembrete inválido" else null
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

    // A room's MCP connections and their apps (apps.*). iOS: ChatAPI "Apps and MCP connections".

    suspend fun connections(bookId: String): List<Connection> =
        decode<ConnectionsResult>(get(url("api/books", bookId, "connections"))).connections

    /** Connects an MCP server by URL; [scope] "me" or "room". The new connection, and whether it needs its own sign-in first. */
    suspend fun connect(bookId: String, serverUrl: String, scope: String, title: String?): Pair<Connection?, Boolean> {
        val result = decode<CreateConnectionResult>(
            send("POST", url("api/books", bookId, "connections"), json {
                put("url", serverUrl)
                put("scope", scope)
                if (!title.isNullOrBlank()) put("title", title.trim())
            }),
        )
        return result.connection?.connection() to (result.connection?.needsSignIn == true)
    }

    suspend fun removeConnection(bookId: String, id: String) {
        send("DELETE", url("api/books", bookId, "connections", id), json {})
    }

    /** Signs only you out of that server (apps.signin "Sair"). */
    suspend fun signOutConnection(bookId: String, id: String) {
        send("POST", url("api/books", bookId, "connections", id, "signout"), json {})
    }

    /** An app's UI: its HTML (the server already put its CSP in it). */
    suspend fun appUI(bookId: String, connection: String, tool: String): String =
        decode<ConnectionUiResult>(
            get(url("api/books", bookId, "connections", connection, "ui").newBuilder().addQueryParameter("tool", tool).build()),
        ).html

    /** A connection's tool; the answer is the MCP CallToolResult, as JSON. */
    suspend fun callTool(bookId: String, connection: String, name: String, arguments: JsonElement): JsonElement {
        val bytes = send("POST", url("api/books", bookId, "connections", connection, "call"), json {
            put("name", name)
            put("arguments", arguments)
        })
        return ChatJson.parseToJsonElement(bytes.decodeToString().ifBlank { "{}" }).jsonObject["result"] ?: JsonObject(emptyMap())
    }

    /** What an app tells the room's agents about itself (ui/update-model-context), at most 4000 chars. */
    suspend fun setAppContext(bookId: String, connection: String, tool: String, text: String) {
        send("POST", url("api/books", bookId, "connections", connection, "context"), json {
            put("tool", tool)
            put("text", text.take(4000))
        })
    }

    /**
     * apps.signin, step 1: where the connection's server wants you to sign in.
     * `/signin` is a browser redirect that needs to know who you are, so it is
     * asked here with the Bearer and its `Location` opened in a web view.
     */
    suspend fun connectionSignin(bookId: String, id: String): String =
        redirect(url("api/books", bookId, "connections", id, "signin"))
            ?: throw ApiException(0, "sem redirecionamento")

    /**
     * apps.signin, step 2: the server's OAuth comes back to `/api/mcp-oauth/callback`
     * on our origin; finishing it with the Bearer stores your grant. True when
     * the server took it (it redirects back to the room); false on its error page.
     */
    suspend fun finishConnectionSignin(callback: String): Boolean {
        val target = callback.toHttpUrlOrNull()?.takeIf { it.host == origin.host && it.encodedPath == "/api/mcp-oauth/callback" }
            ?: return false
        return redirect(target) != null
    }

    /**
     * navigation.guide: your "deco.chat docs" room. `GET /guide` makes it the first
     * time, brings it up to this deploy's guide and redirects to `/b/<id>`; the
     * redirect is read, not followed. iOS: `ChatAPI.guideRoom`.
     */
    suspend fun guideRoom(): String {
        val location = redirect(url("guide"))?.toHttpUrlOrNull()
        val segments = location?.pathSegments.orEmpty()
        if (location == null || location.host != origin.host || segments.size != 2 || segments[0] != "b" || segments[1].isBlank()) {
            // `/login?next=/guide`: the server didn't take the Bearer.
            throw ApiException(if (location?.encodedPath == "/login") 401 else 502, "sem sala do guia")
        }
        return segments[1]
    }

    private suspend fun redirect(url: HttpUrl): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().header("accept", "text/html").build()
        http.newBuilder().followRedirects(false).followSslRedirects(false).build().newCall(request).execute().use { response ->
            if (response.code in 300..399) response.header("location")?.let { url.resolve(it)?.toString() } else null
        }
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

    private fun errorOf(bytes: ByteArray): String? = runCatching {
        ChatJson.parseToJsonElement(bytes.decodeToString()).jsonObject["error"]?.jsonPrimitive?.content
    }.getOrNull()

    /** The response's headers, without holding a thread; cancelling the coroutine cancels the call. */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }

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
    @Serializable private data class PostResult(val ok: Boolean = true, val error: String? = null, val id: Long? = null)
    @Serializable private data class SttResult(val text: String = "")
    @Serializable private data class IconResult(val icon: Double? = null)
    @Serializable private data class GrantsResult(val agents: List<Grant> = emptyList())
    @Serializable private data class RoomAgentsResult(val agents: List<RoomAgent> = emptyList())
    @Serializable private data class ConnectResult(val id: String? = null)
    @Serializable private data class ConnectedResult(val connected: Boolean = false)
    @Serializable private data class ClaudeResult(@kotlinx.serialization.SerialName("claude_on") val claudeOn: Boolean = false)
    @Serializable private data class PersonaResult(val id: String? = null)
    @Serializable private data class StudioProjectsResult(val projects: List<StudioProject> = emptyList())
    @Serializable private data class UploadResult(val reminder: ReminderResult? = null) {
        @Serializable data class ReminderResult(val ok: Boolean = true, val error: String? = null)
    }
    @Serializable private data class ConnectionsResult(val connections: List<Connection> = emptyList())
    @Serializable private data class ConnectionUiResult(val html: String = "")
    @Serializable private data class CreateConnectionResult(val connection: NewConnection? = null)

    /** A new connection: [Connection] plus `needs_sign_in`. */
    @Serializable
    private data class NewConnection(
        val id: String,
        val title: String = "",
        val host: String = "",
        val scope: String = "me",
        val mine: Boolean = false,
        @SerialName("signed_in") val signedIn: Boolean = false,
        val apps: List<Connection.App> = emptyList(),
        val tools: List<Connection.Tool> = emptyList(),
        @SerialName("needs_sign_in") val needsSignIn: Boolean = false,
    ) {
        fun connection() = Connection(id, title, host, scope, mine, signedIn, apps, tools)
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val JPEG = "image/jpeg".toMediaType()
        val PNG = "image/png".toMediaType()
        val MARKDOWN = "text/markdown".toMediaType()
        /** The server cuts Whisper's initial prompt at 600 characters. */
        const val STT_PROMPT_MAX = 600
    }
}

class ApiException(val status: Int, message: String) : IOException(message)

/** What this app's push handling supports, told to the server on subscribe (ChatApi.pushSubscribe). */
val PUSH_CAPS = listOf("conversation", "silent")

/** `POST /api/books/:id/room-agents`'s answer: the agent's id and the name it got. */
@Serializable
data class RoomAgentAdded(val id: String? = null, val name: String? = null)

/** An MCP connection in a room, as you see it (`GET /api/books/:id/connections`, shared/schemas.ts Connection). */
@Serializable
data class Connection(
    val id: String,
    val title: String = "",
    val host: String = "",
    /** "room" (everyone sees it, each signs in) or "me" (you and your agents). */
    val scope: String = "me",
    val mine: Boolean = false,
    @SerialName("signed_in") val signedIn: Boolean = false,
    val apps: List<App> = emptyList(),
    val tools: List<Tool> = emptyList(),
) {
    /** A tool with a screen. */
    @Serializable
    data class App(val tool: String, val title: String? = null, val description: String? = null)

    @Serializable
    data class Tool(val name: String, val description: String? = null)
}

/** Parameters for a socket command, built like a JSON object. */
fun params(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject(build)

internal fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
