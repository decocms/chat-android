package cx.deco.android.core.chat

/**
 * "Inbox = chat" (decocms/chat #1379, #1460; desktop decocms/chat-desktop#250): your smart Inbox (`si…`) is the one
 * conversation "chat", where chat's official notices are written and the summary of the day only you see. The rules
 * the room, the messages and the composer read, as pure functions (web shared/dm.ts, chat/Message.svelte chatMark,
 * smart-inbox/agents.ts smartComposer).
 */
object InboxChat {
    /** chat's notice in a smart Inbox: its client_id starts with this (web shared/dm.ts CHAT_NOTICE_PREFIX). */
    const val NOTICE_PREFIX = "chat-notice-"

    /** chat's call notes (web shared/call.ts CALL_NOTE_TAG): no mark. */
    private const val CALL_NOTE_TAG = "recorder"

    /** An official notice ("Aviso oficial"): chat's line with a notice's client_id (web isChatNotice). */
    fun isNotice(message: Message): Boolean = message.author == "ai" && message.clientId?.startsWith(NOTICE_PREFIX) == true

    /** The pill beside the time of chat's lines in the Inbox. */
    enum class Mark { Notice, Private }

    /**
     * In your Inbox, chat's notice is an "Aviso oficial"; chat's other lines there (the summary) are yours alone,
     * "só você vê". Nothing elsewhere, nor on a call note.
     */
    fun mark(roomId: String, message: Message): Mark? = when {
        !isSmartInboxId(roomId) || message.author != "ai" || message.tag == CALL_NOTE_TAG -> null
        isNotice(message) -> Mark.Notice
        else -> Mark.Private
    }

    /** What takes the composer's place in the Inbox (web SmartComposer). */
    sealed interface Composer {
        /** Your agents here are not read yet. */
        data object Unknown : Composer

        /** No agent of yours is on here: "Ligue seu agent para conversar aqui" and "Ligar". */
        data object Off : Composer

        /** The composer, "Fale com @[name]…". */
        data class On(val name: String) : Composer
    }

    /** Your first agent on here, one that listens first (web smartComposer); null [agents]: not read yet. */
    fun composer(agents: InboxAgents?): Composer {
        if (agents == null) return Composer.Unknown
        val on = agents.mine.filter { it.on }
        val first = on.firstOrNull { it.listening } ?: on.firstOrNull()
        return if (first == null) Composer.Off else Composer.On(first.name.ifEmpty { first.kind })
    }
}
