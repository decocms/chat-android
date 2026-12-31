package cx.deco.android.core.chat

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * The wire's shapes. iOS: `App/Core/Chat/ChatModels.swift`; server:
 * decocms/chat `shared/schemas.ts` (REST) and `shared/room.ts` (the socket).
 * Every field the server may leave out or send as null has a default, so a
 * new or missing field never fails a whole decode.
 */
val ChatJson = Json {
    ignoreUnknownKeys = true
    // null for a non-null field with a default → the default (SQLite sends nulls freely).
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}

/** 0/1 from SQLite, a timestamp (edited/deleted at), or a bool from a cache: true when set. */
object FlexBool : KSerializer<Boolean> {
    override val descriptor = PrimitiveSerialDescriptor("FlexBool", PrimitiveKind.BOOLEAN)
    override fun deserialize(decoder: Decoder): Boolean {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeBoolean()
        if (element is JsonNull || element !is JsonPrimitive) return false
        element.booleanOrNull?.let { return it }
        return (element.doubleOrNull ?: 0.0) > 0
    }
    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
}

/** `GET /api/me` (MeResult): who you are and your rooms. */
@Serializable
data class Me(
    val email: String,
    val name: String? = null,
    /** Your photo's version, for /api/avatar (null = none). */
    val avatar: Double? = null,
    val books: List<Book> = emptyList(),
    val invites: List<Invite> = emptyList(),
    /** Your self-DM ("Você"). */
    val dm: String? = null,
    val waits: List<Wait> = emptyList(),
    /**
     * The conversations unread for you, uncapped: `{room: {thread: n}}` (decocms/chat shared/schemas.ts MeResult
     * `counts`, the server's u rows; "notificação = não lido"). Null from an older server or a cache written before it.
     */
    val counts: Map<String, Map<String, Int>>? = null,
    /** Message requests waiting on you, and yours to others. */
    val requests: List<FriendRequest> = emptyList(),
    val sent: List<SentRequest> = emptyList(),
    val people: List<Person> = emptyList(),
    /** Your folders on the rail (navigation.folders); each room names its own ([Book.railFolder]). */
    val folders: List<Folder> = emptyList(),
    /**
     * Your notification level (decocms/chat shared/schemas.ts NotificationLevel: "mentions", "activity", "verbose");
     * null from an older server = "mentions". A thread's badge reads it ([cx.deco.android.core.ui.StateBadge]).
     */
    @SerialName("notification_level") val notificationLevel: String? = null,
    /** account.auto-approve: "Aprovar tudo"; absent (older server or cache) = on, only an explicit false is off. */
    @SerialName("auto_approve") val autoApprove: Boolean? = null,
    /** The legacy stale-thread notices: on, they stay on until a notification level is first chosen. */
    @SerialName("vibe_stale_alerts") val vibeStaleAlerts: Boolean? = null,
    /**
     * Threads this device knows are done or dismissed, "room/thread" (web state/facts.ts `done`, `dismissed`): the
     * Inbox's done threads and the ones marked done or "Não tenho interesse" here a moment ago (HomeModel). Not on the
     * wire; [counted] leaves them out.
     */
    @Transient val quiet: Set<String> = emptySet(),
) {
    /** A folder of yours on the rail: only you see it. */
    @Serializable
    data class Folder(val id: String, val name: String? = null, val tint: String? = null, val position: Double? = null)

    @Serializable
    data class Wait(
        @SerialName("book_id") val bookId: String,
        val room: String? = null,
        /** m<msg> an ask, t<task> a review, a/b<msg> your Claude waiting on you, e<epic> your open thread, r<msg> an answer. */
        val ref: String,
        val thread: String? = null,
        val topic: String? = null,
        val author: String? = null,
        @SerialName("author_name") val authorName: String? = null,
        val text: String? = null,
        val ts: Double = 0.0,
        /**
         * An `a<msg>` wait: the question's choices, as the message's JSON (`{options, multi}`). A `t<task>` wait: who
         * asks for your ok and on what, `{agent, summary, url, msg}` ([ReviewAsk.of]); none on an older row.
         */
        val about: String? = null,
        /** 1: you dismissed its thread from the Inbox (web threadInboxRows drops the thread). */
        @SerialName("thread_dismissed") val threadDismissed: Int? = null,
    ) {
        val id: String get() = "$bookId:$ref"
    }

    @Serializable
    data class Invite(
        @SerialName("book_id") val bookId: String,
        val title: String = "",
        val inviter: String = "",
        @SerialName("inviter_name") val inviterName: String? = null,
        /** The room icon's version (null = none); a pending invitee may load it (decocms/chat, deco.chat thread 13af137f). */
        val icon: Double? = null,
    )

    @Serializable
    data class FriendRequest(val email: String, val name: String? = null, val avatar: Double? = null, val msg: String? = null)

    @Serializable
    data class SentRequest(val email: String, val msg: String? = null, val declined: Boolean? = null)

    @Serializable
    data class Person(val email: String, val name: String? = null, val avatar: Double? = null)

    /**
     * What is unread for you, `{room: {thread: n}}` (web waits/model.ts `countsOf`): [counts], or for an older server
     * (or a cache) without them, 1 for each conversation with a `u` wait (shared/needsYou.ts `needsYouCounts`).
     */
    fun needsYou(): Map<String, Map<String, Int>> = counts
        ?: waits.filter { it.ref.startsWith("u") }.groupBy { it.bookId }
            .mapValues { (_, list) -> list.associate { (it.thread ?: MAIN_THREAD) to 1 } }

    /**
     * The one count (web shared/state/select.ts `counted`, decocms/chat #1509): [needsYou] as the lists show it. A done
     * or dismissed thread (a `thread_dismissed` wait, or [quiet]) is on no list, so it is in no number, not even its
     * room's; a room's main always counts. 1 per conversation. Every red number reads this: [waitCount] and
     * features/home `tabCounts`.
     */
    val counted: Map<String, Set<String>> by lazy {
        val gone = quiet + waits.filter { it.threadDismissed == 1 }.map { "${it.bookId}/${it.thread ?: MAIN_THREAD}" }
        needsYou().mapValues { (room, threads) ->
            threads.filter { (thread, n) -> n > 0 && (thread == MAIN_THREAD || "$room/$thread" !in gone) }.keys
        }.filterValues { it.isNotEmpty() }
    }

    /** inbox.wait-badges: a room's red number (web `badge(facts, {room})`): its main and its counted threads. */
    fun waitCount(bookId: String): Int = counted[bookId]?.size ?: 0

    /** A conversation's red number: 1 when it is unread for you (web threadNeedsYou), else 0. */
    fun threadCount(bookId: String, thread: String): Int =
        counts?.let { c -> if ((c[bookId]?.get(thread) ?: 0) > 0) 1 else 0 }
            ?: waits.count { it.bookId == bookId && (it.thread ?: MAIN_THREAD) == thread }
}

