package cx.deco.android.core.chat

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * What the room and person sockets push, the part this app applies
 * (shared/events.ts, shared/person.ts; notes in chat-desktop `docs/socket.md`).
 * iOS: `RoomEvent` in `App/Core/Chat/RoomSocket.swift`.
 */
sealed interface RoomEvent {
    data class State(val snapshot: RoomSnapshot) : RoomEvent
    data class NewMessage(val message: Message) : RoomEvent
    data class Edited(val id: Long, val text: String, val deleted: Boolean) : RoomEvent
    data class Reactions(val id: Long, val reactions: Map<String, List<String>>) : RoomEvent
    data class Moved(val id: Long, val thread: String) : RoomEvent
    data class Epics(val epics: List<Epic>, val roomTasks: List<Epic.Task>? = null) : RoomEvent
    /** Only the threads that changed, plus the whole order (the server's usual epics push). */
    data class EpicsPatch(val changed: List<Epic>, val order: List<String>, val roomTasks: List<Epic.Task>? = null) : RoomEvent
    data class Online(val online: List<String>) : RoomEvent
    data class Members(
        val members: List<String>,
        val names: Map<String, String>,
        val avatars: Map<String, Double>,
        val pending: List<String>,
        val invited: List<String>,
        val requests: List<AccessRequest>,
        val declined: List<String> = emptyList(),
    ) : RoomEvent
    data class Doc(val text: String, val epic: String?) : RoomEvent
    data class DocStale(val epic: String?) : RoomEvent
    /** The answer to doc.versions: [epic] "" = the room's doc. */
    data class DocVersions(val epic: String, val versions: List<DocVersion>) : RoomEvent
    /** The answer to doc.version: one old version's text. */
    data class DocVersionOpened(val version: DocVersionText) : RoomEvent
    data class Files(val files: List<Attachment>) : RoomEvent
    data class FileAdd(val file: Attachment) : RoomEvent
    data class Pins(val pins: List<Pin>) : RoomEvent
    data class Decisions(val decisions: List<Decision>) : RoomEvent
    data class Reminders(val reminders: List<Reminder>) : RoomEvent
    /** Your "Aprovar sempre" rules in this room, whole, after a change or an ask they approved (shared/events.ts). */
    data class ApproveRules(val rules: List<ApproveRule>) : RoomEvent
    data class Suggestions(val suggestions: List<Suggestion>) : RoomEvent
    /** The room's meta: a new title, or archived for everyone / restored ([archivedChanged]; [archived] null = restored). */
    data class Meta(val title: String?, val archived: RoomArchived? = null, val archivedChanged: Boolean = false) : RoomEvent
    /** The room's MCP connections changed (`conns`): the Apps pane reads its list again. */
    data object Connections : RoomEvent
    /** The room refused this socket: removed from it, or never had access. */
    data class AccessLost(val removed: Boolean) : RoomEvent
    data class PollChanged(val poll: Poll) : RoomEvent
    data class Acks(val acks: List<Ack>, val merge: Boolean) : RoomEvent
    data class Receipts(val receipts: List<Receipt>) : RoomEvent
    data class Typing(val id: Long, val mode: String?, val note: String?) : RoomEvent
    /** chat.typing-indicator: a person started ([start]) or stopped typing in a thread (typingStart / typingEnd). */
    data class Typer(val by: String, val thread: String, val start: Boolean) : RoomEvent
    data class Delta(val id: Long, val text: String) : RoomEvent
    data class Closed(val id: Long, val choices: String) : RoomEvent
    data class Card(val id: Long, val card: String) : RoomEvent
    /** A message's earlier versions, answering `msg.history` (room owner only). */
    data class History(val id: Long, val versions: List<MessageVersion>) : RoomEvent
    data class Older(val thread: String, val messages: List<Message>, val more: Boolean) : RoomEvent
    /** /ws-me: something in /api/me changed. */
    data object MeChanged : RoomEvent
    /**
     * /ws-me: something in a room you don't have open is for you (the chime). [unread]: the conversation (room's
     * [thread], null = main) became unread for you (decocms/chat src/book.ts pingUnread): its red number shows at once.
     */
    data class Alert(val book: String, val thread: String? = null, val unread: Boolean = false) : RoomEvent
    /** /ws-me: a room's agents or sandboxes changed ("*" = every room): refetch `GET /api/books/<id>/agents`. */
    data class AgentsChanged(val book: String) : RoomEvent
    /**
     * /ws-me: the server projected the threads you follow in [book] (src/book.ts `followingProjected`, a `{t:"room",
     * kind:"state", what:"threadFollowProjected"}` poke): that room's Pra você reads again (web application/inbox.ts).
     */
    data class FollowingProjected(val book: String) : RoomEvent
    /** /ws-me: which DM contacts have the app open; `all` = the full list. */
    data class Presence(val people: Map<String, Boolean>, val all: Boolean) : RoomEvent
    /** Who is in the room's call, and the call's thread, ring and recording consent (src/calls.ts). */
    data class Call(
        val call: List<CallPeer>,
        val thread: String?,
        val ring: CallRing?,
        val consent: CallConsent?,
        val transcriptOff: Boolean?,
    ) : RoomEvent
    /** /ws-me: a DM's call rings you ([from] until [until]); no [from] = that room's ring stopped. */
    data class Ring(val book: String, val from: String?, val until: Double?, val name: String?, val avatar: Double?) : RoomEvent
    /** The answer to a command sent with an id: null = ok, else the refusal. */
    /** The answer to a command sent with an id: null = ok, else the refusal and its JSON-RPC code (when it had one). */
    data class Reply(val id: String, val error: String?, val code: Int? = null) : RoomEvent
    /**
     * The threads you said "Não tenho interesse" to changed (shared/events.ts `threadFollow`): [dismissed] is the whole
     * list now; [unread] a thread a new mention brought back with news.
     */
    data class ThreadFollow(val dismissed: List<String>, val unread: String?) : RoomEvent
    /**
     * An agent opened a doc beside the chat for you (MCP open_doc; shared/events.ts `openDoc`): [epic] its thread, ""
     * the room's doc. [pane] "canvas" (MCP open_canvas, chat-ux chat.doc-canvas): the Canvas tab instead of the Doc.
     */
    data class OpenDoc(val epic: String, val pane: String? = null) : RoomEvent

