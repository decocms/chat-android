package cx.deco.android.core.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * rich-text.app-links: where a link to this app goes, for its chip (web shared/schemas.ts `LinkResolution`).
 * [Private] when you can't see it: no name, person or text of it. iOS: `App/Core/AppLinkNames.swift`.
 */
sealed interface LinkResolution {
    data class Message(
        val room: String,
        val id: Long,
        val thread: String,
        val author: String,
        val name: String,
        val threadTitle: String?,
        val roomTitle: String,
        /** The author's photo version (null = the face their email draws). */
        val avatar: Double? = null,
    ) : LinkResolution

    /** [title] is empty for the call chat (the chip says "Chat da call"). */
    data class Thread(val room: String, val thread: String, val title: String, val ownerName: String?) : LinkResolution
    /** [icon]: the room's own picture version (null = its initial, as the rail draws it). */
    data class Room(val room: String, val title: String, val icon: Double? = null) : LinkResolution
    data class Dm(val room: String, val email: String, val name: String, val avatar: Double? = null) : LinkResolution
    data object Private : LinkResolution

    /** The localized words a label needs ("Chat da call", "Você", "em", "Sala privada"). */
    data class Texts(val callChat: String, val you: String, val inWord: String, val privateRoom: String)

    /**
     * The chip's words (web AppLinkChip.svelte `label`): a message's author "em" where it is, a thread's title and its
     * owner's first name, a room's title, a DM's person, or "Sala privada".
     */
    fun label(t: Texts): String = when (this) {
        is Message -> {
            val who = if (author == "ai") "chat" else name
            val place = threadTitle ?: if (thread == CALL_THREAD) t.callChat else roomTitle.ifEmpty { t.you }
            "↪ $who ${t.inWord} $place"
        }
        is Thread -> {
            val name = if (thread == CALL_THREAD) t.callChat else title
            val owner = ownerName?.let { n -> n.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotEmpty() } ?: n }
            "# $name" + (owner?.let { " · $it" } ?: "")
        }
        is Room -> "# $title"
        is Dm -> "@ " + name.ifEmpty { t.you }
        Private -> "🔒 ${t.privateRoom}"
    }

    /**
     * What stands in front of the words (web AppLinkChip.svelte `Avatar`): the author's photo for a message (the chat
     * mark for an agent's), the room's mark for a room, the person for a DM. A thread keeps its glyph (as on iOS).
     */
    val mark: ChipMark?
        get() = when (this) {
            is Message -> if (author == "ai") ChipMark.Chat else ChipMark.Person(author, name, avatar)
            is Room -> ChipMark.Room(room, title, icon)
            is Dm -> ChipMark.Person(email, name, avatar)
            is Thread, Private -> null
        }

    /** The chip's words with its [mark] in front: [label] without the glyph the mark stands in for (iOS `words`). */
    fun words(t: Texts): String = when (this) {
        is Message, is Room, is Dm -> label(t).substringAfter(' ')
        is Thread, Private -> label(t)
    }

    companion object {
        /** The call chat's thread id (web shared/call.ts CALL_THREAD). */
        const val CALL_THREAD = "call"

        /** The cache key of a link (web shared/inline/urls.ts `appLinkKey`). */
        fun key(room: String, thread: String?, message: Long?): String = "$room|${thread.orEmpty()}|${message?.toString().orEmpty()}"

        /** The server's answer (GET /api/books/:id/link); null = a shape this client can't draw (not kept). */
        fun decode(json: String): LinkResolution? {
            val w = runCatching { ChatJson.decodeFromString<Wire>(json) }.getOrNull() ?: return null
            return when (w.kind) {
                "message" -> Message(
                    room = w.room ?: return null, id = w.id ?: return null, thread = w.thread ?: return null,
                    author = w.author ?: return null, name = w.name ?: return null,
                    threadTitle = w.threadTitle, roomTitle = w.roomTitle ?: return null, avatar = w.avatar,
                )
                "thread" -> Thread(w.room ?: return null, w.thread ?: return null, w.title ?: return null, w.ownerName)
                "room" -> Room(w.room ?: return null, w.title ?: return null, w.icon)
                "dm" -> Dm(w.room ?: return null, w.email ?: return null, w.name ?: return null, w.avatar)
                else -> Private
            }
        }

        /**
         * What the open room's own state names without asking (web linkResolver.ts `localLink`, iOS RoomView
         * `localLinks`): its threads with their owners, and the call chat (none in a DM: "Sala privada"). A message
         * link and the room itself ask the server.
         */
        fun local(roomId: String, isDm: Boolean, epics: List<Epic>, ownerName: (String) -> String): Map<String, LinkResolution> = buildMap {
            for (epic in epics) {
                put(key(roomId, epic.id, null), Thread(roomId, epic.id, epic.title, epic.owner?.let(ownerName)))
            }
            put(key(roomId, CALL_THREAD, null), if (isDm) Private else Thread(roomId, CALL_THREAD, "", null))
        }
    }

    @Serializable
    private data class Wire(
        val kind: String = "",
        val room: String? = null,
        val id: Long? = null,
        val thread: String? = null,
        val author: String? = null,
        val name: String? = null,
        val threadTitle: String? = null,
        val roomTitle: String? = null,
        val title: String? = null,
        val ownerName: String? = null,
        val email: String? = null,
        val avatar: Double? = null,
        val icon: Double? = null,
    )
}