/** A room ("book" on the wire), as /api/me lists it. */
@Serializable
data class Book(
    val id: String,
    val title: String = "",
    @SerialName("updated_at") val updatedAt: Double = 0.0,
    @SerialName("last_human_id") val lastHumanId: Long = 0,
    @SerialName("last_agent_id") val lastAgentId: Long = 0,
    @SerialName("read_id") val readId: Long = 0,
    /** Your agents' news in your own DM (a done post, a reply to your message), decocms/chat#1517. */
    @SerialName("last_news_id") val lastNewsId: Long = 0,
    @Serializable(with = FlexBool::class) val dm: Boolean = false,
    /** A private group conversation (books.grp, "Nova mensagem" with several people): archived per person, never deleted. */
    @Serializable(with = FlexBool::class) val group: Boolean = false,
    @SerialName("busy_until") val busyUntil: Double? = null,
    /** The room icon's version (null = none): `/api/books/<id>/icon?v=<icon>`. */
    val icon: Double? = null,
    /** The list's second line: who wrote last and what (web home/model.ts lastLine). */
    @SerialName("last_by") val lastBy: String? = null,
    @SerialName("last_by_name") val lastByName: String? = null,
    @SerialName("last_text") val lastText: String? = null,
    @SerialName("last_agent") @Serializable(with = FlexBool::class) val lastAgent: Boolean = false,
    val summary: String? = null,
    /** A DM's other person (null in your self-DM). */
    @SerialName("peer_name") val peerName: String? = null,
    @SerialName("peer_avatar") val peerAvatar: Double? = null,
    /** Members' emails, comma-separated. */
    val members: String? = null,
    val tint: String? = null,
    val owner: String? = null,
    /** Your place for it on the rail (navigation.reorder); null = never placed. */
    val position: Double? = null,
    @SerialName("created_at") val createdAt: Double = 0.0,
    /** The folder of yours it is in (navigation.folders, [Me.folders]). */
    @SerialName("rail_folder") val railFolder: String? = null,
    /** A call is on: who is in it, as a JSON array of names (null = no call). */
    @SerialName("in_call") val inCall: String? = null,
    /** navigation.favorites: when you starred it (ms); null or 0 = not in your Favoritos. */
    @SerialName("favorite_at") val favoriteAt: Double? = null,
    /** When you last opened it (ms; null = never): "Nova thread"'s picker puts it first (web newThread.ts threadRooms). */
    @SerialName("opened_at") val openedAt: Double? = null,
    /**
     * navigation.rail-active (decocms/chat#1592): one of your agents is switched on here (room_agents.on_); the rail keeps
     * the room among the active ones. Absent from an older server: no.
     */
    @SerialName("agent_on") @Serializable(with = FlexBool::class) val agentOn: Boolean = false,
) {
    val isDM: Boolean get() = dm

    /** web home/model.ts isFavorite: the room is in your Favoritos. */
    val isFavorite: Boolean get() = (favoriteAt ?: 0.0) > 0
    val isChatChannel: Boolean get() = isChatChannelId(id)
    /** The legacy channel or your Inbox's row (decocms/chat #1460): chat's conversation, drawn with chat's mark. */
    val isOfficialChat: Boolean get() = isOfficialChatId(id)

    /** Who is in the room's call (navigation.room-badges' green speaker); empty = no call. */
    val callNames: List<String>
        get() = inCall?.takeIf { it.startsWith("[") }?.let { raw ->
            runCatching { ChatJson.decodeFromString<List<String?>>(raw).filterNotNull().filter { it.isNotBlank() } }.getOrNull()
        }.orEmpty()

    sealed interface Unread {
        data object None : Unread
        /** A person wrote: a count pill. */
        data class Human(val count: Long) : Unread
        /** Only agents wrote: the title's bold, no mark. */
        data object Agent : Unread

        /** The number a row (or a closed folder) shows; null: no mark at all (web waits/badge.ts: a number, bold, or nothing). */
        val badge: Long? get() = (this as? Human)?.count
    }

    /** Your own DM ("Você", web shared/state/facts.ts `ownDm`): a DM with you alone in it. */
    val isOwnDm: Boolean
        get() = dm && members.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet().size <= 1

    /**
     * The row's news (web shared/state/facts.ts `bold`, select.ts `news`). Your own DM: only your agents write there, so
     * only their news ([lastNewsId]) is new for you, not every routine line of theirs (decocms/chat#1517).
     */
    val unread: Unread
        get() = when {
            isOwnDm -> if (lastNewsId > readId) Unread.Agent else Unread.None
            // web unreadCount: what people wrote since you read (at least 1); agents' lines alone have no number.
            lastHumanId > readId -> Unread.Human(maxOf(1, lastHumanId - readId))
            lastAgentId > readId -> Unread.Agent
            else -> Unread.None
        }

    /** The DM's other person's email, from the members list. */
    fun peer(me: String): String? = members?.split(',')?.firstOrNull { it.isNotBlank() && it != me }

    val iconPath: String? get() = icon?.let { "/api/books/$id/icon?v=${it.toLong()}" }

    /**
     * The list's second line, as the web's lastLine(): "Claude: …", "chat: …",
     * "você: …" or the first name; a DM leaves the name out. [you] is the
     * localized "você".
     */
    fun preview(me: String, you: String): String? {
        val text = lastText?.let(::stripMarkdownForPreview)?.takeIf { it.isNotEmpty() } ?: return summary
        if (isOfficialChat || (isDM && !lastAgent)) return text
        val who = when {
            lastBy == "ai" -> CHAT_NAME
            lastAgent -> "Claude"
            lastBy == me -> you
            else -> (lastByName ?: lastBy ?: "").trim().split(' ').firstOrNull().orEmpty()
        }
        return if (who.isEmpty()) text else "$who: $text"
    }

    fun withRead(): Book = copy(readId = maxOf(lastHumanId, lastAgentId, lastNewsId))
}