    companion object {
        /** One JSON-RPC 2.0 text frame → an event, or null for what the app ignores. */
        fun parse(text: String): RoomEvent? = try {
            parse(ChatJson.parseToJsonElement(text) as? JsonObject ?: return null)
        } catch (_: Exception) {
            null
        }

        private fun parse(frame: JsonObject): RoomEvent? {
            val id = frame["id"].stringOrNull()
            val method = frame["method"].stringOrNull()
            if (id != null && method == null) {
                val error = frame["error"]?.takeIf { it !is JsonNull }
                val message = (error as? JsonObject)?.get("message").stringOrNull()
                val code = ((error as? JsonObject)?.get("code") as? JsonPrimitive)?.intOrNull
                return Reply(id, if (error == null) null else message ?: "recusado", code)
            }
            method ?: return null
            val p = frame["params"] as? JsonObject ?: JsonObject(emptyMap())
            fun str(key: String) = p[key].stringOrNull()
            fun long(key: String) = (p[key] as? JsonPrimitive)?.longOrNull
            fun bool(key: String) = (p[key] as? JsonPrimitive)?.booleanOrNull
            fun present(key: String) = p[key] != null && p[key] !is JsonNull
            return when (method) {
                "state" -> State(decode(p))
                "msg" -> NewMessage(decode(p["m"] ?: return null))
                "msgEdit" -> Edited(long("id") ?: return null, str("text").orEmpty(), present("deleted"))
                "reactions" -> Reactions(long("id") ?: return null, decodeOr(p["reactions"], emptyMap()))
                "moved" -> Moved(long("id") ?: return null, str("thread") ?: return null)
                "epics" -> Epics(decode(p["epics"] ?: return null), decodeOr<List<Epic.Task>?>(p["roomTasks"], null))
                "epicsPatch" -> EpicsPatch(decodeOr(p["changed"], emptyList()), decode(p["order"] ?: return null), decodeOr<List<Epic.Task>?>(p["roomTasks"], null))
                "docVersions" -> DocVersions(str("epic").orEmpty(), decodeOr(p["versions"], emptyList()))
                "docVersion" -> DocVersionOpened(
                    DocVersionText(
                        id = long("id") ?: return null,
                        epic = str("epic").orEmpty(),
                        text = str("text").orEmpty(),
                        by = decodeOr(p["by"], emptyList()),
                        ts = (p["ts"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                        msgId = long("msg_id"),
                    ),
                )
                "online" -> Online(decode(p["online"] ?: return null))
                "members" -> Members(
                    members = decodeOr(p["members"], emptyList()),
                    names = decodeOr(p["names"], emptyMap()),
                    avatars = decodeOr(p["avatars"], emptyMap()),
                    pending = decodeOr(p["pending"], emptyList()),
                    invited = decodeOr(p["invited"], emptyList()),
                    requests = decodeOr(p["requests"], emptyList()),
                    declined = decodeOr(p["declined"], emptyList()),
                )
                "doc" -> if (bool("stale") == true) DocStale(str("epic")) else Doc(str("text").orEmpty(), str("epic"))
                "files" -> Files(decode(p["files"] ?: return null))
                "fileAdd" -> FileAdd(decode(p["file"] ?: return null))
                "pins" -> Pins(decode(p["pins"] ?: return null))
                "decisions" -> Decisions(decode(p["decisions"] ?: return null))
                "reminders" -> Reminders(decode(p["reminders"] ?: return null))
                "approveRules" -> ApproveRules(decodeOr(p["rules"], emptyList()))
                "suggestions" -> Suggestions(decodeOr(p["suggestions"], emptyList()))
                "meta" -> Meta(str("title"), decodeOr(p["archived"], null as RoomArchived?), p.containsKey("archived"))
                "conns" -> Connections
                "threadFollow" -> ThreadFollow(decodeOr(p["dismissed"], emptyList()), str("unread"))
                "openDoc" -> OpenDoc(str("epic") ?: return null, str("pane"))
                "poll" -> PollChanged(decode(p["poll"] ?: return null))
                "acks", "ackRows" -> Acks(decode(p["acks"] ?: return null), merge = method == "ackRows")
                "receipts" -> Receipts(decode(p["receipts"] ?: return null))
                "typing" -> Typing(long("id") ?: return null, str("mode"), str("note"))
                "typingStart", "typingEnd" -> Typer(str("by") ?: return null, str("thread") ?: return null, method == "typingStart")
                "delta" -> Delta(long("id") ?: return null, str("text").orEmpty())
                "closed" -> Closed(long("id") ?: return null, str("choices") ?: return null)
                "msgCard" -> Card(long("id") ?: return null, str("card") ?: return null)
                "history" -> History(long("id") ?: return null, decodeOr(p["versions"], emptyList()))
                "older" -> Older(str("thread") ?: return null, decodeOr(p["messages"], emptyList()), bool("more") ?: false)
                "call" -> Call(
                    call = decodeOr(p["call"], emptyList()),
                    thread = str("thread"),
                    ring = decodeOr<CallRing?>(p["ring"], null),
                    consent = decodeOr<CallConsent?>(p["consent"], null),
                    transcriptOff = bool("transcriptOff"),
                )
                "ring" -> Ring(
                    book = str("book") ?: return null,
                    from = str("from"),
                    until = (p["until"] as? JsonPrimitive)?.doubleOrNull,
                    name = str("name"),
                    avatar = (p["avatar"] as? JsonPrimitive)?.doubleOrNull,
                )
                "me" -> MeChanged
                "alert" -> Alert(str("book") ?: return null, str("thread"), bool("unread") == true || (p["unread"] as? JsonPrimitive)?.intOrNull == 1)
                "agents" -> AgentsChanged(str("book") ?: "*")
                // web ws-me-dataflow/dataflow.ts + application/services.ts `roomEvent`: of the room notices, only this one.
                "room" -> if (str("kind") == "state" && str("what") == "threadFollowProjected") {
                    FollowingProjected(str("book") ?: return null)
                } else {
                    null
                }
                "presence" -> Presence(
                    people = (p["people"] as? JsonArray).orEmpty().mapNotNull { row ->
                        val o = row as? JsonObject ?: return@mapNotNull null
                        val email = o["email"].stringOrNull() ?: return@mapNotNull null
                        email to ((o["online"] as? JsonPrimitive)?.booleanOrNull ?: false)
                    }.toMap(),
                    all = present("all") && (p["all"] as? JsonPrimitive)?.booleanOrNull != false,
                )
                else -> null
            }
        }

        private inline fun <reified T> decode(element: JsonElement): T = ChatJson.decodeFromJsonElement(element)

        private inline fun <reified T> decodeOr(element: JsonElement?, fallback: T): T =
            if (element == null || element is JsonNull) fallback else runCatching { decode<T>(element) }.getOrDefault(fallback)
    }
}

