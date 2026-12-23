package cx.deco.android.features.chat

import cx.deco.android.core.chat.LinkResolution
import cx.deco.android.core.chat.MAIN_THREAD
import java.net.URI

/**
 * A place in the room on screen that a link names (deco.chat thread 84ea1892): the hrefs agents write in messages and
 * docs, `[doc](#doc:0485e782)`, `[a mensagem](#m6450)`, and a card's LinkButton url (CardSpec.link makes it
 * `<origin>/b/<room>#…`). Web: rich-text/links.ts `linkTarget`, chat-interactive/CardView.svelte, room-scope
 * controller.ts `richNavigate` / `openLinkedDoc` / `navigateMessage`.
 */
sealed interface RoomTarget {
    /** `#doc`: the room's doc; `#doc:<thread>` (or `?t=<thread>#doc`): that thread's doc. */
    data class Doc(val thread: String?) : RoomTarget

    /** `#e<thread>`: that thread. */
    data class Thread(val id: String) : RoomTarget

    /** `#m<id>`: that message, in its thread, scrolled to and lit. [thread]: the link's `?t=`, if it has one. */
    data class Message(val id: Long, val thread: String? = null) : RoomTarget
}

/** What a tap on a [RoomTarget] does in the room (pure; ChatPane and DocRich carry it out). */
sealed interface RoomRoute {
    /**
     * Show [thread]; [message] to scroll to and light up; [doc] = open the Doc pane on the room's doc (true) or on
     * [thread]'s doc (false); null = the chat.
     */
    data class Open(val thread: String, val message: Long? = null, val doc: Boolean? = null) : RoomRoute

    /** The thread the link names is not in the room (web: "Esta thread não existe mais."). */
    data object Gone : RoomRoute
}

object RoomLinks {
    private val MESSAGE = Regex("^m(\\d+)$")
    private val THREAD = Regex("^e([\\w-]+)$")
    private val DOC = Regex("^doc(?::([\\w-]+))?$")

    /**
     * [url] as a place in room [roomId]: a bare `#doc`, `#doc:<thread>`, `#e<thread>` or `#m<id>`, or a link on one of
     * [hosts] to `/b/<roomId>` with one of those hashes. null: anything else (another room, a file, an app, the web).
     */
    fun target(url: String, roomId: String, hosts: Set<String>): RoomTarget? {
        val text = url.trim()
        if (text.startsWith("#")) return hash(text.drop(1), query = null)
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("https", "http")) return null
        val host = uri.host?.lowercase() ?: return null
        if (hosts.none { host == it.lowercase() || host.endsWith(".${it.lowercase()}") }) return null
        val parts = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
        if (parts.size != 2 || parts[0] != "b" || parts[1] != roomId) return null
        val thread = uri.rawQuery.orEmpty().split('&').firstNotNullOfOrNull {
            it.split('=', limit = 2).takeIf { kv -> kv.size == 2 && kv[0] == "t" && kv[1].isNotEmpty() }?.get(1)
        }
        return hash(uri.rawFragment ?: return null, thread)
    }

    private fun hash(hash: String, query: String?): RoomTarget? {
        MESSAGE.find(hash)?.let { m -> return m.groupValues[1].toLongOrNull()?.takeIf { it > 0 }?.let { RoomTarget.Message(it, query) } }
        THREAD.find(hash)?.let { return RoomTarget.Thread(it.groupValues[1]) }
        DOC.find(hash)?.let { d -> return RoomTarget.Doc(d.groupValues[1].ifEmpty { null } ?: query?.takeIf { it != MAIN_THREAD }) }
        return null
    }

    /**
     * Where [target] goes from [current] (the thread on screen). [threads]: the room's threads once its state has
     * loaded, null before (nothing is refused then). [threadOf]: a loaded message's thread.
     * - `#doc`: the room's doc, over the thread you are in (web: a bare `#doc` in a message or card is the room's).
     * - `#doc:<t>`: thread t and its doc, whatever the Doc pane showed before (web `openLinkedDoc`).
     * - `#e<t>`: thread t.
     * - `#m<id>`: the message's thread (known, else the link's `?t=`, else the one on screen), scrolled to it.
     */
    fun route(target: RoomTarget, current: String, threads: Set<String>?, threadOf: (Long) -> String?): RoomRoute {
        fun exists(t: String) = threads == null || t == MAIN_THREAD || t == LinkResolution.CALL_THREAD || t in threads
        return when (target) {
            is RoomTarget.Doc -> when (val t = target.thread) {
                null -> RoomRoute.Open(current, doc = true)
                else -> if (exists(t)) RoomRoute.Open(t, doc = t == MAIN_THREAD) else RoomRoute.Gone
            }
            is RoomTarget.Thread -> if (exists(target.id)) RoomRoute.Open(target.id) else RoomRoute.Gone
            is RoomTarget.Message -> RoomRoute.Open(threadOf(target.id) ?: target.thread ?: current, message = target.id)
        }
    }
}