@Serializable
data class RoomAppShare(val url: String, val token: String)

/** One message (shared/room.ts `MessageSchema`). */
@Serializable
data class Message(
    val id: Long,
    val thread: String = MAIN_THREAD,
    val author: String = "",
    /** Milliseconds. */
    val ts: Double = 0.0,
    val text: String = "",
    val kind: String? = null,
    /** The agent's exact model name ("Claude Opus 5.5"). */
    val via: String? = null,
    /** The agent's @name here ("claude-2"). */
    @SerialName("agent_name") val agentName: String? = null,
    @SerialName("reply_to") val replyTo: Long? = null,
    /** "done" = delivered, "fire", "reminder", "call", "notice", "issue"… */
    val tag: String? = null,
    /** emoji → who reacted ("<email>#agent" = that person's Claude). */
    val reactions: Map<String, List<String>> = emptyMap(),
    val files: List<File> = emptyList(),
    @Serializable(with = FlexBool::class) val edited: Boolean = false,
    @Serializable(with = FlexBool::class) val deleted: Boolean = false,
    /** Reminders, @vibe notes: a discreet line, not a message. */
    @Serializable(with = FlexBool::class) val quiet: Boolean = false,
    /** The sender's id for this send: settles a send that never got its answer. */
    @SerialName("client_id") val clientId: String? = null,
    /** An agent's question with options (JSON string), a poll id, a card (JSON string). */
    val choices: String? = null,
    val poll: String? = null,
    val card: String? = null,
    /**
     * The one person this message is for (a Claude's ask and its answer; decocms/chat
     * src/privateAsk.ts). The server keeps it to itself today and sends such a message
     * only to that person; read here so a copy that has it is still kept private ([PrivateAsks]).
     */
    @SerialName("private_to") val privateTo: String? = null,
    /** Where its author wrote it ("android", "ios", "cli"…: [SentVia]); only when they show it. Not [via]. */
    @SerialName("sent_via") val sentVia: String? = null,
    @SerialName("agent_kind") val agentKind: String? = null,
    @SerialName("agent_id") val agentId: String? = null,
    /** Who it mentions (shared/room.ts MessageRefsSchema); the agents and the people are read here. Absent on older rows. */
    val refs: Refs? = null,
) {
    @Serializable
    data class Refs(val agents: List<RefAgent> = emptyList(), val people: List<RefPerson> = emptyList())

    /** A person the message mentions, as the server resolved it (web `mentionedIn`). */
    @Serializable
    data class RefPerson(val email: String = "")

    @Serializable
    data class RefAgent(@SerialName("agent_id") val agentId: String = "")

    @Serializable
    data class File(val id: String, val name: String = "", val type: String = "", val embed: Boolean? = null, val size: Double? = null)

    val isAgent: Boolean get() = kind == "agent"
    val isBot: Boolean get() = isAgent && (agentKind == "webhook" || agentKind == "channel")
}

