package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message

/**
 * chat.new-messages-pill and chat.unread-divider, as in WhatsApp (decocms/chat#1498, decision "wa-new-messages";
 * web `web/features/chat-viewport/controller.ts`): the pure half. [ChatPane] keeps the scroll state and draws
 * the ↓ and @ buttons and the "N mensagens não lidas" line from these. iOS: `App/Features/Room/NewMessages.swift`.
 *
 * Messages are one thread's, oldest first (RoomState.messages).
 */
object NewMessages {
    /** More than this many chat heights above the newest message, the ↓ shows with no new message (web FAR_SCREENS). */
    const val FAR_SCREENS = 1

    /** Within this of the bottom (dp) the reader is at the newest message: the chat follows new ones (web 80 px). */
    const val BOTTOM_SLACK_DP = 80

    /** Where the unread line lands from the top when a thread opens at it (dp, web UNREAD_TOP). */
    const val UNREAD_TOP_DP = 48

    /** Yours: you wrote it as a person (your agent's lines are not "yours", web controller.ts `mine`). */
    fun mine(message: Message, me: String?): Boolean = !me.isNullOrEmpty() && message.author == me && message.kind != "agent"

    /**
     * The thread's read point when it opens: the room's `read_id` from /api/me as it was when the room opened,
     * raised by the newest message seen in this thread earlier in this session. Null = unknown: open at the end.
     */
    fun readPoint(room: Long?, seen: Long?): Long? = room?.let { maxOf(it, seen ?: 0L) }

    /** The first message after [point] that is not yours: the unread line goes over it (web `firstUnread`). */
    fun firstUnread(messages: List<Message>, point: Long?, me: String?): Long? {
        if (point == null) return null
        return messages.firstOrNull { it.id > point && !mine(it, me) }?.id
    }

    /** The line's N: the messages from [from] on that are not yours (web `unreadLine`); null when it is gone. */
    fun unreadCount(messages: List<Message>, from: Long, me: String?): Int? {
        val index = messages.indexOfFirst { it.id == from }
        if (index < 0) return null
        return messages.subList(index, messages.size).count { !mine(it, me) }
    }

    /** The ↓ badge: messages after [leftAt] (the newest when you left the bottom) that are not yours. */
    fun countBelow(messages: List<Message>, leftAt: Long?, me: String?): Int =
        if (leftAt == null) 0 else messages.count { it.id > leftAt && !mine(it, me) }

    /** The ↓ shows while you are away from the newest message and new ones came, or you are far above it. */
    fun showsLatest(atBottom: Boolean, count: Int, far: Boolean): Boolean = !atBottom && (count > 0 || far)

    /**
     * The @ button: mentions of you after [from] (the read point at open, else the newest at open), oldest first,
     * less the ones seen on screen or jumped to ([passed]). [mentionsMe] is the chat's own check ([mentionsReader]).
     */
    fun mentions(messages: List<Message>, from: Long?, passed: Set<Long>, mentionsMe: (Message) -> Boolean): List<Long> {
        if (from == null) return emptyList()
        return messages.filter { it.id > from && it.id !in passed && mentionsMe(it) }.map { it.id }
    }

    /**
     * How far the reader is from the newest message in a reversed list (index 0 = newest), estimated from the
     * sizes on screen: a lazy list does not know the rows it has not drawn.
     */
    fun distanceFromBottom(firstIndex: Int, firstOffset: Int, averageItem: Float): Float = firstOffset + firstIndex * averageItem

    fun atBottom(firstIndex: Int, firstOffset: Int, slackPx: Float): Boolean = firstIndex == 0 && firstOffset <= slackPx

    fun far(distance: Float, viewport: Int): Boolean = distance > viewport.toFloat() * FAR_SCREENS
}
