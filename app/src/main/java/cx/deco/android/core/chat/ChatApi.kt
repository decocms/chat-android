package cx.deco.android.core.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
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

    suspend fun setHandle(handle: String): String =
        decode<HandleResult>(send("POST", url("api/me/handle"), json { put("handle", handle) })).handle

    /** account.auto-approve: POST /api/me/auto-approve {on}; the saved value. */
    suspend fun setAutoApprove(on: Boolean): Boolean =
        decode<OnResult>(send("POST", url("api/me/auto-approve"), json { put("on", on) })).on

    /** account.settings: POST /api/me/notification-level {level} ("mentions", "activity", "verbose"); the saved level. */
    suspend fun setNotificationLevel(level: String): String =
        decode<LevelResult>(send("POST", url("api/me/notification-level"), json { put("level", level) })).level

    @Serializable private data class OnResult(val on: Boolean)

    @Serializable private data class LevelResult(val level: String)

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

    /**
     * rich-text.app-links: where a link to this app goes, for its chip (GET /api/books/:id/link, web
     * rich-text/linkResolver.ts). `private` for a room you're not in, or one that doesn't exist; null = an answer
     * this client can't draw.
     */
    suspend fun link(link: AppLinkTarget): LinkResolution? {
        val url = url("api/books", link.room, "link").newBuilder().apply {
            link.thread?.let { addQueryParameter("t", it) }
            link.message?.let { addQueryParameter("m", it.toString()) }
        }.build()
        return LinkResolution.decode(get(url).decodeToString())
    }

    suspend fun requestAccess(roomId: String) {
        send("POST", url("api/books", roomId, "request"), json {})
    }

    suspend fun answerInvite(roomId: String, yes: Boolean) {
        send("POST", url("api/books", roomId, "invite"), json { put("yes", yes) })
    }

    // Home, inbox, rooms

    suspend fun inbox(): Inbox = decode(get(url("api/inbox")))

    /**
     * A page of the threads that are for you (`/api/inbox/threads?limit=&cursor=&room=`): open threads only, newest
     * first; [room] keeps one room's (the room's Pra você, web application/inbox.ts).
     */
    suspend fun inboxThreads(limit: Int, cursor: String? = null, room: String? = null): InboxThreadsPage =
        decode(get(url("api/inbox/threads").newBuilder().addQueryParameter("limit", limit.toString())
            .apply { if (cursor != null) addQueryParameter("cursor", cursor) }
            .apply { if (room != null) addQueryParameter("room", room) }.build()))

    // Opening runs the server's daily review. Never prefetch or cache this room id.
    suspend fun smartInbox(): String {
        val id = decode<SmartInboxResult>(send("POST", url("api/smart-inbox"), json {})).id
        if (!isSmartInboxId(id)) throw ApiException(502, "HTTP 502")
        return id
    }

    /** `ref`: m<msg>, t<task>, a / b<msg>, e<epic>, r<msg>, d<msg> (a mention). */
    suspend fun resolveWait(bookId: String, ref: String) {
        send("POST", url("api/waits/resolve"), json { put("book_id", bookId); put("ref", ref) })
    }

    /** Many waits at once (`POST /api/waits/resolve-many`, at most 200): `Triple(book, ref, thread)`, thread null = main. */
    suspend fun resolveWaits(items: List<Triple<String, String, String?>>) {
        send("POST", url("api/waits/resolve-many"), json {
            putJsonArray("items") {
                items.forEach { (book, ref, thread) ->
                    add(buildJsonObject {
                        put("book_id", book)
                        put("ref", ref)
                        if (thread != null) put("thread", thread)
                    })
                }
            }
        })
    }

    /** "Marcar como feita" of a thread (`POST /api/books/:id/threads/:epic/done`). */
    suspend fun threadDone(bookId: String, epic: String) {
        send("POST", url("api/books", bookId, "threads", epic, "done"), json {})
    }

    /**
     * "Marcar como lida" ([read] true) / "Marcar como não lida" (false) on one conversation, for you only
     * (`POST /api/books/:id/threads/:thread/read`; [MAIN_THREAD] = the room's own). Unread stays until you open it (a
     * `u<thread>` wait: its red number and bold). 404 `{"error":"no thread"}` for a thread the room does not have.
     */
    suspend fun setThreadRead(bookId: String, thread: String, read: Boolean) {
        send("POST", url("api/books", bookId, "threads", thread, "read"), json { put("read", read) })
    }

    /** "Adiar" in chat's summary of the smart Inbox: the row is hidden until [untilMs] (`POST /api/smart-inbox/snooze`). */
    suspend fun snoozeBrief(bookId: String, thread: String, untilMs: Long, undo: Boolean = false) {
        send("POST", url("api/smart-inbox/snooze"), json {
            put("book_id", bookId)
            put("thread", thread)
            put("until", untilMs)
            // The 5 s "Desfazer" of a snooze (until = now), counted apart (decocms/chat#1763).
            if (undo) put("undo", true)
        })
    }

    /**
     * "Não fechar" on a "parece concluída" row of the summary (decocms/chat #1379): the thread is not offered as done
     * again until it has a newer line. 403 when [bookId] is not in your Inbox.
     */
    suspend fun keepBrief(bookId: String, thread: String, undo: Boolean = false) {
        send("POST", url("api/smart-inbox/keep"), json {
            put("book_id", bookId)
            put("thread", thread)
            // The 5 s "Desfazer" (decocms/chat#1763): the thread can be offered as done again.
            if (undo) put("undo", true)
        })
    }

    /**
     * The continuous triage (decocms/chat#1763, `Book.briefRefresh`): your smart Inbox's summary of the day built again
     * now. The card changes in place, through the room (a `msg.edit`); the answer only says how
     * (posted | updated | same | skip).
     */
    suspend fun refreshBrief(): String = decode<BriefRefreshResult>(send("POST", url("api/smart-inbox/brief"), json {})).brief

    /**
     * The triage's look at its rows (`POST /api/smart-inbox/triage`, decocms/chat #1643): the **Agora:** summary, PRs
     * and files of each `(book, thread)`, at most [TriagePeek.MAX]; rooms you are not in are left out.
     */
    suspend fun triagePeek(items: List<Pair<String, String>>): List<TriagePeek> =
        decode<TriagePeekResult>(send("POST", url("api/smart-inbox/triage"), json {
            putJsonArray("items") {
                items.take(TriagePeek.MAX).forEach { (book, thread) ->
                    add(buildJsonObject { put("book_id", book); put("thread", thread) })
                }
            }
        })).items

    /** The thread of the triage's row on screen (`POST /api/smart-inbox/triage/thread`, decocms/chat #1648). 403: not in the room. */
    suspend fun triageThread(bookId: String, thread: String): TriageThread =
        decode(send("POST", url("api/smart-inbox/triage/thread"), json { put("book_id", bookId); put("thread", thread) }))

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
    /** navigation.favorites: the star on a room (yours only), `POST /api/books/:id/favorite`. */
    suspend fun setFavorite(bookId: String, favorite: Boolean) {
        send("POST", url("api/books", bookId, "favorite"), json { put("favorite", favorite) })
    }

    /** navigation.rail-active: "Ligar agent" from "Outras salas (N)" (web homeApi `agentOn`), the room header's switch: `POST /api/books/:id/claude`. */
    suspend fun agentOn(bookId: String) {
        send("POST", url("api/books", bookId, "claude"), json { put("on", true) })
    }

    suspend fun markRead(bookId: String, thread: String? = null, upTo: Long? = null) {
        send("POST", url("api/books", bookId, "read"), json {
            if (thread != null) put("thread", thread)
            if (thread != null && upTo != null) put("upTo", upTo)
        })
    }

    /**
     * `room.here` over `POST /api/rpc` (decocms/chat docs/content-rpc.md): [visible] false = the app shows no room
     * (decocms/chat#1502): you stay online for 75 s, and the room reads nothing for you. [here] false = you left.
     * The answer (`online`) is not needed. [HiddenHere] sends it while the room's socket is closed.
     */
    suspend fun roomHere(bookId: String, thread: String, here: Boolean, visible: Boolean) {
        send("POST", url("api/rpc"), json {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "room.here")
            put("params", buildJsonObject {
                put("room", bookId)
                put("thread", thread)
                put("here", here)
                put("visible", visible)
            })
        })
    }

    /** "Arquivar" (POST /api/books/:id/archive). [scope] "room": for everyone (web shared/roomArchive.ts); null: only
     *  for you (a DM, a group, an old archive). archived false restores. */
    suspend fun setArchived(bookId: String, archived: Boolean, scope: String? = null) {
        send("POST", url("api/books", bookId, "archive"), json {
            put("archived", archived)
            if (scope != null) put("scope", scope)
        })
    }

    suspend fun leave(bookId: String) {
        send("POST", url("api/books", bookId, "leave"), json {})
    }

    /**
     * "Apagar sala" (decocms/chat#1147): the owner deletes the room for everyone (`DELETE /api/books/:id`). Refused:
     * 403 not the owner, 400 a DM or a group, 404 unknown or already deleted (with an `error`); a server without the
     * route answers a bare 404 or 405 ([ApiException.error] null).
     */
    suspend fun deleteRoom(bookId: String) {
        send("DELETE", url("api/books", bookId), json {})
    }

    /** GET /api/archived: yours only (`books`), your company's for everyone (`org`), and the rest you're in (`rooms`). */
    suspend fun archived(): ArchivedList = decode(get(url("api/archived")))

    suspend fun companyRooms(): CompanyRooms =
        decode<CompanyRooms>(get(url("api/org/rooms"))).also { r -> _companyIcons.update { RoomIcons.merged(it, r.rooms) } }

    private val _companyIcons = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Double>>(emptyMap())

    /** The company rooms' icons by id, from the last `/api/org/rooms`: a room outside your list draws its icon ([RoomIcons]). */
    val companyIcons: kotlinx.coroutines.flow.StateFlow<Map<String, Double>> = _companyIcons

    /** A company room lets you in at once; otherwise this is an access request. */
    suspend fun join(bookId: String): Boolean =
        decode<JoinResult>(send("POST", url("api/books", bookId, "request"), json {})).member == true

    /** A post over HTTP (inbox replies, forwards with [files]), as the web's. */
    suspend fun post(
        bookId: String,
        text: String,
        thread: String,
        clientId: String = UUID.randomUUID().toString(),
        files: List<String> = emptyList(),
        /** Where it was written ([SentVia]): [SentVia.ANDROID_AUTO] for a voice reply from Android Auto. */
        sentVia: String = SentVia.ANDROID,
    ) {
        val result = decode<PostResult>(
            send("POST", url("api/books", bookId, "post"), json {
                put("text", text)
                put("thread", thread)
                put("client_id", clientId)
                if (files.isNotEmpty()) putJsonArray("files") { files.forEach { add(JsonPrimitive(it)) } }
                put("sent_via", sentVia)
            }),
        )
        if (!result.ok) throw ApiException(400, result.error ?: "recusado")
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
     * message id): a room's recent messages without opening its socket.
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

    /** "Tirar ícone": a JSON body takes the room's icon off (the same route, web home/api.ts `icon(id, null)`). */
    suspend fun removeIcon(bookId: String) {
        send("POST", url("api/books", bookId, "icon"), "{}".toRequestBody(JSON))
    }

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
    suspend fun roomAgents(bookId: String): List<RoomAgent> = decode<RoomAgentsResult>(agentReads.read(bookId)).agents

    /**
     * rich-text.tweet-cards: a post on X (GET /api/tweets/:id). null when X has no visible post; throws on a rate limit
     * or a network failure (web tweets.ts fromServer), so the loader asks again next time.
     */
    suspend fun tweet(id: String): TweetResult? = try {
        decode<TweetResult>(get(url("api/tweets", id)))
    } catch (e: ApiException) {
        if (e.status == 429) throw e else null
    } catch (e: kotlinx.serialization.SerializationException) {
        null
    }

    /** One request per post for the whole app (web loadTweet). */
    val tweets = Tweets.Loader { tweet(it) }

    /** The room's channel bots (profile.bot-card: who created each one and when). */
    suspend fun roomBots(bookId: String): List<RoomBot> = decode<RoomBotsResult>(get(url("api/books", bookId, "bots"))).bots

    /** "Adicionar bot" (web hooks/botsApi.ts install): its token and signing secret come only in this answer. */
    suspend fun installBot(bookId: String, name: String, url: String): RoomBot =
        decode(send("POST", url("api/books", bookId, "bots"), json { put("name", name); put("url", url) }))

    /** "Remover bot": out of this room (deleted with its token when it was its last room). */
    suspend fun removeBot(bookId: String, botId: String) {
        send("DELETE", url("api/books", bookId, "bots", botId), json {})
    }

    /** The room's roster (every agent and channel bot, with its @handle), from the same read as [roomAgents]. */
    suspend fun roomRoster(bookId: String): List<RosterAgent> = decode<RoomAgentsResult>(agentReads.read(bookId)).roster

    /** A DM with someone: its room id when it opens at once, null when it became a message request. */
    suspend fun connect(email: String, text: String? = null): String? =
        decode<ConnectResult>(send("POST", url("api/friends"), json { put("email", email); if (text != null) put("text", text) })).id

    /**
     * dms.group: a private group conversation with these people (2 to [GROUP_MAX], you not counted; POST /api/groups,
     * web NewMessage `ongroup`): its room's id.
     */
    suspend fun openGroup(emails: List<String>): String =
        decode<GroupResult>(send("POST", url("api/groups"), json { putJsonArray("emails") { emails.forEach { add(JsonPrimitive(it)) } } })).id

    @Serializable private data class GroupResult(val id: String, val invited: List<String> = emptyList())

    // Broadcasts ("Novo comunicado", decocms/chat web/features/broadcasts/api.ts). iOS: ChatAPI "MARK: Broadcasts".

    /** Your own company's domains (the domain chips); empty on a free provider. Also the screen's open event. */
    /** Also the screen's open event on the server; [from] says which entry opened it ("room": a room's menu). */
    suspend fun broadcastDomains(from: String? = null): List<String> = decode<BroadcastDomainsResult>(
        get(url("api/broadcasts/domains").newBuilder().apply { from?.let { addQueryParameter("from", it) } }.build()),
    ).domains

    /** People you can DM whose name, handle or email has [query], past the 200 people of /api/me. */
    suspend fun broadcastPeople(query: String): List<Me.Person> =
        decode<BroadcastPeopleResult>(get(url("api/broadcasts/people").newBuilder().addQueryParameter("q", query).build())).people

    /** POST /api/broadcasts/preview: the audience as the server resolves it. */
    suspend fun broadcastPreview(audience: BroadcastAudience): BroadcastPreview =
        decode(send("POST", url("api/broadcasts/preview"), json { put("audience", audience.wire()) }))

    /** POST /api/broadcasts. [clientId] is the draft's: a retry with it gets the first broadcast. */
    suspend fun sendBroadcast(clientId: String, title: String, body: String, mode: String, due: String?, audience: BroadcastAudience): BroadcastCreated =
        decode(send("POST", url("api/broadcasts"), json {
            put("client_id", clientId); put("title", title); put("body", body); put("mode", mode)
            put("due", due); put("audience", audience.wire())
        }))

    /** GET /api/broadcasts/:id: its thread in your smart Inbox, or null while it has none. */
    suspend fun broadcastTracker(id: String): BroadcastTracker? =
        decode<BroadcastResult>(get(url("api/broadcasts", id))).broadcast.tracker

    /** One broadcast and its people ("Ver todos"); [panel]: it just opened (its event on the server). */
    suspend fun broadcastDetail(id: String, panel: Boolean = false): BroadcastDetail =
        decode(get(url("api/broadcasts", id).newBuilder().apply { if (panel) addQueryParameter("from", "panel") }.build()))

    /** "Lembrar pendentes", once in 24 h: too soon (429) says when it works again. */
    suspend fun broadcastNudge(id: String): BroadcastNudge = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url("api/broadcasts", id, "nudge")).post(json {}).header("accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            val body = runCatching { ChatJson.parseToJsonElement(text).jsonObject }.getOrNull()
            val next = body?.get("next_at")?.jsonPrimitive?.doubleOrNull?.toLong()
            when {
                response.code == 429 -> BroadcastNudge.TooSoon(next)
                !response.isSuccessful -> {
                    val message = body?.get("error")?.jsonPrimitive?.contentOrNull
                    throw ApiException(response.code, message ?: "HTTP ${response.code}", message)
                }
                else -> BroadcastNudge.Sent(body?.get("nudged")?.jsonPrimitive?.intOrNull ?: 0, next)
            }
        }
    }

    /** "Encerrar": nobody else gets it or a reminder; the pending people lose the wait. */
    suspend fun broadcastClose(id: String) {
        send("POST", url("api/broadcasts", id, "close"), json {})
    }

    /** "Dispensar" one person (out of the count); [undo] brings them back. */
    suspend fun broadcastDismiss(id: String, email: String, undo: Boolean) {
        send("POST", url("api/broadcasts", id, "dismiss"), json { put("email", email); if (undo) put("undo", true) })
    }

    /** In-room search (room-shell.room-search): words and/or a person, paged by [before]. */
    suspend fun roomSearch(bookId: String, query: String, from: String? = null, before: Long? = null): RoomSearchResult {
        val u = url("api/books", bookId, "search").newBuilder().addQueryParameter("q", query)
        if (from != null) u.addQueryParameter("from", from)
        if (before != null) u.addQueryParameter("before", before.toString())
        return decode(get(u.build()))
    }

    // A room's agents (agents.*): the ✻ pane. iOS: ChatAPI "MARK: Agents".

    /**
     * Every `GET /api/books/:id/agents` goes through here: one read per room shared and kept a few seconds, dropped by
     * the /ws-me `agents` notice and by your own agent actions below ([changedAgents]).
     */
    val agentReads = RoomAgentsReads(fetch = { bookId -> get(url("api/books", bookId, "agents")) })

    /** Your own change to agents: [bookId]'s copy (or, "*", every room's) is read again next time (web room.ts `agentCall`). */
    private suspend fun <T> changedAgents(bookId: String, block: suspend () -> T): T =
        try { block() } finally { agentReads.invalidate(bookId) }

    /** The whole `GET /api/books/:id/agents`: your switch, everyone's agents, your machines and agents. */
    suspend fun agentsRoom(bookId: String): AgentsRoom = decode(agentReads.read(bookId))

    /** "Seus agents" of the Inbox: the same answer, read for your agents' switches and plan usage ([InboxAgents]). */
    suspend fun inboxAgents(bookId: String): InboxAgents = decode(agentReads.read(bookId))

    /** "Ligar / Desligar agent" (agents.toggle): your seats here; returns the new state. */
    suspend fun setClaude(bookId: String, on: Boolean): Boolean =
        changedAgents(bookId) { decode<ClaudeResult>(send("POST", url("api/books", bookId, "claude"), json { put("on", on) })).claudeOn }

    /** One switch of yours here: an agent (persona), a machine (`sb_<id>` = a sandbox), a one-off session; or all. */
    suspend fun setDelivery(bookId: String, on: Boolean, persona: String? = null, machine: String? = null, agent: String? = null, all: Boolean = false): Unit = changedAgents(bookId) {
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
    suspend fun createPersona(machine: String, kind: String, name: String?, book: String?): String? = changedAgents(book ?: "*") {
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
    }

    /**
     * agents.add-wizard: an agent of yours on [machine] (a [kind] it has), on in [bookId]
     * (`POST /api/books/:id/room-agents`, decocms/chat#717). A blank name lets the server pick
     * (kind, kind-2, …). 409 = you already have that name, 400 = a bad name or kind.
     */
    suspend fun addRoomAgent(bookId: String, machine: String, kind: String, name: String?): RoomAgentAdded = changedAgents(bookId) {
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
    }

    /** Renames one of your agents ([RoomAgentRow.id]); its @ changes in every room. */
    suspend fun renameRoomAgent(bookId: String, id: String, name: String): Unit = changedAgents(bookId) {
        send("PATCH", url("api/books", bookId, "room-agents", id), json { put("name", name) })
    }

    /** Removes one of your agents; its runner closes it. */
    suspend fun removeRoomAgent(bookId: String, id: String): Unit = changedAgents(bookId) {
        send("DELETE", url("api/books", bookId, "room-agents", id), json {})
    }

    suspend fun renamePersona(id: String, name: String): Unit = changedAgents("*") {
        send("PATCH", url("api/personas", id), json { put("name", name) })
    }

    suspend fun deletePersona(id: String): Unit = changedAgents("*") {
        send("DELETE", url("api/personas", id), json {})
    }

    // Agents na nuvem (sandboxes.*)

    suspend fun sandboxes(bookId: String): SandboxList = decode(get(url("api/books", bookId, "sandboxes")))

    /** A freestyle.sh machine for the room, or a deco Studio agent ([studioOrg] + [studioProject]; no project = the org's). */
    suspend fun createSandbox(bookId: String, name: String? = null, studioOrg: String? = null, studioProject: String? = null): Unit = changedAgents(bookId) {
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
        changedAgents("*") { send("POST", url("api/sandboxes", id, action), json {}) }
    }

    /** "Rodar setup": runs the machine's setup again; the log comes back. */
    suspend fun sandboxSetup(id: String): SandboxSetup = decode(send("POST", url("api/sandboxes", id, "setup"), json {}))

    suspend fun deleteSandbox(id: String) = changedAgents("*") {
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

    /** The response, not the potentially partial file list, decides the type and byte limit. */
    suspend fun roomAudio(bookId: String, fileId: String): Pair<String, ByteArray> = withContext(Dispatchers.IO) {
        require(fileId.matches(Regex("[a-f0-9]{16}")))
        val request = Request.Builder().url(url("api/books", bookId, "files", fileId)).build()
        val client = http.newBuilder().followRedirects(false).followSslRedirects(false)
            .callTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("audio unavailable")
            val mime = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            if (mime !in setOf("audio/mp4", "audio/x-m4a", "audio/m4a", "audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/wave", "audio/aac", "audio/x-aac", "audio/ogg", "audio/webm", "audio/flac", "audio/x-flac")) throw IOException("not an audio file")
            val limit = 25L * 1024 * 1024
            val source = response.body.source()
            if (response.body.contentLength() > limit || source.request(limit + 1)) throw IOException("file over 25 MB")
            mime to source.readByteArray()
        }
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

    // What's new

    /** The newest app release and its notes (home.update-notes: "O que há de novo", opened by Novidades). */
    suspend fun appRelease(): AppRelease = decode(get(url("api/tray/latest")))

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

    suspend fun roomAppShare(bookId: String, fileId: String): RoomAppShare? =
        decode<RoomAppShareState>(get(url("api/share").newBuilder()
            .addQueryParameter("book", bookId).addQueryParameter("fid", fileId).build())).link

    suspend fun publishRoomApp(bookId: String, fileId: String): RoomAppShare =
        decode(send("POST", url("api/share"), json { put("book", bookId); put("fid", fileId) }))

    suspend fun revokeRoomAppShare(token: String) {
        call(Request.Builder().url(url("api/share", token)).delete().build())
    }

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

    /** The app's HTML and its tool's inputSchema (apps.default-args). */
    suspend fun appUIAndSchema(bookId: String, connection: String, tool: String): Pair<String, JsonElement?> =
        decode<ConnectionUiResult>(
            get(url("api/books", bookId, "connections", connection, "ui").newBuilder().addQueryParameter("tool", tool).build()),
        ).let { it.html to it.tool?.inputSchema }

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

    private suspend fun call(request: Request): ByteArray = withContext(Dispatchers.IO) {
        http.newCall(request.newBuilder().header("accept", "application/json").build()).execute().use { response ->
            val bytes = response.body.bytes()
            if (!response.isSuccessful) {
                val message = runCatching {
                    ChatJson.parseToJsonElement(bytes.decodeToString()).jsonObject["error"]?.jsonPrimitive?.content
                }.getOrNull()
                throw ApiException(response.code, message ?: "HTTP ${response.code}", message, bytes.decodeToString())
            }
            bytes
        }
    }

    @Serializable private data class RoomAppShareState(val link: RoomAppShare?)

    @Serializable private data class LoginsResult(val logins: List<Login> = emptyList())
    @Serializable private data class AvatarResult(val avatar: Double)
    @Serializable private data class HandleResult(val handle: String)
    @Serializable private data class JoinResult(val member: Boolean? = null)
    @Serializable private data class PostResult(val ok: Boolean = true, val error: String? = null)
    @Serializable private data class IconResult(val icon: Double? = null)
    @Serializable private data class GrantsResult(val agents: List<Grant> = emptyList())
    @Serializable private data class RoomBotsResult(val bots: List<RoomBot> = emptyList())
    @Serializable private data class RoomAgentsResult(val agents: List<RoomAgent> = emptyList(), val roster: List<RosterAgent> = emptyList())
    @Serializable private data class SmartInboxResult(val id: String)
    @Serializable private data class ConnectResult(val id: String? = null)
    @Serializable private data class BroadcastDomainsResult(val domains: List<String> = emptyList())
    @Serializable private data class BroadcastPeopleResult(val people: List<Me.Person> = emptyList())
    @Serializable private data class BroadcastResult(val broadcast: Summary) {
        @Serializable data class Summary(val tracker: BroadcastTracker? = null)
    }
    @Serializable private data class ConnectedResult(val connected: Boolean = false)
    @Serializable private data class ClaudeResult(@kotlinx.serialization.SerialName("claude_on") val claudeOn: Boolean = false)
    @Serializable private data class PersonaResult(val id: String? = null)
    @Serializable private data class StudioProjectsResult(val projects: List<StudioProject> = emptyList())
    @Serializable private data class UploadResult(val reminder: ReminderResult? = null) {
        @Serializable data class ReminderResult(val ok: Boolean = true, val error: String? = null)
    }
    @Serializable private data class ConnectionsResult(val connections: List<Connection> = emptyList())
    @Serializable private data class ConnectionUiResult(val html: String = "", val tool: ConnectionUiTool? = null)
    @Serializable private data class ConnectionUiTool(val inputSchema: JsonElement? = null)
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
    }
}

/** A refused call: its HTTP [status]; [error] is the body's `error` (null = the answer said nothing, e.g. a route this server lacks). */
class ApiException(val status: Int, message: String, val error: String? = null, val body: String? = null) : IOException(message)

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

private val smartInboxId = Regex("si[0-9a-f]{20}")
internal fun isSmartInboxId(id: String): Boolean = smartInboxId.matches(id)

/** Parameters for a socket command, built like a JSON object. */
fun params(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject(build)

internal fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