/** A thread ("epic" on the wire) with its tasks. */
@Serializable
data class Epic(
    val id: String,
    val title: String = "",
    val tasks: List<Task> = emptyList(),
    val owner: String? = null,
    val status: String? = null,
    @Serializable(with = FlexBool::class) val done: Boolean = false,
    val created: Double = 0.0,
    /** The message it was made from (its card shows under that message). */
    @SerialName("from_msg") val fromMsg: Long? = null,
    /** files.thread-files: the files attached in this thread, one per name (the newest), [ThreadFile.n] uploads of it. */
    val files: List<ThreadFile>? = null,
    /** A sub-thread's parent thread. */
    val parent: String? = null,
    @Serializable(with = FlexBool::class) val pinned: Boolean = false,
    @Serializable(with = FlexBool::class) val archived: Boolean = false,
    /** chat.production: deployed ("live") or verified in production. */
    val prod: Production? = null,
    /**
     * room-sidebar.kill-thread: who may delete it (emails, lowercase; decocms/chat shared/threadKill.ts `wireKillers`).
     * Absent = only its [owner] (ThreadActions.canKill).
     */
    @SerialName("can_kill") val canKill: List<String>? = null,
    /**
     * A broadcast's thread in a DM, as the wire has it (decocms/chat shared/room.ts `broadcast`); read it through
     * [broadcast]. Kept raw so a value of the wrong shape never fails the room.
     */
    @SerialName("broadcast") val broadcastJson: kotlinx.serialization.json.JsonElement? = null,
) {
    /** A broadcast's thread ([Broadcast]): its mode, due day and sender; null for any other thread. */
    val broadcast: Broadcast? get() = Broadcast.of(broadcastJson)

    @Serializable
    data class Production(val stage: String = "", val note: String? = null, val at: Double? = null)

    @Serializable
    data class Task(
        val id: String,
        val title: String = "",
        @Serializable(with = FlexBool::class) val done: Boolean = false,
        val owner: String? = null,
        val status: String? = null,
        val due: String? = null,
        /** Since when and by whom it is in doing (decocms/chat shared/room.ts TaskSchema `doing`); older servers omit it. */
        val doing: Doing? = null,
    ) {
        /** An agent (or person) is on it now: "Fazendo agora" (deco.chat thread 99c40a62). */
        val isDoing: Boolean get() = !done && status == "doing"
    }

    /** [at]: ms when it went to doing; [by]: the agent's human or the person who moved it; [name]/[kind]: the agent. */
    @Serializable
    data class Doing(val at: Double = 0.0, val by: String? = null, val name: String? = null, val kind: String? = null)

    /** The four statuses a thread shows (shared/epicStatus.ts, simplified). */
    val displayStatus: String
        get() = when {
            status in setOf("todo", "doing", "review", "done", "dismissed") -> status!!
            done || (tasks.isNotEmpty() && tasksDone == tasks.size) -> "done"
            tasks.any { it.done } -> "doing"
            else -> "todo"
        }

    /** An explicit status wins, else the done flag. */
    val isDone: Boolean get() = status == "done" || (status == null && done)
    val tasksDone: Int get() = tasks.count { it.done }
}