/**
 * What an app link's chip shows in front of its words (web AppLinkChip.svelte `Avatar` subject): the chat's mark, a
 * person's face ([photo]: their photo version), or a room's mark ([icon]: its picture version, else its initial).
 * iOS: `ChipMark` in App/Core/AppLinkNames.swift.
 */
sealed interface ChipMark {
    data object Chat : ChipMark
    data class Person(val email: String, val name: String, val photo: Double?) : ChipMark
    data class Room(val id: String, val title: String, val icon: Double?) : ChipMark
}

/** A link to ask about: its room, thread and message (web shared/inline/urls.ts `AppLink`). */
data class AppLinkTarget(val room: String, val thread: String? = null, val message: Long? = null) {
    val key: String get() = LinkResolution.key(room, thread, message)
}

/**
 * One cache for the app (web rich-text/linkResolver.ts): the open room answers what its own state has; anything else
 * asks GET /api/books/:id/link once per place, with one request in flight per place. A failed request is not kept,
 * so the next draw of that link asks again; meanwhile the chip shows its plain words. iOS: `AppLinkNames`.
 */
class AppLinkNames(private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) {
    private val _answers = MutableStateFlow<Map<String, LinkResolution>>(emptyMap())
    val answers: StateFlow<Map<String, LinkResolution>> = _answers

    private val asking = mutableSetOf<String>()
    private val waiting = linkedMapOf<String, AppLinkTarget>()
    private var fetch: (suspend (AppLinkTarget) -> LinkResolution?)? = null
    private var owner: Any? = null

    /**
     * The signed-in person's way to ask, set by the room on screen ([owner]: the API it comes from). A new owner (another
     * account) forgets the old answers; links asked for before it is known go now.
     */
    @Synchronized
    fun use(owner: Any, fetch: suspend (AppLinkTarget) -> LinkResolution?) {
        if (this.owner === owner) return
        if (this.owner != null) { _answers.value = emptyMap(); asking.clear() }
        this.owner = owner
        this.fetch = fetch
        val queued = waiting.values.toList()
        waiting.clear()
        queued.forEach { request(it) }
    }

    /** Ask the server once for a link the room's state can't answer ([known]: what it already has). */
    @Synchronized
    fun request(link: AppLinkTarget, known: Map<String, LinkResolution> = emptyMap()) {
        val key = link.key
        if (key in known || key in _answers.value || key in asking) return
        val fetch = fetch ?: run { waiting[key] = link; return }
        val asker = owner
        asking += key
        scope.launch {
            val answer = runCatching { fetch(link) }.getOrNull()
            synchronized(this@AppLinkNames) {
                asking -= key
                if (answer != null && owner === asker) _answers.update { it + (key to answer) }
            }
        }
    }

    companion object {
        val shared by lazy { AppLinkNames() }
    }
}