/** The room socket's first frame (shared/room.ts `RoomSnapshotSchema`), the fields this app draws. */
@Serializable
data class RoomSnapshot(
    val me: String? = null,
    val book: BookInfo? = null,
    val messages: List<Message> = emptyList(),
    val names: Map<String, String>? = null,
    val epics: List<Epic>? = null,
    /** The main room's own tasks (shared/room.ts `roomTasks`). */
    val roomTasks: List<Epic.Task>? = null,
    val members: List<String>? = null,
    val online: List<String>? = null,
    val avatars: Map<String, Double>? = null,
    /** Threads with a line you haven't seen. */
    val unread: List<String>? = null,
    /** Threads you said "Não tenho interesse" to (src/book.ts `dismissedThreads`). */
    val dismissedThreads: List<String>? = null,
    /** Threads sent whole: no older page to ask for. */
    val full: List<String>? = null,
    val pending: List<String>? = null,
    val invited: List<String>? = null,
    /** Invited and said no: People shows them as "recusou". */
    val declined: List<String>? = null,
    val requests: List<AccessRequest>? = null,
    val files: List<Attachment>? = null,
    val pins: List<Pin>? = null,
    val decisions: List<Decision>? = null,
    val reminders: List<Reminder>? = null,
    /** Your "Aprovar sempre" rules in this room (shared/room.ts approveRules). */
    val approveRules: List<ApproveRule>? = null,
    /** Real message count per thread. */
    val counts: Map<String, Int>? = null,
    val polls: Map<String, Poll>? = null,
    val acks: List<Ack>? = null,
    val receipts: List<Receipt>? = null,
    /** Per person and thread, what they saw (shared/room.ts `seen`, decocms/chat#1627); absent from an older server. */
    val seen: List<Seen>? = null,
    val handles: Map<String, String>? = null,
    /** @vibe's thread suggestions (room-sidebar.suggestions). */
    val suggestions: List<Suggestion>? = null,
    /** The room's doc, and the open epic's (`docs[epic]`). */
    val doc: String? = null,
    val docs: Map<String, String>? = null,
    /**
     * When the room built this state and the hash of its threads: a later
     * socket sends them back (`since`/`at`/`eh`) to resume (navigation.room-cache).
     */
    val at: Double? = null,
    val eh: String? = null,
    /** The room's change-log position (decocms/chat src/bookChanges.ts): sent back as `rev` to resume (docs/replica.md). */
    val rev: Long? = null,
    /** A resumed state: only what changed since the app's copy, merged into it. */
    val resume: Boolean? = null,
    /** The threads did not change: `epics` is empty and the app keeps its own. */
    val epicsSame: Boolean? = null,
    /** Who is in the room's call; missing = calls are off on this server (src/calls.ts). */
    val call: List<CallPeer>? = null,
    /** The thread of the call that is on: the chat beside the stage. */
    val callThread: String? = null,
    /** A DM's call that rings someone now. */
    val ring: CallRing? = null,
    /** A DM's call: who said yes or no to the recording. */
    val consent: CallConsent? = null,
    /** This room's calls are recorded (the stage says "Gravando"). */
    val callRecorded: Boolean? = null,
    /** Somebody turned the live transcript of the room's calls off. */
    val transcriptOff: Boolean? = null,
) {
    @Serializable
    data class BookInfo(
        val title: String? = null,
        /** Archived for everyone (shared/roomArchive.ts): who and when; absent = not. */
        val archived: RoomArchived? = null,
    )
}

/** A file in a room (shared/room.ts AttachmentSchema). */
/** One name among a thread's files (shared/room.ts EpicSchema.files). */
@Serializable
data class ThreadFile(val id: String, val name: String = "", val type: String = "", val n: Int = 1)

@Serializable
data class Attachment(
    val id: String,
    val name: String = "",
    val type: String = "",
    val size: Double = 0.0,
    val author: String = "",
    val ts: Double = 0.0,
)

@Serializable
data class Pin(
    val id: String,
    /** "link", "live" (an https site shown in the room), "file" (ref = file id) or "app" (ref = `[<connection>|room/]<tool>`). */
    val kind: String = "",
    val ref: String = "",
    val title: String? = null,
    /** Who pinned it (a live site's "fixado por"). */
    val author: String? = null,
)

@Serializable
data class Decision(
    val id: Long,
    val text: String = "",
    val who: String = "",
    val ts: Double = 0.0,
    /** Set when an agent logged it: the agent's model, or "agent". */
    val via: String? = null,
    /** "decision" or "approval" (decidido / aprovado). */
    val kind: String = "",
    /** The message it was decided in, when known. */
    val msg: Long? = null,
    /** Whose decision it is. */
    val email: String? = null,
)

/** A saved version of a doc (documents.versions), newest first; no text (doc.version brings it). */
@Serializable
data class DocVersion(
    val id: Long,
    val by: List<String> = emptyList(),
    val ts: Double = 0.0,
    val size: Long? = null,
    @SerialName("msg_id") val msgId: Long? = null,
)

/** One old version's text (the answer to doc.version); [epic] is "" for the room's doc. */
data class DocVersionText(
    val id: Long,
    val epic: String,
    val text: String,
    val by: List<String>,
    val ts: Double,
    /** The doc's thread's last message when it was saved ("Ver na conversa"); null from an older server. */
    val msgId: Long? = null,
)

/** One of your "Aprovar sempre" rules in this room (shared/approveRules.ts ApproveRule): only you get them. */
@Serializable
data class ApproveRule(
    val tool: String,
    val host: String? = null,
    /** How many asks it approved, and when it last did (epoch ms). */
    val hits: Int? = null,
    @SerialName("last_at") val lastAt: Double? = null,
)

@Serializable
data class Reminder(
    val id: String,
    val name: String? = null,
    val text: String = "",
    val owner: String = "",
    @Serializable(with = FlexBool::class) val enabled: Boolean = false,
    val every: String? = null,
    val cron: String? = null,
    @SerialName("next_at") val nextAt: Double? = null,
    val error: String? = null,
)

/** A thread @vibe suggests from the conversation (shared/room.ts SuggestionSchema). */
@Serializable
data class Suggestion(val title: String = "", val tasks: List<String> = emptyList(), val why: String? = null)

@Serializable
data class AccessRequest(val email: String, val name: String? = null, val ts: Double? = null)

@Serializable
data class Poll(
    val id: String,
    val question: String = "",
    val options: List<String> = emptyList(),
    val multi: Boolean = false,
    val closed: Boolean = false,
    val author: String = "",
    val votes: List<List<String>> = emptyList(),
)

/** An agent on a message (chat.acks): doing, done, idle, blocked, dismissed. */
@Serializable
data class Ack(
    @SerialName("msg_id") val msgId: Long,
    val email: String = "",
    val who: String = "",
    val status: String = "",
    val ts: Double = 0.0,
    val note: String? = null,
    val name: String? = null,
    /** The agent's `a_` id (shared/room.ts AckSchema); absent on older acks. */
    @SerialName("agent_id") val agentId: String? = null,
)

/** How far someone has read (chat.receipts); `person` = a person's, not an agent's. */
@Serializable
data class Receipt(
    val email: String = "",
    val who: String = "",
    val read: Long = 0,
    val delivered: Long = 0,
    val person: Boolean? = null,
    val name: String? = null,
)

/**
 * A person saw [thread] up to [read] (shared/room.ts `SeenSchema`, decocms/chat#1627): the newest message of that thread
 * they looked at, with the app shown, or their own post there. The "Lido" under a thread's messages; an agent's read is
 * never one.
 */
@Serializable
data class Seen(
    val email: String = "",
    val thread: String = "",
    val read: Long = 0,
    val ts: Double? = null,
)

/** One earlier version of a message, for the room owner (chat.history). */
@Serializable
data class MessageVersion(val kind: String = "", val text: String = "", val by: String = "", val ts: Double = 0.0)

/** `GET /api/inbox`: what waits on you across rooms. */
@Serializable
data class Inbox(
    val waits: List<Me.Wait> = emptyList(),
    val mentions: List<Mention> = emptyList(),
    val tasks: List<Task> = emptyList(),
) {
    @Serializable
    data class Mention(
        @SerialName("book_id") val bookId: String,
        val room: String? = null,
        @SerialName("msg_id") val msgId: Long,
        val thread: String? = null,
        val author: String? = null,
        @SerialName("author_name") val authorName: String? = null,
        val text: String? = null,
        val ts: Double = 0.0,
    ) {
        val ref: String get() = "d$msgId"
    }

    @Serializable
    data class Task(
        @SerialName("book_id") val bookId: String,
        val room: String? = null,
        @SerialName("epic_id") val epicId: String,
        val epic: String? = null,
        @SerialName("task_id") val taskId: String,
        val title: String = "",
        val status: String = "",
    ) {
        val ref: String get() = "t$taskId"
    }
}

/** "Como você entra": a sign-in method, when it was last used and how often. */
@Serializable
data class Login(val method: String, val last: Double = 0.0, val n: Int = 0)

/** Where you stand with a room from its link (`/auth/room/:id`). */
@Serializable
data class RoomAccess(val state: String, val title: String? = null, val inviter: String? = null)

/** An agent by id (`/auth/agent/<id>`): `owner` is its person's email, `full` its `@<handle>-<agent>`. */
@Serializable
data class AgentRef(val id: String, val name: String, val full: String, val owner: String, val kind: String? = null)

@Serializable
data class ProfileSettings(val handle: String, val public: Boolean = false)

/** A profile by handle, or by email for someone you share a room with (`/auth/profile/<who>`). */
@Serializable
data class Profile(
    val handle: String,
    val name: String? = null,
    val public: Boolean = false,
    val self: Boolean = false,
    val since: Double = 0.0,
    val totals: Stats? = null,
    /** Public avatar URL (by handle), or null. */
    val avatar: String? = null,
    /** The last 30 days, oldest first: tokens per UTC day. */
    val days: List<Day> = emptyList(),
    /** The plan's limits now (`five_hour`, `seven_day`), from the newest Claude that reported them. */
    val limits: Map<String, Limit>? = null,
    /** The latest times a limit hit 100%, newest first. */
    val hits: List<Hit> = emptyList(),
) {
    @Serializable
    data class Stats(val tokens: Double = 0.0, val messages: Long = 0, val deploys: Long = 0, val limits: Long = 0)

    @Serializable
    data class Day(val day: String, val tokens: Double = 0.0)

    /** [p] = % used, [r] = when it resets (epoch seconds). */
    @Serializable
    data class Limit(val p: Double = 0.0, val r: Double = 0.0)

    /** [at] in epoch ms. */
    @Serializable
    data class Hit(val kind: String, val at: Double = 0.0)
}

@Serializable
data class ArchivedRoom(
    val id: String,
    val title: String = "",
    @SerialName("archived_at") val archivedAt: Double? = null,
    val summary: String? = null,
    /** Members' emails, comma-separated. */
    val members: String? = null,
    @Serializable(with = FlexBool::class) val dm: Boolean = false,
    @Serializable(with = FlexBool::class) val group: Boolean = false,
    /** Archived for everyone (`org` and `rooms`): who did it. */
    @SerialName("archived_by") val archivedBy: String? = null,
    @SerialName("archived_by_name") val archivedByName: String? = null,
    /** Whether you are a member (a company room is listed to its whole domain). True for `books`. */
    @Serializable(with = FlexBool::class) val member: Boolean = true,
    /** The room icon's version (null = none). `books` carries it only on newer servers (absent = none). */
    val icon: Double? = null,
)

/** GET /api/archived (shared/schemas.ts ArchivedResult). */
@Serializable
data class ArchivedList(
    /** Archived only for you: DMs, groups and rooms archived before "Arquivar sala". */
    val books: List<ArchivedRoom> = emptyList(),
    /** Your company domain's rooms archived for everyone, member or not. */
    val org: List<ArchivedRoom> = emptyList(),
    /** The other rooms archived for everyone where you are a member. */
    val rooms: List<ArchivedRoom> = emptyList(),
    val domain: String? = null,
)

@Serializable
data class CompanyRooms(val domain: String? = null, val rooms: List<Room> = emptyList()) {
    @Serializable
    data class Room(
        val id: String,
        val title: String = "",
        val icon: Double? = null,
        val people: Int = 0,
        @SerialName("opened_by_name") val openedByName: String? = null,
        /** Opened after you last looked at the list. */
        val new: Boolean? = null,
    )
}

/** `POST /api/books/start`: the new room, who it invited and who it could not find. */
@Serializable
data class StartedRoom(val id: String, val invited: List<String> = emptyList(), val unknown: List<String> = emptyList())

/** `GET /api/books/:id/messages`: one page of a thread, oldest first (shared/schemas.ts `MessagesPage`). */
@Serializable
data class MessagesPage(
    val thread: String = MAIN_THREAD,
    val messages: List<Message> = emptyList(),
    /** More messages on the far side of the page (older, for the newest page). */
    val more: Boolean = false,
)

@Serializable
data class SearchResult(val epics: List<Thread> = emptyList(), val messages: List<Hit> = emptyList()) {
    @Serializable
    data class Thread(
        val id: String,
        val title: String = "",
        val done: Boolean? = null,
        @SerialName("room_id") val roomId: String,
        val room: String = "",
    )

    @Serializable
    data class Hit(
        val id: Long,
        val thread: String = MAIN_THREAD,
        val topic: String? = null,
        val author: String = "",
        val snippet: String = "",
        @SerialName("room_id") val roomId: String,
        val room: String = "",
        val ts: Double = 0.0,
    )
}

/** The company a room can open to (`domain`, null = a personal email) and whether it is open (`org`). */
@Serializable
data class RoomOrg(val domain: String? = null, val org: String? = null) {
    val open: Boolean get() = org != null
}

/**
 * One agent or channel bot of the room, of any person (`GET /api/books/:id/agents` `roster`, shared/schemas.ts
 * RosterAgent). [handle] is the tag that names it, without the `@`: show and insert it; never derive it from [name]
 * (decocms/chat#1378). Absent from an older server.
 */
@Serializable
data class RosterAgent(
    val email: String = "",
    val name: String = "",
    @SerialName("agent_id") val agentId: String? = null,
    /** claude, codex…, or "channel" for a channel bot. */
    val kind: String? = null,
    val avatar: Double? = null,
    val removed: Boolean? = null,
    val handle: String? = null,
) {
    val isChannelBot: Boolean get() = kind == "channel"
}

/** A room's channel bot (`GET /api/books/:id/bots`, shared/schemas.ts Bot): only what its card shows. */
@Serializable
data class RoomBot(
    val id: String,
    val name: String = "",
    /** Its creator's display name, never an email; absent in older servers. */
    @SerialName("created_by_name") val createdByName: String? = null,
    @SerialName("created_at") val createdAt: Double = 0.0,
    /** `paused`: its URL failed too many times in a row; no events go out until a resume. */
    val status: String? = null,
    /** Its one picture, on our own origin (`/api/books/:id/bot-avatar/:bot_id?v=`), or null. */
    @SerialName("avatar_url") val avatarUrl: String? = null,
    /** Only in the install's answer (web InstalledBot): shown once. */
    val token: String? = null,
    @SerialName("signing_secret") val signingSecret: String? = null,
    /** The @handle asked for, when a person has it: the bot got [name] (`<asked>-bot`). */
    val asked: String? = null,
) {
    companion object {
        private val OWNER = Regex("^bot-([0-9a-f]{16})@channel\\.invalid$")

        /** shared/channelBot.ts channelBotId: a channel bot's id from its synthetic owner's email; null for anyone else. */
        fun idOf(email: String): String? = OWNER.matchEntire(email)?.groupValues?.get(1)
    }
}

/** An agent in a room (`GET /api/books/:id/agents`, shared/schemas.ts RoomAgent). */
@Serializable
data class RoomAgent(
    val email: String,
    val who: String = "",
    val repo: String? = null,
    @SerialName("seen_at") val seenAt: Double? = null,
    val listening: Boolean = false,
    val context: Context? = null,
    /** Its @name in the room: claude, claude-2, codex or its role. */
    val name: String? = null,
    /** Only on your own agents: its agent id (the delivery switch of a one-off session). */
    @SerialName("id") val agentId: String? = null,
    /** Only on your own agents: the machine that runs it (null = one-off; `sb_<id>` = a sandbox). */
    val machine: String? = null,
    /** Only on your own agents: the agent (persona) it is a process of; null = a session opened by hand. */
    val persona: String? = null,
    /** Only on your own agents: messages here are delivered to it. */
    val delivery: Boolean? = null,
    /** Only on your own: the agent (`a_…`, [RoomAgentRow]) this connection runs here, when it runs one. */
    val agent: String? = null,
) {
    @Serializable
    data class Context(
        val tokens: Double? = null,
        val window: Double? = null,
        /** The plan's limits (`five_hour`, `seven_day`): % used and when it resets (epoch seconds). */
        val limits: Map<String, Limit>? = null,
    ) {
        /** Context used, 0–100; null when unknown. */
        val percent: Int?
            get() = if (tokens == null || window == null || window <= 0) null else Math.round(tokens / window * 100).toInt()
    }

    /** [p] = % used, [r] = when it resets (epoch seconds). */
    @Serializable
    data class Limit(val p: Double = 0.0, val r: Double = 0.0)

    val id: String get() = "$email/${name ?: who}"
}

/** `GET /api/books/:id/search` (room-shell.room-search). */
@Serializable
data class RoomSearchResult(val messages: List<Hit> = emptyList(), val more: Boolean = false) {
    @Serializable
    data class Hit(
        val id: Long,
        val thread: String = MAIN_THREAD,
        /** The thread's title; null = main. */
        val topic: String? = null,
        val author: String = "",
        val snippet: String = "",
        val ts: Double = 0.0,
    )
}

/** One of your connected Claudes (agents.connections). */
@Serializable
data class Grant(
    val id: String,
    val client: String = "",
    @SerialName("connected_at") val connectedAt: Double = 0.0,
    @SerialName("used_at") val usedAt: Double? = null,
)

/**
 * The newest deco.chat app release (GET /api/tray/latest, the same answer as the download page's /auth/app; decocms/chat
 * `shared/schemas.ts` AppRelease). Only what "O que há de novo" reads: the version and the notes.
 */
@Serializable
data class AppRelease(
    val version: String = "",
    /** Newest first: decocms/chat-desktop's release-notes/<version>.json, 1-3 lines per version in pt and en. */
    val notes: List<Note> = emptyList(),
) {
    /**
     * `pt_desc`/`en_desc` (optional, thread 1497d9bb): one sentence under each line, by position; "" = none.
     * `phone`, by position too: the line's news is in the phone apps. The notes are the desktop's, so a line without
     * `true` is not listed on a phone (decocms/chat-ux home.update-notes).
     */
    @Serializable
    data class Note(
        val version: String = "",
        val pt: List<String> = emptyList(),
        val en: List<String> = emptyList(),
        @SerialName("pt_desc") val ptDesc: List<String> = emptyList(),
        @SerialName("en_desc") val enDesc: List<String> = emptyList(),
        val phone: List<Boolean> = emptyList(),
    )
}

/** The room's main conversation; any other thread is an epic id. */
const val MAIN_THREAD = "main"

/**
 * Flattens Markdown into one line of prose, for previews (iOS
 * `String.strippingMarkdownForPreview`): the first non-blank line without its
 * heading, quote or bullet marks, `**` and backticks.
 */
fun stripMarkdownForPreview(markdown: String): String {
    var line = markdown.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    while (line.isNotEmpty() && line[0] in "#>-*+") line = line.drop(1).trim()
    return line.replace("**", "").replace("`", "")
}
